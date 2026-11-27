# Execução da implantação V44

Data da janela: 24/11/2026 (America/Sao_Paulo)

## Resultado

A V44 foi implantada no banco real com sucesso. O backend está operando com a imagem candidata e somente o Sushi permanece habilitado como sincronizador estrutural de anime. FIB, snapshot HiAnime, HiAnime contínuo, AniList no boot e recuperação automática das leituras continuam desligados.

## Proteções de recuperação

- imagem V43 preservada como `nekoflow_true-backend:pre-v44-20261124` (`sha256:a07c7141dc80d5e1d3f0502dd2b966e24e82c778250e2dfd27b5e0fd70614e62`);
- imagem V44 ativa: `sha256:3b9fb9f4ba11692a0d528254523b6621562e391cc1e215bfaa98b66d65832f52`;
- backup final: `runtime/backups/nekoflow-pre-v44-final-20261124-231818.dump`;
- tamanho: 189.267.958 bytes;
- SHA-256: `41558213C309C26F4107241D34A7380C8BC8C0DDB66D6299EB4A7FEAEE694A81`;
- restauração isolada aprovada com `pg_restore --exit-on-error`;
- banco temporário e cópia interna removidos; dump externo preservado.

## Baseline V43 final

- 101.996 obras;
- 2.246 temporadas;
- 24.621 episódios;
- 45.391 fontes;
- 52.555 vínculos AniList;
- zero jobs de importação ou HiAnime ativos;
- One Piece: 11 temporadas publicadas, 1.202 episódios e 1.202 números absolutos;
- Hunter × Hunter: AniList 136 ainda ligado à obra com 148 episódios e AniList 11061 ainda vazio, sem correção automática.

## Migração e boots seguros

Flyway validou 45 migrações e aplicou somente `V44__catalog_authority_foundation` sobre a V43. A migração levou 64 ms.

Depois da aplicação foram executados dois reinícios seguros. Nos dois:

- health HTTP 200;
- nenhuma obra, temporada, episódio ou fonte foi criada;
- nenhuma carga Sushi, FIB, HiAnime ou leitura foi admitida;
- contagens permaneceram 101.996 / 2.246 / 24.621 / 45.391;
- zero runs de importação e HiAnime ativos.

O lock editorial foi exercitado dentro de transação: inserção aceita, leitura confirmada e rollback confirmado sem deixar linha de teste.

## Duas sincronizações Sushi

Execução 1: `e02fdd1e-3515-45bb-95ca-9e917898a4ca`

- 23:22–23:26;
- `COMPLETED`;
- 641 obras processadas;
- zero obras criadas;
- zero rejeições;
- 6 episódios legítimos e 20 fontes Sushi adicionados.

Os seis episódios novos foram exatamente uma unidade em cada obra:

- Aoashi;
- Overgeared;
- Tensei Goblin dakedo Shitsumon Aru;
- Kashita Maryoku wa ~Revo Barai~ de Kyousei Choushuu;
- Doumo, Suki na Hito ni Horegusuri wo Irai sareta Majo desu;
- TANK CHAIR.

O backup V43 foi restaurado novamente para comprovar esses deltas. As outras 14 fontes foram anexadas a episódios já existentes.

Execução 2: `d36a2dd7-0573-45af-b3d9-cd6f7bc02eb7`

- 23:29–23:33;
- `COMPLETED`;
- 641 obras processadas;
- zero obras criadas;
- zero rejeições;
- zero episódios ou fontes adicionais.

## Integridade após o Sushi

- obras: 101.996;
- temporadas: 2.246;
- episódios: 24.627;
- fontes: 45.411;
- fontes Sushi: 20.649;
- fontes não-Sushi: 24.762;
- zero conflitos canônicos;
- zero duplicidades por obra/número absoluto;
- One Piece: 11 / 1.202 / 1.202.

Hashes estruturais antes e depois das duas cargas:

- obras Sushi: `e4d784bfc7c2ebe8e4ac0ecfb4be2851`;
- temporadas Sushi: `2d0f62a2d9b9c1fcc3fef90ee82f6847`;
- fontes não-Sushi: `f8421c7c3a6a998a2609f2774a00b110`.

Todos permaneceram idênticos.

## Estado operacional final

```dotenv
NEKOFLOW_SCHEDULING_ENABLED=true
CATALOG_STARTUP_WRITES_ENABLED=false
ANILIST_SYNC_ON_BOOT=false
FIBANIME_IMPORT_ENABLED=false
HIANIME_SNAPSHOT_IMPORT_ENABLED=false
READING_RESUME_INTERRUPTED_ON_BOOT=false
HIANIME_SYNC_ENABLED=false
SUSHI_ANIMES_ENABLED=true
SUSHI_ANIMES_SYNC_INITIAL_DELAY_MS=180000
SUSHI_ANIMES_SYNC_INTERVAL_MS=21600000
```

Essas flags foram persistidas no `.env` local. Frontend, health, home, ficha de episódio e playback responderam HTTP 200.

## Rollback a partir deste ponto

Já existem 6 episódios e 20 fontes legítimos posteriores ao backup V43. Portanto, não restaurar cegamente o dump final. Em caso de falha futura, desabilitar o Sushi, preservar auditoria e preparar recuperação compensatória. O backup permanece válido como referência e recuperação integral somente se a perda desses deltas for explicitamente aceita.

## Próxima etapa

A próxima evolução arquitetural é a migração isolada do FIB para `CatalogAuthorityService`. Ela não foi iniciada nesta janela.
