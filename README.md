# 多AGV协同调度毕设 · 工作目录

> 本科毕设《面向中小型仓库的多AGV协同调度系统的设计与实现》
> 仓库：<https://github.com/K-IRIN/wms-agv-thesis>（`main`）
> 这是一个**自包含**的目录：方案、记忆、18 条参考文献、可运行的 P1/M2 代码都在这里。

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

> 当前 P2（M2 规划器）已跑通：L1/L2/M2 分别 48/96/48 单全部完成，`deadlock_count=0`，
> 同 seed 两次 trace 哈希一致。L3（14 车 144 单）仍会死锁，见下方“已知问题”。
> 若 Gradle 报 `native-platform.dll` 加载失败，把 `GRADLE_USER_HOME` 指到本目录内再试：
> `set GRADLE_USER_HOME=%CD%\.tmp\gradle-home`。

## 仿真（P1 + M2）

```bat
:: 内置预设，直接跑（L1/L2/L3/M2）
.\gradlew.bat :sim:run --args="--preset M2 --seed 42 --out runs/M2-42"

:: 从 YAML 跑（与预设同哈希）
.\gradlew.bat :sim:run --args="--scenario scenarios\M2.yaml --seed 42 --out runs/M2-yaml"

:: 重新生成场景 YAML
.\gradlew.bat :sim:run --args="--emit-presets scenarios"
```

每次运行写两个文件：`trace.jsonl`（逐 tick 事件，哈希可复现）与 `metrics.json`
（完成数、makespan、p95 等待、死锁、冲突等待等）。M2 规划器结果：
L1 48/48（497 ticks）、L2 96/96（1049 ticks）、M2 24 车 48/48（511 ticks，约 2 s），
`deadlock_count=0`，同 seed 哈希一致。

**已知问题**：L3（14 车 / 144 单）在 14 车环网下会死锁，当前降级为 BFS 贪心后
停在 139/144；M2 规划器尚未覆盖该规模，后续在 M3 的交通管制里解决。

## 现在该做什么

1. R1–R4 已拍板并回写（见 [docs/REVIEW-M0.md](docs/REVIEW-M0.md) 的“已拍板”）。
2. 开题报告按用户决定**不写**，跳过。
3. M2 已完成；下一步 M3：交通管制 + 死锁预防，重点修 L3 的 14 车死锁。

## 边界（论文里要写清楚）

- 没有真实仓库：布局是文献启发的抽象布局，订单是仿真数据；不冒充真实实测。
- 不接真实 AGV 硬件；不做完整 WMS；不做全局最优 MAPF。
- 本科毕设不要求算法理论创新，要求系统闭环、实验可复现、论文自圆其说。
