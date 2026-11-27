# Relatório final de prontidão — NekoFlow V2 isolado

Data: 27/11/2026. Este relatório cobre exclusivamente a homologação nativa isolada.
O Docker Desktop não foi iniciado, a produção V44 não foi alterada e nenhum corte foi
executado.

## Resultado executivo

O catálogo V2 foi reconstruído e validado com AniList, Sushi Animes e MangaLivre. A
publicação controlada foi aplicada somente no banco de homologação. HiAnime permanece
preservado no código e no registro central, porém desabilitado e sem health check. Os
demais provedores antigos não possuem serviço, endpoint, job, seletor frontend ou
serviço Compose ativo no candidato.

O candidato está tecnicamente pronto para a preparação de uma janela de corte
controlada. O corte continua dependendo de autorização separada e de um runbook que
preserve a V44. Esta homologação não autoriza deploy.

## Ambiente isolado

- PostgreSQL 17 nativo, escutando apenas em `127.0.0.1:9544`.
- Banco de origem histórica: `nekoflow_v44_snapshot`, restaurado de backup.
- Banco V2: `nekoflow_catalog_reset_homolog_native`, Flyway V44.
- Docker Desktop e todos os contêineres V44 permaneceram desligados.
- Backup final: `runtime/backups/nekoflow-v2-homolog-native-20261127-1333.dump`.
- O backup possui 609 entradas, 9.561.286 bytes e foi restaurado em um segundo banco
  isolado. A restauração reproduziu 2.387 obras, 61.960 capítulos, 862 obras publicadas
  e as 1.319 linhas do arquivo pessoal.

## Catálogo final

| Estrutura | Quantidade |
| --- | ---: |
| Obras | 2.387 |
| Temporadas | 1.625 |
| Episódios | 2.296 |
| Fontes de episódio Sushi | 2.691 |
| Edições de leitura | 762 |
| Capítulos | 61.960 |
| Fontes de capítulo MangaLivre | 62.245 |
| Identificadores externos | 4.350 |

Visibilidade final:

- Animação: 110 `PUBLISHED` e 1.515 `DRAFT`.
- Leitura: 752 `PUBLISHED` e 10 `DRAFT`.
- Violações da política de publicação: zero.
- Órfãos de temporada, episódio, fonte, edição, capítulo ou fonte de capítulo: zero.
- Duplicatas canônicas de episódios, capítulos, fontes ou identidades confirmadas: zero.

## AniList e Sushi

- O inventário AniList congelado de 01/01/2025 a 26/11/2026 criou 1.625 animes e 704
  relações. A repetição retornou 1.625 itens sem alteração. O item AniList 195448 foi
  rejeitado por formato ausente/não suportado e permaneceu fora do catálogo.
- Foram migradas 311 identidades Sushi confirmadas.
- Primeira sincronização Sushi: 142 obras atualizadas e 500 mantidas em revisão.
- Segunda sincronização Sushi: 142 sem alteração, 500 em revisão e zero falhas.
- O Sushi não criou obras, não alterou identidades AniList e não escreveu fontes de
  outro provedor.

## MangaLivre

- 762 identidades confirmadas foram migradas, com 762 edições pt-BR e 208 vínculos
  AniList de leitura preservados.
- O cliente foi adaptado ao HTML atual (`data-manga-id` e `.chapter-item`), com retry
  limitado para 429/5xx/timeout e sem dependência do endpoint removido
  `slimeread/v1/chapters`.
- O lote é administrativo, não agendado, protegido contra concorrência, não executa no
  boot e não cria obras.
- Passagem estabilizada 1: 762 `UNCHANGED`, 63 `REVIEW`, zero falhas.
- Passagem 2: 761 `UNCHANGED`, uma obra atualizada e 63 `REVIEW`. A atualização foi
  legítima: `Time-Limited Genius Dark Knight` passou de 172 para 175 capítulos entre as
  leituras; as URLs dos capítulos 173–175 foram registradas na trilha de auditoria.
- Sonda final após absorver a mudança remota: 762 `UNCHANGED`, 63 `REVIEW`, zero
  atualizações e zero falhas.
- As 63 entradas sem identidade confirmada ficaram em quarentena e não receberam obra,
  edição, capítulo ou fonte.

Um teste operacional inicialmente recebeu nomes incorretos para as propriedades de
licenciamento. A política bloqueou a ingestão, mas o contexto ativou um seeder legado e
inseriu 184 fichas demonstrativas. As 184 linhas foram identificadas pelo intervalo
exclusivo de criação, removidas, e a contagem original de 2.387 obras foi restaurada e
revalidada. As execuções seguintes fixaram explicitamente
`nekoflow.startup.catalog-writes-enabled=false`. Isso deve constar também no runbook de
corte, ainda que o padrão do candidato já seja `false`.

## Publicação controlada

- Prévia: 110 animes e 752 leituras elegíveis.
- Aplicação: 862 obras e suas temporadas elegíveis publicadas apenas na homologação.
- Repetição da prévia: zero itens restantes, comprovando idempotência.
- Animação exige AniList confirmado, Sushi confirmado e fonte Sushi habilitada.
- Leitura exige MangaLivre confirmado e fonte MangaLivre habilitada.
- Nenhuma obra com identidade `AMBIGUOUS`, `REVIEW` ou `REJECTED` foi publicada.

## Arquivo pessoal

As 1.319 linhas pessoais permanecem arquivadas; nenhum histórico foi restaurado nesta
rodada. Foram gravados somente mapas de IDs, duas vezes, com o mesmo resultado:

| Mapa | Mapeado | Não resolvido | Conflito |
| --- | ---: | ---: | ---: |
| Obra | 16 | 18 | 0 |
| Episódio | 7 | 1 | 0 |
| Capítulo | 3 | 0 | 0 |

Os mapas usam apenas identificador externo confirmado, URL exata e posição canônica
única. Títulos nunca são usados. As 19 referências não resolvidas devem permanecer sem
associação até que surja evidência forte; não são bloqueio para preservar o arquivo.

## Inventário de provedores

| Provedor | Estado V2 | Papel |
| --- | --- | --- |
| AniList | Ativo | Metadados canônicos |
| Sushi Animes | Ativo | Episódios e reprodução autorizada |
| MangaLivre | Ativo | Catálogo e leitura autorizada |
| HiAnime | Preservado, desabilitado | Quarentena; sem health check |

FIB Anime, WeebCentral, TiaManhwa, ManhwaBuddy, Comix e adaptadores genéricos removidos
não aparecem no código Java ativo, frontend ou Compose. Referências históricas em
migrações antigas foram mantidas para permitir a reprodução do banco.

## Inicialização e testes

- Duas inicializações reais do backend foram executadas contra o PostgreSQL nativo com
  agendamentos, AniList no boot, HiAnime, MangaLivre e escritas de catálogo no boot
  desligados.
- Antes e depois de cada boot: 2.387 obras, 1.625 temporadas, 2.296 episódios, 61.960
  capítulos, 4.350 identificadores e 862 obras publicadas. Não houve alteração.
- Backend sem Testcontainers: 83 testes, zero falhas, zero erros e quatro testes live
  opt-in ignorados.
- Sondas live AniList, Sushi e MangaLivre foram executadas separadamente contra o banco
  nativo e tiveram seus resultados auditados acima.
- Frontend: 45 de 45 testes aprovados.
- Build frontend: aprovado; permanece apenas o aviso não bloqueante de chunk principal
  maior que 500 kB.
- `py_compile` e `git diff --check`: aprovados; apenas avisos LF/CRLF.

Atualização de fechamento em 27/11/2026: as seis classes antes acopladas ao
Testcontainers passaram a aceitar PostgreSQL externo isolado, preservando Testcontainers
como fallback do CI. Todas foram executadas em bancos descartáveis no PostgreSQL nativo,
sem iniciar o Docker, e passaram. A suíte completa resultou em 136 testes, zero falhas,
zero erros e quatro testes live opt-in ignorados. O detalhamento está em
`docs/relatorio-fechamento-tecnico-v2-2026-11-27.md`.

## Recomendação

Recomendação: **pronto para planejar o corte controlado, ainda sem executar deploy**.

Antes do corte, o runbook deve exigir: backup final da produção com restauração testada,
impedimento prévio de reinício dos contêineres antigos, `catalog-writes-enabled=false`,
contagens antes/depois, rollback preparado e habilitação gradual somente de AniList,
Sushi e MangaLivre. HiAnime deve continuar desligado, e as 19 referências pessoais não
resolvidos não podem ser associados por título.
