# Preparação da janela — NekoFlow V2 RC1

> Atualização: a contenção e o backup final da V44 foram executados em 28/11/2026.
> Resultado em `docs/contencao-v44-executada-2026-11-28.md`.

Data: 28/11/2026. Este documento prepara a implantação lado a lado; não autoriza nem
executa deploy, corte de proxy, inicialização do Docker Desktop ou alteração da V44.

## Decisão executiva

A RC1 e o catálogo homologado estão íntegros, e o overlay Docker V2 está preparado.
Entretanto, a janela completa de corte permanece **NO-GO** até eliminar três lacunas:

1. não existe hoje um daemon Docker independente: há somente o contexto
   `desktop-linux`, parado, e a única distribuição WSL instalada é `docker-desktop`;
2. os contêineres, volumes, redes e o proxy V44 não podem ser inventariados enquanto o
   daemon está parado; iniciar esse daemon pode acordar contêineres `unless-stopped`;
3. o dump contém as 1.319 linhas pessoais e os mapas fortes, mas não existe no
   repositório um restaurador idempotente e auditado para aplicar exatamente as 779
   linhas elegíveis. Os 540 itens conservados em arquivo não podem ser religados.

É seguro autorizar primeiro uma janela apenas para provisionar o daemon isolado e subir
a V2 privada. O corte público só pode ser autorizado depois desses três gates.

## Evidências da release

- Tag remota protegida: `v2.0.0-rc1`.
- Objeto anotado: `1ab973e2f39e62cb4b2b27a2cc36bda418ab86f4`.
- Commit alvo: `5fa4831c7dd0740619703b221d1f589ad5cb9def`.
- Ruleset GitHub: `28297568`, ativo, sem bypass, bloqueando atualização e exclusão.
- Backend SHA-256:
  `971F2FA5DA53EF599C3DE172C0D50642C80D8E3DDDA5C128E11F36F842AFAC90`.
- Frontend SHA-256:
  `F425F25013E7BD659AE007DB37B99C22E55948DB4F62F7360B050D29C4134CE5`.
- Dump V2 SHA-256:
  `2AB84A9D3AFCAD8CE0A5443B43E5AE957E2430EB2A50B43BCE3EC3FB7BE9CC3A`.

O overlay usa os nomes imutáveis
`nekoflow-backend:v2.0.0-rc1-5fa4831` e
`nekoflow-frontend:v2.0.0-rc1-5fa4831`. Não reutiliza tags V44.

## Arquivos preparados

- `deploy/v2/compose.v2-rc1.yml`: projeto, rede e volumes exclusivos da V2; todos os
  serviços começam com `restart: "no"` e portas de smoke ligadas apenas a
  `127.0.0.1`.
- `deploy/v2/backend.artifact.Dockerfile`: empacota o JAR homologado, sem recompilar uma
  árvore diferente da tag.
- `deploy/v2/frontend.artifact.Dockerfile`: empacota o ZIP homologado.
- `deploy/v2/.env.v2-rc1.example`: contrato de variáveis, sem segredos reais.
- `deploy/v2/verify-release.ps1`: confere tag, commit e hashes.
- `deploy/v2/preflight-v2.ps1`: bloqueia marcadores, daemon Desktop e presença de V44
  antes de qualquer comando de construção ou subida.
- `deploy/v2/verify-v2-rc1.sql`: confere catálogo, publicação e provedores.
- `deploy/v2/verify-personal-archive.sql`: confere o arquivo pessoal e os mapas sem
  aplicar vínculos.

## Gate 0 — verificações sem Docker

Estes comandos são seguros agora e não exigem autorização de deploy:

```powershell
Set-Location C:\projetos\Nekoflow_True
powershell -NoProfile -ExecutionPolicy Bypass -File .\deploy\v2\verify-release.ps1
Get-FileHash -Algorithm SHA256 .\runtime\backups\nekoflow-v2-homolog-native-20261127-1333.dump
git status --short
```

O `.env.v2-rc1` deve ser criado somente na janela, permanecer fora do Git e usar
segredos novos. Todos os marcadores `__...__` são bloqueadores; não são valores
utilizáveis. PostgreSQL, Java, Alpine e Nginx precisam ser fixados por `RepoDigest`,
nunca apenas por tag mutável.

## Gate 1 — daemon independente

Um contexto Docker não isola nada se apontar para o mesmo endpoint do Desktop. O
contexto `nekoflow-v2` deve apontar para outro daemon físico ou virtual, com armazenamento
próprio. O caminho recomendado é uma VM/host Linux dedicado ou uma nova distribuição
WSL com Docker Engine próprio; não usar a distribuição `docker-desktop`.

Depois que esse daemon existir, criar e comprovar o contexto:

```powershell
docker context create nekoflow-v2 --docker "host=ssh://OPERADOR@HOST_V2"
docker context inspect nekoflow-v2
docker --context nekoflow-v2 info
docker --context nekoflow-v2 ps -a --no-trunc
docker --context desktop-linux context inspect 2>$null
```

Critério obrigatório: o endpoint de `nekoflow-v2` deve ser diferente de
`npipe:////./pipe/dockerDesktopLinuxEngine`, e o `ps -a` isolado não pode listar nenhum
contêiner V44. A criação/instalação do daemon é alteração de infraestrutura e exige
autorização específica.

Com o ambiente local preenchido, executar o preflight antes de qualquer mutação:

```powershell
powershell -NoProfile -ExecutionPolicy Bypass `
  -File .\deploy\v2\preflight-v2.ps1 `
  -Context nekoflow-v2 `
  -EnvFile .\deploy\v2\.env.v2-rc1
```

## Gate 2 — validar Compose e construir imagens V2

Com o daemon isolado disponível e o arquivo local `deploy/v2/.env.v2-rc1` preenchido:

Primeiro resolver os digests no daemon isolado e copiá-los para o arquivo local:

```powershell
docker --context nekoflow-v2 pull postgres:16-alpine
docker --context nekoflow-v2 pull eclipse-temurin:17-jre
docker --context nekoflow-v2 pull alpine:3.21
docker --context nekoflow-v2 pull nginx:1.27-alpine
docker --context nekoflow-v2 image inspect `
  postgres:16-alpine eclipse-temurin:17-jre alpine:3.21 nginx:1.27-alpine `
  --format '{{json .RepoDigests}}'
```

```powershell
$compose = '.\deploy\v2\compose.v2-rc1.yml'
$envFile = '.\deploy\v2\.env.v2-rc1'
docker --context nekoflow-v2 compose --env-file $envFile -f $compose config --quiet
docker --context nekoflow-v2 compose --env-file $envFile -f $compose build --pull backend-v2 frontend-v2
docker --context nekoflow-v2 image inspect `
  nekoflow-backend:v2.0.0-rc1-5fa4831 `
  nekoflow-frontend:v2.0.0-rc1-5fa4831
```

Após a construção, registrar IDs/digests e exportar imagens sem sobrescrever V44:

```powershell
docker --context nekoflow-v2 image save `
  -o .\runtime\backups\nekoflow-v2-rc1-images.tar `
  nekoflow-backend:v2.0.0-rc1-5fa4831 `
  nekoflow-frontend:v2.0.0-rc1-5fa4831
Get-FileHash -Algorithm SHA256 .\runtime\backups\nekoflow-v2-rc1-images.tar
```

Esses comandos iniciam construção/pull no daemon isolado e exigem autorização da
janela de staging, mas não alteram a V44.

## Gate 3 — restaurar o catálogo V2 em volume novo

```powershell
$compose = '.\deploy\v2\compose.v2-rc1.yml'
$envFile = '.\deploy\v2\.env.v2-rc1'
$dump = '.\runtime\backups\nekoflow-v2-homolog-native-20261127-1333.dump'
docker --context nekoflow-v2 compose --env-file $envFile -f $compose up -d postgres-v2
docker --context nekoflow-v2 cp $dump nekoflow-v2-rc1-postgres:/tmp/nekoflow-v2.dump
docker --context nekoflow-v2 exec nekoflow-v2-rc1-postgres `
  pg_restore -U nekoflow_v2 -d nekoflow_v2 --no-owner --exit-on-error /tmp/nekoflow-v2.dump
docker --context nekoflow-v2 cp .\deploy\v2\verify-v2-rc1.sql `
  nekoflow-v2-rc1-postgres:/tmp/verify-v2-rc1.sql
docker --context nekoflow-v2 exec nekoflow-v2-rc1-postgres `
  psql -U nekoflow_v2 -d nekoflow_v2 -f /tmp/verify-v2-rc1.sql
docker --context nekoflow-v2 cp .\deploy\v2\verify-personal-archive.sql `
  nekoflow-v2-rc1-postgres:/tmp/verify-personal-archive.sql
docker --context nekoflow-v2 exec nekoflow-v2-rc1-postgres `
  psql -U nekoflow_v2 -d nekoflow_v2 -f /tmp/verify-personal-archive.sql
```

Esperado: 2.387 obras, 1.625 temporadas, 2.296 episódios, 2.691 fontes Sushi,
762 edições, 61.960 capítulos, 62.245 fontes MangaLivre, 4.350 identificadores,
110 animes e 752 leituras publicados; somente AniList, Sushi e MangaLivre ativos;
HiAnime desativado.

## Gate 4 — reconciliação pessoal

O dump preserva 1.319 linhas: `activity` 7, `activity_history` 21,
`chapter_progress` 4, `content_request` 4, `episode_progress` 8, `favorite` 6,
`library_entry` 27, `notification` 378, `progress` 144,
`progress_sync_event` 695, `request_history` 8, `request_supporter` 1 e
`work_follow` 16.

Mapas confirmados: 16 obras, 7 episódios e 3 capítulos; permanecem sem resolução 18
obras e 1 episódio. A análise aprovada classificou 779 linhas como religáveis e 540
como arquivo permanente.

Antes da aplicação deve existir um restaurador transacional que:

1. trabalhe por tabela e preserve IDs/usuários;
2. substitua apenas IDs com status `MAPPED`;
3. exija destino `PUBLISHED` para superfícies públicas;
4. descarte da aplicação, mas não do arquivo, itens `UNRESOLVED`, `DRAFT` e rotas antigas;
5. use `ON CONFLICT`/upsert determinístico e seja idempotente;
6. produza exatamente 779 aplicadas e 540 mantidas no arquivo em duas execuções;
7. seja validado primeiro em uma nova restauração do dump V2.

Hoje esse restaurador não existe. Portanto não há comando de aplicação autorizado;
inventar SQL durante a janela seria NO-GO. `verify-personal-archive.sql` é somente leitura.

## Gate 5 — duas inicializações e smokes privados

Após catálogo e reconciliação aprovados:

```powershell
$compose = '.\deploy\v2\compose.v2-rc1.yml'
$envFile = '.\deploy\v2\.env.v2-rc1'
docker --context nekoflow-v2 compose --env-file $envFile -f $compose up -d backend-v2
docker --context nekoflow-v2 logs --since 10m backend-v2
docker --context nekoflow-v2 compose --env-file $envFile -f $compose stop backend-v2
docker --context nekoflow-v2 compose --env-file $envFile -f $compose start backend-v2
docker --context nekoflow-v2 logs --since 10m backend-v2
docker --context nekoflow-v2 compose --env-file $envFile -f $compose up -d frontend-v2
```

Executar `verify-v2-rc1.sql` antes, entre e depois das duas subidas. Qualquer diferença
de contagem é NO-GO. Confirmar nos logs: agendamentos desligados, seeders desligados,
AniList no boot desligado, nenhuma ingestão MangaLivre e nenhum bean HiAnime.

Smokes em `http://127.0.0.1:19080`, sem proxy público:

- login/logout, sessão, CSRF, 401/403 administrativo;
- home e busca sem `DRAFT`;
- ficha de anime, episódios e reprodução Sushi real;
- áudio japonês e legenda PT-BR somente quando comprovados;
- ficha de leitura, capítulos, manifesto e páginas MangaLivre;
- biblioteca, favoritos e progresso em amostra dos registros restaurados;
- SMTP real controlado e `/actuator/health` sem falha crítica.

## Gate 6 — inventário e backup final V44

Este gate exige outra autorização porque inicia o Docker Desktop antigo. Antes disso,
o tráfego externo deve estar bloqueado fora do daemon. Ao iniciar, há uma janela de
auto-start inevitável; por isso o operador deve aceitar formalmente o risco ou manter o
corte em NO-GO.

Assim que o daemon responder:

```powershell
docker --context desktop-linux ps -a --no-trunc
docker --context desktop-linux inspect nekoflow_true-backend-1 `
  --format '{{.Id}} {{.Config.Image}} restart={{.HostConfig.RestartPolicy.Name}}'
docker --context desktop-linux inspect nekoflow_true-frontend-1 `
  --format '{{.Id}} {{.Config.Image}} restart={{.HostConfig.RestartPolicy.Name}}'
docker --context desktop-linux inspect nekoflow_true-postgres-1 `
  --format '{{.Id}} {{.Config.Image}} restart={{.HostConfig.RestartPolicy.Name}}'
docker --context desktop-linux update --restart=no `
  nekoflow_true-backend-1 nekoflow_true-frontend-1 nekoflow_true-postgres-1
docker --context desktop-linux stop nekoflow_true-backend-1 nekoflow_true-frontend-1
```

Os nomes acima são os registrados no runbook V44; precisam ser confirmados pelo primeiro
`ps -a`. Não executar contra nomes divergentes.

Com somente o PostgreSQL V44 ativo e sem sessões escritoras:

```powershell
$stamp = Get-Date -Format 'yyyyMMdd-HHmmss'
$dump = "nekoflow-v44-final-$stamp.dump"
docker --context desktop-linux exec nekoflow_true-postgres-1 `
  pg_dump -U nekoflow -d nekoflow -Fc -f "/tmp/$dump"
docker --context desktop-linux cp `
  "nekoflow_true-postgres-1:/tmp/$dump" ".\runtime\backups\$dump"
Get-FileHash -Algorithm SHA256 ".\runtime\backups\$dump"
```

Restaurar e validar esse dump no daemon V2, em banco separado, antes de prosseguir.
Também salvar `docker inspect`, hashes das imagens, lista de volumes/redes e uma cópia
segura da configuração V44 sem imprimir segredos no terminal ou relatório.

## Gate 7 — GO/NO-GO e proxy

GO exige todos os itens:

- daemon V2 comprovadamente independente;
- V44 inventariada, escritores parados e backup final restaurado;
- imagens V2 com tags/digests registrados e hashes corretos;
- catálogo e provedores exatos em três verificações;
- duas inicializações sem mutação;
- exatamente 779 linhas pessoais aplicadas de modo idempotente e 540 arquivadas;
- login, permissões, home, busca, vídeo, leitura e SMTP aprovados;
- proxy identificado e rollback testável.

O repositório não contém a configuração do proxy externo; portanto ainda não existe um
comando exato de troca atômica. O inventário da janela deve identificar produto, arquivo,
upstream atual, upstream V2, comando de reload e comando de reversão. Sem isso, NO-GO.

A troca do proxy é uma autorização separada. Agendamentos permanecem desligados durante
a observação inicial. HiAnime continua desativado.

## Rollback e dados posteriores ao corte

Antes de voltar à V44:

1. fechar escrita na V2 e registrar o instante;
2. gerar dump completo V2 e exportar delta de usuários, biblioteca, favoritos, progresso,
   histórico, notificações, solicitações e auditoria criados após o corte;
3. parar V2 sem remover volumes;
4. restaurar proxy e imagens V44 preservadas;
5. não importar o delta cegamente: religar somente usuários e IDs compatíveis; referências
   exclusivas da V2 ficam arquivadas;
6. reabrir tráfego somente após smoke V44.

Dados novos nunca podem ser descartados para acelerar rollback.

## Validações executadas nesta preparação

- PASSOU: tag local e remota, objeto anotado, commit e ruleset GitHub.
- PASSOU: SHA-256 do JAR, ZIP e dump homologado.
- PASSOU: `docker compose config --quiet` sem contato com o daemon.
- PASSOU: três serviços com `restart: "no"`, nomes, rede e volumes exclusivos.
- PASSOU: flags de agendamento, seeders, AniList no boot e ingestões em `false`.
- PASSOU: nenhum sinalizador HiAnime ou provedor removido no overlay.
- PASSOU: `verify-v2-rc1.sql` sobre o PostgreSQL nativo isolado, com todas as contagens
  e provedores esperados.
- PASSOU: `verify-personal-archive.sql`, com 1.319 linhas e mapas 16/7/3.
- NÃO EXECUTADO: build de imagens, restore Docker, duas subidas, smokes e SMTP; exigem
  daemon isolado e autorização.
- NÃO EXECUTADO: inventário/backup V44; o Docker Desktop permaneceu parado.
- BLOQUEADO: aplicação das 779 linhas pessoais até existir restaurador auditado.
- BLOQUEADO: comando de troca do proxy até o proxy real ser identificado.

## Reteste após inicialização manual do Docker Desktop

Às 15:08 de 28/11/2026, o usuário iniciou o Docker Desktop para permitir novo
inventário. Nenhum contêiner foi parado, reiniciado ou modificado pelo procedimento de
auditoria.

O daemon `desktop-linux` iniciou automaticamente os seis serviços do projeto
`nekoflow_true`, todos ainda com `restart: unless-stopped`: backend, frontend,
PostgreSQL, Mailpit, `tia-fetcher` e `comix-fetcher`. A V44 ficou exposta nas portas
9080, 9090, 9432, 9025 e 9026. O backend e o frontend responderam HTTP 200 e o health
do backend retornou `UP`.

O banco continua em Flyway V44, porém não permaneceu congelado. Como
`NEKOFLOW_SCHEDULING_ENABLED=true`, uma sincronização Sushi foi admitida
automaticamente às 15:12 e terminou às 15:16:

- 642 obras examinadas;
- 641 marcadas como atualizadas;
- 19.582 episódios e 20.039 fontes reportados na auditoria;
- uma revisão e cinco falhas de metadados;
- uma tentativa de alterar identidade foi corretamente bloqueada pela política de
  autoridade.

O registro operacional V44 ainda possui dez provedores habilitados: AniList, Animes
Digital, Comix, FIB, HiAnime, MangaLivre, ManhwaBuddy, Sushi, TiaManhwa e WeebCentral.
HiAnime contínuo e snapshot permanecem desligados por ambiente, mas seu registro e
health check estão habilitados no banco. Os fetchers TiaManhwa e Comix também foram
iniciados; TiaManhwa ficou `unhealthy` e Comix `healthy`.

Conclusão do reteste: a preocupação com `unless-stopped` foi confirmada. O Docker
Desktop atual não pode ser tratado como ambiente isolado da V2, e a V44 precisa de um
novo backup consistente depois que seus escritores forem interrompidos numa janela
autorizada. O dump anterior ao início continua importante para auditoria, mas já não é
o retrato mais recente do banco real.
