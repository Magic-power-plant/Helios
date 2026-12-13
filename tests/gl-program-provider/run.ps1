param(
 [string]$Javac='D:\java\jdk17\bin\javac.exe',
 [string]$Java='D:\java\jdk17\bin\java.exe',
 [string]$GradleUserHome='D:\document\dev\gradle\.gradle',
 [string]$LogDirectory='build/gl33-program-provider'
)
$ErrorActionPreference='Stop'
$repo=(Resolve-Path (Join-Path $PSScriptRoot '../..')).Path
$cache=Join-Path $GradleUserHome 'caches/modules-2/files-2.1'
$logdir=Join-Path $repo $LogDirectory
New-Item -ItemType Directory -Force $logdir | Out-Null
$classes=Join-Path $logdir ('abi-classes-'+[guid]::NewGuid().ToString('N'))
$loggerClasses=Join-Path $classes 'logger'
New-Item -ItemType Directory -Force $loggerClasses | Out-Null
function CachedJar([string]$coordinate,[string]$file){
 $found=@(Get-ChildItem (Join-Path $cache $coordinate) -Recurse -File -Filter $file)
 if($found.Count -ne 1){throw "Expected one cached $file; no downloads attempted"}
 return $found[0].FullName
}
$deps=@()
foreach($a in @('lwjgl','lwjgl-opengl','lwjgl-vulkan','lwjgl-shaderc')){
 $deps+=CachedJar "org.lwjgl/$a/3.3.1" "$a-3.3.1.jar"
 if($a -in @('lwjgl','lwjgl-shaderc')){$deps+=CachedJar "org.lwjgl/$a/3.3.1" "$a-3.3.1-natives-windows.jar"}
}
$deps+=CachedJar 'it.unimi.dsi/fastutil/8.5.9' 'fastutil-8.5.9.jar'
$deps+=CachedJar 'org.apache.logging.log4j/log4j-api/2.19.0' 'log4j-api-2.19.0.jar'
$production=Join-Path $repo 'build/classes/java/main'
if(!(Test-Path (Join-Path $production 'net/vulkanmod/integration/opengl/GlFunctionRegistry.class'))){throw 'Existing production classes required; runner never invokes Gradle'}
$dependencyCp=$deps -join ';'
# Compile only the external logger separately, so registry resolves its test logger field consistently.
$loggerSource=Join-Path $PSScriptRoot 'stubs/net/vulkanmod/Initializer.java'
& $Javac --release 17 -encoding UTF-8 -d $loggerClasses $loggerSource 2>&1 | Out-File (Join-Path $logdir 'abi-logger-compile.log') -Encoding UTF8
$loggerExit=$LASTEXITCODE
if($loggerExit -ne 0){@{logger=$loggerExit}|ConvertTo-Json|Set-Content (Join-Path $logdir 'abi-result.json');exit $loggerExit}
$registrySource=Join-Path $repo 'src/main/java/net/vulkanmod/integration/opengl/GlFunctionRegistry.java'
$registryCp="$loggerClasses;$production;$dependencyCp"
& $Javac --release 17 -encoding UTF-8 -cp $registryCp -d $classes $registrySource 2>&1 | Out-File (Join-Path $logdir 'abi-registry-compile.log') -Encoding UTF8
$registryExit=$LASTEXITCODE
if($registryExit -ne 0){@{logger=$loggerExit;registry=$registryExit}|ConvertTo-Json|Set-Content (Join-Path $logdir 'abi-result.json');exit $registryExit}
$nativeStubs=Join-Path $repo 'tests/gl-native-draw/stubs'
$excluded=@('Initializer.java','RenderSystem.java','VRenderSystem.java','GlCompatQueries.java')
$sources=@(Get-ChildItem $nativeStubs -Recurse -File -Filter '*.java' | Where-Object {$_.Name -notin $excluded} | ForEach-Object FullName)
$sources+=@(Get-ChildItem (Join-Path $PSScriptRoot 'stubs') -Recurse -File -Filter '*.java' | Where-Object Name -ne 'Initializer.java' | ForEach-Object FullName)
$sources+=@(Get-ChildItem (Join-Path $repo 'src/main/java/net/vulkanmod/integration/opengl/shader') -File -Filter '*.java' | ForEach-Object FullName)
$sources+=@(
 'src/main/java/net/vulkanmod/vulkan/DrawRecorder.java',
 'src/main/java/net/vulkanmod/integration/opengl/GlProgramRuntime.java',
 'src/main/java/net/vulkanmod/integration/opengl/GlUniformFunctions.java',
 'src/main/java/net/vulkanmod/integration/opengl/GlShaderSources.java',
 'src/main/java/net/vulkanmod/integration/opengl/GlProgramLogs.java',
 'src/main/java/net/vulkanmod/integration/opengl/GlCompatState.java',
 'src/main/java/net/vulkanmod/integration/opengl/GlCompatErrors.java','src/main/java/net/vulkanmod/integration/opengl/GlDrawStateVersion.java',
 'src/main/java/net/vulkanmod/integration/opengl/GlSmallState.java',
 'src/main/java/net/vulkanmod/integration/opengl/GlVertexAttributeConstants.java',
 'src/main/java/net/vulkanmod/integration/opengl/GlSamplerParameters.java',
 'src/main/java/net/vulkanmod/gl/GlSamplerObjects.java',
 'src/main/java/net/vulkanmod/gl/GlObjectNames.java',
 'src/main/java/net/vulkanmod/integration/opengl/GlNativeKind.java',
 'src/main/java/net/vulkanmod/integration/opengl/GlNativeCall.java',
 'src/main/java/net/vulkanmod/integration/opengl/GlNativeSignature.java',
 'src/main/java/net/vulkanmod/integration/opengl/GlNativeTrampolineManager.java',
 'src/main/java/net/vulkanmod/integration/opengl/GlProviderDiagnostics.java',
 'src/main/java/net/vulkanmod/integration/opengl/GlProviderCallContext.java',
 'src/main/java/net/vulkanmod/integration/opengl/GlProviderStrings.java',
 'src/main/java/net/vulkanmod/integration/opengl/GlFunctionContract.java',
 'src/main/java/net/vulkanmod/integration/opengl/GlFunctionHandler.java',
 'src/main/java/net/vulkanmod/integration/opengl/GlContractStatus.java',
 'src/main/java/net/vulkanmod/integration/opengl/GlThreadPolicy.java'
) | ForEach-Object {Join-Path $repo $_}
$sources+=Join-Path $PSScriptRoot 'ProgramProviderRegressionTest.java'
$compileCp="$classes;$loggerClasses;$production;$dependencyCp"
$sources | Set-Content (Join-Path $logdir 'abi-sources.txt') -Encoding UTF8
& $Javac --release 17 -encoding UTF-8 -cp $compileCp -d $classes @sources 2>&1 | Out-File (Join-Path $logdir 'abi-runtime-compile.log') -Encoding UTF8
$compileExit=$LASTEXITCODE
$runtimeCp="$classes;$loggerClasses;$production;$dependencyCp"
$runtimeCp | Set-Content (Join-Path $logdir 'abi-classpath.txt') -Encoding UTF8
$runExit=$null
if($compileExit -eq 0){
 & $Java -ea -Xverify:all -cp $runtimeCp net.vulkanmod.integration.opengl.ProgramProviderRegressionTest 2>&1 | Out-File (Join-Path $logdir 'abi-provider.log') -Encoding UTF8
 $runExit=$LASTEXITCODE
}
$summary=if($runExit -eq 0){Select-String -Path (Join-Path $logdir 'abi-provider.log') -Pattern 'assertions=(\d+) callbacks=(\d+) faults=(\d+)' | Select-Object -Last 1}else{$null}
$assertionCount=$null;$callbackCount=$null;$faultCount=$null
if($summary){$assertionCount=[int]$summary.Matches[0].Groups[1].Value;$callbackCount=[int]$summary.Matches[0].Groups[2].Value;$faultCount=[int]$summary.Matches[0].Groups[3].Value}
@{round='native-program-provider';logger=$loggerExit;registry=$registryExit;compile=$compileExit;provider=$runExit;assertions=$assertionCount;callbacks=$callbackCount;callbackFaults=$faultCount;classes=$classes;productionDependencies=$production;registryIsReal=$true;runtimeIsReal=$true}|ConvertTo-Json|Set-Content (Join-Path $logdir 'abi-result.json') -Encoding UTF8
Write-Output "LOGGER_EXIT=$loggerExit REGISTRY_EXIT=$registryExit RUNTIME_COMPILE_EXIT=$compileExit PROVIDER_EXIT=$runExit"
if($compileExit -ne 0){exit $compileExit};if($runExit -ne 0){exit $runExit}
