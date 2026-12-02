# Publicação e proteção da NekoFlow V2 RC2 — 02/12/2026

## Resultado

A RC2 foi publicada no repositório `trembolonajav/nekoflow_true` e sua tag foi
protegida. Nenhum force-push foi usado, a branch principal não foi alterada, a RC1
permaneceu intacta e nenhum corte público foi executado.

## Referências publicadas

- branch: `codex/v2-rc2-media-reader`;
- commit da release: `9664049a83148592c371ee20d8195522971d7ef9`;
- tag anotada: `v2.0.0-rc2`;
- objeto Git da tag: `fc75990b8894a59e662df7c6d59cce3a4d070145`;
- commit apontado pela tag: `9664049a83148592c371ee20d8195522971d7ef9`;
- RC1 preservada no commit `5fa4831c7dd0740619703b221d1f589ad5cb9def`.

As referências foram conferidas com `git ls-remote` e com a API do GitHub. A branch e
a tag não existiam no remoto antes da publicação.

## Proteção da tag

- ruleset: `Protect NekoFlow V2 RC2`;
- ID: `28574829`;
- alvo: `tag`;
- aplicação: `active`;
- referência incluída: `refs/tags/v2.0.0-rc2`;
- regras: impedir atualização e exclusão;
- bypass: nenhum (`current_user_can_bypass=never`).

O ruleset da RC1, ID `28297568`, não foi modificado e continua ativo exclusivamente
para `refs/tags/v2.0.0-rc1`.

## Integridade dos artefatos

| Artefato | Tamanho | SHA-256 / ID |
|---|---:|---|
| `nekoflow-backend-v2.0.0-rc2-9664049.jar` | 75.737.247 bytes | `A50BFC063D06C3474874D4CA878718BA232244F03019115BC0E30A9A8095AF81` |
| `nekoflow-frontend-v2.0.0-rc2-9664049.zip` | 5.393.138 bytes | `748AB56ABB2C927BD2081CBEB57E2912AB0D2A7FF5235F203AB3F52B9E737866` |
| `MANIFEST.txt` | — | `002E533A9EFAB2FFCF7BC4BAC42E9A1A7FF7A362DE6BBFB29226DFB0098F4750` |
| imagem backend | — | `sha256:a583b2d868d03c0e8a2db453e4815120e0ee0830645e236a5e7c01ea14e3ac5f` |
| imagem frontend | — | `sha256:803713090fc9d73c7e44e51c28868013dcd2a2915c7991aa90b505b7a701586c` |

Os hashes e IDs conferem com o manifesto homologado da RC2.

## Auditoria de publicação

- árvore limpa antes do push;
- 57 arquivos alterados entre RC1 e RC2 foram revisados;
- nenhuma ocorrência de senha, token ou credencial real foi encontrada;
- nenhum `.env` real, dump, backup, contrato confidencial, log sensível ou dado pessoal
  foi incluído;
- `deploy/v2/.env.v2-rc1.example` é apenas um modelo com placeholders;
- inventário de padrões sensíveis: zero achado;
- HiAnime permanece preservado e desativado; provedores removidos não foram reativados.

## Estado operacional

A tag protegida permanece fixada no commit funcional homologado. A atualização posterior
deste relatório e do runbook é documentação operacional e não move a tag nem altera os
artefatos da release. A V44 e seu banco não foram modificados nesta atividade; proxy e
tráfego público também não foram alterados.

O runbook definitivo está em `docs/runbook-corte-nekoflow-v2-2026-11-27.md`. A RC2 está
publicada, protegida e apta a solicitar uma janela de implantação, condicionada à nova
contenção da V44, backup restaurado, recálculo pessoal e critérios GO/NO-GO do runbook.
