param(
    [string]$Distro = "NekoFlowV2",
    [string]$Socket = "unix:///run/nekoflow-v2/docker.sock",
    [string]$ExpectedRoot = "/var/lib/nekoflow-v2/docker"
)

$ErrorActionPreference = "Stop"
$distros = @(wsl.exe --list --quiet | ForEach-Object { $_.Trim([char]0).Trim() } | Where-Object { $_ })
if ($distros -notcontains $Distro) { throw "Distribuição WSL dedicada ausente: $Distro" }
if ($Distro -eq "docker-desktop") { throw "docker-desktop nunca é um daemon V2 independente" }

$info = wsl.exe -d $Distro -- env DOCKER_HOST=$Socket docker info --format '{{json .}}'
if ($LASTEXITCODE -ne 0 -or -not $info) { throw "Daemon dedicado indisponível em $Distro / $Socket" }
$server = $info | ConvertFrom-Json
if ($server.DockerRootDir -ne $ExpectedRoot) {
    throw "DockerRootDir inesperado: $($server.DockerRootDir); esperado: $ExpectedRoot"
}

$containers = @(wsl.exe -d $Distro -- env DOCKER_HOST=$Socket docker ps -a --format '{{.Names}}')
$volumes = @(wsl.exe -d $Distro -- env DOCKER_HOST=$Socket docker volume ls --format '{{.Name}}')
if ($containers | Where-Object { $_ -match '(?i)(v44|nekoflow[-_]true|tia|comix)' }) {
    throw "O daemon dedicado enxerga contêiner(es) da V44"
}
if ($volumes | Where-Object { $_ -match '(?i)(v44|nekoflow[-_]true|tia|comix)' }) {
    throw "O daemon dedicado enxerga volume(s) da V44"
}

Write-Host "PASSOU distro dedicada: $Distro"
Write-Host "PASSOU socket exclusivo: $Socket"
Write-Host "PASSOU armazenamento exclusivo: $ExpectedRoot"
Write-Host "PASSOU ausência de contêineres e volumes V44"
