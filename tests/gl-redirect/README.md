# GL redirect isolated regressions

Offline regression suite for the GL call-site dispatcher, ModLauncher service core and shared compatibility semantics. It compiles real production classes against small boundary stubs; it does not start Minecraft, create a GL/Vulkan context or prove GPU visual correctness.

## Run

From the repository root on Windows with JDK 17 and the established Gradle cache:

```powershell
powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\tests\gl-redirect\run.ps1
```

Optional parameters select existing tools and cache locations:

```powershell
.\tests\gl-redirect\run.ps1 -Javac 'D:\java\jdk17\bin\javac.exe' -Java 'D:\java\jdk17\bin\java.exe' -GradleUserHome 'D:\document\dev\gradle\.gradle'
```

The runner never invokes Gradle or a package manager. Missing or ambiguous cached dependencies fail instead of triggering downloads. Compiled fixtures are written under `build/` and are not packaged.

## Coverage

- Real `GlCallsiteDispatch` and `GlRedirectLaunchState` dispatch, capability and failure-state behavior.
- Real service rules, all-or-nothing class rewriting, candidate scanning and mapping/exclusion validation.
- Buffer and std140 UBO semantics, vertex layouts and native draw packing.
- Texture object/state, sampler, framebuffer, clear/blit and image-transfer plans.
- Typed state queries, small pipeline state, frame completion and native callback ABI.
- Nested runners cover indexed scopes, GL synchronization and native draw integration.

The main runner invokes `run-small-pipeline-state.ps1`, `run-state-queries.ps1`, `tests/indexed-scope/run.ps1`, `tests/gl-sync/run.ps1` and `tests/gl-native-draw/run.ps1`. Shader compilation and provider integration are separate checks in `tests/gl-program` and `tests/gl-program-provider`.

## Inputs and limits

The suite reads the production mapping and exclusion tables from `GLRedirectService/src/service/resources/glredirect/` and compiles the corresponding production Java sources. Test stubs live only under `tests/` and are never included in the mod artifact.

A passing run proves the exercised JVM-level semantics and transformer boundaries only. Reachability in real mods, native function addresses, renderer/device behavior, pixel output, performance and in-game lifecycle still require separate validation.
