# Modelo de série, temporada e episódio — relatório (23/11/2026)

Objetivo: uma página por série, com as temporadas dentro dela, cada episódio
uma vez só e várias fontes por episódio. O AniList identifica cada lançamento;
o NekoFlow decide como agrupar.

Este relatório só descreve. **Nenhum dado foi alterado nesta etapa.** Os casos
de estudo são One Piece (AniList 21) e Black Clover (AniList 97940 e 195604).

---

## 1. Como o modelo é hoje

```
work (bigint, 1 por ficha)
 ├─ external_identifier (provider, external_id, entity_scope, match_status)
 ├─ work_relation (SEQUEL/PREQUEL/... vindas do AniList)
 ├─ franchise_work → franchise
 └─ season (work_id, sort_position)                UNIQUE (work_id, sort_position)
     └─ episode (season_id, sort_position)          UNIQUE (season_id, sort_position)
         ├─ episode_source (N fontes)               UNIQUE (episode_id, tipo, url)
         ├─ episode_progress / activity_history / media_issue_report (usuário)
         └─ hianime_episode_binding
```

O que já existe e serve para o objetivo:

| Peça | Situação |
|---|---|
| Várias fontes por episódio | Pronto (`episode_source`, prioridade, idioma, janela). |
| Várias temporadas por obra | Pronto (`season`). |
| Juntar duas obras numa só | **Pronto:** `WorkMergeService`. Move temporadas, episódios, fontes, progresso, marcadores, histórico, denúncias, biblioteca, favoritos, follows, slugs antigos (viram alias) e títulos (viram alternativos). Guarda o mapa antigo→novo em `merged_unit` e o plano em `work_merge`. |
| Recusar fusão | Pronto (`work_identity_decision = DISTINCT`). |
| Escopo de identificador por temporada | Existe a coluna `entity_scope` com o valor `SEASON`, mas **ela não tem `season_id`** e nunca foi usada (0 linhas). |
| Relações AniList | 578 linhas em `work_relation`, só das obras do inventário 2025–2026. |
| Franquia | Tabela existe, mas só tem 1 franquia com 2 obras. |

---

## 2. Problemas encontrados

### 2.1 A identidade do episódio é "temporada + número", não "obra + número"

As únicas travas são `UNIQUE(work_id, sort_position)` na temporada e
`UNIQUE(season_id, sort_position)` no episódio. O mesmo episódio real pode
existir em duas temporadas da mesma obra sem nenhum erro.

### 2.2 One Piece: dois provedores, duas organizações, episódios em dobro

| Temporada | Episódios | Quem criou | Títulos |
|---|---:|---|---|
| "ONE PIECE" (1) | 1.202 (1–1202) | FIB + Sushi | genéricos ("T1 EP100") |
| "Temporada 2" a "Temporada 23" | 1.129 (62–1180) | só Sushi | reais ("O Guerreiro Rebelde. Kohza!...") |

Causa no código: `SushiAnimesArchiveSyncService` cria `season` com o número da
temporada **do Sushi** ("Temporada 4") e grava o episódio com o número
**absoluto** (100). Depois tenta copiar as fontes para a ficha FIB casando
`fib_season.display_number = sushi_season.display_number`. A FIB só tem a
temporada 1, então das temporadas 2 a 23 nada casa e tudo fica duplicado.

Consequências hoje:
- O episódio 100 existe duas vezes. Uma cópia tem Sushi pt-BR + FIB ja e título
  genérico; a outra tem Sushi ja + pt-BR e o título certo.
- O progresso do usuário depende de qual cópia ele abriu.
- A página mostra "23 temporadas, 2.331 episódios".
- Nenhum usuário tem progresso nas temporadas 2–23 hoje (0 linhas), então a
  correção é barata **agora**.

### 2.3 Black Clover: a mesma temporada em dois lugares

| Obra | AniList | Temporadas | Fontes |
|---|---|---|---|
| `97940` Black Clover (2017) | 97940 | T1: 170 eps · **"Black Clover Season 2": eps 1–9** | FIB + Sushi |
| `195604` Black Clover (2026) | 195604 | T1: **eps 1–9** | HiAnime |

- A temporada 2 de 2026 existe dentro da obra de 2017 (vinda de Sushi/FIB) **e**
  como obra separada (vinda do AniList + HiAnime).
- Já existe a relação `195604 PREQUEL → 97940`, mas nada a usa para agrupar.
- Numeração: aqui o Sushi usa número **local** (1–9). No One Piece ele usa o
  **absoluto** (62–1180). O banco não tem campo para guardar os dois, então
  cada importador escolhe um.

### 2.4 Formatos misturados

- `work_format` tem `TV` (615, vindo do AniList) e `SERIES` (476, legado) para a
  mesma coisa.
- O `airing_status` tem 12 variações de texto (já registrado no plano, P1-2).

### 2.5 A fusão atual perde a ligação entre temporada e AniList

`WorkMergeService.workLevel` copia **todos** os `external_identifier` da obra
absorvida para a principal. Fundir Black Clover 2026 na de 2017 deixaria a
obra com dois IDs AniList (97940 e 195604), sem dizer qual é qual temporada. A
sincronização AniList não saberia que a temporada 2 tem 12 episódios
previstos.

O progresso legado `progress (user_id, work_id, unit)` também colide: a
"unidade 1" da temporada 2 e a "unidade 1" da temporada 1 viram a mesma
chave, e a fusão descarta uma em silêncio (`NOT EXISTS`).

---

## 3. Proposta (sem arquitetura paralela)

### 3.1 Vocabulário

| Conceito | Onde fica | Exemplo |
|---|---|---|
| **Série** (o que o usuário vê) | `work` | Black Clover |
| **Lançamento AniList** | `external_identifier` com `entity_scope='SEASON'` + `season_id` | 97940, 195604 |
| **Temporada** | `season` | Temporada 1, Temporada 2 |
| **Arco** (só navegação) | novo `season.kind='ARC'`, sem episódios próprios | Alabasta |
| **Episódio** | `episode`, um por episódio real da série | One Piece #100 |
| **Fonte** | `episode_source` | Sushi pt-BR, FIB ja |
| **Conteúdo relacionado** (filme, OVA, spin-off) | continua `work` própria; ligada por `work_relation` e mostrada como "Extras/Relacionados" | One Piece Film Red |

### 3.2 Mudanças de esquema mínimas

1. `external_identifier.season_id uuid NULL REFERENCES season(id)`: quando
   preenchido, o ID AniList identifica aquela temporada. O ID principal da
   série continua `entity_scope='WORK'`.
2. `episode.absolute_number numeric NULL`: o número contínuo da série.
   `display_number`/`sort_position` continuam sendo o número dentro da
   temporada. No One Piece os dois coincidem. No Black Clover T2, o local 1 =
   absoluto 171.
3. Índice único parcial `(work_id, absolute_number)`. Ele precisa de `work_id`
   no episódio, ou de uma checagem por trigger, já que o episódio só conhece
   `season_id`. Essa é a trava definitiva do P0-3. Especiais e episódios
   fracionados (`12.5`) ficam com `absolute_number NULL` e não são bloqueados.
4. `season.kind varchar DEFAULT 'SEASON'` (`SEASON` | `ARC` | `PART`). Arco
   é uma faixa (`first_absolute`, `last_absolute`) apontando para episódios
   que já existem, nunca uma cópia.

Não precisa de tabela nova de "installment": o lançamento AniList vira uma
linha de `external_identifier` presa à temporada.

### 3.3 Regras de agrupamento

- **Entra como temporada da série:** `TV`/`ONA` ligada por `SEQUEL`/`PREQUEL`
  a uma série do mesmo formato, **e** com decisão editorial registrada. Nada
  automático só por título ou relação.
- **Nunca vira temporada:** `MOVIE`, `OVA`, `SPECIAL`, `MUSIC`, `SPIN_OFF`,
  `ALTERNATIVE` (remake). Esses aparecem na página como relacionados.
- **Fila de sugestões:** o admin lista pares `SEQUEL TV→TV` / `ONA→ONA` (hoje
  são cerca de 110 pares nas obras 2025–2026) como "agrupar como temporada?",
  com Aceitar / Manter separado (`work_identity_decision`).

### 3.4 Ajuste na fusão existente

Criar no `WorkMergeService` um modo **"agrupar como temporada"**:
- Move a temporada como hoje.
- Grava o ID AniList da obra absorvida como `entity_scope='SEASON'` com o
  `season_id` novo, em vez de copiá-lo como ID da obra.
- Mapeia o progresso legado `progress.unit` somando o deslocamento absoluto,
  em vez de descartar a linha.

Fora isso, o fluxo, o registro em `work_merge`/`merged_unit` e a reversão são
os de hoje.

---

## 4. Impacto em APIs e frontend

| Ponto | Impacto |
|---|---|
| `GET /api/v1/works/{id}/seasons` e `/seasons/{id}/episodes` | Sem mudança de contrato. Ganham `kind` e `absolute_number` como campos novos (opcionais). |
| `WorkPresentationService` (página da obra) | Passa a contar episódios por `absolute_number` distinto, e não por linha. Arcos aparecem como filtro, não como temporada. |
| `Obra.jsx` / `BasicWorkDetail.jsx` | Seletor de temporada continua; adicionar abas "Arcos" (quando houver) e "Relacionados". |
| Links antigos (`/anime/black-clover-195604`) | Continuam funcionando via `work_slug_alias` (já feito pela fusão). |
| Sincronização AniList | Atualiza cada temporada pelo seu ID `SEASON` (total previsto, status, próxima exibição). |
| Importadores (Sushi, HiAnime, FIB) | Procuram o episódio por `(obra, absolute_number)` antes de criar. Ao achar, só acrescentam fonte. |
| Progresso, favoritos, biblioteca | Preservados pela fusão existente; o único ajuste é o `progress.unit` legado (3.4). |

---

## 5. Plano de migração reversível

Cada passo é uma migração ou execução separada, com dry-run e backup em
`audit/backups/`, igual ao P0-1/P0-1b.

1. **Esquema** (migração única, só acrescenta colunas nulas e o índice
   parcial): `external_identifier.season_id`, `episode.absolute_number`,
   `season.kind`. Reversível com `DROP COLUMN`. Nenhum dado muda.
2. **Preencher `absolute_number`** onde é inequívoco: temporada única, ou
   provedor que já usa número absoluto (One Piece). Um relatório lista o que
   ficou nulo.
3. **One Piece (P0-2):**
   - Para cada episódio das temporadas 2–23, mover as fontes para o episódio de
     mesmo número absoluto na temporada 1 e copiar o título real por cima do
     genérico.
   - Registrar tudo em `merged_unit` e marcar as temporadas 2–23 como
     `kind='ARC'` (faixas), sem episódios próprios.
   - Corrigir o `SushiAnimesArchiveSyncService` para casar por número
     absoluto.
   - Pronto quando: 1.202 episódios e o arco "Alabasta" filtrando os
     episódios certos.
4. **Black Clover (piloto do agrupamento):**
   - Apagar a cópia da T2 dentro de `97940` não resolve sozinho, porque é
     ela que tem as fontes Sushi/FIB. Então: fundir `195604` em `97940` no
     modo "agrupar como temporada", unir as duas "Temporada 2" (mesmos 9
     episódios) e prender o AniList 195604 à temporada 2.
   - Pronto quando: uma página Black Clover, T1 com 170 eps e T2 com 9 eps
     (abs 171–179) e fontes Sushi + FIB + HiAnime, e o link antigo de 195604
     abrindo a página única.
5. **Trava P0-3:** ativar o índice único em `absolute_number` e os
   importadores corrigidos.
6. **Fila de sugestões** no admin para os demais pares `SEQUEL`, sempre com
   aceite humano.

Reversão de qualquer fusão: usar o `merged_unit` (antigo→novo) e o `plan`
gravado em `work_merge`. Antes do passo 4, vale escrever o "desfazer fusão",
que hoje não existe como operação.

## 5.1 Andamento

- **Passo 1 feito (V41, 23/11/2026):** colunas `external_identifier.season_id`,
  `episode.absolute_number`, `season.kind/first_absolute/last_absolute`, a view
  `episode_canonical_conflict` e a função `nk_backfill_absolute_numbers()`. Não
  há trava de unicidade ainda.
- **Passo 2 feito para o caso inequívoco:** 18.422 de 24.193 episódios têm
  número absoluto.
  - Ficaram nulas 299 temporadas (5.771 episódios) que recomeçam em 1 e
    precisam de mapeamento. Exemplo: Black Clover T2.
  - Conflitos detectados pela view: One Piece com 1.119 números repetidos,
    **Hunter×Hunter com 30** (caso novo) e Hotel Inhumans com 2.
- **Decisão para o One Piece:** arcos como filtro (`kind='ARC'`), não como
  temporadas com episódios.

## 6. O que fica para decidir (decisão sua)

- One Piece com **arcos** (Alabasta, Water 7...) ou com as "temporadas" do
  Sushi como estão? A proposta acima usa arcos como filtro.
- Os 1.234 grupos de "alta confiança" do admin **não devem** ser fundidos
  em massa. Primeiro é preciso separar quais são duplicatas de verdade (fusão)
  e quais são continuações (agrupar como temporada).
