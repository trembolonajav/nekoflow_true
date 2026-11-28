\set ON_ERROR_STOP on

BEGIN TRANSACTION ISOLATION LEVEL REPEATABLE READ READ ONLY;

DO $$
BEGIN
    IF (SELECT count(*) FROM catalog_reset_archive.personal_state) <> 1319 THEN
        RAISE EXCEPTION 'Arquivo pessoal divergente de 1.319 linhas';
    END IF;
    IF (SELECT count(*) FROM catalog_reset_archive.personal_work_id_map WHERE status='MAPPED') <> 16 THEN
        RAISE EXCEPTION 'Mapa de obras MAPPED divergente';
    END IF;
    IF (SELECT count(*) FROM catalog_reset_archive.personal_work_id_map WHERE status='UNRESOLVED') <> 18 THEN
        RAISE EXCEPTION 'Mapa de obras UNRESOLVED divergente';
    END IF;
    IF (SELECT count(*) FROM catalog_reset_archive.personal_episode_id_map WHERE status='MAPPED') <> 7 THEN
        RAISE EXCEPTION 'Mapa de episódios MAPPED divergente';
    END IF;
    IF (SELECT count(*) FROM catalog_reset_archive.personal_episode_id_map WHERE status='UNRESOLVED') <> 1 THEN
        RAISE EXCEPTION 'Mapa de episódios UNRESOLVED divergente';
    END IF;
    IF (SELECT count(*) FROM catalog_reset_archive.personal_chapter_id_map WHERE status='MAPPED') <> 3 THEN
        RAISE EXCEPTION 'Mapa de capítulos MAPPED divergente';
    END IF;
END $$;

SELECT source_table,count(*) archived_rows
FROM catalog_reset_archive.personal_state
GROUP BY source_table
ORDER BY source_table;

SELECT 'work' map,status,count(*)
FROM catalog_reset_archive.personal_work_id_map GROUP BY status
UNION ALL
SELECT 'episode',status,count(*)
FROM catalog_reset_archive.personal_episode_id_map GROUP BY status
UNION ALL
SELECT 'chapter',status,count(*)
FROM catalog_reset_archive.personal_chapter_id_map GROUP BY status
ORDER BY 1,2;

-- A aplicação das 779 linhas não é feita por este arquivo. Ela permanece bloqueada
-- até existir um restaurador idempotente, revisado por tabela e validado numa cópia.
-- Nenhuma linha UNRESOLVED, referência a DRAFT ou notificação com rota antiga pode
-- ser religada automaticamente.

ROLLBACK;
