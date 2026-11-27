# Homologação completa do FIB sobre V44

Data: 25 de novembro de 2026

Escopo: dry-run e duas importações consecutivas em restauração isolada do banco real V44

Resultado: tecnicamente idempotente, mas ainda não recomendado para ativação no ambiente real

## Resumo executivo

O banco real não recebeu importações FIB, não foi recriado e não foi reiniciado por esta homologação. A configuração observada ao final permaneceu `FIBANIME_IMPORT_ENABLED=false`.

Foi criado um dump consistente do banco V44 e restaurado em um PostgreSQL isolado. Sobre essa restauração foram executados, na ordem, um dry-run completo, uma primeira importação e uma segunda importação sem nova restauração.

A segunda execução não inseriu nem atualizou fontes, obras, temporadas ou episódios. As contagens estruturais permaneceram estáveis. Nenhuma identidade externa, temporada editorial ou fonte Sushi/HiAnime foi alterada.

Ainda existem dois bloqueios para ativação:

1. 55 obras FIB permanecem em `REVIEW` por identidade canônica ambígua.
2. A fonte FIB do episódio canônico 1098 de One Piece responde HTTP 403 no teste direto. Não há evidência segura para substituí-la automaticamente.

Além disso, o dry-run valida identidade, numeração, URI, host e propriedade, mas não fez uma requisição HTTP a cada uma das 7.558 fontes. Uma campanha de disponibilidade ao vivo deve ser separada da decisão de identidade antes da ativação ampla.

## Cópia e isolamento

- Origem: banco real já migrado para V44.
- Dump: `runtime/backups/nekoflow-v44-fib-homolog-20261125.dump`.
- SHA-256: `014AD6EE2D95DABB91D50B5DF4EA7D8B8671A73568A4223763FCE7B51FE23438`.
- Destino: contêiner isolado `nekoflow-fib-homolog-20261125`, PostgreSQL 16, porta local 9544.
- Versão Flyway confirmada após a restauração: 44.
- O contêiner isolado não compartilhou volume com produção.

## Contagens antes e depois

| Objeto | Antes | Após 1ª importação | Após 2ª importação |
|---|---:|---:|---:|
| Obras | 101.996 | 101.996 | 101.996 |
| Temporadas | 2.246 | 2.246 | 2.246 |
| Episódios | 24.627 | 24.627 | 24.627 |
| Fontes | 45.411 | 45.411 | 45.411 |
| Identificadores externos | 198.174 | 198.174 | 198.174 |
| Conflitos de identidade ambíguos | 4.496 | 4.496 | 4.496 |
| Identidades rejeitadas | 3 | 3 | 3 |
| Episódios absolutos duplicados | 0 | 0 | 0 |
| Posições de temporada duplicadas | 0 | 0 | 0 |

### Fontes por provedor

| Provedor | Antes | Após 1ª importação | Após 2ª importação |
|---|---:|---:|---:|
| FIB Anime | 11.420 | 11.420 | 11.420 |
| HiAnime | 13.341 | 13.341 | 13.341 |
| Sushi Animes | 20.649 | 20.649 | 20.649 |
| Animes Digital / AniVideo | 1 | 1 | 1 |

## Execuções

### Dry-run

- Run ID: `a6dad98c-517d-4fd3-ac87-6530c954f15c`.
- Status: `COMPLETED`.
- Obras examinadas: 331, incluindo 138 entradas sem catálogo importável.
- Episódios resolvidos: 5.833.
- Operações de fonte previstas: 7.558 atualizações, 0 criações e 0 desativações.
- Criações de episódios previstas: 0.
- `REVIEW`: 55.
- Falhas: 0.

### Primeira importação

- Run ID: `93d00ad2-78c1-4c81-9a93-339cff87482f`.
- Status: `COMPLETED`.
- Obras processadas: 193.
- Resultados: 138 `UPDATED`, 55 `REVIEW`, 0 `REJECTED`.
- Episódios resolvidos: 5.833.
- Fontes atualizadas: 7.558.
- Fontes ou episódios criados: 0.

As 7.558 atualizações normalizaram metadados e proveniência das fontes FIB existentes. Não alteraram a contagem de fontes nem estruturas editoriais.

### Segunda importação, sem restauração

- Run ID: `ed5bbe70-4db5-4a3f-ac79-93a6ae415b32`.
- Status: `COMPLETED`.
- Obras processadas: 193.
- Resultados: 138 `UPDATED`, 55 `REVIEW`, 0 `REJECTED`.
- Episódios resolvidos: 5.833.
- Inserções ou atualizações de fontes: 0.
- Obras atualizadas durante a segunda execução: 0.
- Fontes atualizadas durante a segunda execução: 0.

O rótulo `UPDATED` representa obras elegíveis processadas pelo importador; a comparação do banco e os contadores de escrita confirmaram zero mutações na segunda execução.

## Diferenças observadas

Comparação exata entre o snapshot inicial e o estado após a segunda importação:

- Temporadas: 0 diferenças.
- Identificadores externos: 0 diferenças.
- Fontes de outros provedores: 0 diferenças.
- Metadados oficiais e editoriais de obras: 0 diferenças.
- Obras: 8 diferenças somente em `available_units` e `updated_at`, derivadas do recálculo de disponibilidade na primeira execução.
- Episódios: 50 diferenças somente em `availability`, também derivadas do recálculo de disponibilidade.
- Segunda execução: 0 diferenças adicionais.

## Itens em revisão

Todos os 55 itens são problemas de identidade; não houve rejeição por numeração, tipo de mídia, URI, host ou propriedade de fonte nesta amostra.

| Motivo | Quantidade |
|---|---:|
| `DUPLICATE_CANDIDATE` | 31 |
| `REVIEW_REQUIRED` | 22 |
| `PROVIDER_COLLISION` | 2 |
| Ausência de identidade | 0 |
| Numeração ambígua de episódio | 0 |
| Problema de fonte rejeitado | 0 |
| Total | 55 |

A relação detalhada está em `runtime/reports/fib-homolog-review-20261125.csv`, SHA-256 `708A8847D26CB929F7C90F4CC3ED495461B4EA6023C1CD5251767207F0D1224E`.

## One Piece

O resultado preservou:

- 11 temporadas editoriais publicadas.
- 1.202 episódios canônicos.
- 12 temporadas antigas vazias em `DRAFT`, já existentes antes da homologação e não alteradas.
- 0 diferenças em temporadas.
- 0 diferenças em metadados de episódios, desconsiderando o recálculo de disponibilidade.
- 1.203 fontes FIB e 2.883 fontes Sushi, sem criação de duplicatas.

### Numeração do arquivo não é numeração canônica

Dois casos foram investigados em detalhe:

- Episódio canônico 1098: página FIB `/assistir/3267`, source ID 5125, arquivo `1088.mp4`.
- Episódio canônico 1181: página FIB `/assistir/3350`, source ID 5209, arquivo `1159v2.mp4`.

A sequência de páginas e source IDs é monotônica entre os episódios vizinhos, enquanto os nomes dos arquivos têm deslocamentos, sufixos e repetições históricas. Portanto, o nome do arquivo não pode ser usado para renumerar ou religar episódios.

No teste técnico direto:

- A playlist do episódio 1098 respondeu HTTP 403 mesmo com cabeçalhos de navegador, origem e referenciador.
- A playlist do episódio 1181 respondeu HTTP 200, continha 142 segmentos, `ENDLIST` e aproximadamente 23min36s.

Esses testes sustentam a correspondência estrutural pela página/source ID, mas não provam o conteúdo audiovisual quadro a quadro. O episódio 1098 deve permanecer bloqueado para correção automática até existir outra fonte ou evidência de conteúdo.

## Proteções implementadas e validadas

- O FIB não implementa mais `ApplicationRunner` e não executa no boot.
- O endpoint `POST /api/admin/catalog/fib-anime/archive/sync` exige papel `ADMIN` e CSRF.
- Usuário anônimo recebe 401; `EDITOR` recebe 403; `ADMIN` sem CSRF recebe 403.
- O endpoint suporta `dryRun=true`.
- Existe trava local por processo e advisory lock PostgreSQL entre instâncias.
- Uma segunda carga concorrente é rejeitada.
- Escritas estruturais passam pelo `CatalogAuthorityService`.
- Fontes pertencentes a outros provedores são protegidas.
- Upserts e recálculos escrevem somente quando há diferença real.

## Testes

- Suíte completa: 146 testes executados.
- Falhas: 0.
- Erros: 0.
- Ignorados: 2.
- Testes ignorados: a homologação externa FIB, que exige `nekoflow.fib.homologation=true` e foi executada separadamente contra a restauração V44 deste relatório; e o smoke test ao vivo do MangaLivre, fora do escopo.
- Testes de arquitetura, autoridade, segurança, ausência de execução no boot e exclusão concorrente aprovados.
- `git diff --check` não apontou erros de whitespace; apenas avisos de conversão LF/CRLF em arquivos já modificados.

## Decisão

Os critérios de integridade, isolamento entre provedores, preservação editorial e idempotência foram atendidos. O importador não deve ser ativado no ambiente real nesta rodada, porque os 55 vínculos ambíguos ainda exigem decisão e a fonte 1098 de One Piece está indisponível no teste direto.

Não foram realizados deploy, ativação do FIB real, migração do HiAnime ou alteração de Hunter × Hunter.
