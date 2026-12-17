# Helios 帧耗时与 P95 实测 · e1fa6f7

2026-12-17 · Minecraft 1.20.1 / Forge 47.4.10 · Radeon 780M，驱动 32.0.11029.1008 · Windows 11 / Java 17

**本机固定视角下，2 个帧槽搭配 6 张交换链图像，整帧 P95 从 1.1890 降到 0.7787 ms，降低 34.5%。** 三对 P95 均下降，P50 有两对上升。优先压低长帧时可以在「其他 → 交换链图像数」选 6。默认自动选择在本机得到 3 张。按 960×540、每像素 4 字节估算，多 3 张颜色图像的裸数据约 5.93 MiB。实际显存和输入到显示的延迟未测量。

## 无额外计时的整帧对照

使用 [Helios 基准](README.md) 的 `part1` 独立存档副本、原版资源、隐藏 HUD、960×540、视距 6、模拟距离 5、FOV 70、关闭垂直同步、帧上限 260、immediate、RGBA8 UNORM。固定 2 个帧槽。每轮启动新进程，预热 240 帧，采集 20,000 帧。关闭 GPU 计时、JFR 和同步验证。6 轮共 120,000 帧，实体数为 9–13。

按运行顺序列出结果。每轮在 RenderTickEvent.END 到 END 的间隔上统计 P50、P95、P99 和均值，时间单位 ms。P95 和 P99 取升序第 19,000 和 19,800 项。汇总对每列取三轮中位数。

| 轮次 / 实际图像数 | P50 | P95 | P99 | 均值 | 超过 1 ms |
|---|---:|---:|---:|---:|---:|
| [1 / 3](../../run/helios-baseline/ft-e1fa-1-ref/baseline.json) | 0.4721 | 1.1890 | 1.7917 | 0.54426 | 5.800% |
| [1 / 6](../../run/helios-baseline/ft-e1fa-1-six/baseline.json) | 0.4745 | 0.8041 | 1.5905 | 0.52903 | 3.515% |
| [2 / 6](../../run/helios-baseline/ft-e1fa-2-six/baseline.json) | 0.4642 | 0.7623 | 1.5321 | 0.51389 | 3.280% |
| [2 / 3](../../run/helios-baseline/ft-e1fa-2-ref/baseline.json) | 0.4690 | 1.1974 | 1.7655 | 0.54096 | 5.965% |
| [3 / 3](../../run/helios-baseline/ft-e1fa-3-ref/baseline.json) | 0.4635 | 1.1607 | 1.7065 | 0.53230 | 5.620% |
| [3 / 6](../../run/helios-baseline/ft-e1fa-3-six/baseline.json) | 0.4839 | 0.7787 | 1.5272 | 0.53166 | 3.355% |
| **3 张** | **0.4690** | **1.1890** | **1.7655** | **0.54096** | **5.800%** |
| **6 张** | **0.4745** | **0.7787** | **1.5321** | **0.52903** | **3.355%** |
| 相对变化 | +1.17% | −34.51% | −13.22% | −2.21% | −42.16% |

三对 P95 分别降低 32.37%、36.34%、32.91%。每轮再切为四个连续的 5,000 帧窗口，3 张的 12 个窗口 P95 为 1.1244–1.2537 ms，6 张的为 0.7327–0.8437 ms。超过 1 ms 的比例从高于 5% 降到低于 5%，P95 因此跨过 1 ms。第三对均值只下降 0.12%，P50 上升 4.40%。选择图像数量时应同时看分布两端。

## 帧槽等待与呈现路径

每组独立启动一次，打开 `-FrameTiming`，正式采样 7,200 帧。GPU 空档取相邻主命令结束到下次开始的差，首帧无前值。等待列先逐帧相加 `FRAME_FENCE_WAIT` 和 `FRAME_ACQUIRE`，再取 P95。单位为 ms。每轮实体数为 1，探针记录的 GC 和分段提交均为 0。

| 方案 | 整帧 P50 | 整帧 P95 | 整帧 P99 | 主通道 GPU P50 | 等待 P95 | GPU 空档 P95 | 空档 > 0.5 ms |
|---|---:|---:|---:|---:|---:|---:|---:|
| [3 张 RGBA](../../run/helios-baseline/ft-e1fa-ref/baseline.json) | 0.4768 | 1.2076 | 1.9231 | 0.35176 | 0.3801 | 0.85860 | 502 |
| [3 张 BGRA](../../run/helios-baseline/ft-e1fa-bgra/baseline.json) | 0.4668 | 1.1711 | 1.7672 | 0.34448 | 0.4136 | 0.83758 | 451 |
| [4 张 RGBA](../../run/helios-baseline/ft-e1fa-four/baseline.json) | 0.47485 | 0.9908 | 1.6675 | 0.35340 | 0.2404 | 0.67086 | 418 |
| [6 张 RGBA](../../run/helios-baseline/ft-e1fa-six/baseline.json) | 0.4700 | 0.7923 | 1.5424 | 0.34950 | 0.1733 | 0.33326 | 257 |
| [离屏 RGBA](../../run/helios-baseline/ft-e1fa-off/baseline.json) | 0.3662 | 0.5651 | 1.3294 | 0.28828 | 0.0049 | 0.24225 | 187 |

3 张到 6 张时，主通道中位数相差 2.26 µs，帧间 GPU 空档均值从 0.20503 降到 0.16371 ms。6 个图像索引各出现 1,200 次。BGRA 组的等待 P95 更高，单次结果不足以支持切换颜色格式。离屏组主通道也更快，直接拿两组帧间隔相减会混入附件差异。

### 回溯最慢 5% 的帧

按 `capture.json` 的 `intervalNs` 选出最慢的 360 帧，以样本序号对应 `terrain_performance.json` 中的帧。对每帧 n，用 `retiredSubmissionSerial` 查找它实际等待的提交 j，去掉找不到 j 或 j 没有前一帧时间戳的样本。再统计 n 的等待超过 0.5 ms、且 j 开始前 GPU 空档也超过 0.5 ms 的帧。后一条件只对前一组计数。[计时字段](README.md) · [探针实现](../../src/main/java/net/vulkanmod/dev/PerformanceProbe.java)

| 方案 | 可回溯 | 等待超阈值 | 同时命中空档 | 命中组 j 的 GPU 整帧中位数 |
|---|---:|---:|---:|---:|
| 3 张 RGBA | 358 | 272 | 271 | 0.35616 |
| 4 张 RGBA | 359 | 253 | 252 | 0.35324 |
| 6 张 RGBA | 359 | 156 | 154 | 0.34332 |
| 离屏 | 359 | 121 | 121 | 0.30940 |

3 张时命中组的 271 次提交都只有取图等待，6 张时 154 次中有 153 次只有取图等待。长等待与被退休提交之前的空档高度重合。空档还包括其他提交和 GPU 调度时间，单靠这两个时间戳无法区分驱动、合成器与其他 GPU 工作。

沿用[上一轮的 40 ms 相位检验](../jfr/P0-2026-12-16-2b3bc14.md)，按累计帧间隔得到结束时刻。以前半段最慢 180 帧的相位圆均值定位峰值，观察后半段落在峰值 ±4 ms 内的比例。3 张、6 张、离屏三组分别命中最慢 180 帧中的 77、92、96 帧，对应后半段全体帧命中率为 16.3%、16.6%、16.5%。离屏时仍能观察到周期性聚集。进一步归因需要用探针的 QPC 锚点对齐系统 GPU 队列时间线。

## 地形提交实验

固定 6 张图像。同一进程每 5,000 帧切换方案，依次运行 0132、1203、2031、3210，每种方案在四个位置各出现一次。每个方案合计 20,000 帧，合并逐帧样本计算，关闭计时和 JFR。所有组都在构建时预计算边界，这组实验只比较绘制路径。[帧记录](../../run/helios-baseline/ft-e1fa-mesh-cross/vulkan-1/capture.json) · [切换记录](../../run/helios-baseline/ft-e1fa-mesh-cross/vulkan-1/gradle.log)

| 方案 | P50 | P95 | P99 | 均值 | 渲染线程平均分配 B/帧 |
|---|---:|---:|---:|---:|---:|
| 0 原提交逻辑 | 0.4636 | 0.7453 | 1.4989 | 0.51022 | 17,384 |
| 1 逐面桶包围盒剔除 | 0.4629 | 0.7649 | 1.4967 | 0.51395 | 17,430 |
| 2 每层首次绘制时绑定 UBO | 0.4633 | 0.7493 | 1.4981 | 0.51031 | 16,365 |
| 3 同时开启 | 0.4625 | 0.7481 | 1.4662 | 0.50863 | 16,420 |

- 方案 1 从 16 B 顶点解码各朝向的坐标极值，外扩 1/32 格，使用当前绘制的投影与模型视图矩阵进行二次测试。保留原始区段图遍历和透明排序。方案 2 把每个区域绑定缓冲前后的两次 `uploadAndBindUBOs` 收到层内首次实际提交处。
- 另在冻结动画时各测 720 帧，开启详细计时。对照与组合的间接命令中位数为 145 和 143，不透明索引为 501,378 和 500,988，透明索引均为 34,950。跨进程网格有波动，这两次不透明索引相差约 0.08%。描述符绑定从 22 降到 10，地形准备 CPU 中位数从 0.2304 降到 0.1927 ms。两轮命令校验均为零错配，末帧全图 RGB 差异为 0 像素。[对照](../../run/helios-baseline/ft-e1fa-frozen-ref/baseline.json) · [组合](../../run/helios-baseline/ft-e1fa-frozen-mesh-ubo/baseline.json)
- 四个对照窗口的 P95 为 0.7212–0.7794 ms。UBO 去重每帧少分配约 1 KiB，整帧均值与 P95 的变化均在窗口波动范围内。组合方案的 P99 有小幅下降，单进程结果不足以支持修改常规地形路径。

## 正式配置复核

通过仓库脚本指定 `-SwapchainImages 6`，使用常规源码独立跑 20,000 帧，实际帧槽 2、图像 6、immediate。P50 为 0.4692 ms，P95 为 0.7844 ms，P99 为 1.5190 ms，均值为 0.51927 ms。该轮单独报告。[复测记录](../../run/helios-baseline/ft-e1fa-config-six/baseline.json)

另跑 1,800 帧同步与队列压力验证，覆盖中途回读、交换链重建、窗口缩放、资源重载、HUD 和跨维度。5 次创建均为请求 6 张、实际 6 张。同步验证 0 错误，2 条 OBS 重复层加载警告，退出 VMA 缓冲和图像均为 0。常规源码 `.\gradlew.bat --offline -PwithCreate=false compileJava` 通过。[压力验证](../../run/helios-baseline/ft-e1fa-verify-six/baseline.json) · [退出日志](../../run/helios-baseline/ft-e1fa-verify-six/vulkan-1/gradle.log)

## 复测方法与范围

整帧对照和呈现路径计时的原始数据来自 `e1fa6f7`。初次试验用本机 [Gradle 初始化脚本](../../run/ft-e1fa/probe.init.gradle) 替换 [SwapChain.java](../../run/ft-e1fa/src/net/vulkanmod/vulkan/framebuffer/SwapChain.java)，在表面上限裁剪之前将 6 张组的请求提高到至少 6。原始文件的 `swapchainImagePolicy` 记录的是脚本入参 auto，应按 `runs[].requestedSwapchainImages` 和 `runs[].swapchainImages` 复核实际数量。地形实验使用本机[独立探针](../../run/ft-mesh/probe.init.gradle)。上述调试副本和原始记录位于 Git 忽略的 `run/` 下。

现在可以直接用仓库基准的 `-SwapchainImages 6` 复测。运行前确保同步验证能找到本机 Vulkan SDK 的验证层。对照时确认实际 GPU、呈现模式和图像数量一致，自动值依显示表面而定。

```powershell
$trial = Get-Date -Format 'yyyyMMdd-HHmmss'
foreach ($variant in '1-auto','1-6','2-6','2-auto','3-auto','3-6') {
    ./tests/helios-baseline/run.ps1 -Run "$trial-$variant" -Frames 20000 -Repeats 1 -SwapchainImages ($variant.Split('-')[1])
}
foreach ($images in 'auto','4','6') {
    ./tests/helios-baseline/run.ps1 -Run "$trial-timing-$images" -Frames 7200 -Repeats 1 -FrameTiming -SwapchainImages $images
}
./tests/helios-baseline/run.ps1 -Run "$trial-off" -Frames 7200 -Repeats 1 -Offscreen
./tests/helios-baseline/run.ps1 -Run "$trial-stress" -Repeats 1 -FrameSyncStress -QueueStress -SwapchainImages 6
```
