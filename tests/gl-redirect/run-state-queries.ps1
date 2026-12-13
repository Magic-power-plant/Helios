param([string]$Javac='D:\java\jdk17\bin\javac.exe',[string]$Java='D:\java\jdk17\bin\java.exe',[string]$GradleUserHome='D:\document\dev\gradle\.gradle')
$ErrorActionPreference='Stop'
$repo=(Resolve-Path (Join-Path $PSScriptRoot '../..')).Path
$cache=Join-Path $GradleUserHome 'caches/modules-2/files-2.1/org.lwjgl'
$dependencies=@()
foreach($entry in @(@('lwjgl-opengl','lwjgl-opengl-3.3.1.jar'),@('lwjgl','lwjgl-3.3.1.jar'),@('lwjgl','lwjgl-3.3.1-natives-windows.jar'))) {
    $found=@(Get-ChildItem -LiteralPath (Join-Path $cache ($entry[0]+'/3.3.1')) -Recurse -File | Where-Object Name -eq $entry[1])
    if($found.Count -ne 1){throw "Expected one cached $($entry[1]); no downloads attempted"}
    $dependencies+=$found[0].FullName
}
$classes=Join-Path $repo ('build/state-query-tests/classes-'+[guid]::NewGuid().ToString('N'))
New-Item -ItemType Directory -Force $classes | Out-Null
$sources=@(Get-ChildItem -LiteralPath (Join-Path $PSScriptRoot 'state-query-stubs') -Recurse -File -Filter '*.java' | ForEach-Object FullName)
$sources+=@('src/main/java/net/vulkanmod/integration/opengl/GlCompatState.java',
    'src/main/java/net/vulkanmod/integration/opengl/GlSmallState.java',
    'src/main/java/net/vulkanmod/integration/opengl/GlVertexAttributeConstants.java',
    'src/main/java/net/vulkanmod/integration/opengl/GlCompatErrors.java','src/main/java/net/vulkanmod/integration/opengl/GlDrawStateVersion.java',
    'src/main/java/net/vulkanmod/integration/opengl/GlSamplerParameters.java',
    'src/main/java/net/vulkanmod/gl/GlSamplerObjects.java',
    'src/main/java/net/vulkanmod/gl/VkGlBuffer.java',
    'src/main/java/net/vulkanmod/gl/GlBufferLimits.java',
    'src/main/java/net/vulkanmod/gl/VkGlVertexArray.java',
    'src/main/java/net/vulkanmod/integration/opengl/GlCompatQueries.java',
    'src/main/java/net/vulkanmod/integration/opengl/GlQueryValues.java',
    'GLRedirectService/src/main/java/net/vulkanmod/integration/opengl/GlCapabilitySource.java',
    'GLRedirectService/src/main/java/net/vulkanmod/integration/opengl/GlCompatCapabilities.java',
    'src/main/java/net/vulkanmod/integration/opengl/GlCompatStrings.java',
    'tests/gl-redirect/StateQueryRegressionTest.java') | ForEach-Object {Join-Path $repo $_}
$classpath=$dependencies -join [IO.Path]::PathSeparator
& $Javac --release 17 -encoding UTF-8 -cp $classpath -d $classes @sources
if($LASTEXITCODE -ne 0){throw "Typed query compilation failed ($LASTEXITCODE)"}
& $Java -ea -Xverify:all -cp ($classes+[IO.Path]::PathSeparator+$classpath) test.glredirect.StateQueryRegressionTest
if($LASTEXITCODE -ne 0){throw "Typed query regression failed ($LASTEXITCODE)"}
Write-Host "PASS real typed queries; classes=$classes"
