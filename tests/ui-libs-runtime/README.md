# Real SDM / LDLib Vulkan acceptance run

This is a real-library run, not the earlier synthetic GL fixture probe. The opt-in init adds only `tests/ui-libs-runtime/java` as sourceSet `uiLibsRuntime` to the development Helios mod. It does not modify main sources/output, package probe classes into a jar, or include `tests/gl-redirect/runtime/java`.

## Fixed offline runtime dependencies

- `libs/ldlib-forge-1.20.1-1.0.52.a.jar`
- `libs/sdm_ui_lib-forge-1.20.1-1.8.3.jar`
- Existing Architectury Forge 9.2.14 runtime jar at `D:/document/dev/gradle/.gradle/caches/modules-2/files-2.1/dev.architectury/architectury-forge/9.2.14/f48e657815d2e540d63bd162238631ed3c5633d3/architectury-forge-9.2.14.jar`

The two libs use the project's local `blank` flatDir coordinates. Architectury uses a restricted flatDir pointing at its existing hash directory and the synthetic `localcached:architectury-forge:9.2.14` coordinate, avoiding a missing POM lookup. All three go through ForgeGradle `fg.deobf`; original production jars are not stubbed or rewritten by the test. No transitive dependencies are fetched. The configuration is shared by probe compile and the root runtimeClasspath (which ForgeGradle uses to discover runtime artifacts). Default developmentMods, including MUI/Create-related compatibility combinations, are excluded for this run without editing installed files.

Dependency resolution and actual loading still require the Team Lead's offline compile/start verification. Missing artifacts must fail; do not download Gradle, remove offline mode, or move caches to C.

## Compile / launch (Team Lead only, after explicit authorization)

From the repository root in a dedicated process, after inspecting inherited JVM automation flags:

```powershell
$env:JAVA_HOME = 'D:\java\jdk17'
$env:Path = "$env:JAVA_HOME\bin;$env:Path"
$env:GRADLE_USER_HOME = 'D:\document\dev\gradle\.gradle'
.\gradlew.bat --offline --no-daemon `
  -I tests/ui-libs-runtime/probe.init.gradle `
  '-PwithCreate=false' `
  compileUiLibsRuntimeJava
```

Launch with the same arguments and replace the final task with `runClient`. Do not combine this init with the old coremod-active-probe init; this init rejects that sourceSet. LDLib targets come from the built-in `ldlib` profile in `coremods/vulkanmod_gl_redirect_profiles.json` (no build property); the init checks `--offline` instead of silently falling back to fake GL classes.

Working directory defaults to **`run/ui-libs-vulkan/client`**. To preserve a failed attempt and use a fresh instance, add `'-Dvulkanmod.uiLibsRuntime.runDir=run/ui-libs-vulkan/client-2'` to the same command; no old world is deleted. The canonical directory must be a dedicated child of `run/ui-libs-vulkan` (symlink escapes/original game directories are rejected). Its exact canonical absolute path is passed as `vulkanmod.uiLibsRuntime.gameDir` for the driver's real-path check. Vulkan is explicit; Modern UI bridge and devMode are false. `vulkanmod.uiLibsRuntime=true`; the old `vulkanmod.coremodActiveProbe=false`. Old auto-world/auto-screen/camera/capture-exit switches are disabled. Actual resolved/client/backend/bridge state comes only from the real production Mixin plugin, not launch-property fabrication.

## Real UI acceptance boundary

- Confirm loader evidence for the two exact library versions plus Architectury, and record actual loaded jar origins/hashes.
- SDM's original v2UIScreen/Button can be opened without a world. Its GL-coremod rewrite count is expected to be zero; test visible original controls and MC interoperation, not fake GL work.
- LDLib's original `TestSceneObject.createUI(IUIHolder.EMPTY, realPlayer)` / `ModularUIGuiContainer` requires a real player/level. The Java driver owns an explicitly isolated NEW temporary world in this instance. Never copy, link, open or modify an original save. Existing MinecraftMixin devMode/AutoWorld automation remains disabled.
- Configure the original returned SceneWidget with a nontransparent clearColor through its public API. Its original ImmediateWorldSceneRenderer.clearView then reaches the real `GL11.glScissor(IIII)V` callsite. Coremod must report that actual LDLib class transformed; real `glScissor` dispatch entered/delegatedReturned must grow while the original UI renders, with no rejection/fault deltas.
- Enabled/registered logs alone, an artificial fixture, a caller manually invoking RenderUtils, or a screenshot without dispatch evidence do not prove this acceptance.
- Observe original UI behavior plus crop/state restoration and keep the window open; do not automatically exit. Driver class: `net.vulkanmod.integration.opengl.UiLibrariesRuntime`. It writes nonterminal progress to `<gameDir>/ui-libs-runtime-progress.json` and terminal PASS/FAIL only to `<gameDir>/ui-libs-runtime.json`, with screenshots `<gameDir>/sdm-ui.png` and `<gameDir>/ldlib-ui.png`. LDLib scissor baseline is sampled after its first real Post-render frame so constructor/init calls cannot masquerade as sustained UI execution.

The audited profile contains 34 exact source signatures for the six original LDLib classes, including real shader-create handles, pointer source, true per-stage compilation, program link/use, uniforms, the two exact MC attach/delete aliases, depth/viewport and enable/disable/scissor. It does not blanket-rewrite the library. Custom program rendering consumes the original vertex buffers; original rounded backgrounds and gizmos are not removed.

The native stage compiler first tries original GLSL150 and records the explicit GLSL330 core version-floor retry required by the OpenGL SPIR-V frontend. That stage-validation SPIR-V is NOT used for Vulkan drawing: program link translates original declarations/default initializers into independent std140 metadata and compiles Vulkan SPIR-V. Complex unsupported grammar/stages fail instead of returning fake success. No global shader version or capability advertisement is raised.

The driver requires 300 rendered frames per real screen, both screenshots, shaderCompileSuccess >= 11, programLinkSuccess and vkDraws > 0, and a separate LDLib-stage depth read delta > 0 (not the preliminary GPU self-test reads). The preliminary actual GPU depth test clears and reads 0.25/0.75. This verifies real copying/decoding, not all picking directions. Out-of-image GL reads are undefined: they leave the destination unchanged, count outOfBounds, and do not increment completed GPU reads or manufacture depth values. They must not crash the screen on mouse movement.

Click behavior, all picker directions, resource reload and high-order compute/SSBO/indirect remain separate acceptance items. A terminal 300-frame record is a bounded smoke result; later crash logs must still be checked before claiming the client remains usable. SDM is a real MC-rendering interop screen, not a direct GL rewrite sample.
