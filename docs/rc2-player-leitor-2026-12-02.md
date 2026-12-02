# NekoFlow V2 RC2 — player Sushi e leitor canônico

Data da validação final: 2 de dezembro de 2026.

## Decisão

**GO para congelar a RC2 e mantê-la em validação privada.** Esta decisão não autoriza
corte público, alteração de proxy ou qualquer operação sobre a V44.

Os dois bloqueadores funcionais da RC1 foram corrigidos e comprovados com conteúdo
real no Docker Engine independente da distribuição WSL `NekoFlowV2`.

## Causas-raiz

### Player Sushi HLS

O proxy anterior transmitia somente o manifesto inicial. As referências relativas de
segmentos, variantes, chaves e mapas permaneciam apontando para caminhos abaixo de
`/stream`, que não existiam. O `hls.js` carregava o manifesto e falhava no primeiro
segmento ofuscado, por exemplo `seg-1-v1-a1.webp`.

Durante a validação da correção também foi encontrado um erro de integração com o
Spring MVC: um `StreamingResponseBody` era retornado por um método declarado como
`ResponseEntity<?>`, e o Spring tentava serializar a lambda. O contrato foi tornado
explicitamente `ResponseEntity<StreamingResponseBody>` para playlists, MP4 e demais
recursos.

### Leitor MangaLivre

A navegação pública ainda possuía atalhos numéricos específicos que desviavam obras
reais para o leitor demonstrativo. A rota canônica exige UUID de capítulo e edição;
o fallback antigo fabricava `/leitor?obra=N&cap=N` e podia abrir a demonstração de
Solo Leveling.

## Correções aplicadas

- proxy HLS com URLs locais HMAC-SHA256, expiração e vínculo ao episódio/fonte;
- reescrita de segmentos, variantes, `EXT-X-KEY` e `EXT-X-MAP`;
- validação de esquema, host, porta, DNS público e redirects a cada recurso;
- bloqueio de IP literal, rede privada, userinfo, fragmento e host fora da allowlist;
- preservação de Range para MP4 e segmentos HLS;
- rota legada de leitura estrita, usando ID numérico da obra e número exato do
  capítulo, com 404 para ausência e 409 para ambiguidade;
- remoção dos atalhos demonstrativos da ficha, navegação, releases e leitor reais;
- links de notificação/release resolvidos por identidade canônica única;
- Compose e Dockerfiles próprios para RC2 privada, sem recriar PostgreSQL ou Mailpit;
- inicialização serializada: o frontend só inicia depois que o contêiner backend criou
  seu alias na rede, evitando falha de resolução do Nginx durante recriação simultânea;
- preflight ajustado para aceitar somente imagens NekoFlow versionadas como
  `v2.0.0-*`, continuando a rejeitar imagens V44/legadas.

## Evidência real de reprodução

Fixture HLS: `Shiotaiou no Satou-san ga Ore ni dake Amai`, episódio 1.

| Verificação | Resultado |
| --- | --- |
| Manifesto pelo proxy | HTTP 200, `application/vnd.apple.mpegurl` |
| Referências relativas | reescritas para `/stream/resource` com assinatura e expiração |
| Primeiro `seg-1-v1-a1.webp` | HTTP 206, `video/MP2T`, Range 0–4095/1.597.624 |
| Player no navegador | `readyState=4`, duração 1.420,16 s |
| Reprodução real | `currentTime` avançou de 0 para 3,69 s, sem erro de mídia |
| Regressão MP4 | HTTP 206, Range 0–4095/78.112.087, `video/mp4` |

## Evidência real de leitura

Fixture: `Time-Limited Genius Dark Knight`, capítulo 173, edição
`59872c3b-c8aa-56fc-881c-ec72a8a9f1ae`.

- manifesto real com 14 páginas;
- primeira e última páginas carregadas como imagens de 800 px de largura;
- nenhuma referência a Solo Leveling no leitor real;
- “Próximo capítulo” navegou para o UUID canônico do capítulo 174 mantendo a edição;
- `/leitor?obra=165182&cap=173` resolveu exatamente para o capítulo/edição canônicos;
- o redirecionamento legado abriu as mesmas 14 páginas reais.

## Testes automatizados

| Suíte | Resultado |
| --- | --- |
| Backend completo/Testcontainers | 140 testes, 0 falhas, 0 erros, 4 ignorados |
| Frontend | 46 testes, 46 aprovados |
| Build backend | aprovado |
| Build frontend | aprovado; aviso não bloqueante de chunk acima de 500 KiB |
| Recriação simultânea no Compose | backend iniciado antes do frontend; ambos HTTP 200 |
| Assinatura HLS | vínculo, adulteração e expiração aprovados |
| Reescrita HLS | segmento `.webp`, variante, chave e mapa aprovados |
| SSRF/allowlist | formas proibidas e hosts inesperados rejeitados |
| Arquitetura/reset | aprovado no snapshot completo do repositório |

Os quatro testes ignorados são campanhas live de importação externa e continuaram
desativados por requisito. Nenhuma importação ou agendamento foi iniciado.

## Integridade e duas inicializações

As contagens abaixo foram idênticas antes e depois de duas reinicializações do backend.
Ambas responderam health `UP`; o `ContentSeeder` registrou zero documentos novos.

| Entidade | Antes | Depois |
| --- | ---: | ---: |
| Obras | 2.387 | 2.387 |
| Episódios | 2.296 | 2.296 |
| Capítulos | 61.960 | 61.960 |
| Fontes Sushi | 2.691 | 2.691 |
| Fontes MangaLivre | 62.245 | 62.245 |
| Animes publicados | 110 | 110 |
| Leituras publicadas | 752 | 752 |

## Isolamento

- daemon: `unix:///run/nekoflow-v2/docker.sock`;
- data-root: `/var/lib/nekoflow-v2/docker`;
- frontend privado: `127.0.0.1:19080`;
- backend privado: `127.0.0.1:19090`;
- PostgreSQL e Mailpit somente na rede privada existente da V2;
- `restart: no`, seeders/importações/agendamentos automáticos desligados;
- preflight confirmou ausência de socket/mount do Docker Desktop e de recursos V44;
- o socket temporário usado pelo Testcontainers foi removido ao término da suíte;
- a V44, seu banco, seus volumes, suas imagens e seu proxy não foram alterados.

Backup privado anterior à RC2 preservado:

- arquivo: `/opt/nekoflow-v2/nekoflow-v2-private-pre-rc2-20261201-1200.dump`;
- SHA-256: `3a14ed04dbbf57d34c683c4ce3e2230dcd3eaa1e36fbfb51861ed95532d51fdb`;
- restauração completa previamente validada em banco descartável.

## Pendências fora do escopo

- envio SMTP externo não foi exercitado; a instalação privada usa Mailpit;
- campanhas live de importação permaneceram desligadas;
- corte público e troca de proxy exigem autorização separada e novo backup final da
  V44 imediatamente antes da janela.
