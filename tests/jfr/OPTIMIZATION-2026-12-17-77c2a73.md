# Helios Vulkan 性能差距深度分析与优化路线图（2026-12-17，77c2a73）

## 1. 结论摘要

基于当前提交 `77c2a73edf6794b0ec62eae05a6236959d62ad9c` 的 JFR、GPU timestamp、offscreen 和交换链矩阵实验，**Helios Vulkan 与 Embeddium OpenGL 的差距主要由三部分构成：swapchain/呈现路径、CUTOUT_MIPPED 主通道 GPU 成本、地形绘制 CPU 准备**。Java 分配已不是主要矛盾。

关键结论：

1. **端到端仍落后**：Helios 帧间隔中位数 `0.6305 ms`，Embeddium `0.3666 ms`，Helios 为 `1.72×`；GPU `full_frame` 为 `0.3796 ms` 对 `0.2100 ms`，为 `1.81×`。
2. **渲染核心本身已足够快**：Helios offscreen 三轮中位数 `0.3420 ms`，已经低于 Embeddium 的 onscreen `0.3666 ms`。这说明当前端到端差距很大一部分来自 swapchain acquire/present、驱动呈现节奏和帧槽调度，而不是所有渲染工作都更慢。
3. **6 图像 + 3 帧槽能显著收窄长尾**：同场景三轮中位数从默认 q2/3 图像的 `0.56295 ms / P95 1.1378 ms` 降到 `0.5492 ms / P95 0.8047 ms`；长 GPU 空档从每轮 `335/1446/63` 降到 `15/29/21`。
4. **GPU 热点高度集中**：详细计时中 `terrain_CUTOUT_MIPPED` 平均 `0.3177 ms`、中位数 `0.3118 ms`，约占 `full_frame` 的 **79%**；offscreen 下仍有 `0.2702 ms`。要匹配 Embeddium 的 GPU 总时间，需要把这一层降低约 **40%–45%**。
5. **Java 分配已领先**：Helios 每帧分配 `17.3 KB`，Embeddium `21.8 KB`。JFR 中 Helios 特有 Java 方法样本很少，Render thread 样本主要集中在 LWJGL/Vulkan native 边界。
6. **两个低成本 CPU 优化值得先做**：删除地形绘制中重复的 `uploadAndBindUBOs`，以及为 descriptor bind 增加版本/集合缓存。初步 A/B 中前者中位数改善约 7%，但 P95 受噪声影响，需要 ABBA 复测。

## 2. 差距分解

| 层次 | Helios | Embeddium | 差距 | 解释 |
|---|---:|---:|---:|---|
| 端到端帧间隔中位数 | 0.6305 ms | 0.3666 ms | +0.2639 ms | 最终优化目标 |
| GPU `full_frame` 中位数 | 0.3796 ms | 0.2100 ms | +0.1696 ms | 约占端到端差距 64%，但 GPU 与 CPU 流水线重叠，不能简单相加 |
| Render thread CPU 负载 | 4.99% | 4.32% | +0.67% 机器总容量 | 约等于 0.79 核对 0.69 核；Helios 高约 15.5% |
| 每帧分配 | 17.3 KB | 21.8 KB | -20.6% | Helios 已领先 |
| offscreen 帧间隔中位数 | 0.3420 ms | — | — | Helios 无呈现路径时已快于 Embeddium onscreen |
| q3/6 onscreen 帧间隔中位数 | 0.5492 ms | 0.3666 ms | +0.1826 ms | 交换链调优后仍需继续优化 |
| q3/6 GPU `full_frame` | 0.3669 ms | 0.2100 ms | +0.1569 ms | GPU 主通道仍是硬缺口 |

Render thread 的 `ThreadCPULoad` 是相对整机 16 个逻辑线程的百分比，不是单核占用率。Windows 线程 CPU 时间量化为 15.625 ms，因此均值比逐帧 ThreadMXBean 差值更可靠。

## 3. 本轮补充实验

| 实验 | 帧间隔中位数 | P95 | GPU `full_frame` 中位数 | GPU P95 | 长 GPU 空档数 | 说明 |
|---|---:|---:|---:|---:|---:|---|
| 默认 q2 / 3 图像，3 轮 | 0.56295 ms | 1.1378 ms | 0.37960 ms | 0.44048 ms | 335 / 1446 / 63 | 当前默认配置 |
| 6 图像 / q2，1 轮 | 0.56405 ms | 0.8550 ms | 0.36936 ms | 0.41232 ms | 38 | 主要改善长尾 |
| 6 图像 / q3，3 轮 | 0.54920 ms | 0.8047 ms | 0.36686 ms | 0.41016 ms | 15 / 29 / 21 | 当前最佳 onscreen 配置 |
| offscreen，3 轮 | 0.34195 ms | 0.5212 ms | 0.28966 ms | 0.34068 ms | 21 / 22 / 20 | 去掉 acquire/present |
| `early_fragment_tests`，1 轮 | 0.5655 ms | 0.9797 ms | 0.38274 ms | 0.46025 ms | 92 | AMD 上无收益，已恢复 |
| 去掉 alpha discard，1 轮 | 0.6947 ms | 1.3947 ms | 0.43128 ms | 0.50148 ms | 371 | 明显变差，已恢复 |
| 删除重复 descriptor bind，3 轮 | 0.5100 ms | 0.9047 ms | 0.36960 ms | 0.42976 ms | 48 / 521 / 31 | 中位数改善，但噪声大，需 ABBA |

所有临时 shader/Java 实验均已恢复，当前工作树只保留测试报告和索引修改。

## 4. 代码级根因

### 4.1 Swapchain、帧槽与呈现路径

`Renderer.beginFrame()` 先等待当前帧槽 fence，再以无限超时调用 `vkAcquireNextImageKHR`；`submitFrame()` 提交后立即 `vkQueuePresentKHR`。该结构本身正确，但 q2/3 图像时 GPU 稍有波动就会形成“槽 fence → acquire → submit → present”的串行气泡。

本轮数据：

- 默认 q2/3 图像：`FRAME_ACQUIRE` 中位数 `0.0444 ms`，`FRAME_PRESENT` `0.0814 ms`，两者直接可见开销约 `0.126 ms`。
- q3/6 图像：`FRAME_ACQUIRE` `0.0379 ms`，`FRAME_PRESENT` `0.07795 ms`，直接开销约 `0.116 ms`。
- q3/6 onscreen 与 offscreen 的帧间隔中位数差约 `0.207 ms`，说明除直接 API 时间外，还有驱动呈现节奏、交换链图像初始化和帧间空档。
- q3/6 将 GPU 空档 P95 从默认的 `0.7235 ms` 降到 `0.2951 ms`，长尾改善远大于中位数改善。

建议：

1. 对高刷新/不限帧场景默认评估 **3 帧槽 + 6 张交换链图像**，保留自动回退到 2 槽/表面最小值的路径。
2. 当 graphics/present 属于同一 queue family 时，直接复用同一个 `VkQueue` handle，避免两个队列包装对象带来的驱动同步歧义；本机日志显示两者均为 family 0。
3. 为 acquire 增加有限超时/跳过策略实验，避免最小化或桌面合成器卡顿时 Render thread 无限阻塞。
4. 记录输入延迟，确认 q3 相比 q2 只增加一帧准备深度，而不是额外排队。

### 4.2 主通道与 CUTOUT_MIPPED

详细 GPU 分段：

| 分段 | onscreen 均值 | onscreen 中位数 | offscreen 均值 | offscreen 中位数 |
|---|---:|---:|---:|---:|
| `full_frame` | 0.4013 ms | 0.3894 ms | 0.3275 ms | 0.3237 ms |
| `terrain_CUTOUT_MIPPED` | 0.3177 ms | 0.3118 ms | 0.2702 ms | 0.2676 ms |
| `terrain_TRANSLUCENT` | 0.0451 ms | 0.0439 ms | 0.0418 ms | 0.0408 ms |
| `terrain_SOLID` | 0.0437 ms | 0.0427 ms | 0.0069 ms | 0.0067 ms |
| `terrain_TRIPWIRE` | 0.0285 ms | 0.0278 ms | 0.0244 ms | 0.0239 ms |
| `terrain_CUTOUT` | 0.0268 ms | 0.0260 ms | 0.0276 ms | 0.0265 ms |

CUTOUT_MIPPED 是唯一决定性热点。当前 shader 使用 alpha discard；本轮实验表明：

- 加入 `layout(early_fragment_tests)` 在 Radeon 780M 上没有收益，GPU 中位数反而从 `0.3634` 升到 `0.3827 ms`。
- 去掉 discard 后 GPU 中位数升到 `0.4313 ms`，因为透明像素开始写入颜色/深度并产生额外 overdraw。
- 因此不能简单删除 discard 或套用 early-Z；应先测量 fragment shader invocation、primitive 数量和 overdraw，再决定是否做 depth prepass。

当前每帧还有 3 次主目标 clear、1 次 render pass begin/end、约 2.46 次布局 transition 和 2.19 次 barrier。单独看都不大，但 iGPU 对 tile 初始化、attachment load/store 和布局切换敏感。

建议：

1. 启用 `pipelineStatisticsQuery`，针对 CUTOUT_MIPPED 测量 `FRAGMENT_SHADER_INVOCATIONS`、`PRIMITIVES_GENERATED`、`VERTEX_SHADER_INVOCATIONS`，计算实际 overdraw。
2. 如果 overdraw 明显大于 1.5–2×，优先测试 **CUTOUT_MIPPED depth prepass** 或 **逐四边形背面剔除**，而不是全场景 prepass。
3. 当前 `OrderedSideCulling` 已跳过约 `141,210` 个索引/帧，原始不透明索引约 `501,240`，即约 28%。下一步可在保持顶点顺序的前提下，对 UNDEFINED 桶内的单个四边形做视向背面剔除；对非立方体/自定义几何保留回退。
4. 将地形 fog 从片元阶段的“球距离 + 柱距离 + max”改为顶点阶段计算单个 fog 因子，减少 fragment ALU 和插值量；需截图/像素校验，因为 `max` 的插值语义可能略有差异。
5. 复核主 render pass 的 `LOAD_OP_CLEAR` 与 Minecraft 首次显式 clear 是否重复，尽量合并为一次 attachment clear。

### 4.3 地形绘制 CPU 与 descriptor

详细 CPU 分段（均值，包含嵌套）：

| 项目 | 数值 |
|---|---:|
| `TERRAIN_SETUP` | 0.1874 ms |
| `FRAME_PRESENT` | 0.0971 ms |
| `FRAME_ACQUIRE` | 0.0507 ms |
| `FRAME_SUBMIT` | 0.0362 ms |
| `FRAME_FENCE_WAIT` | 0.0359 ms |
| `COMMAND_DRAW` | 0.0157 ms |
| `UNIFORM_EVALUATION` | 0.0128 ms |
| `DESCRIPTOR_UPDATE` | 0.0117 ms |
| `UNIFORM_COPY` | 0.0062 ms |

每帧命令/状态数量：

- 13.62 次 draw，其中 5.93 次 indirect draw、143.3 个 indirect items。
- 8 次 pipeline bind、22 次 descriptor bind、16 次 descriptor write、39 次 uniform upload。
- 约 4.6 KB/frame 的 CPU indirect command 数据。

`WorldRenderer.renderSectionLayer()` 对每个 area 在 `bindBuffers()` 前后各调用一次 `uploadAndBindUBOs()`。第一次调用甚至发生在 area 为空之前，属于可消除的重复工作。初步删除后中位数从 `0.5492 ms` 降到 `0.5100 ms`，但三轮中有一轮明显噪声，P95 未改善，不能直接视为稳定收益。

`DescriptorSets.bindSets()` 即使 `needsUpdate()` 为 false，也仍会调用 `vkCmdBindDescriptorSets`。可增加 bind cache，键包含 pipeline layout、descriptor set、dynamic offsets、framebuffer context version 和 draw state version，避免同一 command buffer 内的重复绑定。

### 4.4 Java、分配与区块调度

JFR 中 Helios 的 Render thread Java 热点很小，`PalettedContainer.get`、`SpritePixels.interpolate`、`SectionIndexStream.update`、`SectionGraph.addNode` 等样本都远低于 native 边界。分配方面 Helios 已比 Embeddium 低 20.6%，继续优化 `Matrix4f`/`Vec3` 的收益有限。

真正影响实际游玩长尾的是调度：

- `TaskDispatcher.SCHEDULING` 默认关闭，`updateSections()` 会一次排空所有 compile result。
- `Renderer.preInitFrame()` 只要 `UploadManager.submitUploads()` 产生提交，就立即 `Synchronization.waitFences()`，把上传完成与帧开始串行化。
- 固定相机基准没有持续上传，所以这一成本没有体现在本轮中位数；移动、挖块、区块加载时会直接拉高 P95/P99。

建议启用 1 ms/2 MiB 的 section budget，并让上传通过 semaphore + GPU retirement callback 完成，而不是在每帧开始前同步等待。

## 5. 分阶段优化路线图

### P0：先用低成本改动收窄呈现与 CPU 长尾

| 工作 | 预期收益 | 风险 | 验收指标 |
|---|---|---|---|
| 评估默认 q3 + 6 图像 | 本轮 P95 -29%、长 GPU 空档大幅下降 | 增加一帧准备深度/显存 | 中位数 ≤0.52 ms，P95 ≤0.85 ms，长空档 <50/2400，输入延迟增加 ≤1 帧 |
| 删除 area 循环前的重复 `uploadAndBindUBOs` | 初步中位数约 -7% | 可能改变 descriptor 绑定时机 | ABBA 6 轮中位数下降且 P95 不升，画面/验证层 0 错误 |
| descriptor bind cache | 减少 22 次/frame 中的重复绑定 | dynamic offset/framebuffer 版本漏失效 | `DESCRIPTOR_BINDS` 从 22 降到 ≤15，validation 0 错误 |
| 上传异步化 + section budget | 移动/加载时 P95/P99 大幅下降 | 资源退休和回调顺序复杂 | queue stress 下 P95 下降 ≥20%，无 stale buffer/validation 错误 |

P0 的目标不是把 GPU 时间压到 Embeddium，而是先让 **onscreen 中位数进入 0.50–0.52 ms、P95 进入 0.80–0.85 ms**，并消除固定场景之外的上传同步尖峰。

### P1：集中攻击 CUTOUT_MIPPED GPU 成本

| 工作 | 预期收益 | 风险 | 验收指标 |
|---|---|---|---|
| pipeline statistics 测量 overdraw | 为后续改动提供定量依据 | 仅测试探针开销 | 输出 fragment invocations、primitive count、overdraw |
| 逐四边形背面索引剔除 | 在当前 28% 整面剔除基础上继续减少几何 | 自定义模型、透明层、环绕顺序 | 不透明索引再降 ≥10%，像素校验通过，移动 P99 不升 |
| CUTOUT depth prepass（仅当 overdraw 高） | 减少重复 fragment shading | 增加 vertex/draw 成本 | CUTOUT GPU 中位数降 ≥20%，总 GPU 不升 |
| 顶点 fog 因子 | 减少 fragment ALU/插值 | 雾形状可能出现轻微差异 | 截图差异在可接受阈值内，GPU 降 ≥3% |
| 合并主目标 clear | 减少 attachment/tile 初始化 | GL clear 语义回归 | 每帧 clear 从 3 降到 ≤2，画面 0 差异 |

P1 的目标：`terrain_CUTOUT_MIPPED` 从约 `0.312 ms` 降到 **0.18–0.20 ms**，`full_frame` 从约 `0.367 ms` 降到 **0.29–0.31 ms**，onscreen 中位数进入 **0.42–0.46 ms**。

### P2：进一步压缩 CPU/驱动边界并对齐 Embeddium

| 工作 | 预期收益 | 风险 | 验收指标 |
|---|---|---|---|
| 缓存 indirect command ranges | 减少每帧 143 items/4.6 KB 重建 | 相机/区块版本失效 | 固定相机 CPU terrain setup 降 ≥30% |
| 直接写 mapped indirect buffer | 去掉 scratch ByteBuffer 拷贝 | 对齐/容量/退休 | `CPU_COMMAND_BYTES` 不变，CPU 准备时间降 ≥10% |
| push constants / bindless descriptor | 减少 uniform/descriptor 更新 | 扩展支持和兼容性 | descriptor writes ≤8/frame，validation 0 错误 |
| 目标整合包、视距 16、大量实体复测 | 防止轻量场景过拟合 | 测试成本 | 复杂场景 P95 不劣于当前版本 |

P2 的最终目标：onscreen 中位数 **≤0.37 ms**、P95 **≤0.80 ms**、GPU `full_frame` **≤0.21 ms**，同时保持分配量不超过当前约 17.3 KB。

## 6. 实验与停止条件

1. **ABBA 交替运行**：默认 q2/3、q3/6、offscreen、候选优化交替，至少 6 轮，避免 Wallpaper Engine 和桌面负载造成单轮误判。
2. **输入延迟单独验收**：q3/6 的 FPS 收益不能以超过一帧的额外排队为代价。
3. **overdraw 不达标时不做 prepass**：若 fragment invocations / 像素数接近 1，depth prepass 只会增加成本。
4. **逐四边形剔除必须有回退**：非标准几何、透明层、模组自定义顶点格式出现校验差异时恢复原索引段。
5. **descriptor cache 必须包含 dynamic offsets**：只比较 descriptor set 名称会留下错误 UBO 偏移的风险。
6. **上传异步化必须先过 queue stress**：挖块、传送、缩放、资源重载和退出时 VMA/validation 计数必须归零。

## 7. 复现命令

```powershell
# 默认 onscreen 对照
pwsh -NoProfile -ExecutionPolicy Bypass -File ./tests/helios-baseline/run.ps1 -Run helios-gpu-77c2a73-20261217 -Repeats 3 -FrameLimit 260 -Frames 2400 -FrameTiming

# 6 图像 / 3 帧槽
pwsh -NoProfile -ExecutionPolicy Bypass -File ./tests/helios-baseline/run.ps1 -Run helios-six-q3-77c2a73-20261217-r3 -Repeats 3 -FrameLimit 260 -Frames 2400 -FrameTiming -SwapchainImages 6 -FrameQueueSize 3

# offscreen 隔离呈现路径
pwsh -NoProfile -ExecutionPolicy Bypass -File ./tests/helios-baseline/run.ps1 -Run helios-offscreen-77c2a73-20261217-r3 -Repeats 3 -FrameLimit 260 -Frames 2400 -Offscreen

# 详细 CPU/GPU 分段
pwsh -NoProfile -ExecutionPolicy Bypass -File ./tests/helios-baseline/run.ps1 -Run helios-detail-77c2a73-20261217 -Repeats 1 -FrameLimit 260 -Frames 2400 -TerrainProfile
```

## 8. 证据

- 默认 GPU/CPU 分段：[baseline.json](../../run/helios-baseline/helios-gpu-77c2a73-20261217/baseline.json)
- q3/6 三轮：[baseline.json](../../run/helios-baseline/helios-six-q3-77c2a73-20261217-r3/baseline.json)
- offscreen 三轮：[baseline.json](../../run/helios-baseline/helios-offscreen-77c2a73-20261217-r3/baseline.json)
- 详细分段：[terrain_performance.json](../../run/helios-baseline/helios-detail-77c2a73-20261217/vulkan-1/terrain_performance.json)
- offscreen 详细分段：[terrain_performance.json](../../run/helios-baseline/helios-offscreen-detail-77c2a73-20261217/vulkan-1/terrain_performance.json)
- early-fragment-tests 实验：[baseline.json](../../run/helios-baseline/helios-earlyz-77c2a73-20261217/baseline.json)
- no-discard 实验：[baseline.json](../../run/helios-baseline/helios-nodiscard-77c2a73-20261217/baseline.json)
- 删除重复 bind 实验：[baseline.json](../../run/helios-baseline/helios-nodupbind-77c2a73-20261217-r3/baseline.json)
- JFR 对照报告：[COMPARISON-2026-12-17-77c2a73.md](COMPARISON-2026-12-17-77c2a73.md)
