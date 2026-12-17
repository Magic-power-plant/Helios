# Helios 主通道 GPU 降本方案 · a002cbd

2026-12-16 · Minecraft 1.20.1 / Forge 47.4.10 · Windows 11 · Java 17.0.17 · Radeon 780M，驱动 32.0.11029.1008

**首选把内置地形管线的顶点步长从 24 B 缩到 16 B。** 固定视角三轮，主通道 GPU P50 从 0.42752 降到 0.36164 ms，每帧节省 65.88 µs，P95 降低 14.1%。三轮候选均快于最快的对照。先让这一项独立通过画面与兼容性验收，再试按面剔除。后者能继续降 GPU 时间，但增加命令量且有可复现的像素差异。

## 同场景实测

使用项目 [Helios 基线](README.md) 的 `part1` 存档独立副本，Vulkan 主模组、原版资源、隐藏 HUD、960×540、视距 6、模拟距离 5、FOV 70、关闭垂直同步、帧上限 260、2 帧槽、实际 3 张交换链图像、immediate。每次启动预热 240 帧。代码通过本机 `run/` 内的 Gradle 初始化脚本替换，所有对照走同一实验框架。以下时间单位为 ms，多轮先按帧求分位数，再取轮间中位数。

### GPU 时间戳，每组 3 × 2,400 帧

| 指标 | 24 B | 16 B | 变化 |
|---|---:|---:|---:|
| 主通道 P50 | 0.42752 | 0.36164 | −15.41% |
| 主通道 P95 | 0.47264 | 0.40596 | −14.11% |
| 主通道 P99 | 0.49900 | 0.43536 | −12.75% |
| GPU `full_frame` P50 | 0.42788 | 0.36202 | −15.39% |

各轮主通道 P50 为 24 B 的 0.41984 / 0.42958 / 0.42752，16 B 的 0.36164 / 0.36090 / 0.36296。六轮每帧均有完整时间戳、一次 `main_pass`、零次 `main_pass_load` 和零次中途提交。每轮逐帧 `full_frame − main_pass` 的中位数均为 0.00036 ms。两端 GPU 指标同向下降，排除了把绘制移出首次主通道造成的表观收益。[时间戳实现](../../src/main/java/net/vulkanmod/dev/PerformanceProbe.java#L316) · [主通道边界](../../src/main/java/net/vulkanmod/vulkan/framebuffer/RenderPass.java#L268)

### 关闭 GPU 计时和 JFR，每组 3 × 20,000 帧

| 帧间隔 | 24 B | 16 B | 变化 |
|---|---:|---:|---:|
| P50 | 0.5590 | 0.4854 | −13.17% |
| P95 | 1.3502 | 1.2277 | −9.07% |
| P99 | 2.1847 | 2.1638 | −0.96% |
| 均值 | 0.64474 | 0.57454 | −10.89% |

按 AB、BA、AB 交替运行。A 的 P50 为 0.5590 / 0.5615 / 0.5464，B 为 0.4923 / 0.4810 / 0.4854。三对 P50 和 P95 全部改善。第一对 P99 从 2.2125 升至 2.2387，长尾收益尚不稳定。各轮记录的实体数为 8–14，GPU 固定视角计时组为 1。帧间隔与 GPU 时间各自使用同类对照。[首轮对照](../../run/helios-baseline/main-a002cbd-plain-ref/baseline.json) · [首轮候选](../../run/helios-baseline/main-a002cbd-plain-compact/baseline.json)

### 视距 16 转镜，各 1 × 2,160 帧

每帧转 0.5°，先跑 16 B。主通道 GPU P50 从 2.83225 降到 2.07400（−26.77%），P95 从 4.30730 降到 3.20772。三圈各自的 P50 为 2.615 / 2.816 / 3.046 和 1.953 / 2.160 / 2.095。开启计时的整帧间隔 P50 从 3.1315 降到 2.5163。三圈共用进程，区块就绪时间会影响负载。末帧截图有 26,457 个 RGB 不同的像素，逐通道平均绝对差 0.4354（0–255），需要锁定相同可见区段和动画帧再验收。[转镜对照](../../run/helios-baseline/main-a002cbd-sweep-ref/baseline.json) · [转镜候选](../../run/helios-baseline/main-a002cbd-sweep-compact/baseline.json)

## 定位依据与候选取舍

默认 `uniqueOpaqueLayer=true`，把 SOLID、CUTOUT、CUTOUT_MIPPED 合成 CUTOUT_MIPPED。关掉它也只会单独分出 CUTOUT。默认着色器把 TRANSLUCENT 和 WATER 送入提前深度测试路径，混合地形使用带透明度阈值和 `discard` 的片元程序。地形 GPU 查询包住整个层入口，连没有几何的 SOLID 也能读到非零值。起止时间戳使用 TOP/BOTTOM，分段会重叠，禁止将各层耗时相加或按比例分摊。[层映射](../../src/main/java/net/vulkanmod/render/vertex/TerrainRenderType.java#L84) · [管线选择](../../src/main/java/net/vulkanmod/render/PipelineManager.java#L43) · [绘制入口](../../src/main/java/net/vulkanmod/render/chunk/WorldRenderer.java#L432)

另跑同步验证和详细计时，每组 720 帧。临时计数器在直接与 CPU 间接路径累计实际待提交的 `indexCount`。表中均为每帧中位数。

| 方案 | 混合层索引 | 透明索引 | 间接调用 / 命令条目 | 地形准备 CPU | 混合层 GPU | 主通道 GPU |
|---|---:|---:|---:|---:|---:|---:|
| 24 B | 539,436 | 34,950 | 6 / 145 | 0.29615 | 0.44106 | 0.56472 |
| 16 B | 539,448 | 34,950 | 6 / 145 | 0.30235 | 0.38834 | 0.51112 |
| 24 B + 方向剔除 | 346,818 | 34,950 | 6 / 443 | 0.54585 | 0.33652 | 0.45986 |

三组均为每帧 1 个通道、3 条主通道显式清屏，回读、flush、间接命令错配、同步验证错误、退出 VMA 缓冲与图像均为零。16 B 组验证警告从 8 条降到 2 条，剩余为重复加载层。对照和 16 B 的混合层相差 12 个索引，即两个四边形，尚缺同一份网格的逐顶点对照。详细探针包含命令校验，其 CPU 耗时只用于定位。[对照记录](../../run/helios-baseline/main-a002cbd-detail-ref/baseline.json) · [16 B 记录](../../run/helios-baseline/main-a002cbd-detail-compact/baseline.json) · [剔除记录](../../run/helios-baseline/main-a002cbd-detail-face/baseline.json)

按四顶点六索引估算，提交几何对应的顶点数据从 8.76 降到 5.84 MiB/帧。实际显存流量受缓存和取数方式影响。该实验同时改变步长、属性描述和写入量，无法单独量化每项贡献。

| 其他实验 | 主通道 P50 | 决策 |
|---|---:|---|
| 仅混合地形限制到 32×32 scissor | 0.41486 | 诊断用，截图明显缺地形。相对首轮 0.41984 仅降 1.2%，在此分辨率先减几何输入。 |
| 分出 SOLID，沿用普通着色器，阈值变为 0 | 0.47116 | 与下一行配对判断着色器收益，分层本身改变提交和顺序。 |
| 分出 SOLID 并使用已有 early-Z 管线 | 0.46980 | 增益仅 0.00136，暂缓拆层和新增深度预通道。 |
| 原版回退模型按方向分桶，24 B | 0.36566 / 0.34612 | 混合层索引减少 35.7%，两轮整帧 P50 为 0.5887 / 0.5434，收益不稳定。 |
| 16 B 加方向分桶 | 0.31216 | 单轮整帧 P50 为 0.5200，慢于单独 16 B 的三轮。 |

表中每轮用 2,400 帧轻量计时。固定视角三轮 16 B 截图相对首轮对照的差异均局限于左下方水域所在矩形（x < 285、y ≥ 308），全图逐通道平均绝对差 0.03472–0.04808。两次方向分桶和一次组合实验在矩形外均有 7 个差异像素。该矩形根据截图事后定位，完整画面仍须核对。

## 实施顺序

### P0 · 让内置地形使用 16 B 顶点

1. 在创建管线和工作线程之前选择布局。内置顶点着色器只需要位置和光照（偏移 0–7）、UV（8–11）、颜色（12–15）。沿用这 16 B 的量化、符号、通道顺序和采样逻辑。增加独立的 16 B 编码和写入器，省去偏移 16 的材质与 20 的法线写入。需要额外属性的着色器、第三方构建器与未知布局选用原有完整格式。实验通过启动参数整体替换格式，生产接入应让布局、写入器、编码与管线输入来自同一份描述。[格式](../../src/main/java/net/vulkanmod/render/vertex/CustomVertexFormat.java#L27) · [顶点写入](../../src/main/java/net/vulkanmod/render/vertex/VertexBuilder.java#L80) · [着色器输入](../../src/main/resources/assets/vulkanmod/shaders/basic/terrain/terrain.vsh#L23) · [管线步长](../../src/main/java/net/vulkanmod/vulkan/shader/GraphicsPipeline.java#L416)
2. 复用 `TerrainGeometryEncoding` 的压缩坐标解码。让构建器选择和透明排序按编码判断，覆盖当前直接比较 `COMPRESSED_TERRAIN` 对象身份的两处路径。让冰水诊断按实际步长读取存在的字段，当前固定按 36 B 前进。对同一份方块和流体输入，比对每个顶点前 16 B、透明排序索引、场景提取坐标及直接与间接命令。[编码](../../src/main/java/net/vulkanmod/render/vertex/TerrainGeometryEncoding.java#L8) · [构建器](../../src/main/java/net/vulkanmod/render/chunk/build/thread/ThreadBuilderPack.java#L24) · [透明排序](../../src/main/java/net/vulkanmod/render/vertex/QuadSorter.java#L48) · [场景提取](../../src/main/java/net/vulkanmod/internal/scene/SceneGeometryExtractor.java#L34) · [冰水诊断](../../src/main/java/net/vulkanmod/dev/IceWaterProbe.java#L308)
3. 首版按启动时选定的布局运行。允许重载切换时，给构建任务和上传结果携带格式代次，拒绝过期结果，包括只更新索引的任务。同步重建线程构建器、区域缓冲、透明排序状态和图形管线，按提交退休顺序释放旧资源。上传时检查步长和编码，避免按新全局步长解释旧缓冲偏移。[上传元数据](../../src/main/java/net/vulkanmod/render/chunk/build/UploadBuffer.java#L22) · [偏移和发布](../../src/main/java/net/vulkanmod/render/chunk/buffer/DrawBuffers.java#L128) · [区域分配](../../src/main/java/net/vulkanmod/render/chunk/buffer/AreaBuffer.java#L33)

### P1 · 降低方向剔除的命令开销

原版模型回退路径把所有面归入始终可见的 `UNDEFINED`。实验放开该条件，将已有朝向用于分桶。正式实现先限于可由顶点绕序证明朝向、轴对齐且未越出区段的单面几何。模型声明方向与实际绕序矛盾、退化、越界、双面和透明几何继续走原路径。先追踪前述 7 个像素对应的区段、面和深度，再放宽范围。[回退入口](../../src/main/java/net/vulkanmod/render/chunk/build/renderer/BlockRenderer.java#L135) · [法线来源](../../src/main/java/net/vulkanmod/render/chunk/build/frapi/helper/NormalHelper.java#L105) · [方向掩码](../../src/main/java/net/vulkanmod/render/chunk/cull/ChunkCullingProtocol.java#L20)

同一区段各方向共用连续顶点段。先在 CPU 间接路径合并相邻可见范围，要求同层、同缓冲、相同 baseInstance、自动索引且顶点物理连续。检查合并后索引容量，超限拆分，保留原有可见面顺序。按展开后的四边形序列校验结果，替换现有逐条一一对应的校验假设。对照 16 B 单项再测每帧命令数、索引数、地形准备 CPU 和整帧间隔。[上传与组批](../../src/main/java/net/vulkanmod/render/chunk/buffer/DrawBuffers.java#L251) · [现有校验](../../src/main/java/net/vulkanmod/render/chunk/buffer/DrawBuffers.java#L323) · [自动索引容量](../../src/main/java/net/vulkanmod/vulkan/memory/buffer/index/AutoIndexBuffer.java#L25)

### 验收与后续决策

- 建议在 780M 固定视角以主通道 P50 和 P95 各下降至少 10% 为首轮目标，同时要求 GPU 整帧同向、关闭计时的整帧 P50/P95 改善，P99 无稳定回退。若出现多通道，优先检查 `full_frame` 和各段数量。同步与呈现的长间隔沿用独立分析。[帧槽与 GPU 间隔](../jfr/P0-2026-12-16-2b3bc14.md)
- 同一网格双编码、冻结动画和固定区段集合后逐像素比对。覆盖水、冰、玻璃、植被、资源重载、跨维度、回读与窗口重建。通过同步验证、命令校验与退出资源检查后，在独显、1080p、视距 16、目标整合包与 FWS 上交替跑三对。高分辨率若对 scissor 敏感，再复查透明过绘和雾函数成本。
- 若 P1 仍使整帧变慢，先独立交付 P0。对于没有几何的层，可另测提前跳过状态绑定及去重区域 UBO 上传，保留透明排序、上传提交和状态恢复时机。用 CPU 计时和绑定数验收。[区域提交](../../src/main/java/net/vulkanmod/render/chunk/WorldRenderer.java#L516)

## 本机复测

23 次独立运行共 155,280 个正式帧。原始记录在 `run/helios-baseline/main-a002cbd-*/`，包含 `baseline.json`、各轮截图和日志，计时组另有 `vulkan-1/terrain_performance.json`。实验源码和脚本位于 Git 忽略的 `run/main-a002cbd/`，仅在本工作区可用。基线文件的 revision 指向原提交，实验配置由运行名最后一段决定。[本机入口](../../run/main-a002cbd/run.ps1) · [实验选项和源码替换](../../run/main-a002cbd/probe.init.gradle#L42)

```powershell
$probe = '.\run\main-a002cbd\run.ps1'
$trial = Get-Date -Format 'yyyyMMdd-HHmmss'
foreach ($variant in '1-ref','1-compact','2-compact','2-ref','3-ref','3-compact') {
    & $probe -Run "$trial-gpu-$variant" -Repeats 1 -Frames 2400 -FrameTiming
    & $probe -Run "$trial-plain-$variant" -Repeats 1 -Frames 20000
}
foreach ($variant in 'compact','ref') {
    & $probe -Run "$trial-sweep-$variant" -Repeats 1 -Frames 2160 -FrameTiming -RenderDistance 16 -SweepCamera
}
foreach ($variant in 'face','compactface','split','early','crop') {
    & $probe -Run "$trial-screen-$variant" -Repeats 1 -Frames 2400 -FrameTiming
}
$env:VK_LAYER_PATH = 'C:\VulkanSDK\1.4.363.0\Bin'
foreach ($variant in 'ref','compact','face') {
    & $probe -Run "$trial-detail-$variant" -Repeats 1 -Frames 720 -TerrainProfile -SyncValidation
}
.\gradlew.bat --offline -PwithCreate=false compileJava
```

上述命令按交替顺序复测。原始计时筛选按 ref、early、face、split、crop、compact、ref、face、compactface、compact、ref、compact 执行。第一轮前五项完成后加入 16 B 实验开关。恢复仓库常规源码的 `compileJava` 已通过。
