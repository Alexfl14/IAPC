# Orchestrated start of the IAPC RAG system: Qdrant + Eureka + backend + nginx (compose), then the terminal client.
$ErrorActionPreference = 'Stop'
Set-Location -LiteralPath $PSScriptRoot

Write-Host "=== PRE-CHECKS ===" -ForegroundColor Cyan

# 1. Docker
& docker info *> $null
if ($LASTEXITCODE -ne 0) {
    Write-Host "[INFO] Starting Docker Desktop..." -ForegroundColor Yellow
    $dockerDesktop = Join-Path $env:LOCALAPPDATA 'Programs\DockerDesktop\Docker Desktop.exe'
    if (!(Test-Path -LiteralPath $dockerDesktop)) { $dockerDesktop = 'C:\Program Files\Docker\Docker\Docker Desktop.exe' }
    Start-Process -FilePath $dockerDesktop -WindowStyle Hidden
    $ready = $false
    for ($i = 0; $i -lt 60; $i++) {
        Start-Sleep -Seconds 2
        & docker info *> $null
        if ($LASTEXITCODE -eq 0) { $ready = $true; break }
    }
    if (!$ready) { throw "Docker Desktop did not start in time." }
}
Write-Host "[OK] Docker is running." -ForegroundColor Green

# 2. Ollama on the host
try {
    $null = Invoke-RestMethod 'http://localhost:11434/api/tags' -TimeoutSec 3
} catch {
    Write-Host "[INFO] Starting Ollama on the host..." -ForegroundColor Yellow
    Start-Process -FilePath (Get-Command ollama).Source -ArgumentList 'serve' -WindowStyle Hidden
    Start-Sleep -Seconds 4
}
Write-Host "[OK] Ollama is running on the host (port 11434)." -ForegroundColor Green

# 3. Make sure the models from .env are available locally
$envFile = Join-Path $PSScriptRoot '.env'
$models = @()
if (Test-Path -LiteralPath $envFile) {
    foreach ($line in Get-Content -LiteralPath $envFile) {
        if ($line -match '^\s*(OLLAMA_(CHAT|EMBED)_MODEL|RERANKER_MODEL)\s*=\s*(\S+)') { $models += $Matches[3] }
    }
}
if ($models.Count -eq 0) { $models = @('llama3.2:latest', 'nomic-embed-text') }
$installed = (& ollama list) -join "`n"
foreach ($m in $models) {
    # Compare the full name: the chat model is pinned to an exact tag (e.g. llama3.2:3b).
    if ($installed -notmatch [regex]::Escape($m)) {
        Write-Host "[INFO] Pulling missing model $m ..." -ForegroundColor Yellow
        & ollama pull $m
        if ($LASTEXITCODE -ne 0) { throw "Could not pull model $m" }
    } else {
        Write-Host "[OK] Model $m available." -ForegroundColor Green
    }
}

# 4. Build and start the containers, wait until all healthchecks pass
Write-Host "`n=== DOCKER COMPOSE (build + start) ===" -ForegroundColor Cyan
# The terminal client is in the 'cli' profile, so `up --build` would not rebuild it: build it explicitly.
& docker compose --profile cli build frontend
if ($LASTEXITCODE -ne 0) { throw "Frontend image build failed." }
& docker compose up -d --build --wait --wait-timeout 600
if ($LASTEXITCODE -ne 0) {
    Write-Host "[ERROR] Some containers are not healthy. Inspect with: docker compose logs backend" -ForegroundColor Red
    exit 1
}
Write-Host "[OK] All containers healthy." -ForegroundColor Green
Write-Host "     API via nginx : http://localhost:8088/api/health" -ForegroundColor DarkGray
Write-Host "     Eureka        : http://localhost:8761" -ForegroundColor DarkGray
Write-Host "     Qdrant        : http://localhost:6333/dashboard" -ForegroundColor DarkGray

# 5. Terminal client (no UI), attached to the same compose network
Write-Host "`n=== TERMINAL CLIENT ===" -ForegroundColor Cyan
& docker compose run --rm frontend
