# Helios 与 Embeddium 同场景 JFR/GPU 性能对照（2026-12-16，2b3bc14）

## 结论

在当前提交 `2b3bc14b38045e55bf26b2ee2d635ca982b766e2`、同一台机器、同一存档、同一相机和渲染设置下，**原版 + Embeddium 仍明显快于原版 + Helios**，但 Helios 的分配热点已基本收敛：

- Helios Vulkan 的帧间隔中位数是 Embeddium 的 **1.90 倍**，P95 是 **2.24 倍**，中位数 FPS 低 **47.33%**。
- Helios 每帧 Render thread 平均分配量为 **20,443 B**，比 Embeddium 的 **21,764 B** 低 **6.07%**；相对 `adc08af` 报告下降 **49.69%**。
- Helios 的 JFR/native 边界仍由 Vulkan 同步与呈现占据：`vkWaitForFences`、`vkQueuePresentKHR`、`vkAcquireNextImageKHR`、`vkQueueSubmit` 合计占 Render thread 可运行样本的 **78.33%**。
- 独立 GPU 计时中，Helios Vulkan `full_frame` 中位数为 **0.46932 ms**，Embeddium OpenGL `GL_TIME_ELAPSED` 中位数为 **0.18696 ms**，Helios 约为 **2.51 倍**。两者 API 与命令边界不完全相同，该数字只用于同场景相对比较。
- Helios 的 `full_frame - main_pass` 中位数已降至 **0.00036 ms**，说明旧报告中的主通道外额外 GPU 开销在当前场景基本消失；当前差距主要集中在主通道本身和 Vulkan 同步/呈现路径。

| 指标（3 次运行中位数） | Helios Vulkan | Embeddium OpenGL | Helios 相对 Embeddium |
|---|---:|---:|---:|
| FPS | 1,630.26 | 3,095.02 | **-47.33%** |
| 帧间隔中位数 | 0.61340 ms | 0.32310 ms | **+89.85%** |
| 帧间隔平均值 | 0.74125 ms | 0.38852 ms | **+90.79%** |
| 帧间隔 P95 | 1.52710 ms | 0.68290 ms | **+123.62%** |
| 每帧 Render thread 平均分配量 | 20,443 B | 21,764 B | **-6.07%** |

## 环境与方法

| 项目 | 值 |
|---|---|
| Minecraft / Forge / Java | 1.20.1 / 47.4.10 / 17.0.17 |
| CPU / GPU | Ryzen 7 8845H / AMD Radeon 780M Graphics |
| 驱动 | 32.0.11029.1008 |
| 分辨率 / 视距 / 模拟距离 | 960×540 / 6 / 5 |
| FOV / 垂直同步 / 帧上限 | 70 / 关闭 / 260 |
| 预热 / JFR 正式采样 / 重复次数 | 240 帧 / 20,000 帧 / 3 |
| JFR 配置 | `baseline-profile-v1`，Java/Native 采样 5 ms，分配节流 100/s |
| GPU 计时 | Helios Vulkan timestamp query；Embeddium OpenGL `GL_TIME_ELAPSED` |
| GPU 计时样本 | 240 帧预热 + 2,400 帧正式采样 / 3 轮 |
| Helios revision | `2b3bc14b38045e55bf26b2ee2d635ca982b766e2` |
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

Helios 只加载主 JAR 与 GL Redirect Service，不加载可选 `vulkanmod_fws`。本轮新增的 Embeddium GPU timer 只存在于测试探针，不进入发布 JAR，也不改变 Embeddium 渲染逻辑。两组使用相同探针指标：`RenderTickEvent.END` 之间的整帧间隔、Render thread 分配量，以及仅在 `SAMPLE_START` 至 `SAMPLE_STOP` 窗口内统计的 JFR 数据。

## 分次 JFR 结果

| 运行 | 帧间隔中位数 | FPS | P95 | 平均帧间隔 | 平均分配量 | 实体数 |
|---|---:|---:|---:|---:|---:|---:|
| Helios Vulkan-1 | 0.61340 ms | 1,630.26 | 1.55200 ms | 0.74759 ms | 20,443 B | 9 |
| Helios Vulkan-2 | 0.61500 ms | 1,626.02 | 1.52710 ms | 0.74125 ms | 20,429 B | 11 |
| Helios Vulkan-3 | 0.60730 ms | 1,646.63 | 1.51230 ms | 0.73578 ms | 21,340 B | 14 |
| Embeddium-1 | 0.31700 ms | 3,154.57 | 0.68290 ms | 0.38507 ms | 22,241 B | 11 |
| Embeddium-2 | 0.32740 ms | 3,054.37 | 0.77470 ms | 0.40815 ms | 21,701 B | 10 |
| Embeddium-3 | 0.32310 ms | 3,095.02 | 0.66940 ms | 0.38852 ms | 21,764 B | 10 |

三轮均使用 AMD Radeon 780M Graphics，相机、世界时间、天气、分辨率、视距和帧上限一致。实体数存在少量差异，原始证据已保留。

## JFR 正式窗口

| 项目 | Helios Vulkan | Embeddium |
|---|---:|---:|
| 三轮正式窗口时长 | 14.71–14.95 s | 7.70–8.16 s |
| Render thread 可运行样本 | 430 / 436 / 426 | 214 / 287 / 220 |
| Render thread 分配样本 | 223 / 189 / 232 | 324 / 273 / 221 |
| 三轮分配采样权重合计 | 1.242 GB | 1.314 GB |
| 窗口内 GC pause | 5 次 / 28.93 ms | 5 次 / 32.35 ms |

CPU 样本数随窗口长度变化，因此主要比较三轮汇总占比。分配采样权重只用于判断来源结构；精确每帧分配量仍以 ThreadMXBean 指标为准。

### Render thread 顶层帧分类

| 分类 | Helios Vulkan | Embeddium |
|---|---:|---:|
| LWJGL / JNI | **91.64%** | **73.93%** |
| Minecraft | 3.64% | 22.05% |
| JDK | 2.40% | 2.64% |
| Helios | 1.55% | — |
| Other | 0.62% | 0.55% |
| Embeddium | — | 0.42% |
| Forge / Mojang | 0.15% / 0.00% | 0.28% / 0.14% |

### Native API 边界

| 方法 | Helios 样本 | 占 Helios Render thread |
|---|---:|---:|
| `vkWaitForFences` | 701 | **54.26%** |
| `vkQueuePresentKHR` | 180 | **13.93%** |
| `vkAcquireNextImageKHR` | 90 | **6.97%** |
| `vkQueueSubmit` | 41 | **3.17%** |
| 同步/呈现合计 | 1,012 | **78.33%** |
| `vkCmdClearAttachments` | 39 | 3.02% |
| `glfwPollEvents` | 35 | 2.71% |
| `vkCmdBeginRenderPass` | 26 | 2.01% |
| `vkCmdDrawIndexed` | 16 | 1.24% |
| `vkCmdBindPipeline` | 13 | 1.01% |

Embeddium 侧对应为：

| 方法 | 样本 | 占 Embeddium Render thread |
|---|---:|---:|
| `glfwSwapBuffers` | 349 | **48.40%** |
| `nglMultiDrawElementsBaseVertex` | 42 | 5.83% |
| `glfwPollEvents` | 28 | 3.88% |
| `glUseProgram` | 11 | 1.53% |
| `glBindVertexArray` | 11 | 1.53% |
| `nglUniformMatrix4fv` | 11 | 1.53% |

这些样本是统计抽样，native 帧可能包含驱动等待、GPU 积压和呈现节奏，不能直接解释为 CPU 自旋或纯 GPU 时间。

## 分配热点

Helios 当前分配采样权重最高的类别：

| 类别 | 权重占比 |
|---|---:|
| `org.joml.Matrix4f` | 12.17% |
| `net.minecraft.world.phys.Vec3` | 7.88% |
| `Object[]` | 6.49% |
| `net.minecraft.core.BlockPos` | 4.14% |
| `org.joml.Matrix3f` | 2.93% |
| `CallbackInfo` | 2.67% |
| `org.joml.Vector4f` | 2.66% |
| `SamplerManager$SamplerInfo` | 2.07% |
| `RenderStateSnapshot$State` | 1.99% |
| `RenderLevelStageEvent` | 1.78% |
| `GlClearPlan$Value` | 1.59% |
| `Vec3[]` | 1.55% |

旧报告中的 `VBO.recordRoute()`、`Float.valueOf`、`GlFramebufferPlan`、`PipelineState`、`DescriptorSets` 和 `AttachmentFeedbackSnapshots` 分配点，本轮均未再进入 Helios 分配类别或调用点前 20。这与 `c6a0acc` 的分配优化方向一致，但不能据此断言这些路径已完全零分配。

Embeddium 当前最高的分配调用点是：

| 调用点 | 权重占比 |
|---|---:|
| `int[] @ FastCubicSampler.sampleColor` | 12.06% |
| `Vec3 @ Vec3.add` | 9.77% |
| `Object[] @ ArrayDeque.<init>` | 6.74% |
| `Matrix4f @ ChunkRenderMatrices.from` | 5.17% |
| `BlockPos @ BlockPos.containing` | 4.29% |
| `RenderLevelStageEvent @ ForgeHooksClient.dispatchRenderStage` | 3.40% |
| `Matrix4f @ PoseStack.pushPose` | 3.02% |
| `Vec3 @ Vec3.multiply` | 2.61% |

`Matrix4f`、`Vec3`、`BlockPos` 和 Forge 渲染事件是双方共有的 Minecraft/Forge 分配；Helios 特有的剩余热点主要是 `SamplerManager$SamplerInfo`、`RenderStateSnapshot$State` 和 `GlClearPlan$Value`。

## 独立 GPU 计时

GPU 计时使用独立运行，不与无计时 JFR 基线的帧时间混用。Helios 的 Vulkan 时间戳覆盖主命令缓冲从 `gpuBegin` 到 `DefaultMainPass.end()` 中 `gpuEnd` 的渲染命令；Embeddium 的 OpenGL query 覆盖 `GameRenderer.render`。两者范围接近，但 API、驱动和命令提交边界不同。表中数值为三轮对应统计量的中位数。

| 指标 | Helios Vulkan `full_frame` | Embeddium OpenGL `GameRenderer.render` | Helios 相对 Embeddium |
|---|---:|---:|---:|
| 中位数 | 0.46932 ms | 0.18696 ms | **2.51×** |
| P95 | 0.52160 ms | 0.20900 ms | **2.49×** |
| 平均值 | 0.47605 ms | 0.19268 ms | **2.47×** |
| 样本数 | 2,400 × 3 | 2,400 × 3 | — |

Helios 另外记录：

| 指标 | 中位数 | P95 |
|---|---:|---:|
| GPU `main_pass` | 0.46892 ms | 0.52120 ms |
| GPU `full_frame - main_pass` | 0.00036 ms | — |
| CPU `FRAME_FENCE_WAIT` | 0.20115 ms | 0.68850 ms |
| CPU `FRAME_ACQUIRE` | 0.02440 ms | 0.05220 ms |
| CPU `FRAME_SUBMIT` | 0.01660 ms | 0.02620 ms |
| CPU `FRAME_PRESENT` | 0.05990 ms | 0.09200 ms |

CPU 分段是墙钟时间，可能包含等待，不能与 GPU 时间直接相加。当前 `full_frame` 与 `main_pass` 几乎相同，说明主通道之外的额外 GPU 命令已很少；这与旧报告中 `full_frame - main_pass` 中位数约 `0.08496 ms` 相比有明显变化。

## 相对 `adc08af` 报告的变化

| 指标 | Helios 当前相对旧报告 | Embeddium 当前相对旧报告 |
|---|---:|---:|
| 帧间隔中位数 | **-3.48%** | +1.83% |
| 帧间隔 P95 | **-6.79%** | +5.37% |
| 帧间隔平均值 | **-4.64%** | +3.10% |
| 中位数 FPS | **+3.60%** | -1.80% |
| 每帧分配量 | **-49.69%** | -0.15% |

Embeddium 的帧时间同期略升，说明机器或驱动环境存在轻微漂移；Helios 的帧时间、P95 和分配量改善幅度明显更大。Helios 三轮分配采样权重合计从旧报告的 2.431 GB 降至 1.242 GB，正式窗口时长接近，进一步支持分配下降不是采样窗口缩短造成的。

## 优化顺序建议

| 优先级 | 工作 | 预期验证指标 |
|---|---|---|
| **P0** | 在当前提交上重新对照 `frameQueueSize=2/3/4` 与 `immediate/mailbox/fifo` | `FRAME_FENCE_WAIT` P95 下降，`vkWaitForFences`/present/acquire 样本占比下降 |
| **P0** | 检查 Vulkan 帧槽生命周期、semaphore 等待和呈现队列积压 | 整帧 P95 与 GPU `full_frame` 同步下降 |
| **P1** | 减少 `vkCmdClearAttachments`、`vkCmdBeginRenderPass` 等驱动边界调用 | 对应 native 样本减少，主通道 GPU 时间下降 |
| **P1** | 优化 Helios 特有的 `SamplerManager$SamplerInfo`、`RenderStateSnapshot$State`、`GlClearPlan$Value` 分配 | 每帧分配从约 20.4 KB 进一步下降 |
| **P2** | 评估 Minecraft/Forge 共有的 `Matrix4f`、`Vec3`、`BlockPos` 分配 | 双方同时受益，避免误判为 Helios 特有问题 |

当前分配量已不再落后于 Embeddium，后续主要矛盾应转向 Vulkan 同步/呈现和主通道 GPU 成本，而不是继续优先做 Java 分配优化。

## 限制

1. 本比较是 **Helios Vulkan 与 Embeddium OpenGL**，包含后端、驱动调用和呈现路径差异，不能视为纯 Java 模组逻辑差异。
2. JFR 是统计抽样；native 样本不等于 GPU 时间，分配权重也不等于精确分配量。
3. Helios 使用 Vulkan timestamp query，Embeddium 使用 OpenGL `GL_TIME_ELAPSED`，命令边界和驱动实现不同，GPU 数字不是完全等价的微基准。
4. 单个固定轻量场景、单台机器，不能直接推断复杂整合包、高视距、大量实体或 shader 场景。
5. Helios 未加载可选 `vulkanmod_fws` 兼容副 JAR。
6. GPU 计时运行开启了额外探针，其整帧时间不与正式 JFR 基线混用。
7. 新增的 Embeddium GPU timer 与 Mixin 仅用于测试探针，不进入发布 JAR。

## 复现

```powershell
pwsh -NoProfile -ExecutionPolicy Bypass -File ./tests/helios-baseline/run.ps1 -Run helios-jfr-2b3bc14-20261216 -Repeats 3 -FrameLimit 260 -Jfr
pwsh -NoProfile -ExecutionPolicy Bypass -File ./tests/embeddium-baseline/run.ps1 -Run embeddium-jfr-2b3bc14-20261216 -Repeats 3 -FrameLimit 260 -Jfr
pwsh -NoProfile -ExecutionPolicy Bypass -File ./tests/helios-baseline/run.ps1 -Run helios-gpu-2b3bc14-20261216 -Repeats 3 -FrameLimit 260 -Frames 2400 -FrameTiming
pwsh -NoProfile -ExecutionPolicy Bypass -File ./tests/embeddium-baseline/run.ps1 -Run embeddium-gpu-2b3bc14-20261216-final -Repeats 3 -FrameLimit 260 -Frames 2400 -GpuTiming
```

JFR 离线分析命令见 [tests/jfr/README.md](README.md)。

## 证据

- Helios Vulkan JFR 汇总：[baseline.json](../../run/helios-baseline/helios-jfr-2b3bc14-20261216/baseline.json)
- Embeddium JFR 汇总：[baseline.json](../../run/embeddium-baseline/embeddium-jfr-2b3bc14-20261216/baseline.json)
- JFR 离线分析：[analysis.json](../../run/jfr-comparison-2b3bc14-20261216/analysis.json)
- Helios GPU/CPU 分段：[baseline.json](../../run/helios-baseline/helios-gpu-2b3bc14-20261216/baseline.json)
- Embeddium GPU 汇总：[baseline.json](../../run/embeddium-baseline/embeddium-gpu-2b3bc14-20261216-final/baseline.json)
- Helios 逐帧 GPU 数据：[terrain_performance.json](../../run/helios-baseline/helios-gpu-2b3bc14-20261216/vulkan-1/terrain_performance.json)
