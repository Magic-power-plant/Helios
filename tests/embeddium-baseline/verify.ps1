param(
    [Parameter(Mandatory)][string]$Root,
    [int]$FrameLimit = 240,
    [int]$Frames = 720,
    [int]$RenderDistance = 6,
    [int]$Width = 960,
    [int]$Height = 540,
    [string]$GpuName = '',
    [switch]$SweepCamera,
    [switch]$ShowHud,
    [string]$Jfr = 'False',
    [switch]$GpuTiming
)
$ErrorActionPreference = 'Stop'
Set-StrictMode -Version Latest

$capture = Get-Content -Raw -Encoding UTF8 -LiteralPath (Join-Path $Root 'capture.json') | ConvertFrom-Json
if ($capture.backend -ne 'opengl') { throw "Unexpected backend: $($capture.backend)" }
if ($GpuName -and $capture.gpu -notlike "*$GpuName*") { throw "Unexpected GPU: $($capture.gpu)" }
if ($capture.mods.embeddium -ne '0.3.31+mc1.20.1') { throw "Unexpected Embeddium version: $($capture.mods.embeddium)" }
if ($capture.mods.'embeddium_baseline' -ne '1.0.0') { throw 'Baseline probe is not loaded' }
foreach ($forbidden in 'vulkanmod', 'ldlib', 'mixinsquared') {
    if ($capture.mods.PSObject.Properties.Name -contains $forbidden) { throw "Forbidden mod loaded: $forbidden" }
}
if ($capture.mods.mixinextras -ne '0.3.5') { throw "Unexpected MixinExtras version: $($capture.mods.mixinextras)" }
if ($capture.embeddiumMixins -match '(?im)^mixin\.[^=]+=false\s*$') { throw 'Embeddium renderer mixins are disabled' }
if (($capture.resolution -join 'x') -ne "${Width}x${Height}" -or $capture.distance -ne $RenderDistance -or
    $capture.sweepCamera -ne $SweepCamera.IsPresent -or $capture.showHud -ne $ShowHud.IsPresent -or
    $capture.simulationDistance -ne 5 -or $capture.fov -ne 70 -or $capture.frameLimit -ne $FrameLimit -or $capture.vsync) {
    throw 'Unexpected render settings'
}
if ($capture.worldTime -ne 6000 -or $capture.rain -ne 0 -or $capture.warmupFrames -ne 240 -or
    $capture.sampleCount -ne $Frames -or $capture.samples.Count -ne $Frames) {
    throw 'Unexpected scene or sample count'
}
for ($i = 0; $i -lt $capture.samples.Count; $i++) {
    $sample = $capture.samples[$i]
    if ($sample.index -ne $i -or $sample.intervalNs -le 0 -or $sample.renderThreadCpuNs -lt 0 -or
        $sample.allocatedBytes -lt 0) {
        throw "Invalid sample at index $i"
    }
}
if (!(Test-Path -LiteralPath (Join-Path $Root 'world.png'))) { throw 'Missing world screenshot' }
if ($Jfr -eq 'True') {
    $jfr = Join-Path $Root 'benchmark.jfr'
    if (!(Test-Path -LiteralPath $jfr) -or (Get-Item -LiteralPath $jfr).Length -le 0) { throw 'Missing JFR recording' }
    if ($null -eq $capture.jfr -or $capture.jfr.file -ne 'benchmark.jfr' -or
        $capture.jfr.sampleFrames -ne $Frames -or $capture.jfr.durationMs -le 0) {
        throw 'Invalid JFR metadata'
    }
    if ((Get-FileHash -LiteralPath $jfr -Algorithm SHA256).Hash -ne $capture.jfr.sha256) {
        throw 'JFR hash mismatch'
    }
}

if ($GpuTiming) {
    if ($null -eq $capture.gpuTiming -or $capture.gpuTiming.method -ne 'GL_TIME_ELAPSED' -or
        $capture.gpuTiming.sampleCount -ne $Frames -or $capture.gpuTiming.medianMs -le 0) {
        throw 'Invalid OpenGL GPU timer metadata'
    }
}

$verified = [ordered]@{
    backend = $capture.backend
    gpu = $capture.gpu
    driver = $capture.driver
    embeddium = $capture.mods.embeddium
    sampleCount = $capture.sampleCount
    summary = $capture.summary
    worldCamera = $capture.worldCamera
    worldTime = $capture.worldTime
    entities = $capture.entities
    mods = $capture.mods
    jfr = $(if ($Jfr -eq 'True') { $capture.jfr } else { $null })
    gpuTiming = $(if ($GpuTiming) { $capture.gpuTiming } else { $null })
}
$verified | ConvertTo-Json -Depth 8 | Set-Content -LiteralPath (Join-Path $Root 'verified.json') -Encoding UTF8
Write-Host "Verified Embeddium baseline: $Root"
