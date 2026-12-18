# JFR 对照工具

本目录包含 Helios 与 Embeddium 性能基线共用的 JFR 采样代码和离线分析器。

## 组成

- `net/vulkanmod/baseline/JfrRecorder.java`：由两套客户端探针共用，在世界加载并稳定后启动记录，在正式采样结束后停止。
- `JfrAnalyzer.java`：使用 JDK 17 的 `jdk.jfr.consumer` API 读取记录，只分析 `SAMPLE_START` 到 `SAMPLE_STOP` 之间的窗口。
- Embeddium 的 `GlGpuTimerProbe` 与 `GameRendererGpuTiming` 仅用于独立 GPU 计时运行，不参与普通 JFR 基线。
- `COMPARISON-2026-12-15.md`：2026-12-15 的同机器、同存档、同设置对照报告。
- `COMPARISON-2026-12-16.md`：2026-12-16 早期提交的同场景对照报告，包含 native 调用链分解与区段图反馈循环计数器复核。
- `COMPARISON-2026-12-16-adc08af.md`：`adc08af` 的 Helios Vulkan 与 Embeddium 对照，包含 JFR 热点、CPU/GPU 分段和分配调用链复核。
- `COMPARISON-2026-12-16-2b3bc14.md`：`2b3bc14` 的双端 JFR 与独立 GPU 计时对照。
- `COMPARISON-2026-12-17-77c2a73.md`：当前提交 `77c2a73` 的双端 JFR、Render thread CPU 负载与独立 GPU 计时对照。
- `OPTIMIZATION-2026-12-17-77c2a73.md`：基于 JFR、GPU timestamp、offscreen 与交换链矩阵的 Helios Vulkan 深度优化分析和分阶段路线图。

## 采样配置

配置标识为 `baseline-profile-v1`，基于 JDK `profile` 并覆盖以下参数：

| 项目 | 值 |
|---|---|
| Java 方法采样周期 | 5 ms |
| Native 方法采样周期 | 5 ms |
| 对象分配采样节流 | 100/s |
| 自定义阶段事件 | `WARMUP_START`、`SAMPLE_START`、`SAMPLE_STOP` |

JFR 文件保存在每轮目录的 `benchmark.jfr`，SHA-256、起止时间和采样帧数写入 `capture.json`。正式分析只使用 `SAMPLE_START` 到 `SAMPLE_STOP`，避免把预热计入热点统计。

## 执行

两套基线都支持 `-Jfr`。开启后默认采集 20,000 帧；普通非 JFR 基线仍默认 720 帧。

```powershell
./tests/helios-baseline/run.ps1 -Run helios-jfr-20261215 -Repeats 3 -FrameLimit 260 -Jfr
./tests/embeddium-baseline/run.ps1 -Run embeddium-jfr-20261215 -Repeats 3 -FrameLimit 260 -Jfr

# 独立 GPU 对照（不与无计时 JFR 帧时间混用）
./tests/helios-baseline/run.ps1 -Run helios-gpu-20261216 -Repeats 3 -FrameLimit 260 -Frames 2400 -FrameTiming
./tests/embeddium-baseline/run.ps1 -Run embeddium-gpu-20261216 -Repeats 3 -FrameLimit 260 -Frames 2400 -GpuTiming
```

## 离线分析

需要 Java 17 或更高版本：

```powershell
java --add-modules jdk.jfr tests/jfr/JfrAnalyzer.java `
  helios-1=run/helios-baseline/helios-jfr-20261215/vulkan-1/benchmark.jfr `
  helios-2=run/helios-baseline/helios-jfr-20261215/vulkan-2/benchmark.jfr `
  helios-3=run/helios-baseline/helios-jfr-20261215/vulkan-3/benchmark.jfr `
  embeddium-1=run/embeddium-baseline/embeddium-jfr-20261215/embeddium-1/benchmark.jfr `
  embeddium-2=run/embeddium-baseline/embeddium-jfr-20261215/embeddium-2/benchmark.jfr `
  embeddium-3=run/embeddium-baseline/embeddium-jfr-20261215/embeddium-3/benchmark.jfr
```

输出为 JSON，包含：

- 正式采样窗口时长和阶段标记；
- 所有线程的样本分布；
- Render thread 的 `ExecutionSample` 与 `NativeMethodSample` 分组统计、线程状态、顶层方法、inclusive 方法和 Top 20 完整调用栈；
- native API 的直接调用者、首个 Helios/Embeddium 项目调用者和 Top 20 完整调用栈；
- Render thread 的分配采样权重、类别、调用点、inclusive 方法和 Top 20 完整分配栈；
- 采样窗口内的 GC pause 事件。

`cpu.renderThread.execution` 只统计 Java 执行样本；`cpu.renderThread.nativeBoundary` 单独统计 native API 边界驻留样本。旧的 `cpu.renderTopMethods`、`cpu.renderTopNativeApis` 和 `cpu.renderTopPackages` 字段保留为兼容入口，但分母分别改为 Java 可运行样本和 native 边界样本。

## 解释限制

- JFR 方法样本是统计抽样，不是精确 CPU 时间归因。
- `NativeMethodSample` 的 `STATE_RUNNABLE` 只表示线程处于 JVM native 调用中，不证明线程正在消耗 CPU；它可能在等待驱动、GPU 或呈现队列。
- JNI/LWJGL 顶层帧表示原生 API 边界，不等于 GPU 渲染时间。
- native 调用者字段用于定位 Java 调用来源，不能把 native 边界样本占比直接解释为 CPU 热点占比。
- 分配采样权重用于比较来源结构；精确每帧分配量仍以探针的 ThreadMXBean 指标为准。
- JFR 本身不提供纯 GPU 耗时，不能从 JFR 得出 GPU 渲染时间。

GPU 对照使用独立计时运行：Helios 读取 Vulkan timestamp query 的 `full_frame` / `main_pass`，Embeddium 使用测试探针的 OpenGL `GL_TIME_ELAPSED` 包围 `GameRenderer.render`。两者的 API 和命令边界不完全相同，因此 GPU 数字用于同场景相对比较，不视为完全等价的微基准。
