# Reconstrução do catálogo V2 — conformidade e piloto local

Data da verificação: 25/11/2026

Ambiente: homologação isolada `nekoflow_catalog_reset_homolog_20261125`

Produção V44: não alterada

## Decisão executiva

A reconstrução real com dados do AniList não foi iniciada. Em 25/11/2026, o responsável pelo
NekoFlow apresentou uma declaração expressa, assumiu responsabilidade pela veracidade das
autorizações e informou que os instrumentos executados não podem ser compartilhados por obrigação
de confidencialidade. Essa declaração foi aceita como fundamento operacional para uma homologação
isolada e limitada, sem ser tratada como verificação jurídica independente.

Fontes oficiais consultadas:

- https://docs.anilist.co/guide/terms-of-use
- https://anilist.gitbook.io/anilist-apiv2-docs/docs/guide/rate-limiting
- https://docs.anilist.co/guide/considerations

Esta avaliação é técnica e operacional, não um parecer jurídico.

## Escopo autorizado neste momento

| Fonte | Evidência | Decisão |
| --- | --- | --- |
| AniList | Declaração do responsável registrada sob `operator-attestation-2026-11-25` | Elegível somente para piloto isolado, com opt-in e allowlist |
| Sushi Animes | Autorização formal de catálogo e CDN registrada em 28/10/2026 em `V28__sushi_animes_authorized_stream.sql` e `docs/sushi-animes-catalog-import.md` | Pode fornecer fontes após identidade canônica confirmada |
| MangaLivre | Declaração do responsável registrada sob `operator-attestation-2026-11-25` | Elegível somente para piloto unitário isolado; ingestão ampla continua vedada |
| HiAnime | Quarentena arquitetural | Continua totalmente bloqueado |

Nenhuma chamada de coleta foi feita ao AniList ou MangaLivre nesta etapa. Nenhuma sincronização Sushi foi iniciada, pois ainda não existem identidades canônicas reais aprovadas na base limpa.

## Proteções implementadas

- `AniListUsagePolicy` bloqueia toda leitura de mídia destinada à ingestão com o código `ANILIST_TERMS_APPROVAL_REQUIRED`.
- A ingestão exige aceite do provedor, referência exata da declaração, opt-in isolado e banco cujo
  nome indique homologação/reset; todos os valores continuam inativos por padrão.
- O cliente AniList trata HTTP 429, respeita `Retry-After` e limita novas tentativas.
- O ciclo sequencial usa intervalo de 2,2 segundos, mantendo margem abaixo do limite degradado de 30 requisições/minuto.
- `MangaLivreUsagePolicy` bloqueia ingestão com `MANGALIVRE_TERMS_APPROVAL_REQUIRED`.
- O importador abrangente MangaLivre, que podia criar fichas, foi removido.
- A sincronização unitária MangaLivre deixou de casar por slug: exige `external_identifier` `MANGALIVRE`, escopo `WORK` e estado `CONFIRMED`.
- Sushi continua subordinado ao `CatalogAuthorityService`: não escolhe identidade nem cria obra/temporada.

## Planejador canônico local

Foi criado `CanonicalCatalogPlanner`, um planejador puro que não chama APIs e não grava no banco. O piloto usa somente dados sintéticos e valida:

- escopo de 01/01/2025 a 25/11/2026;
- inclusão de série iniciada antes de 2025 que continua em exibição;
- inclusão de lançamentos antigos somente como contexto de uma continuação relevante;
- preservação de cada ID AniList de lançamento;
- agrupamento em série apenas com chave de série previamente confirmada;
- ausência de fusão automática por relação `SEQUEL`;
- separação de filmes, OVA, especiais, remakes e spin-offs;
- ordem editorial por data e decisão explícita, nunca por `seasonYear`;
- rejeição de identidade inválida ou ID duplicado;
- estado `DRAFT` quando não há conteúdo autorizado;
- estado máximo `REVIEW` para o piloto: nenhuma fixture é publicada automaticamente.

Resultado agregado das fixtures:

| Item | Quantidade |
| --- | ---: |
| Registros de lançamento avaliados | 12 |
| Lançamentos aceitos no plano | 10 |
| Obras canônicas propostas | 8 |
| Obras em `REVIEW` | 7 |
| Obras em `DRAFT` | 1 |
| Obras publicadas | 0 |
| Rejeições | 2 |

Motivos das rejeições: `DUPLICATE_ANILIST_ID` e `INVALID_IDENTITY`.

## Sincronizações de provedores

As duas sincronizações sucessivas por provedor ainda não foram executadas, deliberadamente:

- AniList: a declaração operacional foi registrada; falta definir e aprovar a allowlist do piloto.
- Sushi: não há lote real canônico aprovado ao qual associar fontes.
- MangaLivre: somente sincronização unitária de identidade confirmada é elegível para o piloto;
  importação ampla permanece removida.

Executar duas vezes antes da allowlist produziria uma falsa homologação. A idempotência estrutural do
Sushi e da autoridade central permanece coberta pela suíte existente; a idempotência com dados reais
será verificada no piloto isolado depois da aprovação explícita do lote.

## Testes e boots

- Backend: 153 testes, 0 falhas, 0 erros, 2 ignorados.
- Frontend: 45 testes, 0 falhas.
- Build frontend: aprovado; permanece apenas o aviso conhecido de chunk acima de 500 kB.
- Dois boots seguros da imagem candidata contra a base isolada: aprovados.
- Contagens após os dois boots: 0 obras, 0 temporadas, 0 episódios, 0 edições, 0 capítulos, 3 usuários, 0 execuções HiAnime e 0 importações.

Os 1.319 registros pessoais arquivados e os backups anteriores permanecem preservados. Não houve religação por título.

## Plano condicionado de expansão

1. Solicitar autorização ao AniList descrevendo claramente catálogo público, persistência/cache, biblioteca/progresso, volume estimado, finalidade, receita e relação complementar pretendida.
2. Solicitar ao MangaLivre confirmação escrita do alcance: catálogo, metadados, capítulos, hotlink/exibição de páginas e operação em escala.
3. Registrar evidência, validade, limites e contato no registro de provedores.
4. Criar uma allowlist inicial pequena de identidades confirmadas e conteúdo realmente disponível.
5. Executar dry-run e revisão humana; nenhum item ambíguo entra.
6. Executar duas sincronizações isoladas por provedor, comparar hashes e exigir zero inserção na segunda.
7. Testar disponibilidade por host e formato sem desativação em massa por uma falha única.
8. Somente então avaliar expansão. Deploy e corte continuam fora do escopo.

## Bloqueios restantes

- Allowlist real de obras com identidade e conteúdo autorizado.
- Mapeamento confiável entre IDs antigos e novos para os dados pessoais.
- Homologação real em lote pequeno, com duas execuções e comprovação de idempotência.
- Autorização separada e explícita antes de qualquer ativação em produção.

## Revisão posterior das evidências apresentadas

Foram examinadas, em 25/11/2026, versões parciais de instrumentos e capturas de conversa fornecidas
privadamente pelo responsável do projeto. Nenhum conteúdo confidencial, dado pessoal ou cópia dos
arquivos foi incorporado ao repositório.

A evidência apresentada não permite liberar tecnicamente as ingestões:

- o instrumento atribuído ao AniList declara expressamente ser simulação/modelo fictício,
  exclusivamente demonstrativo, não emitido, aprovado ou assinado pelo AniList e sem valor de
  licença comercial efetiva;
- esse mesmo instrumento remete armazenamento persistente, coleta em escala, redistribuição,
  limites, retenção e condições financeiras a uma licença definitiva ou anexo técnico;
- o instrumento atribuído ao MangaLivre contém campos de local/data e assinaturas em branco,
  condições financeiras ainda destinadas à formalização e cláusula que condiciona a eficácia à
  legitimidade do licenciante, delimitação dos direitos e manifestação válida das partes;
- os PDFs não contêm campos de assinatura digital ou assinatura criptográfica incorporada;
- capturas de mensageria, isoladamente, não autenticam a identidade/poderes de representação do
  contato nem substituem os requisitos que os próprios instrumentos reservam à formalização;
- uma das capturas está explicitamente marcada como conversa simulada.

Posteriormente, o responsável declarou, sob responsabilidade própria, que os instrumentos
definitivos foram celebrados, estão vigentes, abrangem o uso descrito e permanecem confidenciais por
exigência das licenciantes. O teor operacional não confidencial foi registrado em
`docs/licensing-operator-attestation-2026-11-25.md`. Essa declaração permite abrir tecnicamente um
piloto isolado quando todos os opt-ins forem informados; não comprova de forma independente os
contratos e não libera produção, coleta massiva ou publicação automática.

Não foi criado baseline Flyway, não houve deploy, não houve corte, HiAnime não foi ativado e a produção V44 permaneceu intacta.

## Continuação em 26/11/2026

A evidência visual adicional e a declaração operacional permitiram concluir a ingestão e a
agregação isoladas. Os resultados, contagens, idempotência e bloqueios de corte estão registrados em
`docs/homologacao-catalogo-v2-anilist-sushi-2026-11-26.md`.
