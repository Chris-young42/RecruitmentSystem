<#
.SYNOPSIS
Build the two application images. Optionally save both to a Docker archive.
.EXAMPLE
./script/build-images.ps1 -Tag 1.2.4 -Archive ./resumei-1.2.4.tar
#>
[CmdletBinding(SupportsShouldProcess)]
param(
    [Parameter(Mandatory)]
    [ValidatePattern('^[a-zA-Z0-9_][a-zA-Z0-9_.-]{0,127}$')]
    [string]$Tag,
    [string]$Archive
)

$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot
$targets = foreach ($name in 'frontend', 'backend') {
    $context = Join-Path $root $name
    [pscustomobject]@{
        Image = "resumei/${name}:$Tag"
        Context = $context
        Dockerfile = Join-Path $context 'Dockerfile'
    }
}

if ($Archive) {
    $outputPath = $ExecutionContext.SessionState.Path.GetUnresolvedProviderPathFromPSPath($Archive)
    if ($outputPath -notlike '*.tar' -or (Test-Path -LiteralPath $outputPath) -or
        !(Test-Path -LiteralPath (Split-Path -Parent $outputPath) -PathType Container)) {
        throw 'Choose a new .tar file in an existing directory.'
    }
}

if (!$WhatIfPreference) {
    $missing = $targets.Dockerfile | Where-Object { !(Test-Path -LiteralPath $_ -PathType Leaf) }
    if ($missing) { throw "Missing Dockerfiles: $($missing -join ', ')" }
    Get-Command docker -CommandType Application -ErrorAction Stop | Out-Null
}

foreach ($target in $targets) {
    if ($PSCmdlet.ShouldProcess($target.Image, "Build from $($target.Dockerfile)")) {
        docker build --pull=false --network=none --file $target.Dockerfile --tag $target.Image $target.Context
        if ($LASTEXITCODE -ne 0) { throw "Build failed: $($target.Image)" }
    } elseif (!$WhatIfPreference) {
        throw 'Packaging cancelled.'
    }
}

if ($Archive -and $PSCmdlet.ShouldProcess($outputPath, 'Save both application images')) {
    $images = $targets.Image
    docker image save --output $outputPath @images
    if ($LASTEXITCODE -ne 0) { throw "Image export failed: $outputPath" }
}
