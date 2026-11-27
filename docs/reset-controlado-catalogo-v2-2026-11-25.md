# Reset controlado do catálogo V2 — 2026-11-25

## Resultado executivo

A base técnica para o catálogo simplificado foi preparada e homologada sem alterar o banco V44 real. O código ativo reconhece somente AniList, Sushi Animes e MangaLivre. O HiAnime permanece preservado no repositório, mas fechado por uma quarentena de configuração que não pode ser liberada por variável de ambiente comum. Os demais provedores foram retirados das rotas, jobs, configuração, registro visível, fetchers, composição e testes ativos.

Não houve deploy, troca de banco, reinicialização ou recriação dos contêineres reais. O reset foi aplicado exclusivamente no banco isolado `nekoflow_catalog_reset_homolog_20261125`.

## Autoridade após a simplificação

| Área | Autoridade ativa |
| --- | --- |
| Identidade, metadados e estrutura canônica | AniList + `CatalogAuthorityService` |
| Fontes de anime | Sushi Animes |
| Catálogo e fontes de leitura | MangaLivre |
| HiAnime | Código preservado, sincronização/boot/health/fontes públicas bloqueados |
| FIB, WeebCentral, ManhwaBuddy, TiaManhwa, Comix, Animes Digital/AniVideo | Removidos da aplicação ativa |

`CatalogAuthorityService`, `CatalogAuthorityPolicy` e `CanonicalEpisodeResolver` foram preservados. As consultas públicas de catálogo, home, apresentação e reprodução agora filtram fontes de anime pelo `registry_code='sushi-animes'`; leitura externa aceita somente `Manga Livre`.

## Limpeza realizada

- Removidos controllers, clients, seeders e sincronizadores dos provedores descartados.
- Removidos endpoints administrativos, configurações, variáveis de ambiente e verificações de saúde correspondentes.
- Removidos os fetchers Comix e TiaManhwa e seus serviços dos arquivos Compose.
- Removidos seeds, ferramentas e testes específicos de FIB e dos provedores de leitura antigos.
- Registro administrativo limitado a AniList, Sushi, MangaLivre e HiAnime; HiAnime é sempre apresentado como desabilitado/quarentenado e sua tentativa de ativação retorna conflito.
- Player, leitor e consultas públicas reforçados para não expor fontes legadas mesmo se o código for apontado acidentalmente para uma base antiga.

As migrações históricas V1–V44 continuam contendo referências antigas. Isso é intencional: elas preservam a capacidade de reproduzir e restaurar a história do banco. Elas não representam provedores ativos.

## Banco isolado e preservação

Backup completo utilizado:

- `runtime/backups/nekoflow-v44-fib-homolog-20261125.dump`
- SHA-256: `014AD6EE2D95DABB91D50B5DF4EA7D8B8671A73568A4223763FCE7B51FE23438`

Arquivo da área pessoal preservada:

- `runtime/backups/nekoflow-catalog-reset-archive-20261125.dump`
- SHA-256: `9BF3C8D1CBF01A8168132787F6C61202EC3D5BC4A45653CFB4F625B66EB5DB64`

O reset isolado criou o lote `85e46fb8-5823-46ce-90e3-1b95cc0ee234` e arquivou 1.319 registros pessoais em JSONB. Foram preservados 3 usuários e as estruturas de autenticação, perfil, preferências, papéis e auditoria de segurança.

Contagens após o reset isolado:

| Entidade | Quantidade |
| --- | ---: |
| Obras | 0 |
| Temporadas | 0 |
| Episódios | 0 |
| Edições | 0 |
| Capítulos | 0 |
| Usuários | 3 |

Registro de integrações:

| Provedor | Ativo | Health ativo |
| --- | --- | --- |
| AniList | sim | sim |
| Sushi Animes | sim | sim |
| MangaLivre | sim | sim |
| HiAnime | não | não |

Os únicos `media_provider` mantidos foram `SUSHI_ANIMES_CDN` e `MANGA_LIVRE_CDN`.

## Estratégia de reset e Flyway

Os scripts estão em `sql/catalog-reset-v2/`:

- `001_archive_and_reset_isolated_v44.sql`: exige nome de banco contendo `reset`, `homolog` ou `isolated`, exige V44 como última migração bem-sucedida, arquiva estado pessoal e limpa o catálogo.
- `002_verify_clean_base.sql`: falha se restar conteúdo, provedor indevido ou HiAnime habilitado.
- `README.md`: runbook e estratégia de baseline.

O reset não foi transformado em uma V45 destrutiva. A recomendação é construir um baseline consolidado somente depois da reconstrução e da decisão explícita de corte, mantendo V1–V44 disponíveis para restauração e auditoria.

## Inicialização e testes

O backend foi iniciado duas vezes contra o banco isolado, com agendamentos, escritores de catálogo, AniList no boot, Sushi e bootstrap de demonstração desligados.

Nas duas inicializações:

- Flyway reconheceu a V44 sem aplicar migrações novas;
- o backend iniciou normalmente;
- nenhuma obra, temporada, episódio, edição, capítulo ou execução de importação foi criada;
- os 3 usuários permaneceram preservados.

Validações executadas:

- compilação backend: aprovada;
- suíte backend completa e regressões finais: 146 testes registrados, 0 falhas, 0 erros, 2 ignorados;
- frontend: 45 testes aprovados;
- build frontend: aprovado, apenas aviso existente de tamanho de chunk;
- duas inicializações seguras: aprovadas;
- varredura de referências ativas dos provedores removidos: limpa; ocorrências restantes estão somente em migrações históricas e no teste que proíbe sua reintrodução.

## O que não foi executado

- Nenhum deploy ou corte para produção.
- Nenhuma limpeza no banco V44 real.
- Nenhuma interrupção ou recriação dos contêineres reais.
- Nenhuma importação AniList/Sushi/MangaLivre na base limpa.
- Nenhuma migração ou ativação do HiAnime.
- Nenhuma correção de Hunter × Hunter.
- Nenhuma fusão de obras antigas.
- Nenhum commit foi criado.

Os contêineres antigos do ambiente real podem continuar existindo enquanto o corte não for autorizado; os arquivos de composição candidatos já não os recriam.

## Pendências e recomendação

O reset/base limpa e a quarentena arquitetural estão homologados. A próxima etapa segura é reconstruir o catálogo canônico no banco isolado a partir do AniList, cobrindo 2025 até a data atual e classificando corretamente TV, ONA, OVA, filmes e especiais. Depois, Sushi e MangaLivre devem apenas associar fontes às identidades canônicas, com duas execuções para comprovar idempotência.

Somente após auditoria de cobertura, identidade, temporadas, episódios, fontes e reconciliação do estado pessoal deve ser preparada uma autorização separada para o corte. Não é recomendável apontar esta versão para o banco V44 antigo nem executar a fase de produção antes disso.
