# Inventário final de integrações — NekoFlow V2

Data: 27/11/2026. Escopo: candidato local, sem deploy e sem acesso à produção V44.

## Provedores permitidos

| Provedor | Estado | Função | Escrita permitida |
| --- | --- | --- | --- |
| AniList | ativo | identidade, ficha, relações e metadados canônicos | somente campos canônicos sob `CatalogAuthorityService` |
| Sushi Animes | ativo | identidade Sushi, episódios e fontes de reprodução | unidades/fontes Sushi; não cria obra nem altera metadado editorial |
| MangaLivre | ativo | identidade MangaLivre, edições, capítulos e leitor | unidades/fontes MangaLivre; não cria obra nem altera estrutura AniList |
| HiAnime | preservado, desativado | código em quarentena | nenhuma; beans só existem com `nekoflow.hianime.quarantine-released=true`, fixado em `false` |

FIB Anime, WeebCentral, TiaManhwa, ManhwaBuddy, Comix e adaptadores genéricos de
leitura foram removidos do código Java ativo, frontend, Compose e variáveis de ambiente.
Referências em migrações históricas permanecem somente para reproduzir bancos antigos.

## Superfícies HTTP relevantes

- Catálogo público: `CatalogController`, `CatalogV1Controller`, `HomeController` e
  `CalendarController`.
- Reprodução/leitura: `MediaController` e `SushiAnimesStreamController`.
- Identidade e governança administrativa: `CatalogAdminController`,
  `CatalogAuthorityController`, `WorkIdentityController`, `CatalogImportController` e
  `ProviderRegistryController`.
- Integrações autorizadas: `MangaLivreController`,
  `MangaLivreCatalogSyncController` e `SushiAnimesArchiveSyncController`.
- Saúde: `IntegrationHealthController` e `ServerHealthController`.
- Usuários: `AuthController`, `AccountController`, `MeController`,
  `PersonalLibraryV1Controller` e `NotificationController`.
- HiAnime: `HiAnimeSyncController` está no código, porém o bean inteiro é ausente quando
  a quarentena não é liberada; não há rota ativa na V2 planejada.

Os endpoints administrativos permanecem protegidos pelo `SecurityConfig`. O lote
MangaLivre é administrativo, possui trava contra concorrência e não executa no boot.

## Jobs e inicialização

Todos os `@Scheduled` dependem do `SchedulingConfig` e devem iniciar o corte com
`NEKOFLOW_SCHEDULING_ENABLED=false`:

- saúde de integrações;
- sincronização periódica AniList;
- vinculador AniList de leituras;
- disponibilidade de idiomas;
- saúde de servidores;
- sincronização de arquivo Sushi.

Os seeders `CatalogSeeder`, `CatalogLocalizationSeeder` e `CatalogIntegritySeeder`
dependem de `CATALOG_STARTUP_WRITES_ENABLED=true`; o valor de corte deve ser `false`.
AniList no boot permanece `false`. HiAnime exige a liberação explícita da quarentena,
que não deve existir na configuração V2.

## Contrato de mídia e publicação

- Registro de mídia observado no banco: somente `SUSHI_ANIMES_CDN` e
  `MANGA_LIVRE_CDN`.
- Fontes finais: 2.691 fontes de episódio, todas `Sushi Animes`; 62.245 fontes de
  capítulo, todas `Manga Livre`.
- `PlaybackService` e `CatalogV1Controller` filtram reprodução pública pelo registro
  `sushi-animes`, fonte habilitada e obra/temporada publicada.
- `ReaderService` e `CatalogV1Controller` filtram leitura por provedor `Manga Livre`,
  fonte habilitada, host permitido e obra publicada.
- Publicação de animação requer AniList confirmado, Sushi confirmado e fonte Sushi.
- Publicação de leitura requer MangaLivre confirmado e fonte MangaLivre.
- Resultado homologado: 110 animes e 752 leituras publicados; zero violação da política.

## Idiomas

A interface oferece áudio japonês e legenda PT-BR ou desligada. As opções multilíngues
ficam ocultas, mas a normalização e a leitura de preferências antigas continuam no
código para compatibilidade futura. No catálogo homologado foram observadas 1.411
fontes com áudio `ja` e legenda `pt-BR`, além de 1.280 fontes dubladas `pt-BR`. Idioma
ausente não é inferido.

## Variáveis de implantação

Obrigatórias ou sensíveis: `DB_NAME`, `DB_USER`, `DB_PASSWORD`, `NEKOFLOW_PUBLIC_URL`,
`MEDIA_SIGNING_SECRET`, `MAIL_HOST`, `MAIL_PORT`, `MAIL_USERNAME`, `MAIL_PASSWORD`,
`MAIL_AUTH`, `MAIL_STARTTLS` e cookie seguro de sessão.

Controles de segurança do corte:

- `NEKOFLOW_SCHEDULING_ENABLED=false` na primeira subida;
- `CATALOG_STARTUP_WRITES_ENABLED=false`;
- `ANILIST_SYNC_ON_BOOT=false`;
- `SUSHI_ANIMES_ENABLED=true`, mas agendamento ainda bloqueado;
- `MANGALIVRE_ENABLED=true`, sem ingestão automática;
- `ANILIST_CATALOG_INGESTION_APPROVED=false` fora de operação licenciada explícita;
- `MANGALIVRE_CATALOG_INGESTION_APPROVED=false` fora de operação licenciada explícita;
- `NEKOFLOW_DEMO=false`;
- `NEKOFLOW_BOOTSTRAP_ADMIN=false` após provisionamento controlado;
- nunca definir ou expor uma variável que libere a quarentena HiAnime.

## Dependências de execução

Backend: Spring Boot 3.5.16, Java 17+, Web, JPA, Actuator, Security, Session JDBC,
Mail, Validation, Flyway/PostgreSQL, Bouncy Castle 1.78.1 e jsoup 1.18.1.
Testes: Spring Test, Security Test e Testcontainers 1.21.4 como fallback de CI; o helper
`IntegrationPostgres` permite PostgreSQL externo isolado.

Frontend: React 18.3.1, React DOM 18.3.1, React Router 7.18.5, hls.js 1.5.17 e Vite
8.3.5. Não existe fetcher Node separado para provedor removido.
