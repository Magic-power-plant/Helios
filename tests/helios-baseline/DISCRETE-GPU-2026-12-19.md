# Helios 与 Embeddium 独显性能对照（2026-12-19）

## 结论

在当前提交 `f723e7bb463348d68a37eeea522bf3a3e2c2e901`、RTX 4060 Laptop、1920×1080、同一存档和相机下，**Helios 的典型帧时间不慢于 Embeddium，但长尾帧明显更差**：

- 视距 6 固定视角：Helios P50 高 **0.85%**，FPS 低 **0.84%**，基本持平；P95 高 **49.60%**，P99 高 **38.36%**。
- 视距 10 固定视角 + HUD：Helios P50 低 **9.99%**，FPS 高 **11.09%**；P95 高 **33.17%**，P99 高 **29.44%**。
- 视距 16 转镜：Helios P50 低 **27.47%**，FPS 高 **37.87%**；P95 仅高 **1.51%**，但 P99 高 **63.09%**。
- Helios 在固定视角和转镜场景的 Render thread 分配量分别低 **23.27%** 和 **31.29%**，HUD 场景高 **3.15%**。分配量较低并未转化为更稳定的长尾。

因此不能简单表述为“Helios 比 Embeddium 快”或“慢”：**Helios 在移动/高视距场景有更高的中位吞吐，在固定轻场景与 Embeddium 持平，但三个场景的 P95/P99 都更差，帧时间稳定性是当前主要短板。**

## 环境

| 项目 | 值 |
| --- | --- |
| 日期 | 2026-12-19 |
| Helios revision | `f723e7bb463348d68a37eeea522bf3a3e2c2e901` |
| Minecraft / Forge | 1.20.1 / 47.4.10 |
| Java | Azul Zulu 17.0.17 |
| Helios | `0.8-alpha`，Vulkan 后端 |
| Embeddium | `0.3.31+mc1.20.1`，OpenGL 后端 |
| 渲染 GPU | NVIDIA GeForce RTX 4060 Laptop GPU |
| NVIDIA 驱动 | Windows `32.0.16.1062`，Vulkan `610.62`，OpenGL `4.6.0 NVIDIA 610.62` |
| 核显 | AMD Radeon 780M，未作为渲染 GPU |
| 分辨率 | 1920×1080 |
| 电源 | AC，电池 100% |

两端每轮都通过 `capture.json` 验证 GPU 名称包含 `NVIDIA`。Embeddium 的 OpenGL renderer 为 `NVIDIA GeForce RTX 4060 Laptop GPU/PCIe/SSE2`，Helios 的 Vulkan 设备为 `NVIDIA GeForce RTX 4060 Laptop GPU`。

> 这是混合显卡笔记本，屏幕扫描输出仍由 Radeon 780M 承担。因此结果包含 NVIDIA 渲染后的跨显卡拷贝/呈现路径，不等同于台式机独显直连显示器。

## 方法

- 每轮独立启动、独立存档副本；源存档 SHA-256 清单在运行前后一致。
- 进入世界后固定时间 `6000`、无雨、关闭昼夜循环和刷怪，清空非玩家实体；每轮实体数仍随区块加载略有差异。
- 固定相机俯角 30°；固定场景偏航 0°，转镜场景每帧增加 0.5°，末帧偏航 `2639°`。
- 分辨率 1920×1080，模拟距离 5，FOV 70，垂直同步关闭，帧上限 260。
- 预热 240 帧；固定视角和 HUD 场景采样 7200 帧，转镜场景采样 5040 帧。
- 每场景按 ABBA 顺序交错：Embeddium-1、Helios-1、Helios-2、Embeddium-2、Embeddium-3、Helios-3。
- 主对照关闭 JFR、GPU timer、PresentMon、同步验证和详细性能探针，避免把探针开销混入帧时间。
- Helios 显式启用生产默认地形路径：`GraphProjection`、`MovingTerrainCache`、`BandedQuadCulling`、`GraphReuse`、`SectionApplyBudget`、`AsyncSectionUploads`；2 帧槽，自动交换链实际 3 张，`immediate`。
- P50 为帧间隔中位数，P95/P99 为升序第 ⌈q×N⌉ 项；FPS = 1000 / P50。表中为三次独立运行该指标的中位数。

## 结果

| 场景 | 渲染器 | P50 ms | P95 ms | P99 ms | FPS | Render thread B/帧 |
| --- | --- | ---: | ---: | ---: | ---: | ---: |
| 视距 6 固定 | Embeddium | 0.74500 | 1.20820 | 1.84880 | 1342.28 | 21171 |
| 视距 6 固定 | Helios | 0.75130 | 1.80750 | 2.55800 | 1331.03 | 16245 |
| 视距 6 固定 | Helios 相对 Embeddium | **+0.85%** | **+49.60%** | **+38.36%** | **−0.84%** | **−23.27%** |
| 视距 10 + HUD | Embeddium | 0.86915 | 1.37670 | 1.85810 | 1150.55 | 33456 |
| 视距 10 + HUD | Helios | 0.78235 | 1.83330 | 2.40510 | 1278.20 | 34509 |
| 视距 10 + HUD | Helios 相对 Embeddium | **−9.99%** | **+33.17%** | **+29.44%** | **+11.09%** | **+3.15%** |
| 视距 16 转镜 | Embeddium | 1.38285 | 2.55000 | 3.47740 | 723.14 | 69799 |
| 视距 16 转镜 | Helios | 1.00300 | 2.58840 | 5.67120 | 997.01 | 47959 |
| 视距 16 转镜 | Helios 相对 Embeddium | **−27.47%** | **+1.51%** | **+63.09%** | **+37.87%** | **−31.29%** |

### 逐轮结果

| 场景 | 轮次 | Embeddium P50 / P95 / P99 ms | Helios P50 / P95 / P99 ms |
| --- | ---: | ---: | ---: |
| fixed | 1 | 0.74370 / 1.20570 / 1.73350 | 0.75130 / 1.81990 / 2.55800 |
| fixed | 2 | 0.74500 / 1.20820 / 1.84880 | 0.76205 / 1.80750 / 2.58650 |
| fixed | 3 | 0.77580 / 1.59560 / 2.30540 | 0.71415 / 1.68330 / 1.83900 |
| hud | 1 | 0.86915 / 1.42720 / 1.80200 | 0.78235 / 1.87760 / 2.58830 |
| hud | 2 | 0.86675 / 1.33710 / 1.85910 | 0.78005 / 1.83330 / 2.40510 |
| hud | 3 | 0.87110 / 1.37670 / 1.85810 | 0.78830 / 1.81010 / 2.37550 |
| turn | 1 | 1.38285 / 2.55000 / 3.37120 | 0.99735 / 2.58840 / 5.67120 |
| turn | 2 | 1.25305 / 2.49120 / 3.48160 | 1.00300 / 2.53900 / 5.26890 |
| turn | 3 | 1.38630 / 2.59060 / 3.47740 | 1.00340 / 2.68160 / 5.93620 |

### 长尾分布

下表将三轮原始帧间隔合并统计，阈值均为严格大于。

| 场景 | 渲染器 | >2 ms | >4 ms | >8 ms | >16 ms | 最大帧间隔 ms |
| --- | --- | ---: | ---: | ---: | ---: | ---: |
| fixed | Embeddium | 0.838% | 0.042% | 0.014% | 0.005% | 22.413 |
| fixed | Helios | 2.255% | 0.014% | 0.005% | 0.000% | 14.074 |
| hud | Embeddium | 0.495% | 0.009% | 0.009% | 0.000% | 12.533 |
| hud | Helios | 2.745% | 0.014% | 0.014% | 0.005% | 26.889 |
| turn | Embeddium | 14.233% | 0.397% | 0.132% | 0.073% | 20.927 |
| turn | Helios | 12.745% | 1.673% | 0.688% | 0.403% | 40.179 |

转镜场景中，Helios 的 >4 ms、>8 ms、>16 ms 帧比例分别约为 Embeddium 的 **4.2 倍、5.2 倍、5.5 倍**。这与其 P99 回退一致，说明差距主要来自少数严重长尾，而不是所有帧都变慢。

## 分析

1. **固定轻场景看中位数会低估差距。** 视距 6 时两端 P50 几乎相同，但 Helios 的 >2 ms 帧比例为 2.255%，Embeddium 为 0.838%，因此 P95/P99 明显更差。Embeddium 该场景有一个 22.413 ms 的极端样本，所以 Helios 的最大值反而更低；比较稳定性应同时看 P95/P99 和阈值比例。
2. **HUD 场景 Helios 有实际中位优势。** P50 降低约 0.087 ms，FPS 提高约 11%，但 P95/P99 仍回退，属于“平均更快、偶发更卡”。
3. **高视距转镜是 Helios 当前最强的场景。** P50 降低约 0.380 ms，FPS 提高约 38%，P95 基本持平；但严重长尾约为 Embeddium 的 4–5 倍，P99 增加约 2.19 ms。
4. **分配量不是长尾的直接解释。** Helios 在 fixed/turn 的 Render thread 分配量更低，但 P99 更差；本轮没有 JFR、GPU timer 或 PresentMon，不能把长尾归因于 GC、GPU 渲染或呈现中的某一项。

## 限制

- 单台机器、每场景 3 次独立启动；实体数为 fixed 10–12、hud 17–20、turn 17–21，未逐帧固定。
- 测试是隔离的原版场景，不包含 FWS、Create、目标整合包、第三方光影或大量方块实体。
- 渲染在 NVIDIA 上进行，但笔记本显示扫描输出仍在 AMD 核显上，包含混合显卡呈现成本。
- 主对照未启用 JFR、GPU timer、PresentMon 或同步验证；帧间隔是端到端 RenderTick 间隔，不是纯 GPU 时间。
- 比较的是 Helios Vulkan 与 Embeddium OpenGL 的整体实现差异，包含后端、驱动调用和呈现路径差异，不是纯 Java 逻辑对比。
- 两端输出未做逐像素等价验证；本报告只比较性能。

## 复现

先在 Windows 图形设置中把 Gradle 实际使用的 `C:\Program Files\Java\zulu17.62.17-ca-jdk17.0.17-win_x64\bin\java.exe` 设为“高性能”。本机测试临时修改了该用户级偏好，结束后已恢复原状。

固定场景：

```powershell
./tests/embeddium-baseline/run.ps1 -Run dgpu-fixed-emb -Repeats 3 -FrameLimit 260 -Width 1920 -Height 1080 -GpuName NVIDIA -Frames 7200 -RenderDistance 6
./tests/helios-baseline/run.ps1 -Run dgpu-fixed-vk -Repeats 3 -FrameLimit 260 -Width 1920 -Height 1080 -GpuName NVIDIA -Device 0 -Frames 7200 -RenderDistance 6 -NoPerformanceProbe -GraphProjection -MovingTerrainCache -BandedQuadCulling -GraphReuse -SectionApplyBudget -AsyncSectionUploads
```

HUD 场景将 Embeddium 参数改为 `-Frames 7200 -RenderDistance 10 -ShowHud`，Helios 同样改为 `-Frames 7200 -RenderDistance 10 -ShowHud`。

转镜场景将两端改为 `-Frames 5040 -RenderDistance 16 -SweepCamera`。正式采样按 `Embeddium-1 → Helios-1 → Helios-2 → Embeddium-2 → Embeddium-3 → Helios-3` 交错，以降低温度和频率漂移影响。Vulkan 设备索引依枚举顺序而定，本机为 0，其他机器必须用 `-GpuName` 验证。

## 证据与验证

- 机器可读汇总：[summary.json](../../run/dgpu-20261219/summary.json)
- 汇总表：[summary.md](../../run/dgpu-20261219/summary.md)
- Helios 原始数据：`run/helios-baseline/dgpu-20261219-{fixed,hud,turn}-vk-{1,2,3}/vulkan-1/capture.json`
- Embeddium 原始数据：`run/embeddium-baseline/dgpu-20261219-{fixed,hud,turn}-emb-{1,2,3}/embeddium-1/capture.json`
- 18/18 轮通过脚本验证：GPU 为 NVIDIA、分辨率 1920×1080、样本数正确、世界时间/天气/相机/视距/HUD/转镜状态一致。
- 9/9 轮 Helios 日志包含 `VULKANMOD_FINAL_VMA_CENSUS buffers=0 images=0`，验证汇总均为 `errors=0`。
- 测试脚本通过 PowerShell 7 语法检查和 Gradle 配置检查；`git diff --check` 通过。
