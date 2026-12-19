param(
    [Parameter(Mandatory)][string]$Root,
    [Parameter(Mandatory)][ValidateSet('vulkan', 'opengl')][string]$Backend,
    [Parameter(Mandatory)][int]$FrameLimit,
    [int]$Frames = 720,
    [string]$Jfr = 'False',
    [int]$RenderDistance = 6,
    [int]$Width = 960,
    [int]$Height = 540,
    [string]$GpuName = '',
    [string]$Scene = ''
)
$ErrorActionPreference = 'Stop'
Set-StrictMode -Version Latest

$capture = Get-Content -Raw -Encoding UTF8 -LiteralPath (Join-Path $Root 'capture.json') | ConvertFrom-Json
if ($capture.backend -ne $Backend) { throw "Unexpected backend: $($capture.backend)" }
if ($GpuName -and $capture.gpu -notlike "*$GpuName*") { throw "Unexpected GPU: $($capture.gpu)" }
if ($capture.mods.vulkanmod -ne '0.8-alpha') { throw "Unexpected Helios version: $($capture.mods.vulkanmod)" }
foreach ($forbidden in 'embeddium', 'ldlib') {
    if ($capture.mods.PSObject.Properties.Name -contains $forbidden) { throw "Forbidden mod loaded: $forbidden" }
}
if (($capture.resolution -join 'x') -ne "${Width}x${Height}" -or $capture.distance -ne $RenderDistance -or
    $capture.simulationDistance -ne 5 -or $capture.fov -ne 70 -or
    $capture.frameLimit -ne $FrameLimit -or $capture.vsync) {
    throw 'Unexpected render settings'
}
$expectedRain = if ($Scene -eq 'WEATHER') { 1 } else { 0 }
if ($Scene -and ($capture.experiment.scene -ne $Scene -or $capture.experiment.stageCpuNs.Count -ne $Frames)) {
    throw "Incomplete renderer experiment $Scene"
}
if ($capture.worldTime -ne 6000 -or $capture.rain -ne $expectedRain -or $capture.warmupFrames -ne 240 -or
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
    $recording = Join-Path $Root 'benchmark.jfr'
    if (!(Test-Path -LiteralPath $recording) -or (Get-Item -LiteralPath $recording).Length -le 0) { throw 'Missing JFR recording' }
    if ($null -eq $capture.jfr -or $capture.jfr.file -ne 'benchmark.jfr' -or
        $capture.jfr.sampleFrames -ne $Frames -or $capture.jfr.durationMs -le 0) {
        throw 'Invalid JFR metadata'
    }
    if ((Get-FileHash -LiteralPath $recording -Algorithm SHA256).Hash -ne $capture.jfr.sha256) {
        throw 'JFR hash mismatch'
    }
}

$verified = [ordered]@{
    backend = $capture.backend
    gpu = $capture.gpu
    driver = $capture.driver
    helios = $capture.mods.vulkanmod
    sampleCount = $capture.sampleCount
    summary = $capture.summary
    worldCamera = $capture.worldCamera
    worldTime = $capture.worldTime
    entities = $capture.entities
    mods = $capture.mods
    jfr = if ($Jfr -eq 'True') { $capture.jfr } else { $null }
}
$verified | ConvertTo-Json -Depth 8 | Set-Content -LiteralPath (Join-Path $Root 'verified.json') -Encoding UTF8
Write-Host "Verified Helios baseline: $Root"
