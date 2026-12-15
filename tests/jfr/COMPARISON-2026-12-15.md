# Helios 与 Embeddium 同场景 JFR 性能对照（2026-12-15）

## 结论

在同一台机器、同一存档、同一相机和渲染设置下，**原版 + Embeddium 明显快于原版 + Helios Vulkan**。本轮所有性能数字均在 JFR 开启下取得，两边使用相同的 JFR 配置和正式采样窗口。

| 指标（3 次运行中位数） | Helios 0.8-alpha / Vulkan | Embeddium 0.3.31 / OpenGL | Helios 相对变化 |
|---|---:|---:|---:|
| FPS | 1,562.99 | 3,077.87 | **-49.22%** |
| 帧间隔中位数 | 0.63980 ms | 0.32490 ms | **+96.92%** |
| 帧间隔平均值 | 0.78384 ms | 0.40553 ms | **+93.29%** |
| 帧间隔 P95 | 1.64760 ms | 0.80660 ms | **+104.26%** |
| 每帧 Render thread 平均分配量 | 145,398 B | 21,818 B | **6.66 倍** |

在本固定轻量场景中，Helios 的中位帧时间约为 Embeddium 的 **1.97 倍**，P95 约为 **2.04 倍**，每帧分配量约为 **6.66 倍**。

## 环境

| 项目 | 值 |
|---|---|
| Minecraft | 1.20.1 |
| Forge | 47.4.10 |
| Java | 17.0.17 |
| CPU | AMD Ryzen 7 8845H w/ Radeon 780M Graphics，8 核 16 线程 |
| GPU | AMD Radeon 780M Graphics |
| 驱动 | 32.0.11029.1008 |
| 分辨率 | 960×540 |
| 渲染距离 / 模拟距离 | 6 / 5 |
| FOV | 70 |
| 垂直同步 | 关闭 |
| 帧上限 | 260（Minecraft 不限帧） |
| 预热 / 正式采样 | 240 帧 / 20,000 帧 |
| 重复次数 | 3 |
| Helios revision | `ae015fc71e32b76970326dd5c1965acd694462b2`，使用当前工作树 |

实际模组集合：

```text
Helios:
  minecraft 1.20.1
  forge 47.4.10
  vulkanmod 0.8-alpha
  mixinextras 0.4.1
  mixinsquared 0.3.7

Embeddium:
  minecraft 1.20.1
  forge 47.4.10
  embeddium 0.3.31+mc1.20.1
  rubidium 0.7.1
  mixinextras 0.3.5
  embeddium_baseline 1.0.0
```

Helios 基线只加载主模组与 GL Redirect Service，不加载可选的 `vulkanmod_fws` 兼容副 JAR；这与“原版 + 本模组主 JAR”的对照目标一致，也避免当前工作树中主副 JAR 的 `net.vulkanmod.integration` 拆分包冲突。Embeddium 基线不加载 Helios、LDLib 或 MixinSquared。

## 场景与方法

- 存档：`run/render-baseline/part1/prepare/saves/Baseline`，种子 `-343522682`。
- 相机：`(-399.5, 111.61999988555908, 155.5)`，yaw `0`，pitch `30`。
- 世界时间 `6000`，无雨，关闭昼夜循环、天气循环和生物生成。
- 每次运行复制独立存档，运行后校验源存档 SHA-256 清单未变化。
- 使用 `RenderTickEvent.END` 之间的时间差作为整帧间隔，并记录 Render thread 分配量。
- 两边使用相同的 240 帧预热和 20,000 帧正式样本。
- JFR 在世界加载后稳定 8 秒启动，覆盖预热与正式采样；离线分析只使用 `SAMPLE_START` 到 `SAMPLE_STOP` 之间的正式窗口。
- JFR 配置：`baseline-profile-v1`，Java/Native 方法采样周期均为 `5 ms`，对象分配采样节流 `100/s`。
- 客户端实体数在每轮有少量差异（8–12），已保留在原始证据中。

## 分次结果

| 运行 | 帧间隔中位数 | FPS | P95 | 平均帧间隔 | 平均分配量 | 实体数 |
|---|---:|---:|---:|---:|---:|---:|
| Helios vulkan-1 | 0.64630 ms | 1,547.27 | 1.64760 ms | 0.79750 ms | 145,398 B | 12 |
| Helios vulkan-2 | 0.63980 ms | 1,562.99 | 1.63970 ms | 0.78204 ms | 146,902 B | 12 |
| Helios vulkan-3 | 0.63490 ms | 1,575.05 | 1.67970 ms | 0.78384 ms | 145,297 B | 8 |
| Embeddium-1 | 0.33960 ms | 2,944.65 | 0.73760 ms | 0.41313 ms | 21,831 B | 10 |
| Embeddium-2 | 0.32190 ms | 3,106.55 | 0.84890 ms | 0.40553 ms | 21,818 B | 12 |
| Embeddium-3 | 0.32490 ms | 3,077.87 | 0.80660 ms | 0.40415 ms | 21,689 B | 8 |

## JFR 正式窗口

| 项目 | Helios Vulkan | Embeddium OpenGL |
|---|---:|---:|
| 三轮正式窗口时长 | 15.65–15.95 s | 8.08–8.26 s |
| Render thread 可运行 CPU 样本 | 475 / 484 / 486 | 220 / 283 / 247 |
| Render thread 分配样本 | 1,092 / 898 / 1,115 | 201 / 286 / 260 |
| 三轮分配采样权重合计 | 8.75 GB | 1.31 GB |

CPU 样本数会随窗口长度变化，因此下面主要比较三轮汇总后的占比。分配采样权重是 JFR 的估算值，只用于判断来源结构；精确的每帧分配量仍以 ThreadMXBean 指标为准。

### Render thread 顶层帧分类

| 分类 | Helios | Embeddium |
|---|---:|---:|
| LWJGL / JNI | **72.94%** | **71.20%** |
| Minecraft | 9.55% | 22.80% |
| Helios | 10.17% | — |
| Embeddium | — | 1.07% |
| JDK | 3.94% | 3.33% |
| Forge | — | 0.40% |
| Mojang | 0.14% | 0.27% |
| Other | 3.25% | 0.93% |

两侧 Render thread 的可运行样本都主要集中在 LWJGL/JNI 边界。这说明 JFR 能看到 Java 与原生 API 的调用位置，但**不能把 JNI 样本直接当成 GPU 渲染时间**；驱动内部的 GPU 工作仍需 GPU timer query 或平台 GPU 分析器。

### Render thread 顶层方法

| Helios 方法 | 占 Helios Render thread 样本 | Embeddium 方法 | 占 Embeddium Render thread 样本 |
|---|---:|---|---:|
| `org.lwjgl.system.JNI.callPPJI` | 35.99% | `org.lwjgl.system.JNI.invokePV` | 45.73% |
| `org.lwjgl.system.JNI.callPPI` | 15.16% | `org.lwjgl.opengl.GL32C.nglMultiDrawElementsBaseVertex` | 5.20% |
| `net.vulkanmod.render.chunk.graph.SectionGraph.addNode` | 6.44% | `net.minecraft.world.level.LevelReader.getNoiseBiome` | 3.73% |
| `org.lwjgl.system.JNI.callPJJJJPI` | 5.54% | `net.minecraft.world.level.biome.Biome.getSkyColor` | 3.73% |
| `org.lwjgl.system.JNI.callPPPV` | 4.08% | `org.lwjgl.system.JNI.invokeV` | 2.80% |
| `net.minecraft.world.level.LevelReader.getNoiseBiome` | 3.67% | `net.minecraft.world.level.Level.dimensionType` | 2.67% |

Helios 的非 JNI 热点中，`SectionGraph.addNode` 最突出；Embeddium 侧则以 OpenGL multi-draw、天空颜色和 biome 采样相关调用为主。

### Render thread 分配来源

| Helios 分配类别 | 采样权重占比 | Embeddium 分配类别 | 采样权重占比 |
|---|---:|---|---:|
| `net.minecraft.world.phys.Vec3` | **37.12%** | `org.joml.Matrix4f` | **17.67%** |
| `GlSamplerBindings$UnitBinding` | **18.39%** | `net.minecraft.world.phys.Vec3` | 10.63% |
| `Object[]` | 10.33% | `int[]` | 10.61% |
| `org.joml.Matrix4f` | 3.71% | `Object[]` | 7.02% |
| `GuiRenderBatchState$Flush` | 2.49% | `net.minecraft.core.BlockPos` | 6.85% |
| `byte[]` | 2.35% | `org.joml.Matrix3f` | 4.40% |

主要分配调用点：

| Helios 调用点 | 采样权重占比 | Embeddium 调用点 | 采样权重占比 |
|---|---:|---|---:|
| `GlSamplerBindings.snapshot` | **18.39%** | `FastCubicSampler.sampleColor` | **10.61%** |
| `Vec3.add` | 18.25% | `BlockPos.containing` | 6.85% |
| `Vec3.fromRGB24` | 11.84% | `Vec3.add` | 6.40% |
| `Vec3.multiply` | 6.91% | `ArrayDeque.<init>` | 5.55% |
| `Arrays.copyOf` | 3.69% | `ChunkRenderMatrices.from` | 4.08% |

Helios 的分配高度集中在 `Vec3` 和 `GlSamplerBindings.snapshot`；Embeddium 的分配更分散，主要涉及矩阵、颜色采样、`BlockPos` 和集合对象。JFR 分配样本支持优先检查 `GlSamplerBindings.snapshot` 与 `Vec3` 调用路径，但不能仅凭采样占比断定它们贡献了相同比例的帧时间。

## 限制

1. 本轮比较的是 **Helios Vulkan 渲染路径**与 **Embeddium OpenGL 渲染路径**，包含后端差异，不能视为纯 Java 模组逻辑差异。
2. 所有帧指标均在 JFR 开启下采集；JFR 本身有开销，不应把本轮数字与旧的非 JFR 报告直接混用。
3. 基线没有 GPU timer query。整帧间隔包含 CPU、GPU 提交、呈现和操作系统调度，不是纯 GPU 渲染时间。
4. JFR 方法采样是统计抽样；顶层方法占比不是精确 CPU 时间归因。分配采样权重也不是精确分配总量。
5. 当前 Windows JVM 的 ThreadMXBean CPU 时间分辨率仍为 `15.625 ms`，因此原始 CPU 样本保留，但不进入逐帧 CPU 汇总。
6. 这是单个固定轻量场景和单台机器的结果，不能直接推断复杂整合包、高渲染距离、大量实体或 shader 场景中的相对表现。
7. Helios 基线未加载可选 `vulkanmod_fws` 兼容副 JAR；本报告不评价该副 JAR 的集成性能或兼容性。

## 复现

```powershell
./tests/helios-baseline/run.ps1 -Run helios-jfr-20261215 -Repeats 3 -FrameLimit 260 -Jfr
./tests/embeddium-baseline/run.ps1 -Run embeddium-jfr-20261215 -Repeats 3 -FrameLimit 260 -Jfr

java --add-modules jdk.jfr tests/jfr/JfrAnalyzer.java `
  helios-1=run/helios-baseline/helios-jfr-20261215/vulkan-1/benchmark.jfr `
  helios-2=run/helios-baseline/helios-jfr-20261215/vulkan-2/benchmark.jfr `
  helios-3=run/helios-baseline/helios-jfr-20261215/vulkan-3/benchmark.jfr `
  embeddium-1=run/embeddium-baseline/embeddium-jfr-20261215/embeddium-1/benchmark.jfr `
  embeddium-2=run/embeddium-baseline/embeddium-jfr-20261215/embeddium-2/benchmark.jfr `
  embeddium-3=run/embeddium-baseline/embeddium-jfr-20261215/embeddium-3/benchmark.jfr
```

## 证据

- Helios 汇总：[baseline.json](../../run/helios-baseline/helios-jfr-20261215/baseline.json)
- Embeddium 汇总：[baseline.json](../../run/embeddium-baseline/embeddium-jfr-20261215/baseline.json)
- JFR 离线分析：[analysis.json](../../run/jfr-comparison-20261215/analysis.json)
- 机器可读对照摘要：[summary.json](../../run/jfr-comparison-20261215/summary.json)
- Helios 探针说明：[README.md](../helios-baseline/README.md)
- Embeddium 探针说明：[README.md](../embeddium-baseline/README.md)
