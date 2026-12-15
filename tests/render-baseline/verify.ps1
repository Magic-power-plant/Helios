param(
    [Parameter(Mandatory)][string]$Root,
    [Parameter(Mandatory)][string]$SnapshotRun
)
$ErrorActionPreference = 'Stop'
Set-StrictMode -Version Latest
Add-Type -AssemblyName System.Drawing

function Compare-ScenePixels([string]$Scene) {
    $reference = [System.Drawing.Bitmap]::new("$Root/opengl/$Scene.png")
    $actual = $null
    try {
        $actual = [System.Drawing.Bitmap]::new("$Root/vulkan/$Scene.png")
        if ($reference.Size -ne $actual.Size -or $reference.Width -ne 960 -or $reference.Height -ne 540) {
            throw "Image size mismatch in $Scene"
        }
        $different = 0
        for ($y = 0; $y -lt $reference.Height; $y++) {
            for ($x = 0; $x -lt $reference.Width; $x++) {
                $a = $reference.GetPixel($x, $y).ToArgb()
                $b = $actual.GetPixel($x, $y).ToArgb()
                if ((($a -bxor $b) -band 0xffffff) -ne 0) { $different++ }
            }
        }
        return $different
    } finally {
        $reference.Dispose()
        if ($null -ne $actual) { $actual.Dispose() }
    }
}

function Read-Evidence([string]$Name) {
    Get-Content -Raw -Encoding UTF8 -LiteralPath (Join-Path $Root $Name) | ConvertFrom-Json
}

function Get-Timing([double[]]$Values) {
    [Array]::Sort($Values)
    $n = $Values.Length
    if ($Values[0] -le 0) { throw 'Missing frame measurement' }
    [ordered]@{
        median = [Math]::Round(($Values[$n/2-1] + $Values[$n/2]) / 2, 5)
        p95 = [Math]::Round($Values[[Math]::Ceiling(0.95 * $n)-1], 5)
    }
}

$gl = Read-Evidence 'opengl/capture.json'
$vk = Read-Evidence 'vulkan/capture.json'
if ($gl.backend -ne 'opengl' -or $vk.backend -ne 'vulkan') { throw 'Incorrect backends' }
foreach ($key in 'gpu','java','lwjgl','packs','resolution','seed','distance','simulationDistance','guiScale','fov',
    'minecraftVersion','forgeVersion','ldlibVersion','ldlibFile','vulkanmodVersion','sceneWidgets',
    'worldCamera','ldlibCamera','worldTime','ldlibTime') {
    if (($gl.$key -join '|') -cne ($vk.$key -join '|')) { throw "Mismatched $key ($($gl.$key) vs $($vk.$key))" }
}
if ($vk.minecraftVersion -ne '1.20.1' -or $vk.forgeVersion -ne '47.4.10' -or $vk.lwjgl -notlike '3.3.1*' -or
    $vk.java -notlike '17.*' -or $vk.ldlibVersion -ne '1.0.52.a' -or $vk.seed -ne -343522682 -or
    $vk.worldTime -ne 6000 -or $vk.ldlibTime -ne 6000 -or ($vk.resolution -join 'x') -ne '960x540' -or
    $vk.distance -ne 6 -or $vk.simulationDistance -ne 5 -or $vk.fov -ne 70 -or $vk.guiScale -ne 2) {
    throw 'Unexpected version or scene settings'
}
$scan = Read-Evidence 'scan.json'
$source = $scan.archives | Where-Object path -eq 'ldlib-forge-1.20.1-1.0.52.a.jar'
if ((Get-FileHash -LiteralPath "libs/$($source.path)").Hash -ne $source.sha256) { throw 'LDLib changed during run' }
$results = [ordered]@{
    revision = (git rev-parse HEAD)
    changes = @(git status --short -- src src/service glredirect tests/render-baseline)
    snapshotRun = $SnapshotRun
    saveManifestSha256 = (Get-FileHash -LiteralPath "$Root/save.sha256").Hash
    original = $source
    mappedSha256 = (Get-FileHash -LiteralPath $vk.ldlibFile).Hash
    drivers = @(Get-CimInstance Win32_VideoController | Select-Object Name,DriverVersion)
    opengl = $gl
    vulkan = $vk
    glErrors = @(Select-String -LiteralPath "$Root/vulkan.log" -Pattern 'GL_COMPAT_ERROR' -Encoding UTF8 | ForEach-Object Line)
    scenes = [ordered]@{}
}
foreach ($scene in 'world','ldlib') {
    $perf = Read-Evidence "vulkan/${scene}_performance.json"
    $frames = $perf.frames
    $camera = $vk."${scene}Camera"
    if ($perf.name -ne $scene -or $perf.gpu -ne $vk.gpu -or $perf.camera -ne $camera[0] -or
        $camera[0] -ne '(-399.5, 111.61999988555908, 155.5)' -or $camera[1] -ne 0 -or $camera[2] -ne 30 -or
        $perf.worldTime -ne 6000 -or $perf.rain -ne 0 -or $perf.warmupFrames -ne 240 -or $frames.Count -ne 720) {
        throw "Invalid $scene sample"
    }
    $gpuTimes = for ($i = 0; $i -lt $frames.Count; $i++) {
        $frame = $frames[$i]
        if (!$frame.gpuComplete -or $frame.index -ne (240 + $i)) { throw "Invalid GPU sample $scene/$i" }
        $frame.gpuMs[0]
    }
    $results.scenes[$scene] = [ordered]@{
        openglSha256 = (Get-FileHash -LiteralPath "$Root/opengl/$scene.png").Hash
        vulkanSha256 = (Get-FileHash -LiteralPath "$Root/vulkan/$scene.png").Hash
        differentRgbPixels = Compare-ScenePixels $scene
        samples = $frames.Count
        segmented = @($frames | Where-Object segmented).Count
        cpuWallMs = Get-Timing ($frames.cpuWallNs | ForEach-Object { $_ / 1e6 })
        gpuMs = Get-Timing $gpuTimes
        intervalMs = Get-Timing ($frames.intervalNs | ForEach-Object { $_ / 1e6 })
    }
}
$results | ConvertTo-Json -Depth 10 | Set-Content -LiteralPath "$Root/baseline.json" -Encoding UTF8
Write-Host "Baseline evidence: $Root/baseline.json"
