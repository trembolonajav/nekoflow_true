# Fechamento técnico e prontidão — NekoFlow V2

Data: 27/11/2026. Nenhum deploy foi executado. Docker Desktop, produção V44, backups
históricos e contêineres existentes não foram alterados.

## Conclusão

O candidato passou na homologação funcional e nas suítes disponíveis, mas ainda não é
uma release final pronta para apertar o botão de corte. Faltam dois gates: consolidar as
115 entradas atuais do `git status` (48 modificadas, 30 removidas e 37 não rastreadas)
em commit/tag revisados e aprovar uma janela que
resolva a política `restart: unless-stopped` dos contêineres V44. Depois desses gates,
o candidato está apto à janela controlada descrita no runbook.

## Código e artefatos

- Branch: `feat/fichas-design-dinamicas`.
- Commit-base: `f36a5d53db35a5a54fd9fa7164b51342a0953f6b`.
- Diferença rastreada: 78 arquivos, 687 inserções e 5.561 remoções, além de arquivos
  novos ainda não versionados.
- Scan de código ativo: nenhuma dependência de FIB, WeebCentral, TiaManhwa,
  ManhwaBuddy, Comix ou adaptador genérico removido.
- HiAnime preservado atrás de quarentena obrigatória e desativado.
- RC identificável e hashes registrados no `MANIFEST.md`; nenhuma tag/imagem V44 foi
  substituída.

## Catálogo e publicação

| Item | Resultado |
| --- | ---: |
| Obras | 2.387 |
| Temporadas | 1.625 |
| Episódios | 2.296 |
| Fontes Sushi | 2.691 |
| Edições | 762 |
| Capítulos | 61.960 |
| Fontes MangaLivre | 62.245 |
| Identificadores externos | 4.350 |
| Anime publicado | 110 |
| Leitura publicada | 752 |

Animação restante em `DRAFT`: 1.515; leitura restante em `DRAFT`: 10. Fontes observadas
no banco são exclusivamente Sushi Animes e Manga Livre. Smoke isolado confirmou home,
busca, ficha de anime, playback, ficha de leitura e manifesto do leitor; obra `DRAFT`
retornou 404. O health geral isolado ficou `DOWN` apenas porque o host de teste `mailpit`
não existia; banco e aplicação estavam operacionais. SMTP deve ser validado na janela.

## Reconciliação pessoal

As 1.319 linhas permanecem arquivadas; esta rodada não restaurou dados pessoais.

- Mapas: 16 de 34 obras, 7 de 8 episódios e 3 de 3 capítulos possuem vínculo forte;
  zero conflito.
- Aplicação conservadora por linha: 779 podem ser religadas com segurança e 540 devem
  permanecer arquivadas.
- Das 540, 172 dependem de referência canônica ainda não resolvida e 368 são notificações
  com rota inválida/antiga ou obra `DRAFT`.
- Favoritos: 3 mapeados para `DRAFT`, 3 não resolvidos.
- Biblioteca: 7 mapeados publicados, 6 `DRAFT`, 14 não resolvidos.
- Progresso: 1 mapeado publicado, 6 `DRAFT`, 137 não resolvidos.
- Follows: 1 publicado, 6 `DRAFT`, 9 não resolvidos.

Risco: vínculos tecnicamente corretos para obra `DRAFT` não devem reaparecer como item
público. Eles podem ser preservados em armazenamento, mas precisam de comportamento de
UI explícito. Nenhuma associação foi ou deve ser feita somente por título.

## Matriz de validação

| Validação | Estado | Evidência/pendência |
| --- | --- | --- |
| Banco V2 restaurado e contagens | PASSOU | dump restaurado e contagens reproduzidas |
| Política de publicação | PASSOU | 110 anime, 752 leitura, zero violação |
| Fontes autorizadas | PASSOU | somente Sushi/MangaLivre no banco e filtros de serviço |
| HiAnime desativado | PASSOU | quarentena falsa e beans condicionais ausentes |
| Provedores removidos sem dependência ativa | PASSOU | scan Java/frontend/Compose/env sem referência ativa |
| Idiomas JA/PT-BR e UI multilíngue oculta | PASSOU | preferências limitadas; normalização preservada |
| Seis classes Testcontainers sem Docker | PASSOU | seis classes em seis bancos PostgreSQL descartáveis |
| Suíte completa backend | PASSOU | 136 testes, 0 falhas, 0 erros, 4 live opt-in ignorados |
| Suíte frontend | PASSOU | 45/45 |
| Build backend/frontend | PASSOU | Maven e Vite; aviso de chunk não bloqueante |
| Smoke home/busca/anime/vídeo/mangá | PASSOU | backend isolado e banco homologado |
| Login operacional com credenciais reais | NÃO EXECUTADO | exige janela e credencial de teste controlada |
| SMTP/health completo de produção | NÃO EXECUTADO | Mailpit ausente no ambiente isolado |
| Imagens Docker finais | NÃO EXECUTADO | Docker proibido; RC é JAR/ZIP |
| Política restart dos contêineres V44 | NÃO EXECUTADO | requer autorização específica e daemon controlado |
| Deploy/corte/rollback real | NÃO EXECUTADO | fora do escopo e expressamente proibido |
| Reprodutibilidade por commit/tag limpa | FALHOU | árvore ainda não commitada; gate antes da janela |

## Alteração feita durante o fechamento

As seis classes de integração agora aceitam `nekoflow.test.jdbc-url`, usuário e senha
para usar PostgreSQL externo isolado; sem essas propriedades, continuam usando
Testcontainers no CI. Um fixture antigo de publicação foi atualizado para incluir
identidade e fonte MangaLivre autorizadas. A regra de produção não foi relaxada.

## Decisão recomendada

**Pronto tecnicamente para solicitar a janela de implantação, condicionado aos dois
gates acima; não pronto para deploy imediato.** Na janela, iniciar com agendamentos e
seeders desligados, restaurar em banco novo, reconciliar somente as 779 linhas seguras,
executar os smokes pendentes e só então trocar o proxy. O procedimento exato está em
`docs/runbook-corte-nekoflow-v2-2026-11-27.md`.
