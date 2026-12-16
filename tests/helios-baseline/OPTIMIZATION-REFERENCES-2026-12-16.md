# Helios 渲染优化采纳评估 · client-src 与 Angelica

2026-12-16 · Helios `4929089` · Minecraft 1.20.1 / Forge 47.4.10 / Java 17

**建议先做粒子紧排写入，再查清固定视角每帧重走区段图的原因。** 粒子已有独立场景支持，主要工作是保证生产路径兼容。地形先拆开可见性更新、绘制提交和 GPU 剔除三个变量，才能判断下一步该改哪一段。整合包高速移动时的卡顿需要另采平移与区块加载样本。

| 顺序 | 适用场景 | 建议采纳的改动 | 决策依据 | 实施成本 |
|---|---|---|---|---|
| P0 | 大量公告板粒子 | 确认顶点格式后紧排写入，复用局部角向量 | 三轮专项实验，需扩充颜色和动态姿态覆盖 | 小 |
| P0 | 静止、转镜、区块连续完成 | 记录区段图失效原因，区分可见性、绘制数据和透明索引变化 | 旧固定视角样本中图遍历平均每帧一次 | 中 |
| P1 | 远视距地形 | 增加 CPU 生成间接命令的独立对照，再决定是否常驻 GPU 区段元数据 | 16 区块转镜样本同时改变了剔除和提交方式 | 中到大 |
| P1 | 飞行、传送、密集改方块 | 按距离与等待时间调度，限制每帧完成结果处理量 | 现有队列有优先级，完成端会排空队列 | 中 |
| P1 | 重复静态方块实体 | 先对可声明失效条件的渲染器缓存局部网格 | 箱体实验有阶段收益，整帧 p95 未改善 | 中 |
| P2 | 光影、重载、大纹理包、复杂 GUI | 分别验证绑定去重、编译缓存、上传分页和相邻批次合并 | 各自需要命中率、等待时间或提交次数证据 | 视命中路径而定 |

P0 可直接安排验证。P1 先跑对应场景，P2 在计数器定位到实际成本后再投入。成本按涉及的渲染阶段、资源所有权和回退复杂度估计。

## P0 实施与复测 · 01a2007 工作树

使用 Java 17、Radeon 780M、960×540、视距 6、`part1` 副本和 Vulkan 同步验证。表中各列取三轮中位数。粒子组每轮预热 240 帧，采样 720 帧，每帧 3,200 个带颜色、交替不透明和半透明的公告板。四组均调用生产代码。下文的原始评估保留当时的版本与数据。[独立开关与复测命令](README.md#p0-粒子和区段图)

| 粒子模式 | 粒子 CPU p50 / p95 / p99（ms） | 粒子 GPU p50（ms） | 整帧 p50 / p95 / p99（ms） | 每帧分配（B） | 紧排命中/帧 |
|---|---|---:|---|---:|---:|
| control | 0.839 / 1.143 / 1.402 | 0.076 | 3.233 / 7.042 / 8.815 | 435,754 | 0 |
| reuse | 0.855 / 1.245 / 1.539 | 0.076 | 3.278 / 6.941 / 9.240 | 204,973 | 0 |
| packed | 0.551 / 0.837 / 1.059 | 0.077 | 2.990 / 6.557 / 8.560 | 435,067 | 3,200 |
| candidate | 0.536 / 0.799 / 0.962 | 0.077 | 3.134 / 7.049 / 8.406 | 207,042 | 3,200 |

组合组粒子 CPU p50 范围 0.507–0.556 ms，对照为 0.837–1.128 ms。紧排主要降低 CPU 时间，向量复用主要减少分配。整帧 p95 范围重叠。三种变体与对照的粒子截图 RGB 平均绝对差均为 0。四组均通过 112 字节逐顶点检查。实验按组合、对照、复用、紧排顺序运行，区段图探针在采样期间分批接入，整帧数据仅作观察。

固定视角每轮 1,200 帧，对照遍历 29、30、31 次，复用组均为 0 次。两组逐帧 `SECTION_GRAPH` p95 均为 0 ms。对照与复用的整帧 p50 / p95 / p99 分别为 2.495 / 5.276 / 7.489 和 2.409 / 4.614 / 7.286 ms。最老延期列等待上限实测分别为 13.39 和 13.33 秒，包含边界邻区等待。两对截图在左下角水域有细微差异，第三对完全一致。同组轮间也存在该区域的差异。

GPU 压力场景每轮 1,440 帧，分别执行 1,368、1,379 和 1,378 次同帧强制遍历对照，可见区段、层与面掩码、方块实体和 GPU 候选集合均匹配。204 次透明索引更新和 3 次模拟旧结果丢弃所在帧均跳过正常遍历。每轮同步验证错误为 0，退出时 VMA 缓冲和图像计数均为 0。目标整合包的主 JAR 与 FWS 组合、光影切换和换世界尚待复核，三项优化默认关闭。

本机原始记录位于 `run/helios-baseline/` 的 `p0-{candidate-175211,control-175609,reuse-180127,packed-180351,ref-181001,fixed-180734,check-181233}`。

## P1 实施与复测

Java 17、Forge 47.4.10、Radeon 780M、960×540、独立 `part1` 副本，开启详细探针与 Vulkan 同步验证。每组 3 轮，预热 240 帧。表中 p50 列保留轮次，其他指标取三轮中位数。27 轮验证错误均为 0，退出时 VMA 缓冲与图像计数均为 0。[独立开关、复测命令和计数器](README.md#p1-地形调度和静态箱体)

| 场景 | 各轮整帧 p50（ms） | 整帧 p95 / p99（ms） | 分配 B/帧 |
|---|---|---|---:|
| A 普通 CPU | 10.954 / 10.463 / 10.676 | 23.150 / 26.334 | 137,869 |
| B CPU 间接 | 6.784 / 7.114 / 7.077 | 14.027 / 20.178 | 125,302 |
| C GPU 间接 | 6.377 / 6.557 / 6.509 | 12.613 / 19.266 | 128,977 |
| 队列对照 | 2.465 / 2.441 / 2.437 | 7.526 / 12.333 | 91,751 |
| 距离调度与双预算 | 2.268 / 2.388 / 2.416 | 7.313 / 11.939 | 92,613 |
| 固定箱体对照 | 2.036 / 1.918 / 1.963 | 3.687 / 6.445 | 108,239 |
| 固定箱体缓存 | 1.992 / 2.121 / 1.985 | 3.910 / 6.440 | 111,093 |
| 转镜箱体对照 | 2.588 / 2.411 / 2.400 | 5.159 / 6.843 | 90,932 |
| 转镜箱体缓存 | 2.526 / 2.524 / 2.383 | 5.248 / 7.224 | 93,759 |

**远视距。** 16 区块转镜每轮 2,160 帧。A/B/C 每帧直接和间接调用中位数依次为 838/0、173/20、180/20，GPU 整帧中位数依次为 3.716、3.607、3.632 ms。B 三轮检查 5,588,334 条不透明命令，五字段错配为 0，区域忙、容量和绑定回退均为 0。C 三轮退出日志累计核对 7,303,119 条命令，均为 ACTIVE。C 打包、录制和退休校验 CPU 中位数分别为 0.264、0.097 和 1.657 ms。B 的整帧中位数接近 C，打包耗时占比较小，本轮保留按帧打包，暂缓 D 常驻元数据。跨进程转镜截图有细微差异，尚缺严格同步的逐帧可见集合对照。

**队列。** 6 区块每轮 1,800 帧。取有接受结果的帧，处理耗时 p95 从 0.948 降至 0.898 ms。三轮分别触发字节预算 14、14、22 次，时间预算 9、6、6 次。玩家标记到上传可绘制 p95 从 7.28 升至 8.15 ms。积压字节峰值从 2.79 升至 5.12 MiB，最老队首年龄峰值从 81.4 升至 138.3 ms。含区块等待的近处未编译帧数中位数从 362 升至 518。按返回主世界后首批构建排程对齐，至最后一次近处未编译的帧数分别为 7、7、8 和 6、6、7，至最后一次观察到排队或积压的帧数分别为 30、29、31 和 30、31、33。跨维度到达时间有显著波动，此场景未触发高水位。

**箱体。** 6 区块、64 个真实原版箱体，每轮 720 帧。底座缓存固定视角每轮命中 46,080 次，转镜分别命中 30,200、30,360、30,240 次，采样期内无重建和回退。固定视角三对截图的箱体区域 RGB 一致，差异位于左下角水域。方块实体阶段 CPU 中位数在固定视角从 0.190 变为 0.188 ms，转镜从 0.166 变为 0.180 ms。整帧 p95 和分配没有稳定收益，保留原版普通箱体专项范围。

三项策略默认关闭。目标整合包主 JAR 与 FWS、光影切换、重载和窗口重建仍需发布配置复核。原始记录在 `run/helios-baseline/p1-*/vulkan-1/`。组名依表序为 `a`、`b`、`c`、`qref`、`qtest`、`staticref`、`static`、`movingref`、`moving`，第二和第三轮追加数字 2、3，固定箱体首轮对照名为 `chestref`。

## 证据与适用范围

- **client-src** 为本地反编译快照，`net/minecraft/SharedConstants.java:14–20` 记录世界版本 5023、发布协议 777。下文用包名后缀和类名定位 `reference/client-src/` 下的源码。重点参考 RenderPearl、地形调度与渲染状态组织。迁移时遵循本项目 1.20.1 的顶点布局、Forge 回调和线程边界。
- **Angelica** 来自 `reference/Angelica-master.zip`，ZIP 注释为 `a463b6824695592cbe19363bc50faefd03d9d693`。包内 `gradle.properties:27` 指向 1.7.10，`README.MD:14–31` 列出 OpenGL 与实验性 SDL GPU。下文的类名均可在包内按文件名定位，分别注明主工程、GLSM 和 SDL GPU 的机制。Celeritas 相关判断限于包内可见的覆写和调用。
- **Helios** 以当前工作树为接入依据。下文引用的测量来自仓库报告及本机已有的 `run/helios-baseline/` 归档。本次做了静态源码对照和逐帧数据复算，未启动新客户端。归档的运行版本早于当前提交，未包含完整目标整合包。

### 本地地形数据复算

四组都使用 Radeon 780M、960×540、Vulkan、JFR、详细探针和同步验证，记录的基准提交为 `4da24e7`，各有工作树改动。固定视角每组 3 轮 × 1,200 帧，转镜每组仅 1 轮 × 2,160 帧。转镜时相机位置固定，俯角 30°，每帧水平旋转 0.5°。表中 CPU / GPU 表示区块剔除选项，二者都使用 Vulkan。

| 归档目录 | 视距与剔除 | 整帧 p50 / p95（ms） | 图遍历 p50（ms） | 区段访问/帧 | 直接 / 间接调用/帧 | 剔除输入 B/帧 |
|---|---|---:|---:|---:|---:|---:|
| `p5-control` | 6 固定 CPU | 2.795 / 5.993 | 0.105 | 499 | 145 / 0 | 0 |
| `p5-experiment` | 6 固定 GPU | 2.587 / 5.444 | 0.102 | 499 | 31 / 4 | 18,352 |
| `p5-sweep16-cpu` | 16 转镜 CPU | 13.045 / 22.248 | 0.820 | 3,060.5 | 1,079 / 0 | 0 |
| `p5-sweep16` | 16 转镜 GPU | 7.895 / 15.542 | 0.745 | 3,101 | 240 / 18 | 138,192 |

整帧取各目录 `baseline.json` 的 `summary`。其余列按 `vulkan-*/terrain_performance.json` 的 `cpuSections`、`metrics` 名称定位 `frames[].cpuNs` 与 `counts`，依次取 `SECTION_GRAPH`、`SECTION_VISITS`、`DIRECT_DRAW_CALLS`、`INDIRECT_DRAW_CALLS`、`CULL_UPLOAD_BYTES` 的逐轮帧中位数，再取轮间中位数。访问数允许同一区段重复入队。剔除输入量按协议字节计，实际总线带宽另测。原始归档由 Git 忽略。

两个发现直接影响优先级。固定场景三轮均有 499 次区段访问的帧中位数，`SECTION_REBUILDS_SCHEDULED` 中位数为 0。转镜 GPU 组的 `CHUNK_CULLING` CPU 计时中位数为 1.998 ms，计时覆盖准备和帧槽退休校验，且部分与 `TERRAIN_SETUP` 嵌套。应拆开这两段计时，避免累加后误判。两组转镜可见区段中位数分别为 834.5 和 832，仍需逐帧集合核对才能判断画面等价。

早期 JFR 的 `GlSamplerBindings.snapshot` 分配热点也需要重新采样。当前 `GlSamplerObjects.snapshot` 已按 seamless 状态复用两份快照，并在状态变化时失效。旧采样权重只用于定位复查点。[历史 JFR 报告](../jfr/COMPARISON-2026-12-15.md) · [当前快照实现](../../src/main/java/net/vulkanmod/gl/GlSamplerObjects.java#L41)

## P0 · 粒子顶点写入

**参考机制。** client-src 的 `renderer/state/level/QuadParticleRenderState.java:139–212` 按粒子存 12 个浮点值和 2 个整数，`QuadParticleFeatureRenderer.prepareGroup` 按层准备绘制。展开时仍会创建旋转对象和角向量。Angelica 的 `rendering/particles/ParticleInstancer.java:149–176` 识别可解码四边形，失败时回放捕获的顶点，`ParticleRunSplitter.splitIfNeeded` 在透明语义改变时结束当前批次。Helios 可先借用可判定的快路径与顺序保护，后续再评估实例化。

**已有证据。** 3,200 个静止、白色、无自旋粒子的三轮实验中，粒子阶段 CPU 中位数从 0.7541 降至 0.4306 ms，整帧 p50 从 3.491 降至 3.140 ms，粒子 GPU 分段约 0.058 ms。实验同时改变了角向量复用和顶点写法，单项贡献尚待拆分。[阶段 6 报告](RENDERERS-2026-12-16.md) · [实验代码](client/TrialParticle.java#L25)

1. 在 `SingleQuadParticleM.render` 保留位置插值、相机旋转、roll 插值、UV 方向和原顶点绕序。当前直接读 `quadSize`，先用覆盖 `getQuadSize(partialTick)` 的子类核对动态尺寸语义，快慢路径共用相同取值。颜色沿用目标版本通道量化与字节顺序，覆盖非白色及部分透明。
2. 每次调用复用一个局部角向量。仅当消费者是已知实现的 `BufferBuilder`、当前格式确认为 `DefaultVertexFormat.PARTICLE` 且紧排写入可用时，才调用七参数 `vertex`。其布局为位置 12 B、UV 8 B、颜色 4 B、光照 4 B。接口的默认实现为空，仅做 `instanceof ExtendedVertexBuilder` 会有丢顶点风险。包装器、未知格式和自定义消费者沿用原链式写入。[生产入口](../../src/main/java/net/vulkanmod/mixin/render/particle/SingleQuadParticleM.java#L33) · [写入布局](../../src/main/java/net/vulkanmod/mixin/render/vertex/BufferBuilderM.java#L57) · [接口默认行为](../../src/main/java/net/vulkanmod/interfaces/ExtendedVertexBuilder.java#L22)
3. 用原路径、仅复用向量、仅紧排写入、两项同时启用四组比较。记录实际命中、按原因回退、每帧分配与 CPU 分段。固定输入逐顶点核对 112 B，另测运动、旋转、动态尺寸、混合透明层和第三方消费者。若 CPU 展开仍占主导，再试同层连续粒子实例化，遇到未知状态先提交已有批次。

## P0 · 减少区段图的重复遍历

client-src 的 `SectionOcclusionGraph.invalidateIfNeeded` 用 8 格空间单元、FOV 和 smart cull 决定全量更新，`scheduleFullUpdate` 在后台构造新图，`schedulePropagationFrom` 在切换期间向新旧图传递事件，`runPartialUpdate` 处理局部变化，视锥筛选另有入口。Angelica 的 `AngelicaRenderSectionManager:102–118` 提供异步遮挡策略选择，使用 Iris 时关闭雾剔除。后者可借鉴为带条件的能力开关。

Helios 的 `WorldRenderer.setupRenderer` 会因坐标变化或累计转角超过 2° 请求更新。每次 `SectionGraph.update` 都重置队列、从相机重新遍历，再安排脏区段构建。遍历同时决定相邻节点传播、方块实体、可绘制列表和重建任务，且视锥测试参与传播。若直接把触发阈值改成 8 格，转头或开门时可能漏画。[更新入口](../../src/main/java/net/vulkanmod/render/chunk/WorldRenderer.java#L210) · [图遍历](../../src/main/java/net/vulkanmod/render/chunk/graph/SectionGraph.java#L179)

**第一步先定位失效源。** 在请求处累计原因位和次数，在消费处记录本帧的一组原因。区分相机平移、旋转、投影、区段脏标记、外部失效、邻区未就绪重试、有效全量结果、透明重排和失效结果。一次遍历可以对应多个请求。重点核查两处。

- `TaskDispatcher.updateSections` 只要取到结果就返回 true，即使 `doSectionUpdate` 随后丢弃旧结果或只更新透明索引。`WorldRenderer.uploadSections` 收到 true 后会请求图更新并把直接绘制窗口延长到至少 3 帧。建议在验证通过后汇报实际变化，分别处理拓扑、绘制参数、方块实体成员及纯索引变化。[完成队列](../../src/main/java/net/vulkanmod/render/chunk/build/task/TaskDispatcher.java#L187) · [更新消费](../../src/main/java/net/vulkanmod/render/chunk/WorldRenderer.java#L244)
- `SectionGraph.scheduleRebuilds` 在任一区段暂时无法排程时再次请求图更新。`RenderSection.createCompileTask` 会在邻区未就绪时返回空。将待就绪项按区块去重，邻区就绪时唤醒，另设有界低频重试。保留脏标记，区段复用或换世界时清理等待项。先统计命中率再判断它对固定视角的贡献。[延期重建](../../src/main/java/net/vulkanmod/render/chunk/graph/SectionGraph.java#L230) · [就绪检查](../../src/main/java/net/vulkanmod/render/chunk/RenderSection.java#L272)

**第二步按变化类型更新。** 先让失效结果和纯透明索引更新跳过拓扑重算，独立维护上传完成与绘制就绪条件。若转镜仍然昂贵，再构建保守的、与视锥无关的连通候选集，按当前投影筛选，并同步更新可见区段、方块实体和 GPU 候选列表。现有方向代价和多来源重入规则要保留。新开通路可由变化点传播，通路关闭或依赖关系不明时全量重建。捕获视锥、旁观穿墙、换维度、视距改变及光影独立视图走各自已验证的路径。

**验收。** 对固定相机、快速回头、FOV 变化、洞穴开合、区块边界光照、传送及连续卸载重载做同帧对照。按世界坐标和层比较区段与方块实体集合，记录遗漏、额外候选、最老脏项等待时间及 `SECTION_GRAPH` p95。稳定且无失效事件的帧应能跳过遍历。若要后台构图，先引入不可变快照、世界代次及事件序号，发布前补齐增量，代次不符即丢弃并沿用同步路径。

## P1 · 地形绘制与 GPU 剔除

### 先拆分提交方式的影响

client-src 的 `ChunkSectionsToRender.DrawIndirect:126–151` 按层和缓冲分组，按设备最大间接绘制数切片。Helios 的 `DrawBuffers.drawIndirect` 已按设备上限分批。当前普通间接路径还受到 `directDrawFrames`、图失效和待办任务限制，GPU 批次另有选择条件，且优先于普通间接路径。一次图更新就可能同时改变剔除工作和提交方式。[路径选择](../../src/main/java/net/vulkanmod/render/chunk/WorldRenderer.java#L395) · [绘制分支与门槛](../../src/main/java/net/vulkanmod/render/chunk/WorldRenderer.java#L479) · [命令分批](../../src/main/java/net/vulkanmod/render/chunk/buffer/DrawBuffers.java#L281)

| 实验组 | 可见性与命令来源 | 用来回答的问题 |
|---|---|---|
| A | 现有 CPU 路径，记录实际直绘和间接比例 | 当前配置的总成本是多少 |
| B | 新增测试策略，CPU 用本帧已就绪的不透明区段生成间接命令 | 相同可见集合下，减少 API 调用能省多少 |
| C | 现有 GPU 计算生成间接命令，保留 CPU 结果校验 | 相对 B，GPU 筛选及命令生成的净收益是多少 |
| D | C 加常驻元数据与动态索引流 | 相对 C，减少重复打包是否抵消了维护成本 |

A、B、C 已有脚本入口。D 取决于打包成本。B 先记录普通间接路径被拒绝的具体原因，复用 `buildDrawBatchesIndirect`，按区域检查上传完成、缓冲版本、帧槽所有权和容量，条件不足逐区域回退。透明层、水、阴影及第二视图保持同一对照策略。CPU 间接命令步长为 32 B，GPU 输出命令步长为 20 B，比较时解码五个字段和实际绑定，分别记录指令字节数。若 B 已接近 C，优先简化普通间接提交条件。

### 常驻元数据的迁移边界

Angelica 的 `rendering/culling/SectionMetaBuffer.java:42–69,139–149` 用 pass 和区段位置定位槽位，删除时清零并回收。发生变更后同步到最高已用位置，接收失败保留脏状态。`GpuTerrainCuller.syncSectionMetaIfDirty` 与每次派发更新的视锥 UBO 分离。分段脏范围上传是 Helios 可进一步测试的方案。

Helios 当前 `VulkanChunkCuller` 每次打包候选区段与各面绘制参数。协议每次派发含 112 B 头，每个输入区段 160 B，其中 7 个面占 112 B。先把录制、打包、退休校验与 GPU 时间戳分开计时。若重复打包占比高，再试以下布局。[输入构建](../../src/main/java/net/vulkanmod/vulkan/VulkanChunkCuller.java#L150) · [协议](../../src/main/java/net/vulkanmod/render/chunk/cull/ChunkCullingProtocol.java#L10)

- 常驻部分存区段原点、几何面掩码、面绘制参数和版本。以世界代次、区域身份、区段位置和层定位。上传完成且身份仍匹配时发布，空层、区域搬迁、缓冲重分配和释放时失效。先按帧槽维护独立版本，旧槽在 fence 完成后复用。[参数提交点](../../src/main/java/net/vulkanmod/render/chunk/buffer/DrawBuffers.java#L156)
- 动态部分按原有区域顺序提交候选槽号、首命令偏移、视锥平面与相机数据。当前包里有相对视锥原点的浮点边界，首次实验保留现有 CPU 双精度相减再转浮点的计算，防止远坐标抖动。同步修改着色器、协议和校验解码。
- 复用 `ChunkCuller` 抽象基类管理启用、校验、禁用与关闭，用 `Batch` 表达绘制能力。保留首轮场外探针、帧槽退休后逐面核对及失败回退。分别测静态、整区块重建、跨区域移动和同帧多视图的写入字节、显存峰值、错配数及 p95。[生命周期与回退](../../src/main/java/net/vulkanmod/render/chunk/cull/ChunkCuller.java#L23)

## P1 · 区段构建与完成队列

client-src 的 `SectionTaskDynamicQueue.poll:18–52` 在取任务时读取相机位置，清理已取消项，分别找最近的首编与重编项。两类都有任务时，较近重编最多连续优先两次。Angelica 的 `AngelicaRenderSectionManager.shouldRespectUpdateTaskQueueSizeLimit` 明确启用队列限制。Helios 已有高低优先级队列、连续高优先级预算 8 和按区段替换旧任务的机制。两个工程的队列分类不同，直接复制数字或每次加锁全表扫描都需要额外成本。[现有调度](../../src/main/java/net/vulkanmod/render/chunk/build/task/TaskDispatcher.java#L109)

1. 在现有优先级内先试近、中、远距离分桶，按等待年龄提权。相机跨区段时惰性重分桶。保留玩家编辑及时反馈，首编、重编、透明排序分别计时，验证同一区段的重排不会挤掉较新的完整重建。
2. 在 `Renderer.preInitFrame` 调用的完成队列中加入时间与上传字节双预算。先记录每帧处理量、积压字节、排队年龄和上传耗时分布，再设阈值。单个超预算结果允许独占一帧以保证进度。积压达到高水位时收紧远处新任务调度，队列回落后恢复。持续监测原生缓冲占用，避免把主线程尖峰转为内存增长。
3. 延期跨帧会放大同坐标旧结果覆盖风险。`CompileResult.isSectionStateValid` 检查坐标和区域索引，另有可选的 Scene 与 TerrainSurface 代次。建议增加始终有效的区段构建序号，排队、应用和上传完成回调均核对。失效结果释放一次，保留当前 Scene 的上传完成后发布时序。换世界清空队列，线程数调整延续同一世界的任务。[结果校验](../../src/main/java/net/vulkanmod/render/chunk/build/task/CompileResult.java#L63) · [发布与回收](../../src/main/java/net/vulkanmod/render/chunk/build/task/TaskDispatcher.java#L248)

验收要同时观察 p95/p99、近处缺块持续帧数、玩家改块到首次可见延迟、最老任务年龄和停止移动后排空时间。增加跨区块飞行、原地连续改块、传送往返与换维度场景。若尾帧改善依赖可见区块显著延后，调回原预算。

## P1 · 静态方块实体网格

Angelica 的 `api/tesr/TesrMeshCache` 提供显式失效，`rendering/tesr/AngelicaTesrMeshCache.java:118–149` 按 key 和 dirty 信号决定捕获或重放。client-src 的 `ModelFeatureRenderer.Submit.batchKey` 以 RenderType 分组。这两种机制可以独立验证网格复用和同材质批次复用。

Helios 的 64 个静态箱体实验中，阶段 CPU 从 0.1392 降至 0.0922 ms，分配从 107,530 降至 51,823 B/帧，整帧 p95 从 2.822 变为 2.833 ms。实验使用固定亮度与单材质，矩阵变化会重建整份网格。[箱体实验](client/ChestTrial.java#L40) · [测量范围](RENDERERS-2026-12-16.md)

建议先在 `WorldRenderer` 的方块实体绘制入口接入一个自愿参与的静态模型适配器。用能力接口提供几何键与失效版本，用缓存条目基类管理构建、就绪、失效与释放。优先存模型局部坐标的 CPU 网格，绘制时处理矩阵、法线、光照和 overlay。动态箱盖单独绘制。材质、单双箱、朝向、模型数据或资源代次变化即失效。发光层、破坏覆盖、未知材质和已有第三方渲染所有者走原路径。

限制条目和总字节数，按重载、离开世界和淘汰释放。比较静止与移动镜头下的命中率、重建耗时、每帧复制字节、整帧 p95 和画面。若移动时缓存抖动，保留专项适配范围。

## P2 · 由计数器决定是否实施

### 描述符与 uniform

client-src 的 `VulkanRenderPass.pushDescriptors:278–380` 用脏标志控制 push descriptor。Angelica GLSM 的 `FfpUniformBlockDedupTest` 覆盖相同内容、绑定丢失及跨帧重写。Helios 已默认复用合格的地形 UBO 上传，`DescriptorSets.needsUpdate` 过滤重写，`bindSets` 仍执行绑定。16 区块 GPU 组每帧绑定中位数 74、写入 18，二者之差不能代表可跳过次数。

先在详细性能探针的客户端 JVM 上启用 `vulkanmod.performance.commandCensus=true`，从 `commandCensus` 读连续相等计数。若命中集中且绑定耗时可测，再在命令录制上下文内比较录制代次、bind point、布局、firstSet、集合句柄及全部动态偏移。命令缓冲重新录制、跨外部命令、布局不兼容或状态未知时强制绑定。保留图像布局检查和 UBO 内容更新。用偏移变化、A→B→A、跨帧复用及光影切换回归。[绑定入口](../../src/main/java/net/vulkanmod/vulkan/shader/DescriptorSets.java#L77) · [现有计数器](../../src/main/java/net/vulkanmod/dev/Phase4Commands.java#L41) · [着色器回归](../shader-apply/README.md)

### 上传缓冲分页

client-src 的 `TransientBlockAllocator.allocate/rotate` 区分普通块和超大块，返回延后回收动作。Angelica SDL GPU 的 `UploadArena.reserve/requestGrow/applyGrow` 分开处理对齐、空间不足和扩容。Helios 已按帧槽分配默认 64 MiB 的 staging buffer，部分超大图像有独立分配。缓冲满时 `submitUploads` 触发集中等待，提前复用时 `reset` 还可能等待单个 fence。上表全部正式窗口的 `STAGING_SUBMITS` 总数为 0，该计数仅覆盖前一种路径。[分配与等待](../../src/main/java/net/vulkanmod/vulkan/memory/buffer/StagingBuffer.java#L37) · [帧末同步](../../src/main/java/net/vulkanmod/vulkan/Synchronization.java#L71)

在高清资源包重载、连续纹理动画和快速加载区块时分别测两种等待的次数与时长。若发生阻塞，试用有总量上限的备用页，每次分配一起返回缓冲身份、偏移、长度和映射地址。迁移所有先 reserve 再读取当前缓冲的调用点。图像与区块传输分别追踪最后使用该页的提交，全部完成才回收，达到上限时等待最早可用页。验证行跨度、mip、跨页边界、重载、窗口重建及退出后的 VMA 计数。

### 跨进程 SPIR-V 缓存

Angelica GLSM 的 `SpirvCompiler.diskKey:107–108` 纳入工具链、源码、阶段与编译选项，`ShaderDiskCache` 校验头、长度与 CRC，写临时文件后原子替换。Helios 的 `SPIRVUtils.compileShader` 已将展开 include 后的源码、阶段和 Vulkan 目标用于进程内缓存。先统计冷启动、再次启动、资源重载三种场景下真正进入 shaderc 的次数和累计耗时。[当前缓存](../../src/main/java/net/vulkanmod/vulkan/shader/SPIRVUtils.java#L64)

若跨进程重复编译明显，在现有内存缓存之后查询磁盘。键补充 shaderc 版本、入口点、调试和优化选项、缓存格式版本。限制单文件长度和总容量，损坏、写入失败或版本不符按未命中处理。只存成功编译的字节码。分别修改嵌套 include、编译选项及缓存文件，验证正确失效。驱动管线创建耗时单独记录。

### GUI 相邻批次

client-src 的 `GuiRenderState:116–156,236–243` 根据矩形重叠安排元素层，`GuiRenderer:74–77,164–198` 在层内按裁剪、管线和纹理排序并分隔模糊阶段。Angelica 的 `DeferredDrawBatcher.exitAndFlush` 在受控范围内按状态键分组，完成后恢复入口状态。Helios 的 `GuiRenderBatchState.beginFlush` 还负责嵌套 flush 和调用者状态恢复。

先统计每类 flush 原因及连续同状态批次数。在受控 HUD 范围内仅合并相邻且目标、裁剪、混合、深度、纹理、采样器、管线及变换均兼容的命令。遇到物品、实体、模糊、读回、外部回调或嵌套提交时结束当前批次。对重叠透明控件、字体阴影、物品附魔、异常退出与缩放逐图核对。[GUI 状态管理](../../src/main/java/net/vulkanmod/integration/render/GuiRenderBatchState.java#L97) · [回归场景](../gui-render/README.md)

## 复测与采纳条件

从仓库根目录运行。使用 Java 17、已准备的 `part1` 存档、可被 Vulkan loader 找到的 Khronos 验证层，截图对比另需 Python 3 和 Pillow。下列命令复测现有路径，每次使用新目录名。[测试环境与输出](README.md) · [脚本参数](run.ps1)

```powershell
$trialId = Get-Date -Format 'yyyyMMdd-HHmmss'
$probe = '.\tests\helios-baseline\run.ps1'

# 6 区块固定视角，检查稳定后是否仍在每帧遍历
& $probe -Run "fixed-$trialId" -Repeats 3 -Frames 1200 -Jfr -TerrainProfile -SyncValidation

# 16 区块转镜，现有 A 和 C 组
& $probe -Run "cpu-$trialId" -Repeats 3 -Frames 2160 -Jfr -TerrainProfile -SyncValidation -SweepCamera -RenderDistance 16
& $probe -Run "gpu-$trialId" -Repeats 3 -Frames 2160 -Jfr -TerrainProfile -SyncValidation -SweepCamera -RenderDistance 16 -GpuChunkCulling

# 现有五场景实验，包含粒子与箱体
& $probe -Run "control-$trialId" -RendererExperiment control -Repeats 3 -Frames 720
& $probe -Run "candidate-$trialId" -RendererExperiment candidate -Repeats 3 -Frames 720
python .\tests\helios-baseline\compare-renderers.py "run/helios-baseline/control-$trialId" "run/helios-baseline/candidate-$trialId"
```

现有粒子实验由 `TrialParticle` 自行选择写入方式。生产快路径接入后，对照组的 `super.render` 也可能命中新逻辑。届时要显式关闭对照组快路径，用同一批真实粒子调用生产入口，并核对两组命中计数。转镜脚本只改变朝向，平移加载、方块编辑和完整整合包需要单独的运行场景。

**建议的合入判据**

1. 同一设备、驱动、存档、分辨率、视距、资源包和探针设置下，每组至少三轮。后续交换运行顺序，报告各轮中位数、范围、p95/p99 和每帧分配。分段 CPU、GPU 与整帧分别判断。验证层开启的组用于查错，再用相同的发布配置复核收益。现有脚本的 GPU 剔除选项自动开启同步验证。
2. 对画面等价的改动，固定输入核对截图、粒子顶点、可见区段与绘制参数。同步验证错误、缺块、错误透明顺序、过期回调发布或退出泄漏均阻止默认启用。确认候选路径实际命中并记录回退原因。
3. 目标场景的改善应超过重复运行的自然波动，同时检查空闲、普通场景和最差帧。结果重叠时追加轮次。仅减少分配、命令数或任务数的改动保留实验开关。默认启用前，使用目标整合包复测主 JAR 与 FWS 组合，覆盖资源重载、窗口重建、光影切换与换世界。
