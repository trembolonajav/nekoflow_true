# Runbook de corte controlado — NekoFlow V2

> Adendo operacional de 28/11/2026: a topologia lado a lado, os comandos exatos, os
> validadores e os bloqueios atuais estão em
> `docs/preparacao-janela-v2-rc1-2026-11-28.md` e `deploy/v2/`.

Este documento prepara a implantação; ele não autoriza nem executa o deploy. A janela
deve receber autorização específica e nomear operador, horário, backups, artefatos e
critério de abortar.

## 1. Pré-condições obrigatórias

1. Consolidar a árvore atual em commit e tag imutáveis; reconstruir backend e frontend
   a partir do checkout limpo e conferir SHA-256.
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

1. Ativar manutenção e recusar novas mutações de login, biblioteca, favoritos,
   progresso, solicitações e administração.
2. Desligar backend, workers e agendamentos; confirmar zero sessão de escrita ativa.
3. Registrar Flyway, contagens de usuários e tabelas pessoais e o instante de corte.
4. Gerar dump lógico completo com formato custom e checksum; copiar também configurações
   e inventário dos volumes.
5. Restaurar o dump em banco temporário isolado e conferir Flyway, usuários, biblioteca,
   favoritos, progresso, notificações e contagens do catálogo. Sem restauração testada,
   abortar.
6. Marcar imagens V44 com tags imutáveis adicionais; não sobrescrever tags existentes.

## 4. Preparação e restauração da V2

1. Criar banco/volume novo; nunca restaurar sobre o volume V44.
2. Restaurar o dump homologado V2 e validar seu SHA-256.
3. Conferir: 2.387 obras, 1.625 temporadas, 2.296 episódios, 2.691 fontes Sushi, 762
   edições, 61.960 capítulos, 62.245 fontes MangaLivre, 4.350 identificadores e 862
   obras publicadas.
4. Conferir Flyway V44, zero órfãos, zero duplicatas canônicas e zero violações da
   política de publicação.
5. Restaurar usuários por ID exato. Aplicar apenas mapas pessoais `MAPPED` produzidos
   por identificador confirmado, URL exata ou posição canônica única. Nunca casar título.
6. Restaurar inicialmente 779 linhas classificadas como seguras e manter 540 arquivadas:
   172 sem vínculo canônico seguro e 368 notificações com destino inválido, antigo ou
   apontando para obra `DRAFT`. Linhas ligadas a obra `DRAFT` devem permanecer armazenadas
   sem serem exibidas como conteúdo público até decisão editorial.
7. Recontar por usuário e por tabela antes de liberar tráfego.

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
- Vídeo: acesso assinado, reprodução real, áudio `ja`/legenda `pt-BR` quando comprovados,
  dublagem `pt-BR` quando existente e nenhuma opção inventada.
- Mangá: ficha, edição, capítulo, manifesto, páginas em host permitido e progresso.
- Biblioteca, favoritos, continuar assistindo/lendo e histórico em amostra dos três
  usuários preservados.
- Admin: integração, quarentenas, auditoria e endpoints não autorizados retornando 401/403.

## 7. Go/no-go

Concluir a troca somente se todos forem verdadeiros:

- backups V44 e V2 restauráveis e checksums conferidos;
- hashes de artefato iguais ao manifesto da tag limpa;
- duas subidas sem mutação inesperada;
- contagens e política de publicação exatas;
- somente fontes Sushi/MangaLivre entregues;
- login, home, busca, anime, vídeo, mangá e estado pessoal aprovados;
- nenhum erro repetitivo, corrupção, job inesperado ou health crítico;
- plano de rollback ainda executável.

Abortar imediatamente em divergência de usuários, escrita de provedor removido,
duplicata/órfão, fonte não autorizada, erro de migração, falha de login generalizada,
health crítico persistente ou impossibilidade de restaurar o backup.

## 8. Troca e observação

1. Registrar o último marcador de dados pessoais da V44.
2. Trocar o proxy de forma atômica para frontend/backend V2.
3. Manter agendamentos desligados durante o primeiro período de observação.
4. Monitorar erros, latência, logins, criação de contas e mutações pessoais. Gerar um
   delta auditável de todo dado novo após o corte.
5. Somente após aprovação, habilitar jobs autorizados um a um: primeiro saúde; depois
   Sushi; AniList/MangaLivre apenas conforme operação licenciada. HiAnime continua off.

## 9. Rollback

1. Fechar a barreira de escrita V2 e registrar o instante de rollback.
2. Gerar dump/delta dos dados criados após o corte: usuários, sessões relevantes,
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
