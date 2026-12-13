param(
    [string]$Java='D:\java\jdk17\bin\java.exe',
    [string]$Javac='D:\java\jdk17\bin\javac.exe',
    [string]$GradleUserHome='D:\document\dev\gradle\.gradle'
)
$ErrorActionPreference='Stop'
$repo=(Resolve-Path (Join-Path $PSScriptRoot '../..')).Path
$cache=Join-Path $GradleUserHome 'caches/modules-2/files-2.1'
$dependencies=@()
function CachedJar([string]$coordinate,[string]$filename) {
    $directory=Join-Path $cache $coordinate
    $found=@(Get-ChildItem -LiteralPath $directory -Recurse -File -ErrorAction Stop | Where-Object Name -eq $filename)
    if($found.Count -ne 1){throw "Expected one cached $filename; found $($found.Count). No downloads attempted."}
    return $found[0].FullName
}
foreach($artifact in @('lwjgl','lwjgl-shaderc','lwjgl-opengl','lwjgl-vulkan')) {
    $dependencies+=CachedJar "org.lwjgl/$artifact/3.3.1" "$artifact-3.3.1.jar"
    if($artifact -in @('lwjgl','lwjgl-shaderc')) {
        $dependencies+=CachedJar "org.lwjgl/$artifact/3.3.1" "$artifact-3.3.1-natives-windows.jar"
    }
}
$dependencies+=CachedJar 'it.unimi.dsi/fastutil/8.5.9' 'fastutil-8.5.9.jar'
# No Gradle invocation, game, OpenGL context, Vulkan device, or network access.
$output=Join-Path $PSScriptRoot ('output/classes-'+[guid]::NewGuid().ToString('N'))
New-Item -ItemType Directory -Path $output -Force | Out-Null
$sources=@(Get-ChildItem -LiteralPath (Join-Path $PSScriptRoot 'stubs') -Recurse -File -Filter '*.java' | ForEach-Object FullName)
$sources+=@(Get-ChildItem -LiteralPath (Join-Path $repo 'src/main/java/net/vulkanmod/integration/opengl/shader') -File -Filter '*.java' | ForEach-Object FullName)
$sources+=@(
    'src/main/java/net/vulkanmod/vulkan/DrawRecorder.java',
    'src/main/java/net/vulkanmod/integration/opengl/GlProgramRuntime.java',
    'src/main/java/net/vulkanmod/integration/opengl/GlUniformFunctions.java',
    'src/main/java/net/vulkanmod/integration/opengl/GlShaderSources.java',
    'src/main/java/net/vulkanmod/integration/opengl/GlProgramLogs.java',
    'src/main/java/net/vulkanmod/integration/opengl/GlPrimitiveRestart.java',
    'src/main/java/net/vulkanmod/integration/opengl/GlVertexDraw.java',
    'src/main/java/net/vulkanmod/integration/opengl/GlVertexAttributeConstants.java',
    'src/main/java/net/vulkanmod/integration/opengl/GlCompatErrors.java','src/main/java/net/vulkanmod/integration/opengl/GlDrawStateVersion.java',
    'src/main/java/net/vulkanmod/gl/VkGlBuffer.java',
    'src/main/java/net/vulkanmod/gl/VkGlVertexArray.java',
    'src/main/java/net/vulkanmod/gl/GlBufferLimits.java',
    'src/main/java/net/vulkanmod/gl/GlObjectNames.java',
    'src/main/java/net/vulkanmod/vulkan/shader/VertexInputLayout.java'
) | ForEach-Object {Join-Path $repo $_}
$sources+=Join-Path $PSScriptRoot 'GlNativeDrawRuntimeTest.java'
$classpath=$dependencies -join [IO.Path]::PathSeparator
Write-Host 'Compile REAL GlProgramRuntime/GlVertexDraw/VAO/Buffer/shader store+compiler; stub Vulkan/MC boundaries only...'
& $Javac '--release' '17' '-encoding' 'UTF-8' '-cp' $classpath '-d' $output @sources
if($LASTEXITCODE -ne 0){throw "Native draw runtime compilation failed ($LASTEXITCODE)"}
& $Java '-ea' '-Xverify:all' '-cp' ($output+[IO.Path]::PathSeparator+$classpath) 'net.vulkanmod.integration.opengl.GlNativeDrawRuntimeTest'
if($LASTEXITCODE -ne 0){throw "Native draw runtime regression failed ($LASTEXITCODE)"}
Write-Host "PASS isolated native draw runtime; classes=$output"
