# Helios 光影着色器加载

Helios 提供一个后端无关的 shaderpack 源码加载层。它会从 `shaderpacks` 目录发现目录或 ZIP 光影包，解析常用 Oculus/OptiFine 程序与选项宏，并在 Minecraft/Helios 读取着色器源码时展开 `#include` 和条件编译。

该层目前负责**发现、解析、预处理和源码接入**，不等于完整 Iris 渲染管线；shadow、deferred、composite、final、compute、MRT、SSBO 等渲染 pass 仍需后续后端实现。

## 启用

1. 将光影包目录或 `.zip` 放入游戏的 `shaderpacks/`。
2. 编辑 `config/helios-shaderpacks.properties`：

```properties
enabled=true
pack=MyShaderPack
option.QUALITY=2
option.BLOOM=true
```

`pack` 使用 `shaderpacks/` 下不带扩展名的名称。`option.<名称>` 会覆盖光影包中的同名 `#define` 或 `const` 默认值；未显式覆盖的默认宏仍按原源码中的条件分支处理。

3. 触发 Minecraft 资源重载，或重启游戏。

禁用时设置 `enabled=false`。选中的包缺失、损坏或加载失败时，Helios 会保留上一份可用光影包；首次加载失败则继续使用原版/资源包着色器。

## 支持范围

- 目录光影包、根目录 ZIP、单层顶层目录 ZIP。
- `gbuffers_*`、`shadow*`、`begin`、`prepare`、`deferred`、`composite`、`final` 的 vertex/fragment 程序发现。
- `shaders.properties` 基础属性与 `program.<name>.enabled`。
- `#define`、`const int/float/bool` 选项默认值和用户覆盖。
- `#include`、循环/缺失诊断、`#if/#ifdef/#ifndef/#elif/#else/#endif`、整数表达式、对象/函数宏。
- `#version` 和 `#extension` 保留与提升。
- ZIP 路径逃逸、绝对路径、反斜杠和 symlink 逃逸防护。
- 单文件 16 MiB、总读取量 256 MiB、ZIP 100,000 entry 与压缩比上限，避免损坏或恶意光影包在加载阶段耗尽内存。

暂不支持完整 Oculus 渲染特性，包括 compute、geometry/tessellation、MRT、shadow/composite pass 调度、SSBO、image load/store 和完整 profile/screen 选项系统。遇到这些特性时，当前实现只加载/预处理源码，不会伪造后端能力。

## 接入点

- `ShaderPackManager` 负责配置、生命周期、资源重载和源码读取。
- `ShaderInstanceResourceMixin` 让 OpenGL 与 Vulkan 后端的 vanilla `ShaderInstance` 构造读取光影包中的 `shaders/core/**`。
- `net.vulkanmod.gpu.ShaderSources` 通过 `ShaderPackManager.loadSource` 优先读取选中光影包源码，因此 Helios 自定义 GPU pipeline 也使用同一套预处理结果。
- `ShaderPack.programs()` 和 `ShaderPack.program(String)` 向后续渲染集成暴露已解析的 Oculus 程序。
