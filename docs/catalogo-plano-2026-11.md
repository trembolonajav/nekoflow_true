# Plano do catálogo — respostas e pendências (23/11/2026)

Este documento responde às dúvidas sobre a organização do catálogo e transforma
as recomendações genéricas da conversa anterior em tarefas concretas. Os números
vêm de consultas feitas direto no banco local em 23/11/2026, não do relatório
interrompido do Codex.

---

## 1. O retrato real do catálogo hoje

### Anime

| Item | Valor |
|---|---:|
| Obras publicadas | 1.114 |
| Obras em rascunho (`DRAFT`, criadas pela reconciliação AniList) | 929 |
| **Obras publicadas sem nenhum episódio tocável** | **295** |
| Obras com mais episódios cadastrados que o total oficial | 20 |
| Episódios de obras publicadas sem fonte ativa | 477 |
| Episódios com 1 fonte ativa | 12.547 |
| Episódios com 2 ou mais fontes ativas | 8.993 |
| Fontes por provedor (ativas) | Sushi 20.626 · FIB 9.981 · HiAnime 7.294 |

O `airing_status` está em texto livre, com 12 variações misturando português e
inglês: `Em lançamento`, `Em Progresso`, `Completo`, `Concluído`, `Complete`,
`Catálogo auditado`, `Sem episódios publicados`... Por isso nenhuma consulta
consegue responder com segurança "quais animes estão em exibição agora".

### Leitura (mangá, manhwa, manhua, webtoon)

| Item | Valor |
|---|---:|
| Obras publicadas | 99.874 |
| **Obras publicadas sem nenhum capítulo** | **93.217 (93%)** |
| Obras com capítulos legíveis | 6.657 |
| Obras com capítulos de 2 ou mais provedores | 115 |
| Obras adultas (`ADULT` + `EXPLICIT`) | 32.857 (33%) |
| Capítulos por provedor | ManhwaBuddy 272 mil · WeebCentral 115 mil · MangaLivre 62 mil · TiaManhwa 10 mil · Comix 0 |

**ManhwaBuddy:** todas as 3.635 obras com capítulo estão marcadas como adultas.
Ou o provedor é mesmo quase só +18, ou o mapeamento de classificação dele está
errado. Isso precisa ser conferido antes de qualquer decisão sobre +18.

### Conclusão

O site não tem um problema de "conteúdo demais". Tem fichas demais sem
conteúdo: são 93 mil obras de leitura e 295 animes que aparecem como
publicados, mas não abrem nada. É isso que gera a sensação de não dar conta.

---

## 2. Respostas diretas às perguntas

### 2.1 Episódio igual em várias fontes: vários servidores ou só um?

**Vários servidores no mesmo episódio.** O banco já foi construído assim: a
tabela `episode_source` permite N fontes por episódio, com `priority`, idioma de
áudio, legenda e janela de validade. Hoje 8.993 episódios já têm mais de uma
fonte. A regra é:

- **Nunca** criar outro episódio ou outra obra porque uma API nova trouxe o
  mesmo conteúdo. Ela vira mais uma linha em `episode_source`.
- O player abre a fonte de melhor posição (prioridade editorial + saúde) e
  lista as outras como "Servidor 2, 3...". O usuário pode trocar.
- Ficar com uma só não compensa. Quando ela cair, não haverá para onde ir, e
  outra fonte custa só uma linha no banco.

Quando faz sentido limitar: manter no máximo **3 fontes ativas por episódio e
por idioma de áudio** (por exemplo, a melhor legendada e a melhor dublada de
cada provedor). As demais ficam com `enabled=false`, como reserva.

### 2.2 Se a principal cair, como o sistema descobre?

Não precisa de um script consultando o tempo todo. São duas camadas, e a
primeira **já existe**:

1. **Saúde passiva, com usuários reais (já implementada em
   `ServerHealthService`).** Cada sessão de player registra se o vídeo tocou,
   se a pessoa desistiu ("away") ou se denunciou. Com 2 desistências e pelo
   menos 60% das sessões, ou com 2 denúncias, a fonte vira `suspect` e cai para o
   fim da lista. O próximo usuário já começa em outra. Isso funciona para
   qualquer tipo de fonte, inclusive embeds.
2. **Verificação ativa (falta fazer).** É um job agendado dentro do backend,
   não um script externo. Ele testa só o que dá para testar de forma barata:
   - HLS: baixar o `.m3u8` e o primeiro segmento.
   - MP4: `HEAD`/`Range: bytes=0-1024` e conferir o `Content-Type`.
   - Embed (iframe): **não dá** para saber se toca. Fica só com a saúde passiva.

   Cadência sugerida:
   - Episódios de animes em exibição: a cada 6 h.
   - Episódios assistidos nos últimos 30 dias: a cada 24 h.
   - Resto: semanal, em lotes pequenos.
   - Sempre que chegar uma denúncia: reteste imediato.

   Resultado: `OK`, `FAIL` (3 falhas seguidas → `enabled=false` automático,
   com motivo registrado) ou `UNVERIFIABLE` (embed).

Se todas as fontes de um episódio falharem, o episódio muda para
`availability=UNAVAILABLE` e vira uma pendência no painel (seção 4). Não
deve sumir sem aviso.

### 2.3 Vale manter vários provedores com o mesmo conteúdo?

Vale, **desde que nenhum deles crie fichas**. A divisão de papéis:

| Papel | Quem | Pode criar obra? | Pode criar episódio/capítulo? |
|---|---|---|---|
| Identidade e metadados | AniList | Sim (como `DRAFT`) | Não |
| Fonte principal anime | Sushi Animes, FIB | Não, só vincula a obra existente | Sim |
| Fonte complementar anime | HiAnime | Não | Só em obra com vínculo confirmado |
| Fonte leitura PT-BR | MangaLivre, TiaManhwa | Não, só vincula | Sim |
| Fonte leitura EN | WeebCentral, ManhwaBuddy, Comix | Não, só vincula | Sim |

Critério para desligar um provedor (medir a cada 30 dias):

- **Conteúdo exclusivo:** quantos episódios/capítulos só ele tem. Se for menos
  de 2% e ele falhar com frequência, desligar.
- **Taxa de falha:** porcentagem de fontes `suspect`/`FAIL`.
- **Custo:** horas gastas corrigindo esse provedor no mês.

O Comix hoje tem 0 capítulos importados. É o primeiro candidato a ser pausado.

### 2.4 Conteúdo +18: deixar ou tirar?

**Recomendação:** manter no banco, **escondido por padrão**, e liberar só por
escolha consciente do usuário.

- Visitante sem login: nunca vê +18 (nem na busca, home ou recomendações).
- Usuário logado: uma opção "Mostrar conteúdo adulto" nas preferências, com
  confirmação de idade (data de nascimento ≥ 18). Desligada por padrão.
- Obra +18 nunca aparece em destaque, "em alta" ou "novidades" para quem não
  ativou a opção.
- Antes de qualquer coisa, conferir a classificação do ManhwaBuddy (seção 1).
  Se ela estiver errada, 3,6 mil obras normais estão sendo tratadas como +18.

Essa é uma decisão de produto e jurídica sua. O código só deve garantir que,
seja qual for a escolha, ela é aplicada em todos os lugares (busca, home,
listas, API pública, sitemap).

### 2.5 Estou mirando grande demais?

Na leitura, sim. Publicar 99.874 obras para ter conteúdo em 6.657 é mirar
grande demais. Regra proposta:

> **Só fica `PUBLISHED` a obra que tem pelo menos 1 episódio tocável ou 1
> capítulo legível.** As outras ficam `DRAFT` (existem no banco e no admin,
> mas não aparecem no site).

Isso reduz o catálogo público visível para ~6,7 mil leituras e ~820 animes,
todos funcionando, sem apagar nada.

### 2.6 Até que ano manter?

| Prioridade | Escopo |
|---|---|
| P0 | Animes em exibição agora (inclusive séries antigas ainda ativas, como One Piece) |
| P1 | Animes de 2026 concluídos |
| P1 | Animes de 2025 |
| P2 | Filmes, OVAs e especiais de 2025–2026 |
| P3 | `MUSIC` (122 obras) e `TV_SHORT` muito curtos |
| Sob demanda | Anterior a 2025: só entra se um usuário pedir (já existe `content_request`) ou se for sequência de algo em exibição |

---

## 3. O que estava vago na resposta anterior, agora concreto

| Ponto vago | O que é de verdade |
|---|---|
| "Confirmar a reversão do One Piece" | **A reversão NÃO foi feita.** Ver P0-1 abaixo. |
| "Reconciliar 1.407 vs 1.406" | Não é erro: 1 obra do AniList não tem formato informado. Encerrado. |
| "Resolver os 14 IDs" | São 14 pares de fichas locais duplicadas para o mesmo ID AniList: `166521`, `167152`, `185262`, `199408`, `201514`, `203275`, `207674`, `208044`, `208367`, `209032`, `214593`, `216557`, `216860`, `217282`. Precisam de fusão (o sistema de `work_merge` já existe). |
| "Separar rascunho, parcial, disponível, completa" | Usar a regra da seção 2.5 + normalizar `airing_status` para um enum (seção 4, P1-2). |
| "Verificações periódicas" | Seção 2.2, com cadência definida. |
| "Painel de saúde do catálogo" | Seção 4, com a consulta de cada pendência. |
| "Revisar autorização das fontes" | Já existe `provider_registry.authorization_status`. HiAnime, WeebCentral e Comix estão como `REVIEW_REQUIRED`. Essa revisão é sua, não do código. |

---

## 4. Lista de pendências

Cada item tem "como saber que acabou". Executar **um item por vez**, com
dry-run antes de gravar e registro do que foi alterado.

### P0 — corrigir antes de qualquer nova importação

**P0-1. Contaminação do especial de One Piece (obra `187380`).**
- Estado atual:
  - O especial "ONE PIECE: Original Episode/Luffy, Law" (1 episódio oficial)
    tem **650 episódios e 2.600 fontes HiAnime**, criadas entre 00:46 e 01:02 de
    24/11 (UTC).
  - O vínculo em `hianime_sync_work` continua `enabled=true` e
    `auto_publish=true`.
  - Há uma execução HiAnime presa em `RUNNING` desde 00:55. Todas as seguintes
    estão saindo como `SKIPPED`.
- Fazer:
  1. Desligar o vínculo (`enabled=false`).
  2. Apagar os episódios e fontes criados por essa execução, mantendo só o
     episódio oficial.
  3. Fechar a execução presa como `FAILED` e liberar a trava.
  4. Bloquear no importador: nunca importar mais episódios que
     `total_units × 1,5` para obras com total conhecido.
- Pronto quando: `187380` tem 1 episódio, o vínculo está desligado e a próxima
  execução HiAnime termina como `COMPLETED`/`PARTIAL`, não `SKIPPED`.

> **P0-1 concluído em 23/11/2026.**
>
> - **Causa:** `one-piece-1` no HiAnime é a série principal (1.180 episódios). Ela
>   estava ligada ao especial `187380`, e a obra `21` não tinha vínculo HiAnime.
> - **Removido** (sem nenhuma referência de usuário): 1.180 episódios, 4.668
>   fontes e 1.180 bindings. As 1.180 candidaturas viraram `IGNORED` e o
>   identificador virou `REJECTED`.
> - **Backup:** `audit/backups/p0-1-187380-20261123-2254/`.
> - **Execuções órfãs fechadas como `FAILED`:** 3 (uma de 24/11 e duas de outubro).
> - **Trava (V40 + `HiAnimeSyncService`):**
>   - Se a lista do provedor tiver mais que `max(1,5 × total, total + 2)`
>     episódios, o vínculo é desligado e marcado `AMBIGUOUS`/`EPISODE_COUNT_MISMATCH`,
>     sem apagar nada.
>   - Exceção revisada: `hianime_sync_work.allow_episode_overflow = true`.
>   - Execuções paradas há mais de 2 h em `RUNNING` são fechadas sozinhas.
>
> **P0-1b concluído em 23/11/2026** com `tools/quarantine_cleanup_hianime.sh`
> (dry-run, backup e transação):
>
> - **Bleach:** 10 episódios ficaram; foram removidos 356 episódios e 1.424
>   fontes. Vínculo `bleach-1369` rejeitado.
> - **Hokuto no Ken:** 14 ficaram; foram removidos 138 episódios e 256 fontes.
>   Vínculo `fist-of-the-north-star-5820` rejeitado.
> - **Versailles:** 0 ficaram; foram removidos 40 episódios e 80 fontes. Sem
>   vínculo correto.
> - Bleach e Hokuto voltaram a sincronizar, agora só pelo vínculo certo.
> - A trava já agiu numa execução real: *Thunderbolt Fantasy* (`176432`) foi
>   barrada antes de importar qualquer episódio.
> - O modelo de série e temporada está em `docs/catalogo-modelo-temporadas.md`.
>
> Tabela original das obras contaminadas:
>
> | Obra | Episódios recebidos | Total oficial |
> |---|---:|---:|
> | `185874` BLEACH Sennen Kessen-hen – Kashin-tan | 366 | 10 |
> | `169228` Hokuto no Ken: Fist of the North Star | 152 | 14 |
> | `154392` Versailles no Bara Movie | 40 | 1 |
>
> Outras 11 obras têm só 2 ou 3 episódios acima do total. Pode ser total
> oficial desatualizado. Revisar e, se estiver certo, liberar com
> `allow_episode_overflow`: `211778`, `178868`, `212144`, `187990`, `199068`,
> `910000112`, `216860`, `213657`, `195571`, `209499`, `205896`.
>
> O vínculo `one-piece-1` provavelmente pertence à obra `21`. Decidir isso
> junto com o P0-2.

> **P0-2 concluído em 24/11/2026** com `tools/consolidate_episode_copies.sh`
> (dry-run, backup em `audit/backups/p0-2-*`, transação e mapa
> antigo→novo em `merged_unit`). Depois de corrigir os importadores
> (`CanonicalEpisodeResolver`), para as cópias não voltarem:
>
> - **One Piece:** 2.331 → **1.202 episódios** em uma temporada.
>   - 816 fontes de dublagem PT-BR que só existiam nas cópias passaram ao
>     canônico; hoje 877 episódios têm dublagem PT-BR.
>   - As temporadas 2–23 viraram **arcos** (`kind='ARC'`, faixa absoluta).
>     Elas não aparecem como temporadas na API; o filtro por arco no frontend
>     ainda não foi feito.
> - **Atualização (24/11):** decisão revista — **temporadas em vez de arcos**.
>   - `tools/resplit_seasons_from_sushi.sh` dividiu One Piece em **23
>     temporadas** (1–61, 62–77, … 1156–1202) e Hunter×Hunter em 3 (1–62,
>     63–136, 137–148), usando a temporada que a URL do Sushi traz.
>   - O episódio só muda de temporada: id, fontes e progresso continuam.
>   - Episódio novo do Sushi entra na temporada que o Sushi indica, sem criar
>     cópia.
>   - Obras só com fonte FIB não informam temporada e continuam como estão.
> - **Atualização 2 (24/11):** One Piece organizado **por sagas**, com
>   `tools/apply_season_ranges.sh` e as faixas em
>   `tools/season-ranges/one-piece-21.txt`.
>   - São 11 temporadas: "Temporada 1 (East Blue)" 1–61 … "Temporada 11
>     (Saga Final)" 1086+ (aberta).
>   - A faixa fica gravada em `first_absolute`/`last_absolute` e manda nos
>     importadores: Sushi e HiAnime põem episódio novo na faixa que o contém.
>   - Os seeders de boot (FIB e HiAnime) não sobrescrevem mais título, número
>     ou visibilidade de temporada editorial, nem título real de episódio.
>     Comprovado reiniciando com reintegração completa da FIB.
> - **Hunter×Hunter:** 30 cópias removidas (148 episódios).
> - **Hotel Inhumans:** 2 cópias removidas; a temporada duplicada virou
>   rascunho.
> - `episode_canonical_conflict` = **0** no catálogo inteiro.

**P0-2. Episódios duplicados em One Piece (obra `21`).**
- Estado atual: a temporada "ONE PIECE" tem os 1.202 episódios, e as
  temporadas 2 a 23 repetem os episódios 62 a 1180. São 2.331 episódios
  cadastrados para 1.202 reais.
- Fazer: escolher uma organização (uma temporada única ou arcos) e mover as
  fontes dos duplicados para o episódio que fica.
- Pronto quando: a obra tem 1.202 episódios e nenhum `display_number` repetido.

**P0-3. Trava geral contra duplicação de episódio.**
- Fazer: uma regra no banco que impeça dois episódios da mesma obra com o
  mesmo número, com um índice único por obra e número considerando todas as
  temporadas, ou uma checagem no importador.
- Pronto quando: tentar importar um episódio duplicado gera erro registrado
  em vez de uma linha nova.

### P1 — deixar o que está publicado funcionando

**P1-1. Despublicar o que não tem conteúdo.**
- 295 animes e 93.217 leituras `PUBLISHED` sem episódio ou capítulo voltam
  para `DRAFT`.
- Criar uma regra automática: ao ganhar o primeiro episódio ou capítulo, a
  obra passa a `PUBLISHED`. Ao perder todas as fontes, volta a `DRAFT` e gera
  pendência.
- Pronto quando: zero obras publicadas sem conteúdo.

**P1-2. Normalizar `airing_status`.**
- Trocar o texto livre por um enum: `RELEASING`, `FINISHED`, `NOT_YET_RELEASED`,
  `CANCELLED`, `HIATUS`, `UNKNOWN` (os mesmos do AniList).
- A tradução para "Em lançamento" e similares fica só no frontend.
- Pronto quando: `select distinct airing_status` retorna só esses valores.

**P1-3. Fundir as 14 fichas duplicadas** (lista na seção 3).
- Pronto quando: cada um dos 14 IDs AniList aponta para uma só obra ativa.

**P1-4. Animes em exibição em dia.**
- Para cada obra `RELEASING`, comparar o último episódio oficial (AniList
  `nextAiringEpisode.episode - 1`) com o último episódio tocável local.
- Pronto quando: existe uma lista "atrasados" no admin com obra, quantos
  episódios faltam e qual provedor deveria ter trazido.

**P1-5. As 20 obras com mais episódios do que o total oficial.**
- Mesma causa provável do One Piece (vínculo errado ou temporadas sobrepostas).
- Revisar uma a uma.

**P1-6. Os 6 conflitos HiAnime em quarentena** (listados em
`reports/anime-catalog-audit-2025-2026.md`).
- Decidir manualmente qual ficha é a certa para cada um.

### P2 — automatizar a manutenção

**P2-1. Verificação ativa de fontes** (seção 2.2).

**P2-2. Painel "Saúde do catálogo" no admin**, separado de "Saúde das
integrações". Cada linha é uma pendência gerada automaticamente:

| Pendência | Critério (consulta) | Prioridade |
|---|---|---|
| Obra publicada sem conteúdo | `PUBLISHED` e 0 episódios/capítulos com fonte ativa | P0 |
| Episódios acima do oficial | episódios cadastrados > `total_units` | P0 |
| Anime em exibição atrasado | último ep oficial − último ep tocável ≥ 1 | P1 |
| Episódio sem fonte | episódio de obra publicada sem `episode_source` ativa | P1 |
| Fonte suspeita | `source_health.suspect = true` | P1 |
| Ficha duplicada | 2 obras ativas com o mesmo ID AniList | P2 |
| Sem AniList | obra publicada sem `external_identifier` AniList | P2 |
| Metadados faltando | sem capa, sinopse ou ano | P3 |

Cada linha leva à obra, ao episódio ou capítulo, ao provedor e à última
tentativa de correção.

**P2-3. Relatório mensal por provedor:** conteúdo exclusivo, taxa de falha e
última carga bem-sucedida (seção 2.3).

**P2-4. Pausar o Comix** até ele importar capítulos ou provar valor.

### P3 — expandir com controle

**P3-1.** Implementar a política de +18 (seção 2.4), depois de conferir o
ManhwaBuddy.

**P3-2.** Deduplicar leitura entre provedores. Hoje 3.603 obras têm 2 ou mais
edições. Separar o que é edição por idioma (legítimo) do que é o mesmo idioma
vindo de dois provedores (que deveria ser a mesma edição com várias fontes por
capítulo, igual ao anime).

**P3-3.** Ampliar para antes de 2025 só depois que o painel P2-2 tiver menos
de 50 pendências P0/P1 abertas por 2 semanas seguidas.

---

## 5. AniList como fonte da verdade

Decisão: **o AniList define qual é a obra. O NekoFlow define como ela é
organizada e se está disponível. Os provedores só trazem episódios,
capítulos e fontes.**

| Conteúdo | Autoridade de identidade |
|---|---|
| Anime (TV, filme, OVA, ONA, especial) | AniList |
| Mangá | AniList |
| Manhwa / manhua | AniList; sem ficha confiável → cadastro editorial |
| Webtoon | AniList quando existir; senão cadastro editorial |

### Como o código está hoje em relação às 4 regras

| Regra | Situação real | Pendência |
|---|---|---|
| 1. Provedor não cria obra | **Violada.** 99.743 obras de leitura foram criadas pela importação de catálogo do Comix, e são exatamente as fichas vazias da seção 1. Sushi, MangaLivre, WeebCentral, ManhwaBuddy e TiaManhwa também têm código que faz `INSERT INTO work`. | P1-7 |
| 2. Erro de provedor não muda identidade | Parcial. Já existem quarentena (`match_status = AMBIGUOUS`, `conflict_kind`) e `work_identity_decision`, mas o caso One Piece mostra que o importador HiAnime não para quando o volume é absurdo. | P0-1, P0-3 |
| 3. Sync não sobrescreve edição manual | **Não existe.** Não há nenhuma marcação de campo editado à mão. A próxima sincronização AniList pode desfazer uma correção feita no admin. | P2-5 |
| 4. Metadado ≠ disponibilidade | Parcial. A coluna `visibility` existe, mas 295 animes e 93 mil leituras estão publicados sem conteúdo. | P1-1 |

Cobertura do vínculo AniList (obras publicadas):

- Anime: 737 de 1.114 têm AniList confirmado; 377 não têm.
- Leitura com capítulos: 3.331 de 6.657 (50%) **não têm** AniList. É aqui
  que mora o "cadastro editorial complementar", principalmente manhwa e
  webtoon.
- Há 2.576 vínculos AniList em `AMBIGUOUS` esperando revisão.

### Pendências novas

**P1-7. Provedores param de criar obras.**
- Todo `ArchiveSyncService`/importador passa a:
  1. Procurar a obra pelo ID AniList/MAL que o provedor informa.
  2. Se não achar, procurar por título normalizado + ano + formato, aceitando só
     resultado único.
  3. Se ainda não achar, gravar o item numa fila de revisão
     (`catalog_import_item` com status `NEEDS_REVIEW`), **sem criar `work`**.
- A única exceção é o cadastro editorial manual de webtoon/manhwa sem
  AniList, feito pelo admin.
- As 99,7 mil fichas criadas pelo Comix que não têm capítulo vão para `DRAFT`
  (já coberto por P1-1). As que tiverem AniList ficam como reserva para
  quando um provedor trouxer conteúdo.
- Pronto quando: rodar a carga completa de qualquer provedor não aumenta
  `count(*) from work`.

**P1-8. Sincronização AniList incremental.**
- Obras `RELEASING`: a cada 6 h, usando `nextAiringEpisode`.
- Obras com `updatedAt` do AniList mais novo que o snapshot local: diário.
- Concluídas: mensal.
- Respeitar o limite da API (90 req/min, 30 quando degradada) com fila e
  backoff.
- Pronto quando: `work_anilist_snapshot` mostra a cadência por status e
  nenhum 429 é ignorado.

**P2-5. Proteção de campos editados à mão.**
- Coluna `locked_fields text[]` em `work`. Quando o admin edita título, capa,
  sinopse, formato etc., o campo entra na lista.
- O sync AniList pula campos travados e registra a divergência no painel
  (seção 4) em vez de sobrescrever.
- Pronto quando: editar a sinopse no admin e rodar o sync mantém a edição.

**P3-4. Conferir os termos de uso da API AniList** para o modelo de uso do
NekoFlow: metadados cacheados no banco e site público. Isso é decisão sua, não
do código.

---

## 5.1 Auditoria externa do ZIP: conferência no código atual

A auditoria foi feita sobre o ZIP da `main` do GitHub, que vai até a V33. Cada
achado foi conferido no código e no banco locais (até a V41) em 23/11/2026.

| Achado | Situação real | Ação |
|---|---|---|
| `/api/catalog/*` expõe rascunhos | **Confirmado ao vivo:** o especial `187380` (DRAFT) saía por ID e por slug. | **Corrigido:** search, all, works/{id} e slug retornam só obras publicadas e não fundidas. Editor ou acima continua vendo rascunhos. |
| (novo, fora da auditoria) `/api/v1/episodes/{id}/source`, `/chapters/{id}/source` e `/seasons/{id}/episodes` | Davam a URL da fonte ou a lista de episódios de obra não publicada. | **Corrigido** junto, com teste `draftWorksStayOutOfEveryPublicCatalogPath`. |
| `/api/catalog/all` entrega o catálogo inteiro | **Confirmado: 46 MB por chamada**, usado pelo Explorar **e pelo `Header.jsx`** (busca global). | Pendente: P1-1 (despublicar fichas vazias) + paginação no servidor (P1-9). |
| Busca textual em memória (`WorkRepository.search`) | Confirmado. | P1-9. |
| N+1 em `CatalogV1Controller.summary()` | Confirmado. | P1-9. |
| `ReadingHomeService` carrega todas as leituras | Confirmado. | P1-10. |
| Demo, cookie, portas e mensagens de erro em produção | **Já resolvido** em `compose.production.yml` + `application-prod.yml`: demo off, cookie `Secure`, `include-message: never`, só a porta do frontend, segredos obrigatórios. O `docker-compose.yml` de desenvolvimento continua aberto, o que é esperado. | Nenhuma. |
| Política +18 inexistente no backend | Confirmado. | P3-1. Precisa da sua decisão de produto antes. |
| Execuções presas em `RUNNING` | HiAnime resolvido (V40). Leitura e Sushi ainda usam flag por processo. | P2-6: lease no banco para todos os importadores. |
| Telemetria pública sem limite de taxa | Confirmado. | P2-7. |
| Sem backup automatizado | Confirmado. Os backups atuais são manuais (`audit/backups/`). | P2-8. |

**P1-9. Busca e Explorar paginados no servidor.**
- Fazer: `GET /api/v1/works?q=&page=` com SQL e índice trigram, retornando o
  card numa consulta só (sem N+1).
- Fazer: o `Header.jsx` e o `Explorar.jsx` deixam de baixar o `/all`.
- Pronto quando: nenhuma resposta pública passa de ~200 KB.

> **P1-9 concluído em 24/11/2026.**
>
> - `GET /api/catalog/explore`: filtros, ordem, contagem por tipo e página no
>   SQL.
> - Busca sem acento com `pg_trgm` + `unaccent` sobre `work_title.search_norm`
>   (V42).
> - Índices parciais das obras públicas (V43).
> - O Header e o Explorar não baixam mais o catálogo, e `/api/catalog/all` foi
>   removido.
> - Resultado medido:
>   - payload de 46 MB → ~18 KB por página;
>   - vitrine em 0,13–0,2 s (antes 2 s);
>   - busca por texto entre 15 e 25 ms.
> - Bônus: o filtro de gênero passou a usar os gêneros reais do banco (antes
>   só funcionava nos 160 itens editoriais).
> - Restam lentas (~0,6–0,75 s): busca com 1 ou 2 letras (o trigram precisa de
>   3) e gênero ordenado por nota (nota lida do JSON do snapshot). Ambas ficam
>   para a P1-10, junto com a coluna de nota.

**P1-10. Home de leituras e de anime com seleção no SQL.**
- Fazer: buscar já limitado a 600 itens, em vez de carregar tudo e cortar em
  Java.

## 6. Regras para o Codex (ou qualquer agente) mexer no catálogo

1. Um problema por execução. Nada de "pente-fino de tudo" numa rodada só de
   47 minutos.
2. Antes de gravar, rodar em **dry-run** e mostrar quantas linhas vão mudar em
   cada tabela.
3. Toda alteração em massa registra o `run_id` em `catalog_audit_event`, para
   poder ser revertida.
4. Se a quantidade de episódios ou capítulos importados para uma obra passar do
   total oficial, **parar** e colocar o vínculo em quarentena, sem continuar.
5. Nunca criar obra a partir de provedor de vídeo/leitura. Só o AniList cria
   ficha, e cria como `DRAFT`.
6. Nunca publicar automaticamente uma obra que não tenha conteúdo tocável ou
   legível.
