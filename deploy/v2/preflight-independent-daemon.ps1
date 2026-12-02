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

$dockerBinary = wsl.exe -d $Distro -- sh -lc 'command -v docker'
if ($dockerBinary.Trim() -ne "/usr/bin/docker") {
    throw "CLI Docker não é a instalação dedicada: $dockerBinary"
}
$desktopSocket = wsl.exe -d $Distro -- sh -lc 'if [ -S /var/run/docker.sock ]; then echo /var/run/docker.sock; fi; find /mnt/wsl/docker-desktop -type s -name "docker.sock" -print 2>/dev/null'
if ($desktopSocket) { throw "Socket Docker Desktop visível na distro: $desktopSocket" }
$windowsMount = wsl.exe -d $Distro -- sh -lc 'findmnt -rn /mnt/c 2>/dev/null || true'
if ($windowsMount) { throw "Disco Windows montado dentro da distro dedicada" }

$containers = @(wsl.exe -d $Distro -- env DOCKER_HOST=$Socket docker ps -a --format '{{.Names}}')
$volumes = @(wsl.exe -d $Distro -- env DOCKER_HOST=$Socket docker volume ls --format '{{.Name}}')
$images = @(wsl.exe -d $Distro -- env DOCKER_HOST=$Socket docker image ls --format '{{.Repository}}:{{.Tag}}')
$networks = @(wsl.exe -d $Distro -- env DOCKER_HOST=$Socket docker network ls --format '{{.Name}}')
if ($containers | Where-Object { $_ -match '(?i)(v44|nekoflow[-_]true|tia|comix)' }) {
    throw "O daemon dedicado enxerga contêiner(es) da V44"
}
if ($volumes | Where-Object { $_ -match '(?i)(v44|nekoflow[-_]true|tia|comix)' }) {
    throw "O daemon dedicado enxerga volume(s) da V44"
}
if ($images | Where-Object {
        $_ -match '(?i)(nekoflow[-_]true|tia|comix)' -or
        ($_ -match '(?i)^nekoflow-(backend|frontend):' -and $_ -notmatch '(?i):v2\.0\.0-')
    }) {
    throw "O daemon dedicado contém imagem V44/legada ou tag NekoFlow não versionada"
}
if ($networks | Where-Object { $_ -match '(?i)(v44|nekoflow[-_]true|tia|comix)' }) {
    throw "O daemon dedicado contém rede da V44"
}

Write-Host "PASSOU distro dedicada: $Distro"
Write-Host "PASSOU socket exclusivo: $Socket"
Write-Host "PASSOU armazenamento exclusivo: $ExpectedRoot"
Write-Host "PASSOU ausência de contêineres e volumes V44"
Write-Host "PASSOU CLI própria e ausência de socket/mount do Docker Desktop"
