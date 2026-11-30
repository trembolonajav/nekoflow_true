# Fechamento dos gates para a primeira subida privada da V2

Data: 30/11/2026 (America/Sao_Paulo)

## Decisão

**NO-GO para iniciar a V2 neste momento.** Gates 2 e 3 passaram. O Gate 1 está
preparado, mas ainda não pode ser comprovado porque só existe a distribuição WSL
`docker-desktop`; não há daemon independente instalado. Instalar/iniciar esse daemon
exige a próxima autorização.

Além disso, a inspeção ao final encontrou a V44 novamente ativa desde aproximadamente
12:04 BRT, embora todos os seis contêineres mantenham `restart=no`. Backend, PostgreSQL,
Tia, Comix e Mailpit estavam em execução; o frontend estava encerrado. Isso indica uma
subida/recriação explícita por Compose, não reinício causado pela política. Nenhum desses
contêineres foi iniciado, parado ou alterado nesta rodada.

## Gate 1 — daemon Docker independente

Estado: **PREPARADO / NÃO COMPROVADO**.

- `wsl --list --verbose` mostrou apenas `docker-desktop` (WSL2).
- Um Docker context diferente não satisfaz o requisito quando aponta para o mesmo daemon.
- Foram versionados socket, armazenamento, PID, ponte e pool de rede exclusivos.
- O preflight recusa `docker-desktop`, `DockerRootDir` diferente e qualquer contêiner ou
  volume com indícios da V44.
- Nenhuma distro, engine, serviço, rede ou volume foi instalado/iniciado nesta etapa.

Arquivos: `deploy/v2/daemon/*` e `deploy/v2/preflight-independent-daemon.ps1`.

## Gate 2 — imagens imutáveis linux/amd64

Estado: **PASSOU**.

Digests de plataforma obtidos pela API oficial do Docker Hub em 30/11/2026:

| Uso | Tag de referência | Digest linux/amd64 |
| --- | --- | --- |
| Java | `eclipse-temurin:17-jre` | `sha256:ed52690644b501b24e9160c3483d03bf447989ff20a8b124aa78bfea682be283` |
| unpack | `alpine:3.21` | `sha256:2d8a11041a92082ba21e364dec73559ce44f1de69b60fa68315f6d3774e59117` |
| frontend | `nginx:1.27-alpine` | `sha256:62223d644fa234c3a1cc785ee14242ec47a77364226f1c811d2f669f96dc2ac8` |
| banco | `postgres:16-alpine` | `sha256:9d9e487c1bd6413c52ccb3c02f46c8e37fa1e1d1a32a84519eb4e68d0ad1da30` |

O manifesto registra também os digests dos índices das tags. O arquivo de ambiente de
exemplo usa os manifests específicos de `linux/amd64`; nenhuma tag mutável será usada no
pull. A tag Git protegida `v2.0.0-rc1` continua em
`5fa4831c7dd0740619703b221d1f589ad5cb9def`.

## Gate 3 — 1.489 linhas pessoais

Estado: **PASSOU em banco nativo descartável**.

Origem restaurada: `nekoflow_v44_final_gate3_isolated`.
Destino restaurado: `nekoflow_v2_gate3_isolated`.

O reconciliador não usa título ou slug aproximado. Obras exigem identificador externo
`CONFIRMED`; episódios usam URL de origem exata e, apenas como fallback dentro da obra já
confirmada, posição canônica; capítulos seguem a mesma política. Somente vínculos para
obra `PUBLISHED` são restaurados.

Resultado do dry-run e das duas aplicações:

| Medida | Resultado |
| --- | ---: |
| Linhas V44 auditadas | 1.489 |
| `RESTORE` | 925 |
| `ARCHIVE` | 564 |
| Primeira aplicação | 925 inserções + 1 hash de senha atualizado por ID/identidade exatos |
| Segunda aplicação | 0 inserções + 0 atualizações |
| Obras mapeadas / não resolvidas | 16 / 18 |
| Episódios mapeados / não resolvidos | 9 / 1 |
| Capítulos mapeados | 3 |

Motivos das 564 linhas preservadas sem religação: 391 obras não publicadas, 167 obras
sem identidade confirmada, 5 referências a episódio não resolvidas e 1 rota de
notificação insegura. O arquivo histórico original de 1.319 linhas permaneceu intacto,
e o novo snapshot auditável contém todas as 1.489 linhas.

As duas referências novas de episódio foram confirmadas por URL de origem única:

- `63c4d0d1-fe8d-4c9b-a60b-de9079dcbf5f` ->
  `9a2a9163-9ae4-4575-9059-5e12044264f0`;
- `6e5fbc51-4838-4733-baef-8ecc847d5345` ->
  `00954217-bfe2-46ee-bbff-7240d9b07db0`.

O número anterior 779/540 não foi forçado no código. A reapuração por linha do backup
final, incluindo 170 linhas novas, produz 925/564. Isso é mais conservador que a premissa
antiga quanto ao arquivo (564, não 540) e é reproduzível pelo SQL de verificação.

O catálogo ficou inalterado antes/depois: 2.387 obras, 1.625 temporadas, 2.296 episódios,
61.960 capítulos, 2.691 fontes Sushi e 62.245 fontes MangaLivre. Permanecem 110 animes e
752 leituras publicados; zero vínculo pessoal restaurado aponta para obra `DRAFT`.

## Validações executadas

| Validação | Estado | Resultado |
| --- | --- | --- |
| Hashes/tag/artefatos RC1 | PASSOU | JAR, ZIP, dump e tag conferidos |
| Reconciliador Python | PASSOU | compilação, dry-run e duas aplicações |
| SQL pós-reconciliação | PASSOU | 1.489 auditadas, 925/564, arquivo antigo intacto |
| Compose V2 (`config --quiet`) | PASSOU | sem iniciar serviços |
| Build backend sem testes | PASSOU | `mvn -q -DskipTests package` |
| Frontend | PASSOU | 45/45 testes e build Vite |
| PowerShell/JSON operacionais | PASSOU | sintaxe validada |
| Suíte backend completa | NÃO VALIDADO | tentou usar Testcontainers no Docker Desktop; foi interrompida e o Ryuk removeu os temporários |
| Primeira subida privada | NÃO EXECUTADO | bloqueada pelo Gate 1 |

A tentativa da suíte backend não reiniciou nem modificou contêineres V44, mas não vale
como evidência do daemon isolado. O contêiner Ryuk temporário foi removido automaticamente.

## Próxima autorização e sequência exata

A próxima autorização deve abranger somente instalação e comprovação do daemon dedicado:

1. importar uma distribuição WSL2 dedicada como `NekoFlowV2` em diretório próprio;
2. manter a integração Docker Desktop desabilitada para essa distribuição;
3. instalar Docker Engine dentro dela;
4. copiar `daemon/daemon.json` para `/etc/docker/nekoflow-v2-daemon.json` e a unit dedicada
   para `/etc/systemd/system/docker-nekoflow-v2.service`;
5. iniciar exclusivamente `docker-nekoflow-v2.service`;
6. executar `preflight-independent-daemon.ps1` e exigir quatro `PASSOU`;
7. confirmar que o daemon dedicado não lista contêineres/volumes V44;
8. fazer pulls pelos quatro digests, construir imagens com nomes V2 e conferir
   `RepoDigests`/labels;
9. somente após novo GO, restaurar uma nova cópia do dump V2 no volume V2, executar o
   reconciliador e subir a aplicação em `127.0.0.1:19080`/`127.0.0.1:19090`;
10. não tocar no proxy e não realizar o corte nessa janela privada.

Antes do corte definitivo, a V44 deverá ser novamente contida e receber um backup final
novo, porque está ativa e o backup de 28/11 já não pode ser considerado o retrato atual.
