# Contenção e preservação da V44 — execução de 28/11/2026

Janela iniciada às 17:46 (America/Sao_Paulo). Escopo encerrado após contenção,
backup e restauração. Nenhuma imagem V2 foi construída, nenhum banco V2 foi iniciado,
nenhum reset foi executado e o proxy não foi alterado.

## Resultado

A V44 está preservada e sem escritores da aplicação. Os seis contêineres receberam
`restart=no`. Backend, frontend, Tia, Comix e Mailpit foram parados; somente o
PostgreSQL original permanece ativo e saudável para preservação. Não há conexão de
aplicação no banco nem importação `RUNNING`/`QUEUED`.

O sexto contêiner é o `nekoflow_true-mailpit-1`. Ele fornece SMTP local e não possui
conexão ou volume de banco.

## Estado dos contêineres

| Contêiner | Imagem preservada | Estado final | Restart | Papel/escrita |
| --- | --- | --- | --- | --- |
| `nekoflow_true-backend-1` | `3b9fb9f4ba11…` | parado, exit 143 | `no` | escritor principal; scheduler estava ativo |
| `nekoflow_true-frontend-1` | `b9c430e95b21…` | parado, exit 0 | `no` | frontend/proxy interno; não escreve diretamente |
| `nekoflow_true-postgres-1` | `81bd698b4594…` | ativo e saudável | `no` | banco V44; único serviço mantido ativo |
| `nekoflow_true-mailpit-1` | `96b8894a6f69…` | parado, exit 0 | `no` | SMTP local; não escreve no PostgreSQL |
| `nekoflow_true-tia-fetcher-1` | `9c92afe2b669…` | parado, exit 137 | `no` | gateway Tia antigo; estava `unhealthy` |
| `nekoflow_true-comix-fetcher-1` | `8a9acac020f4…` | parado, exit 0 | `no` | gateway Comix antigo; estava `healthy` |

Rede preservada: `nekoflow_true_default`. Volumes preservados sem recriação:
`nekoflow_true_pgdata` e `nekoflow_true_media`.

Os nomes das variáveis foram inventariados sem registrar valores no relatório. O
backend continha controles AniList, Sushi, HiAnime, FIB, Tia, Comix, WeebCentral,
ManhwaBuddy, banco, SMTP, sessão e mídia. Os fetchers possuíam somente seus segredos e
URLs operacionais. A cópia confidencial do `.env` anterior está no diretório de backup,
fora do Git; ela não deve ser publicada ou anexada a relatórios.

## Backup final V44

- Arquivo: `runtime/backups/v44-containment-20261128-174623/nekoflow-v44-final-20261128-174623.dump`
- Formato: PostgreSQL custom (`pg_dump -Fc`).
- Tamanho: 189.492.537 bytes.
- SHA-256: `7EC41B52FB2B29F89801F586E2B1C39C20DD77259C6E82C0F33D9E45BDC314AB`.

O dump foi restaurado com `pg_restore --no-owner --exit-on-error` em um PostgreSQL
16 separado:

- contêiner: `nekoflow-v44-restorecheck-20261128-174623`;
- volume: `nekoflow_v44_restorecheck_20261128_174623`;
- restart: `no`;
- estado final: parado, volume preservado.

## Validação da restauração

Origem e restauração produziram exatamente as mesmas contagens:

| Estrutura | Quantidade |
| --- | ---: |
| Flyway | 44 |
| Usuários | 3 |
| Obras | 101.996 |
| Temporadas | 2.246 |
| Episódios | 24.641 |
| Fontes de episódio | 45.437 |
| Edições | 103.610 |
| Capítulos | 462.258 |
| Fontes de capítulo | 462.926 |
| Identificadores externos | 198.174 |
| Favoritos | 6 |
| Biblioteca | 27 |
| Progresso legado | 144 |
| Progresso de episódio | 10 |
| Progresso de capítulo | 4 |
| Atividades | 7 |
| Histórico de atividade | 27 |
| Follows | 16 |
| Solicitações | 4 |
| Notificações | 378 |

As 414 constraints do banco restaurado estão validadas e há zero índice inválido ou
incompleto.

## Sincronização Sushi após o auto-start

Execução: `c8b27c4a-5303-4518-887e-2b10bc859977`, iniciada às 15:12 e concluída às
15:16 de 28/11/2026.

- 642 obras examinadas;
- 641 itens `UPDATED`;
- zero obras criadas;
- 19.582 episódios e 20.039 fontes reportados;
- uma obra em revisão (`source_key=1216`), sem vínculo Sushi confirmado;
- zero falha integral de obra;
- cinco falhas de metadados detalhados, todas HTTP 204 na ficha, com dados básicos
  obtidos pelo sitemap:
  - Sushi `628` → obra `910000329`, 21 episódios/fontes;
  - Sushi `629` → obra `910000177`, 12 episódios/fontes;
  - Sushi `750` → obra `920000171`, 13 episódios/fontes;
  - Sushi `951` → obra `920000265`, 13 episódios/fontes;
  - Sushi `952` → obra `920000264`, 12 episódios/fontes.

A autoridade bloqueou corretamente a tentativa de alteração de identidade da obra
`1216`: ator `SUSHI`, campo `identity`, decisão `DENY_SCOPE`.

## Provedores ainda registrados na V44

O banco preservado contém dez registros habilitados: AniList, Animes Digital, Comix,
FIB, HiAnime, MangaLivre, ManhwaBuddy, Sushi, TiaManhwa e WeebCentral. Isto descreve a
V44 histórica e não deve ser copiado para a V2. HiAnime estava desligado por variável
de ambiente, apesar do registro e health check habilitados no banco.

## Imagens, mídia e configurações preservadas

As seis imagens receberam tags `v44-contained-20261128-174623` e foram exportadas:

- `nekoflow-v44-images-20261128-174623.tar`
- tamanho: 3.525.084.672 bytes;
- SHA-256: `0CEBBEDD085102BF5577C3141CD38E8FF50752BB704705FF8F98AE6BCF728722`.

O TAR possui estrutura OCI/Docker legível e contém os blobs das imagens, incluindo o
backend `3b9fb9f4…`.

Volume de mídia arquivado em `nekoflow-v44-media-20261128-174623.tar.gz`, 113 bytes,
SHA-256 `7BAF2B9FBD56ADBF37CB71288842E40BB117EA656401FB85E4CF00025C5445BF`.

Configurações anteriores e posteriores à contenção foram preservadas no mesmo diretório.
Os arquivos posteriores têm:

- `post-containment.env`: `FB3914942F3EA389F2A7F28987D19F4DE97683D47A2056DCF8D78F0A546701BA`;
- `post-containment.docker-compose.yml`: `D0F3350AEE391411A87451FAD7B273CDF396564DE4FA3110DCBF3652B9B5B3C6`;
- `post-containment.compose.production.yml`: `92AF32C96F999B533C7A91AD39A4B7749F76B1D33D856F17408D74580D594D2E`.

## Proteção contra reinício futuro

Além de atualizar os contêineres existentes, os dois arquivos Compose agora usam
`restart: "no"`. O padrão de `NEKOFLOW_SCHEDULING_ENABLED` passou a `false`, e o `.env`
local também foi alterado para `false`. Assim, uma futura recriação não restaura
automaticamente a política que causou o incidente.

Tia e Comix não aparecem mais no Compose atual, mas seus contêineres históricos foram
explicitamente contidos e preservados.

## Próximos passos

1. Manter o PostgreSQL V44 ativo somente enquanto necessário; ele está sem clientes de
   aplicação e com `restart=no`.
2. Versionar/revisar as mudanças operacionais de Compose separadamente da tag RC1.
3. Criar um daemon Docker realmente independente para a V2.
4. Construir/restaurar a V2 somente após nova autorização.
5. Resolver o restaurador idempotente das 779 linhas pessoais e identificar o proxy
   real antes de solicitar o corte.

A autorização desta janela termina aqui. A V2 continua não implantada.
