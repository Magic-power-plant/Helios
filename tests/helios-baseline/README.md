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

原始样本保留 `renderThreadCpuNs`，但当前 Windows JVM 的 ThreadMXBean CPU 时间分辨率为 `15.625ms`，不进入汇总。该基线不包含 GPU timer query，不能把整帧时间当作纯 GPU 渲染时间。
