# 多AGV协同调度毕设 · 工作目录

> 本科毕设《面向中小型仓库的多AGV协同调度系统的设计与实现》
> 这是一个**自包含**的目录：方案、记忆、18 条参考文献、M0 代码骨架都在这里。

## 先读什么

1. **[memory/MEMORY.md](memory/MEMORY.md)** —— 项目记忆：前两次项目、已定决策、环境坑、R1–R12、下一步。先读这一份。
2. **[docs/THESIS.md](docs/THESIS.md)** —— 主方案：系统边界、架构、算法、场景、实验、论文大纲。
3. **[docs/REFERENCES.md](docs/REFERENCES.md)** —— 18 条已更正文献与逐条使用建议。
4. 需要细节时再查：[docs/spec.md](docs/spec.md)（不变量/状态机/trace）、[docs/PLAN.md](docs/PLAN.md)（里程碑/验收）、[docs/LESSONS.md](docs/LESSONS.md)（旧项目教训）、[docs/adr.md](docs/adr.md)（关键决策）、[docs/REVIEW-M0.md](docs/REVIEW-M0.md)（待拍板问题）。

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
├─ references/            # 参考文献核查报告（docx）
├─ kernel/                # 纯 Java 调度内核（M0 骨架）
├─ app/                   # Spring Boot 薄壳（M0 health 接口）
├─ gradle/ gradlew*       # Gradle 8.11.1 wrapper
├─ build.gradle.kts
├─ settings.gradle.kts
└─ .github/workflows/ci.yml
```

## 快速构建

```bat
.\gradlew.bat --no-daemon build
.\gradlew.bat run
```

健康检查：`http://127.0.0.1:8080/api/health`。

> 当前是 M0 骨架：能编译、能起服务；业务接口、数据库、前端还没做。
> 若 Gradle 报 `native-platform.dll` 加载失败，把 `GRADLE_USER_HOME` 指到本目录内再试。

## 现在该做什么

1. 先定 [docs/REVIEW-M0.md](docs/REVIEW-M0.md) 的 **R1–R4**（trace 哈希、p95、DONE 位置、布局 DSL 字段）。
2. 写开题报告：按 [docs/THESIS.md](docs/THESIS.md) 第 13 节的 7 段结构。
3. 进 P1：布局模型 + A1–A6 + tick + AGV 运动 + trace，先把 L1–L3 跑起来。

## 边界（论文里要写清楚）

- 没有真实仓库：布局是文献启发的抽象布局，订单是仿真数据；不冒充真实实测。
- 不接真实 AGV 硬件；不做完整 WMS；不做全局最优 MAPF。
- 本科毕设不要求算法理论创新，要求系统闭环、实验可复现、论文自圆其说。
