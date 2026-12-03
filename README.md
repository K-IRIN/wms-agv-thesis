# 多AGV协同调度毕设 · 工作目录

> 本科毕设《面向中小型仓库的多AGV协同调度系统的设计与实现》
> 仓库：<https://github.com/K-IRIN/wms-agv-thesis>（`main`）
> 这是一个**自包含**的目录：方案、记忆、18 条参考文献、可运行的 P1/M2/M3 代码都在这里。

## 先读什么

1. **[memory/MEMORY.md](memory/MEMORY.md)** —— 项目记忆：前两次项目、已定决策、环境坑、R1–R12、下一步。先读这一份。
2. **[docs/THESIS.md](docs/THESIS.md)** —— 主方案：系统边界、架构、算法、场景、实验、论文大纲。
3. **[docs/REFERENCES.md](docs/REFERENCES.md)** —— 18 条已更正文献与逐条使用建议。
4. 需要细节时再查：[docs/spec.md](docs/spec.md)（不变量/状态机/trace）、[docs/PLAN.md](docs/PLAN.md)（里程碑/验收）、[docs/LESSONS.md](docs/LESSONS.md)（旧项目教训）、[docs/adr.md](docs/adr.md)（关键决策）、[docs/REVIEW-M0.md](docs/REVIEW-M0.md)（已拍板 + 待定问题）。

## 这套方案是什么

**薄壳系统（11 张表）+ 纯 Java 调度内核 + 可复现的仿真对比实验。**

- 后端：Spring Boot 3.3.7 薄壳（REST/SSE/SQLite），调度逻辑全在 `kernel`；
- 内核：布局、分配、A*+预约、交通管制、死锁、充电、trace，零 IO、零框架、固定 tick、seed 注入；
- 前端：Vue 3 + TS + Vite + Canvas，做监控、回放、对比；
- 实验：3 布局 × 3 车队 × 3 任务量 × 5 seeds；B1/B2/B3 基线；消融；不编数据。

## 目录

```text
wms-agv-thesis/
├─ README.md
├─ memory/MEMORY.md
├─ docs/                  # 方案与规格
├─ memory/MEMORY.md
├─ references/            # 参考文献核查报告（docx）
├─ kernel/                # 纯 Java 调度内核（布局/校验/寻路/仿真/trace）
├─ sim/                   # 仿真 CLI：YAML 场景 → trace.jsonl + metrics.json
├─ scenarios/             # L1–L3 场景 YAML（由 sim 生成，可复现）
├─ app/                   # Spring Boot 薄壳（M0 health 接口）
├─ gradle/ gradlew*       # Gradle 8.11.1 wrapper
├─ build.gradle.kts
├─ settings.gradle.kts
└─ .github/workflows/ci.yml
```

## 快速构建

```bat
.\gradlew.bat --no-daemon build
.\gradlew.bat :sim:run --args="--preset L1 --seed 42 --out runs/L1-42"
.\gradlew.bat :sim:run --args="--scenario scenarios\L1.yaml --seed 42 --out runs/L1-yaml"
```

健康检查：`http://127.0.0.1:8080/api/health`。

> 当前 P2（规划+交通）与 P3 电量/充电首版已跑通：L1/L2/L3/M2 分别 48/96/144/48 单全部完成，
> `deadlock_count=0`，同 seed 两次 trace 哈希一致。充电桩在左右两条独立支路上，每桩带队列格；
> 24 车的 M2 只验证规划、不扣电。
> 若 Gradle 报 `native-platform.dll` 加载失败，把 `GRADLE_USER_HOME` 指到本目录内再试：
> `set GRADLE_USER_HOME=%CD%\.tmp\gradle-home`。

## 仿真（P1 + P2 + P3）

```bat
:: 内置预设，直接跑（L1/L2/L3/M2）
.\gradlew.bat :sim:run --args="--preset L3 --seed 42 --out runs/L3-42"

:: 从 YAML 跑（与预设同哈希）
.\gradlew.bat :sim:run --args="--scenario scenarios\M2.yaml --seed 42 --out runs/M2-yaml"

:: 多 seed 批量（不写 trace，只汇总）
.\gradlew.bat :sim:run --args="--preset L1 --seed 1 --seeds 1000 --max-tick 30000"

:: 重新生成场景 YAML
.\gradlew.bat :sim:run --args="--emit-presets scenarios"
```

每次运行写两个文件：`trace.jsonl`（逐 tick 事件，哈希可复现）与 `metrics.json`
（完成数、makespan、p95 等待、死锁、冲突等待等）。当前结果（seed 42）：
L1 48/48（576 ticks）、L2 96/96（2866 ticks）、L3 14 车 144/144（2326 ticks）、
M2 24 车 48/48（511 ticks），`deadlock_count=0`，同 seed 哈希一致。

**已知边界**：P3 的充电队列把 L2/L3 的 p95 等待从 87/111 拉到 711/426 tick，代价已记录；
P3 只覆盖电量与充电，批量分配、动态重分配、故障注入仍未做；M2 的 24 车场景不扣电。
多 seed 回归：L1 200/200、L3 30/30 全过，L2 99/100（seed 14 停在 95/96），M2 20 个 seed
都能完成 48/48，但其中 6 个记录到瞬时 wait-for 环（`deadlock_count=1`）；1000 场景尚未完成。
`--seeds 1000` 目前跑的是 L1；L2/L3 的多 seed 批量仍建议用脚本循环。

## 现在该做什么

1. R1–R4 已拍板并回写（见 [docs/REVIEW-M0.md](docs/REVIEW-M0.md) 的“已拍板”）。
2. 开题报告按用户决定**不写**，跳过。
3. P3 电量/充电首版已跑通；下一步补 1000 场景批量、L2 10 车/60 任务门槛，再做批量分配、
   动态重分配与故障注入，然后进入 P4 系统壳。

## 边界（论文里要写清楚）

- 没有真实仓库：布局是文献启发的抽象布局，订单是仿真数据；不冒充真实实测。
- 不接真实 AGV 硬件；不做完整 WMS；不做全局最优 MAPF。
- 本科毕设不要求算法理论创新，要求系统闭环、实验可复现、论文自圆其说。
