\set ON_ERROR_STOP on

BEGIN TRANSACTION ISOLATION LEVEL REPEATABLE READ READ ONLY;

DO $$
DECLARE
    restored bigint;
BEGIN
    SELECT count(*) INTO restored FROM personal_reconciliation.decision WHERE decision='RESTORE';
    IF restored <> 925 THEN RAISE EXCEPTION 'Decisões RESTORE divergentes: %', restored; END IF;
    IF (SELECT count(*) FROM personal_reconciliation.decision WHERE decision='ARCHIVE') <> 564 THEN
        RAISE EXCEPTION 'Decisões ARCHIVE divergentes';
    END IF;
    IF (SELECT count(*) FROM personal_reconciliation.snapshot_row) <> 1489 THEN
        RAISE EXCEPTION 'Snapshot pessoal final divergente';
    END IF;
    IF (SELECT count(*) FROM catalog_reset_archive.personal_state) <> 1319 THEN
        RAISE EXCEPTION 'Arquivo pessoal histórico foi alterado';
    END IF;
    IF (SELECT count(*) FROM personal_reconciliation.work_map WHERE status='MAPPED') <> 16 THEN
        RAISE EXCEPTION 'Mapa de obras divergente';
    END IF;
    IF (SELECT count(*) FROM personal_reconciliation.episode_map WHERE status='MAPPED') <> 9 THEN
        RAISE EXCEPTION 'Mapa de episódios divergente';
    END IF;
    IF (SELECT count(*) FROM personal_reconciliation.chapter_map WHERE status='MAPPED') <> 3 THEN
        RAISE EXCEPTION 'Mapa de capítulos divergente';
    END IF;
    IF (
      (SELECT count(*) FROM favorite) + (SELECT count(*) FROM library_entry) +
      (SELECT count(*) FROM work_follow) + (SELECT count(*) FROM progress) +
      (SELECT count(*) FROM activity) + (SELECT count(*) FROM episode_progress) +
      (SELECT count(*) FROM chapter_progress) + (SELECT count(*) FROM progress_sync_event) +
      (SELECT count(*) FROM activity_history) + (SELECT count(*) FROM content_request) +
      (SELECT count(*) FROM request_history) + (SELECT count(*) FROM request_supporter) +
      (SELECT count(*) FROM notification)
    ) <> restored THEN
        RAISE EXCEPTION 'Total restaurado não corresponde às decisões';
    END IF;
    IF (
      (SELECT count(*) FROM favorite f JOIN work w ON w.id=f.work_id WHERE w.visibility<>'PUBLISHED') +
      (SELECT count(*) FROM library_entry l JOIN work w ON w.id=l.work_id WHERE w.visibility<>'PUBLISHED') +
      (SELECT count(*) FROM work_follow f JOIN work w ON w.id=f.work_id WHERE w.visibility<>'PUBLISHED') +
      (SELECT count(*) FROM progress p JOIN work w ON w.id=p.work_id WHERE w.visibility<>'PUBLISHED') +
      (SELECT count(*) FROM activity a JOIN work w ON w.id=a.work_id WHERE w.visibility<>'PUBLISHED')
    ) <> 0 THEN
        RAISE EXCEPTION 'Há vínculo pessoal restaurado para obra não publicada';
    END IF;
END $$;

SELECT decision,reason,count(*)
FROM personal_reconciliation.decision
GROUP BY decision,reason
ORDER BY decision,reason;

ROLLBACK;
