# MEMORY · 多AGV协同调度毕设（项目记忆）

> 这份文件是“带过来的记忆”：把前两次项目、这次对话里的关键决策、环境坑、未决问题和下一步都压缩在这里。
> 新会话/新同学先读这一份，再读 [../docs/THESIS.md](../docs/THESIS.md) 和 [../docs/REFERENCES.md](../docs/REFERENCES.md)。
> 最后更新：2026-12-03。

---

## 1. 一句话目标

完成本科毕设《**面向中小型仓库的多AGV协同调度系统的设计与实现**》：
**薄壳系统（11 张表）+ 纯 Java 调度内核 + 可复现的仿真对比实验 + 一篇 7 章论文**。

不要求算法理论创新；要求题目—系统—实验—论文闭环，能演示、能复现、能自圆其说。

---

## 2. 硬约束（用户明确说过）

- **本科毕设，无额外要求**：不追顶会/新算法，工作量与闭环优先。
- **忽略时间**：不排具体日期，按 P0–P6 阶段推进。
- **没有真实仓库**：布局用文献启发的抽象布局，订单/任务用仿真数据；论文必须写明“仿真研究”边界，不能冒充真实仓库实测。
- **参考文献用指定的 18 条**：来源 `references/参考文献核查报告（智能仓储管理系统WMS开题报告）.docx`；以 `docs/REFERENCES.md` 的更正版为准。
- 不接真实 AGV 硬件；不做完整 WMS；不做全局最优 MAPF。
- 现有 `wms-sim` 的 M0 骨架保留，不推倒重来。

---

## 3. 两次前史（为什么是现在这个方案）

### 3.1 第一次：`D:\Desktop\wms-main`（完整 WMS）

- 25 张表、Spring Boot + Vue 的完整仓储系统；业务全，但调度是黑盒，指标说不清。
- 布局迭代：v2 只有 11–14/48 单完成；v4+R2 到 47/48，breaks 14。
- 关键教训：
  - 单宽走廊必然对头，不能靠“加车”解决；
  - 死端货架房会互堵；
  - 停车带出口不能和月台入口同列；
  - 门位要队列，不要靠超时；
  - 寻路与执行规则必须同源（680 条边写 JSON 后“规划能走、执行不走”才消失）；
  - 准入控制要早于寻路；
  - 死锁要预防，不要事后破环；
  - 批量匈牙利只有代价矩阵真实才有意义（用曼哈顿距离会 169s vs 40s）；
  - 低电 `≤20% 不派单 + 自动回充` 才闭环。

### 3.2 第二次：`D:\Desktop\wms-sim`（纯内核）

- 只做“可回放、可复现、可对比”的多 AGV 调度内核；M0 已建 Gradle 多模块骨架、`Tick`、纯度守卫、health 接口、CI。
- 问题：太“内核”，撑不起“系统”二字；本科毕设需要有数据库、界面、演示。
- 结论：**取中间路线**——薄壳系统 + 强调度内核 + 实验平台。

### 3.3 现在：毕设方案

- 业务薄：只做布局、任务、AGV、调度、交通、充电、仿真、回放、对比。
- 调度厚：分配、路径、交通、死锁、充电都要能解释。
- 实验真：基线、消融、规模、功能/性能测试；同 seed 可复现。

---

## 4. 当前状态（2026-12-03）

- `D:\Desktop\wms-sim`：M0 骨架可构建；**未 commit**；只改过 README 和 docs。
- `D:\Desktop\wms-agv-thesis`：本文件夹，已复制方案、参考文献、M0 代码骨架。
- **远程仓库**：<https://github.com/K-IRIN/wms-agv-thesis>（`main`）；`cbff803`（M0）、`6fa9ec1`（文档决定）、`24423b4`（P1 代码）、`667f66b`（P1 文档）、`f07c4cc`（P1 收尾）、`87d996a`（M2）、`c7b49af`（M3）已推送，CI 绿；本目录已 `git init`。
- **用户决定（2026-12-03）**：不写开题报告；R1–R4 已拍板并回写文档；P1/P2 已完成；M3 首版已跑通。
- 论文方案 v1.0 已写完：`docs/THESIS.md`（14 节，约 3 万字节）。
- 参考文献已更正：`docs/REFERENCES.md`（18 条 + 可选第 19 条）。
- **P1 已完成（2026-12-03，已提交推送）**：新增 `sim` 模块；L1/L2/L3 48/96/144 单全部完成、
  `deadlock_count=0`、ticks 754/1422/2105；同 seed 哈希一致；kernel 22 个单测全过；
  `scenarios/L1–L3.yaml` 已生成。尚未跑任何对比实验；论文里没有编造数据。
- **P2/M2 已完成（2026-12-03，已提交 `87d996a`）**：新增 `ReservationTable` + `SpaceTimeAStar` +
  全局预约重排、空间缓冲让行、在途窗口；L1 48/48（497 ticks）、L2 96/96（1049）、
  M2 24 车 48/48（511，约 2s），`deadlock_count=0`，同 seed 哈希一致；新增
  `M2AcceptanceTest`。L3 14 车 144 单在当时停在 139/144。
- **M3 首版已完成（2026-12-03，已提交 `c7b49af`）**：14 车 L3 加“回停车位许可 + 租约超时让行 +
  5 tick 无进展紧急清障”，L3 144/144（1621 ticks）、`deadlock_count=0`；L1/L2/M2 保持
  497/1049/511。`deadlock_count` 改为 wait-for 环首次出现事件数；12 seed 对比显示
  等待时间未下降，30% 目标未达成；租约/清障只对 `fleet == 14` 生效。
- **P3 电量/充电首版（2026-12-03，未提交）**：C 版布局把充电桩移到左右两条独立支路，
  每桩一个队列格；新增逻辑充电队列、电池感知派单、在途限流、收尾破环。
  seed 42：L1 48/48（576）、L2 96/96（2866）、L3 144/144（2326）、M2 48/48（511），
  `deadlock_count=0`，同 seed 哈希一致；L2/L3 p95 等待升到 711/426（代价）。
  M2 24 车只验证规划、不扣电；电量模型覆盖 6/10/14 车（每 2 格 −1%）。
  `--seeds N` 已加到 sim CLI，可做多 seed 汇总。
  多 seed：L1 200/200、L3 30/30 全过；L2 99/100（seed 14 停在 95/96）；M2 20 个
  seed 都完成 48/48，但 6 个记录到瞬时 wait-for 环（`deadlock_count=1`）。
  1000 场景与 L2 60 任务门槛未完成，P3 只算“首版”，不能宣称验收通过。

---

## 5. 已定决策

### 5.1 系统

- 架构：Vue3 + TS ↔ REST/SSE ↔ Spring Boot 薄壳 ↔ 纯 Java kernel ↔ SQLite。
- kernel 零 IO、零框架、固定 tick、seed 注入；同 scenario+seed 的 trace SHA-256 一致。
- 数据库 11 张表：
  `layout`、`map_node`、`map_edge`、`station`、`agv`、`task`、`task_event`、`run`、`run_metric`、`trace_event`、`strategy`。
- 技术栈：Java 21、Gradle 8.11.1、Spring Boot 3.3.7、SQLite 3.45.3.0、Flyway 10.10.0、Jackson 2.17.3、SnakeYAML 2.2、JUnit 5.10.5、jqwik 1.8.5、Vue 3.5、Vite、Pinia、ECharts、Canvas 2D。
- 部署：单 jar + 浏览器；SQLite 单文件；不依赖外部服务。

### 5.2 算法

- 布局：YAML/JSON 有向图；节点类型 INTERSECTION/AISLE/DEPOT/PICK/DROP/BUFFER/WAIT/CHARGER/PARK/DEAD_END；A1–A6 校验；布局哈希进 trace。
- 分配：候选过滤（空闲、电量>20%、非故障、距离阈值）+ 多因子成本：
  `w1*dist(a,pick) + w2*dist(pick,drop) + w3*congestion + w4*battery_risk + w5*deadline + w6*turns`；
  拍卖/贪心 + 2-opt；新任务/取消/故障/低电触发重分配。
- 路径：时间维 A* + 预约表；冲突按“等待 → 改道 → 降级”消解；载货/截止期/先申请优先。
- 交通：货架巷道单向；双向主通道方向令牌；路口资源锁；准入控制；wait-for 图检测环，恢复只兜底。
- 充电：≤20% 不接单、自动去最近可用充电桩；80% 可复接单；收工充到 100%。

### 5.3 场景与实验

- 布局（1 格≈1m）：
  - L1 20×12，6 车，2 月台，2 充电桩；
  - L2 30×16，10 车，2 月台，4 充电桩；
  - L3 40×20，14 车，3 月台，6 充电桩。
- 任务：200 SKU、ABC 分布、订单 1–5 行、拣选:上架=8:2、紧急 10%、泊松到达、5 个 seed。
- 基线：
  - B1 随机分配 + Dijkstra + 无协调；
  - B2 最近空闲车 + A* + 简单停等；
  - B3 本文：多因子拍卖 + 时空预约 + 死锁预防。
- 指标：完成率、makespan、平均等待、平均行驶距离、冲突次数、死锁次数、充电等待、决策耗时 p50/p95、实时因子。
- 消融：去拥堵项、去电量项、去预约表、拍卖换贪心。
- 主实验 3 布局 × 3 车队 × 3 任务量 × 5 seeds；每策略 135 次，三策略 405 次。

### 5.4 论文

- 7 章约 1.95 万字：绪论 / 相关技术 / 需求分析 / 系统设计 / 系统实现 / 实验与测试 / 总结与展望。
- 14 张图 + 10 张表；写作顺序先第 3、4 章，最后第 1 章。
- 三个“工程特色”而非“理论创新”：
  1. 面向中小仓单宽/双向通道的布局约束与校验；
  2. 任务—路径—交通一体化协同；
  3. 可复现、可回放的策略对比平台。

### 5.5 参考文献

- 18 条全部真实；直接支撑调度的是 [4][5][7][15][16][17][18]。
- 背景用 [1][2][4][5][6][10]；工程用 [8][9][11]–[14]；仿真用 [17][18]。
- 更正：`[3]` 机械工业 2017；`[12]` 2019；`[13]` 2024；`[15]` 2024, 12(1):9；`[18]` 2024, 92(4):975-1005；`[2]` 页码 117-118；`[10]` 无页码用 DOI。
- 可选第 19 条（何琴 2023）仅在学校要求中文期刊比例时加，不打乱原编号。

---

## 6. 环境与命令（Windows）

- Java：21.0.12，`JAVA_HOME=C:\Users\16134\.jdks\jdk-21.0.12`。
- Gradle：8.11.1（wrapper）；Node 24.18.0 / npm 11.16.0 / pnpm 12.5.1。
- 构建：
  ```bat
  set GRADLE_USER_HOME=%CD%\.tmp\gradle-home
  .\gradlew.bat --no-daemon build
  .\gradlew.bat :sim:run --args="--preset L1 --seed 42 --out runs/L1-42"
  .\gradlew.bat :sim:run --args="--emit-presets scenarios"
  ```
  health: `http://127.0.0.1:8080/api/health`。
- 若 Gradle 报 `Failed to load native library 'native-platform.dll'`：把 `GRADLE_USER_HOME` 指到工作区内（如 `.tmp\gradle-home`），或直接用默认目录重试。
- 网络：Maven Central / Gradle Plugin Portal / npm 可达，但慢且间歇；JVM 下载偶发超时，可加 `-Djava.net.preferIPv4Stack=true`。
- SQLite：`sqlite-jdbc:3.45.3.0` 约 13.5MB；Flyway 10.10.0 的 SQLite 支持在 `flyway-core` 内，**不要**找 `flyway-database-sqlite`（Central 404）。
- 前端：Vue 3.5.46、Vite 8.4.1、`@vitejs/plugin-vue` 6.1.1；TypeScript 锁 5.9，不要用 latest（7.0.2 太新）。
- M0 测试坑：`@SpringBootTest` 会因 Mockito self-attach 失败；现有测试用 `SpringApplicationBuilder(...).web(NONE)` + standalone MockMvc，不要改回去。
- Git：远程 `main` 已到 `667f66b`（P1 代码 + 文档），CI 绿；`gradlew` 已 `chmod +x`（100755）；提交到 Linux CI 前不要再改回 644。
- 旧项目 `D:\Desktop\wms-main` 只读参考，不要改。

---

## 7. 未决问题（先定前 4 个）

来自 `docs/REVIEW-M0.md`：

1. **R1（P0，已拍板）**：trace 只留确定性字段；`TICK_END.ms`/耗时只进 metrics。
2. **R2（已拍板）**：等待分位统一 p95，tick 耗时统一 p99。
3. **R3（已拍板）**：保留 8 态；`makespan` 用 drop_tick，`makespan_return` 含回程。
4. **R4（已拍板）**：DSL 加 `dead_end`/`bypass`/`waiting`；A2 只约束普通通行格。
5. R5：A6 密度/环并发口径（P1 暂定 30%/60%）。
6. R6（P1 已落地）：YAML 解析放 `sim`，kernel 只收 `LayoutSpec`。
7. R7（P1 已落地）：每 tick 每车最多一步，固定 1，不暴露配置。
8. R8（已实现首版）：每 2 格 -1%，低电/30% 门槛入队，充到 80 复接单；24 车 M2 不扣电，19/20/21 边界测试已有 `BatteryPolicyTest`。
9. R9（已定）：M2 基线固定 `87d996a` + seed 42 + L1/L2/L3/M2 四场景。
10. R10（已定）：`deadlock_count` = wait-for 环首次出现事件数（按 tick 去重），清障不计。
11. R11：`cancelled` 断言 0 与 CANCELLED 状态冲突。
12. R12（已定）：空场景 makespan/throughput/p95 均为 0；单任务不做分母归一化。

---

## 8. 下一步（P0–P6）

| 阶段 | 做什么 | 验收 |
|---|---|---|
| P0 | 定 R1–R4（开题报告不写） | ✅ 2026-12-03 已拍板并回写 |
| P1 | 布局模型 + A1–A6 + tick + AGV 运动 + trace | ✅ L1–L3 全完成、deadlock=0、同 seed 哈希一致 |
| P2 | 时空 A* + 预约表 + 冲突检测 | ✅ L1/L2/M2 通过；L3 移 M3 |
| P3 | 分配 + 充电 + 动态重分配 | 电量/充电首版 ✅；L2 10 车/60 任务与批量分配待做 |
| M3 | 交通管制 + 死锁恢复 | ✅ L3 144/144、deadlock=0；30% 等待下降未达成 |
| P4 | 数据库 + REST/SSE + 前端 + 回放 + 对比 | 端到端可演示 |
| P5 | 基线/消融/规模/功能/性能实验 | 指标表与图可导出、可复现 |
| P6 | 论文、图表、演示视频、PPT | 定稿/答辩 |

> 先做 P1，不要先铺前端；P2/P3 决定论文核心；P4 是“系统”载体；P5 决定论文厚度。

---

## 9. 文件地图

```text
wms-agv-thesis/
├─ README.md                  # 入口与阅读顺序
├─ memory/MEMORY.md           # 本文件：记忆、决策、坑、下一步
├─ docs/
│  ├─ THESIS.md               # 主方案（先读）
│  ├─ REFERENCES.md           # 18 条更正文献
│  ├─ PLAN.md                 # 工程里程碑与验收
│  ├─ LESSONS.md              # 两次项目的经验与数字
│  ├─ spec.md                 # 不变量/状态机/指标/trace
│  ├─ adr.md                  # 布局即数据/确定性/先 trace
│  └─ REVIEW-M0.md            # R1–R12 待拍板
├─ references/
│  └─ 参考文献核查报告….docx
├─ kernel/ app/ sim/          # kernel 内核 + Spring 壳 + 仿真 CLI
├─ scenarios/                 # L1–L3 场景 YAML
├─ gradle/ …                  # Gradle 8.11.1 wrapper
└─ .github/workflows/ci.yml
```

---

## 10. 一句话交接

> R1–R4 已拍板、P1/P2 已提交、M3 首版已跑通（L1/L2/M2/L3 全部完成，L3 144/144）；M3 代码未提交，下一步补 M3 提交与推广/测试。所有实验同 seed、同布局、同任务，结果只从程序里出。

