# Validação da recuperação controlada de importações de leitura

Data: 24/11/2026

## Problema reproduzido

`ReadingProviderArchiveSyncService.resumeInterruptedImports()` era chamado por `ApplicationReadyEvent` e iniciava automaticamente uma carga nova quando o último run estivesse em `RUNNING` ou `FAILED`. Na homologação isso criou 11 obras durante o boot, mesmo com os agendamentos desligados.

## Correção

- O boot agora apenas detecta runs `RUNNING` sem trava ativa e os marca como `INTERRUPTED`.
- O run original, seus itens, checkpoints e contadores permanecem preservados.
- Cada órfão gera `READING_IMPORT_INTERRUPTED` em `catalog_audit_event`.
- Nenhum provedor é consultado durante a detecção.
- A sincronização comum é bloqueada quando existe uma interrupção ou falha recuperável.
- A retomada exige `POST /api/admin/catalog/reading-providers/{provider}/archive/resume` ou o opt-in operacional explícito `READING_RESUME_INTERRUPTED_ON_BOOT=true`.
- A retomada gera um run novo vinculado ao anterior na auditoria `READING_IMPORT_RESUMED` e reaproveita os itens concluídos como checkpoint.
- Falhas geram `READING_PROVIDER_SYNC_FAILED`.
- Cada provedor mantém uma trava consultiva PostgreSQL de sessão durante toda a execução. Outra thread ou instância não consegue admitir um segundo run.
- A trava é liberada explicitamente antes de devolver a conexão ao pool.

## Boot seguro

O padrão operacional passou a ser:

- `CATALOG_STARTUP_WRITES_ENABLED=false`;
- `ANILIST_SYNC_ON_BOOT=false`;
- `FIBANIME_IMPORT_ENABLED=false`;
- `HIANIME_SNAPSHOT_IMPORT_ENABLED=false`;
- `READING_RESUME_INTERRUPTED_ON_BOOT=false`.

`CatalogSeeder`, `CatalogLocalizationSeeder` e `CatalogIntegritySeeder` somente existem no contexto quando `nekoflow.startup.catalog-writes-enabled=true`. O modo seguro inicializa dependências e executa Flyway, mas não semeia nem normaliza o catálogo.

## Testes

`ReadingProviderRecoveryIntegrationTest` reproduz três jobs órfãos, representando as integrações de leitura que antes podiam criar as 11 obras observadas. Duas passagens consecutivas de boot seguro comprovam:

- zero chamadas às APIs dos provedores;
- zero alteração em obras, temporadas, episódios, fontes, edições, capítulos ou fontes de capítulo;
- histórico original preservado como `INTERRUPTED`;
- uma única auditoria por run, mesmo no segundo boot;
- sincronização comum bloqueada;
- retomada explícita admitida uma única vez;
- segunda tentativa concorrente sem criação de outro run;
- conclusão e auditoria da retomada.

Resultado final: 139 testes, 0 falhas, 0 erros e 1 ignorado.

## Auditoria dos escritores de inicialização

| Caminho | Situação após a correção |
|---|---|
| `CatalogSeeder` | opt-in por `CATALOG_STARTUP_WRITES_ENABLED` |
| `CatalogLocalizationSeeder` | opt-in pela mesma chave |
| `CatalogIntegritySeeder` | opt-in pela mesma chave |
| `FibAnimeCatalogSeeder` | já opt-in por `FIBANIME_IMPORT_ENABLED` |
| `HiAnimeCatalogSeeder` | já opt-in por `HIANIME_SNAPSHOT_IMPORT_ENABLED` |
| `AniListSyncService` no boot | desativado por padrão |
| Recuperação das leituras | detecta órfãos; não importa por padrão |
| HiAnime contínuo | ainda não migrado; precisa ficar desligado na janela |
| Sushi agendado | migrado para autoridade, mas fica desligado durante a aplicação da V44 |

`ContentSeeder`, `AdminProvisioner` e `DemoSeeder` não são importadores estruturais de anime; em produção o modo demo deve continuar desativado.

## Limite da garantia

Esta correção protege a inicialização e a recuperação das três integrações normalizadas de leitura. Não migra as escritas estruturais de FIB ou HiAnime e não corrige Hunter × Hunter. Não deve haver sobreposição entre uma instância antiga e uma nova durante o rollout, porque a versão antiga não mantém as novas travas consultivas.
