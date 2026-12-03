# REVIEW · M0 文档审阅（待拍板）

> 目的：M0 的验收之一是"spec 能被外人读懂并挑出问题"。这里只列**会影响实现或验收**的歧义，
> 不直接改 spec；拍板后再回写 [spec.md](spec.md) / [PLAN.md](PLAN.md)。

## 已拍板（2026-12-03）

| 编号 | 决定 |
|---|---|
| R1 | trace 只保留确定性字段；`TICK_END` 与耗时只进 metrics；哈希覆盖全部 trace 行。 |
| R2 | 等待统一用 `p95_wait`；单 tick 耗时统一用 `tick_p99`，两者不同名。 |
| R3 | 保留 8 态状态机；主指标 `makespan` 算到最后一次卸货完成（`drop_tick`），`makespan_return` 含回程作副指标。 |
| R4 | 布局节点显式增加 `dead_end`/`bypass`/`waiting`；A2 只对普通通行格要求出度 ≥2，环格允许出度 1。 |

> R1–R4 原文保留在下方，作为拍板前的记录；正文已按上表回写。

## P0 · 会让 I9 直接失败

### R1. `TICK_END.ms` 是墙钟，进了 trace 就破坏哈希

- 位置：`spec.md` §6 示例 `{"type": "TICK_END", "ms": 3}`；§6 又规定"哈希 = 对规范化后的 JSON 行做 SHA-256"。
- 问题：`ms` 每次运行都不同，同 scenario + seed 的 trace 哈希必然不同，I9 永远过不了。
- 建议：trace 只保留确定性字段；`TICK_END.ms` 移到独立的 metrics 文件（或哈希前显式剔除该字段）。
  哈希覆盖范围要写进 spec，不能留给实现猜。

## P1 · 口径冲突或定义缺失（M1/M2 前必须定）

### R2. 等待分位到底是 p95 还是 p99

- `README.md` 目标写"p99"；`PLAN.md` §7 与 `spec.md` §5 写 `p95_wait`；`run_metric` 列名也是 `p95_wait_ms`。
- 建议：统一为 p95_wait + p99_tick 两个不同指标，README 改掉"p99"的歧义写法。

### R3. DONE 在 RETURNING 之后，makespan 是否包含回程

- 状态机 `DROPPING → RETURNING → DONE`，而 `makespan = max(done_tick) - min(created_tick)`。
- 问题：若 DONE 在回程之后，makespan 把"回停车位"算进任务完成时间；这通常不是 WMS 的口径。
- 建议二选一：
  - A. DONE 放在 `DROPPING` 之后（投递完成即完成），`RETURNING` 只是 AGV 状态；
  - B. 保留现状态机，但明确 makespan 用 `drop_tick`，不用 `done_tick`。

### R4. A2/A3/A4 的术语在布局 DSL 里不存在

- A2 的 `dead_end` 标记、A3 的"巷道口/非环缓冲格"、A4 的"等待位"都没有出现在 `PLAN.md` §6 的 YAML 示例里。
- 另外 A2 要求"非停车/充电格出度 ≥2"，单向环上的普通格可能天然出度 1，会被误杀。
- 建议：先定 `Cell.kind` 枚举与 `dead_end` 字段，再写校验器；A2 的例外清单写全。

### R5. A6 的"车队密度 / 环并发"没有可计算定义

- "密度 ≤30%" 的分母是什么（可行驶格？环格？）；"环并发 ≤60%" 是"同 tick 在环上的车数 / 环容量"？
- 建议：给出公式与取整方式，否则 24 车 40 格这种阈值无法复现。

## P2 · 影响 M1 实现边界

### R6. 内核零 IO，但 M1 要"YAML→图"

- `PLAN.md` §6 说"内核只读 JSON"，M1 又说"YAML→图"；谁解析 YAML 没写。
- 建议：kernel 只接收已解析的 `LayoutSpec`（纯对象）；YAML/JSON 的读取放在 CLI / app。
  否则 kernel 一旦依赖 SnakeYAML + 文件读取，零 IO 就名存实亡。
- **P1 已按建议落地**：`sim` 模块用 SnakeYAML 解析，kernel 只收 `LayoutSpec`；纯度守卫仍绿。

### R7. I1 的 `max_step` 没有配置入口

- `spec.md` I1 允许"显式声明的 max_step"，但 Layout/Scenario 都没有这个字段。
- 建议：写进 `Scenario.fleet` 或全局常量（第一版直接固定 1，删掉"显式声明"）。
- **P1 已固定为 1**（每 tick 每车最多进一格），暂不暴露配置。

### R8. I8 的电量模型未定义

- 每 tick 掉电还是每移动掉电？充电速率？`low_battery=20` 是字段还是常量？
- 建议：先定 `battery -= move_cost`（每移动 1 格）与 `charge_rate`，再写边界测试 19/20/21。
- **P1 决策**：布局/运动阶段先设 `BATTERY_DRAIN_PER_MOVE=0`（不扣电、不触发充电）；
  低电 20、充电 +5/tick 到 80 的代码保留，M3 恢复为 1 并补 19/20/21 边界测试。

### R9. M3/M4 的"比 M2 基线"不可复现

- "平均等待比 M2 ↓≥30%""makespan 比 M2 ↓≥20%"没有固定基线 commit、scenario、seed。
- 建议：基线写成 `baseline/M2@<commit>` + 场景 + seed，并把数字写进 README；否则每次对比都换基准。

## P3 · 小问题，随手可定

- **R10（已定，2026-12-03）**：`deadlock_count` 取 wait-for 环**首次出现**的事件数（按 tick
  去重）；M3 的紧急清障不计数，避免“清障次数”被误读成死锁。
- **R11**：`spec.md` §5 说 cancelled "断言 0"，但状态机允许 CANCELLED；是 bench 场景禁止取消，还是取消场景单独跑？
- **R12（已定，2026-12-03）**：空场景 `makespan=0`、`throughput=0`、`p95_wait=0`；
  单任务 `makespan=drop-created`，不做分母归一化。

## P3.5 · M3 实施后的补充（2026-12-03）

- **R9 基线**：M2 基线固定为 commit `87d996a`、seed 42、L1/L2/L3/M2 四场景；
  M3 的复跑数字见 `memory/MEMORY.md` §4。当前对比不是严格同 commit 回滚，
  只作趋势参考。
- **M3 范围**：租约让行与紧急清障只对 `fleet == 14` 生效，未推广到 6/10/24 车；
  1000 场景批量验证未做，不能宣称通用死锁消除。
- **R8 首版已实现**：6/10/14 车每移动 2 格 −1%，派单门槛 30、充电到 80；
  充电桩移到左右独立支路（每桩一个队列格），逻辑充电队列 + 在途限流；
  24 车 M2 压力场景不扣电。`BatteryPolicyTest` 覆盖 19/20/21 边界。
  代价：L2/L3 的 p95 等待从 87/111 升到 711/426 tick，已如实记录。
