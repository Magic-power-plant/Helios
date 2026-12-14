param(
    [string]$Javac = 'javac',
    [string]$Java = 'java'
)
$ErrorActionPreference = 'Stop'
$repo = (Resolve-Path (Join-Path $PSScriptRoot '../..')).Path
$output = Join-Path $repo 'build/shader-apply-tests'
# A fresh per-run directory prevents obsolete fixture classes from hiding compile errors.
$classes = Join-Path $output ('classes-' + [guid]::NewGuid().ToString('N'))
New-Item -ItemType Directory -Force -Path $classes | Out-Null
$fixtures = @(Get-ChildItem -LiteralPath (Join-Path $PSScriptRoot 'stubs') -Recurse -File -Filter '*.java' | ForEach-Object FullName)
$production = @(
    'net/vulkanmod/vulkan/DrawRecorder.java',
    'net/vulkanmod/mixin/render/ShaderInstanceM.java',
    'net/vulkanmod/mixin/render/vertex/BufferUploaderM.java',
    'net/vulkanmod/gpu/VanillaShaders.java',
    'net/vulkanmod/vulkan/texture/VTextureSelector.java',
    'net/vulkanmod/interfaces/ArrayUniform.java',
    'net/vulkanmod/interfaces/ShaderMixed.java'
) | ForEach-Object { Join-Path $repo "src/main/java/$_" }
$tests = @(Join-Path $PSScriptRoot 'Trace.java') + @(Join-Path $PSScriptRoot 'ShaderApplyRegressionTest.java')
$compilerArgs = @('--release', '17', '-encoding', 'UTF-8', '-d', $classes) + $fixtures + $production + $tests
Write-Host 'Compiling real ShaderInstanceM, BufferUploaderM, VanillaShaders, VTextureSelector and ShaderMixed...'
& $Javac @compilerArgs
if ($LASTEXITCODE -ne 0) { throw "Shader apply regression compilation failed ($LASTEXITCODE)" }
Write-Host 'Running real apply/draw behavior regressions (no game, Gradle or native graphics context)...'
& $Java '-ea' '-cp' $classes 'test.shaderapply.ShaderApplyRegressionTest' | Tee-Object -Variable testOutput
$javaExit = $LASTEXITCODE
$resultLog = Join-Path $output 'results.log'
$testOutput | Set-Content -LiteralPath $resultLog -Encoding UTF8
if ($javaExit -ne 0) { throw "Shader apply regression execution failed ($javaExit); see $resultLog" }
Write-Host "Results saved to $resultLog"
