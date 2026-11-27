# Validação da V44 e migração exclusiva do Sushi Animes

Data: 24/11/2026

> Atualização: a V44 foi implantada no banco real em 24/11/2026. O estado operacional pós-deploy está documentado em `deploy-v44-executado-2026-11-24.md`.

## Escopo cumprido

Esta entrega valida a migração V44 em homologação e migra exclusivamente o `SushiAnimesArchiveSyncService` para a camada de autoridade. Não corrige Hunter × Hunter, não migra FIB ou HiAnime, não executa fusões e não expande o catálogo.

O resultado não representa proteção global do catálogo. FIB, HiAnime contínuo e outros escritores ainda precisam de migrações próprias.

## Baseline e homologação

Antes de qualquer escrita foi coletado o baseline somente leitura do banco real:

- Flyway em V43;
- 101.996 obras;
- 2.246 temporadas;
- 24.618 episódios;
- 45.388 fontes;
- 0 conflitos em `episode_canonical_conflict`;
- `catalog_field_lock` ainda inexistente.

Foi criado um dump temporário e restaurado em `nekoflow_v44_homolog`. A V44 foi aplicada primeiro de forma isolada e depois pelo boot real do Flyway. O Flyway validou 45 migrações, avançou de V43 para V44 e a alteração isolada preservou todas as contagens. A tabela de locks foi criada vazia e a configuração operacional do HiAnime ficou disponível sem executar o snapshot estrutural.

O banco real não recebeu a V44 e permaneceu em V43 durante toda a validação.

## Dry-run do Sushi

O inventário operacional encontrado antes da troca continha:

- 529 obras distintas já relacionadas ao Sushi;
- 1.262 identificadores Sushi confirmados;
- 20.626 fontes Sushi;
- 641 obras processadas no último ciclo, sem rejeições.

O pareamento lógico em modo leitura encontrou 641 de 641 chaves do ciclo por identificador externo confirmado no namespace `SUSHI_ANIMES`. Nenhuma dessas chaves exigiria aproximação por título ou slug. Casos não confirmados passam a ir para revisão, sem criação de obra.

## Alterações de autoridade do Sushi

O Sushi agora:

- resolve obras somente por `external_identifier` confirmado e no namespace correto;
- nunca cria obra ou temporada;
- nunca altera título principal, capa, sinopse, ano, formato, status, visibilidade ou contagem oficial da obra;
- resolve episódios pela identidade canônica e pelas faixas editoriais existentes;
- cria episódio apenas dentro de temporada editorial existente e com disponibilidade inicial indisponível;
- adiciona título do provedor como alias, sem substituir o título editorial;
- grava ou desabilita somente fontes pertencentes ao próprio Sushi;
- recalcula disponibilidade pela camada central;
- envia ausência ou ambiguidade para `REVIEW`, com auditoria;
- usa trava transacional para que duas execuções não criem o mesmo episódio canônico.

### SQL estrutural eliminado do serviço Sushi

Foram removidos do `SushiAnimesArchiveSyncService` os `INSERT`, `UPDATE`, `DELETE` e `UPSERT` diretos sobre:

- `work`;
- `season`;
- `episode`;
- `episode_source`.

Uma checagem arquitetural automatizada impede a reintrodução desses SQLs na classe.

### SQL que permanece no serviço Sushi

Permanecem somente:

- controle operacional de `catalog_import_run`;
- itens e resultados em `catalog_import_item`;
- evento final em `catalog_audit_event`;
- consultas de inventário, identidade confirmada e seleção de candidatos.

As mutações autorizadas de episódio, alias, fonte e disponibilidade estão concentradas no `CatalogAuthorityService`.

## Casos de regressão

- One Piece permaneceu no banco real com 11 temporadas publicadas, 1.202 episódios e 1.202 números absolutos distintos, sem conflito canônico.
- Duas sincronizações consecutivas preservam a quantidade de episódios.
- Faixas editoriais vencem o número de temporada informado pelo provedor.
- Uma obra sem identidade Sushi confirmada vai para revisão e não é criada.
- Fontes FIB e HiAnime de um episódio permanecem intactas durante a sincronização Sushi.
- Tentativa de um provedor sobrescrever a fonte de outro é bloqueada, auditada e não deixa efeito parcial.
- Duas requisições concorrentes para o mesmo episódio resultam em uma única identidade canônica.
- Os endpoints de locks respeitam autenticação, perfil e CSRF.

## Achado fora do escopo

No boot completo da cópia de homologação surgiram 11 obras de leitura. A V44 isolada não alterou nenhuma contagem. A origem foi `ReadingProviderArchiveSyncService.resumeInterruptedImports()`, que retoma imports interrompidos em `ApplicationReadyEvent` mesmo com agendamentos e snapshots desligados.

Esse comportamento não pertence à migração do Sushi e não foi alterado nesta entrega, mas precisa de correção antes de usar um boot completo como dry-run estritamente imutável.

## Backup e rollback recomendado para produção

1. Interromper escritores agendados antes do rollout.
2. Gerar e validar um backup durável fora do container.
3. Registrar baseline de Flyway e contagens.
4. Aplicar a V44 pelo Flyway e validar tabela, permissões, configuração dos provedores e contagens.
5. Subir o backend com snapshots FIB/HiAnime desativados.
6. Executar o Sushi primeiro em dry-run/observação e comparar totais, revisão e auditoria.

Se o rollout falhar antes de receber escrita legítima, restaurar o backup pré-V44 é o rollback integral. Depois de escrita legítima, não se deve editar uma migração Flyway aplicada nem restaurar cegamente o banco: deve-se desativar o job Sushi, preservar auditoria e aplicar uma migração compensatória revisada.

## Resultado final da validação

- `mvn -q test`: código 0;
- 137 testes executados, 0 falhas, 0 erros e 1 ignorado;
- teste específico de episódios canônicos: código 0;
- checagem estática do Sushi: nenhum SQL estrutural direto encontrado;
- `git diff --check`: sem erro de whitespace (somente avisos de normalização LF/CRLF em dois arquivos já modificados);
- banco real reconferido ao final: V43, 101.996 obras, 2.246 temporadas, 24.621 episódios e 45.391 fontes;
- a diferença de 3 episódios e 3 fontes em relação ao baseline ocorreu enquanto a instância antiga continuava ativa: o log registra uma sincronização Sushi já implantada, de 641 obras, concluída entre 19:54 e 19:58 no horário de São Paulo. O código desta entrega não foi implantado nem executado no banco real;
- One Piece canônico reconferido com 11 temporadas publicadas, 1.202 episódios e 1.202 números absolutos distintos.

O banco temporário `nekoflow_v44_homolog`, o dump temporário e a cópia temporária da V44 foram removidos depois da validação. Essa remoção afeta somente artefatos descartáveis de homologação; o banco real permaneceu intocado.
