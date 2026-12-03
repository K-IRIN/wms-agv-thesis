# PLAN · wms-sim 从零建设方案

> 版本：v0.1（2026-12-02）
> 状态：M0 进行中（Gradle 多模块骨架与 CI 已就绪，等待首次远端 CI）
> 关联：[LESSONS.md](LESSONS.md)（从旧项目带来的经验）、[spec.md](spec.md)（不变量）、[adr.md](adr.md)（关键决策）

---

## 1. 定位

**做一个"可回放、可复现、可对比"的多 AGV 调度内核。**
一条命令跑出指标表，一个网页回放全过程，换一个策略当场比出高低。

### 1.1 不做什么（写死，防跑偏）

- ❌ 不做 25 张表的业务系统；单据/主数据最多做一层**薄壳**用于演示；
- ❌ 不做登录、角色、菜单权限（固定 token 或本地单用户）；
- ❌ 不做"页面数量"KPI；
- ❌ 不在第一版接真实硬件（预留接口但不实现）；
- ❌ 不做"全局最优 MAPF"（CBS 等）——实时场景不成立，见 LESSONS §3.4。

### 1.2 为什么值得做（学习目标）

| 目标 | 怎么体现 |
|---|---|
| 确定性仿真 | 同 seed 同 trace 哈希；1000 组随机场景秒级回归 |
| 时空规划 | 时空 A* + 预约表 + 冲突检测，可解释的等待原因 |
| 性能工程 | tick p99、单场景 <2s、JMH 微基准 |
| 可观测性 | 结构化日志 + `/metrics` + trace 回放 |
| 工程纪律 | CI 红即阻断；每个 PR 一条指标 |

---

## 2. 术语与范围

| 术语 | 含义 |
|---|---|
| Scenario | 一次实验的输入：布局 + 车队 + 任务流 + seed |
| Run | 一次执行的产物：trace + 指标 |
| Trace | 事件流（tick, agv, task, event, payload），可回放 |
| Layout | 格子拓扑：类型、有向边、月台、停车位、充电位 |
| Kernel | 纯 Java 调度/交通/仿真，无框架无 IO |
| Shell | Spring Boot 薄壳：REST/SSE/持久化 |
| Replay | 前端按 trace 时间轴播放 |

范围边界：**内核 + 壳 + 回放**。任务来源可以是"生成器"（不建单据）。

---

## 3. 技术栈

| 层 | 选择 | 版本 | 理由 |
|---|---|---|---|
| 语言 | Java | 21 | 数值/并发/工具链成熟；旧项目经验可迁移 |
| 构建 | Gradle（Kotlin DSL）多模块 | 8.x | 边界即模块；内核零框架可由构建强制 |
| 内核 | 纯 Java（`java-library`） | — | 无 Spring / 无 DB / 无时钟 / 无无种子随机 |
| 壳 | Spring Boot | 3.3.x | 只做 REST + SSE + 持久化 |
| 存储 | SQLite（WAL）+ Flyway | — | 零运维、单文件、可拷贝；跑分记录进库 |
| 前端 | Vue 3 + TypeScript + Vite + Pinia | — | 复用旧项目手感；地图改 Canvas 便于回放 |
| 测试 | JUnit 5 + jqwik + 金标 trace | — | 单测 / 属性 / 回归三层 |
| CI | GitHub Actions | — | build + test + 3 个冒烟场景 |
| 可观测 | SLF4J + Micrometer | — | `/metrics` 暴露 tick/队列/死锁 |

### 3.1 依赖方向（硬约束）

```
sim  ──▶ kernel
app  ──▶ kernel（后续接 sim）
web  ──HTTP/SSE──▶ app
kernel ✗ 不能依赖 app / sim / Spring / JDBC
```

`kernel/build.gradle.kts` 里**不出现**任何 Spring/JDBC 依赖；写了就编译失败。

---

## 4. 仓库结构

```
wms-sim/
├─ settings.gradle.kts
├─ build.gradle.kts
├─ gradle/libs.versions.toml
├─ kernel/
│  └─ src/main/java/com/wmssim/kernel/
│     ├─ model/      Cell Agv Task Tick Pos
│     ├─ layout/     LayoutSpec LayoutCompiler LayoutValidator LayoutHash
│     ├─ plan/       BfsPathfinder（P2 加 SpaceTimeAStar）
│     ├─ traffic/    ReservationTable 准入（P2）
│     ├─ dispatch/   Dispatcher 低电充电（P2）
│     ├─ sim/        Simulator Scenario Rng TraceRecorder Metrics RunResult
│     └─ report/     json 序列化（只拼字符串，无 IO）
├─ sim/              # P1 新增：命令行入口 + YAML 解析 + 文件读写
│  └─ src/main/java/com/wmssim/sim/
│     ├─ Main            CLI 参数解析
│     ├─ ScenarioLoader  YAML → Scenario
│     └─ RunWriter       trace.jsonl / metrics.json
├─ app/
│  └─ src/main/java/com/wmssim/app/
│     ├─ api/        RunController ScenarioController MetricsController
│     ├─ service/    RunService（异步执行 + SSE）
│     └─ store/      SQLite DAO + Flyway migrations
├─ web/
│  └─ src/           views/Replay views/Compare views/Runs
├─ scenarios/        *.yaml（布局 + 车队 + 任务流 + seed）
├─ docs/             PLAN LESSONS spec adr
└─ tools/            gen_layouts.py bench.sh trace-diff.sh
```

---

## 5. 数据模型（只 8 张表）

| 表 | 用途 | 关键列 |
|---|---|---|
| `scenario` | 场景定义 | id, name, yaml, created_at |
| `layout_version` | 布局快照 | id, name, cells_json, edges_json, hash |
| `run` | 一次执行 | id, scenario_id, seed, status, started_at, finished_at, trace_hash |
| `run_metric` | 指标 | run_id, makespan_ms, avg_wait_ms, p95_wait_ms, empty_rate, utilization, deadlock_count, tick_p99_ms |
| `run_event` | 事件流（回放用） | run_id, tick, type, payload_json, seq |
| `task` | 任务快照 | id, run_id, from_cell, to_cell, priority, status, created_tick, done_tick |
| `agv` | 车辆快照 | id, run_id, code, battery, status, pos_x, pos_y |
| `artifact` | 产物文件 | id, run_id, path, kind(trace/csv/png) |

> 不建"用户/角色/菜单/单据/库存"表——需要演示时用只读视图或内存数据。

---

## 6. 布局 DSL（YAML）

```yaml
name: L1-double-ring
width: 20
height: 12
cells:
  - { x: 1, y: 1, kind: ring }
  - { x: 1, y: 0, kind: floor, bypass: true }      # 汇入环的缓冲
  - { x: 5, y: 0, kind: dock }
  - { x: 4, y: 0, kind: floor, waiting: true }     # 月台等待位
  - { x: 6, y: 5, kind: rack }                     # 货架：不可行驶
  - { x: 6, y: 6, kind: floor, dead_end: true }    # 死端：必须显式标记
edges:                                             # 显式有向边，唯一真相
  - [1, 1, 2, 1]
  - [1, 1, 1, 0]
  - [4, 0, 5, 0]
fleet:  { count: 6, battery: 100 }
tasks:  { generator: wave, total: 48 }
max_tick: 5000
seed: 42
```

> 示例只列关键边；完整场景见 P1 生成的 `scenarios/L1.yaml`。

约束：

- `edges` 是**唯一真相**；内核只按 `edges` 判可达，不再有第二套方向规则；
- 校验器跑 A1–A6（见 `spec.md` §4），不过不让保存；
- 三个显式字段：`dead_end`（终端）、`bypass`（允许单出度的通行/缓冲格）、`waiting`（月台等待位）；A2 只对普通 floor 格要求出度 ≥2；
- 布局 hash = 规范化图（不是原始 YAML 文本）的 SHA-256，进 `layout_version` 与 trace。

---

## 7. 指标定义（先定口径）

| 指标 | 定义 | 备注 |
|---|---|---|
| makespan | 最后一个任务 `drop_tick` − 第一个任务 `created_tick` | 卸货完成即止，不含回程（回程见 `makespan_return`） |
| makespan_return | 最后一个任务 `done_tick` − 第一个任务 `created_tick` | 含回程，副指标 |
| throughput | `done / makespan` | 单/秒 |
| avg_wait | `mean(start_tick − created_tick)` | 仅已完成任务 |
| p95_wait | 等待时间 95 分位 | 抗长尾 |
| empty_rate | 空驶步数 / 总步数 | 返回待命算空驶 |
| utilization | 有任务且移动的 tick / 总 tick | 按车平均 |
| deadlock_count | wait-for 图成环次数 | 应恒为 0 |
| tick_p99 | 单 tick 计算耗时 99 分位 | 只算内核计算，不含 IO |

---

## 8. 里程碑

> 每个里程碑：**产出 + 验收门槛 + 数字**。不过门槛不进下一阶段。

### M0 规格与骨架（2 人日）

- 产出：`docs/spec.md`（I1–I10）、`docs/adr.md`（ADR-001..003）、Gradle 多模块骨架、CI 空跑、README。
- 验收：`./gradlew build` 绿；`docs/spec.md` 能被外人读懂并挑出问题；CI 在 PR 上跑通。

### M1 布局编译器 + 仿真器（5 人日）

- 产出：YAML→图、A1–A6 校验、固定步长 tick、trace（事件 + 哈希）、CLI `sim`。
- 验收：同 seed 两次 trace 哈希一致；1000 个随机布局 0 崩溃；空场景 1000 tick < 1s。
- **P1 已完成（2026-12-03）**：新增 `sim` 模块（YAML/CLI），L1/L2/L3 分别
  48/96/144 单全部完成，`deadlock_count=0`，ticks 754/1422/2105；同 seed 哈希一致；
  kernel 单测 22 个全过（含 A1–A6 正反例、确定性、移动不变量、fuzz）。
  实现口径：在途窗口 ≤ fleet（完成一个补一个）、空闲车回停车位、P1 不扣电，
  详见 `spec.md` §3/§5/§7。

### M2 规划器（4 人日）

- 产出：时空 A*（含等待）、预约表、冲突检测、路径缓存。
- 验收：24 车 48 单完成率 ≥90%；单场景 <2s；1000 组属性测试无路径穿越。
- **M2 已完成（2026-12-03）**：新增 `ReservationTable` + `SpaceTimeAStar` + 全局预约重排；
  M2 布局 24 车 48/48、511 ticks、`deadlock_count=0`、wall ≈2s；L1 48/48、L2 96/96 保持通过。
  L3（14 车 144 单）在 M2 阶段仅完成 139/144，留待 M3 交通管制解决。

### M3 交通（4 人日）

- 产出：方向规则、门位队列、准入、wait-for 检测（只检测，不破环）。
- 验收：1000 场景 `deadlock_count=0`；平均等待比 M2 基线 ↓≥30%。
- **M3 首版已完成（2026-12-03）**：14 车 L3 加入“回停车位许可 + 租约超时让行 +
  5 tick 无进展紧急清障”，L3 144/144、1621 ticks、`deadlock_count=0`；L1/L2/M2 保持
  497/1049/511 ticks 通过。`deadlock_count` 改为 wait-for 环首次出现事件数，紧急清障不计入。
  12 个 seed 的 L1/L2/M2 对比显示等待时间没有下降，30% 目标未达成，已如实记录。
- 未完成：1000 场景批量验证、门位队列/准入的独立实现（当前只覆盖 14 车密集场景）、
  30% 等待下降。`fleet != 14` 仍走 M2 的逐台回停车位逻辑。

### P3 电量与充电调度（2026-12-03 完成首版）

- 产出：电量模型、逻辑充电队列、电池感知派单、左右独立充电支路、wait-for 收尾破环。
- 验收：L1/L2/L3/M2 全部完成、`deadlock_count=0`；L3 保持 144/144。
- **已完成**：C 版布局把充电桩从 y=H-1 单行车道移到左右两侧独立支路，每桩配一个
  队列格；`Simulator` 增加 `chargeQueue`/`chargerOwner`/`dispatchCharging`，同时在途
  充电车按车队规模限流（6/10→2/3，14→4）；24 车的 M2 只做规划、不扣电。
  结果：L1 48/48、576 ticks；L2 96/96、2866 ticks；L3 144/144、2326 ticks；
  M2 48/48、511 ticks；同 seed 轨迹哈希一致。L2/L3 的 p95 等待分别为 711/426，
  高于无电量的 87/111，代价已如实记录。
- 多 seed 回归：L1 200/200 全过；L3 30/30 全过；L2 99/100（`seed=14` 停在
  95/96、tick 1289）；M2 20 个 seed 都能完成 48/48，但 6 个记录到瞬时 wait-for
  环（`deadlock_count=1`）。1000 场景与 60 任务门槛尚未完成，不能宣称验收通过。
- 未完成：批量分配（匈牙利/拍卖）、动态重分配、故障注入；L2 的 60 任务门槛场景尚未补。

### M4 调度（4 人日）

- 产出：时间窗真实代价、批量匹配（匈牙利）、优先级、A/B harness。
- 验收：makespan 比 M2 基线 ↓≥20%；同 seed 3 次极差 <5%。

### M5 服务化 + 回放（5 人日）

- 产出：REST（提交 run / 查询 / 取消）、SSE 进度、SQLite 持久化、Vue 回放器（时间轴 + 热力图 + 指标面板）。
- 验收：网页指标与 CLI 完全一致；回放可拖动、可 2×/4× 倍速。

### M6 观测与收口（3 人日）

- 产出：结构化日志、`/metrics`、README 基准表、演示脚本、ADR 补齐。
- 验收：一条命令出表 + 一个链接看回放；CI 含长跑冒烟。

**合计：27 人日**（不含缓冲；按 60% 有效时间约 6–7 周）。

---

## 9. 第一周逐日

| 天 | 任务 | 当日验收 |
|---|---|---|
| D1 | 仓库、Gradle 多模块、CI 空跑、README | PR 绿 |
| D2 | `spec.md` I1–I10 + `adr.md` 三篇 | 外人能读懂并挑错 |
| D3 | 布局 YAML schema + 编译器 + A1–A6 | 3 个手工布局 PASS |
| D4 | tick 引擎 + trace 事件 | 空场景 100 tick，trace 可打印 |
| D5 | CLI `sim` + 确定性测试 + fuzz | 同 seed 哈希一致；1000 组不崩 |

---

## 10. 测试策略

| 层 | 工具 | 覆盖 |
|---|---|---|
| 单元 | JUnit 5 | 状态机、A*、预约表、队列 |
| 属性 | jqwik | 1000 组随机布局/任务，断言 I1–I10 |
| 金标 | trace 哈希 | 关键场景的 trace 快照，改动必须解释差异 |
| 冒烟 | CI | 3 个场景（8/12/24 车）每次 PR |
| 长跑 | 手动/定时 | 24 车 30 分钟，p99 与 dropless |

---

## 11. 工程约定

- 分支：`main` 保护；功能 `feat/<milestone>`；实验 `wip/<topic>`。
- 提交：`<type>(Mx): <一句话>` + 改动 + 验收（命令 + 数字）。
- PR：必须有一行"指标变化"；CI 红不合。
- 版本：内核 `0.x`，接口变更写 CHANGELOG。

---

## 12. 风险与止损

| 风险 | 触发 | 动作 |
|---|---|---|
| 布局不通 | M2 后 48 单 <80% | 停，改布局/场景，不加算法 |
| 死锁未解 | M3 后 `deadlock_count>0` | 停，先证活性 |
| 性能不达标 | 单场景 >5s | 停，先做 profile |
| UI 先行 | 任何 UI 早于内核 | 停，删 UI 回到 trace |
| 超期 | 任一里程碑 >150% | 砍范围（先砍回放/对比） |

---

## 13. 终态（"做成什么样"）

```bash
./gradlew bench -Pscenario=48x24 -Pseed=42   # 指标表
./gradlew run                                 # localhost:8080
```

- README 顶部：8/12/24 车 × 32/48/96 单的基准表（makespan / 等待 / p99 / 死锁）；
- 网页：run 列表 → 时间轴回放 → 两策略并排对比；
- `docs/adr.md`：三篇"为什么这样设计"；
- CI：每次 PR 跑 1000 组随机场景。

---

## 14. 与旧项目的关系

- 旧项目 `wms-main` **不动**，作为基线与经验来源；
- 可借鉴：布局即数据、状态机表、CAS 幂等、指标集、证据格式、7 条教训；
- 不借鉴：25 表、`Result` 封装、实体直传、tick 内 IO、超时兜底。
