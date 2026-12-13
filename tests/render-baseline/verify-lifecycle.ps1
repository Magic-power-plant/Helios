param([Parameter(Mandatory)][string]$Root)
$ErrorActionPreference = 'Stop'
Set-StrictMode -Version Latest
$capture = Get-Content -Raw -LiteralPath "$Root/vulkan/capture.json" -Encoding UTF8 | ConvertFrom-Json
$log = Get-Content -Raw -LiteralPath "$Root/vulkan.log" -Encoding UTF8
if (!$capture.validation -or $log -notmatch 'VULKANMOD_VALIDATION_FINAL warnings=\d+ errors=0\b' -or
    $log -match 'Validation Error:|GL_COMPAT_ERROR|VULKANMOD_DRAW_REJECT' -or
    $log -notmatch 'FBOWorldSceneRenderer reason=processed') {
    throw 'Missing LDLib interception or failed Vulkan validation'
}
foreach ($call in $capture.glScissor, $capture.glGetInteger) {
    if ($call.entered -lt 1 -or $call.entered -ne $call.delegatedReturned -or
        $call.wrongThread -or $call.rendererNotReady -or $call.faults) { throw 'Failed GL dispatch' }
}
foreach ($pair in @(@($capture.beforeOffscreen, $capture.offscreen, $capture.returned),
                    @($capture.beforeReopen, $capture.reopened, $capture.final))) {
    $before, $open, $closed = $pair
    if ($open.composites -lt 10 -or $closed.overlays -lt 10 -or $closed.frame -le $open.frame -or
        $closed.images -gt $before -or $closed.images -gt $open.images - 2 -or $closed.buffers -ge $open.buffers) {
        throw 'Missing draws or preview resources did not retire'
    }
}
$pixels = & "$env:JAVA_HOME/bin/java.exe" --source 17 "$PSScriptRoot/CompareLifecycle.java" $Root
$pixels | Set-Content -LiteralPath "$Root/pixels.txt" -Encoding UTF8
$pixels
if ($LASTEXITCODE -ne 0) { throw 'Lifecycle pixel verification failed' }
