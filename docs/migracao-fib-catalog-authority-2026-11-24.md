# Migração do FIB para a autoridade central — 24/11/2026

## Resultado

O FIB foi migrado no código para `CatalogAuthorityService`, sem implantação e sem execução no
banco real. O ambiente real permanece com `FIBANIME_IMPORT_ENABLED=false`.

## Escritas removidas do importador

- criação e atualização direta de `work`;
- criação e atualização direta de `season`;
- criação e atualização direta de `episode`;
- criação de `external_identifier` e aliases;
- alteração de título, capa, contagens, status, visibilidade, faixas e numeração editorial;
- criação/alteração direta de `media_provider`;
- alteração direta de disponibilidade de episódio e obra;
- exclusão de episódios, temporadas, identificadores e fontes;
- quarentena e reparo destrutivo executados automaticamente;
- execução como `ApplicationRunner` durante o boot.

O job agora só é iniciado explicitamente pelo endpoint administrativo e continua bloqueado pela
flag operacional. Obras sem identidade `FIBANIME` confirmada são registradas como `REVIEW`.

## Autoridade aplicada

- resolução da obra: `resolveConfirmedProviderWork`;
- resolução/criação numérica do episódio: `resolveOrCreateProviderEpisode`;
- upsert de fonte própria: `upsertOwnedEpisodeSource`;
- desativação limitada ao próprio `media_provider`: `disableOwnedEpisodeSourcesExcept`;
- disponibilidade derivada centralmente: `recalculateEpisodeAvailability` e
  `refreshWorkAvailability`.

Para o ator FIB, episódios existentes nunca recebem complementos de título, duração, thumbnail ou
página de origem. Um episódio novo só pode ser criado dentro de uma temporada editorial existente;
o título inicial genérico é produzido pelo serviço central, não pelo snapshot.

## One Piece e nomes físicos divergentes

O snapshot liga explicitamente:

- episódio canônico 1098 à URL cujo arquivo contém `1088.mp4`;
- episódio canônico 1181 à URL cujo arquivo contém `1159v2.mp4`.

O nome físico é tratado como detalhe opaco da URL. Ele não é analisado nem usado para renumerar,
mover ou criar episódios. O teste de regressão manteve One Piece com 11 temporadas, 1.202 episódios,
títulos editoriais intactos e fontes Sushi preservadas após duas importações FIB consecutivas.

## Validações

- duas importações consecutivas não duplicam episódios nem fontes;
- importações concorrentes são serializadas pela identidade canônica;
- fonte de outro provedor não pode ser sobrescrita;
- identidade ausente ou ambígua vai para revisão;
- nenhum SQL estrutural ou destrutivo permanece no job FIB;
- nenhuma execução FIB ocorre no boot;
- suíte completa e regressão FIB adicional: 143 testes, 0 falhas, 0 erros e 1 teste ignorado.

## Rollback

Não existe migração de banco nesta etapa e nada foi implantado. O rollback do código consiste em
reverter os arquivos do importador/controlador e os métodos FIB adicionados à autoridade central.
Não há rollback de dados porque o banco real não foi alterado.

## Plano de habilitação segura (não executado)

1. manter o FIB desligado no ambiente real;
2. executar o inventário completo em homologação restaurada de backup recente;
3. revisar todos os itens `REVIEW`/`REJECTED` e comparar contagens por obra/provedor;
4. repetir a execução em homologação e exigir delta estrutural zero;
5. abrir janela própria, gerar backup final e habilitar apenas o FIB;
6. executar uma importação administrativa, validar One Piece e amostra ampliada;
7. executar uma segunda importação e exigir idempotência;
8. desligar a flag imediatamente se houver alteração estrutural, perda de fonte alheia ou conflito.

HiAnime contínuo, Hunter × Hunter, fusões e novas mudanças de catálogo ficaram fora desta etapa.
