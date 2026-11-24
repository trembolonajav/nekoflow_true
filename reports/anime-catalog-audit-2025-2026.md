# Auditoria do catálogo de anime — 2025 a 23/11/2026

Gerado em 23/11/2026 (America/Sao_Paulo). Escopo: todos os registros `Media(type: ANIME)` do AniList com início entre 01/01/2025 e 23/11/2026, sem restringir o formato a TV.

## Resultado executivo

- Inventário oficial AniList: **1.407 animes**.
- Cobertura local depois da reconciliação: **1.393 (99,0%)**.
- Pendências de identidade: **14**; todas são colisões entre duas fichas locais e exigem fusão controlada, não ausência de metadados.
- Obras com pelo menos um provedor disponível: **375**.
- Obras com episódios cadastrados, mas algum episódio sem fonte reproduzível: **38**.
- O catálogo oficial ausente foi criado como `DRAFT`; obras sem mídia não foram expostas ao público.
- O sitemap integral do HiAnime contém **10.571 obras**. O cruzamento estrito encontrou 562 correspondências únicas: 355 novos vínculos, 195 já existentes, 6 conflitos e 4 slugs ambíguos.

## Formatos e temporadas

| Formato | Quantidade |
|---|---:|
| TV | 413 |
| TV_SHORT | 110 |
| ONA | 430 |
| OVA | 101 |
| MOVIE | 167 |
| SPECIAL | 63 |
| MUSIC | 122 |
| Sem formato | 1 |

| Temporada | Quantidade |
|---|---:|
| Inverno 2025 | 129 |
| Primavera 2025 | 156 |
| Verão 2025 | 165 |
| Outono 2025 | 164 |
| Inverno 2026 | 137 |
| Primavera 2026 | 138 |
| Verão 2026 | 158 |
| Outono 2026 | 116 |
| Sem season informada | 244 |

Estados oficiais: 1.175 finalizados, 200 em exibição, 31 ainda não lançados e 1 cancelado. Há 105 títulos adultos e 140 registros cujo total de episódios ainda não foi informado pelo AniList.

## Obra solicitada: Seitokai ni mo Ana wa Aru!

- Ficha local: `191656`.
- Identificador Sushi Animes: `1198`.
- Antes: 3 episódios cadastrados.
- Depois: **8 episódios cadastrados e 8 reproduzíveis**.
- Fontes: Sushi Animes em todos os episódios; FIB permanece como alternativa onde existe.
- O AniList declara 12 episódios no total; os episódios 9–12 ainda não estavam publicados pelo provedor na data da auditoria.

## Problemas corrigidos

1. O health administrativo validava principalmente resposta HTTP. Agora também considera frescor da carga, backlog, último ciclo e falhas operacionais. Uma API pode responder e ainda aparecer como `DEGRADED`.
2. O HiAnime consultava somente duas páginas de atualizações recentes. Agora cada ciclo também percorre um lote rotativo de obras monitoradas e antigas.
3. Respostas HTTP 429 do HiAnime agora respeitam `Retry-After` e usam backoff exponencial.
4. Ciclos HiAnime com erros parciais agora terminam como `PARTIAL`, e não `COMPLETED`.
5. O domínio HiAnime passou a ser configurável e foi atualizado para `https://hianime.fm`.
6. O Sushi Animes passou a executar uma carga integral automática a cada 6 horas, além do acionamento manual.
7. O inventário AniList foi reconciliado sem publicar fichas sem fonte e sem forçar correspondências ambíguas.

## Saúde operacional após a correção

Teste real pelo endpoint administrativo após o deploy:

| Integração | Estado | Motivo operacional |
|---|---|---|
| AniList | HEALTHY | API respondeu e 1.435/1.531 snapshots locais estavam frescos no momento do teste |
| Sushi Animes | HEALTHY | API e última importação integral válidas |
| HiAnime | DEGRADED | API respondeu, porém havia 553 obras nunca sincronizadas e 24 com erro; varredura completa em andamento |
| MangaLivre | DEGRADED | API respondeu, mas a carga integral estava desatualizada |
| ManhwaBuddy | DEGRADED | API respondeu, mas a carga integral estava desatualizada |
| Comix | DEGRADED | API respondeu, mas a carga integral estava desatualizada |
| WeebCentral | DEGRADED | última carga integral falhou e está desatualizada |
| TiaManhwa | DEGRADED | última carga integral falhou; resposta muito lenta (38,4 s) |

Isso confirma a causa do painel enganoso: conectividade estava sendo confundida com conteúdo realmente atualizado. O novo health separa as duas coisas.

## Pendências de identidade (14)

IDs AniList: `166521`, `167152`, `185262`, `199408`, `201514`, `203275`, `207674`, `208044`, `208367`, `209032`, `214593`, `216557`, `216860`, `217282`.

Esses casos possuem duas fichas locais concorrentes para o mesmo identificador oficial. A fusão deve transferir episódios/fontes/aliases e ocultar a ficha duplicada. Ela não foi executada automaticamente porque altera identidade editorial e precisa de autorização explícita.

## Conflitos HiAnime preservados para revisão

- BanG Dream! Ave Mujica (`169295`)
- Watashi no Shiawase na Kekkon 2nd Season (`169441`)
- Chitose-kun wa Ramune Bin no Naka (`180082`)
- Princess Principal: Crown Handler - Chapter 4 (`186716`)
- Chibi Godzilla no Gyakushuu Season 3 (`193883`)
- Yani Neko (`207141`)

Nenhum desses seis vínculos foi sobrescrito: o ID HiAnime já pertencia a outra ficha e a auditoria preferiu quarentena a contaminar episódios.

## Arquivos de evidência

- `anilist-anime-2025-01-01_2026-11-23.json`: inventário integral, metadados, relações, studios, tags e datas.
- `anilist-anime-2025-01-01_2026-11-23-coverage-after.json`: cobertura pós-reconciliação, 14 ausências ambíguas e os 38 casos com episódio sem fonte.
- `hianime-anilist-2025-2026.json`: cruzamento dos 10.571 slugs HiAnime com o inventário oficial.

## Critério de segurança editorial

Correspondências automáticas só foram aceitas quando título normalizado, ano e formato eram compatíveis e o resultado era único. Casos duvidosos ficaram em quarentena. Isso evita o erro mais grave observado nos dados legados: episódios de uma obra sendo agregados a outra apenas por semelhança parcial do título.
