# Helios 帧耗时第二轮实验 · 2026-12-17

**优先继续验证保持绘制顺序的侧面剔除。** 固定视角下两轮整帧均值都下降约 11%，P95 下降 9%–11%。本机 40 ms 波动与动态壁纸有关，暂停期间 P99 下降约 27%。两个实验分别运行，收益不能相加。

基于 [上一轮 6 张交换链图像配置](FRAME-TIME-2026-12-17-e1fa6f7.md)，Radeon 780M、960×540、2 个帧槽、6 张图像、immediate、关闭垂直同步、帧上限 260。除特别注明外为视距 6、模拟距离 5、固定视角。18 次独立运行共 253,680 个正式样本。整帧间隔取 RenderTickEvent.END 到 END，时间单位为 ms。下列原始数据和探针链接指向本机 Git 忽略的 run 目录。

## 保持绘制顺序的侧面剔除

在上传阶段为 CUTOUT_MIPPED 层的 UNDEFINED 桶生成一个额外顶点段。按 16 B 编码读取实际四边形，仅对四个顶点处在同一 X 或 Z 平面、平面在区段内、两个三角形绕序都确认背向相机的面做剔除。相机要在区段边界外超过 1/8 格。剩余顶点按原次序紧凑排列。相机跨过判定边界时恢复原段。实验覆盖桶内所有符合几何判定的面，包含原版立方体以外的几何。透明层沿用原路径。[本机实验实现](../../run/dx6/src/net/vulkanmod/render/chunk/buffer/DrawBuffers.java)

每个进程切换 8 段，正序为 ABBA BAAB，反序为 BAAB ABBA，A 为原段，B 为压缩段。两组共享同一份上传与额外显存开销。固定相机每段 5,000 帧。转镜每帧 0.5°，首轮每段 1,080 帧，反序每段 1,440 帧。按同进程内所有 A 和 B 帧分别统计，计入区块加载和启动后的长帧。

| 场景 | 状态 | P50 | P95 | P99 | 均值 |
|---|---|---:|---:|---:|---:|
| [视距 6 正序](../../run/helios-baseline/dx6-cross/vulkan-1/capture.json) | A | 0.4757 | 0.7651 | 1.4749 | 0.52375 |
| | B | 0.4184 | 0.6961 | 1.4409 | 0.46770 |
| [视距 6 反序](../../run/helios-baseline/dx6-cross-rev/vulkan-1/capture.json) | A | 0.4650 | 0.7508 | 1.4920 | 0.51319 |
| | B | 0.4091 | 0.6696 | 1.4123 | 0.45507 |
| [视距 16 转镜正序](../../run/helios-baseline/dx6-cross-far/vulkan-1/capture.json) | A | 2.15785 | 4.0277 | 5.7679 | 2.29685 |
| | B | 1.57535 | 3.0441 | 3.7835 | 1.67436 |
| [视距 16 转镜反序](../../run/helios-baseline/dx6-cross-rev-far/vulkan-1/capture.json) | A | 2.34260 | 4.1516 | 5.3705 | 2.44192 |
| | B | 1.82085 | 3.6146 | 6.1461 | 2.01952 |

固定视角下两次均值下降 10.70% 和 11.33%，P95 下降 9.02% 和 10.82%。视距 16 时 P95 下降 24.42% 和 12.93%，反序 P99 升高 14.44%。反序首段 B 的 P99 达到 14.7948 ms，其余三段 B 为 3.7674–3.9965 ms。两次分别记录到 13 和 19 个实体。对移动加载期间的长尾仍需单独验收。

固定视角另跑 2,400 帧详细计时和同步验证。A/B 不透明索引中位数为 501,246 / 360,030，透明索引均为 34,950，间接命令条目为 145 / 211。主通道 GPU P50 从 0.49104 降到 0.42190，地形准备 CPU P50 从 0.2856 增至 0.2988。命令校验零错配，校验使用与构建相同的候选段选择条件。同步验证 0 错误、2 条 OBS 重复层警告，退出 VMA 缓冲与图像为 0。[详细计时](../../run/helios-baseline/dx6-frozen-cross/vulkan-1/terrain_performance.json)

### 画面复核

固定俯角 30°，每次转动 45°，每个方向停留 120 帧。关闭纹理动画，首轮 8 对截图有 7 对 RGB 逐像素一致，135° 处的 (144,303) 蓝色通道相差 1。后两轮分别使用 ABBA 连续截图，同一模式的相邻帧也有差异，每通道最大差 1。原来的差异点在两轮中均为 179。[首轮](../../run/helios-baseline/dx6-frozen-cross-pixels/vulkan-1) · [第二轮](../../run/helios-baseline/dx6-frozen-cross-pixels2/vulkan-1) · [第三轮](../../run/helios-baseline/dx6-frozen-cross-pixels3/vulkan-1)

进一步在采样预热开始前固定光照贴图，重复两轮 ABBA，8 个视角每轮各 4 帧，共 64 张截图。每个视角在各自轮次内 RGB 逐像素一致。对应帧的索引计数确认开关生效，部分区段还存在跨帧 1–2 个四边形的变动。此项只用于画面检查，性能对照使用正常光照更新。[光照探针](../../run/dx6/client/FixedLight.java) · [第一轮截图](../../run/helios-baseline/dx6-frozen-light-cross-pixels/vulkan-1) · [第二轮截图](../../run/helios-baseline/dx6-frozen-light-cross-pixels-b/vulkan-1)

固定视角按每四边形 6 个索引、4 个顶点、每顶点 16 B 折算，减少的提交几何对应约 1.44 MiB/帧。原型仍保存完整顶点段，每个命中的桶还要保存筛选后的副本。相机移动后分类不匹配时回退原段，直到下次上传。上表未包括额外构建、上传、显存和跨区段移动时的净成本。下一步应量化副本大小、命中率及移动时 P99，再决定是否加入常规渲染路径。

## 40 ms 周期与 Windows GPU 调度

用 `logman` 记录 Microsoft-Windows-DxgKrnl 的 QueuePacket、DmaPacket、Present 等事件，使用原始 QPC 时间。用 `clockStart` 两次纳秒读数的中点和 `timerTicks` 对齐 CPU。末端锚点偏差约 23.4 µs。游戏进程 PID 11740，壁纸进程 PID 9448。筛选游戏 `presentEndNs` 距离同进程 Present 事件小于 80 µs 的帧，9,600 帧中有 9,456 帧可用。对齐窗口内观察到 127 次壁纸呈现，间隔中位数 **40.0229 ms**。[游戏计时](../../run/helios-baseline/dx6-trace/baseline.json) · [本机事件提取](../../run/dx6/trace.py)

以游戏提交开始时刻相对最近一次壁纸呈现的距离分组，GPU 空档沿用相邻两帧 GPU 时间戳之差。表中平移组用于检验周期中段，和前两组有交集。

| 时间窗口 | 帧数 | GPU 空档 > 1 ms | 比例 | 空档 P95，ms |
|---|---:|---:|---:|---:|
| 壁纸呈现 ±4 ms | 1,499 | 153 | 10.21% | 1.1677 |
| 窗口外 | 7,957 | 28 | 0.35% | 0.2673 |
| 壁纸呈现后 20 ±4 ms | 1,931 | 7 | 0.36% | 0.2448 |

壁纸上下文按 QueuePacket 提交进程识别。该上下文有 222 个 DmaPacket 结束事件标记为被抢占，其中 221 个落入 ±4 ms 窗口。事件能定位竞争时段，无法单独确定每次抢占的发起者。

### 同一进程两次暂停、恢复

在游戏运行期间使用 Wallpaper Engine 的 `pause` 和 `play` 命令。每段 20,000 帧，剔除每段前 2,000 帧，保留 90,000 帧。监视器读到的切换样本位置为 20,017、40,057、60,217、80,017。结束时已恢复播放，并确认进程的 3D 引擎重新有负载。[官方命令说明](https://help.wallpaperengine.io/en/functionality/cli.md) · [切换记录](../../run/dx6/dx6-wall-switch.txt) · [逐帧记录](../../run/helios-baseline/dx6-wall/vulkan-1/capture.json)

| 状态 | P50 | P95 | P99 | 均值 | 超过 1 ms |
|---|---:|---:|---:|---:|---:|
| 播放 1 | 0.4778 | 0.7798 | 1.5783 | 0.53110 | 3.378% |
| 暂停 1 | 0.4784 | 0.7129 | 1.1255 | 0.50890 | 1.250% |
| 播放 2 | 0.4859 | 0.7989 | 1.5238 | 0.53579 | 3.517% |
| 暂停 2 | 0.4772 | 0.6962 | 1.0978 | 0.50500 | 1.139% |
| 播放 3 | 0.4739 | 0.7423 | 1.4685 | 0.51978 | 3.261% |

取同状态各段中位数，暂停后均值降低 4.55%，P95 降低 9.65%，P99 降低 27.05%。将段内最慢 5% 帧的结束时刻对 40 ms 取相位，单位向量均值的模从 0.428 降到 0.020。恢复后周期性聚集再次出现。该结论适用于本机当时的壁纸与桌面负载。

## 交换链与帧末拷贝

各跑 7,200 帧，打开轻量 GPU 计时。图像数为驱动实际返回值。除 q3 外均为 2 个帧槽。

| 方案 | 整帧 P50 | P95 | P99 | 均值 | GPU 主通道 P50 | GPU 全帧 P50 |
|---|---:|---:|---:|---:|---:|---:|
| [6 张](../../run/helios-baseline/dx6-ref/baseline.json) | 0.47830 | 0.7938 | 1.5698 | 0.53237 | 0.35504 | 0.35540 |
| [8 张](../../run/helios-baseline/dx6-eight/baseline.json) | 0.48555 | 0.8338 | 1.6618 | 0.54992 | 0.35096 | 0.35132 |
| [10 张](../../run/helios-baseline/dx6-ten/baseline.json) | 0.47540 | 0.7825 | 1.6100 | 0.52650 | 0.35336 | 0.35372 |
| [6 张，q3](../../run/helios-baseline/dx6-q3/baseline.json) | 0.46760 | 0.7684 | 1.5787 | 0.51615 | 0.34120 | 0.34158 |
| [6 张，私有附件加拷贝](../../run/helios-baseline/dx6-copy/baseline.json) | 0.47960 | 0.8464 | 1.6110 | 0.53978 | 0.29828 | 0.33572 |

10 张的 P95 只降低 1.42%，P99 增加 2.56%。3 帧槽的 P95 下降 3.20%，P99 增加 0.57%。每组只有一轮，输入延迟也未测量，暂沿用 2 帧槽、6 张图像的本机对照。

拷贝实验为每张交换链图像创建同尺寸的私有颜色图像，帧末复制，取图等待阶段改为 ALL_COMMANDS，仍在帧首取图。逐帧 GPU 全帧减主通道的中位数从 0.36 增到 37.64 µs。GPU 全帧 P50 省下 19.68 µs，但 GPU 帧间空档 P95 从 0.33278 增到 0.44082 ms，整帧 P95 上升 6.63%。另跑 720 帧验证，0 错误、2 条 OBS 重复层警告，退出 VMA 计数为 0。后续如测试延迟取图，需要将首个触碰交换链的提交与之前的绘制解耦。[拷贝验证](../../run/helios-baseline/dx6-frozen-copy/baseline.json)

## 本机复测

[实验入口](../../run/dx6/run.ps1) 按运行名选择 [Gradle 源文件替换和启动选项](../../run/dx6/probe.init.gradle)。`cross` 在进程内切换几何，`rev` 反转次序，`frozen` 关闭纹理动画，`light` 加载光照控制，`pixels` 输出截图。用 [analyze.py](../../run/dx6/analyze.py) 对本机原始运行名重算各段分布。`baseline.json` 对交替实验汇总的是所有帧，分组使用 `capture.json`。实验启动前使用同一份 part1 存档，壁纸实验以外均启用壁纸。

```powershell
$trial = Get-Date -Format 'yyyyMMdd-HHmmss'
$probe = '.\run\dx6\run.ps1'
$opts = @{ Repeats = 1; SwapchainImages = '6' }
foreach ($mode in 'cross','cross-rev') {
    & $probe @opts -Run "dx6-$trial-$mode" -Frames 40000
}
& $probe @opts -Run "dx6-$trial-cross-far" -Frames 8640 -RenderDistance 16 -SweepCamera
& $probe @opts -Run "dx6-$trial-cross-rev-far" -Frames 11520 -RenderDistance 16 -SweepCamera
& $probe @opts -Run "dx6-$trial-frozen-light-cross-pixels" -Frames 960 -TerrainProfile
foreach ($mode in 'ref','eight','ten','copy') {
    & $probe @opts -Run "dx6-$trial-$mode" -Frames 7200 -FrameTiming
}
& $probe @opts -Run "dx6-$trial-q3" -Frames 7200 -FrameTiming -FrameQueueSize 3
.\gradlew.bat --offline -PwithCreate=false compileJava heliosBaselineProbeClasses chunkCullingTest terrainVertexTest
```

实验结束后已用最后一条命令恢复常规源码和基准客户端，编译与两组测试通过。[验证日志](../../run/dx6/gradle-final.log)
