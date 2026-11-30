# Daemon Docker independente do NekoFlow V2

Estes arquivos não instalam nem iniciam serviços automaticamente. Qualquer instalação
ou inicialização exige uma autorização operacional separada.

Em 30/11/2026 a instalação autorizada foi concluída na distro `NekoFlowV2`. O serviço
dedicado permanece desabilitado e deve ser iniciado manualmente apenas durante uma
janela autorizada. Não habilite autostart.

O gate somente passa com uma distribuição WSL/VM própria (`NekoFlowV2`), Docker Engine
instalado dentro dela e integração com Docker Desktop desabilitada. Um Docker context
apontando ao `desktop-linux` não constitui isolamento.

## Fronteiras obrigatórias

- armazenamento: `/var/lib/nekoflow-v2/docker`;
- socket: `/run/nekoflow-v2/docker.sock`;
- ponte: `nekoflow-v2-br0` / `172.31.240.0/24`;
- nenhum bind mount de `/var/run/docker.sock`, `/mnt/wsl/docker-desktop` ou volumes V44;
- serviço dedicado com `Restart=no`;
- Compose V2 executado dentro da distro com `DOCKER_HOST` fixado no socket acima.

Copiar `daemon.json` para `/etc/docker/nekoflow-v2-daemon.json` e
`docker-nekoflow-v2.service` para `/etc/systemd/system/` só durante a janela autorizada.
Antes da primeira subida, executar `preflight-independent-daemon.ps1`; qualquer falha é
NO-GO.

`wsl.conf` desabilita automount e interop do Windows. O serviço usa
`InaccessiblePaths` para apresentar `/mnt/c`, `/mnt/d` e `/mnt/wsl/docker-desktop` como
árvores vazias dentro do namespace do daemon. O wrapper
`../invoke-independent-daemon.ps1` fixa `DOCKER_HOST` e
`TESTCONTAINERS_DOCKER_SOCKET_OVERRIDE`; ele não inicia o serviço automaticamente.

## Riscos que impedem a instalação automática nesta etapa

1. Importar/iniciar uma distro pode habilitar integração do Docker Desktop e expor o
   socket antigo se a configuração for feita incorretamente.
2. Reutilizar `data-root`, socket, ponte, nomes de volume ou contextos pode permitir que
   comandos destinados à V2 alcancem a V44.
3. Faixas de rede sobrepostas podem desviar tráfego entre ambientes.
4. Executar o Compose antes do preflight pode criar volumes no daemon errado.

Por isso a preparação é versionada agora, mas instalar/iniciar o daemon e fazer pulls
pertencem à próxima autorização.
