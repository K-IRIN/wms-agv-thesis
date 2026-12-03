# SPEC · 不变量与验收定义

> 这份文件是"对错"的唯一标准。代码可以改，本文件的每一条都必须有对应测试。
> 编号一旦发布不复用；删除条目要写 ADR 说明。

## 1. 不变量（I1–I10）

| 编号 | 不变量 | 如何验证 |
|---|---|---|
| **I1** | 每个 tick，每台 AGV 至多移动 1 格（或显式声明的 `max_step`） | 属性测试：逐 tick 位移 ≤ max_step |
| **I2** | 任意 tick，同一格至多 1 台 AGV | 属性测试：每 tick 聚合坐标，重复即失败 |
| **I3** | 不允许对穿：A→B 与 B→A 不得在同一 tick 同时发生 | 属性测试：检查边集合 |
| **I4** | 任务状态只能按转移表变化，非法转移必须抛错 | 单测：穷举非法对 |
| **I5** | 任务终结（DONE/CANCELLED）后，AGV 不得仍持有该任务 | 属性测试：终态任务 `agv_id == null` |
| **I6** | 进入某格的 tick 必须落在该格预约窗口内，且不与他人重叠 | 单测 + 属性测试：预约表与轨迹比对 |
| **I7** | 同一 run 内 `deadlock_count` 必须为 0 | 场景测试 + 1000 组属性测试 |
| **I8** | 电量单调不增（充电除外）；≤阈值必须去充电且不再接单。P1 暂设 `battery_drain_per_move=0`，M3 恢复为 1 | 单测：边界 19/20/21 |
| **I9** | 同 scenario + seed 重放，trace 哈希一致 | 金标测试：两次运行哈希相等 |
| **I10** | run 结束时，所有任务 ∈ {DONE, CANCELLED}，无 PENDING/RUNNING 悬挂 | 场景测试：结束态断言 |

## 2. 任务状态机（8 态）

```
PENDING(0) → TO_PICK(1) → PICKING(2) → TO_DROP(3) → DROPPING(4) → RETURNING(5) → DONE(6)
    │            │             │             │             │             │
    └────────────┴─────────────┴─────────────┴─────────────┴─────────────┴→ CANCELLED(7)
```

合法迁移：

| from | to |
|---|---|
| 0 | 1, 7 |
| 1 | 2, 7 |
| 2 | 3, 7 |
| 3 | 4, 7 |
| 4 | 5, 7 |
| 5 | 6, 7 |
| 6, 7 | —（终态） |

任何其他迁移：抛 `IllegalTransition`，并计入 `invalid_transition_count`（应恒为 0）。

## 3. AGV 状态（4 态）

`IDLE(0)` / `RUNNING(1)` / `CHARGING(2)` / `FAULT(3)`

- IDLE 才能接单；
- 派单门槛 `TASK_BATTERY_MIN=30`：电量 <30 不接新任务，进入充电队列；
- 电量 ≤ `low_battery`(20) 时必须去充电；CHARGING 到 `charge_to`（80）转 IDLE；
- 电量模型：**每移动 2 格 −1%**（`Agv.tickOdometer()` 每 2 次移动扣 1），充电 +5/tick，范围 0–100；
  24 车的 M2 压力场景不扣电（只验证规划），电量实验覆盖 6/10/14 车；
- 充电调度（C 版）：逻辑队列 `chargeQueue`；每个空闲充电桩同一时刻只派一台车，
  同时在途/充电的车数上限 = `2 + fleet/8`（6→2、10→3），14 车固定 4、24 车固定 12；
  车到桩前先规划路径，成功才占桩；电量已 ≥80 却堵在路上的车放弃本次充电；
- 充电桩布局：左右两侧各一条独立支路，每个桩自带一个队列格，路径为
  `环 → 队列格 → 充电格 → 环`，互不穿越；
- FAULT 由注入产生，修复后回 IDLE。

## 4. 布局校验（A1–A6）

| 编号 | 检查 | 失败示例 |
|---|---|---|
| **A1** | 从任意月台出发，所有可行驶格有向可达 | 单向环缺出口 |
| **A2** | 任意可行驶格出度 ≥1；出度 0 必须 `dead_end`；kind=floor 且未标 `bypass`/`waiting`/`dead_end` 的格出度 ≥2；环格允许出度 1 | 单格死胡同 |
| **A3** | 非环格 → 环格的边，源格必须为 `waiting`/`bypass`/环格/月台/充电位 | 车流直接灌进环 |
| **A4** | 每个月台至少 1 个有边相连的 `waiting` 格 | 门口排队到环上 |
| **A5** | 环格之间不允许双向边（2-cycle） | 对头 |
| **A6** | 密度 = 车队/可行驶格 ≤30%；环负载 = 车队/环格 ≤60%（R5 暂定口径） | 24 车挤 40 格 |

校验器在**保存布局时**执行；不过不许入库。

## 5. 指标口径

```
makespan        = max(drop_tick) - min(created_tick)        # 任务级；最后一次卸货完成，不含回程
makespan_return = max(done_tick) - min(created_tick)        # 含回程，副指标
throughput      = done_count / max(makespan, 1)
avg_wait        = mean(pick_start_tick - created_tick)      # 仅 DONE
p95_wait        = percentile(wait_list, 95)
empty_rate      = empty_steps / max(total_steps, 1)
utilization     = busy_ticks / max(total_ticks, 1)          # 按车平均
deadlock_count  = wait-for 环首次出现的事件数（按 tick 去重；M3 起）
conflict_waits  = 因占用/合并/对头而等待的次数
charge_wait     = 充电排队 + 充电耗时的总 tick
invalid_transition_count = 非法状态迁移次数（恒 0）
tick_p99        = percentile(tick_compute_ms, 99)           # 只进 metrics，不进 trace
```

口径说明：

- `drop_tick`：`DROPPING` 完成的 tick；`done_tick`：`RETURNING` 后的 `DONE` tick。
- `return_to_park=false` 时 `RETURNING` 为零长度，同一 tick 内 `DROPPING → RETURNING → DONE`。
- `created_tick`：任务**释放进在途窗口**的 tick，不是订单生成 tick。P1 的 `wave`
  在途窗口 = `fleet`：同时最多 `fleet` 个已释放任务，完成一个才补一个；避免
  "tick 0 全部创建、先完工的车变 IDLE 停在单行道上"的自造死锁。
- `makespan` 只用 tick 计，不用墙钟；`cancelled` 单独计数并断言 0（取消场景除外）。

### 5.1 M2 规划器口径（预约表 + 时空 A*）

- 预约键：顶点 `(cell, tick)`、边 `(from, to, 出发 tick)`；静止车单独登记
  `idle(cell)`，A* 把 `idle` 视为障碍，避免规划撞上停着的车。
- 状态：`(cell, tick)`；动作：等待（占顶点）或沿 `out` 边走（同时占出发边和反向边，
  阻止对穿）。`plan(agvId, start, goal, startTick, deadline, maxExpanded)` 返回含起点
  的路径，等待表现为重复坐标。
- 预约路径覆盖整条路径 + 终点 `dwell`（取货/卸货 2 tick）；规划失败保留旧预约，
  防止别人占住车身；`reservePath` 冲突时释放并降级为静止占位。
- 全局重排：任务车按“正在作业 → 去卸货 → 去取货”优先级重新规划，低优先级车不能
  提前占住高优先级车唯一出口；非任务车先 `clearRoute` 再登记 `idle`。
- 上限：6/10 车 `horizon=512, max=20k`；24 车 `horizon=256, max=10k`；14 车（L3）
  当前走 BFS 贪心执行，再叠加 M3 的租约让行与紧急清障（预约表单独用于规划仍会在该规模死锁）。

### 5.2 M3 交通恢复口径

- 适用对象：当前只对 `fleet == 14` 的 L3 启用；6/10/24 车保持 M2 的逐台回停车位逻辑。
- 回停车位许可：同一时刻只允许一台空闲车迁往停车位；许可持有者到达、失去 `RELOCATE`
  用途，或阻塞超过 8 tick / 持证超过 40 tick 时释放许可，让真正堵住环线的车先走。
- 紧急清障：连续 5 tick 没有任何“移动/完工”进展时触发；优先挪开“正堵着 RUNNING 车
  下一格”的空闲车，将其移到相邻空环格（其次非任务端点），最多 100 次。
- `deadlock_count`：wait-for 环**首次出现**的事件数（按 tick 去重），紧急清障本身不计入；
  因此它衡量“真实环形等待”，而不是“清障动作次数”。

## 6. Trace 事件（回放与断言的最小集）

```json
{"seq": 1, "tick": 0, "type": "RUN_START", "scenario_hash": "…", "layout_hash": "…", "seed": 42, "max_tick": 5000}
{"seq": 2, "tick": 1, "type": "AGV_MOVED", "agv": 3, "from": [2,3], "to": [2,2]}
{"seq": 3, "tick": 1, "type": "TASK_STATUS", "task": 17, "from": 1, "to": 2}
{"seq": 4, "tick": 1, "type": "WAIT", "agv": 3, "reason": "cell_occupied", "cell": [2,2]}
{"seq": 5, "tick": 1, "type": "CHARGE", "agv": 5, "battery": 19}
{"seq": 6, "tick": 42, "type": "RUN_END", "done": 48, "cancelled": 0, "completed": true}
```

规则：

- `seq` 从 1 单调递增；`tick` 单调不减；
- `RUN_START` 含 `scenario_hash`、`layout_hash`、`seed`、`max_tick`；
- **trace 不出现墙钟字段**（`ms`、`timestamp`、`elapsed` 等）；耗时只进 metrics（R1）；
- 哈希 = 对全部行（含 `RUN_START`/`RUN_END`）的规范化 JSON 加 `\n` 做 SHA-256；I9 以此为准；
- 行内键顺序固定，整数不带小数点，坐标固定为 `[x, y]`。

## 7. 场景定义（Scenario）

| 字段 | 说明 |
|---|---|
| `layout` | 布局 YAML 路径或内联 |
| `fleet` | 车辆数、初始位置、电量、速度 |
| `tasks` | 生成器（wave/uniform/burst）或显式列表；P1 的 `wave` 是在途窗口（≤ `fleet`），非 tick 0 全量创建 |
| `seed` | 随机种子（所有随机必须来自它） |
| `max_tick` | 上限，超时判 FAIL |
| `expect` | 可选断言（完成率、makespan 上界） |

## 8. 验收门槛（按里程碑）

| 里程碑 | 必须全过 |
|---|---|
| M1 | I9 哈希一致；1000 随机布局 0 崩溃 |
| M2 | 48 单完成率 ≥90%；单场景 <2s；I1–I3 全过 |
| M3 | I7 全过；等待比 M2 ↓≥30% |
| M4 | makespan 比 M2 ↓≥20%；3 次极差 <5% |
| M5 | 网页指标 = CLI 指标（误差 0） |
| M6 | CI 含 3 场景冒烟 + 一条命令出表 |

## 9. 非目标（明确不承诺）

- 不承诺最优解；只承诺"可解释、可复现、可对比"；
- 不承诺真实硬件时延；
- 不承诺多仓/多租户。
