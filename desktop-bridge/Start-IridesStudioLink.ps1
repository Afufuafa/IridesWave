<#
.SYNOPSIS
    Launches IridesStudioLink (IridesWave PC Companion) and opens the
    ReveriePaint Morandi Liquid-Glass control window in standalone app mode.
#>
param(
    [int]$Port = 0,
    [switch]$NoBrowser
)

$ErrorActionPreference = 'Stop'
$rootDir = Split-Path -Parent $MyInvocation.MyCommand.Path
$scriptPath = Join-Path $rootDir 'studio-link\irides_studio_link.py'
$cfgPath = Join-Path $rootDir 'studio-link\studio_link_config.json'

if (-not (Test-Path $scriptPath)) {
    Write-Error "Missing $scriptPath"
    exit 1
}

# Resolve configured controlPort (default 24861)
$controlPort = 24861
if ($Port -gt 0) {
    $controlPort = $Port
} elseif (Test-Path $cfgPath) {
    try {
        $cfg = Get-Content $cfgPath -Raw | ConvertFrom-Json
        if ($cfg.controlPort) { $controlPort = [int]$cfg.controlPort }
    } catch {}
}

# Locate Python 3 executable
$pyExe = $null
$pyArgs = @()
if (Get-Command python -ErrorAction SilentlyContinue) {
    $pyExe = (Get-Command python).Source
} elseif (Get-Command py -ErrorAction SilentlyContinue) {
    $pyExe = (Get-Command py).Source
    $pyArgs = @('-3')
} else {
    Write-Error "Python 3 not found in PATH. Please install Python 3.9+ from https://www.python.org/"
    exit 1
}

$url = "http://127.0.0.1:$controlPort"
$launchArgs = @() + $pyArgs + @($scriptPath)
if ($Port -gt 0) {
    $launchArgs += @('--port', "$controlPort")
}

Write-Host "============================================================" -ForegroundColor Cyan
Write-Host " IridesStudioLink — IridesWave DAW PC Companion" -ForegroundColor Cyan
Write-Host " Control UI & Cloud DiffSinger API: $url" -ForegroundColor Gray
Write-Host "============================================================" -ForegroundColor Cyan

# Start backend in background job / child process so we can open the standalone window once ready
$proc = Start-Process -FilePath $pyExe -ArgumentList $launchArgs -WorkingDirectory $rootDir -NoNewWindow -PassThru

try {
    # Wait up to 10s for HTTP control server readiness
    $ready = $false
    for ($i = 0; $i -lt 40; $i++) {
        if ($proc.HasExited) { break }
        Start-Sleep -Milliseconds 250
        try {
            $resp = Invoke-WebRequest -Uri "$url/api/status" -UseBasicParsing -TimeoutSec 1 -ErrorAction Stop
            if ($resp.StatusCode -eq 200) {
                $ready = $true
                break
            }
        } catch {}
    }

    if (-not $NoBrowser -and $ready) {
        $edgeCandidates = @(
            "${env:ProgramFiles(x86)}\Microsoft\Edge\Application\msedge.exe",
            "$env:ProgramFiles\Microsoft\Edge\Application\msedge.exe"
        )
        $chromeCandidates = @(
            "$env:ProgramFiles\Google\Chrome\Application\chrome.exe",
            "${env:ProgramFiles(x86)}\Google\Chrome\Application\chrome.exe",
            "$env:LOCALAPPDATA\Google\Chrome\Application\chrome.exe"
        )
        $browser = ($edgeCandidates + $chromeCandidates) | Where-Object { Test-Path $_ } | Select-Object -First 1
        if ($browser) {
            Start-Process -FilePath $browser -ArgumentList "--app=$url", "--window-size=1280,820"
        } else {
            Start-Process $url
        }
    }

    if (-not $proc.HasExited) {
        Write-Host "IridesStudioLink is running. Press Ctrl+C in this window to stop all services." -ForegroundColor Green
        Wait-Process -Id $proc.Id
    }
} finally {
    if ($proc -and -not $proc.HasExited) {
        Stop-Process -Id $proc.Id -Force -ErrorAction SilentlyContinue
    }
}
