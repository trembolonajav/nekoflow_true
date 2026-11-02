# Linha de base de integridade do catálogo — 01/11/2026

Relatório obtido em transação `READ ONLY` no PostgreSQL local ativo. Nenhum vínculo, obra, fonte ou progresso foi modificado. As contagens são uma fotografia: os importadores continuavam ativos durante a coleta.

## Linha de base de 01/11/2026

- No momento desta coleta, o Flyway estava na V33; o banco ativo foi posteriormente migrado à V38, conforme o registro de implantação abaixo.
- 85.608 obras: 85.585 publicadas, 1.124 de animação e 84.484 de leitura.
- 1.956 chaves externas conflitantes, envolvendo 4.018 vínculos.
- 399 grupos com título exato repetido, envolvendo 855 obras. Título repetido é fila de revisão, não autorização para merge.
- 1.539 tentativas AniList em estado `AMBIGUOUS`.
- 21 obras com `available_units > total_units`.

## Metadados pendentes

- 84.893 obras sem idioma original.
- 13.159 obras sem sinopse completa.
- 255 obras sem capa.
- 637 obras sem classificação de conteúdo.

Classificação ausente, `ADULT` e `EXPLICIT` permanecem permitidos conforme decisão editorial atual. Esses valores são indicadores de completude, não filtros de publicação.

## Relações e leitura

- 1 franquia e 2 relações entre obras.
- 452.161 fontes de capítulo habilitadas, todas atualmente classificadas como `EXTERNAL_LINK`.
- 451.977 fontes habilitadas sem `page_count` conhecido.
- 38 páginas armazenadas.

Consequentemente, a interface deve distinguir link externo de leitura interna e nunca fabricar capítulos ou páginas para preencher lacunas.

## Divergências dos snapshots

O comando `python tools/audit_catalog_integrity.py`, executado sem `--write`, encontrou:

- HiAnime: 40 vínculos divergentes, afetando 449 episódios.
- FIB Anime: 6 temporadas cruzadas, afetando 65 episódios.

Os seeders já colocam esses 46 casos em quarentena. O relatório detalhado foi gerado em `audit/catalog-integrity.json`.

## Ensaio das migrations em homologação

O backup de 103.196.266 bytes foi restaurado em uma base temporária separada, contendo 80.892 obras e 3 usuários. O backend Spring Boot 3.5.16:

- validou as 36 migrations;
- identificou corretamente a base restaurada na V33;
- aplicou V34 e V35 em 0,876 segundo;
- iniciou normalmente contra a base migrada;
- preservou as 80.892 obras e os 3 usuários;
- converteu 3.920 vínculos legados em `AMBIGUOUS`, distribuídos por 1.920 chaves conflitantes;
- manteve 152.935 vínculos `CONFIRMED` sem nenhuma chave confirmada duplicada.

A base temporária e a cópia do dump dentro do container foram removidas depois da validação. O banco ativo permaneceu na V33 e não foi alterado.

### PR-03 — classificação e saneamento

Em 02/11/2026, o mesmo backup foi restaurado novamente e migrado da V33 até a V36. O ensaio confirmou:

- 37 migrations validadas e V34–V36 aplicadas em 30,196 segundos;
- 3.920 vínculos ambíguos classificados, sem nenhum item sem categoria;
- 56 vínculos em 10 grupos `PROVIDER_COLLISION`, prioridade alta;
- 790 vínculos em 393 grupos `DUPLICATE_CANDIDATE`, prioridade baixa;
- 3.074 vínculos em 1.517 grupos `REVIEW_REQUIRED`, prioridade média;
- nenhuma chave duplicada permaneceu `CONFIRMED`;
- as 21 obras com `available_units > total_units` foram corrigidas e a inconsistência caiu para zero;
- a migration registrou em `admin_audit` os IDs e valores antes/depois das 21 correções;
- as 80.892 obras e os 3 usuários foram preservados.

As categorias apenas priorizam a fila editorial. Elas não confirmam identidade, não fundem obras e não removem vínculos. Novas colisões entram como `REVIEW_REQUIRED` e continuam bloqueadas para publicação automática. A segunda base temporária e a cópia do dump também foram removidas após a validação; o banco ativo continuou na V33.

### PR-04 — registro central de provedores

Em 02/11/2026, a V37 foi validada primeiro em PostgreSQL vazio e depois sobre uma nova restauração isolada do backup legado. O ensaio confirmou:

- 10 provedores no registro central, dos quais 8 possuem teste de saúde automatizado;
- capacidades, idiomas, tipo de integração, situação de autorização, endpoint, estado e prioridade editorial reunidos no mesmo contrato;
- todos os 5 provedores de mídia legados vinculados ao registro, sem vínculo conhecido órfão;
- 11.378 fontes FIB, 19.163 fontes Sushi e 5.003 fontes HiAnime subordinadas à prioridade do registro;
- prioridade inicial FIB 10, Sushi 20 e HiAnime 30, ajustável pela API administrativa sem alteração do Player;
- provedores desabilitados no registro deixam de ser oferecidos pelo playback e pelo manifesto de disponibilidade;
- histórico de saúde V35 incorporado à visão administrativa do provedor;
- as 80.892 obras e os 3 usuários preservados.

O teste de integração alterou a preferência entre FIB e HiAnime somente no registro e confirmou a inversão da primeira fonte retornada. A base temporária e os arquivos copiados para o contêiner foram removidos após a validação. O banco ativo permaneceu na V33.

### PR-05 — resolvedor único de fontes

Em 02/11/2026, a V38 foi aplicada em PostgreSQL vazio e sobre uma nova restauração isolada do backup legado. O contrato passou a resolver episódios por versão de áudio/legenda e capítulos por edição e idioma, considerando prioridade editorial, janela de disponibilidade, preferência e saúde.

O ensaio legado confirmou:

- 452.161 fontes de capítulos processadas e vinculadas ao registro central;
- nenhuma fonte conhecida ficou sem `registry_code`;
- 272.530 fontes ManhwaBuddy, 115.098 WeebCentral, 61.992 MangaLivre e 2.541 TiaManhwa classificadas;
- nenhum `source_type` foi reescrito: as 452.161 referências permaneceram `EXTERNAL_LINK` no armazenamento;
- a capacidade `INTERNAL_READER` identifica separadamente os adaptadores capazes de produzir manifesto interno;
- zero janelas de disponibilidade inválidas;
- 80.892 obras e 3 usuários preservados.

Os testes de aceite confirmaram que fallback de servidor não troca uma versão dublada por legendada, que idioma divergente não troca a edição e que importação publicada, leitura por adaptador e link externo retornam modos distintos. A base temporária e os arquivos do contêiner foram removidos; o banco ativo continuou na V33.

### Implantação controlada — V34 a V38

Em 02/11/2026, depois da homologação, backend e importadores foram interrompidos para congelar escritas. O banco ativo na V33 tinha 97.780 obras, 3 usuários, 35.548 fontes de episódios e 452.233 fontes de capítulos. Foi gerado antes da alteração o backup restaurável `runtime/backups/nekoflow_pre_v34_v38_20261102_193929.dump`, com 126.989.137 bytes, 541 itens no catálogo do `pg_restore` e SHA-256 `462804BB4C6A91E3507B015F3DF08F9F81AC8B5CFD3E0DCFE2BEC22CB918A437`.

O Flyway aplicou as cinco migrations em 43,8 segundos e iniciou o backend na V38 sem falhas. A validação pós-implantação confirmou 10 provedores registrados, nenhuma fonte conhecida sem `registry_code`, nenhuma janela inválida, nenhum vínculo ambíguo sem classificação, nenhuma contagem com disponível maior que total e preservação dos 3 usuários. Os smoke tests resolveram episódio no Player e capítulo no Leitor preservando versão e edição. Frontend e importadores foram então reativados e ficaram saudáveis.

## Maiores conflitos externos

| Provedor | ID externo | Obras vinculadas |
| --- | ---: | ---: |
| AniList | 78427 | 14 |
| MAL | 48427 | 14 |
| AniList | 217154 | 8 |
| AniList | 216339 | 6 |
| FIB Anime | `attack-on-titan` | 6 |
| AniList | 190018 | 5 |
| MAL | 178259 | 5 |
| AniList | 141480 | 4 |
| AniList | 155483 | 4 |
| FIB Anime | `my-hero-academia` | 4 |

## Repetição

Execute a consulta completa, de modo somente leitura, com:

```powershell
Get-Content -Raw tools\catalog_integrity_report.sql | docker exec -i nekoflow_true-postgres-1 psql -U nekoflow -d nekoflow
```

Antes de qualquer correção em massa futura: congelar importadores, gerar novo backup, ensaiar a mudança em uma restauração isolada e tratar cada conflito pela fila editorial. Nenhum dos números acima deve produzir merge automático.
