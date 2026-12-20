# Helios Iris 光影管线

Helios 在 shaderpack 源码加载层之上实现了后端无关的 Iris/Oculus 程序图、附件模型和 pass 调度，并把 graphics/compute pass 接入 Vulkan 与 OpenGL GPU API。当前实现覆盖无 shadow 的 gbuffer → deferred → composite → final 闭环，以及基础 shadow entity/block-entity 阴影；高级光影特性仍有明确降级，详见“限制”。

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

禁用时设置 `enabled=false`。选中的包缺失、损坏或加载失败时，Helios 会保留上一份可用光影包；首次加载失败则继续使用原版/资源包着色器。Iris runtime 构建或绘制失败时会关闭当前 runtime 并回退 vanilla，不会把失败 pass 当作成功。

## 已实现

### 程序与 pass 模型

- 目录光影包、根目录 ZIP、单层顶层目录 ZIP。
- `gbuffers_*`、`shadow*`、`setup`、`begin[N]`、`shadowcomp[N]`、`prepare[N]`、`deferred[N]`、`composite[N]`、`final` 的 graphics 程序发现。
- `.csh` compute 程序发现，包括 `setup[N]` 和同槽 `_a`…`_z` 序列；首个缺口停止。
- Iris 固定 `ProgramId` 与 fallback 链，例如 `gbuffers_terrain → gbuffers_textured_lit → gbuffers_textured → gbuffers_basic`。
- `DRAWBUFFERS` / `RENDERTARGETS` 解析，按源码中最后出现的指令生效。
- `DRAWBUFFERS:67` 按 Iris 语义映射为 fragment location 0/1 → `colortex6` / `colortex7`。
- `colortexN`、`depthtexN`、`shadowtexN`、`shadowcolorN` 的格式、clear、clear color、mipmap 和缩放规格。
- `world0` / `world-1` / `world1` 维度 ProgramSet 覆盖与根目录 fallback；维度切换会重建 runtime。
- 固定长度一维 numeric uniform 数组、sampler 数组、`sampler2DArrayShadow` 类型识别与 comparison sampler 绑定。
- 可选 `.gsh` / `.tsc` / `.tes` graphics stage 的发现、转换和 Vulkan/OpenGL 编译。
- main/alt 颜色附件 ping-pong；gbuffer 阶段统一写面，进入 deferred 前统一提交。
- pass 顺序：`setup`（初始化/resize）→ `begin` → shadow compute/geometry → `shadowcomp` → `prepare` → world gbuffers → `deferred` → `composite` → `final`。

### 渲染后端

- Vulkan 与 OpenGL 多颜色附件（MRT）和每附件 clear。
- 自定义 pipeline 最多 32 个 sampler；`gtexture`/`texture` 映射 vanilla sampler 0，`lightmap` 映射 vanilla sampler 2。
- `RGBA8`、`RGBA16F`、`RGBA32F`、`RGB16F`、`RG16F`、`R16F`、`R11F_G11F_B10F`、`DEPTH32F`。
- 多 fragment output 和 Iris 顶点输入声明；Vulkan converter 按 pipeline vertex format 分配 location。
- `bool` uniform 以 4 字节整数槽上传，OpenGL 同时接受 `GL_BOOL`。
- gbuffer 采样 `depthtex0` / `shadowtex0` 时先复制到 `depthtex1` / `shadowtex1`，保留当前深度附件并避免 feedback loop。
- graphics `sampler2DShadow` 使用 comparison sampler；Vulkan/OpenGL 均设置 `LESS_OR_EQUAL` 语义。
- graphics/compute SSBO 由 runtime-owned provider 提供；未注册块使用独立的 64 KiB 零初始化 fallback，也支持外部 buffer 注册。
- HDR clear color 以浮点 RGBA 传递，不再量化为 ARGB8；GL/Vulkan 均支持显式 mipmap generation。
- 可选 MSAA render attachment 与单采样 resolve target；通过 `-Dvulkanmod.iris.msaa=4` 等 2 的幂配置启用。
- OpenGL 4.3 compute 路径；Vulkan compute pipeline 路径。
- 最终 pass 缺失时，用全屏三角形把当前 `colortex0` 回退合成到主目标。

### Minecraft 接入

- `GameRenderer.renderLevel` 开始世界时初始化 Iris targets 和 `begin` pass。
- `LevelRenderer.renderLevel` 在天空前执行 shadow 阶段；第一人称手部继续写入 Iris gbuffer，随后执行 deferred/composite/final，保证最终合成发生在 GUI 之前。
- shadow bridge 重放 solid/cutout terrain，再绘制 entity 和 block-entity；半透明地形与 tripwire 不进入 shadow pass。
- profile/screen 配置屏幕可从 VulkanMod 视频选项进入，支持光影包选择、启用、profile/screen 切换和选项编辑。
- vanilla immediate draw、`VertexBuffer` 和 Vulkan 地形路径在 Iris 活跃时路由到当前 gbuffer/shadow target。
- 常见 Iris uniform 从 RenderSystem、相机、世界时间和矩阵采集；`shadowModelView` / `shadowProjection` 使用 shadow pass 实际矩阵；未识别的自定义 uniform 使用确定性默认值。

## 加载与安全

- `#define`、`const int/float/bool/ivec*/vec*` 选项默认值和用户覆盖。
- `#include`、循环/缺失诊断、`#if/#ifdef/#ifndef/#elif/#else/#endif`、整数表达式、对象/函数宏。
- `#version` 和 `#extension` 保留与提升。
- ZIP 路径逃逸、绝对路径、反斜杠和 symlink 逃逸防护。
- 单文件 16 MiB、总读取量 256 MiB、ZIP 100,000 entry 与压缩比上限。

## 当前限制

- 尚未达到完整 Iris UI parity：包内本地化、嵌套/有序 screen、导入导出和 Embeddium 页面共存仍需客户端适配。
- `sampler2DArrayShadow` 已识别并绑定 comparison sampler，但 Iris 受管附件仍是 2D；真正的数组纹理资源尚未开放。
- SSBO fallback 是通用零初始化缓冲；需要特定内容或更大容量的光影包必须通过 provider 注册外部 buffer。
- MSAA 已提供分配与 resolve，但默认仍为 1x；真实客户端多光影包、MRT、depth 与 resize 场景尚待像素验收。
- 手部/半透明已做基础阶段拆分；完整 Iris 的 `depthtex1`/`depthtex2` 快照语义和模组化 hand buffer source 尚未对齐。
- 已通过 JUnit、GLSL converter、GPU contract 和构建验证；尚未完成真实客户端多光影包像素对照验收。

## 主要接入点

- `ShaderPackManager`：配置、生命周期、资源重载和源码读取。
- `net.vulkanmod.shaderpack.pipeline.IrisPipelineModel`：不可变程序、Pass、Buffer 和 fallback 模型。
- `net.vulkanmod.render.shaderpack.IrisPipelineRuntime`：target、pipeline、uniform、shadow 和 post pass 调度。
- `net.vulkanmod.gpu`：MRT、compute、sampler、格式和 storage image 后端契约。
- `IrisGameRendererMixin` / `IrisLevelRendererMixin`：两个后端共用的世界渲染阶段接入。
