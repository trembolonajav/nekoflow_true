[CmdletBinding(PositionalBinding = $false)]
param(
    [string]$Distro = "NekoFlowV2",
    [string]$Socket = "unix:///run/nekoflow-v2/docker.sock",
    [Parameter(Position = 0, ValueFromRemainingArguments = $true, Mandatory = $true)]
    [string[]]$Command
)

$ErrorActionPreference = "Stop"
if (-not $Command -or $Command.Count -eq 0) {
    throw "Informe o comando Linux a executar dentro da distro dedicada"
}

$wslArguments = @(
    "-d", $Distro, "--", "env",
    "DOCKER_HOST=$Socket",
    "TESTCONTAINERS_DOCKER_SOCKET_OVERRIDE=/run/nekoflow-v2/docker.sock"
) + $Command

& wsl.exe @wslArguments
exit $LASTEXITCODE
