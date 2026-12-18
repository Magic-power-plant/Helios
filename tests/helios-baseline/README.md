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

Vulkan 普通基线默认启用 `PerformanceProbe` 的帧边界与 `full_frame` / `main_pass` GPU 计时，作为渲染回归主线。需要更细的 CPU 区段、地形层和计数器时显式使用 `-TerrainProfile`。只测量无探针帧间隔时可使用 `-NoPerformanceProbe`。JFR 运行默认不启用 PerformanceProbe，避免把两类探针开销混入同一组指标。

`-PresentMon` 会按游戏 PID 采集 Windows 呈现帧时间，并用探针写入的 QPC 标记裁到正式采样窗口。采集通常需要提升权限；如 ETW 会话创建失败，请使用管理员 PowerShell，或通过 `-PresentMonPath` 指定 PresentMon 可执行文件。

```powershell
./tests/helios-baseline/run.ps1 -Run helios-present-20261218 -Repeats 3 -FrameLimit 260 -PresentMon
```

产物包括 `presentmon-raw.csv`、裁窗后的 `presentmon.csv`、`presentmon-summary.json` 和 `presentmon.log`。`baseline.json` 的 `runs[].presentMon` 保存每轮汇总。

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
- `p95FrameMs` 和 `p99FrameMs` 分别取排序后第 ⌈0.95 × 帧数⌉ 和第 ⌈0.99 × 帧数⌉ 项。
- `meanAllocatedBytes`：每帧 Render thread 平均分配量。

原始样本保留 `renderThreadCpuNs`。当前 Windows JVM 的 ThreadMXBean CPU 时间分辨率为 `15.625ms`，比较时使用整段均值。普通基线默认关闭 GPU 时间戳，Vulkan 可用 `-TerrainProfile` 开启分段测量。

## Vulkan 帧计时

[第二轮帧耗时实验](GPU-SCHEDULING-2026-12-17.md) 记录了 Windows GPU 调度与 40 ms 长帧的关联、交换链和帧末拷贝对照，以及保持侧面绘制顺序的地形剔除实验。

`-FrameTiming` 只采集帧边界与主通道。`-TerrainProfile` 还会采集逐绘制指标、地形分段和区段图计数器。下面三组运行分别对照帧队列长度和呈现模式。

```powershell
./tests/helios-baseline/run.ps1 -Run timing-q2 -FrameTiming -Frames 2400 -Repeats 1 -FrameQueueSize 2 -PresentMode immediate
./tests/helios-baseline/run.ps1 -Run timing-q3 -FrameTiming -Frames 2400 -Repeats 1 -FrameQueueSize 3 -PresentMode immediate
./tests/helios-baseline/run.ps1 -Run timing-fifo -FrameTiming -Frames 2400 -Repeats 1 -FrameQueueSize 2 -PresentMode fifo
```

队列长度可选 2–5，默认 2。呈现模式可选 `auto`、`immediate`、`mailbox`、`fifo`。显式指定模式会启用计时并校验实际模式，驱动回退时该轮对照失败。普通 JFR 分配对照使用默认 `auto`，单独运行 `-Jfr`。

交换链图像数独立于帧队列。游戏内在「其他」页选择「交换链图像数」。配置文件 `vulkanmod_settings.json` 中 `swapchainImages` 为 0 时自动选择表面最小值加一，为 4 或 6 时取自动值与指定值中的较大值。非零表面上限会限制请求。基准参数 `-SwapchainImages` 可单独使用，支持 `auto`、`4` 和 `6`，记录请求值 `requestedSwapchainImages` 与实际值 `swapchainImages`。若表面上限低于指定值，基准会拒绝该轮。参见 [Radeon 780M 的帧耗时与 P95 对照](FRAME-TIME-2026-12-17-e1fa6f7.md)。

```powershell
$trial = Get-Date -Format 'yyyyMMdd-HHmmss'
foreach ($variant in '1-auto','1-4','2-4','2-auto','3-auto','3-4') {
    ./tests/helios-baseline/run.ps1 -Run "$trial-$variant" -Frames 20000 -Repeats 1 -SwapchainImages ($variant.Split('-')[1])
}
./tests/helios-baseline/run.ps1 -Run "$trial-timing" -Frames 7200 -Repeats 1 -FrameTiming
./tests/helios-baseline/run.ps1 -Run "$trial-timing4" -Frames 7200 -Repeats 1 -FrameTiming -SwapchainImages 4
./tests/helios-baseline/run.ps1 -Run "$trial-offscreen" -Frames 7200 -Repeats 1 -Offscreen
./tests/helios-baseline/run.ps1 -Run "$trial-sync" -Repeats 1 -FrameSyncStress -QueueStress -SwapchainImages 4
```

`-Offscreen` 开启帧计时，使用表面的尺寸和颜色格式，每个帧槽拥有一张私有颜色图像，复用主通道的清屏和深度附件逻辑，跳过取图和呈现。可通过 `world.png` 核对画面。`-FrameSyncStress` 开启同步验证，在采样中途回读并请求重建，采样后检查窗口缩放、资源重载和 HUD 像素。

`baseline.json` 的 `performanceProbe` 字段标识该轮是否启用 PerformanceProbe；`runs[].frameTiming` 汇总每轮的 `medianMs` 与 `p95Ms`，其中 `fencePlusAcquire` 先逐帧求和再统计。`terrain_performance.json` 保存逐帧数据。

- `cpuSections` 中的 `FRAME_FENCE_WAIT`、`FRAME_ACQUIRE`、`FRAME_SUBMIT`、`FRAME_PRESENT` 对应 `cpuNs` 和 `cpuCalls` 的同一索引，记录帧槽等待、获取图像、各次图形提交和呈现调用的耗时及次数。
- 通过 `retiredSubmissionSerial` 匹配同一 `frameSlot` 上一次帧末 `submissionSerial`。零表示该槽没有待退休提交。每帧记录 `imageIndex`、`waitSemaphoreCount` 和 `acquireWait`，中途提交单列在 `flushes` 中。仅首次提交等待取图信号量。
- `gpuStartTick`、`gpuEndTick` 为设备原始时间戳。`gpuGapMs` 为本帧起点减去上一帧终点，按设备有效位数处理回绕，负值表示重叠。首个样本省略此字段。`gpuGapWindows` 按帧的 `index` 标识每个超过 0.5 ms 的间隔及其前后各两帧，边界截到采样范围。
- Windows 下可用 `processId` 和 `clockStart`、`clockEnd` 对齐 DxgKrnl 事件。以锚点前后两次纳秒读数的中点作为 CPU 参考时刻，按 `timerFrequency` 将 `submitStartNs`、`submitEndNs`、`presentStartNs`、`presentEndNs` 相对参考时刻的偏移换算成 QPC tick，再加锚点的 `timerTicks`。GPU 时间戳只在设备时钟域内求差。
- 逐帧按 `labels` 查找 `gpuMs`。`full_frame` 覆盖整帧命令，`main_pass` 覆盖交换链首次清屏通道，重新绑定后的每个加载通道单独标为 `main_pass_load`。GPU 区间可能重叠，分别比较各自的分布。设备缺少时间戳支持时，查看 `timestampCapability` 和 CPU 结果。

## 其他渲染器与 Addon API

### P0 粒子和区段图

生产客户端可用 `-Dvulkanmod.particleReuse=true`、`-Dvulkanmod.particlePacked=true` 和 `-Dvulkanmod.sectionGraphReuse=true` 独立启用三项优化。默认关闭，动态尺寸修正和投影变化检测始终生效。基准脚本按实验组显式设置开关。

```powershell
$probe = '.\tests\helios-baseline\run.ps1'
$trial = Get-Date -Format 'yyyyMMdd-HHmmss'
foreach ($mode in 'control','reuse','packed','candidate') {
    & $probe -Run "$trial-$mode" -RendererExperiment $mode -ParticlesOnly -Repeats 3 -Frames 720
}
foreach ($mode in 'reuse','packed','candidate') {
    python tests/helios-baseline/compare-renderers.py "run/helios-baseline/$trial-control" "run/helios-baseline/$trial-$mode"
}
& $probe -Run "$trial-reference" -TerrainProfile -Jfr -SyncValidation -Frames 1200
& $probe -Run "$trial-fixed" -GraphReuse -TerrainProfile -Jfr -SyncValidation -Frames 1200
& $probe -Run "$trial-verify" -GraphVerify -GraphStress -GpuChunkCulling -Frames 1440
```

粒子四组依次使用链式写入、仅复用向量、仅紧排写入、同时启用两项。每组调用生产入口，预热前核对每个四边形的 112 字节，包括动态尺寸、插值、旋转、颜色、光照、格式副本和多路消费者。正式窗口逐帧记录 `PARTICLE_PACKED`、`PARTICLE_CHAINED` 和三类回退原因。

`-GraphReuse` 根据上次实际可见性安排脏区段重建。上传改变遮挡、空区段状态或方块实体队列成员时重走区段图。`terrain_performance.json` 的 `graphReasons` 给出 `graphRequests` 的下标和 `graphEvents`、`graphTraversalReasons` 的位序。前者累计事件，后者只含触发遍历的原因。每轮的 `frameTiming.graph` 汇总实际遍历数、对照次数、原因计数、最老延期列等待时间和区段图 p95。

`-GraphStress` 在存档副本执行回头、改变 FOV、开关区段内通路、彩色玻璃前平移、边界光照与箱体切换、远距离传送往返。`-GraphVerify` 自动启用复用，在正式窗口对跳过的帧强制同步遍历，对比世界坐标、绘制层及面掩码、方块实体和 GPU 候选集合，差异会使验证失败。该模式的计时包含对照遍历，性能比较用独立的 `-GraphReuse` 运行。

### P0 地形绑定与上传

`-TerrainProfile` 在 `runs[].frameTiming.passTotals` 汇总实际绑定次数 `DESCRIPTOR_BINDS`、缓存命中次数 `DESCRIPTOR_BINDS_SKIPPED`、UBO 上传和复用次数。各项除以采样帧数即可得到每帧均值。开发模式可加 `-Dvulkanmod.performance.verifyUniformScope=true` 对复用的 UBO 逐字节校验。

`-AsyncSectionUploads` 对应 `-Dvulkanmod.asyncSectionUploads=true`，`-SectionScheduling` 启用默认 1 ms、2 MiB 的区段处理预算。两个开关默认关闭。地形绘制提交通过信号量等待上传，含 CPU 完成回调的批次仍等待 fence。联合压力测试检查 `ASYNC_SECTION_BATCHES` 大于零、同步验证错误为零和退出时 VMA 计数归零。

```powershell
$trial = Get-Date -Format 'yyyyMMdd-HHmmss'
$stress = @{ QueueStress = $true; FrameSyncStress = $true; FrameQueueSize = 3; SwapchainImages = '6'; Frames = 1800; Repeats = 1 }
./tests/helios-baseline/run.ps1 @stress -Run "$trial-sync"
./tests/helios-baseline/run.ps1 @stress -Run "$trial-async" -SectionScheduling -AsyncSectionUploads
```

### P1 地形、调度和静态箱体

三项实验独立启用，生产 JVM 属性分别为 `-Dvulkanmod.cpuIndirect=true`、`-Dvulkanmod.sectionScheduling=true`、`-Dvulkanmod.staticMeshes=true`。构建序号和帧槽生命周期检查始终生效。下面的命令使用独立存档副本，默认每组运行三轮。

```powershell
$probe = '.\tests\helios-baseline\run.ps1'
$trial = Get-Date -Format 'yyyyMMdd-HHmmss'
$common = @{ TerrainProfile = $true; SyncValidation = $true; Repeats = 3 }
& $probe @common -Run "$trial-a" -RenderDistance 16 -SweepCamera -Frames 2160
& $probe @common -Run "$trial-b" -RenderDistance 16 -SweepCamera -Frames 2160 -CpuIndirect
& $probe @common -Run "$trial-c" -RenderDistance 16 -SweepCamera -Frames 2160 -GpuChunkCulling
& $probe @common -Run "$trial-queue-ref" -QueueStress -Frames 1800
& $probe @common -Run "$trial-queue" -QueueStress -Frames 1800 -SectionScheduling
& $probe @common -Run "$trial-chest-ref" -ChestGrid -Frames 720
& $probe @common -Run "$trial-chest" -ChestGrid -Frames 720 -StaticMeshes
& $probe @common -Run "$trial-turn-ref" -ChestGrid -SweepCamera -Frames 720
& $probe @common -Run "$trial-turn" -ChestGrid -SweepCamera -Frames 720 -StaticMeshes
```

每轮的 `frameTiming.p1Totals` 给出命中和校验总数。逐帧数据取自 `terrain_performance.json`，按 `metrics` 读取 `counts`，按 `cpuSections` 读取 `cpuNs`。

- B 在主视图已就绪的不透明区域复用 CPU 间接提交，普通间接路径首个拒绝原因见 `INDIRECT_*`。CPU 校验按 32 B 步长解码，C 组在帧槽退休时按 20 B 步长解码。`CULL_PACK` 和 `CULL_RECORD` 包含于准备计时，`CULL_RETIRE` 独立记录。GPU 时间戳为 `chunk_culling`。
- `-QueueStress` 先在客户端连续改块并标记玩家更新，随后沿 X 轴每 12 帧移动 4 格、传送回起点，在采样帧 840 和 1080 请求进入下界与返回主世界。`SECTION_APPLY` 覆盖完成处理，`RESULT_BYTES` 为该帧接受字节，`BACKLOG_BYTES` 为处理前待上传原生缓冲字节。`NEAR_UNCOMPILED` 统计上次可见、相机同高度九宫格内未编译的区段，包含等待区块到达的帧。`PLAYER_UPDATE_NS` 统计首次玩家脏标记到上传完成可绘制的累计耗时，结合 `PLAYER_UPDATES` 计算均值。
- 调度保留高优先级连续 8 次的上限，按相机区段距离 2 和 6 分桶，每等待 150 ms 提升一档。默认单帧 1 ms、2 MiB，可用 JVM 属性 `vulkanmod.sectionBudgetNs` 和 `vulkanmod.sectionBudgetBytes` 调整。首项允许超额。积压达到 32 MiB 或 2048 项时暂缓远处任务，达到 64 MiB 或 4096 项时暂停取新任务，回落到 16 MiB 且至多 1024 项时唤醒全部线程。
- `-ChestGrid` 在世界中放置 64 个箱体。`STATIC_MESH_DRAW` 覆盖方块实体阶段和批次提交，`STATIC_MESH_BUILD` 记录底座构建，`STATIC_MESH_BYTES` 记录写出的实体顶点字节数。命中率按命中除以命中与重建之和计算，回退次数单列。箱盖和锁保留逐帧姿态。

### 渲染器实验与生命周期

`-RendererExperiment control` 和 `-RendererExperiment candidate` 在独立的探针进程中比较启动图集、粒子、掉落物、静态箱体网格、雨和云层。使用 Vulkan、固定相机、至少 4 区块视距，自动开启同步验证、分段时间戳与 JFR。默认每场景预热 240 帧、采样 720 帧。运行前将 Khronos 验证层所在目录加入 Vulkan loader 搜索路径。

`-OverlayLifecycle` 可单独运行，也可追加在上述实验之后。该验证在采样结束后模拟一次插件初始化失败和一次 HUD 回调异常，日志会包含两条预期的异常堆栈。探针检查跨插件、跨线程、回调过期、失败隔离与实际绘制，保存 `hud.png`、`resized.png`、`reloaded.png`。

每次使用新的运行名。每轮目录下的 `startup.json` 记录启动时间和图集布局摘要，五个场景分别写入同名子目录，并在每轮根目录生成 `<场景>_performance.json`。对比脚本调用 JDK 17 的 JFR 分析器，仅统计正式采样窗口内的 GC 暂停，使用 Python 3 与 Pillow 比较截图。完整命令和实测数据见[阶段 6 报告](RENDERERS-2026-12-16.md)。
