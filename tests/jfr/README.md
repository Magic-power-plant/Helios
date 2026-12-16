# JFR 对照工具

本目录包含 Helios 与 Embeddium 性能基线共用的 JFR 采样代码和离线分析器。

## 组成

- `net/vulkanmod/baseline/JfrRecorder.java`：由两套客户端探针共用，在世界加载并稳定后启动记录，在正式采样结束后停止。
- `JfrAnalyzer.java`：使用 JDK 17 的 `jdk.jfr.consumer` API 读取记录，只分析 `SAMPLE_START` 到 `SAMPLE_STOP` 之间的窗口。
- `COMPARISON-2026-12-15.md`：2026-12-15 的同机器、同存档、同设置对照报告。
- `COMPARISON-2026-12-16.md`：2026-12-16 早期提交的同场景对照报告，包含 native 调用链分解与区段图反馈循环计数器复核。
- `COMPARISON-2026-12-16-adc08af.md`：当前提交 `adc08af` 的 Helios Vulkan 与 Embeddium 对照，包含 JFR 热点、CPU/GPU 分段和分配调用链复核。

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
- Render thread 的可运行 CPU 样本、线程分布和顶层方法；
- Render thread 的分配采样权重、类别和调用点；
- 采样窗口内的 GC pause 事件。

## 解释限制

- JFR 方法样本是统计抽样，不是精确 CPU 时间归因。
- JNI/LWJGL 顶层帧表示原生 API 边界，不等于 GPU 渲染时间。
- 分配采样权重用于比较来源结构；精确每帧分配量仍以探针的 ThreadMXBean 指标为准。
- 本轮基线没有 GPU timer query，不能从 JFR 得出纯 GPU 耗时。
