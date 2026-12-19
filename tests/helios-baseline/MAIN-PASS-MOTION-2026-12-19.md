# 主通道与移动场景实测

2026-12-18 至 19 日，基于 b5fc6be 的本机工作区。Minecraft 1.20.1、Forge 47.4.10、Helios 隔离基线、Radeon 780M、960×540、2 帧槽、自动 3 张交换链图像。每轮复制 part1 存档，独立启动，预热 240 帧。性能轮使用 immediate 和详细 PerformanceProbe。脚本选项及对应 JVM 属性见 [README](README.md#主通道和相机移动)。

整帧取 capture.json 的 intervalNs。GPU 取 terrain_performance.json 中与 labels 对应的 gpuMs，分段时间戳有重叠。区段图与地形准备取 cpuNs 的每帧累计值，包含子调用。表中单位均为 ms。逐边计时和间接命令核验会增加 CPU 开销，加载速度会影响画面内容。结论限于这台机器及这套探针。

## 主通道

每组按 A1、B1、B2、A2 启动，每轮视距 6、固定视角、3,600 帧。A 为内置双区间片元雾。两组分别计算组内两个中位数或分位数的算术平均。

| 组别 | CUTOUT_MIPPED GPU P50 | 主通道 GPU P50 | 主通道 GPU P95 | 整帧 P50 | 整帧 P95 |
| --- | ---: | ---: | ---: | ---: | ---: |
| p1-main A | 0.30561 | 0.37951 | 0.44280 | 0.57770 | 1.02665 |
| p1-main B 顶点雾 | 0.31152 | 0.38346 | 0.46142 | 0.59223 | 0.96830 |
| p1-shared A | 0.32698 | 0.41335 | 0.48666 | 0.70748 | 1.15110 |
| p1-shared B 共享雾区间 | 0.31780 | 0.40523 | 0.48056 | 0.71270 | 1.14805 |

**顶点雾**将两个距离的雾因子取最大值后插值。四轮 CUTOUT_MIPPED GPU 中位数依次为 0.31436、0.33080、0.29224、0.29686。B 均值上升 1.93%，且跨雾边界的三角形可能改变颜色。

**共享雾区间**保留两个插值距离。当两个起点和两个终点分别相等时，单调的线性雾函数满足 max(f(s), f(c)) = f(max(s, c))，只需一次片元雾计算。区间不同则走原有双区间路径。四轮同层 GPU 中位数为 0.32656、0.31914、0.31646、0.32740。B 均值下降 2.81%，主通道 GPU 中位数下降 1.96%，整帧 P95 下降 0.26%。两种变体只作用于内置 CUTOUT_MIPPED 管线，默认关闭。

**像素检查。** 对每组四张 world.png 逐像素取 RGB，在 A1=A2 且 B1=B2 的位置比较 A1 与 B1。顶点雾组有 497,589 个组内稳定像素，其中 2,921 个跨组不同，89 个的最大通道差超过 4，最大差 7。共享区间组有 506,116 个组内稳定像素，758 个跨组不同，14 个的最大通道差超过 4，最大差 38。独立启动间动画与区段加载进度有差别，这项筛选仍有残差，无法确认全图逐像素一致。

## 平移和转镜

视距 16，每轮 4,320 帧。平移使用独立相机，固定俯角 30°、偏航 0°，x = −399.5 + 4 sin(π × frame / 360)，z = 155.5。六个周期共跨越 12 次区段边界。转镜沿用 SweepCamera 的每帧 0.5° 目标角，两轮都用 ExactTerrainView。平移和转镜期间均有区段应用，逐帧载入量随运行变化。

| 运行目录（前缀 p1-） | 区段图均值 | 地形准备均值 | 整帧 P50 | 整帧 P95 | 整帧 P99 |
| --- | ---: | ---: | ---: | ---: | ---: |
| move-base | 1.44024 | 0.73434 | 3.67185 | 5.42960 | 6.99460 |
| move-project | 0.44408 | 0.75093 | 2.52425 | 4.53040 | 6.42200 |
| recheck-projection | 0.67380 | 0.93474 | 3.12980 | 5.68400 | 7.90930 |
| recheck-base | 1.56676 | 0.79970 | 3.81725 | 6.46530 | 11.60050 |
| move-cpu | 1.21981 | 1.16858 | 3.47500 | 5.20090 | 7.02480 |
| move-cache | 1.24273 | 1.00647 | 3.37425 | 4.91670 | 6.77890 |
| turn-full | 0.87146 | 0.56096 | 2.42265 | 4.98300 | 8.81680 |
| turn-project | 1.19668 | 0.64754 | 3.03060 | 6.32960 | 10.93110 |

**区段图。** 平移对照保留相同的直接绘制冷却规则。单根 BFS 每一步排除其反向，因此同一区段的所有路径有相同曼哈顿深度。复测上次队列时也检查曾被挡在视锥外的邻接区段。首次发生可见性变化的深度已从前一层收齐入向与代价，从该深度恢复传播即可。跨区段、拓扑或方块实体成员变化、剔除模式切换、外部失效、多根和 GPU 候选路径走完整遍历。move-project 在 3,780 次视图检查中整图复用 3,158 次，邻接边处理量由 36,078,770 降至 7,623,658。

首轮平移 P95 下降 16.56%。最终代码反序复测先开常规 GraphProjection 再跑基线，区段图均值降低 56.99%，整帧 P95 下降 12.08%。反序两轮分别应用 5,009 和 5,553 个区段结果，后 2,160 帧 P95 分别为 5.4313 和 5.2650 ms，后半程长帧收益有波动。首轮 move-project 同时启用了精确矩阵检测，固定朝向下记录的 ROTATION 和 PROJECTION 均为 0。

**转镜。** turn-project 的 2,029 次检查中整图复用 0 次，仅跳过 332,569 个节点。该轮应用区段结果 8,820 个，对照为 8,802 个。常规 GraphProjection 仅对平移尝试复用。显式叠加 ExactTerrainView 才会在旋转和投影变化时尝试该路径。转镜对照测量的是逐帧更新下的开销，日常转镜沿用原有 2° 阈值。

**CPU indirect。** 相对 move-base，单独开启 CpuIndirect 后整帧 P95 下降 4.21%，P99 上升 0.43%。再单独加入 MovingTerrainCache 后，地形准备均值由 1.16858 降至 1.00647，P95 由 5.2009 降至 4.9167。70,522 次缓存命中复用 129,725,088 B，新写 7,969,568 B，复用占比 94.21%。两轮分别核验 4,312,072 和 4,302,958 条命令，错配均为 0。缓存按队列的有序对象身份、几何版本和实际面选择边界匹配，仍检查帧槽代次、写入偏移、容量和索引模式。相机偏移依旧使用当前视图的精确坐标。

## 平移复查和移动地形缓存的无探针对照

12 月 19 日追加。生产客户端默认启用 GraphProjection 与 MovingTerrainCache。单根 BFS 复查通过后保存八叉树各区域的粗分结果，以及相交单元内的区段队列下标。下次粗分完全相同时，只对这些区段做精确视锥测试，包括上次被拒绝的邻居。粗分变化时重新扫描队列，完整或部分遍历后丢弃下标。几何版本、区段顺序或侧面选择变化仍会触发绘制数据更新。

同机、相同存档和横移路径，视距 16，每轮预热 240 帧后记录 7,200 帧。关闭 PerformanceProbe、JFR 和同步验证，实际为 immediate、2 帧槽、3 张图像。各轮独立启动，表中单位 ms，统计来自 `run/helios-baseline/vis-<后缀>/vulkan-1/capture.json`。A 关闭两项，C 同时开启。取每轮分位数的算术平均，复现命令见 [移动基准](README.md#主通道和相机移动)。

| 运行后缀 | 实体数 | P50 | P95 | P99 | 均值 | 后 3,600 帧 P95 |
| --- | ---: | ---: | ---: | ---: | ---: | ---: |
| full-a1 | 17 | 2.55715 | 3.9527 | 5.2393 | 2.74480 | 3.5477 |
| full-a2 | 20 | 2.55635 | 4.0363 | 5.2246 | 2.70143 | 3.5315 |
| c1 | 18 | 2.41785 | 3.8019 | 5.6640 | 2.56257 | 3.4322 |
| c2 | 23 | 2.43215 | 3.9904 | 5.5073 | 2.61093 | 3.5427 |
| c3 | 18 | 2.42055 | 3.8610 | 5.0374 | 2.59005 | 3.4565 |
| full-a3 | 17 | 2.53585 | 3.8472 | 4.9376 | 2.69635 | 3.4463 |

P50 从 2.54978 降至 2.42352（−4.95%），P95 从 3.94540 降至 3.88443（−1.55%），均值下降 4.66%。反序复测 c3 的 P95 比 full-a3 高 0.0138 ms，P95 收益存在波动。全程 P99 从 5.13383 升至 5.40290（+5.24%）。三轮合计超过 5 ms 的帧从 251 增至 294，其中前半程从 246 增至 283。后半程 P99 从 3.97433 变为 3.97310。各轮实体数和加载进度有差别，结果反映两项共同开启后的本机表现。

另测过整图复用时允许提前恢复间接绘制，vis-b1、vis-b2 的 P95 分别为 4.3086 和 4.2841，最终沿用原冷却规则。改动前只开 GraphProjection 的单轮 vis-prev 为 P50 2.4475、P95 3.7574，单次结果不足以估计边界缓存的独立收益。

最终代码在视距 6 开启 GraphVerify 和同步验证，每轮 1,440 帧。vis-final 横移并开启 CpuIndirect，1,436 次图对照中有 1,326 次命中边界缓存，边界列表以外累计 268,842 个队列项，核验 167,842 条命令。vis-stress 使用 GraphStress 与 FrameSyncStress，完成 1,359 次图对照和 87,903 条命令检查。两轮均无错配，验证错误为 0，警告分别为 5 和 2，涉及 OBS 重复层和未使用顶点属性。退出时 VMA 缓冲与图像均为 0。

## 正确性回归

最终编译通过，chunkCullingTest 35 项、terrainVertexTest 5 项全部通过。以下三轮在视距 6 使用同步验证和 GraphVerify。验证按顺序对比 BFS 到达与接受情况、绘制层及面掩码、方块实体、GPU 候选（若启用）。开启侧面流的间接命令会重新计算当前相机的选择掩码。

| 运行目录（前缀 p1-） | 帧数 | 图对照 | 间接命令检查 | 同步验证错误 / 警告 |
| --- | ---: | ---: | ---: | ---: |
| recheck-move | 1,440 | 1,436 | 167,842 | 0 / 5 |
| recheck-turn | 720 | 635 | 89,731 | 0 / 2 |
| recheck-stress | 1,440 | 1,310 | 78,996 | 0 / 2 |

三轮累计 3,381 次图对照、336,569 条命令，错配均为 0。平移有 4 次跨区段，1,380 帧可完整复用。转镜覆盖三轴分段剔除和共享雾区间。压力轮覆盖视角与 FOV 变化、区段开关通路、方块实体替换、传送与区段回收。后两轮均验证了回读、分段提交、交换链重建、窗口缩放、资源重载与 HUD 像素。警告包括 OBS 重复层和顶点属性未被着色器消费，三轮退出时 VMA 缓冲与图像均为 0。

## 复现

工作区的 Gradle 包装器使用离线依赖。本机 ForgeGradle 启动阶段曾在检查远端仓库连接时阻塞，后续离线轮次仅在对应进程内跳过了这个预检。输出目录为 run/helios-baseline/运行名/vulkan-1。性能轮和验证轮分别执行。

~~~powershell
./gradlew.bat --offline -PwithCreate=false compileJava compileHeliosBaselineProbeJava chunkCullingTest terrainVertexTest
$probe = './tests/helios-baseline/run.ps1'
$trial = Get-Date -Format 'yyyyMMdd-HHmmss'
$fixed = @{ TerrainProfile = $true; Frames = 3600; PresentMode = 'immediate'; Repeats = 1 }
foreach ($group in 'main','shared') {
    foreach ($step in 'a1','b1','b2','a2') {
        $b = $step.StartsWith('b')
        & $probe @fixed -Run "$trial-$group-$step" -CutoutVertexFog:($b -and $group -eq 'main') -CutoutSharedFog:($b -and $group -eq 'shared')
    }
}
$high = @{ Frames = 4320; RenderDistance = 16; PresentMode = 'immediate'; Repeats = 1 }
& $probe @high -Run "$trial-move-base" -MoveCamera
& $probe @high -Run "$trial-move-project" -MoveCamera -GraphProjection -ExactTerrainView
& $probe @high -Run "$trial-move-cpu" -MoveCamera -CpuIndirect
& $probe @high -Run "$trial-move-cache" -MoveCamera -CpuIndirect -MovingTerrainCache
& $probe @high -Run "$trial-turn-full" -SweepCamera -ExactTerrainView
& $probe @high -Run "$trial-turn-project" -SweepCamera -ExactTerrainView -GraphProjection
& $probe @high -Run "$trial-recheck-projection" -MoveCamera -GraphProjection
& $probe @high -Run "$trial-recheck-base" -MoveCamera
$check = @{ GraphProjection = $true; GraphVerify = $true; Repeats = 1 }
& $probe @check -Run "$trial-recheck-move" -MoveCamera -CpuIndirect -MovingTerrainCache -Frames 1440
& $probe @check -Run "$trial-recheck-turn" -SweepCamera -MovingTerrainCache -CpuIndirect -BandedQuadCulling -CutoutSharedFog -FrameSyncStress -Frames 720
& $probe @check -Run "$trial-recheck-stress" -GraphStress -FrameSyncStress -CutoutVertexFog -Frames 1440
~~~
