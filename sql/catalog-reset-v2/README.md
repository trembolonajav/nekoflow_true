# Reset controlado do catálogo v2

Estes arquivos são deliberadamente externos ao diretório de migrações do Flyway. O reset é uma
operação destrutiva de homologação e **não pode** ser aplicado automaticamente sobre o banco V44.

Fluxo aprovado para as fases C e D:

1. restaurar o dump V44 em um banco novo cujo nome contenha `reset`, `homolog` ou `isolated`;
2. manter backend e agendamentos desligados;
3. executar `001_archive_and_reset_isolated_v44.sql`;
4. exportar e guardar o schema `catalog_reset_archive` junto do relatório da rodada;
5. executar `002_verify_clean_base.sql`;
6. iniciar duas vezes o backend candidato com todos os escritores de catálogo desativados;
7. só depois executar cargas explícitas AniList, Sushi Animes e MangaLivre.

Contas, hashes, papéis, identidades, perfil, preferências e auditoria de segurança não são
truncados. Biblioteca, progresso, atividade, pedidos e notificações ligados ao catálogo antigo são
arquivados como JSONB antes da limpeza. A reconciliação desse estado com novas identidades AniList
é uma etapa futura e não deve ser automática.

Estratégia Flyway: manter V1–V44 como histórico verificável nesta homologação. Não criar uma V45
destrutiva. Depois que a base reconstruída passar pela fase D, pode-se produzir um baseline
consolidado para instalações novas e uma migração aditiva V45+ para governança, nunca para apagar
o banco ativo.
