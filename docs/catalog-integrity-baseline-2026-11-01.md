# Linha de base de integridade do catálogo — 01/11/2026

Relatório obtido em transação `READ ONLY` no PostgreSQL local ativo. Nenhum vínculo, obra, fonte ou progresso foi modificado. As contagens são uma fotografia: os importadores continuavam ativos durante a coleta.

## Estado do banco ativo

- Flyway aplicado até V33; V34 e V35 permanecem pendentes de implantação controlada.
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

Antes de qualquer correção em massa: congelar importadores, gerar novo backup, aplicar V34/V35 em homologação restaurada e tratar cada conflito pela fila editorial. Nenhum dos números acima deve produzir merge automático.
