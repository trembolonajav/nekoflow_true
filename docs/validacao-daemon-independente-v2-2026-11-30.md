# Validação do daemon Docker independente — NekoFlow V2

Data: 30/11/2026 — America/Sao_Paulo

## Decisão

**GO para o isolamento do Gate 1.** Esta decisão autoriza solicitar a futura subida
privada, mas não inicia nem autoriza PostgreSQL V2, backend, frontend, importações,
restauração, proxy ou corte.

Ao final desta validação:

- a distro `NekoFlowV2` está `Stopped`;
- `docker-nekoflow-v2.service` está `disabled` e `inactive`;
- `docker.service`, `docker.socket` e `containerd.service` permanecem mascarados;
- não existe socket Docker ativo dentro da distro;
- a V44 não foi parada, reiniciada, recriada ou modificada por esta operação.

## Distro e instalação

- distribuição: Ubuntu 24.04.5 LTS (Noble), WSL2, AMD64;
- diretório: `C:\WSL\NekoFlowV2`;
- imagem oficial Canonical: `noble-wsl-amd64.wsl`;
- SHA-256 verificado: `7EC299AC9FFAD201B7AD1570F92B83AA49AA899762D8CA871B53472E4345F088`;
- Docker Engine/CLI: `29.10.1`;
- containerd: `2.4.2`;
- Buildx: `0.39.1`;
- Compose: `5.8.1`.

Versões de pacote completas:

- `docker-ce=5:29.10.1-1~ubuntu.24.04~noble`;
- `docker-ce-cli=5:29.10.1-1~ubuntu.24.04~noble`;
- `containerd.io=2.4.2-4~ubuntu.24.04~noble`;
- `docker-buildx-plugin=0.39.1-1~ubuntu.24.04~noble`;
- `docker-compose-plugin=5.8.1-1~ubuntu.24.04~noble`.

## Fronteiras comprovadas

| Controle | Evidência | Estado |
| --- | --- | --- |
| Socket | `unix:///run/nekoflow-v2/docker.sock` | PASSOU |
| Socket padrão | `/var/run/docker.sock` ausente | PASSOU |
| Armazenamento | `/var/lib/nekoflow-v2/docker` | PASSOU |
| ID do daemon | `639925ed-96e8-400e-8d11-c7beae48ffe6` | PASSOU |
| Rede bridge | `172.31.240.0/24` | PASSOU |
| Pool de redes | `172.31.0.0/16`, blocos `/24` | PASSOU |
| Integração Desktop | lista vazia; integração padrão desativada | PASSOU |
| Windows PATH/interop | desativados em `wsl.conf` | PASSOU |
| Automount Windows | `/mnt/c` ausente | PASSOU |
| Dados Desktop/Windows | árvores vazias no namespace do daemon | PASSOU |
| Recursos V44 | nenhum contêiner, volume, rede ou imagem privada visível | PASSOU |
| Portas privadas V2 | nenhuma escuta em `19080`/`19090` | PASSOU |

Sub-redes existentes do Docker Desktop eram `172.17.0.0/16` a `172.22.0.0/16`;
a rede WSL do host era `172.27.240.0/20`. Não houve sobreposição com `172.31.0.0/16`.

Hashes instalados:

- `/etc/wsl.conf`: `7146ffd908bd5c1e34bc09314970f90130464043f67092606953acc28651c3a7`;
- `/etc/docker/nekoflow-v2-daemon.json`:
  `7389eb3f600b7fab152475e6d9ba1de3c84a4c755ceec492c0642c82cc1db34d`;
- `/etc/systemd/system/docker-nekoflow-v2.service`:
  `7664aa4f451b61a5cdc407d7d153563d780cdd42b8f2229bc1d6473054f569ce`.

## Testes

1. `preflight-independent-daemon.ps1`: todos os cinco controles passaram.
2. `hello-world:latest`: executou e o contêiner foi removido.
3. Alpine fixado pelo digest aprovado: executou duas provas de isolamento.
4. Bind de `/mnt/c`: conteúdo do host invisível ao contêiner.
5. Bind de `/mnt/wsl/docker-desktop`: conteúdo do Desktop invisível ao contêiner.
6. CLI e Compose foram executados pelo wrapper com `DOCKER_HOST` explícito.
7. O wrapper também fixa `TESTCONTAINERS_DOCKER_SOCKET_OVERRIDE`; como o socket padrão
   não existe, não há fallback silencioso para Docker Desktop.

A suíte backend/Testcontainers completa permanece para a próxima janela privada, quando
o código for copiado para dentro da distro. Não foi executada nesta autorização.

O daemon dedicado terminou contendo zero contêineres, zero volumes, as três redes padrão
e somente as imagens públicas descartáveis `hello-world` e Alpine. Nenhuma imagem da V44
ou imagem privada do NekoFlow foi encontrada.

## Investigação da reativação V44

A causa foi identificada com evidência nos logs do Docker Desktop:

- em `30/11/2026 12:04:23 BRT`, a GUI enviou `POST /compose/bulk/:action`;
- o payload identificou `C:\projetos\Nekoflow_True\docker-compose.yml` e o projeto
  `nekoflow_true`;
- os seis contêineres mantinham `restart=no`; portanto não foi reinício automático;
- os IDs dos contêineres eram antigos e não mudaram, indicando partida dos contêineres
  existentes pela ação em massa da interface.

Estado observado: backend, PostgreSQL, Tia, Comix e Mailpit ativos; frontend encerrado.
O backend tinha `NEKOFLOW_SCHEDULING_ENABLED=true` e `SUSHI_ANIMES_ENABLED=true`, com
atraso inicial de 180 segundos e intervalo de seis horas. A auditoria do banco registrou:

- `CATALOG_CHANGE_BLOCKED` às `12:11:35 BRT`;
- `SUSHI_ANIMES_ARCHIVE_SYNC` às `12:11:35 BRT`.

Consequentemente, a V44 continua sendo um banco mutável. Antes do corte público será
obrigatório contê-la novamente, gerar backup atualizado e refazer o delta/reconciliador
se o total pessoal tiver mudado.

## Próxima janela — ainda não autorizada

1. iniciar a distro `NekoFlowV2`;
2. iniciar temporariamente `docker-nekoflow-v2.service`;
3. executar o preflight e abortar diante de qualquer falha;
4. copiar código, artefatos e dump para o filesystem interno, sem reativar automount;
5. executar a suíte backend/Testcontainers contra o socket dedicado;
6. construir as imagens V2 pelos digests fixados;
7. restaurar o banco V2 em volume exclusivamente V2;
8. aplicar a reconciliação idempotente no banco privado;
9. subir somente em `127.0.0.1:19080` e `127.0.0.1:19090`;
10. executar os smokes privados, sem proxy e sem corte.
