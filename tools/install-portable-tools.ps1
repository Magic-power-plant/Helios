param(
    [switch]$Force
)

$ErrorActionPreference = 'Stop'
Set-StrictMode -Version Latest

$repo = (Resolve-Path (Join-Path $PSScriptRoot '..')).Path
$downloads = Join-Path $PSScriptRoot 'downloads'
New-Item -ItemType Directory -Path $downloads -Force | Out-Null

$tools = @(
    [ordered]@{
        Name = 'PresentMon'
        Url = 'https://github.com/GameTechDev/PresentMon/releases/download/v2.6.1/PresentMon-2.6.1-x64.exe'
        File = 'PresentMon-2.6.1-x64.exe'
        Sha256 = '809c339627136cb618b1c702a330045614d90bed42a9a4c74f0d817d8142845a'
        Destination = 'presentmon/PresentMon.exe'
    },
    [ordered]@{
        Name = 'RenderDoc'
        Url = 'https://renderdoc.org/stable/1.47/RenderDoc_1.47_64.zip'
        File = 'RenderDoc_1.47_64.zip'
        Sha256 = 'b51712e58d40066b34ca30c7869d15f72e4b5c001b2d92232f6783a636d5a3c1'
        Destination = 'renderdoc/RenderDoc_1.47_64'
    },
    [ordered]@{
        Name = 'Tracy'
        Url = 'https://github.com/wolfpld/tracy/releases/download/v0.15.0/windows-0.15.0.zip'
        File = 'windows-0.15.0.zip'
        Sha256 = '3549555e0ce253932b9e37dc2c2b72af9fe46f65c64391cbf1762a4a510f67c7'
        Destination = 'tracy'
    },
    [ordered]@{
        Name = 'AMD Radeon Developer Tool Suite'
        Url = 'https://gpuopen.com/download/RadeonDeveloperToolSuite-2026-10-02-1872.zip'
        File = 'RadeonDeveloperToolSuite-2026-10-02-1872.zip'
        Sha256 = '128fdebb889d1fda1d04ba9e4792fbef1b18c086b4e901642262653a7a53917e'
        Destination = 'RadeonDeveloperToolSuite-2026-10-02-1872'
    },
    [ordered]@{
        Name = 'async-profiler jar'
        Url = 'https://github.com/async-profiler/async-profiler/releases/download/v4.6/async-profiler.jar'
        File = 'async-profiler.jar'
        Sha256 = '2aaefdffb8ef1f11bc85d303067325620da8e37c4309b7065fc60ddc12b0d21a'
        Destination = 'async-profiler/async-profiler.jar'
    },
    [ordered]@{
        Name = 'async-profiler Linux x64'
        Url = 'https://github.com/async-profiler/async-profiler/releases/download/v4.6/async-profiler-4.6-linux-x64.tar.gz'
        File = 'async-profiler-4.6-linux-x64.tar.gz'
        Sha256 = '1e79ed54d8952889a2e74f993d22ee925e3322460d4f37a2ed95bfb88585da36'
        Destination = 'async-profiler/linux-x64'
    }
)

function Get-FileSha256([string]$Path) {
    return (Get-FileHash -LiteralPath $Path -Algorithm SHA256).Hash.ToLowerInvariant()
}

foreach ($tool in $tools) {
    $archive = Join-Path $downloads $tool.File
    $destination = Join-Path $PSScriptRoot $tool.Destination
    if (!$Force -and (Test-Path -LiteralPath $destination)) {
        Write-Host "Already installed: $($tool.Name) -> $destination"
        continue
    }
    if (!(Test-Path -LiteralPath $archive) -or (Get-FileSha256 $archive) -ne $tool.Sha256) {
        Write-Host "Downloading $($tool.Name)"
        Invoke-WebRequest -Uri $tool.Url -OutFile $archive -UseBasicParsing
    }
    $actual = Get-FileSha256 $archive
    if ($actual -ne $tool.Sha256) { throw "SHA-256 mismatch for $($tool.Name): $actual" }

    if ($tool.Destination.EndsWith('.exe') -or $tool.Destination.EndsWith('.jar')) {
        New-Item -ItemType Directory -Path (Split-Path -Parent $destination) -Force | Out-Null
        Copy-Item -LiteralPath $archive -Destination $destination -Force
    } elseif ($tool.File.EndsWith('.zip')) {
        New-Item -ItemType Directory -Path $destination -Force | Out-Null
        & tar.exe -xf $archive -C $destination
        if ($LASTEXITCODE -ne 0) { throw "Failed to extract $($tool.Name)" }
    } else {
        New-Item -ItemType Directory -Path $destination -Force | Out-Null
        & tar.exe -xzf $archive -C $destination
        if ($LASTEXITCODE -ne 0) { throw "Failed to extract $($tool.Name)" }
    }
    Write-Host "Installed: $($tool.Name) -> $destination"
}

Write-Host 'Portable performance tools are ready. See tools/README.md.'
