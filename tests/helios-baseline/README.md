# 原版 + Helios 性能基线

该探针只加载 Minecraft 1.20.1、Forge 47.4.10、Helios `0.8-alpha` 主模组及其 GL Redirect Service，不加载 `vulkanmod_fws` 兼容副 JAR、Embeddium、LDLib、Create 或其他整合包模组。它复用 Embeddium 基线的确定性场景和指标定义，用于同硬件、同存档、同设置下的相对比较。

## 输入

- 默认场景存档：`run/render-baseline/part1/prepare/saves/Baseline`
- Helios 后端：`vulkan`（默认）或 `opengl`
- 分辨率：默认 `960x540`，可用 `-Width` / `-Height` 调整
- Vulkan 设备：默认 `0`，可用 `-Device` 指定；`-GpuName` 会在每轮验证后拒绝 GPU 名称不匹配的运行
- 帧上限：默认 `260`，即 Minecraft 的不限帧设置

默认存档由现有 `render-baseline` 探针创建，可能包含 LDLib 场景留下的注册表项。Helios 与 Embeddium 隔离基线都不会加载 LDLib，因此两边都会出现相同的缺失注册表提示；脚本只修改每次运行复制的存档，并校验源存档未变化。

## 执行

```powershell
# Vulkan 后端，不限帧，重复 3 次
./tests/helios-baseline/run.ps1 -Run helios-base-20261215 -Repeats 3 -FrameLimit 260

# OpenGL 后端，240 FPS 上限
./tests/helios-baseline/run.ps1 -Run helios-gl-240 -Backend opengl -Repeats 3 -FrameLimit 240

# 独显 1080p，验证实际 GPU 为 NVIDIA
./tests/helios-baseline/run.ps1 -Run helios-dgpu-1080p -Repeats 3 -FrameLimit 260 -Width 1920 -Height 1080 -Device 0 -GpuName NVIDIA

# JFR 对照，默认 240 帧预热 + 20,000 帧正式采样
./tests/helios-baseline/run.ps1 -Run helios-jfr-20261215 -Repeats 3 -FrameLimit 260 -Jfr
```

`-Jfr` 开启 JFR；不指定 `-Frames` 时自动使用 `20000`，普通基线仍默认 `720`。JFR 配置与离线分析见 [tests/jfr/README.md](../jfr/README.md)。

Vulkan 普通基线默认启用 `PerformanceProbe` 的帧边界与 `full_frame` / `main_pass` GPU 计时，作为渲染回归主线。需要更细的 CPU 区段、地形层和计数器时显式使用 `-TerrainProfile`。只测量无探针帧间隔时可使用 `-NoPerformanceProbe`。JFR 运行默认不启用 PerformanceProbe，避免把两类探针开销混入同一组指标。

`-PresentMon` 会按游戏 PID 采集 Windows 呈现帧时间，并用探针写入的 QPC 标记裁到正式采样窗口。采集通常需要提升权限；如 ETW 会话创建失败，请使用管理员 PowerShell，或通过 `-PresentMonPath` 指定 PresentMon 可执行文件。

```powershell
./tests/helios-baseline/run.ps1 -Run helios-present-20261218 -Repeats 3 -FrameLimit 260 -PresentMon
```

混合显卡机器还需在 Windows 图形设置中把 Gradle 实际使用的 Java 启动器设为“高性能”。`javaw.exe` 的偏好不会自动应用到 `java.exe`。Vulkan 设备索引取决于枚举顺序，应始终用 `-GpuName` 验证；独显短跑和完整对照见 [2026-12-19 独显基准](DISCRETE-GPU-2026-12-19.md)。

产物包括 `presentmon-raw.csv`、裁窗后的 `presentmon.csv`、`presentmon-summary.json` 和 `presentmon.log`。`baseline.json` 的 `runs[].presentMon` 保存每轮汇总。

每次运行复制独立存档，并检查：

- 加载 `vulkanmod`，不加载 `embeddium`、`ldlib`；
- Vulkan 运行未回退到 OpenGL；
- 分辨率与 `-Width` / `-Height` 一致、渲染距离 `6`、模拟距离 `5`、FOV `70`、垂直同步关闭；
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

原始样本保留 `renderThreadCpuNs`。当前 Windows JVM 的 ThreadMXBean CPU 时间分辨率为 `15.625ms`，比较时使用整段均值。普通 Vulkan 基线在支持时间戳的设备上默认采集整帧与主通道 GPU 时间。

## Vulkan 帧计时

### 2026-12-19 跨渲染器复测

基于 b5fc6be 工作区，Radeon 780M、Java 17、Minecraft 1.20.1、Forge 47.4.10、960×540、模拟距离 5、FOV 70、垂直同步关闭、帧上限 260。各次启动使用 part1 独立副本，进入世界后等待 8 秒，预热 240 帧。Vulkan 使用 2 帧槽、实际 3 张图像、immediate。两端关闭 JFR、同步验证、GPU 计时和详细探针。[同参数复现命令](../embeddium-baseline/README.md#跨渲染器帧耗时对照)

每轮取 `capture.json` 的 `samples[].intervalNs`，以 ms 表示。P50 取中位数，P95 取排序后第 ⌈0.95 × 样本数⌉ 项。两端各取三轮分位数的中位数。改动前的工作区已启用平移复查与移动缓存，每场景仅一次独立启动。场景间视角、视距和 HUD 状态有差异，仅做组内比较。基线没有固定每帧的实体和已加载区段数量。

| 场景 | 每轮帧数 | 改动前 P50 / P95 | Helios P50 / P95 | Embeddium 0.3.31 P50 / P95 | Helios 相对改动前 |
| --- | ---: | ---: | ---: | ---: | ---: |
| 视距 6 固定视角 | 7200 | 0.51975 / 0.7090 | 0.49760 / 0.6758 | 0.32170 / 0.5190 | −4.26% / −4.68% |
| 视距 10 固定视角和 HUD | 7200 | 1.28935 / 2.0019 | 1.20730 / 1.8403 | 0.77390 / 1.1617 | −6.36% / −8.07% |
| 视距 16 转镜七圈 | 5040 | 2.24430 / 4.8233 | 2.18150 / 4.4543 | 1.35195 / 2.8963 | −2.80% / −7.65% |

每个场景的 Helios P50 和 P95 都高于 Embeddium。三组 P99 依次为 Helios 1.3122、2.3649、7.5386 ms，Embeddium 0.7257、2.3119、5.5853 ms。Helios 渲染线程分配量分别为 15,887、36,386、57,068 B/帧，Embeddium 为 20,528、33,116、67,753 B/帧。

本机运行目录为 `run/helios-baseline/general-{before,end,f2,f3}-{fixed,hud,turn}` 和 `run/embeddium-baseline/general-{emb,end,f3}-{fixed,hud,turn}`，Embeddium 首轮 HUD 和转镜前缀为 `general-emb2`。转镜每帧增加 0.5°，对齐两端的 tick 插值后末帧偏航为 2639°。最终对照涵盖每层实际网格边界、全不透明雾距离、三轴面剔除、合并空层的提交开销、索引绑定去重和帧槽内索引及原生流上传。对照记录组合收益，单项贡献尚未分离。

独立的 `general-stat-*` 计数轮中，Helios 混合地形层的顶点着色器调用中位数依次为 211,626、882,118、1,570,026，GPU 时间为 0.285、0.821、1.553 ms。Embeddium 的整个 GameRenderer.render 为 270,018、1,032,618、1,569,947 次，GPU 时间为 0.201、0.613、1.020 ms。两种查询覆盖范围不同，计数轮与无探针帧时分开统计。

单属性顶点读取在 3,600 帧固定视角实验中降低了主通道 GPU 时间，但 HUD 无探针两轮 P95 为 1.7948 和 1.8361 ms，同构建关闭时为 1.7196 ms，因此保留为可选项。单独测试简化光照和雾计算时，原版与变体主通道 GPU P50 两轮均值分别为 0.34128 和 0.34191 ms。独立深度图实验每组两轮各 12,000 帧，第二对的 P50 和 P95 都略有回退，默认沿用共享深度图。

另参考 Actinium 的可见方向传播，在三个坐标平面各用 21 个方向区间表示可达路径。保留原遍历，仅过滤完全位于区段内的网格，每场景三轮。固定视角、HUD 和转镜的 P50 / P95 依次为 0.5127 / 0.6838、1.2275 / 1.8252 和 2.16585 / 4.4478 ms。固定视角和 HUD 的 P50 分别增加 3.03% 和 1.67%，转镜 P50 下降 0.72%，已撤回。原始数据位于 `general-{los,los2,los3}-*`。

最终 `general-final-stress` 开启图对照、同步验证、回读、窗口缩放与资源重载，1,343 次区段图对照和 80,918 条间接命令校验均通过，验证错误 0，OBS 重复层警告 2，退出时 VMA 缓冲和图像为 0。不同启动的截图在水面和远景等位置存在差异，尚未验证逐像素等价。

### 帧槽与 GPU 时间戳

[第二轮帧耗时实验](GPU-SCHEDULING-2026-12-17.md) 记录了 Windows GPU 调度与 40 ms 长帧的关联、交换链和帧末拷贝对照，以及保持侧面绘制顺序的地形剔除实验。

`-FrameTiming` 只采集帧边界与主通道。`-TerrainProfile` 还会采集逐绘制指标、地形分段和区段图计数器。下面三组运行分别对照帧队列长度和呈现模式。

```powershell
./tests/helios-baseline/run.ps1 -Run timing-q2 -FrameTiming -Frames 2400 -Repeats 1 -FrameQueueSize 2 -PresentMode immediate
./tests/helios-baseline/run.ps1 -Run timing-q3 -FrameTiming -Frames 2400 -Repeats 1 -FrameQueueSize 3 -PresentMode immediate
./tests/helios-baseline/run.ps1 -Run timing-fifo -FrameTiming -Frames 2400 -Repeats 1 -FrameQueueSize 2 -PresentMode fifo
```

基准脚本默认固定 2 帧，可用 `-FrameQueueSize 2` 至 `5` 指定长度，或用 `-FrameQueueSize 0` 验证游戏的自动选择。新配置默认自动，独显搭配自动交换链图像数时使用 3 帧，其他情况使用 2 帧。已有配置可在「其他 → 渲染队列长度」选择「自动」。共用 Embeddium 设置时，以其 CPU 预渲染帧数为准。增加帧槽可能增加输入延迟和显存占用。

呈现模式可选 `auto`、`immediate`、`mailbox`、`fifo`。显式指定模式会启用计时并校验实际模式，驱动回退时该轮对照失败。普通 JFR 分配对照使用默认 `auto`，单独运行 `-Jfr`。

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
- `runs[].frameTiming.imageUses` 按颜色图像索引统计正式样本中的使用次数，便于核对驱动返回的图像是否都参与了轮转。
- `gpuStartTick`、`gpuEndTick` 为设备原始时间戳。`gpuGapMs` 为本帧起点减去上一帧终点，按设备有效位数处理回绕，负值表示重叠。首个样本省略此字段。`gpuGapWindows` 按帧的 `index` 标识每个超过 0.5 ms 的间隔及其前后各两帧，边界截到采样范围。
- Windows 下可用 `processId` 和 `clockStart`、`clockEnd` 对齐 DxgKrnl 事件。以锚点前后两次纳秒读数的中点作为 CPU 参考时刻，按 `timerFrequency` 将 `submitStartNs`、`submitEndNs`、`presentStartNs`、`presentEndNs` 相对参考时刻的偏移换算成 QPC tick，再加锚点的 `timerTicks`。GPU 时间戳只在设备时钟域内求差。
- 逐帧按 `labels` 查找 `gpuMs`。`full_frame` 覆盖整帧命令，`main_pass` 覆盖交换链首次清屏通道，重新绑定后的每个加载通道单独标为 `main_pass_load`。GPU 区间可能重叠，分别比较各自的分布。设备缺少时间戳支持时，查看 `timestampCapability` 和 CPU 结果。

### CPU 区段与慢帧定位

Vulkan 地形基线加 `-TerrainProfile` 后，每轮的 `runs[].frameTiming.cpuProfile.sections` 按 `cpuSections` 名称汇总绘制、管线、描述符绑定、屏障、区段应用、地形准备、区段图及四个帧边界。使用方法见 [PerformanceProbe 场景复测](PERFORMANCE-PROBE-2026-12-18-b5fc6be.md)。

- `callsPerFrame` 取 `cpuCalls` 的逐帧均值。`medianMs`、`p95Ms`、`p99Ms` 取每帧累计的 `cpuNs`，包含子区段及零调用帧。
- `meanExclusiveMs` 取 `cpuExclusiveNs` 的逐帧均值，扣除已计时子区段。比较嵌套的 `TERRAIN_SETUP` 和 `COMMAND_DRAW` 时使用独占值。
- `slowMeanExclusiveMs` 取同一批慢帧的独占均值。每轮按渲染线程从 `cpuBegin` 到 `cpuEnd` 的墙钟时间 `cpuWallNs` 降序取前 ⌈帧数 × 5%⌉ 帧，同值按 `index` 升序。`cpuProfile.slowFrameCount` 和 `slowMinWallMs` 给出入选帧数和最低耗时。探针的 `intervalNs` 在本帧开始时截止，整帧间隔另看 `capture.json`。

## 其他渲染器与 Addon API

### P2 场景验证

Vulkan 的「优化 → 粒子紧排写入」会保存到 `vulkanmod_settings.json` 的 `particlePacked`。旧配置默认关闭，显式 JVM 参数优先并锁定选项。`-RendererExperiment control` 或 `packed` 加 `-DynamicParticles` 会通过该选项切换并验证持久化，单独采集 3,200 个带旋转、位移和动态尺寸的粒子。此模式启用 JFR 与详细探针，正确性轮另加 `-SyncValidation`。

`-SceneProfile` 记录启动、固定视角渲染通道、HUD、背包与资源重载，写入 `scenes.json` 及截图。`-ShaderOptimization` 自动启用此模式，在基准进程中启用 shaderc performance。逐轮数据和交错运行命令见 [P2 场景实测](P2-SCENES-2026-12-19.md)。

### 静态粒子和区段图

生产客户端可用 `-Dvulkanmod.particleReuse=true` 和 `-Dvulkanmod.particlePacked=true` 独立启用两项粒子优化。区段图复用默认开启，可用 `-Dvulkanmod.sectionGraphReuse=false` 关闭。动态尺寸修正和投影变化检测始终生效。基准脚本按实验组显式设置开关。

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

### 主通道和相机移动

[与 Embeddium 同参数运行](../embeddium-baseline/README.md#跨渲染器帧耗时对照) 可对照固定视角、带 HUD 和高视距转镜。生产客户端内置紧凑地形默认开启三轴分段面剔除，基准需显式传入 `-BandedQuadCulling`。可通过 `-Dvulkanmod.bandedQuadCulling=false` 切回原有 X/Z 侧面剔除。内置主视图会按当前绘制矩阵和各层网格实际边界过滤绘制列表，雾色完全不透明时还会过滤整层网格都在雾距以外的区段。可通过 `-Dvulkanmod.fogOcclusion=false` 关闭雾距剔除。

小端平台可用 `-Dvulkanmod.packedTerrainInput=true` 试用单个 128 位属性读取内置 16 B 地形顶点。默认沿用三个属性。自定义管线和 24 B 完整布局沿用各自的顶点输入定义。

[主通道与移动实测](MAIN-PASS-MOTION-2026-12-19.md) 记录固定视角 ABBA、视距 16 的平移和转镜，以及正确性对照。生产客户端默认启用平移复查和移动地形缓存，可分别通过 `-Dvulkanmod.graphProjection=false`、`-Dvulkanmod.movingTerrainCache=false` 关闭。基准脚本显式指定各项开关，省略参数时按关闭运行，以便复现历史对照。

| 参数 | JVM 属性 | 行为 |
| --- | --- | --- |
| `-CutoutVertexFog` | `vulkanmod.cutoutVertexFog` | 内置 CUTOUT_MIPPED 在顶点计算雾因子后插值 |
| `-CutoutSharedFog` | `vulkanmod.cutoutSharedFog` | 同一层在两个雾区间相等时对插值距离的最大值计算一次雾，和顶点雾互斥 |
| `-MoveCamera` | `helios.baseline.move` | 独立相机横向往返，每 720 帧两次经过 x = −400 的区段边界 |
| `-GraphProjection` | `vulkanmod.graphProjection` | 平移时复查上一轮 BFS 队列。八叉树粗分结果相同时只复测边界区段，从首个可见性变化所在层重新传播 |
| `-ExactTerrainView` | `vulkanmod.exactTerrainView` | 按视图投影矩阵变化更新，和 GraphProjection 同用时也在转镜及投影变化时尝试复用。GraphVerify 与 SweepCamera 同用时自动启用 |
| `-MovingTerrainCache` | `vulkanmod.movingTerrainCache` | 按区段队列顺序和面选择边界复用侧面流、间接命令。移动时可搭配 CpuIndirect 检查可提交区域 |

移动实验默认开启详细探针。测整帧时可用下面的命令关闭逐边计时和命令核验，另跑同步验证检查可见性与绘制顺序。

```powershell
$probe = './tests/helios-baseline/run.ps1'
$tag = Get-Date -Format 'yyyyMMdd-HHmmss'
$motion = @{ Frames = 7200; RenderDistance = 16; Repeats = 1; MoveCamera = $true; NoPerformanceProbe = $true }
& $probe @motion -Run "$tag-full"
& $probe @motion -Run "$tag-boundary" -GraphProjection -MovingTerrainCache
& $probe -Run "$tag-parity" -Repeats 1 -Frames 1440 -MoveCamera -GraphProjection -MovingTerrainCache -GraphVerify -CpuIndirect
```

`frameTiming.p1Totals` 中的 `GRAPH_VIEW_CHECKS` 是复测次数，`GRAPH_REUSED_VIEWS` 是全部决定一致的次数，`GRAPH_REUSED_SECTIONS` 累加跳过邻接传播的节点数。`GRAPH_BOUNDARY_HITS` 统计只复查边界的次数，`GRAPH_BOUNDARY_SKIPPED` 累加对应队列中边界列表以外的节点数。`frameTiming.graph.traversals` 计入部分及完整遍历，扣除验证遍历和整图复用。`frameTiming.passTotals` 记录命令命中次数、复用和新写入字节。验证层开启时还会按当前相机重新计算侧面选择，检查已发布索引流。

### P0 地形绑定与上传

[交换链轮转与区段应用预算实测](FRAME-PACING-2026-12-18.md) 包含 2 与 3 帧槽、自动与 6 张图像的对照，以及高视距下独立应用预算、异步上传和两者组合的正反序结果。

`-TerrainProfile` 在 `runs[].frameTiming.passTotals` 汇总实际绑定次数 `DESCRIPTOR_BINDS`、缓存命中次数 `DESCRIPTOR_BINDS_SKIPPED`、UBO 上传和复用次数。各项除以采样帧数即可得到每帧均值。开发模式可加 `-Dvulkanmod.performance.verifyUniformScope=true` 对复用的 UBO 逐字节校验。

`-SectionApplyBudget` 对应 `-Dvulkanmod.sectionApplyBudget=true`，按原有任务顺序限制渲染线程每帧处理的区段结果，默认 1 ms、2 MiB。时间检查发生在结果之间，首项允许超额。积压达到 64 MiB 或 4096 项时暂停取新任务。`-SectionScheduling` 自带相同预算，另启用距离分桶、老化和远处任务限流。两个开关同时使用时共享一份预算。

`-AsyncSectionUploads` 对应 `-Dvulkanmod.asyncSectionUploads=true`。地形绘制提交通过信号量等待上传，含 CPU 完成回调的批次仍等待 fence。联合压力测试检查 `ASYNC_SECTION_BATCHES` 大于零、同步验证错误为零和退出时 VMA 计数归零。

`-WorldSwitchStress` 自动开启 `-QueueStress`、`-FrameSyncStress` 及同步验证，使用同一快照的两份独立副本。采样期间确认客户端往返下界、回读后交换链代次增加。采样后返回标题页，等待首个内置服务器线程退出和渲染器解绑，再加载 `BaselineSecond`。确认存档路径、可见区段和指定地形区段编译完成后保存 `switched.png`，继续检查 HUD、缩放、资源重载及退出回收。该模式需要窗口呈现和源存档。

生产客户端默认开启区段应用预算与异步上传，可分别通过 `-Dvulkanmod.sectionApplyBudget=false` 和 `-Dvulkanmod.asyncSectionUploads=false` 关闭。启用距离调度时始终使用预算。基准脚本复现生产默认地形路径时需传入 `-BandedQuadCulling -GraphProjection -MovingTerrainCache -GraphReuse -SectionApplyBudget -AsyncSectionUploads`。

Vulkan 每轮在 `runs[]` 记录生效的 `sectionBudgetNs` 与 `sectionBudgetBytes`，关闭时均为 0。详细采样在 `frameTiming.p1Totals` 汇总预算触发次数、应用量、丢弃量及字节数。`frameTiming.sectionBacklog` 给出应用前队列长度、字节数和最老结果等待时间的峰值与末帧值。异步批次数见 `frameTiming.passTotals.ASYNC_SECTION_BATCHES`。

```powershell
$trial = Get-Date -Format 'yyyyMMdd-HHmmss'
$env:VK_LAYER_PATH = Join-Path $env:VULKAN_SDK 'Bin'
$stress = @{ QueueStress = $true; FrameSyncStress = $true; FrameQueueSize = 3; SwapchainImages = '6'; Frames = 1800; Repeats = 1 }
./tests/helios-baseline/run.ps1 @stress -Run "$trial-sync"
./tests/helios-baseline/run.ps1 @stress -Run "$trial-async" -SectionScheduling -AsyncSectionUploads
./tests/helios-baseline/run.ps1 -Run "$trial-world" -WorldSwitchStress -FrameQueueSize 2 -SwapchainImages 6 -AsyncSectionUploads -SectionApplyBudget -Repeats 1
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
