param(
 [string]$Java='D:\java\jdk17\bin\java.exe',
 [string]$Javac='D:\java\jdk17\bin\javac.exe',
 [string]$GradleUserHome='D:\document\dev\gradle\.gradle',
 [string]$FancyMenuJar=''
)
$ErrorActionPreference='Stop'
$repo=(Resolve-Path (Join-Path $PSScriptRoot '../..')).Path
$cache=Join-Path $GradleUserHome 'caches/modules-2/files-2.1'
function CachedJar([string]$coordinate,[string]$filename) {
 $found=@(Get-ChildItem -LiteralPath (Join-Path $cache $coordinate) -Recurse -File -ErrorAction Stop | Where-Object Name -eq $filename)
 if($found.Count -ne 1){throw "Expected exactly one cached $filename; found $($found.Count). No download attempted."}
 return $found[0].FullName
}
$dependencies=@()
foreach($artifact in @('lwjgl','lwjgl-shaderc')) {
 $dependencies+=CachedJar "org.lwjgl/$artifact/3.3.1" "$artifact-3.3.1.jar"
 $dependencies+=CachedJar "org.lwjgl/$artifact/3.3.1" "$artifact-3.3.1-natives-windows.jar"
}
$dependencies+=CachedJar 'it.unimi.dsi/fastutil/8.5.9' 'fastutil-8.5.9.jar'
$dependencies+=CachedJar 'org.joml/joml/1.10.5' 'joml-1.10.5.jar'
$dependencies+=CachedJar 'org.junit.jupiter/junit-jupiter-api/5.10.2' 'junit-jupiter-api-5.10.2.jar'
$dependencies+=CachedJar 'org.junit.platform/junit-platform-commons/1.10.2' 'junit-platform-commons-1.10.2.jar'
$dependencies+=CachedJar 'org.opentest4j/opentest4j/1.3.0' 'opentest4j-1.3.0.jar'
$dependencies+=CachedJar 'org.apiguardian/apiguardian-api/1.1.2' 'apiguardian-api-1.1.2.jar'
if(!$FancyMenuJar){$FancyMenuJar=Join-Path $repo 'libs/fancymenu_forge_3.9.12_MC_1.20.1-3.9.12.jar'}
if(!(Test-Path -LiteralPath $FancyMenuJar -PathType Leaf)){throw "Missing FancyMenu fixture: $FancyMenuJar"}
$output=Join-Path $PSScriptRoot ('output/run-'+[guid]::NewGuid().ToString('N'))
$classes=Join-Path $output 'classes'
New-Item -ItemType Directory -Force $classes | Out-Null
$sources=@(Get-ChildItem -LiteralPath (Join-Path $PSScriptRoot 'stubs') -Recurse -File -Filter '*.java' | ForEach-Object FullName)
$sources+=@('GlslConverter','UniformParser','InputOutputParser','CodeParser','GlslComments') | ForEach-Object {Join-Path $repo "src/main/java/net/vulkanmod/vulkan/shader/parser/$_.java"}
$sources+=Join-Path $repo 'src/main/java/net/vulkanmod/gpu/ShaderSources.java'
$sources+=Join-Path $PSScriptRoot 'GlslConverterRegressionTest.java'
$cp=$dependencies -join [IO.Path]::PathSeparator
Write-Host 'Compile REAL GLSL parser/source loader. Stub MC resource objects + GPU layout boundary; no Gradle/network/GPU context.'
& $Javac --release 17 -encoding UTF-8 -cp $cp -d $classes @sources
if($LASTEXITCODE -ne 0){throw "GLSL regression compilation failed ($LASTEXITCODE)"}
& $Java -ea -Xverify:all -cp ($classes+[IO.Path]::PathSeparator+$cp) test.glsl.GlslConverterRegressionTest $FancyMenuJar $output
if($LASTEXITCODE -ne 0){throw "GLSL regression failed ($LASTEXITCODE)"}
Write-Host "PASS evidence=$output"
