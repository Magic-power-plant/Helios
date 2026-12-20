# Helios

Helios 是基于 [VulkanForge 上游项目](https://github.com/y271727uy/VulkanForge) 维护的 Minecraft 1.20.1 / Forge 渲染模组分支。本项目仓库：<https://github.com/Magic-power-plant/Helios>。

本项目的主要定位是为整合包 **When the world falls apart** 提供专项渲染优化与兼容性适配，包括渲染路径、区块构建、GL 调用重定向及模组集成等方面的针对性改进。

## 与上游的关系

本分支会**周期性合并上游优化**，持续吸收上游在渲染性能、稳定性和功能方面的改进。合并时会将上游更新与整合包专项适配结合，并在适用的情况下保留本分支针对整合包的定制内容。

专项适配与上游通用优化并不总是完全一致；若发现回归或冲突，优先保证目标整合包的实际运行效果，并推动可复用的修复进入后续上游同步。

## 主要方向

- 针对 **When the world falls apart** 的模组组合与渲染场景进行专项优化。
- 维护 Vulkan 渲染、OpenGL 重定向及第三方渲染模组之间的兼容性。
- 提供 Iris/Oculus shaderpack 程序图、MRT gbuffer、shadow/deferred/composite/final 与 compute 管线；支持范围和当前限制见 [SHADERPACKS.md](SHADERPACKS.md)。
- 周期性合并上游优化，减少分支与上游的长期差异。
- 通过构建校验与集成场景验证发布包，避免只保留未经运行的改动。

## 环境与构建

- Minecraft：1.20.1
- Forge：47.4.x
- Java：17

使用以下命令同时构建主 JAR 和可选兼容副 JAR：

```powershell
.\gradlew.bat releaseAll
```

产物位于：

```text
build/release/Helios-1.20.1-0.8-alpha.jar
fws/build/libs/Helios-FWS-1.20.1-0.8-alpha.jar
```

主 JAR 包含 Vulkan 启动、渲染核心、OpenGL GPU 后端、GL 重定向与语义 Provider，可独立安装。OpenGL 后端使用 Minecraft 原生 GL 上下文，并通过 `net.vulkanmod.gpu` 路由即时绘制与 `VertexBuffer`；Vulkan 专用 Mixin 和语义 GL Provider 不会在 OpenGL 会话中启用。GL Redirect Service 的源码、资源和构建已合并进主工程，不再作为独立子项目；它只保留 ASM 核心与最小启动计划，Flywheel 指纹、Mixin 取消规则和可选 Mixin 白名单仍下沉到 `fws`。`fws` 副 JAR 包含 Embeddium、Oculus、Flywheel、Modern UI、SDM Core、ImmediatelyFast 等第三方兼容适配器和 Mixin；需要这些兼容时，将两个 JAR 一起放入 `mods` 目录。不要同时安装原版 VulkanMod，以免出现重复加载或渲染冲突。

源码组织：

- `src/main/java`：Mod 入口、Vulkan 渲染核心、OpenGL GPU 后端与 GAME 层启动状态。
- `src/service/java`：ModLauncher TransformationService 与 ASM 重定向实现。
- `glredirect/`：Service 构建脚本、GL 合约与入口清单。
- `fws/`：可选第三方兼容适配器、Mixin 与副 JAR 资源。
- `tests/`：仅用于本地的回归测试、性能基线与客户端验收探针；不参与 `build`、`check`、`test`、`releaseAll` 或 CI。

## 上游与许可

- 上游项目：<https://github.com/y271727uy/VulkanForge>
- 原始作者：menoXD
- 本仓库遵循其现有许可及附加署名要求，详见 [LICENSE](LICENSE)、[Additional Attribution.txt](Additional%20Attribution.txt) 与 [Additional Attribution 适用说明](ADDITIONAL-ATTRIBUTION-NOTICE.md)。
