$ErrorActionPreference = "Stop"

$repo = (Resolve-Path (Join-Path $PSScriptRoot "..\..")).Path
$expectedCommit = "5fa4831c7dd0740619703b221d1f589ad5cb9def"
$expectedTagObject = "1ab973e2f39e62cb4b2b27a2cc36bda418ab86f4"

$artifacts = @(
    @{
        Path = "runtime\releases\nekoflow-v2.0.0-rc1-5fa4831\nekoflow-backend-v2.0.0-rc1-5fa4831.jar"
        Hash = "971F2FA5DA53EF599C3DE172C0D50642C80D8E3DDDA5C128E11F36F842AFAC90"
    },
    @{
        Path = "runtime\releases\nekoflow-v2.0.0-rc1-5fa4831\nekoflow-frontend-v2.0.0-rc1-5fa4831.zip"
        Hash = "F425F25013E7BD659AE007DB37B99C22E55948DB4F62F7360B050D29C4134CE5"
    },
    @{
        Path = "runtime\backups\nekoflow-v2-homolog-native-20261127-1333.dump"
        Hash = "2AB84A9D3AFCAD8CE0A5443B43E5AE957E2430EB2A50B43BCE3EC3FB7BE9CC3A"
    }
)

Push-Location $repo
try {
    $tagObject = (git rev-parse "v2.0.0-rc1")
    if ($LASTEXITCODE -ne 0 -or $tagObject -ne $expectedTagObject) {
        throw "Objeto da tag divergente: $tagObject"
    }

    $tagBody = git cat-file -p "v2.0.0-rc1"
    if ($LASTEXITCODE -ne 0) { throw "Não foi possível ler a tag anotada" }
    $targetLine = $tagBody | Where-Object { $_ -match '^object ' } | Select-Object -First 1
    $targetCommit = ($targetLine -split '\s+')[1]
    if ($targetCommit -ne $expectedCommit) {
        throw "Commit da tag divergente: $targetCommit"
    }

    foreach ($artifact in $artifacts) {
        $path = Join-Path $repo $artifact.Path
        if (-not (Test-Path -LiteralPath $path)) { throw "Artefato ausente: $path" }
        $actual = (Get-FileHash -Algorithm SHA256 -LiteralPath $path).Hash
        if ($actual -ne $artifact.Hash) { throw "SHA-256 divergente: $path" }
        Write-Host "PASSOU $($artifact.Path) $actual"
    }

    # A aplicação da RC1 permanece imutável. Compose, deploy/ e documentação formam
    # um overlay operacional posterior, versionado separadamente da tag protegida.
    # tools/ contém apenas utilitários operacionais posteriores (por exemplo,
    # o reconciliador pessoal homologado) e não integra os binários RC1.
    # A imutabilidade funcional é verificada somente no código empacotado e
    # nas migrations que determinam o schema da aplicação.
    git diff --quiet "v2.0.0-rc1" -- backend frontend sql
    if ($LASTEXITCODE -ne 0) {
        throw "O código da aplicação local diverge da tag protegida"
    }

    Write-Host "PASSOU tag v2.0.0-rc1 -> $expectedCommit"
    Write-Host "PASSOU objeto anotado $expectedTagObject"
}
finally {
    Pop-Location
}
