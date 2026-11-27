# Auditoria arquitetural — autoridade do catálogo

Data: 24/11/2026 (America/Sao_Paulo)

Escopo: AniList, NekoFlow, FIB Anime, Sushi Animes e HiAnime; ciclo de boot, identidade de obras, organização de temporadas/episódios, fontes e proteção de edições editoriais. Esta etapa é somente diagnóstico e proposta. Nenhuma ficha foi fundida, apagada ou reorganizada durante a auditoria.

## Veredito

A arquitetura pretendida está correta, mas ainda não é a arquitetura efetivamente imposta pelo código.

- AniList já funciona como referência importante de identidade e metadados, mas não tem autoridade exclusiva: o seeder HiAnime ainda sobrescreve título, formato, status e visibilidade da obra.
- O NekoFlow já tem um resolvedor canônico de episódios e faixas editoriais, porém não existe uma política central de propriedade por campo nem uma trava de banco que todos os escritores sejam obrigados a respeitar.
- FIB e HiAnime ainda executam importações integrais como `ApplicationRunner` no boot.
- Provedores ainda podem criar e publicar obras, temporadas e episódios diretamente por SQL.
- As correções recentes melhoraram muito a integridade, mas são proteções locais em cada importador; ainda não eliminam a disputa de autoridade.

## Evidência do banco atual

### One Piece

- A obra de anime `21` tem 1.202 episódios, 1.202 números absolutos distintos e zero conflito na view `episode_canonical_conflict`.
- Há 11 temporadas editoriais publicadas, sem sobreposição de faixas.
- As temporadas 2–11 mantêm os nomes editoriais e a temporada 11 está aberta a partir do episódio 1086.
- A validação final após o segundo boot passou: a primeira temporada permaneceu `Temporada 1 (East Blue)` e as demais faixas nomeadas também sobreviveram. Uma leitura feita enquanto a sequência de boot/reaplicação ainda estava em andamento mostrou temporariamente `ONE PIECE`, mas esse não foi o estado final.
- As antigas temporadas 12–23 continuam como `DRAFT`, vazias. Isso é reversível e não é duplicação de episódio, mas mostra que o modelo ainda carrega estrutura legada.
- O especial `187380` está limpo, em `DRAFT`, sem episódios; o vínculo `one-piece-1` está `REJECTED` e o sync está desabilitado. A quarentena P0-1 funcionou.
- A divergência FIB permanece real e não deve ser corrigida automaticamente: episódio canônico 1098 aponta para arquivo `1088.mp4`; episódio 1181 aponta para `1159v2.mp4`.

### Hunter × Hunter

- A ficha `910000029` tem 3 temporadas, 148 episódios e zero conflito canônico.
- A identidade está errada: ela está ligada ao AniList `136` (versão de 1999), embora contenha os 148 episódios da versão de 2011.
- A ficha AniList correta da versão de 2011, `11061`, está publicada, sem temporadas e sem episódios.
- Portanto, a divisão visual está correta, mas a obra canônica não está. Este é um P0 de identidade e deve ser corrigido por plano de fusão/vínculo com dry-run, nunca por título aproximado.

### Métricas de governança

- 0 conflitos atuais de número absoluto e 0 sobreposições de faixas editoriais.
- 378 obras de anime criadas por FIB/HiAnime/Sushi não têm identificador AniList confirmado; 377 estão publicadas e 363 têm episódios.
- 282 obras de anime publicadas não possuem episódio com fonte ativa.
- 581 obras divergem do formato presente no snapshot AniList: 330 casos `TV → SERIES`, 122 `MUSIC → SPECIAL`, 111 casos envolvendo `TV_SHORT` e outros menores.
- 159 títulos atuais diferem do título romaji do snapshot AniList. Parte pode ser escolha editorial legítima, mas hoje não existe marcação capaz de distinguir escolha manual de sobrescrita de provedor.

## Mapa dos pontos de escrita

| Escritor | Quando roda | Escritas principais | Violação de responsabilidade encontrada |
|---|---|---|---|
| `AniListSyncService` | Boot e a cada 30 min | `work.title`, sinopse, banner, popularidade, `work_title`, traduções e snapshot | Atualiza `work.title` sem verificar override editorial; não atualiza de forma centralizada formato/status/contagem |
| `FibAnimeCatalogSeeder` | Todo boot (`ApplicationRunner`) | Cria obra, temporada, episódio e fonte; atualiza contagens, capa, título/posição/duração do episódio, disponibilidade; põe temporada em `DRAFT`; possui reparo com `DELETE` | Provedor continua sendo escritor estrutural; a heurística `alreadyIntegrated` pode disparar reintegração completa; reparo destrutivo roda no boot |
| `HiAnimeCatalogSeeder` | Todo boot (`ApplicationRunner`) | Cria/atualiza obra, temporada, episódio e fonte; altera formato, status, visibilidade, título e contagens | É a maior violação: sobrescreve metadados oficiais/editoriais e força `visibility='PUBLISHED'` |
| `HiAnimeSyncService` | Agendado | Descobre candidatos, quarentena por excesso e auto-publica | A trava de contagem é boa, mas depende de `work.total_units`, que outro provedor ainda pode inflar |
| `HiAnimeSyncImporter` | Aprovação/auto-publicação | Cria episódio e fonte; altera disponibilidade e visibilidade | Em conflito por ID, título recebido pode substituir título confiável; publica `c.seasonId()` mesmo quando o episódio foi direcionado a outra faixa editorial |
| `SushiAnimesArchiveSyncService` | Agendado a cada 6 h/manual | Cria obra/temporada/episódio, completa metadados vazios, adiciona fonte e publica elegíveis | Ainda pode criar uma segunda obra e publicá-la sem AniList confirmado; `ON CONFLICT` pode republicar temporada do provedor |
| `CatalogIntegritySeeder` | Todo boot | Normaliza `work.title` e remove thumbnails falsas | É uma regra editorial global rodando fora de uma camada de autoridade e sem lock por campo |
| `CatalogLocalizationSeeder` | Todo boot | IDs AniList, traduções, datas e thumbnails | Tem precedência parcial por `source`, mas continua sendo outro escritor de boot |
| Admin/editor | Sob demanda | Título, sinopse, status e visibilidade | As alterações são auditadas, porém não criam locks; um job posterior pode sobrescrevê-las |

## Violações por severidade

### P0 — identidade ou estrutura incorreta

1. Hunter × Hunter 2011 está sob o AniList da versão de 1999, enquanto a ficha correta está vazia.
2. `HiAnimeCatalogSeeder` pode sobrescrever `work.title`, `work_format`, `airing_status`, `story_status` e `visibility` em todo boot.
3. `HiAnimeSyncImporter` pode republicar a temporada original do vínculo mesmo quando usa uma temporada editorial diferente.
4. A proteção de nomes editoriais é implícita (`first_absolute IS NOT NULL`) e local a dois seeders; o teste de dois boots passou para One Piece, mas a mesma garantia ainda não é uma regra central nem uma restrição de banco aplicável a todas as obras.

### P1 — risco sistêmico

1. FIB e HiAnime fazem carga integral no boot. Reiniciar o backend continua sendo uma operação que modifica milhares de linhas.
2. O modelo V41 possui apenas uma view diagnóstica para episódios duplicados; não há unicidade efetiva por `(obra, absolute_number)`.
3. Não existe proveniência/lock por campo. O banco não sabe se um título veio do AniList, do editor ou de um provedor.
4. Provedores podem criar e publicar obras sem identidade AniList confirmada.
5. Atualizações de seeders não registram before/after por entidade no `catalog_audit_event`, impedindo atribuir uma regressão ao escritor exato.
6. `total_units` e `available_units` misturam contagem oficial e disponibilidade de provedor; a mesma coluna é usada para metadado, health e proteção contra contaminação.

## O que já está correto e deve ser preservado

- `external_identifier` tem governança, fila de ambiguidade e unicidade parcial para vínculos confirmados.
- `episode_source` já implementa corretamente várias fontes no mesmo episódio.
- `CanonicalEpisodeResolver` centralizou parte importante da resolução por número absoluto.
- A V40 bloqueia explosões evidentes de episódios no HiAnime.
- A V41 acrescentou `absolute_number`, faixas, tipo de temporada e escopo de identificador por temporada.
- One Piece está sem cópias canônicas e com backups de todas as reorganizações.
- A quarentena do especial de One Piece está correta e reversível.
- As mudanças locais recentes preservam melhor temporadas com faixa e títulos reais, mas ainda estão sem commit e não constituem uma política global.

## Política oficial de propriedade proposta

| Campo/domínio | Autoridade | Regra |
|---|---|---|
| ID AniList, formato, país, relações, total oficial, status oficial | AniList | Atualiza automaticamente, salvo override editorial explícito |
| Título de exibição, organização em temporadas/sagas, faixas, número absoluto, visibilidade | NekoFlow/editor | Provedor nunca altera |
| Título canônico de episódio | NekoFlow/editor; complemento validado quando vazio/genérico | Provedor sugere; só promove se a política aceitar |
| URL, idioma, dublagem, qualidade e saúde da fonte | Provedor dono da fonte | Só altera linhas de sua própria `episode_source` |
| Disponibilidade do episódio/obra | NekoFlow | Derivada das fontes válidas, não gravada unilateralmente pelo provedor |
| Capa/sinopse complementar | AniList primeiro; provedor somente se ausente | Nunca substitui override manual |

## Menor refatoração segura

Não é necessário criar outro catálogo paralelo. A menor mudança reutiliza o modelo atual:

1. Criar `CatalogAuthorityService`, como única porta de mutação para `work`, `season` e `episode`.
2. Criar uma tabela pequena `catalog_field_lock(entity_type, entity_id, field_name, locked_by, reason, created_at)`. Ela registra somente overrides editoriais; a matriz padrão de autoridade fica versionada no código.
3. Fazer o admin criar/remover locks por campo junto com `catalog_audit_event`.
4. Fazer AniList enviar um `WorkMetadataPatch` ao serviço central; campos bloqueados são ignorados e auditados.
5. Fazer FIB/Sushi/HiAnime usarem três operações centrais: `resolveWork`, `resolveCanonicalEpisode` e `upsertOwnedSource`. Provedores deixam de executar `UPDATE` estrutural direto.
6. Calcular disponibilidade em um serviço central após alteração de fonte. Provedor não escreve mais `work.visibility`, `season.visibility` ou `episode.availability` diretamente.
7. Adicionar trava de banco para número absoluto. A opção simples e segura é materializar `episode.work_id`, mantê-lo por trigger ao mudar `season_id` e criar índice único parcial `(work_id, absolute_number)` quando `absolute_number IS NOT NULL`.
8. Transformar FIB e snapshot HiAnime em jobs controlados, com `catalog_import_run`, lock, dry-run, histórico e endpoint administrativo. No boot, no máximo retomar job interrompido; nunca iniciar carga integral automaticamente.

## Etapas e rollback

### Etapa 1 — observabilidade e locks

- Adicionar `catalog_field_lock` e auditoria de decisão bloqueada.
- Não mudar o resultado dos importadores ainda.
- Rollback: remover uso do serviço; tabela é aditiva e pode permanecer.

### Etapa 2 — metadados e identidade

- Migrar primeiro AniList e `CatalogIntegritySeeder` para `CatalogAuthorityService`.
- Corrigir Hunter × Hunter com plano explícito e backup.
- Rollback: restaurar vínculo/obra pelo plano gravado; nenhuma exclusão em massa.

### Etapa 3 — temporadas e episódios

- Migrar Sushi, depois FIB, depois HiAnime.
- Cada provedor passa a anexar somente sua fonte ao episódio resolvido.
- Rollback: feature flag por provedor volta ao caminho antigo; backups preservam estrutura.

### Etapa 4 — tirar cargas do boot

- Desabilitar `ApplicationRunner` de FIB e HiAnime por padrão.
- Ativar jobs agendados/controlados somente depois de duas execuções dry-run idênticas.
- Rollback: reativar flag do runner temporariamente, sem reconstruir banco.

### Etapa 5 — restrições definitivas

- Ativar unicidade por obra/número absoluto e checagens de ownership.
- Só depois remover SQL estrutural legado dos importadores.
- Rollback: remover índice/trigger; dados permanecem.

## Testes de aceitação obrigatórios

1. Editar nomes/faixas do One Piece, executar FIB, Sushi, HiAnime e AniList, reiniciar duas vezes: nomes e faixas devem permanecer idênticos.
2. One Piece deve permanecer com 11 temporadas publicadas, 1.202 episódios e 1.202 números absolutos distintos; crescimento legítimo ocorre somente na faixa final.
3. Hunter × Hunter 2011 deve estar sob AniList `11061`; AniList `136` deve representar apenas a versão de 1999.
4. Repetir cada sincronização duas vezes: segunda execução deve produzir zero episódios novos e somente atualizar fontes do próprio provedor.
5. Um título editorial real nunca pode ser substituído por `Episode N`, `Episódio N` ou `Tn EPm`.
6. Uma fonte FIB indisponível não pode ocultar temporada que ainda tenha fonte Sushi/HiAnime.
7. Um provedor não pode publicar obra/temporada por conta própria.
8. Teste de concorrência deve provar que duas integrações não criam o mesmo `absolute_number`.
9. Teste estático/arquitetural deve falhar se classes de provedor contiverem SQL estrutural direto fora do serviço central.
10. A suíte completa deve passar. Em 24/11/2026, `mvn -q test` terminou com código 0 e o teste operacional de dois boots de One Piece também passou; ainda não existe teste automatizado de dois boots sucessivos nem teste da matriz completa de precedência.

## Decisão recomendada

Não expandir o catálogo nem adicionar outra API antes dessas etapas. O próximo trabalho deve ser a Etapa 1 e, em seguida, a correção explícita da identidade de Hunter × Hunter. A organização atual de One Piece pode permanecer no ar e passou no teste operacional de reinício; o passo seguinte é transformar essa proteção pontual em uma garantia central para todas as obras.

## Atualização — fundação da Etapa 1 implementada

Em 24/11/2026, a fundação foi integrada à branch V43 como migração aditiva V44:

- `catalog_field_lock` recebeu allowlist de campos por entidade, autor, motivo e timestamps;
- `CatalogAuthorityPolicy` e `CatalogAuthorityService` passaram a decidir escopo, lock e ownership;
- recusas são gravadas como `CATALOG_CHANGE_BLOCKED` em transação independente;
- edições manuais de obra criam locks automaticamente e também há endpoints explícitos para listar, criar e remover locks;
- AniList e o normalizador de integridade passaram pela autoridade antes de alterar o título e os metadados protegidos;
- snapshots FIB e HiAnime tornaram-se opt-in no boot (`FIBANIME_IMPORT_ENABLED` e `HIANIME_SNAPSHOT_IMPORT_ENABLED`);
- a configuração operacional do provedor HiAnime foi movida para a V44, portanto o sync contínuo não depende do snapshot estrutural;
- a suíte completa `mvn -q test` passou com código 0 em PostgreSQL 16 via Testcontainers.

Esta entrega ainda não declara proteção global: Sushi, FIB, HiAnime contínuo e demais SQLs estruturais precisam ser migrados gradualmente ao serviço central nas próximas etapas.
