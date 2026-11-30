# Primeira subida privada do NekoFlow V2 RC1 — 30/11/2026

## Decisão

**NO-GO para o corte público.**

A instalação privada foi concluída no Docker Engine dedicado da distribuição WSL `NekoFlowV2` e permanece acessível apenas em loopback. O isolamento, a restauração do catálogo, a reconciliação pessoal, a autenticação, o SMTP de teste, a busca e as APIs de mídia foram validados. Entretanto, dois defeitos funcionais da RC1 impedem a troca pública:

1. o player não reproduz a fonte Sushi HLS escolhida para áudio japonês;
2. uma rota legada de capítulo abre o leitor demonstrativo em vez do manifesto MangaLivre canônico.

Nenhuma alteração funcional foi inserida na tag protegida `v2.0.0-rc1`. A correção deve sair em uma nova versão candidata.

## Escopo e isolamento

- Release funcional: `v2.0.0-rc1`.
- Commit da release: `5fa4831c7dd0740619703b221d1f589ad5cb9def`.
- Daemon dedicado: `unix:///run/nekoflow-v2/docker.sock`.
- Raiz de dados dedicada: `/var/lib/nekoflow-v2/docker`.
- Banco de destino: `nekoflow_v2_isolated`, em volume exclusivo.
- Frontend privado: `http://127.0.0.1:19080/`.
- Backend privado: `http://127.0.0.1:19090/`.
- PostgreSQL e Mailpit não possuem porta publicada no host.
- Todos os quatro contêineres usam `restart=no`.
- Não houve conexão, parada, reinício, restauração ou escrita no banco V44.
- Não houve mudança de proxy nem corte público.

Contêineres preservados ao final:

| Serviço | Imagem | Exposição |
| --- | --- | --- |
| Backend | `nekoflow-backend:v2.0.0-rc1-5fa4831` | `127.0.0.1:19090` |
| Frontend | `nekoflow-frontend:v2.0.0-rc1-5fa4831` | `127.0.0.1:19080` |
| PostgreSQL | `postgres@sha256:e80acae3f1109e8e4533618b594918936f2858c63afc7204c4773148a673add8` | somente rede interna |
| Mailpit | `axllent/mailpit@sha256:5040a9c533087d25dcb8f2ac748f45c9be5f7bc1d9fe5b860afb9597a2471d57` | somente rede interna |

## Artefatos e imagens

Os artefatos copiados para a distribuição isolada foram conferidos antes da construção:

| Artefato | SHA-256 |
| --- | --- |
| Backend JAR | `971F2FA5DA53EF599C3DE172C0D50642C80D8E3DDDA5C128E11F36F842AFAC90` |
| Frontend ZIP | `F425F25013E7BD659AE007DB37B99C22E55948DB4F62F7360B050D29C4134CE5` |
| Dump homologado V2 | `2AB84A9D3AFCAD8CE0A5443B43E5AE957E2430EB2A50B43BCE3EC3FB7BE9CC3A` |
| Dump final V44 usado apenas como fonte isolada | `7EC41B52FB2B29F89801F586E2B1C39C20DD77259C6E82C0F33D9E45BDC314AB` |

As imagens-base estão fixadas por digest linux/amd64 em `deploy/v2/image-digests-linux-amd64.json`. O PostgreSQL foi elevado operacionalmente para 17 porque o dump homologado usa formato custom 1.16, incompatível com o cliente do PostgreSQL 16.

## Restauração e catálogo

O dump V2 foi restaurado com `pg_restore --exit-on-error --no-owner`. A base V44 final foi restaurada separadamente, dentro do mesmo PostgreSQL isolado, apenas como fonte de reconciliação.

As verificações SQL finais passaram com estas contagens:

| Métrica | Valor |
| --- | ---: |
| Obras | 2.387 |
| Temporadas | 1.625 |
| Episódios | 2.296 |
| Edições | 762 |
| Capítulos | 61.960 |
| Identificadores externos | 4.350 |
| Fontes Sushi | 2.691 |
| Fontes MangaLivre | 62.245 |
| Animes publicados | 110 |
| Leituras publicadas | 752 |

O registro central de provedores ficou assim:

| Provedor | Ativo | Health ativo |
| --- | --- | --- |
| AniList | sim | sim |
| Sushi Animes | sim | sim |
| MangaLivre | sim | sim |
| HiAnime | não | não |

Não existem provedores de mídia ativos além de `SUSHI_ANIMES_CDN` e `MANGA_LIVRE_CDN`.

## Reconciliação pessoal

O reconciliador processou as 1.489 linhas do snapshot `v44-final-20261128-174623` sem correspondência aproximada por título:

- `RESTORE`: 925;
- `ARCHIVE`: 564;
- primeira aplicação: 925 inserções e 1 hash de senha atualizado;
- segunda aplicação: 0 inserções e 0 atualizações;
- resultado: idempotente.

Motivos de arquivamento:

| Motivo | Quantidade |
| --- | ---: |
| Obra não publicada | 391 |
| Obra não resolvida | 167 |
| Episódio não resolvido | 5 |
| Rota de notificação insegura | 1 |

As duas referências novas de episódio foram vinculadas por igualdade exata de `SOURCE_URL`, cada uma com candidato único. Nenhum vínculo foi criado apenas por título.

## Inicialização e testes operacionais

Duas inicializações seguras foram executadas. O Flyway validou 45 migrações e manteve o schema em V44, sem aplicar nova migração. O seeder de conteúdo executou sem criar registros. As verificações SQL foram repetidas depois da segunda inicialização.

| Validação | Resultado | Evidência resumida |
| --- | --- | --- |
| Isolamento do daemon, volumes e rede | PASSOU | socket e data-root próprios; nenhum recurso V44 visível |
| Backend health | PASSOU | `UP` em `127.0.0.1:19090` |
| Frontend/home | PASSOU | HTTP 200 e catálogo real renderizado |
| Busca | PASSOU | resposta real para `dragon` |
| Detalhe de anime | PASSOU | ficha e episódios canônicos acessíveis |
| API de playback | PASSOU | duas fontes Sushi retornadas e resolução por idioma correta |
| Proxy MP4 Sushi | PASSOU | HTTP 206, Range válido, H.264 High 720p + AAC-LC |
| Manifesto HLS Sushi | PASSOU PARCIAL | manifesto HTTP 200 obtido, mas segmentos não são atendidos pelo proxy |
| Player no navegador | **FALHOU** | hls.js encerra com “A conexão com a fonte caiu” |
| Detalhe de leitura | PASSOU | obra e capítulos reais acessíveis |
| Manifesto MangaLivre | PASSOU | 14 páginas no capítulo amostrado |
| Página MangaLivre real | PASSOU | HTTP 206, `image/webp`, Range de 1 KiB |
| Leitor no navegador | **FALHOU** | rota `obra/cap` cai na demonstração de Solo Leveling |
| Cadastro e verificação de e-mail | PASSOU | mensagem recebida pelo Mailpit e conta verificada |
| Login e sessão HTTP privada | PASSOU | cookie de sessão não-Secure apenas no ambiente local |
| Permissões | PASSOU | usuário comum recebeu 403 no endpoint administrativo |
| Histórico pessoal | PASSOU | endpoint protegido acessível após autenticação |
| SMTP real externo | NÃO EXECUTADO | a subida privada usa Mailpit interno, sem envio externo |
| Testes live de importação | NÃO EXECUTADO | importações e agendamentos permaneceram desligados por requisito |

### Testes automatizados

- Backend: 136 testes descobertos, 132 aprovados, 4 ignorados, 0 falhas e 0 erros.
- Os 4 ignorados são campanhas live de Sushi/MangaLivre que executariam sincronizações externas; não foram habilitadas nesta janela.
- Testcontainers usou explicitamente `unix:///run/nekoflow-v2/docker.sock` no daemon dedicado.
- Frontend: 45/45 testes aprovados.
- Build frontend de produção: aprovado; apenas o aviso não bloqueante de chunk principal acima de 500 KiB.
- Verificação SQL de catálogo e reconciliação: aprovada após a segunda inicialização.

## Bloqueadores confirmados

### 1. Player Sushi HLS

A fonte japonesa preferida resolve dinamicamente para HLS. O endpoint de stream devolve um manifesto válido, porém ele contém referências relativas como:

```text
#EXTINF:10.000,
seg-1-v1-a1.webp
```

O `SushiAnimesStreamController` transmite apenas a URL resolvida inicial. Ele não reescreve o manifesto e não possui rota para transmitir os segmentos relativos. O hls.js resolve `seg-1-v1-a1.webp` abaixo do endpoint local `/stream`, recebe falha de rede e mostra “Não foi possível carregar o vídeo”.

O MP4 dublado da mesma obra foi validado separadamente e funciona no nível HTTP/codec. Portanto, o problema não é o arquivo MP4 nem o Nginx: é o contrato incompleto do proxy HLS.

Correção necessária para a próxima RC: proxy seguro de segmentos/variantes do HLS ou reescrita do manifesto para URLs locais assinadas e allowlisted, com testes contra caminhos ofuscados `.webp`.

### 2. Rota legada do leitor

O leitor real exige `chapter` e `edition`. Entretanto, `getUnitUrl` ainda contém um fallback específico para a obra 105398 que gera `/leitor?obra=105398&cap=N`. Essa combinação seleciona deliberadamente `LegacyLeitor`, que é a demonstração de Solo Leveling.

Correção necessária para a próxima RC: eliminar o fallback legado da navegação pública e exigir IDs canônicos de capítulo/edição em todos os cards e links. Adicionar teste de integração de navegação da ficha até o manifesto real.

## Ajustes operacionais realizados

Os ajustes abaixo pertencem à instalação privada e não alteram o comportamento funcional congelado da RC1:

- correção do escopo dos `ARG` no Dockerfile do frontend;
- PostgreSQL 17 fixado por digest para compatibilidade com o dump;
- Mailpit interno fixado por digest;
- allowlist do novo host CDN observado do Sushi, mantendo os hosts anteriores;
- variável canônica de cookie seguro configurável, usada como `false` somente em loopback HTTP;
- scripts idempotentes de preparação, restauração, reconciliação, verificação e seleção de fixtures;
- verificador da release limitado aos diretórios funcionais versionados na tag, sem confundir ferramentas operacionais posteriores com deriva da RC1.

## Próxima ação

1. Manter esta instalação privada e seus logs para diagnóstico.
2. Criar uma nova branch/commit funcional a partir da RC1, sem mover a tag protegida.
3. Corrigir o proxy HLS e remover a navegação legada do leitor.
4. Gerar `v2.0.0-rc2` com novos hashes imutáveis.
5. Repetir player e leitor no navegador, as duas inicializações, os testes automatizados e a verificação SQL.
6. Somente com ambos os fluxos reais aprovados emitir GO para uma janela de corte público.

Até isso acontecer, a V2 privada pode ser usada para inspeção em loopback, mas **não deve substituir a V44**.
