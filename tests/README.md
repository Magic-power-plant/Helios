# Helios 测试体系

测试分为三层，所有产物均不进入发布 JAR：

1. **JUnit 5**：纯 JVM、CPU 状态机、GLSL 解析、原生 shaderc/LWJGL 和隔离语义回归。
2. **Forge GameTest**：需要真实服务器、世界和 tick 顺序的测试。
3. **客户端探针**：需要真实客户端、GL/Vulkan 上下文、窗口、模组组合或截图的验收。

## 统一入口

```powershell
# 所有 JUnit 套件
./gradlew.bat --offline verifyJUnit

# Forge GameTest 服务器
./gradlew.bat --offline verifyGameTest

# 只编译客户端探针，不启动游戏
./gradlew.bat --offline verifyClientProbeSources

# 三层一起验证
./gradlew.bat --offline verifyTestSuite

# 校验主 JAR / fws 副 JAR 的拆分与包装
./gradlew.bat --offline releaseAll
```

`./gradlew.bat test` 也会运行全部 JUnit 套件。缺少本地模组样本时，相关 JUnit 用例通过假设跳过；客户端探针编译任务需要 `libs/` 下的样本 JAR。

## JUnit

- 配置：[gradle/junit-suites.gradle](../gradle/junit-suites.gradle)
- 每个套件使用独立编译目录和 classpath，避免 `tests/**/stubs` 中的同名替身互相污染。
- 每个测试类使用单独 JVM，保留原脚本的静态状态隔离语义。
- 原 `main(String[])` 保留为兼容入口；JUnit 的 `junitTest()` 是标准执行入口。
- 本地样本路径通过 `vulkanmod.test.*` 系统属性注入。

## GameTest

- 配置：[gradle/game-tests.gradle](../gradle/game-tests.gradle)
- 测试源：[src/gametest/java](../src/gametest/java)
- 测试资源：[src/gametest/resources](../src/gametest/resources)
- 使用独立测试 mod `vulkanmod_gametest`，不加载仅客户端的 Helios 主 mod。
- `verifyGameTest` 会检查日志，至少有一个 required GameTest 实际通过，避免“0 tests also passed”。

## 客户端探针

以下目录保留为真实客户端探针，并由独立 source set 编译：

- `tests/gl-entry`
- `tests/helios-baseline`
- `tests/render-baseline`
- `tests/embeddium-baseline`
- `tests/render-integrations`
- `tests/fancymenu-diagnostic`
- `tests/guideme-runtime`
- `tests/sdm-core-runtime`
- `tests/ui-libs-runtime`

现有 `probe.init.gradle` 继续负责具体运行参数、后端和游戏目录；source set 已在 [gradle/client-probes.gradle](../gradle/client-probes.gradle) 中统一注册。

`tests/render-baseline/scanner/BaselineScanner.java` 和 `tests/render-baseline/CompareLifecycle.java` 是客户端探针证据的离线扫描/图像对比工具，保留 CLI 入口，不作为 JUnit 用例重复执行。

`tests/helios-baseline` 是隔离的原版 + Helios 性能基线，可切换 Vulkan/OpenGL 后端；`tests/embeddium-baseline` 是独立的原版 + Embeddium 性能基线，不加载 Helios。两者使用相同场景和指标，执行方式分别见 [tests/helios-baseline/README.md](helios-baseline/README.md) 与 [tests/embeddium-baseline/README.md](embeddium-baseline/README.md)。

两套基线均支持 `-Jfr`，共用 [tests/jfr](jfr/README.md) 中的采样配置与离线分析器。Helios Vulkan 的渲染回归主线使用 `PerformanceProbe`；JFR 只作为独立的 JVM/Java 诊断运行，不与 PerformanceProbe 计时指标混用。2026-12-17 当前提交 `77c2a73` 的 Helios Vulkan 与 Embeddium JFR/GPU 对照报告见 [COMPARISON-2026-12-17-77c2a73.md](jfr/COMPARISON-2026-12-17-77c2a73.md)，2026-12-16 的 `2b3bc14` 报告见 [COMPARISON-2026-12-16-2b3bc14.md](jfr/COMPARISON-2026-12-16-2b3bc14.md)，`adc08af` 报告见 [COMPARISON-2026-12-16-adc08af.md](jfr/COMPARISON-2026-12-16-adc08af.md)，早期提交报告见 [COMPARISON-2026-12-16.md](jfr/COMPARISON-2026-12-16.md)，2026-12-15 的历史报告见 [COMPARISON-2026-12-15.md](jfr/COMPARISON-2026-12-15.md)。

两套基线还支持可选的 `-PresentMon` 外部呈现采集，共用 [tests/performance](performance/presentmon.ps1) 中的 PID/QPC 采集与裁窗逻辑。便携分析工具和 Windows DxgKrnl 跟踪脚本见 [tools/README.md](../tools/README.md)。
