# Offline GLSL converter regression

Run from the repository root:

```powershell
powershell.exe -NoProfile -ExecutionPolicy Bypass -File tests/glsl-converter/run.ps1
```

Uses only existing D-drive Gradle cache jars: fastutil 8.5.9, JOML 1.10.5, LWJGL 3.3.1 core/shaderc and Windows natives. Missing or ambiguous dependencies fail; the script never runs Gradle or downloads files. Java/Javac, GradleUserHome and FancyMenuJar are overridable parameters.

Production code compiled directly:

- GlslConverter, UniformParser, InputOutputParser, CodeParser, GlslComments.
- gpu.ShaderSources, including its public loadSource and recursive resource expansion.

Checks comment/token/line handling; fake uniforms and constants inside comments; stage and repeated-conversion isolation; malformed declarations and unterminated blocks; quoted import path preservation; once-per-load import expansion; relative/angle resource addressing and missing-resource diagnostics.

Compute checks call `processCompute`/`getCshConverted` and verify preserved `local_size`, compute-visible UBO uniforms, `sampler2D`/`sampler2DShadow` descriptor bindings, `image2D` storage-image classification, removal of graphics `in`/`out` declarations, and graphics MRT locations after converter reuse. Bare `image2D` declarations are emitted with the default `rgba8` storage-image format required by Vulkan SPIR-V. A writable `layout(std430) buffer` is preserved without adding `readonly`; its binding is supplied only in the test copy to model the GPU backend before native compilation. Both compute resource and writable-storage cases are compiled to real SPIR-V with shaderc.

Legacy fragment-coordinate checks call real `processLegacy` and `getFragCoordTransformName`. They verify default `process` (including its custom-sampler overload) remains opt-out, absent/commented/quoted/vertex-only builtins inject nothing, only fragment reads are rewritten, complete vec4 and `.x/.y/.z/.w/.zw/.xy/[0]` suffixes survive, source-name collisions across both stages are avoided, and converter reuse resets names/uniforms. Explicit `layout(origin_upper_left) in vec4 gl_FragCoord` (including a precision-qualified redeclaration) opts the whole stage out with no generated uniform; real shaderc compiles those preserved stages. `#if`, `#ifdef`, `#ifndef` and `#elif` conditions referencing the builtin, including continuation lines, remain byte-identical and inject nothing by themselves. Ordinary and continued function-like `#define` bodies still rewrite actual reads, with mixed conditional/macro shaderc compilation. Real shaderc also compiles the default fragment read, legacy stages, suffix reads and collision-safe stages. Text-only vertex-builtin/import cases intentionally are not passed to shaderc because the vertex builtin is not a valid GLSL vertex input and raw imports require source expansion.

The real local FancyMenu 3.9.12 jar supplies unchanged `assets/minecraft/shaders/core/fancymenu_gui_smooth_rect_local.vsh` and `.fsh` plus all requested includes. They are loaded using the real loadSource, converted using real `processLegacy`, checked for retained uniforms and the generated coordinate-transform field, then compiled with real native LWJGL shaderc to Vulkan SPIR-V for both stages. Default `process` is also retained as a fragment shaderc control. Expanded sources, both converted variants and SPIR-V are retained under `output/run-*/`.

## Deliberate limitations

Minecraft resource objects, ForgeHooksClient's import-path helper (a contract model for namespace selection and path normalization), pipeline descriptors, compute pipeline resources, texture slot lookup, and AlignedStruct/UBO creation are tiny test stubs. **This is not a GPU layout, std140 offset, actual MC resource-pack, Forge runtime, Vulkan pipeline, descriptor upload or visual rendering test.** Stub UBO construction assigns no offsets and validates no alignment. shaderc compilation checks the emitted GLSL and produces real SPIR-V, but creates no graphics device/context and executes no shader. ShaderInstanceM integration is compiled by the parent task, not this isolated entry.
