# Validação de quarentena, disponibilidade e ativação gradual do FIB

Data: 25 de novembro de 2026

Ambiente: restauração isolada do banco real V44

Decisão recomendada: **manutenção em quarentena**

## Resumo executivo

A separação entre as 138 obras elegíveis e as 55 obras em revisão funciona corretamente. Um teste de integração agora comprova que uma identidade 'AMBIGUOUS' não recebe temporada, episódio, fonte FIB nem alteração em uma fonte Sushi preexistente.

As 138 obras elegíveis formam uma allowlist determinística de 5.833 episódios e 7.558 fontes. A homologação anterior já demonstrou que esse conjunto não cria obras ou temporadas, não altera metadados editoriais nem fontes de outros provedores e é idempotente.

A disponibilidade, contudo, não sustenta ativação neste momento:

- 94 fontes foram amostradas, cobrindo todos os 36 grupos host/formato do inventário.
- 45/94 responderam de forma tecnicamente alcançável (47,9%).
- 35/94 responderam HTTP 403 (37,2%).
- Nenhuma das 23 fontes HLS amostradas permitiu validar playlist e segmento.
- Somente 1 das 13 fontes MP4 respondeu com mídia.
- 44 dos 58 embeds responderam com página HTML, mas isso não comprova a reprodução interna do player.
- One Piece 1098 e 1181 responderam HTTP 403 mesmo após o fluxo normal de página de origem, sessão, referenciador e origem.

O problema predominante é de acesso/disponibilidade dos provedores, não de idempotência ou autoridade do catálogo. Não houve desativação automática de nenhuma fonte.

## 1. Quarentena dos 55 conflitos

O arquivo original contém exatamente:

| Classificação original | Quantidade |
|---|---:|
| DUPLICATE_CANDIDATE | 31 |
| REVIEW_REQUIRED | 22 |
| PROVIDER_COLLISION | 2 |
| Total | 55 |

As propostas de decisão, sem aplicação estrutural, foram registradas em 'runtime/reports/fib-homolog-review-classified-20261125.csv'.

### Reclassificação proposta

| Proposta | Quantidade | Interpretação |
|---|---:|---|
| LIKELY_DUPLICATE_PROVIDER_RECORD | 23 | Mesmo lançamento representado por fichas de provedores diferentes |
| LIKELY_DUPLICATE_LEGACY_RECORD | 19 | Ficha legada, frequentemente oculta, ao lado de ficha canônica |
| RELATED_RELEASES_SEASON_MAPPING_REQUIRED | 5 | Temporadas ou sequências diferentes; não fundir |
| AGGREGATED_RELEASE_MAPPING_REQUIRED | 5 | Um provedor agrega várias temporadas em uma ficha |
| EDITION_VARIANT | 1 | Variante de edição, não duplicata estrutural automática |
| POSSIBLE_SEQUEL_IDENTITY_MISMATCH | 1 | Fonte atual pode pertencer a uma sequência diferente |
| NEEDS_MANUAL_IDENTITY_REVIEW | 1 | Evidência insuficiente |

Essas classificações são propostas editoriais. Nenhum 'match_status', identificador, obra, temporada ou relação foi alterado.

### Casos prioritários

#### Attack on Titan

O slug FIB contém 4 temporadas e 100 episódios, enquanto os candidatos incluem IDs AniList distintos para lançamentos de 2013, 2017, 2018, 2019 e 2020. O AniList trata [Attack on Titan](https://anilist.co/anime/16498) e [Attack on Titan Season 2](https://anilist.co/anime/20958) como lançamentos relacionados por sequência, não como a mesma ficha.

Proposta: RELATED_RELEASES_SEASON_MAPPING_REQUIRED. Manter em quarentena até existir mapeamento explícito de cada temporada/intervalo para seu ID AniList.

#### My Hero Academia

O snapshot FIB agrega 8 temporadas e 178 episódios. Os candidatos AniList 21459, 21856, 100166 e 104276 representam temporadas diferentes. O próprio AniList lista [Boku no Hero Academia](https://anilist.co/anime/21459) com a segunda temporada como sequência.

Proposta: RELATED_RELEASES_SEASON_MAPPING_REQUIRED. Não fundir os IDs AniList; mapear a estrutura FIB para as temporadas editoriais existentes.

#### Black Clover

O snapshot FIB contém 2 temporadas e 173 episódios. O ID AniList [97940](https://anilist.co/anime/97940/Black-Clover/) representa a série original de 170 episódios; [195604](https://anilist.co/anime/195604/Black-Clover-2nd-Season) representa a segunda temporada de 2026.

Proposta: RELATED_RELEASES_SEASON_MAPPING_REQUIRED. O rótulo original DUPLICATE_CANDIDATE é enganoso: são lançamentos sequenciais.

#### Jujutsu Kaisen

O snapshot FIB agrega 3 temporadas/partes e 59 episódios. Os IDs [113415](https://anilist.co/anime/113415/Jujutsu-Kaisen/) e [145064](https://anilist.co/anime/145064/Jujutsu-Kaisen-2nd-Season/) são a primeira e a segunda temporadas.

Proposta: RELATED_RELEASES_SEASON_MAPPING_REQUIRED. Não associar o slug agregado a um único ID sem mapeamento por temporada.

#### Wind Breaker

Os candidatos apontam para IDs AniList diferentes, incluindo uma ficha de segunda temporada de 2025 e outra ficha agregada associada ao ID da primeira temporada.

Proposta: RELATED_RELEASES_SEASON_MAPPING_REQUIRED.

### Outros riscos de identidade

- Demon Slayer, Solo Leveling, Steins;Gate, Vinland Saga e Trapped in a Dating Sim usam fichas agregadas e precisam de vínculo por temporada.
- Redo of Healer possui indicação de edição sem censura; tratar como variante/edição ou fonte, não como obra duplicada automática.
- 'Tis Time for Torture, Princess possui somente 8 episódios no snapshot atual, mas uma ficha candidata agrega 24; pode existir identidade de sequência incorreta.
- The Strongest Tank's Labyrinth Raids permanece sem evidência suficiente e deve continuar em revisão manual.

## 2. Teste da barreira de quarentena

O teste 'confirmedNewEpisodeUsesCentralResolverButAmbiguousWorkGoesToReview' foi ampliado para criar previamente uma obra ambígua, uma temporada editorial, um episódio e uma fonte Sushi. Em seguida, o snapshot FIB tentou alterar o episódio existente, criar outro episódio e adicionar fontes FIB. A operação foi rejeitada antes de qualquer escrita.

Resultado comprovado:

- temporadas antes/depois: 1/1;
- episódios antes/depois: 1/1;
- fontes antes/depois: 1/1;
- fontes FIB criadas: 0;
- título preservado;
- URL Sushi preservada.

## 3. Campanha de disponibilidade

### Inventário

| Formato | Total no inventário |
|---|---:|
| HLS | 6.659 |
| EMBED | 4.572 |
| MP4 | 189 |
| Total | 11.420 |

Há 36 combinações host/formato. A amostra determinística contém 94 fontes e inclui registros antigos, recentes e pelo menos uma fonte de cada combinação.

### Limites aplicados

- no máximo 4 workers;
- no máximo 2 requisições por segundo no total;
- no máximo 1 requisição por host por segundo;
- timeout de 10 segundos;
- leitura limitada aos primeiros 65.536 bytes;
- HLS: playlist, variante quando aplicável e primeiro segmento;
- MP4: requisição parcial;
- EMBED: somente alcance e conteúdo HTML, sem afirmar reprodução;
- referenciador e origem obtidos da proveniência cadastrada;
- sem autenticação, bypass, repetição agressiva ou desativação de fonte.

### Resultado geral

| Resultado | Quantidade | Interpretação |
|---|---:|---|
| Embed alcançável | 44 | Página respondeu; player interno não foi comprovado |
| Mídia MP4 alcançável | 1 | Conteúdo parcial de mídia respondeu |
| HTTP 403 | 35 | Acesso recusado; não prova que o arquivo foi removido |
| HTTP 404 | 4 | Recurso provavelmente ausente; exige repetição antes de ação |
| Erro de DNS/rede | 6 | Host não resolvido no ambiente de teste |
| Timeout | 2 | Resultado inconclusivo |
| Erro TLS | 1 | Cadeia de certificado não validada |
| Conteúdo inválido | 1 | HTTP 200 com corpo vazio |

### Resultado por formato

| Formato | Amostra | Alcançável | 403 | 404 | Rede/timeout/TLS/inválido |
|---|---:|---:|---:|---:|---:|
| HLS | 23 | 0 | 22 | 0 | 1 |
| MP4 | 13 | 1 | 5 | 0 | 7 |
| EMBED | 58 | 44 | 8 | 4 | 2 |

Os dois maiores hosts HLS apresentaram:

- cdn-s01.mywallpaper-4k-image.net: 12/12 HTTP 403;
- cdn-sv01.maximaimg.online: 11/11 HTTP 403, incluindo uma entrada MP4 no grupo.

O padrão uniforme sugere política de acesso, expiração ou proteção do CDN, e não permite concluir que todos os arquivos foram apagados. Também significa que o backend não consegue validar ou garantir reprodução dessas fontes no estado atual.

### One Piece 1098 e 1181

As páginas FIB '/assistir/3267' e '/assistir/3350' responderam HTTP 200. As playlists do episódio canônico 1098 (arquivo físico '1088.mp4/index.m3u8') e do episódio 1181 ('1159v2.mp4/index.m3u8') responderam HTTP 403.

O teste foi repetido uma vez usando fluxo normal de navegador: sessão iniciada na página de origem, User-Agent de navegador, Referer, Origin e redirects normais. O resultado permaneceu 403 para as duas playlists.

A fonte 1181 havia respondido 200 em uma verificação anterior e agora responde 403. Isso indica comportamento temporal ou política de acesso. Não é evidência para renumerar, substituir ou desativar automaticamente. O encadeamento página/source ID continua sendo a evidência de identidade; o nome do arquivo continua sem autoridade canônica.

## 4. Avaliação das 138 obras elegíveis

A allowlist contém exatamente 138 slugs, 5.833 episódios, 7.558 fontes e nenhuma das 55 obras em revisão. O arquivo está em 'runtime/reports/fib-limited-activation-allowlist-20261125.csv'.

Estruturalmente, essas obras podem ser processadas mantendo os conflitos em quarentena. Entretanto, o endpoint atual processa todo o snapshot elegível em uma única execução; ele não recebe uma allowlist operacional para limitar o lote. Antes de uma ativação realmente gradual, o importador deve aceitar e auditar uma seleção explícita, rejeitando slugs fora da allowlist autorizada.

## 5. Piloto proposto, não executado em produção

Foram selecionadas 10 obras elegíveis cujas fontes usam apenas hosts de embed que responderam na campanha:

1. dandivine
2. dark-machine-the-animation
3. futsutsuka-na-akujo-de-wa-gozaimasu-ga-suuguu-chouso-torikae-den-part-2
4. gensou-suikoden
5. horror-collector
6. isekai-onsen-paradise
7. magic-knight-rayearth-2026
8. nia-liston-the-merciless-maiden
9. observing-elena-evoy
10. super-psychic-policeman-chojo

As 20 fontes exatas dessas obras responderam como EMBED_REACHABLE. Isso prova alcance das páginas, não reprodução do vídeo interno.

### Pré-condições para uma futura ativação limitada

1. Adicionar seleção obrigatória e auditada de slugs ao endpoint FIB.
2. Executar dry-run somente para os 10 slugs e exigir 10 obras previstas, 0 REVIEW, 0 REJECTED, 0 criação estrutural e 0 escrita em fontes Sushi/HiAnime.
3. Confirmar manualmente a reprodução de pelo menos um episódio por obra no player real.
4. Fazer backup consistente e snapshot de contagens antes da execução.
5. Executar o lote uma vez e repetir imediatamente para comprovar zero novas escritas.

### Métricas durante o piloto

- obras, temporadas, episódios e fontes antes/depois;
- fontes criadas, atualizadas e desativadas por provedor;
- REVIEW e REJECTED;
- taxa de reprodução por obra;
- HTTP 403/404/timeout por host;
- latência e duração do job;
- número de tentativas concorrentes rejeitadas;
- qualquer alteração fora do conjunto de 10 slugs.

### Critérios de interrupção

Interromper imediatamente se ocorrer qualquer criação de obra/temporada, alteração editorial/AniList, alteração em fonte Sushi/HiAnime, slug fora da allowlist, REVIEW ou REJECTED, inserção na segunda execução, mais de 10% de falha de reprodução ou perda da trava.

### Rollback

- manter FIBANIME_IMPORT_ENABLED=false como estado padrão;
- parar novas execuções;
- desabilitar somente fontes criadas pelo run ID/provedor FIB do piloto;
- nunca remover episódios ou temporadas como rollback;
- restaurar o backup somente se houver mutação estrutural ou de outro provedor;
- preservar catalog_import_run, itens e auditoria para análise.

## 6. Testes

- Suíte completa: 146 testes.
- Falhas: 0.
- Erros: 0.
- Ignorados: 2.
- Segurança administrativa, CSRF, papel ADMIN, ausência de execução no boot, trava local, advisory lock entre instâncias, autoridade, idempotência e quarentena aprovados.
- git diff --check: sem erros; somente avisos de conversão LF/CRLF já existentes.

## 7. Decisão

**Recomendação atual: manutenção em quarentena.**

A arquitetura do importador não precisa de nova correção para proteger catálogo e provedores durante uma execução completa. Porém, uma ativação gradual exige seleção operacional explícita de slugs, e a disponibilidade HLS atual é insuficiente: 0/23 fontes HLS da amostra puderam ser reproduzidas.

O próximo gate deve ser implementar allowlist obrigatória no disparo limitado, resolver ou documentar o mecanismo legítimo de acesso aos CDNs HLS, validar reprodução real das 10 obras piloto e repetir dry-run e duas execuções do lote isolado.

Até esses gates passarem, o FIB deve permanecer desligado no ambiente real.

## Artefatos

- runtime/reports/fib-homolog-review-classified-20261125.csv
- runtime/reports/fib-source-sample-20261125.csv
- runtime/reports/fib-source-availability-20261125.csv
- runtime/reports/fib-limited-activation-allowlist-20261125.csv
- runtime/reports/fib-pilot10-sources-20261125.csv
- runtime/reports/fib-pilot10-availability-20261125.csv
- scripts/audit_fib_source_availability.py

Nenhum deploy, ativação do FIB real, migração do HiAnime, fusão de obras ou alteração de Hunter × Hunter foi executado.
