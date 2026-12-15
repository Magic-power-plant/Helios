# Helios 与 Embeddium 同场景性能对照（2026-12-15）

## 结论

在同一台机器、同一存档、同一相机和渲染设置下，**原版 + Embeddium 明显快于原版 + Helios Vulkan**。

| 指标（3 次运行中位数） | Helios 0.8-alpha / Vulkan | Embeddium 0.3.31 / OpenGL | Helios 相对变化 |
|---|---:|---:|---:|
| FPS | 1,591.72 | 3,334.44 | **-52.26%** |
| 帧间隔中位数 | 0.62825 ms | 0.29990 ms | **+109.49%** |
| 帧间隔平均值 | 0.75083 ms | 0.33483 ms | **+124.24%** |
| 帧间隔 P95 | 1.55900 ms | 0.49510 ms | **+214.89%** |
| 每帧 Render thread 平均分配量 | 144,501 B | 20,491 B | **7.05 倍** |

在本固定轻量场景中，Helios Vulkan 的帧时间约为 Embeddium 的 **2.09 倍**，P95 约为 **3.15 倍**，每帧分配量约为 **7.05 倍**。

## 环境

| 项目 | 值 |
|---|---|
| Minecraft | 1.20.1 |
| Forge | 47.4.10 |
| Java | 17.0.17 |
| LWJGL | 3.3.1 build 7 |
| GPU | AMD Radeon 780M Graphics |
| 驱动 | 32.0.11029.1008 |
| 分辨率 | 960x540 |
| 渲染距离 / 模拟距离 | 6 / 5 |
| FOV | 70 |
| 垂直同步 | 关闭 |
| 帧上限 | 260（Minecraft 不限帧） |
| 预热 / 采样 | 240 帧 / 720 帧 |
| 重复次数 | 3 |

Helios 使用当前工作树构建，HEAD 为 `ae015fc71e32b76970326dd5c1965acd694462b2`，并包含本轮未提交的渲染与纹理上传改动。Embeddium 基线不加载 Helios。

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

## 场景与方法

- 存档：`run/render-baseline/part1/prepare/saves/Baseline`，种子 `-343522682`。
- 相机：`(-399.5, 111.61999988555908, 155.5)`，yaw `0`，pitch `30`。
- 世界时间 `6000`，无雨，关闭昼夜循环、天气循环和生物生成。
- 每次运行复制独立存档，运行后校验源存档 SHA-256 清单未变化。
- 使用 `RenderTickEvent.END` 之间的时间差作为整帧间隔，并记录 Render thread 分配量。
- 两边使用相同的 240 帧预热和 720 帧有效样本。
- 两边截图确认场景一致；客户端实体数在每轮有少量差异（9–12），已保留在原始证据中。

默认存档带有 LDLib 场景留下的注册表项。两个隔离基线都不加载 LDLib，因此都会出现相同的缺失注册表提示；该提示只影响复制的测试存档，不改变源存档。

## 分次结果

### Helios Vulkan

| 运行 | 帧间隔中位数 | FPS | P95 | 平均帧间隔 | 平均分配量 | 实体数 |
|---|---:|---:|---:|---:|---:|---:|
| vulkan-1 | 0.61795 ms | 1,618.25 | 1.5385 ms | 0.72924 ms | 143,787 B | 12 |
| vulkan-2 | 0.83525 ms | 1,197.25 | 1.8144 ms | 0.94860 ms | 144,501 B | 9 |
| vulkan-3 | 0.62825 ms | 1,591.72 | 1.5590 ms | 0.75083 ms | 149,910 B | 12 |

### Embeddium OpenGL

| 运行 | 帧间隔中位数 | FPS | P95 | 平均帧间隔 | 平均分配量 | 实体数 |
|---|---:|---:|---:|---:|---:|---:|
| embeddium-1 | 0.30600 ms | 3,267.97 | 0.5245 ms | 0.35416 ms | 20,491 B | 11 |
| embeddium-2 | 0.29990 ms | 3,334.44 | 0.4951 ms | 0.33483 ms | 20,601 B | 11 |
| embeddium-3 | 0.29960 ms | 3,337.79 | 0.3928 ms | 0.32702 ms | 20,382 B | 9 |

Helios 第 2 轮慢于另外两轮，但即使与最快的 Helios 轮次相比，Embeddium 仍有明显优势。

## 限制

1. 本轮比较的是 **Helios Vulkan 渲染路径**与 **Embeddium OpenGL 渲染路径**，其中包含后端差异，不能视为纯 Java 模组逻辑差异。
2. 不限帧设置用于避免 240 FPS 上限掩盖差异；在普通限帧场景中，两边都可能被帧上限限制。
3. 基线没有 GPU timer query。整帧间隔包含 CPU、GPU 提交、呈现和操作系统调度，不是纯 GPU 渲染时间。
4. 当前 Windows JVM 的 ThreadMXBean CPU 时间分辨率为 `15.625ms`，因此原始 CPU 样本保留，但不进入汇总。
5. 这是单个固定场景和单台机器的结果，不能直接推断复杂整合包、高渲染距离、大量实体或 shader 场景中的相对表现。
6. Helios 的主要价值是 Vulkan 渲染、OpenGL 重定向和模组兼容性；本报告不评价这些兼容性能力。

## 复现

```powershell
./tests/helios-baseline/run.ps1 -Run helios-base-20261215 -Repeats 3 -FrameLimit 260
./tests/embeddium-baseline/run.ps1 -Run embeddium-base-20261215-unlimited -Repeats 3 -FrameLimit 260
```

## 证据

- Helios 汇总：[baseline.json](../../run/helios-baseline/helios-base-20261215/baseline.json)
- Embeddium 汇总：[baseline.json](../../run/embeddium-baseline/embeddium-base-20261215-unlimited/baseline.json)
- Helios 探针说明：[README.md](README.md)
- Embeddium 探针说明：[README.md](../embeddium-baseline/README.md)
