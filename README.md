# Helios

Helios 是基于 [VulkanForge 上游项目](https://github.com/y271727uy/VulkanForge) 维护的 Minecraft 1.20.1 / Forge 渲染模组分支。本项目仓库：<https://github.com/Magic-power-plant/Helios>。

本项目的主要定位是为整合包 **When the world falls apart** 提供专项渲染优化与兼容性适配，包括渲染路径、区块构建、GL 调用重定向及模组集成等方面的针对性改进。

## 与上游的关系

本分支会**周期性合并上游优化**，持续吸收上游在渲染性能、稳定性和功能方面的改进。合并时会将上游更新与整合包专项适配结合，并在适用的情况下保留本分支针对整合包的定制内容。

专项适配与上游通用优化并不总是完全一致；若发现回归或冲突，优先保证目标整合包的实际运行效果，并推动可复用的修复进入后续上游同步。

## 主要方向

- 针对 **When the world falls apart** 的模组组合与渲染场景进行专项优化。
- 维护 Vulkan 渲染、OpenGL 重定向及第三方渲染模组之间的兼容性。
- 周期性合并上游优化，减少分支与上游的长期差异。
- 通过构建校验与集成场景验证发布包，避免只保留未经运行的改动。

## 环境与构建

- Minecraft：1.20.1
- Forge：47.4.x
- Java：17

使用以下命令构建可直接安装的单文件发布包：

```powershell
.\gradlew.bat releaseJar
```

产物位于：

```text
build/release/Helios-1.20.1-0.8-alpha.jar
```

安装时请将该发布包放入整合包的 `mods` 目录。不要在未确认的情况下同时安装原版 VulkanMod，以免出现重复加载或渲染冲突。

## 上游与许可

- 上游项目：<https://github.com/y271727uy/VulkanForge>
- 原始作者：menoXD
- 本仓库遵循其现有许可及附加署名要求，详见 [LICENSE](LICENSE) 与 [Additional Attribution.txt](Additional%20Attribution.txt)。
