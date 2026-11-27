# Homologação do catálogo V2 — AniList e Sushi

Data: 26/11/2026

Banco: `nekoflow_catalog_reset_homolog_20261125`

Produção: V44 preservada, sem deploy ou alteração de dados

## Resultado executivo

A reconstrução do catálogo de animação foi concluída em homologação isolada. O inventário oficial
do AniList foi coletado para 01/01/2025 a 26/11/2026 e complementado com animes iniciados antes de
2025 que continuaram em exibição ou terminaram dentro do período. O Sushi foi sincronizado somente
para identidades anteriormente confirmadas. Nenhum casamento por título foi aplicado.

O catálogo ainda não deve substituir produção: todas as obras estão em `DRAFT`, 500 itens Sushi
permanecem em revisão e os 1.319 registros pessoais arquivados ainda precisam de religação por
identidade. Fazer o corte agora produziria um catálogo público incompleto.

## Evidência operacional

Foi recebida uma cópia visual de 11 páginas do instrumento atribuído ao licenciamento AniList. A
versão contém objeto, escopo técnico, vigência, confidencialidade, anexo e blocos visuais de
assinatura. O arquivo é composto por imagem e não oferece assinatura criptográfica verificável pelo
PDF; portanto, o registro é de evidência visual recebida, não de validação forense. Nenhuma parte,
documento pessoal, valor, assinatura ou cláusula confidencial foi copiada para o repositório.

A declaração do responsável continua registrada sob
`operator-attestation-2026-11-25`. Em conjunto, as evidências foram aceitas para esta decisão
operacional isolada.

## Proteções implementadas

- AniList e MangaLivre continuam inativos por padrão.
- Uma ingestão exige aceite do provedor, referência exata da declaração, opt-in isolado e banco com
  marcador `homolog`, `isolated` ou `reset`.
- Os utilitários recusam `--apply` em banco sem marcador isolado.
- O Docker de produção não contém os opt-ins de licenciamento.
- O importador AniList não converte formato ausente em outro tipo; o registro fica em quarentena.
- Payload AniList idêntico não atualiza dados nem timestamps.
- Sushi verifica identidade confirmada antes de carregar a página da obra.
- Sushi sem identidade entra em `REVIEW`; não cria obra nem temporada.
- A segunda sincronização classifica fonte idêntica como `UNCHANGED`, não como atualização falsa.

## Inventário AniList

| Métrica | Resultado |
| --- | ---: |
| Registros oficiais relevantes | 1.626 |
| Iniciados em 2025–2026 | 1.407 |
| Iniciados antes e sobrepostos ao período | 219 |
| Vinculados na homologação | 1.625 |
| Em quarentena por formato ausente | 1 |
| Identificadores AniList duplicados | 0 |
| Obras locais fora do inventário | 0 |
| Problemas de dados detectados pela auditoria | 0 |

Formatos preservados separadamente: `TV`, `TV_SHORT`, `MOVIE`, `ONA`, `OVA`, `SPECIAL` e `MUSIC`.
Todos os registros foram criados como `DRAFT`; nenhum item foi publicado automaticamente.

### Idempotência AniList

Na repetição do mesmo arquivo:

- `created=0`;
- `updated=0`;
- `unchanged=1625`;
- `relations=0` novas;
- uma rejeição auditada por `UNSUPPORTED_OR_MISSING_FORMAT`.

## Agregação Sushi

Foram lidos 497 pares AniList/Sushi confirmados na base V44 anterior; 311 pertencem ao escopo do
novo inventário e foram migrados por ID para homologação. O catálogo Sushi atual apresentou 642
obras:

| Resultado final | Quantidade |
| --- | ---: |
| Identidades processadas | 142 |
| Sem identidade confirmada (`REVIEW`) | 500 |
| Episódios canônicos agregados | 2.296 |
| Fontes Sushi agregadas | 2.691 |
| Obras criadas pelo Sushi | 0 |
| Temporadas criadas pelo Sushi | 0 |
| Fontes duplicadas | 0 |
| Falhas finais | 0 |

Duas fichas retornaram HTTP 204 na página de metadados, mas seus episódios continuaram válidos pelo
sitemap. Na execução final: `created=0`, `updated=0`, `unchanged=142`, `sources=0`, `REVIEW=500`.

## Regressão: Seitokai ni mo Ana wa Aru!

- identidade AniList: 191656;
- total oficial planejado: 12 episódios;
- episódios atualmente encontrados no Sushi: 8;
- episódios disponíveis com fonte: 8;
- fontes por episódio: 1;
- situação na homologação: obra e temporada em `DRAFT`.

O estado anterior de três episódios estava desatualizado. A diferença entre 12 e 8 não é falha de
agregação: 12 é o total planejado e 8 são os episódios já publicados pelo provedor na data da coleta.

## MangaLivre e HiAnime

O escopo desta reconstrução é somente animação. Não há obras de leitura nem identificadores
MangaLivre na base isolada; portanto, nenhuma sincronização MangaLivre foi artificialmente iniciada.
HiAnime permanece integralmente em quarentena e não participou da reconstrução.

## Testes e recuperação

- Backend: 155 testes, 0 falhas, 0 erros, 2 ignorados.
- Frontend: 45 testes, 0 falhas.
- Build frontend: aprovado; somente o aviso conhecido de chunk acima de 500 kB.
- `git diff --check`: sem erro de whitespace; apenas avisos de conversão LF/CRLF.
- Backup pré-AniList: formato custom do PostgreSQL, 583 entradas, índice legível por `pg_restore`.
- Imagem temporária: `nekoflow-backend:catalog-v2-homolog-20261126`.
- Contêiner temporário encerrado após a homologação.

## Estado final e próximos bloqueios de corte

Produção continua na V44, sem qualquer alteração decorrente desta homologação. Antes do corte ainda
são necessários:

1. decidir editorialmente quais obras com fonte podem sair de `DRAFT`;
2. revisar os 500 IDs Sushi não confirmados, sem fusão automática;
3. preparar e validar a religação dos 1.319 registros pessoais arquivados por identidade;
4. criar backup final e ensaiar a troca/restauração do banco candidato;
5. executar uma autorização específica de corte, com contagens e rollback.

Não há bloqueio técnico na ingestão AniList/Sushi isolada. O bloqueio restante é de curadoria e
migração segura de estado pessoal; um deploy neste ponto seria prematuro.
