param(
    [string]$Context = "nekoflow-v2",
    [string]$EnvFile = (Join-Path $PSScriptRoot ".env.v2-rc1")
)

$ErrorActionPreference = "Stop"
$compose = Join-Path $PSScriptRoot "compose.v2-rc1.yml"
$verifyRelease = Join-Path $PSScriptRoot "verify-release.ps1"

if (-not (Test-Path -LiteralPath $EnvFile)) {
    throw "Arquivo de ambiente ausente: $EnvFile"
}

$envText = Get-Content -Raw -LiteralPath $EnvFile
foreach ($marker in @(
    "__GERAR_NA_JANELA__", "__DOMINIO_FINAL__", "__SMTP_HOST__",
    "__PIN_JAVA_DIGEST__", "__PIN_ALPINE_DIGEST__", "__PIN_NGINX_DIGEST__"
)) {
    if ($envText.Contains($marker)) { throw "Marcador não substituído no ambiente: $marker" }
}

& powershell -NoProfile -ExecutionPolicy Bypass -File $verifyRelease
if ($LASTEXITCODE -ne 0) { throw "Verificação da release falhou" }

$endpoint = docker context inspect $Context --format '{{.Endpoints.docker.Host}}'
if ($LASTEXITCODE -ne 0 -or -not $endpoint) { throw "Contexto Docker indisponível: $Context" }
if ($endpoint -match 'dockerDesktopLinuxEngine|docker_engine') {
    throw "O contexto $Context aponta para o daemon do Docker Desktop: $endpoint"
}

docker --context $Context info --format '{{.ID}} {{.Name}} {{.DockerRootDir}}'
if ($LASTEXITCODE -ne 0) { throw "Daemon isolado indisponível" }

$existing = docker --context $Context ps -a --format '{{.Names}}'
if ($LASTEXITCODE -ne 0) { throw "Não foi possível inventariar o daemon isolado" }
if ($existing | Where-Object { $_ -match 'nekoflow_true|v44' }) {
    throw "O daemon supostamente isolado contém contêineres V44"
}

docker --context $Context compose --env-file $EnvFile -f $compose config --quiet
if ($LASTEXITCODE -ne 0) { throw "Compose V2 inválido" }

Write-Host "PASSOU contexto isolado: $Context -> $endpoint"
Write-Host "PASSOU ambiente sem marcadores"
Write-Host "PASSOU Compose V2 RC1"
