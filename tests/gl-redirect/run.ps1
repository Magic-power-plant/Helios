param(
    [string]$Javac = 'javac',
    [string]$Java = 'java',
    [string]$GradleUserHome = 'D:\document\dev\gradle\.gradle'
)
$ErrorActionPreference = 'Stop'
$repo = (Resolve-Path (Join-Path $PSScriptRoot '../..')).Path
# Offline discovery only: never invoke Gradle or a package manager to resolve a missing jar.
$cache = Join-Path $GradleUserHome 'caches/modules-2/files-2.1'
$dependencies = @()
foreach ($artifact in @('asm', 'asm-tree', 'asm-commons', 'asm-util', 'asm-analysis')) {
    $coordinate = Join-Path $cache "org.ow2.asm/$artifact/9.8"
    $matches = @(Get-ChildItem -LiteralPath $coordinate -Recurse -File -ErrorAction Stop | Where-Object Name -eq "$artifact-9.8.jar")
    if ($matches.Count -ne 1) { throw "Expected exactly one cached $artifact 9.8 runtime jar; found $($matches.Count). No downloads attempted." }
    $dependencies += $matches[0].FullName
}
$coordinate = Join-Path $cache 'org.lwjgl/lwjgl-opengl/3.3.1'
$matches = @(Get-ChildItem -LiteralPath $coordinate -Recurse -File -ErrorAction Stop | Where-Object Name -eq 'lwjgl-opengl-3.3.1.jar')
if ($matches.Count -ne 1) { throw "Expected exactly one cached lwjgl-opengl 3.3.1 jar; found $($matches.Count). No downloads attempted." }
# Read as data only (capability honesty guard); never put on the classpath, the GL stubs stand in for it.
$lwjglOpengl = $matches[0].FullName
$production = Join-Path $repo 'src/main/java/net/vulkanmod/integration/opengl/GlCallsiteDispatch.java'
$capabilitySource = Join-Path $repo 'src/main/java/net/vulkanmod/integration/opengl/GlCapabilitySource.java'
$capabilities = Join-Path $repo 'src/main/java/net/vulkanmod/integration/opengl/GlCompatCapabilities.java'
$mapping = Join-Path $repo 'src/service/resources/glredirect/vulkanmod_gl_redirect_mappings.json'
$exclusions = Join-Path $repo 'src/service/resources/glredirect/vulkanmod_gl_redirect_exclusions.json'
# Launcher-independent service core only; the ModLauncher/FML-facing classes are compiled by Gradle.
$serviceCore = @('MiniJson', 'GlRedirectRules', 'GlCallRewriter', 'GlCandidateScanner', 'GlSourceCoverage') | ForEach-Object {
    Join-Path $repo "src/service/java/net/vulkanmod/glredirect/$_.java"
}
foreach ($required in (@($production, $capabilitySource, $capabilities, $mapping, $exclusions) + $serviceCore)) {
    if (!(Test-Path -LiteralPath $required -PathType Leaf)) { throw "Missing production input: $required" }
}
$output = Join-Path $repo 'build/gl-redirect-tests'
$classes = Join-Path $output ('classes-' + [guid]::NewGuid().ToString('N'))
New-Item -ItemType Directory -Path $classes -Force | Out-Null
$fixtures = @(Get-ChildItem -LiteralPath (Join-Path $PSScriptRoot 'stubs') -Recurse -File -Filter '*.java' | ForEach-Object FullName)
$tests = @('DispatchRegressionTest.java', 'ServiceRegressionTest.java') | ForEach-Object { Join-Path $PSScriptRoot $_ }
$compileClasspath = $dependencies -join [IO.Path]::PathSeparator
Write-Host 'Compiling isolated tests and REAL GlCallsiteDispatch with cached ASM 9.8...'
& $Javac '--release' '17' '-encoding' 'UTF-8' '-cp' $compileClasspath '-d' $classes @fixtures $production $capabilitySource $capabilities @serviceCore @tests
if ($LASTEXITCODE -ne 0) { throw "GL redirect regression compilation failed ($LASTEXITCODE)" }
$runtimeClasspath = (@($classes) + $dependencies) -join [IO.Path]::PathSeparator
Write-Host 'Executing real dispatch snapshot-delta regressions without Forge, native GL or a game...'
& $Java '-ea' '-Xverify:all' '-cp' $runtimeClasspath 'net.vulkanmod.integration.opengl.DispatchRegressionTest'
$dispatchExit = $LASTEXITCODE
Write-Host 'Executing ModLauncher service core regressions (rules, all-or-nothing rewriter, scanner)...'
& $Java '-ea' '-Xverify:all' '-cp' $runtimeClasspath 'net.vulkanmod.glredirect.ServiceRegressionTest' $mapping $exclusions $lwjglOpengl
$serviceExit = $LASTEXITCODE
Write-Host "Isolated classes retained at $classes"
if ($dispatchExit -ne 0 -or $serviceExit -ne 0) { throw "Regression failure: real dispatch=$dispatchExit, service=$serviceExit" }
# Separate compilation unit: real CPU stores and real UBO.update, never the dispatch service stubs above.
# Only cached LWJGL memory utilities/natives are used; no GL function, context, renderer or game is initialized.
$bufferDependencies = @($lwjglOpengl)
foreach ($filename in @('lwjgl-3.3.1.jar', 'lwjgl-3.3.1-natives-windows.jar')) {
    $coordinate = Join-Path $cache 'org.lwjgl/lwjgl/3.3.1'
    $matches = @(Get-ChildItem -LiteralPath $coordinate -Recurse -File -ErrorAction Stop | Where-Object Name -eq $filename)
    if ($matches.Count -ne 1) { throw "Expected exactly one cached $filename; found $($matches.Count). No downloads attempted." }
    $bufferDependencies += $matches[0].FullName
}
$coordinate = Join-Path $cache 'org.lwjgl/lwjgl-vulkan/3.3.1'
$matches = @(Get-ChildItem -LiteralPath $coordinate -Recurse -File | Where-Object Name -eq 'lwjgl-vulkan-3.3.1.jar')
if ($matches.Count -ne 1) { throw 'Expected one cached lwjgl-vulkan jar; no downloads attempted.' }
$bufferDependencies += $matches[0].FullName
$bufferClasses = Join-Path $output ('buffer-classes-' + [guid]::NewGuid().ToString('N'))
New-Item -ItemType Directory -Path $bufferClasses -Force | Out-Null
$bufferSources = @(Get-ChildItem -LiteralPath (Join-Path $PSScriptRoot 'buffer-stubs') -Recurse -File -Filter '*.java' | ForEach-Object FullName)
$bufferSources += @('src/main/java/net/vulkanmod/gl/VkGlBuffer.java',
    'src/main/java/net/vulkanmod/gl/GlBufferLimits.java',
    'src/main/java/net/vulkanmod/gl/GlSamplerObjects.java',
    'src/main/java/net/vulkanmod/integration/opengl/GlSamplerParameters.java',
    'src/main/java/net/vulkanmod/integration/opengl/GlCompatState.java',
    'src/main/java/net/vulkanmod/integration/opengl/GlVertexAttributeConstants.java',
    'src/main/java/net/vulkanmod/integration/opengl/GlSmallState.java',
    'src/main/java/net/vulkanmod/integration/opengl/GlVertexAttributeFunctions.java',
    'tests/gl-redirect/VertexAttributeHelperRegressionTest.java',
    'src/main/java/net/vulkanmod/integration/opengl/GlSmallStateDescription.java',
    'tests/gl-redirect/SmallStateRegressionTest.java',
    'tests/gl-redirect/TextureStateRegressionTest.java',
    'tests/gl-redirect/IndexedColorStateRegressionTest.java',
    'src/main/java/net/vulkanmod/integration/opengl/GlFramebufferPlan.java',
    'src/main/java/net/vulkanmod/integration/opengl/GlClearPlan.java',
    'src/main/java/net/vulkanmod/integration/opengl/GlBlitPlan.java',
    'src/main/java/net/vulkanmod/vulkan/texture/ImageBlitPlan.java',
    'tests/gl-redirect/FramebufferPlanRegressionTest.java',
    'tests/gl-redirect/ImageBlitRegressionTest.java',
    'src/main/java/net/vulkanmod/gl/GlTextureObjectState.java',
    'tests/gl-redirect/TextureObjectSemanticRegressionTest.java',
    'src/main/java/net/vulkanmod/vulkan/texture/ImageSubresourcePlan.java',
    'src/main/java/net/vulkanmod/vulkan/texture/ImageTransferPlan.java',
    'src/main/java/net/vulkanmod/vulkan/texture/GlCompressedFormats.java',
    'tests/gl-redirect/ImageTransferRegressionTest.java',
    'src/main/java/net/vulkanmod/integration/opengl/GlSamplerDescription.java',
    'src/main/java/net/vulkanmod/integration/opengl/GlSamplerFunctions.java',
    'tests/gl-redirect/SamplerPointerRegressionTest.java',
    'tests/gl-redirect/SamplerDescriptorRegressionTest.java',
    'tests/gl-redirect/SamplerSemanticRegressionTest.java',
    'src/main/java/net/vulkanmod/gl/VkGlVertexArray.java',
    'src/main/java/net/vulkanmod/integration/opengl/GlVertexDraw.java',
    'src/main/java/net/vulkanmod/integration/opengl/GlPrimitiveRestart.java',
    'src/main/java/net/vulkanmod/vulkan/shader/VertexInputLayout.java',
    'tests/gl-redirect/VertexSemanticRegressionTest.java',
    'src/main/java/net/vulkanmod/integration/opengl/GlCompatErrors.java','src/main/java/net/vulkanmod/integration/opengl/GlDrawStateVersion.java',
    'src/main/java/net/vulkanmod/integration/opengl/GlCapabilitySource.java',
    'src/main/java/net/vulkanmod/integration/opengl/GlCompatCapabilities.java',
    'src/main/java/net/vulkanmod/integration/opengl/GlCompatStrings.java',
    'src/main/java/net/vulkanmod/integration/opengl/GlBufferUniformBlock.java',
    'src/main/java/net/vulkanmod/integration/opengl/shader/GlUniformBlocks.java',
    'tests/gl-redirect/UniformBlockLayoutRegressionTest.java',
    'tests/gl-redirect/BufferSemanticRegressionTest.java') | ForEach-Object { Join-Path $repo $_ }
$bufferClasspath = $bufferDependencies -join [IO.Path]::PathSeparator
Write-Host 'Compiling REAL CPU buffer and UBO upload semantics with cached LWJGL memory utilities...'
& $Javac '--release' '17' '-encoding' 'UTF-8' '-cp' $bufferClasspath '-d' $bufferClasses @bufferSources
if ($LASTEXITCODE -ne 0) { throw "Buffer semantic regression compilation failed ($LASTEXITCODE)" }
& $Java '-ea' '-Xverify:all' '-cp' ($bufferClasses + [IO.Path]::PathSeparator + $bufferClasspath) 'test.glredirect.BufferSemanticRegressionTest'
if ($LASTEXITCODE -ne 0) { throw "Buffer semantic regression execution failed ($LASTEXITCODE)" }
Write-Host "Real buffer classes retained at $bufferClasses"
& $Java '-ea' '-Xverify:all' '-cp' ($bufferClasses + [IO.Path]::PathSeparator + $bufferClasspath) 'test.glredirect.TextureStateRegressionTest'
if ($LASTEXITCODE -ne 0) { throw "Texture context state regression failed ($LASTEXITCODE)" }
& $Java '-ea' '-Xverify:all' '-cp' ($bufferClasses + [IO.Path]::PathSeparator + $bufferClasspath) 'test.glredirect.TextureObjectSemanticRegressionTest'
if ($LASTEXITCODE -ne 0) { throw "Texture object state regression failed ($LASTEXITCODE)" }
& $Java '-ea' '-Xverify:all' '-cp' ($bufferClasses + [IO.Path]::PathSeparator + $bufferClasspath) 'test.glredirect.IndexedColorStateRegressionTest'
if ($LASTEXITCODE -ne 0) { throw "Indexed blend/color state regression failed ($LASTEXITCODE)" }
& $Java '-ea' '-Xverify:all' '-cp' ($bufferClasses + [IO.Path]::PathSeparator + $bufferClasspath) 'test.glredirect.FramebufferPlanRegressionTest'
if ($LASTEXITCODE -ne 0) { throw "Framebuffer plan regression failed ($LASTEXITCODE)" }
& $Java '-ea' '-Xverify:all' '-cp' ($bufferClasses + [IO.Path]::PathSeparator + $bufferClasspath) 'test.glredirect.ImageBlitRegressionTest'
if ($LASTEXITCODE -ne 0) { throw "Image blit/resolve regression failed ($LASTEXITCODE)" }
& $Java '-ea' '-Xverify:all' '-cp' ($bufferClasses + [IO.Path]::PathSeparator + $bufferClasspath) 'test.glredirect.ImageTransferRegressionTest'
if ($LASTEXITCODE -ne 0) { throw "Image subresource transfer regression failed ($LASTEXITCODE)" }
& $Java '-ea' '-Xverify:all' '-cp' ($bufferClasses + [IO.Path]::PathSeparator + $bufferClasspath) 'test.glredirect.SamplerSemanticRegressionTest'
if ($LASTEXITCODE -ne 0) { throw "Sampler semantic regression failed ($LASTEXITCODE)" }
& $Java '-ea' '-Xverify:all' '-cp' ($bufferClasses + [IO.Path]::PathSeparator + $bufferClasspath) 'test.glredirect.SamplerPointerRegressionTest'
if ($LASTEXITCODE -ne 0) { throw "Sampler pointer regression failed ($LASTEXITCODE)" }
& $Java '-ea' '-Xverify:all' '-cp' ($bufferClasses + [IO.Path]::PathSeparator + $bufferClasspath) 'test.glredirect.SamplerDescriptorRegressionTest'
if ($LASTEXITCODE -ne 0) { throw "Sampler descriptor regression failed ($LASTEXITCODE)" }
& $Java '-ea' '-Xverify:all' '-cp' $bufferClasses 'net.vulkanmod.integration.opengl.shader.UniformBlockLayoutRegressionTest'
if ($LASTEXITCODE -ne 0) { throw "Uniform block layout regression failed ($LASTEXITCODE)" }
& $Java '-ea' '-Xverify:all' '-cp' ($bufferClasses + [IO.Path]::PathSeparator + $bufferClasspath) 'test.glredirect.VertexSemanticRegressionTest'
if ($LASTEXITCODE -ne 0) { throw "Vertex semantic regression failed ($LASTEXITCODE)" }
& $Java '-ea' '-Xverify:all' '-cp' ($bufferClasses + [IO.Path]::PathSeparator + $bufferClasspath) 'test.glredirect.VertexAttributeHelperRegressionTest'
if ($LASTEXITCODE -ne 0) { throw "Vertex attribute helper regression failed ($LASTEXITCODE)" }
& $Java '-ea' '-Xverify:all' '-cp' ($bufferClasses + [IO.Path]::PathSeparator + $bufferClasspath) 'test.glredirect.SmallStateRegressionTest'
if ($LASTEXITCODE -ne 0) { throw "Small state description regression failed ($LASTEXITCODE)" }
# Separate environment stubs: compile REAL selector/descriptor/bridge, not a copied binding model.
$samplerBindingClasses = Join-Path $output ('sampler-binding-classes-' + [guid]::NewGuid().ToString('N'))
New-Item -ItemType Directory -Path $samplerBindingClasses -Force | Out-Null
$samplerBindingSources = @(Get-ChildItem -LiteralPath (Join-Path $PSScriptRoot 'sampler-binding-stubs') -Recurse -File -Filter '*.java' | ForEach-Object FullName)
$samplerBindingSources += @('src/main/java/net/vulkanmod/integration/opengl/GlCompatErrors.java','src/main/java/net/vulkanmod/integration/opengl/GlDrawStateVersion.java',
    'src/main/java/net/vulkanmod/integration/opengl/shader/GlSamplerType.java',
    'src/main/java/net/vulkanmod/integration/opengl/shader/GlSamplerReflection.java',
    'tests/gl-redirect/SamplerTargetRegressionTest.java',
    'src/main/java/net/vulkanmod/integration/opengl/GlSamplerParameters.java',
    'src/main/java/net/vulkanmod/integration/opengl/GlSamplerDescription.java',
    'src/main/java/net/vulkanmod/integration/opengl/GlSamplerBindings.java',
    'src/main/java/net/vulkanmod/gl/GlSamplerObjects.java',
    'src/main/java/net/vulkanmod/vulkan/texture/VTextureSelector.java',
    'src/main/java/net/vulkanmod/vulkan/shader/descriptor/Descriptor.java',
    'src/main/java/net/vulkanmod/vulkan/shader/descriptor/ImageDescriptor.java',
    'src/main/java/net/vulkanmod/vulkan/DescriptorDrawGate.java',
    'tests/gl-redirect/SamplerBindingRegressionTest.java',
    'tests/gl-redirect/DescriptorDrawGateRegressionTest.java') | ForEach-Object { Join-Path $repo $_ }
& $Javac '--release' '17' '-encoding' 'UTF-8' '-cp' $bufferClasspath '-d' $samplerBindingClasses @samplerBindingSources
if ($LASTEXITCODE -ne 0) { throw "Sampler binding regression compilation failed ($LASTEXITCODE)" }
$samplerBindingClasspath = $samplerBindingClasses + [IO.Path]::PathSeparator + $bufferClasspath
& $Java '-ea' '-Xverify:all' '-cp' $samplerBindingClasspath 'test.glredirect.SamplerBindingRegressionTest'
if ($LASTEXITCODE -ne 0) { throw "Sampler binding regression failed ($LASTEXITCODE)" }
& $Java '-ea' '-Xverify:all' '-cp' $samplerBindingClasspath 'test.glredirect.SamplerTargetRegressionTest'
if ($LASTEXITCODE -ne 0) { throw "Sampler target compatibility regression failed ($LASTEXITCODE)" }
& $Java '-ea' '-Xverify:all' '-cp' $samplerBindingClasspath 'test.glredirect.DescriptorDrawGateRegressionTest' $repo
if ($LASTEXITCODE -ne 0) { throw "Descriptor draw gate regression failed ($LASTEXITCODE)" }
# Real texture object/runtime, with GPU/MC transfer boundaries recorded by separate spies.
$fastutilMatches = @(Get-ChildItem -LiteralPath (Join-Path $cache 'it.unimi.dsi/fastutil/8.5.9') -Recurse -File -Filter 'fastutil-8.5.9.jar')
if ($fastutilMatches.Count -ne 1) { throw 'Expected exactly one cached fastutil 8.5.9 runtime jar; no download attempted.' }
$textureClasspath = $bufferClasspath + [IO.Path]::PathSeparator + $fastutilMatches[0].FullName
$textureClasses = Join-Path $output ('texture-classes-' + [guid]::NewGuid().ToString('N'))
New-Item -ItemType Directory -Path $textureClasses -Force | Out-Null
$textureSources = @(Get-ChildItem -LiteralPath (Join-Path $PSScriptRoot 'texture-stubs') -Recurse -File -Filter '*.java' | ForEach-Object FullName)
$textureSources += @('src/main/java/net/vulkanmod/gl/VkGlTexture.java',
    'src/main/java/net/vulkanmod/gl/HalfFloat.java',
    'src/main/java/net/vulkanmod/integration/opengl/GlFramebufferPlan.java',
    'src/main/java/net/vulkanmod/integration/opengl/GlClearPlan.java',
    'src/main/java/net/vulkanmod/integration/opengl/GlBlitPlan.java',
    'src/main/java/net/vulkanmod/gl/GlTextureObjectState.java',
    'src/main/java/net/vulkanmod/gl/GlSamplerObjects.java',
    'src/main/java/net/vulkanmod/integration/opengl/GlSamplerParameters.java',
    'src/main/java/net/vulkanmod/integration/opengl/GlCompatState.java',
    'src/main/java/net/vulkanmod/integration/opengl/GlVertexAttributeConstants.java',
    'src/main/java/net/vulkanmod/integration/opengl/GlSmallState.java',
    'src/main/java/net/vulkanmod/integration/opengl/GlCompatErrors.java','src/main/java/net/vulkanmod/integration/opengl/GlDrawStateVersion.java',
    'src/main/java/net/vulkanmod/integration/opengl/GlTextureFunctions.java',
    'src/main/java/net/vulkanmod/vulkan/texture/GlCompressedFormats.java',
    'tests/gl-redirect/TextureRuntimeSemanticRegressionTest.java',
    'tests/gl-redirect/TextureWrapperRegressionTest.java') | ForEach-Object { Join-Path $repo $_ }
& $Javac '--release' '17' '-encoding' 'UTF-8' '-cp' $textureClasspath '-d' $textureClasses @textureSources
if ($LASTEXITCODE -ne 0) { throw "Texture runtime regression compilation failed ($LASTEXITCODE)" }
& $Java '-ea' '-Xverify:all' '-cp' ($textureClasses + [IO.Path]::PathSeparator + $textureClasspath) 'test.glredirect.TextureRuntimeSemanticRegressionTest'
if ($LASTEXITCODE -ne 0) { throw "Texture runtime regression failed ($LASTEXITCODE)" }
& $Java '-ea' '-Xverify:all' '-cp' ($textureClasses + [IO.Path]::PathSeparator + $textureClasspath) 'test.glredirect.TextureWrapperRegressionTest'
if ($LASTEXITCODE -ne 0) { throw "Texture wrapper regression failed ($LASTEXITCODE)" }
# Real FBO/RBO stores and shared plans; no copied object semantics in GPU boundary stubs.
$fboClasses = Join-Path $output ('fbo-classes-' + [guid]::NewGuid().ToString('N'))
New-Item -ItemType Directory -Path $fboClasses -Force | Out-Null
$fboSources = @(Get-ChildItem -LiteralPath (Join-Path $PSScriptRoot 'fbo-stubs') -Recurse -File -Filter '*.java' | ForEach-Object FullName)
$fboSources += @(Get-ChildItem -LiteralPath (Join-Path $PSScriptRoot 'framebuffer-helper-stubs') -Recurse -File -Filter '*.java' | ForEach-Object FullName)
$fboSources += @('src/main/java/net/vulkanmod/gl/VkGlFramebuffer.java',
    'src/main/java/net/vulkanmod/integration/opengl/GlSamplerBindings.java',
    'src/main/java/net/vulkanmod/integration/opengl/shader/GlSamplerType.java',
    'src/main/java/net/vulkanmod/integration/opengl/shader/GlSamplerReflection.java',
    'src/main/java/net/vulkanmod/gl/VkGlRenderbuffer.java',
    'src/main/java/net/vulkanmod/gl/GlTextureObjectState.java',
    'src/main/java/net/vulkanmod/gl/GlSamplerObjects.java',
    'src/main/java/net/vulkanmod/integration/opengl/GlSamplerParameters.java',
    'src/main/java/net/vulkanmod/integration/opengl/GlCompatState.java',
    'src/main/java/net/vulkanmod/integration/opengl/GlVertexAttributeConstants.java',
    'src/main/java/net/vulkanmod/integration/opengl/GlSmallState.java',
    'src/main/java/net/vulkanmod/integration/opengl/GlCompatErrors.java','src/main/java/net/vulkanmod/integration/opengl/GlDrawStateVersion.java',
    'src/main/java/net/vulkanmod/integration/opengl/GlAttachmentLifetime.java',
    'src/main/java/net/vulkanmod/integration/opengl/GlFramebufferPlan.java',
    'src/main/java/net/vulkanmod/integration/opengl/GlClearPlan.java',
    'src/main/java/net/vulkanmod/integration/opengl/GlBlitPlan.java',
    'src/main/java/net/vulkanmod/integration/opengl/GlFramebufferFunctions.java',
    'tests/gl-redirect/FramebufferObjectRuntimeRegressionTest.java',
    'tests/gl-redirect/FramebufferHelperRegressionTest.java') | ForEach-Object { Join-Path $repo $_ }
& $Javac '--release' '17' '-encoding' 'UTF-8' '-cp' $textureClasspath '-d' $fboClasses @fboSources
if ($LASTEXITCODE -ne 0) { throw "Framebuffer runtime regression compilation failed ($LASTEXITCODE)" }
$fboClasspath = $fboClasses + [IO.Path]::PathSeparator + $textureClasspath
& $Java '-ea' '-Xverify:all' '-cp' $fboClasspath 'test.glredirect.FramebufferObjectRuntimeRegressionTest'
if ($LASTEXITCODE -ne 0) { throw "Framebuffer object regression failed ($LASTEXITCODE)" }
& $Java '-ea' '-Xverify:all' '-cp' $fboClasspath 'test.glredirect.FramebufferHelperRegressionTest'
if ($LASTEXITCODE -ne 0) { throw "Framebuffer helper regression failed ($LASTEXITCODE)" }
# Real completion protocol; no native/device dependency on this separate classpath.
$frameSyncClasses = Join-Path $output ('frame-sync-classes-' + [guid]::NewGuid().ToString('N'))
New-Item -ItemType Directory -Path $frameSyncClasses -Force | Out-Null
$frameSyncSources = @(Get-ChildItem -LiteralPath (Join-Path $PSScriptRoot 'frame-sync-stubs') -Recurse -File -Filter '*.java' | ForEach-Object FullName)
$frameSyncSources += @('src/main/java/net/vulkanmod/integration/opengl/GlFrameSync.java',
    'tests/gl-redirect/FrameSyncRegressionTest.java') | ForEach-Object { Join-Path $repo $_ }
& $Javac '--release' '17' '-encoding' 'UTF-8' '-d' $frameSyncClasses @frameSyncSources
if ($LASTEXITCODE -ne 0) { throw "Frame completion regression compilation failed ($LASTEXITCODE)" }
& $Java '-ea' '-Xverify:all' '-cp' $frameSyncClasses 'test.glredirect.FrameSyncRegressionTest'
if ($LASTEXITCODE -ne 0) { throw "Frame completion regression failed ($LASTEXITCODE)" }
& (Join-Path $repo 'tests/gl-redirect/run-small-pipeline-state.ps1') -Javac $Javac -Java $Java -GradleUserHome $GradleUserHome
& (Join-Path $repo 'tests/gl-redirect/run-state-queries.ps1') -Javac $Javac -Java $Java -GradleUserHome $GradleUserHome
& (Join-Path $repo 'tests/indexed-scope/run.ps1') -Javac $Javac -Java $Java -GradleUserHome $GradleUserHome
& (Join-Path $repo 'tests/gl-sync/run.ps1') -Javac $Javac -Java $Java -GradleUserHome $GradleUserHome
& (Join-Path $repo 'tests/gl-native-draw/run.ps1') -Javac $Javac -Java $Java -GradleUserHome $GradleUserHome
Write-Host 'PASS all GL redirect, buffer/UBO, vertex and sync semantic regressions'
