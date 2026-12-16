# Helios 与 Embeddium 同场景 JFR 性能对照（2026-12-16，adc08af）

## 结论

在当前提交 `adc08afcff206163ddea689eac0db841ca56ea78`、同一台机器、同一存档、同一相机和渲染设置下，**原版 + Embeddium 仍明显快于原版 + Helios**。三轮中位数显示：

- Helios Vulkan 的帧间隔是 Embeddium 的 **2.00 倍**，P95 是 **2.53 倍**，每帧 Render thread 分配量是 **1.86 倍**。
- 旧报告中的 `SectionGraph.addNode` 每帧热点已基本消失。当前最大 JFR 热点是 Vulkan fence、present、acquire、submit 四类原生边界，合计占 Helios Vulkan Render thread 可运行样本的 **75.32%**。
- 当前最明确、低风险的 Java 分配热点是 `VBO.recordRoute()`：即使 VBO 诊断未启用，也会在调用 `VboRouteDiagnostics.record()` 前 eager 求值 `VertexFormat.toString()`。

| 指标（3 次运行中位数） | Helios Vulkan | Embeddium OpenGL | Helios Vulkan 相对 Embeddium |
|---|---:|---:|---:|
| FPS | 1,573.56 | 3,151.59 | **-50.07%** |
| 帧间隔中位数 | 0.63550 ms | 0.31730 ms | **+100.28%** |
| 帧间隔平均值 | 0.77730 ms | 0.37684 ms | **+106.27%** |
| 帧间隔 P95 | 1.63830 ms | 0.64810 ms | **+152.79%** |
| 每帧 Render thread 平均分配量 | 40,632 B | 21,796 B | **+86.42%** |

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
| Helios revision | `adc08afcff206163ddea689eac0db841ca56ea78`，采样时工作树无改动 |
| 存档 / 种子 | `run/render-baseline/part1/prepare/saves/Baseline` / `-343522682` |
| 相机 | `(-399.5, 111.61999988555908, 155.5)`，yaw `0`，pitch `30` |

实际模组集合：

```text
Helios Vulkan:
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

Helios 只加载主 JAR 与 GL Redirect Service，不加载可选 `vulkanmod_fws`。两组使用相同探针指标：`RenderTickEvent.END` 之间的整帧间隔、Render thread 分配量，以及仅在 `SAMPLE_START` 至 `SAMPLE_STOP` 窗口内统计的 JFR 数据。客户端实体数有少量差异（9–12），原始证据已保留。

## 分次结果

| 运行 | 帧间隔中位数 | FPS | P95 | 平均帧间隔 | 平均分配量 | 实体数 |
|---|---:|---:|---:|---:|---:|---:|
| Helios Vulkan-1 | 0.63550 ms | 1,573.56 | 1.63830 ms | 0.77730 ms | 40,656 B | 11 |
| Helios Vulkan-2 | 0.64175 ms | 1,558.24 | 1.66450 ms | 0.77780 ms | 40,453 B | 10 |
| Helios Vulkan-3 | 0.62390 ms | 1,602.82 | 1.61120 ms | 0.75693 ms | 40,632 B | 10 |
| Embeddium-1 | 0.31840 ms | 3,140.70 | 0.79640 ms | 0.39214 ms | 21,745 B | 11 |
| Embeddium-2 | 0.31730 ms | 3,151.59 | 0.62970 ms | 0.37684 ms | 21,797 B | 12 |
| Embeddium-3 | 0.31530 ms | 3,171.58 | 0.64810 ms | 0.37654 ms | 21,796 B | 9 |

## JFR 正式窗口

| 项目 | Helios Vulkan | Embeddium |
|---|---:|---:|
| 三轮正式窗口时长 | 15.14–15.55 s | 7.52–7.84 s |
| Render thread 可运行样本 | 453 / 461 / 427 | 254 / 217 / 210 |
| Render thread 分配样本 | 423 / 362 / 374 | 215 / 203 / 201 |
| 三轮分配采样权重合计 | 2.431 GB | 1.307 GB |
| 窗口内 GC pause | 7 次 / 19.43 ms | 1 次 / 11.39 ms |

CPU 样本数随窗口长度变化，因此主要比较三轮汇总占比。分配采样权重只用于判断来源结构；精确每帧分配量仍以 ThreadMXBean 指标为准。

### Render thread 顶层帧分类

| 分类 | Helios Vulkan | Embeddium |
|---|---:|---:|
| LWJGL / JNI | **89.93%** | **77.97%** |
| Minecraft | 6.41% | 15.12% |
| Helios | 1.34% | — |
| Embeddium | — | 2.79% |
| JDK | 1.49% | 2.50% |
| Other | 0.67% | 1.03% |
| Forge / Mojang | 0.15% | 0.59% |

### Helios Vulkan 顶层方法

| 方法 | 样本 | 占 Helios Vulkan |
|---|---:|---:|
| `JNI.callPPJI` | 789 | **58.84%** |
| `JNI.callPPI` | 152 | 11.33% |
| `JNI.callPJJJJPI` | 74 | 5.52% |
| `JNI.callPPPV` | 51 | 3.80% |
| `JNI.callPPV` | 45 | 3.36% |
| `LevelReader.getNoiseBiome` | 34 | 2.54% |
| `JNI.invokeV` | 33 | 2.46% |
| `JNI.callPV` | 29 | 2.16% |
| `PalettedContainer.get` | 9 | 0.67% |
| `JNI.callPJJV` | 7 | 0.52% |

`SectionGraph.addNode` 本轮仅出现 3 个样本，占 0.22%，已不是主要热点。

## Helios 热点深挖

### P0：Vulkan 同步与呈现边界占样本过半

深层堆栈分解显示：

| Native 边界 | 样本 | 占 Helios Vulkan Render thread |
|---|---:|---:|
| `vkWaitForFences` | 748 | **55.78%** |
| `vkQueuePresentKHR` | 147 | **10.96%** |
| `vkAcquireNextImageKHR` | 74 | 5.52% |
| `vkQueueSubmit` | 41 | 3.06% |
| 合计 | 1,010 | **75.32%** |
| `vkCmdClearAttachments` | 47 | 3.50% |
| `vkCmdBeginRenderPass` | 38 | 2.83% |
| `glfwPollEvents` | 33 | 2.46% |

对应 Java 入口为 `Renderer.beginFrame`、`Renderer.submitFrame` 和 `Renderer.endFrame`。Embeddium 侧同样是 native 主导：`glfwSwapBuffers` 占 50.95%，`glfwPollEvents` 占 2.94%。

这些样本是**可运行线程停在 native 调用中的统计样本**，可能包含驱动等待、GPU 积压和呈现节奏，不能直接解释为 CPU 自旋或纯 GPU 时间。1,200 帧 CPU/GPU 分段探针给出补充证据：

| 分段 | 中位数 | P95 |
|---|---:|---:|
| GPU `full_frame` | 0.53690 ms | — |
| GPU `main_pass` | 0.45194 ms | — |
| CPU `FRAME_FENCE_WAIT` | 0.06780 ms | 0.62770 ms |
| CPU `FRAME_ACQUIRE` | 0.03280 ms | 0.06820 ms |
| CPU `FRAME_SUBMIT` | 0.02115 ms | 0.03380 ms |
| CPU `FRAME_PRESENT` | 0.07285 ms | 0.13730 ms |

当前默认帧队列为 2，实际 present mode 为 `immediate`。优先实验方向是 `frameQueueSize=3/4` 与 `mailbox/fifo` 的独立对照，同时检查主通道之外的 pass 切换、clear 和 readback 是否造成额外 GPU 等待。

### P0：`VBO.recordRoute()` 在诊断关闭时仍分配字符串

JFR 分配深挖显示，`VBO.recordRoute()` 路径贡献约 **8.3%** 的 Helios Vulkan 分配采样权重：

- `byte[] @ Unsafe.allocateUninitializedArray <- VBO.recordRoute`：4.44%
- `ReferencePipeline$3 @ map <- VBO.recordRoute`：1.54%
- `String @ StringConcatHelper.newString <- VBO.recordRoute`：1.30%
- `byte[] @ AbstractMapEntry.toString <- VBO.recordRoute`：1.02%

源码原因明确：[VBO.java](../../src/main/java/net/vulkanmod/render/VBO.java#L195) 在调用 `VboRouteDiagnostics.record()` 前，先把 `sourceVertexFormat.toString()` 和 requested format 的 `toString()` 作为参数求值；而 [VboRouteDiagnostics.java](../../src/main/java/net/vulkanmod/render/VboRouteDiagnostics.java#L25) 的 `ENABLED` 检查发生在方法内部。因此即使 `vulkanmod.devVboRoutes=false`，字符串、stream 和临时数组仍已分配。

建议把启用检查前移到调用点，或让 diagnostics 接收 format/pipeline 对象与 supplier，在确认需要记录时才 `toString()`。这是低风险、预期收益明确的优化。

### P1：Framebuffer plan 在 clear 路径重复构建

`GlFramebufferPlan.drawBuffers()` 每次调用都会创建 `HashSet`、多个 `int[]` 和 `Selection`；`VkGlFramebuffer.clear()` 又通过 `currentPlan()` 重新构建 plan。相关分配包括：

- `HashMap.resize <- GlFramebufferPlan.drawBuffers`：2.31%
- `Selection.<init>` 的 `int[]`：1.25%
- `GlFramebufferPlan.drawBuffers` 的 `int[]`：1.14%
- `GlFramebufferPlan.<init>` 的 `int[]`：1.05%
- `HashSet.<init>`：0.77%
- `VkGlFramebuffer.describe` 的 `Attachment`：0.89%

见 [GlFramebufferPlan.java](../../src/main/java/net/vulkanmod/integration/opengl/GlFramebufferPlan.java#L72) 和 [VkGlFramebuffer.java](../../src/main/java/net/vulkanmod/gl/VkGlFramebuffer.java#L415)。由于只有 8 个 color slot，可用位掩码替代 `HashSet`；并按 draw/read buffer、attachment 和资源版本缓存不可变 plan，避免每次 clear 重建。

### P1：PipelineState、descriptor 和 uniform 路径仍有可消除分配

主要来源：

- `PipelineState.getCurrentPipelineState`：1.85%
- `PipelineState.<init>` 的 `int[]`：1.68%
- `StencilFaceState.from`：1.11%
- `DepthStencilAttachmentState.hashCode` 的 `Object[]`：0.79%
- `AttachmentFeedbackSnapshots.prepare` 的 `ArrayList$Itr`：1.31%
- `DescriptorSets.updateUniforms` 的 `ArrayList$Itr`：1.27%
- `SwapChain.getColorAttachments` 的新数组：0.99%
- `DescriptorSets$FramebufferContext` 的附件数组：0.78%

对应源码：[PipelineState.java](../../src/main/java/net/vulkanmod/vulkan/shader/PipelineState.java#L31)、[AttachmentFeedbackSnapshots.java](../../src/main/java/net/vulkanmod/vulkan/shader/AttachmentFeedbackSnapshots.java#L34)、[DescriptorSets.java](../../src/main/java/net/vulkanmod/vulkan/shader/DescriptorSets.java#L104)、[SwapChain.java](../../src/main/java/net/vulkanmod/vulkan/framebuffer/SwapChain.java#L297)。

建议用紧凑状态键缓存 `PipelineState`，复用附件数组；把 enhanced-for 改成索引循环；在没有 feedback loop 时提前返回，避免分配 iterator。

### P1：`Supplier<Float>` 导致统一变量每帧装箱

`Float.valueOf` 占 Helios Vulkan 分配权重 **4.16%**。深层调用栈全部来自：

```text
Float.valueOf
  <- Uniforms.<lambda>
  <- Vec1f.update
  <- AlignedStruct.update
  <- DescriptorSets.updateUniforms
```

[Vec1f.java](../../src/main/java/net/vulkanmod/vulkan/shader/layout/Vec1f.java#L9) 使用 `Supplier<Float>`，每次读取都会装箱。可引入 primitive `FloatSupplier` 或专用 `float` getter，在保持 public API 兼容的前提下让内部热路径不再装箱。

### P2：biome 查询仍有样本，但已非首要矛盾

Helios Vulkan 中 `LevelReader.getNoiseBiome` 34 样本（2.54%）、`PalettedContainer.get` 9 样本（0.67%）。当前 `BiomeColorCache` 已减少连续容器查询，但天空/雾色调用链仍存在。优先级低于 Vulkan 同步路径和上述分配热点。

## 旧热点复核

当前提交的 1,200 帧分段探针显示：

| 计数器 | 1,200 帧总量 | 每帧均值 |
|---|---:|---:|
| `SECTION_REBUILDS` | 1 | 0.00083 |
| `SECTION_REBUILDS_SCHEDULED` | 1 | 0.00083 |
| `SECTION_VISITS` | 5,489 | 4.57 |
| `SECTION_EDGES` | 11,066 | 9.22 |
| 图遍历 | 11 | 0.0092 |
| `DIRECT_DRAW_CALLS` | 3,190 | 2.66 |
| `INDIRECT_DRAW_CALLS` | 7,068 | 5.89 |
| `INDIRECT_DRAW_ITEMS` | 170,810 | 142.34 |

与旧报告相比，静态场景不再每帧尝试 137 次重建，也不再每帧重走 499 个区段；间接绘制已实际出现。`SectionGraph` 反馈循环已不是当前首要热点。

## 相对 2026-12-16 旧报告的变化

旧报告对应 `4929089`。同场景、同 JFR 配置下：

| 指标 | Helios Vulkan 当前相对旧报告 | Embeddium 当前相对旧报告 |
|---|---:|---:|
| 帧间隔中位数 | **-3.10%** | -3.11% |
| 帧间隔 P95 | **-13.88%** | -14.02% |
| 帧间隔平均值 | **-7.67%** | -7.48% |
| 每帧分配量 | **-24.15%** | -0.18% |

Embeddium 的帧时间也同步下降，说明机器/驱动环境没有明显漂移；Helios 的 P95 和分配量改善幅度更大，与区段延期重建、biome 缓存和分配优化方向一致。

## 优化顺序建议

| 优先级 | 工作 | 预期验证指标 |
|---|---|---|
| **P0** | 对 `frameQueueSize`、present mode、主通道外 pass/clear/readback 做独立对照 | `FRAME_FENCE_WAIT` P95 下降，GPU `main_pass` 与整帧差距缩小 |
| **P0** | `VBO.recordRoute()` 诊断关闭时避免 `toString()` | 每帧分配下降约 3 KB 以上，VBO route 诊断开启时行为不变 |
| **P1** | 缓存 Framebuffer plan，位掩码替代 `HashSet` | clear 路径分配和 `HashMap.resize` 样本下降 |
| **P1** | 复用 PipelineState/附件数组，消除热路径 iterator | `PipelineState`、`ArrayList$Itr` 分配样本下降 |
| **P1** | `Vec1f` 改 primitive supplier | `Float.valueOf` 样本消失 |
| **P2** | biome 查询缓存与增量失效 | `getNoiseBiome`/`PalettedContainer.get` 样本下降 |

## 限制

1. 本比较是 **Helios Vulkan 与 Embeddium OpenGL**，包含后端、驱动调用和呈现路径差异，不能视为纯 Java 模组逻辑差异。
2. JFR 是统计抽样；native 样本不等于 GPU 时间，分配权重也不等于精确分配量。
3. 单个固定轻量场景、单台机器，不能直接推断复杂整合包、高视距、大量实体或 shader 场景。
4. Helios 未加载可选 `vulkanmod_fws` 兼容副 JAR。
5. CPU/GPU 分段探针开启了额外 instrumentation，其帧时间不与正式 JFR 基线混用；只用它确认分段结构和计数器。
6. 本轮未对 Embeddium 使用 GPU timer query，因此不能从 JFR 得出双方纯 GPU 耗时对比。

## 复现

```powershell
./tests/helios-baseline/run.ps1 -Run helios-jfr-adc08af-20261216 -Repeats 3 -FrameLimit 260 -Jfr
./tests/embeddium-baseline/run.ps1 -Run embeddium-jfr-adc08af-20261216 -Repeats 3 -FrameLimit 260 -Jfr
./tests/helios-baseline/run.ps1 -Run helios-profile-adc08af-20261216 -Repeats 1 -FrameLimit 260 -Frames 1200 -TerrainProfile

java --add-modules jdk.jfr tests/jfr/JfrAnalyzer.java `
  helios-1=run/helios-baseline/helios-jfr-adc08af-20261216/vulkan-1/benchmark.jfr `
  helios-2=run/helios-baseline/helios-jfr-adc08af-20261216/vulkan-2/benchmark.jfr `
  helios-3=run/helios-baseline/helios-jfr-adc08af-20261216/vulkan-3/benchmark.jfr `
  embeddium-1=run/embeddium-baseline/embeddium-jfr-adc08af-20261216/embeddium-1/benchmark.jfr `
  embeddium-2=run/embeddium-baseline/embeddium-jfr-adc08af-20261216/embeddium-2/benchmark.jfr `
  embeddium-3=run/embeddium-baseline/embeddium-jfr-adc08af-20261216/embeddium-3/benchmark.jfr
```

## 证据

- Helios Vulkan 汇总：[baseline.json](../../run/helios-baseline/helios-jfr-adc08af-20261216/baseline.json)
- Embeddium 汇总：[baseline.json](../../run/embeddium-baseline/embeddium-jfr-adc08af-20261216/baseline.json)
- JFR 离线分析：[analysis.json](../../run/jfr-comparison-adc08af-20261216/analysis.json)
- CPU/GPU 分段与计数器：[terrain_performance.json](../../run/helios-baseline/helios-profile-adc08af-20261216/vulkan-1/terrain_performance.json)
- 分段汇总：[baseline.json](../../run/helios-baseline/helios-profile-adc08af-20261216/baseline.json)
