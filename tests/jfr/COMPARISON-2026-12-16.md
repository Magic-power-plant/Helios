# Helios 与 Embeddium 同场景 JFR 性能对照（2026-12-16）

## 结论

在当前提交 `49290898a82bb10be9f5f783a51ed6cd8553b59e`、同一台机器、同一存档、同一相机和渲染设置下，**原版 + Embeddium 仍明显快于原版 + Helios Vulkan**。三轮中位数显示 Helios 的帧时间是 Embeddium 的 **2.00 倍**，P95 是 **2.52 倍**，每帧 Render thread 分配量是 **2.45 倍**。

| 指标（3 次运行中位数） | Helios 0.8-alpha / Vulkan | Embeddium 0.3.31 / OpenGL | Helios 相对变化 |
|---|---:|---:|---:|
| FPS | 1,524.86 | 3,053.44 | **-50.06%** |
| 帧间隔中位数 | 0.65580 ms | 0.32750 ms | **+100.24%** |
| 帧间隔平均值 | 0.84183 ms | 0.40729 ms | **+106.69%** |
| 帧间隔 P95 | 1.90240 ms | 0.75380 ms | **+152.37%** |
| 每帧 Render thread 平均分配量 | 53,572 B | 21,836 B | **+145.34%** |

本轮最重要的 Helios 专属热点不是单一 native API，而是一条**延期重建反馈循环**：

1. 固定场景中平均每帧有 **137 个区段尝试重建**，但平均只有 **0.001 个成功排程**；
2. 未就绪区段导致 `SectionGraph.scheduleRebuilds()` 每帧调用 `scheduleGraphUpdate()`；
3. 静态相机因此每帧仍执行完整区段图遍历：**499 次区段访问、1,006 条边**；
4. 图更新又把 `directDrawFrames` 重置为至少 3，导致间接绘制门槛始终无法满足；当前计数器为 **145 次直接绘制、0 次间接绘制**。

JFR 同时显示，Helios Render thread 样本中 **52.16%** 落在 Vulkan fence wait、present、acquire 和 submit 四个 native 边界。它们包含驱动/GPU 等待，不能直接当成 CPU 或 GPU 纯耗时，但说明后端同步与呈现路径是整体差距的主要来源之一。

## 环境与方法

| 项目 | 值 |
|---|---|
| Minecraft / Forge / Java | 1.20.1 / 47.4.10 / 17.0.17 |
| CPU / GPU | Ryzen 7 8845H / AMD Radeon 780M Graphics |
| 驱动 | 32.0.11029.1008 |
| 分辨率 / 视距 / 模拟距离 | 960×540 / 6 / 5 |
| FOV / 垂直同步 / 帧上限 | 70 / 关闭 / 260 |
| 预热 / 正式采样 / 重复次数 | 240 帧 / 20,000 帧 / 3 |
| JFR 配置 | `baseline-profile-v1`，Java/Native 采样 5 ms，分配节流 100/s |
| Helios revision | `49290898a82bb10be9f5f783a51ed6cd8553b59e`，采样时工作树无改动 |
| 存档 / 种子 | `run/render-baseline/part1/prepare/saves/Baseline` / `-343522682` |
| 相机 | `(-399.5, 111.61999988555908, 155.5)`，yaw `0`，pitch `30` |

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

Helios 只加载主 JAR 与 GL Redirect Service，不加载可选 `vulkanmod_fws`。两边使用相同探针指标：`RenderTickEvent.END` 之间的整帧间隔、Render thread 分配量，以及仅在 `SAMPLE_START` 至 `SAMPLE_STOP` 窗口内统计的 JFR 数据。

客户端实体数存在少量差异：Helios 为 10–12，Embeddium 为 8–11。两边天空区域截图完全一致；地形区域平均绝对 RGB 差为 8.65/255，属于 Vulkan 与 OpenGL 后端着色/输出差异，不是像素级等价画面。

## 分次结果

| 运行 | 帧间隔中位数 | FPS | P95 | 平均帧间隔 | 平均分配量 | 实体数 |
|---|---:|---:|---:|---:|---:|---:|
| Helios vulkan-1 | 0.65580 ms | 1,524.86 | 1.93600 ms | 0.84183 ms | 53,572 B | 11 |
| Helios vulkan-2 | 0.65800 ms | 1,519.76 | 1.84500 ms | 0.83589 ms | 53,336 B | 10 |
| Helios vulkan-3 | 0.64950 ms | 1,539.65 | 1.90240 ms | 0.84621 ms | 54,540 B | 12 |
| Embeddium-1 | 0.33470 ms | 2,987.75 | 0.85610 ms | 0.43024 ms | 22,096 B | 11 |
| Embeddium-2 | 0.32750 ms | 3,053.44 | 0.75380 ms | 0.40729 ms | 21,771 B | 10 |
| Embeddium-3 | 0.32370 ms | 3,089.28 | 0.74840 ms | 0.40302 ms | 21,836 B | 8 |

## JFR 正式窗口

| 项目 | Helios Vulkan | Embeddium OpenGL |
|---|---:|---:|
| 三轮正式窗口时长 | 16.72–16.92 s | 8.06–8.60 s |
| Render thread 可运行样本 | 543 / 520 / 559 | 231 / 240 / 229 |
| Render thread 分配样本 | 483 / 500 / 488 | 203 / 206 / 197 |
| 三轮分配采样权重合计 | 3.226 GB | 1.313 GB |
| 窗口内 GC pause | 4 次 / 43.89 ms | 0 次 / 0 ms |

CPU 样本数随窗口长度变化，因此下面主要比较三轮汇总占比。分配采样权重只用于判断来源结构；精确每帧分配量仍以 ThreadMXBean 指标为准。

### Render thread 顶层帧分类

| 分类 | Helios | Embeddium |
|---|---:|---:|
| LWJGL / JNI | **69.11%** | **77.43%** |
| Minecraft | 8.82% | 16.71% |
| Helios | **13.81%** | — |
| Embeddium | — | 0.43% |
| JDK | 3.02% | 2.43% |
| Other | 4.99% | 2.29% |
| Forge / Mojang | 0.24% | 0.72% |

### Render thread 顶层方法

| Helios 方法 | 样本 | 占 Helios | Embeddium 方法 | 样本 | 占 Embeddium |
|---|---:|---:|---|---:|---:|
| `JNI.callPPJI` | 530 | 32.68% | `JNI.invokePV` | 352 | 50.29% |
| `JNI.callPPI` | 238 | 14.67% | `GL32C.nglMultiDrawElementsBaseVertex` | 32 | 4.57% |
| `SectionGraph.addNode` | 159 | **9.80%** | `PalettedContainer.get` | 31 | 4.43% |
| `JNI.callPJJJJPI` | 86 | 5.30% | `JNI.invokeV` | 21 | 3.00% |
| `JNI.callPPPV` | 72 | 4.44% | `LevelReader.getNoiseBiome` | 20 | 2.86% |
| `JNI.invokeV` | 63 | 3.88% | `GL11C.glBindTexture` | 14 | 2.00% |
| `PalettedContainer.get` | 54 | 3.33% | `GL11C.glTexParameteri` | 12 | 1.71% |
| `Long2ByteOpenHashMap.get` | 51 | 3.14% | `GL11C.nglDrawElements` | 11 | 1.57% |
| `JNI.callPV` | 47 | 2.90% | `GL30C.glBindVertexArray` | 9 | 1.29% |
| `LevelReader.getNoiseBiome` | 36 | 2.22% | `GL20C.glUseProgram` | 8 | 1.14% |
| `VFrustum.testFrustum` | 31 | 1.91% | `GL20C.nglUniform4fv` | 7 | 1.00% |

## Helios 热点深挖

### P0：延期重建导致静态场景每帧重走区段图，并禁用间接绘制

JFR 中 `Long2ByteOpenHashMap.get` 的 51 个样本全部来自以下调用链：

```text
Long2ByteOpenHashMap.get
  <- ChunkStatusMap.chunkRenderReady
  <- RenderSection.createCompileTask
  <- RenderSection.rebuildChunkAsync
  <- SectionGraph.scheduleRebuilds
  <- SectionGraph.update
  <- WorldRenderer.setupRenderer
```

当前提交的 1,200 帧计数器复核结果：

| 计数器 | 每帧均值 | 每帧中位数 | 范围 |
|---|---:|---:|---:|
| `SECTION_REBUILDS` | 137.001 | 137 | 137–138 |
| `SECTION_REBUILDS_SCHEDULED` | 0.001 | 0 | 0–1 |
| `SECTION_VISITS` | 499.000 | 499 | 499 |
| `SECTION_EDGES` | 1,006.000 | 1,006 | 1,006 |
| `DIRECT_DRAW_CALLS` | 145.000 | 145 | 145 |
| `INDIRECT_DRAW_CALLS` | 0.000 | 0 | 0 |

源码链路与计数器完全一致：

- [RenderSection.java](../../src/main/java/net/vulkanmod/render/chunk/RenderSection.java#L272) 在 `chunkRenderReady()` 为 false 时返回空任务；
- [SectionGraph.java](../../src/main/java/net/vulkanmod/render/chunk/graph/SectionGraph.java#L230) 将未排程区段标记为 `deferredRebuild`，随后调用 `scheduleGraphUpdate()`；
- [WorldRenderer.java](../../src/main/java/net/vulkanmod/render/chunk/WorldRenderer.java#L222) 消费更新请求，执行完整图遍历，并把 `directDrawFrames` 重置为至少 3；
- [WorldRenderer.java](../../src/main/java/net/vulkanmod/render/chunk/WorldRenderer.java#L510) 的 `shouldUseIndirectDraw()` 在 `directDrawFrames > 0` 时拒绝间接绘制；
- `Config.indirectDraw` 默认为 `true`，但上述反馈循环使实际路径一直是直接绘制。

**建议优先改这里，而不是先优化 `addNode` 的微观指令。** 将未就绪重建项按区块去重并进入等待集合；`ChunkStatusMap.setChunkStatus()` 真正改变就绪状态时唤醒；仅保留有界低频重试，不再因“暂时未就绪”每帧请求完整图更新。脏标记必须保留，区段复用、换世界和视距变化时清理等待项。验收时应看到静态场景的 `SECTION_VISITS` 不再每帧恒定，且 `INDIRECT_DRAW_CALLS` 能实际出现。

### P1：Vulkan 同步与呈现边界占样本过半

深层堆栈分解显示：

| Native 边界 | 样本 | 占 Helios Render thread |
|---|---:|---:|
| `vkWaitForFences` | 484 | **29.84%** |
| `vkQueuePresentKHR` | 229 | **14.12%** |
| `vkAcquireNextImageKHR` | 86 | **5.30%** |
| `vkQueueSubmit` | 47 | **2.90%** |
| 合计 | 846 | **52.16%** |

对应 Java 入口为 `Renderer.beginFrame`（571 样本，35.20%）和 `Renderer.submitFrame`（278 样本，17.14%）。Embeddium 侧同样是 native 主导：`glfwSwapBuffers` 占 50.29%，`glfwPollEvents` 占 3.00%。

这些样本是**可运行线程停在 native 调用中的统计样本**，可能包含驱动等待、GPU 积压和呈现节奏，不能直接解释为 CPU 自旋或纯 GPU 时间。下一步应给主 RenderPass 加 GPU timestamp，并在 CPU 侧分别计时 fence wait、acquire、submit、present；再做 `frameQueueSize` 与 present mode 的独立对照。当前默认帧队列为 2。

### P1：区段图 Java 遍历是最大的非 native 热点

`SectionGraph.addNode` 占全部 Render thread 样本的 **9.80%**；若只统计非 LWJGL 顶层帧，它占 **31.74%**。相关样本还有：

- `VFrustum.testFrustum`：31 样本，1.91%；
- `FrustumIntersection.testAab`：13 样本，0.80%；
- `ChunkStatusMap.chunkRenderReady` 路径：51 样本，3.14%。

当前 GPU 区块剔除默认关闭；即使开启，现有实现仍保留 CPU 精确遍历用于可见性、方块实体和重建调度，因此**不会消除 `addNode` 热点**。应先修复上面的反馈循环，让稳定场景跳过完整遍历，再决定是否需要增量图更新或更保守的候选集。

### P2：生物群系颜色采样仍有连续容器查询

`PalettedContainer.get`（54 样本）、`LevelReader.getNoiseBiome`（36 样本）、`BiomeManager.getNoiseBiomeAtQuart`（7 样本）等仍可在天空/雾色调用链中看到。当前 `BiomeColorSampler` 已复用连续相同 RGB 的解码结果，旧报告中的 `Vec3.fromRGB24` 分配热点已明显下降，但每个采样仍进行 6×6×6 次 biome 查询。

可评估按相机位置缓存静态 biome RGB 立方体，并将昼夜亮度变化与 biome 颜色分离；缓存必须在区块、生物群系或维度变化时失效。该优化优先级低于区段图反馈循环。

### P2：分配热点已转移，但仍高于 Embeddium

Helios 三轮 JFR 分配权重合计 3.226 GB，除以 60,000 帧约为 53.76 KB/帧，与 ThreadMXBean 的 53.57 KB/帧接近。主要来源：

| 分配调用点 | 采样权重占比 | 源码位置 |
|---|---:|---|
| `GuiRenderBatchState$Flush @ beginFlush` | **7.97%** | [GuiRenderBatchState.java](../../src/main/java/net/vulkanmod/integration/render/GuiRenderBatchState.java#L97) |
| `Matrix4f @ VRenderSystem.calculateMVP` | **6.30%** | [VRenderSystem.java](../../src/main/java/net/vulkanmod/vulkan/VRenderSystem.java#L118) |
| `byte[] @ Unsafe.allocateUninitializedArray` | 4.82% | 多个调用方，见下文 |
| `String @ StringConcatHelper.newString` | 3.44% | 多个调用方 |
| `Vec3.add` | 2.87% | Minecraft / Helios 调用路径 |
| `Float.valueOf` | 2.59% | 多个调用方 |
| `VTextureSelector$SamplingSource @ legacySource` | **2.27%** | [VTextureSelector.java](../../src/main/java/net/vulkanmod/vulkan/texture/VTextureSelector.java#L31) |
| `ArrayList$Itr @ ArrayList.iterator` | 2.06% | 多个调用方 |
| `BlockPos.containing` | 1.92% | Minecraft 调用路径 |
| `PipelineState.<init>` 的 `int[]` | 1.38% | [PipelineState.java](../../src/main/java/net/vulkanmod/vulkan/shader/PipelineState.java#L31) |

其中 `VanillaShaders.applyRenderSystemSamplers()` 同时贡献了约 2.27% 的 String 和 1.75% 的 `byte[]`；源码在每次调用时拼接 `"Sampler" + i`。优先可做的低风险优化是：

1. 在 `VRenderSystem.calculateMVP()` 复用渲染线程私有 `Matrix4f`，避免每次两个新对象；
2. 预计算 12 个 sampler 名称和每个槽位的 `SamplingSource`；
3. 评估 `GlSmallState.blendColor()` 的克隆是否能改为内部只读访问或显式拷贝接口；
4. 在保证嵌套 flush 生命周期的前提下减少 `Flush` token 分配。

Embeddium 的主要分配来源则是 `FastCubicSampler.sampleColor` 的 `int[]`（12.22%）、`ArrayDeque.<init>`（7.29%）、`Vec3.add`（7.11%）和 `BlockPos.containing`（4.05%）。Helios 的分配更集中在自身 GUI、矩阵和 sampler 状态路径。

## 优化顺序建议

| 优先级 | 工作 | 预期验证指标 |
|---|---|---|
| **P0** | 移除未就绪重建的每帧图更新反馈，改为状态变更唤醒 + 有界重试 | 静态场景图访问不再恒定；成功重建延迟不恶化；间接绘制出现 |
| **P1** | 增加 GPU timestamp 与 fence/acquire/submit/present 分段计时 | 区分 GPU 主通道、驱动等待和呈现节奏 |
| **P1** | 复用 MVP 矩阵，预计算 sampler 名称与 `SamplingSource` | 每帧分配下降，画面与状态回归通过 |
| **P2** | biome RGB 立方体缓存与亮度分离 | 降低 `PalettedContainer.get` 样本，天空/雾颜色不变 |
| **P2** | GUI flush token 与相邻批次优化 | 降低 GUI 分配和 flush 次数，覆盖嵌套与异常路径 |

## 限制

1. 本轮比较的是 **Helios Vulkan** 与 **Embeddium OpenGL**，包含后端、驱动调用和呈现路径差异，不能视为纯 Java 模组逻辑差异。
2. JFR 是统计抽样；native 样本不等于 GPU 时间，分配权重也不等于精确分配量。
3. 单个固定轻量场景、单台机器，不能直接推断复杂整合包、高视距、大量实体或 shader 场景。
4. Helios 未加载可选 `vulkanmod_fws` 兼容副 JAR。
5. 计数器复核使用 `-TerrainProfile` 的 1,200 帧诊断配置，仅用于确认每帧结构；其 CPU 分段开销不与正式 JFR 基线混用。
6. 两边地形截图不是像素级等价，天空一致；性能对照使用相同世界、相机和设置，但不宣称后端输出完全一致。

## 复现

```powershell
./tests/helios-baseline/run.ps1 -Run helios-jfr-20261216-current -Repeats 3 -FrameLimit 260 -Jfr
./tests/embeddium-baseline/run.ps1 -Run embeddium-jfr-20261216-current -Repeats 3 -FrameLimit 260 -Jfr
./tests/helios-baseline/run.ps1 -Run helios-hotspot-counters-20261216 -Repeats 1 -FrameLimit 260 -Frames 1200 -TerrainProfile

java --add-modules jdk.jfr tests/jfr/JfrAnalyzer.java `
  helios-1=run/helios-baseline/helios-jfr-20261216-current/vulkan-1/benchmark.jfr `
  helios-2=run/helios-baseline/helios-jfr-20261216-current/vulkan-2/benchmark.jfr `
  helios-3=run/helios-baseline/helios-jfr-20261216-current/vulkan-3/benchmark.jfr `
  embeddium-1=run/embeddium-baseline/embeddium-jfr-20261216-current/embeddium-1/benchmark.jfr `
  embeddium-2=run/embeddium-baseline/embeddium-jfr-20261216-current/embeddium-2/benchmark.jfr `
  embeddium-3=run/embeddium-baseline/embeddium-jfr-20261216-current/embeddium-3/benchmark.jfr
```

## 证据

- Helios 汇总：[baseline.json](../../run/helios-baseline/helios-jfr-20261216-current/baseline.json)
- Embeddium 汇总：[baseline.json](../../run/embeddium-baseline/embeddium-jfr-20261216-current/baseline.json)
- JFR 离线分析：[analysis.json](../../run/jfr-comparison-20261216-current/analysis.json)
- 机器可读对照摘要：[summary.json](../../run/jfr-comparison-20261216-current/summary.json)
- 深层 native/Java 调用链分析：[deep-all.txt](../../run/jfr-comparison-20261216-current/deep-all.txt)
- 当前提交计数器复核：[terrain_performance.json](../../run/helios-baseline/helios-hotspot-counters-20261216/vulkan-1/terrain_performance.json)
- 探针说明：[tests/jfr/README.md](README.md)
