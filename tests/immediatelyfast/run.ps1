param(
    [string]$Javac = 'D:\java\jdk17\bin\javac.exe',
    [string]$Java = 'D:\java\jdk17\bin\java.exe'
)
$ErrorActionPreference = 'Stop'
$repo = (Resolve-Path (Join-Path $PSScriptRoot '../..')).Path
$jar = Join-Path $repo 'libs/ImmediatelyFast-Forge-1.5.5+1.20.4.jar'
if (-not (Test-Path -LiteralPath $jar -PathType Leaf)) { throw "Missing local ImmediatelyFast jar: $jar" }
$classes = Join-Path $repo ('build/immediatelyfast-tests/classes-' + [guid]::NewGuid().ToString('N'))
New-Item -ItemType Directory -Force -Path $classes | Out-Null
$inputs = @(Get-ChildItem (Join-Path $PSScriptRoot 'stubs') -Recurse -File -Filter '*.java' | ForEach-Object FullName)
$inputs += Join-Path $repo 'src/main/java/net/vulkanmod/integration/OpenGlOnlyMixinGate.java'
$inputs += Join-Path $repo 'src/main/java/net/vulkanmod/integration/immediatelyfast/ImmediatelyFastApiBridge.java'
$inputs += Join-Path $repo 'GLRedirectService/src/main/java/net/vulkanmod/integration/launch/MixinCancellations.java'
$inputs += Join-Path $PSScriptRoot 'ImmediatelyFastRegressionTest.java'
& $Javac '--release' '17' '-encoding' 'UTF-8' '-cp' $jar '-d' $classes @inputs
if ($LASTEXITCODE -ne 0) { throw "ImmediatelyFast test compilation failed ($LASTEXITCODE)" }
& $Java '-ea' '-Xverify:all' '-cp' ($classes + [IO.Path]::PathSeparator + $jar) 'test.immediatelyfast.ImmediatelyFastRegressionTest' $repo $jar
if ($LASTEXITCODE -ne 0) { throw "ImmediatelyFast regression failed ($LASTEXITCODE)" }
Write-Host "PASS isolated output $classes"
