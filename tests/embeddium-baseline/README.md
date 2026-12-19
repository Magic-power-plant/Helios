# 原版 + Embeddium 性能基线

该探针只加载 Minecraft 1.20.1、Forge 47.4.10、Embeddium `0.3.31+mc1.20.1` 和 `embeddium_baseline` 测试模组，不加载 Helios、GL Redirect Service、LDLib 或 MixinSquared。Embeddium 自带的 MixinExtras `0.3.5` 保留，Helios 的 `0.4.1` 被排除。探针复用 Helios 渲染基准的确定性场景，但独立采集整帧间隔和 Render thread 分配量。

## 输入

- `libs/embeddium-0.3.31+mc1.20.1.jar`
- SHA-256：`eed3d1325f2acc2fd4e69bb495e5ccb91d962126ac5330f0582ebc2a3daf47fb`
- 默认场景存档：`run/render-baseline/part1/prepare/saves/Baseline`
- 分辨率：默认 `960x540`，可用 `-Width` / `-Height` 调整；`-GpuName` 会验证实际 OpenGL renderer

默认存档与现有 Helios OpenGL/Vulkan 基准相同。若本地没有该存档，可让探针创建新的演示世界：

```powershell
./tests/embeddium-baseline/run.ps1 -SnapshotRun ''
```

新世界的种子、时间、天气、实体和相机仍会被固定，但区块内容可能与其他运行不同，不应跨场景直接比较。

## 执行

```powershell
# 默认重复 3 次
./tests/embeddium-baseline/run.ps1

# 自定义运行名、重复次数和不限帧设置
./tests/embeddium-baseline/run.ps1 -Run embeddium-base -Repeats 3 -FrameLimit 260

# 独显 1080p，验证实际 renderer 包含 NVIDIA
./tests/embeddium-baseline/run.ps1 -Run embeddium-dgpu-1080p -Repeats 3 -FrameLimit 260 -Width 1920 -Height 1080 -GpuName NVIDIA

# JFR 对照，默认 240 帧预热 + 20,000 帧正式采样
./tests/embeddium-baseline/run.ps1 -Run embeddium-jfr-20261215 -Repeats 3 -FrameLimit 260 -Jfr

# 独立 GPU 计时，使用 OpenGL GL_TIME_ELAPSED 包围 GameRenderer.render
./tests/embeddium-baseline/run.ps1 -Run embeddium-gpu-20261216 -Repeats 3 -FrameLimit 260 -Frames 2400 -GpuTiming
```

`-Jfr` 开启 JFR；不指定 `-Frames` 时自动使用 `20000`，普通基线仍默认 `720`。JFR 配置与离线分析见 [tests/jfr/README.md](../jfr/README.md)。

`-PresentMon` 按游戏 PID 采集 Windows 呈现帧时间，并用 QPC 标记裁到正式采样窗口。它可与普通基线或 `-GpuTiming` 分开使用；需要提升权限创建 ETW 会话。

```powershell
./tests/embeddium-baseline/run.ps1 -Run embeddium-present-20261218 -Repeats 3 -FrameLimit 260 -PresentMon
```

产物包括 `presentmon-raw.csv`、`presentmon.csv`、`presentmon-summary.json` 和 `presentmon.log`；`baseline.json` 的 `runs[].presentMon` 保存每轮汇总。

`-GpuTiming` 启用仅测试模组使用的 Mixin 与 OpenGL timer query，不改变 Embeddium 渲染逻辑。GPU 结果写入 `capture.json` 的 `gpuTiming`，范围为 `GameRenderer.render`。计时运行会引入少量探针开销，应与 Helios 的独立 `-FrameTiming` 运行比较，不与无计时 JFR 基线混用。

`-PipelineStatistics` 同时开启 GPU 计时，并通过 `GL_ARB_pipeline_statistics_query` 查询提交图元、顶点和片元着色器调用数。结果为采样窗口内各项的逐帧中位数，保存在 `gpuTiming.primitivesSubmitted`、`vertexShaderInvocations` 和 `fragmentShaderInvocations`。OpenGL 覆盖整个 `GameRenderer.render`，Helios 的 Vulkan 计数覆盖主视图 `CUTOUT_MIPPED` 层。两者只适合观察工作量级，跨后端的帧耗时对照请使用下方的无探针命令。

`-FrameLimit` 默认 `240`；`260` 是 Minecraft 的不限帧设置。与 Helios 对照时应显式使用相同值。

### 跨渲染器帧耗时对照

两套脚本都接受 `-RenderDistance`、`-ShowHud` 和 `-SweepCamera`。默认视距 6、隐藏 HUD、固定相机。转镜时每帧偏航增加 0.5°，上一帧与当前帧的偏航同步写入，避免 tick 插值使两个后端的实际视角不同。两套脚本都保存相机、HUD 状态和视距。使用同一份存档依次启动两个客户端。

独显对照还需把 Gradle 实际使用的 `java.exe` 设为 Windows“高性能”GPU，并给两端传入相同的 `-Width` / `-Height` 与 `-GpuName NVIDIA`。Helios 另用 `-Device` 选择 Vulkan 设备；索引依枚举顺序而定，不能跨机器硬编码。2026-12-19 的 RTX 4060 Laptop 1080p 实测使用设备索引 0，完整参数、ABBA 顺序和结果见 [独显基准报告](../helios-baseline/DISCRETE-GPU-2026-12-19.md)。

```powershell
$tag = Get-Date -Format 'yyyyMMdd-HHmmss'
foreach ($scene in 'fixed','hud','turn') {
    $case = @{ FrameLimit = 260; Repeats = 1; Frames = 7200; RenderDistance = 6 }
    if ($scene -eq 'hud') {
        $case.RenderDistance = 10
        $case.ShowHud = $true
    }
    if ($scene -eq 'turn') {
        $case.RenderDistance = 16
        $case.Frames = 5040
        $case.SweepCamera = $true
    }
    & ./tests/embeddium-baseline/run.ps1 @case -Run "$tag-emb-$scene"
    & ./tests/helios-baseline/run.ps1 @case -Run "$tag-vk-$scene" -NoPerformanceProbe -GraphProjection -MovingTerrainCache -BandedQuadCulling
}
```

脚本会为每次运行复制独立存档，并依次检查：

- 模组集合包含 Embeddium，且不包含 `vulkanmod`、`ldlib`、`mixinsquared`；MixinExtras 仅允许 Embeddium 自带的 `0.3.5`；
- Embeddium renderer mixins 未禁用；
- 分辨率与 `-Width` / `-Height` 一致、渲染距离与 `-RenderDistance` 一致、模拟距离 `5`、FOV `70`、帧上限与 `-FrameLimit` 一致、垂直同步关闭；
- 世界时间 `6000`、无雨；
- 240 帧预热后采集有效样本；普通基线默认 720 帧，`-Jfr` 默认 20,000 帧。

## 产物

```text
run/embeddium-baseline/<Run>/
  baseline.json
  embeddium-1/
    capture.json
    verified.json
    benchmark.jfr（使用 -Jfr 时）
    world.png
    gradle.log
  embeddium-2/
  embeddium-3/
```

`capture.json` 保留逐帧原始样本；`baseline.json` 汇总多次运行的中位数。主要指标：

- `medianFrameMs` / `medianFps`：整帧间隔中位数与对应 FPS；
- `p95FrameMs`：帧间隔 P95；
- `meanAllocatedBytes`：每帧 Render thread 平均分配量。

原始样本保留 `renderThreadCpuNs`，但当前 Windows JVM 的 ThreadMXBean CPU 时间分辨率为 `15.625ms`，不适合作为每帧 CPU 指标，因此不进入汇总。开启 `-GpuTiming` 后，`gpuTiming` 提供 OpenGL GPU 渲染中位数、P95 与均值；未开启时不能把整帧时间当作纯 GPU 渲染时间。这些指标适合比较同一硬件、驱动、存档、分辨率和设置下的相对变化。

首次正式采样报告见 [BASELINE-2026-12-15.md](BASELINE-2026-12-15.md)。
