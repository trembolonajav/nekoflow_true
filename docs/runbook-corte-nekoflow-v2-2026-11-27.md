# Runbook de corte controlado — NekoFlow V2

> Revisão operacional de 02/12/2026: este runbook usa a RC2 protegida, incorpora a
> homologação privada e substitui os números preliminares de reconciliação. A topologia,
> os validadores e os comandos auxiliares permanecem em
> `docs/preparacao-janela-v2-rc1-2026-11-28.md`,
> `docs/primeira-subida-privada-v2-2026-11-30.md` e `deploy/v2/`.

Este documento prepara a implantação; ele não autoriza nem executa o deploy. A janela
deve receber autorização específica e nomear operador, horário, backups, artefatos e
critério de abortar.

## 1. Pré-condições obrigatórias

1. Usar exclusivamente a tag protegida `v2.0.0-rc2`, commit
   `9664049a83148592c371ee20d8195522971d7ef9`. Conferir antes da janela:
   JAR `A50BFC063D06C3474874D4CA878718BA232244F03019115BC0E30A9A8095AF81`,
   frontend ZIP `748AB56ABB2C927BD2081CBEB57E2912AB0D2A7FF5235F203AB3F52B9E737866`,
   imagem backend `sha256:a583b2d868d03c0e8a2db453e4815120e0ee0830645e236a5e7c01ea14e3ac5f`
   e imagem frontend
   `sha256:803713090fc9d73c7e44e51c28868013dcd2a2915c7991aa90b505b7a701586c`.
2. Preservar os artefatos V44, arquivos Compose, `.env`/segredos, IDs dos contêineres,
   volumes e saída de `docker inspect` antes de qualquer substituição.
3. Confirmar espaço para três cópias: backup V44 final, dump V2 validado e backup dos
   dados novos gerados durante a janela.
4. Definir uma barreira de escrita no proxy/aplicação e comunicar manutenção. Não basta
   retirar tráfego: jobs antigos também são escritores.
5. Preparar credenciais distintas para banco V2 e para a V44 preservada.
6. Manter `NEKOFLOW_SCHEDULING_ENABLED=false`,
   `CATALOG_STARTUP_WRITES_ENABLED=false`, `ANILIST_SYNC_ON_BOOT=false` e HiAnime sem
   liberação de quarentena.

## 2. Docker e política de restart

Os contêineres V44 existentes usam `restart: unless-stopped`. Com o daemon desligado,
não existe comando Docker suportado que altere essa política. Portanto, não iniciar o
Docker Desktop apenas para mudar a configuração: há uma janela de auto-start.

Caminho recomendado: implantar o candidato em daemon/contexto independente, com
`data-root`, rede, nomes de projeto, volumes e portas próprios. Isso permite restaurar e
validar a V2 sem acordar a instalação V44. A antiga instalação permanece intacta para
rollback.

Se a mesma instância do Docker Desktop tiver de ser reutilizada, a janela precisa de
autorização explícita para uma inicialização contida. Antes dela, bloquear tráfego
externo e bloquear a credencial de escrita usada pelo backend V44 em um PostgreSQL
externo. Se o PostgreSQL V44 estiver no mesmo daemon, não existe barreira prévia perfeita;
o risco deve ser aceito formalmente ou o corte deve migrar para o caminho independente.
Assim que o daemon estiver disponível, executar, nesta ordem, nos IDs exatos previamente
inventariados: `docker update --restart=no`, `docker stop`, `docker inspect` e só então
continuar. Alterar apenas o YAML não modifica contêiner já criado.

## 3. Congelamento e backup final da V44

1. Inventariar novamente todos os contêineres V44, imagens, redes, volumes, conexões ao
   PostgreSQL e políticas de restart. Aplicar `restart=no` nos contêineres existentes;
   não confiar somente no Compose.
2. Ativar manutenção e recusar novas mutações de login, biblioteca, favoritos,
   progresso, solicitações e administração.
3. Desabilitar agendamentos, seeders e importadores e parar backend, frontend, Tia,
   Comix, Mailpit e qualquer serviço adicional que possa escrever. Manter apenas o
   PostgreSQL necessário ao backup e confirmar, por conexões e processos, zero escritor
   de aplicação ativo.
4. Registrar Flyway, contagens de usuários e tabelas pessoais e o instante de corte.
5. Gerar um novo dump lógico completo, em formato custom e nome timestampado; registrar
   caminho, tamanho e SHA-256. Copiar também configurações e inventário dos volumes.
6. Restaurar o dump com `pg_restore --no-owner --exit-on-error` em banco temporário
   isolado e conferir Flyway, usuários, biblioteca,
   favoritos, progresso, notificações e contagens do catálogo. Sem restauração testada,
   abortar.
7. Marcar imagens V44 com tags imutáveis adicionais; não sobrescrever tags existentes.

## 4. Preparação e restauração da V2

1. Criar banco/volume novo; nunca restaurar sobre o volume V44.
2. Restaurar o dump homologado V2 e validar seu SHA-256.
3. Conferir: 2.387 obras, 1.625 temporadas, 2.296 episódios, 2.691 fontes Sushi, 762
   edições, 61.960 capítulos, 62.245 fontes MangaLivre, 4.350 identificadores e 862
   obras publicadas.
4. Conferir Flyway V44, zero órfãos, zero duplicatas canônicas e zero violações da
   política de publicação.
5. Restaurar usuários por ID exato. Aplicar apenas mapas pessoais produzidos por
   identidade forte: ID preservado, identificador canônico confirmado ou `SOURCE_URL`
   exata e única. Nunca casar por título, posição aproximada ou semelhança textual.
6. Restaurar o backup V44 final somente como fonte isolada de reconciliação e recalcular
   todo o delta pessoal após a última sincronização V44. O resultado homologado de
   1.489 linhas (`RESTORE=925`, `ARCHIVE=564`) é uma linha de base, não uma contagem a
   ser presumida na janela. As duas referências novas de episódio só podem ser mantidas
   se a correspondência exata e única por `SOURCE_URL` continuar comprovada.
7. Executar `tools/reconcile_personal_state_v2.py` primeiro em dry-run, preservar o JSON
   de decisões e revisar todos os motivos. Permanecem arquivados registros de obra não
   publicada, obra não resolvida, episódio não resolvido, rota de notificação insegura e
   qualquer novo caso sem evidência forte. Conteúdo `DRAFT` nunca fica visível por causa
   de dado pessoal restaurado.
8. Aplicar a reconciliação uma vez, recontar por usuário e por tabela e repeti-la sem
   restaurar novamente o banco. A segunda aplicação deve produzir zero inserção, zero
   atualização e zero duplicação de evento histórico; caso contrário, abortar.

## 5. Subida controlada

1. Subir somente banco V2 e backend candidato em rede privada, sem frontend público.
2. Confirmar nos logs: V44, seeders inativos, agendamentos inativos, AniList no boot
   inativo, HiAnime ausente e nenhuma importação automática.
3. Usar SMTP válido de homologação ou ajustar apenas a sonda isolada; o health geral não
   pode ficar `DOWN` por `mailpit` inexistente na produção.
4. Executar duas inicializações e comparar todas as contagens; qualquer mutação não
   prevista aborta.
5. Subir frontend candidato em nome/tag novos, ainda sem trocar o proxy.
6. Validar registro de provedores: AniList, Sushi e MangaLivre ativos; HiAnime desativado;
   nenhum provedor removido.

## 6. Smoke tests antes do tráfego

- Login, logout, sessão e CSRF com usuário de teste; confirmar que contas preservadas
  continuam autenticáveis.
- Home: hero, temporada e recentes, sem obra `DRAFT`.
- Busca: anime e leitura, resolução para ID/slug canônico e 404 para rascunho.
- Anime: ficha, temporadas, episódios e fonte apenas Sushi.
- Vídeo: acesso assinado e reprodução real de uma fonte Sushi HLS e uma MP4, incluindo
  manifesto, segmentos/range e retomada. Confirmar áudio `ja`/legenda `pt-BR` quando
  comprovados, dublagem `pt-BR` quando existente e nenhuma opção inventada.
- Mangá: ficha, edição, capítulo, manifesto, páginas em host permitido e progresso.
- Biblioteca, favoritos, continuar assistindo/lendo e histórico em amostra dos três
  usuários preservados.
- Admin: integração, quarentenas, auditoria e endpoints não autorizados retornando 401/403.
- Permissões: usuário comum não acessa administração nem fontes brutas; administrador
  mantém somente as ações autorizadas.
- Acesso externo antes do corte: validar configuração do proxy, upstreams, DNS, TLS,
  cabeçalhos `X-Forwarded-*`, cookies `Secure`/`SameSite`, CORS/CSRF e limites de upload
  usando rota de teste ou resolução local. Não alterar o proxy público nesse teste.

## 7. Go/no-go

Concluir a troca somente se todos forem verdadeiros:

- backups V44 e V2 restauráveis e checksums conferidos;
- hashes de artefato iguais ao manifesto da tag limpa;
- duas subidas sem mutação inesperada;
- contagens e política de publicação exatas;
- somente fontes Sushi/MangaLivre entregues;
- login, home, busca, anime, vídeo, mangá e estado pessoal aprovados;
- HLS e MP4 Sushi, leitor MangaLivre, permissões e caminho externo/proxy aprovados;
- reconciliação recalculada, aplicada e repetida com zero mutação na segunda execução;
- nenhum erro repetitivo, corrupção, job inesperado ou health crítico;
- plano de rollback ainda executável.

Abortar imediatamente em divergência de usuários, reconciliação não idempotente,
escrita de provedor removido,
duplicata/órfão, fonte não autorizada, erro de migração, falha de login generalizada,
falha real de HLS/MP4/leitor, erro de TLS/proxy, health crítico persistente ou
impossibilidade de restaurar o backup.

## 8. Troca e observação

1. Registrar o último marcador de dados pessoais da V44.
2. Validar novamente os upstreams privados e trocar o proxy de forma atômica para
   frontend/backend V2, preservando a configuração anterior pronta para retorno.
3. Manter agendamentos desligados durante o primeiro período de observação.
4. Monitorar erros, latência, logins, criação de contas e mutações pessoais. Gerar um
   delta auditável de todo dado novo após o corte.
5. Somente após aprovação, habilitar jobs autorizados um a um: primeiro saúde; depois
   Sushi; AniList/MangaLivre apenas conforme operação licenciada. HiAnime continua off.

## 9. Rollback

1. Fechar a barreira de escrita V2 e registrar o instante de rollback.
2. Gerar dump e delta auditável dos dados criados após o corte: usuários, sessões relevantes,
   favoritos, biblioteca, progresso, histórico, notificações, solicitações e auditoria.
3. Não restaurar esse delta cegamente na V44. Reconciliar por usuário e IDs compatíveis;
   arquivar qualquer referência a catálogo que não exista na V44.
4. Parar V2 sem apagar banco, volumes ou logs.
5. Restaurar configuração, imagens e banco V44 preservados; confirmar política de restart
   desejada antes de subir os serviços antigos.
6. Executar smoke de login e dados pessoais na V44, reabrir tráfego e manter V2 íntegra
   para análise.

Dados novos após o corte nunca podem ser descartados para acelerar o rollback. Se não
for possível conciliá-los com segurança, permanecer em manutenção até exportá-los e
validá-los.
