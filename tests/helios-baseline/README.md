# 原版 + Helios 性能基线

该探针只加载 Minecraft 1.20.1、Forge 47.4.10、Helios `0.8-alpha` 主模组及其 GL Redirect Service，不加载 `vulkanmod_fws` 兼容副 JAR、Embeddium、LDLib、Create 或其他整合包模组。它复用 Embeddium 基线的确定性场景和指标定义，用于同硬件、同存档、同设置下的相对比较。

## 输入

- 默认场景存档：`run/render-baseline/part1/prepare/saves/Baseline`
- Helios 后端：`vulkan`（默认）或 `opengl`
- 帧上限：默认 `260`，即 Minecraft 的不限帧设置

默认存档由现有 `render-baseline` 探针创建，可能包含 LDLib 场景留下的注册表项。Helios 与 Embeddium 隔离基线都不会加载 LDLib，因此两边都会出现相同的缺失注册表提示；脚本只修改每次运行复制的存档，并校验源存档未变化。

## 执行

```powershell
# Vulkan 后端，不限帧，重复 3 次
./tests/helios-baseline/run.ps1 -Run helios-base-20261215 -Repeats 3 -FrameLimit 260

# OpenGL 后端，240 FPS 上限
./tests/helios-baseline/run.ps1 -Run helios-gl-240 -Backend opengl -Repeats 3 -FrameLimit 240

# JFR 对照，默认 240 帧预热 + 20,000 帧正式采样
./tests/helios-baseline/run.ps1 -Run helios-jfr-20261215 -Repeats 3 -FrameLimit 260 -Jfr
```

`-Jfr` 开启 JFR；不指定 `-Frames` 时自动使用 `20000`，普通基线仍默认 `720`。JFR 配置与离线分析见 [tests/jfr/README.md](../jfr/README.md)。

每次运行复制独立存档，并检查：

- 加载 `vulkanmod`，不加载 `embeddium`、`ldlib`；
- Vulkan 运行未回退到 OpenGL；
- 分辨率 `960x540`、渲染距离 `6`、模拟距离 `5`、FOV `70`、垂直同步关闭；
- 世界时间 `6000`、无雨；
- 240 帧预热后采集有效样本；普通基线默认 720 帧，`-Jfr` 默认 20,000 帧。

## 产物

```text
run/helios-baseline/<Run>/
  baseline.json
  vulkan-1/
    capture.json
    verified.json
    benchmark.jfr（使用 -Jfr 时）
    world.png
    gradle.log
  vulkan-2/
  vulkan-3/
```

`capture.json` 保留逐帧原始样本；`baseline.json` 汇总多次运行的中位数。主要指标：

- `medianFrameMs` / `medianFps`：整帧间隔中位数与对应 FPS；
- `p95FrameMs`：帧间隔 P95；
- `meanAllocatedBytes`：每帧 Render thread 平均分配量。

原始样本保留 `renderThreadCpuNs`。当前 Windows JVM 的 ThreadMXBean CPU 时间分辨率为 `15.625ms`，比较时使用整段均值。普通基线默认关闭 GPU 时间戳，Vulkan 可用 `-TerrainProfile` 开启分段测量。

## Vulkan 帧计时

`-FrameTiming` 只采集帧边界与主通道。`-TerrainProfile` 还会采集逐绘制指标、地形分段和区段图计数器。下面三组运行分别对照帧队列长度和呈现模式。

```powershell
./tests/helios-baseline/run.ps1 -Run timing-q2 -FrameTiming -Frames 2400 -Repeats 1 -FrameQueueSize 2 -PresentMode immediate
./tests/helios-baseline/run.ps1 -Run timing-q3 -FrameTiming -Frames 2400 -Repeats 1 -FrameQueueSize 3 -PresentMode immediate
./tests/helios-baseline/run.ps1 -Run timing-fifo -FrameTiming -Frames 2400 -Repeats 1 -FrameQueueSize 2 -PresentMode fifo
```

队列长度可选 2–5，默认 2。呈现模式可选 `auto`、`immediate`、`mailbox`、`fifo`。显式指定模式会启用计时并校验实际模式，驱动回退时该轮对照失败。普通 JFR 分配对照使用默认 `auto`，单独运行 `-Jfr`。

`baseline.json` 的 `runs[].frameTiming.medianMs` 汇总每轮中位数，`terrain_performance.json` 保存逐帧数据。

- `cpuSections` 中的 `FRAME_FENCE_WAIT`、`FRAME_ACQUIRE`、`FRAME_SUBMIT`、`FRAME_PRESENT` 对应 `cpuNs` 和 `cpuCalls` 的同一索引，记录帧槽等待、获取图像、最终提交和呈现调用的墙钟耗时及次数。
- 逐帧按 `labels` 查找 `gpuMs`。`full_frame` 覆盖整帧命令，`main_pass` 覆盖交换链首次清屏通道，重新绑定后的每个加载通道单独标为 `main_pass_load`。GPU 区间可能重叠，分别比较各自的分布。设备缺少时间戳支持时，查看 `timestampCapability` 和 CPU 结果。

## 其他渲染器与 Addon API

`-RendererExperiment control` 和 `-RendererExperiment candidate` 在独立的探针进程中比较启动图集、粒子、掉落物、静态箱体网格、雨和云层。使用 Vulkan、固定相机、至少 4 区块视距，自动开启同步验证、分段时间戳与 JFR。默认每场景预热 240 帧、采样 720 帧。运行前将 Khronos 验证层所在目录加入 Vulkan loader 搜索路径。

`-OverlayLifecycle` 可单独运行，也可追加在上述实验之后。该验证在采样结束后模拟一次插件初始化失败和一次 HUD 回调异常，日志会包含两条预期的异常堆栈。探针检查跨插件、跨线程、回调过期、失败隔离与实际绘制，保存 `hud.png`、`resized.png`、`reloaded.png`。

每次使用新的运行名。每轮目录下的 `startup.json` 记录启动时间和图集布局摘要，五个场景分别写入同名子目录，并在每轮根目录生成 `<场景>_performance.json`。对比脚本调用 JDK 17 的 JFR 分析器，仅统计正式采样窗口内的 GC 暂停，使用 Python 3 与 Pillow 比较截图。完整命令和实测数据见[阶段 6 报告](RENDERERS-2026-12-16.md)。
