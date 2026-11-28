# Preparação da instalação paralela — NekoFlow V2 RC1

Data: 28/11/2026. Esta entrega é exclusivamente preparatória. Nenhum serviço V2 foi
iniciado, nenhum banco foi restaurado e o proxy não foi alterado.

## Estado preservado

- V44: PostgreSQL ativo e saudável, zero conexão de aplicação; cinco serviços parados.
- Todos os seis contêineres históricos: `restart=no`.
- Backup V44 final restaurado e validado:
  `7EC41B52FB2B29F89801F586E2B1C39C20DD77259C6E82C0F33D9E45BDC314AB`.
- RC1 protegida: tag `v2.0.0-rc1`, commit
  `5fa4831c7dd0740619703b221d1f589ad5cb9def`.
- Dump V2 homologado:
  `2AB84A9D3AFCAD8CE0A5443B43E5AE957E2430EB2A50B43BCE3EC3FB7BE9CC3A`,
  formato custom com 609 entradas.

## Topologia V2 preparada

| Item | Identidade planejada |
| --- | --- |
| Projeto Compose | `nekoflow_v2_rc1` |
| PostgreSQL | `nekoflow-v2-rc1-postgres` |
| Backend | `nekoflow-v2-rc1-backend` |
| Frontend | `nekoflow-v2-rc1-frontend` |
| Rede | `nekoflow_v2_rc1_internal` |
| Volume PostgreSQL | `nekoflow_v2_rc1_pgdata` |
| Volume de mídia | `nekoflow_v2_rc1_media` |
| Backend local | `127.0.0.1:19090` |
| Frontend local | `127.0.0.1:19080` |
| Imagem backend | `nekoflow-backend:v2.0.0-rc1-5fa4831` |
| Imagem frontend | `nekoflow-frontend:v2.0.0-rc1-5fa4831` |

O PostgreSQL já está fixado pelo digest
`postgres@sha256:721873c34ceb9f8d8fc265984940dc982404c105f19ad51be9fdc5970a6080ea`.
Os digests Java, Alpine e Nginx permanecem bloqueadores deliberados no modelo de
ambiente e deverão ser resolvidos no daemon independente antes do build.

Todos os serviços usam `restart: "no"`. As portas são ligadas somente a `127.0.0.1`.
Agendamentos, seeders, AniList no boot, ingestões AniList/MangaLivre, demo e bootstrap
administrativo começam desligados. Sushi e MangaLivre ficam disponíveis para leitura,
mas sem agendamento. HiAnime não possui chave de liberação no overlay.

## Catálogo homologado

O dump V2 continua correspondente à RC1 e aos hashes do manifesto. A validação já
aprovada espera:

- 2.387 obras;
- 1.625 temporadas;
- 2.296 episódios;
- 61.960 capítulos;
- 2.691 fontes Sushi;
- 62.245 fontes MangaLivre;
- 110 animes e 752 leituras publicados;
- Flyway V44;
- somente AniList, Sushi e MangaLivre ativos; HiAnime desativado.

A futura restauração deve ocorrer exclusivamente em `nekoflow_v2_rc1_pgdata`. O dump
V44 nunca será restaurado nesse volume.

## Delta pessoal da V44

A homologação V2 arquivou 1.319 linhas pessoais. O backup final V44 contém 1.489,
um acréscimo líquido de 170 linhas:

| Tabela | Homologação | V44 final | Delta |
| --- | ---: | ---: | ---: |
| `activity_history` | 21 | 27 | +6 |
| `episode_progress` | 8 | 10 | +2 |
| `progress_sync_event` | 695 | 857 | +162 |
| Demais dez tabelas | iguais | iguais | 0 |

As referências distintas de obra continuam em 34 e as de capítulo em 3. As referências
de episódio passaram de 8 para 10. Portanto, os 779 vínculos antigos não devem ser
aplicados cegamente: os mapas existentes continuam sendo evidência para as linhas
antigas, mas duas referências novas de episódio e todas as linhas/atualizações posteriores
precisam de uma nova passagem do reconciliador contra o banco V2 restaurado.

`deploy/v2/report-v44-personal-delta.sql` reproduz o inventário sem revelar dados
pessoais. A aplicação permanece proibida por título, slug aproximado ou heurística.

## Arquivos operacionais

- `deploy/v2/compose.v2-rc1.yml` — topologia isolada.
- `deploy/v2/.env.v2-rc1.example` — contrato sem segredos.
- `deploy/v2/backend.artifact.Dockerfile` — imagem a partir do JAR homologado.
- `deploy/v2/frontend.artifact.Dockerfile` — imagem a partir do ZIP homologado.
- `deploy/v2/preflight-v2.ps1` — bloqueia daemon Desktop, V44 e marcadores pendentes.
- `deploy/v2/verify-release.ps1` — valida tag e hashes da aplicação, separando o
  overlay operacional posterior.
- `deploy/v2/verify-v2-rc1.sql` — valida catálogo e provedores após restauração.
- `deploy/v2/verify-personal-archive.sql` — valida arquivo/mapas originais.
- `deploy/v2/report-v44-personal-delta.sql` — mede o delta final V44.

## Comandos planejados para a futura janela

Estes comandos não foram executados nesta preparação:

```powershell
$compose = '.\deploy\v2\compose.v2-rc1.yml'
$envFile = '.\deploy\v2\.env.v2-rc1'

powershell -NoProfile -ExecutionPolicy Bypass `
  -File .\deploy\v2\preflight-v2.ps1 `
  -Context nekoflow-v2 -EnvFile $envFile

docker --context nekoflow-v2 compose --env-file $envFile -f $compose build `
  --pull backend-v2 frontend-v2
docker --context nekoflow-v2 compose --env-file $envFile -f $compose up -d postgres-v2
docker --context nekoflow-v2 cp `
  .\runtime\backups\nekoflow-v2-homolog-native-20261127-1333.dump `
  nekoflow-v2-rc1-postgres:/tmp/nekoflow-v2.dump
docker --context nekoflow-v2 exec nekoflow-v2-rc1-postgres `
  pg_restore -U nekoflow_v2 -d nekoflow_v2 --no-owner --exit-on-error `
  /tmp/nekoflow-v2.dump
```

Depois da restauração: executar os dois validadores SQL, recalcular os mapas pessoais,
aplicar somente vínculos fortes em transação auditada, subir backend duas vezes, comparar
contagens, subir frontend privado e executar login, home, busca, vídeo, leitor, SMTP,
permissões e estado pessoal. A V44 deve permanecer com zero conexão durante todo o teste.

## GO/NO-GO

**NO-GO para iniciar a V2 neste momento.** A preparação de arquivos passou, mas ainda
faltam três gates objetivos:

1. criar um daemon/contexto Docker realmente independente do `desktop-linux`;
2. fixar por digest Java, Alpine e Nginx e executar o preflight completo;
3. adaptar e validar o restaurador pessoal para as 1.489 linhas, incluindo as duas novas
   referências de episódio, comprovando idempotência e preservação das não resolvidas.

O proxy não é necessário para a primeira subida privada, mas deverá ser inventariado e
testado antes de qualquer corte público.
