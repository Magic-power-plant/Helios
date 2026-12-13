# GUI 延迟提交行为回归

从仓库根目录运行：

```powershell
pwsh -File .\tests\gui-render\run.ps1
# 如本机要求脚本签名，只对这次进程放行，不修改持久执行策略：
powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\tests\gui-render\run.ps1
```

使用 PATH 中已有的 `javac` / `java`，要求 JDK 17 或更新。需要指定本机 JDK 时：

```powershell
pwsh -File .\tests\gui-render\run.ps1 -Javac 'D:\已有JDK\bin\javac.exe' -Java 'D:\已有JDK\bin\java.exe'
```

不下载工具、不调用 Gradle、不启动游戏；编译产物仅进入 `build/gui-render-tests/classes`，Java 测试输出保存为 UTF-8 的 `build/gui-render-tests/results.log`。脚本直接编译生产的 `GuiRenderScope`、`GuiRenderBatchState`、`GuiBufferSourceAccess`、`GuiItemRenderState`、`GuiEntityRenderState`、完整 `RenderStateSnapshot`，没有复制 pending 状态机，也不使用 `DeferredDrawModel`。

## 覆盖与复现时序

1. A 在物品 scope 中取 buffer 并留下一顶点，scope 关闭。B 空 full flush 不应用 A 状态，不删除 A pending；A typed 提交时仍应用自己的 prepared。
2. 同 source 两个 RenderType 分别留顶点。提交一个只消费这个类型；重复提交空类型不消费另一类型。
3. caller=S，外层物品准备=P，内层物品取 buffer 并关闭，随后外层关闭。断言内层返回 P、外层返回 S、最终 full flush 后仍为 S。
4. 实体 scope 开始后设置实体专用 lighting，再 getBuffer。模拟 lighting 后续变化；flush draw 必须使用 getBuffer 时的 lighting。边界内 flush 后关闭 scope，不产生幽灵 pending，下一 GUI flush 仍是 caller 状态。
5. 实体延迟顶点属于 A，B 空 flush 不消费；A 提交使用实体 lighting。
6. 在 tooltip + item scope 中写顶点后抛异常，调用生产 `failed()` 并由 try-with-resources 关闭。断言 caller 全字段恢复、未提交几何 discard、active/pending/tooltip/flush 计数全部归零，并继续完成下一次绘制。
7. full flush 内 typed draw 抛异常，断言本 source 剩余 pending/geometry 被清除，现场恢复、全部计数归零；下一次绘制仍正常。
8. 同 source full→full→typed 重入，内层关闭后外层 depth 仍为 1，最终归零。
9. 同 source typed→typed 重入，内层关闭恢复外层 prepared，外层关闭恢复 S；所有权不被覆盖。
10. 不取 buffer 的空 renderer、取 buffer 但不写顶点的 item/entity，关闭后均无 pending。
11. caller 设有非白颜色，物品准备必须同步设置 RenderSystem 数组与模拟 Vulkan 映射缓冲为白色；修改后边界与快照恢复，两份颜色必须同步。正式 setter 调用计数可发现生产准备/恢复绕过入口。
12. pending 登记后调用方修改 scissor 与颜色；flush 暂时使用 prepared，结束恢复**此次 flush 调用现场**，不能用历史 caller 覆盖后续修改。
13. 同 builder 完成一批后重新 begin，第二批使用新 prepared，已消费 pending 不复活。
14. 真实 Snapshot 对其全部字段（含双面 stencil）做 capture/restore 往返断言。
15. 实体 renderer 设置专用 lighting、写顶点后抛异常；关闭实体 scope 必须恢复 caller 的 lighting/depth，discard 几何并清零计数。
16. 实体首次 getBuffer 后修改 depth/lighting，full flush 内部再次 getBuffer（模拟原版 endBatch 内部查 builder）。随后 typed draw 必须仍采用最初 prepared，不得用 flush 已修改的全局状态覆盖它；结束后所有计数归零。
17. B 类型已有 cull=true 的待提交顶点，A typed flush 回调启动新物品 scope 并向 B 追加 cull=false 顶点。分别在独立 typed 和外层 full token 中验证，最终 B draw 必须 cull=false，不能因 flushDepth 非零跳过真实追加。
18. `beginInternalLookup()` 只抑制第一次 source.buffer 查询；同一 token 内后续向 B 的真实取 buffer/追加仍登记，cull=false 合并生效。无查询的 lookup token 关闭后 marker 也必须清除，不能抑制下一次真实查询。
19. 无 GUI scope、无 GUI pending 的普通世界 builder 分别执行 typed/full flush。renderer 在 draw 中正式修改颜色、cull 与 scissor，flush 结束后这些合法变化必须保留，不能被 GUI 快照恢复；计数保持零。受管理 GUI 父 flush 下的内层恢复仍由第 9 项约束。

## 手动 AO 对比资源包

`resources/no-ao` 是 Minecraft 1.20.1（pack_format 15）测试包，只覆盖石头模型，保持原版 cube_all 和石头纹理并设置 `ambientocclusion: false`。把整个 `no-ao` 文件夹复制到测试实例的 `resourcepacks` 后启用；不要把外层 `resources` 当资源包。该文件操作由手动验证者执行，脚本不会修改游戏实例。

在全局 AO/平滑光照开启时，用石头搭出内角、贴墙方块和遮挡边缘。分别比较资源包关闭/开启的 Vulkan 地形画面，以及关闭相关 Vulkan 模型路由的原版参考客户端或 OpenGL 基线。启用资源包后石头不应再因模型 AO 被额外压暗；块面朝向造成的正常漫反射明暗仍可保留。另用 renderSingleBlock 预览路径检查相同模型，确认非地形路径也遵守关闭 AO 的契约。全局 AO 保持开启，避免通过关闭全局开关掩盖回归。

这项资源包比较需要真实客户端，不计入 Java 行为回归的通过项。

伪 source 只管理每个 RenderType 对应 builder 的 begin/vertex/end/discard，取 buffer 时调用生产 `GuiRenderScope.onBuffer`，提交时调用生产 `GuiRenderBatchState.beginFlush`，异常调用 token.failed()。依赖替身只提供 MC/GL/JOML 类型和语义状态存储；RenderStateValidation 替身会比较真实 Snapshot，并保留 boundary/trace 计数。

## 验证边界

这是生产状态类的无 GPU 行为回归，不是启动游戏测试。它不证明 Mixin 目标描述符、WrapMethod 应用顺序、RenderType.setupRenderState 或实际 Vulkan 画面正确；也不证明 OpenGL 后端 mixin gate 正确。真实游戏仍需按任务要求在 Vulkan 模式检查物品/实体/tooltip/异常探针，在 OpenGL 模式确认 gate 不介入。测试中的 RenderSystem setter 替身复现生产同步契约，但不编译 RenderSystemMixin 本身。
