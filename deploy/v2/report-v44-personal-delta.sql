\set ON_ERROR_STOP on

BEGIN TRANSACTION ISOLATION LEVEL REPEATABLE READ READ ONLY;

WITH baseline(table_name,baseline_rows) AS (VALUES
    ('activity',7::bigint),
    ('activity_history',21),
    ('chapter_progress',4),
    ('content_request',4),
    ('episode_progress',8),
    ('favorite',6),
    ('library_entry',27),
    ('notification',378),
    ('progress',144),
    ('progress_sync_event',695),
    ('request_history',8),
    ('request_supporter',1),
    ('work_follow',16)
), current_state(table_name,current_rows) AS (
    SELECT 'activity',count(*) FROM activity
    UNION ALL SELECT 'activity_history',count(*) FROM activity_history
    UNION ALL SELECT 'chapter_progress',count(*) FROM chapter_progress
    UNION ALL SELECT 'content_request',count(*) FROM content_request
    UNION ALL SELECT 'episode_progress',count(*) FROM episode_progress
    UNION ALL SELECT 'favorite',count(*) FROM favorite
    UNION ALL SELECT 'library_entry',count(*) FROM library_entry
    UNION ALL SELECT 'notification',count(*) FROM notification
    UNION ALL SELECT 'progress',count(*) FROM progress
    UNION ALL SELECT 'progress_sync_event',count(*) FROM progress_sync_event
    UNION ALL SELECT 'request_history',count(*) FROM request_history
    UNION ALL SELECT 'request_supporter',count(*) FROM request_supporter
    UNION ALL SELECT 'work_follow',count(*) FROM work_follow
)
SELECT b.table_name,b.baseline_rows,c.current_rows,c.current_rows-b.baseline_rows delta
FROM baseline b JOIN current_state c USING(table_name)
ORDER BY b.table_name;

WITH work_refs AS (
    SELECT work_id FROM favorite UNION SELECT work_id FROM library_entry
    UNION SELECT work_id FROM progress UNION SELECT work_id FROM activity
    UNION SELECT work_id FROM activity_history UNION SELECT work_id FROM work_follow
    UNION SELECT work_id FROM content_request WHERE work_id IS NOT NULL
), episode_refs AS (
    SELECT episode_id FROM episode_progress
    UNION SELECT episode_id FROM activity_history WHERE episode_id IS NOT NULL
), chapter_refs AS (
    SELECT chapter_id FROM chapter_progress
    UNION SELECT chapter_id FROM activity_history WHERE chapter_id IS NOT NULL
)
SELECT (SELECT count(*) FROM work_refs) distinct_work_refs,
       (SELECT count(*) FROM episode_refs) distinct_episode_refs,
       (SELECT count(*) FROM chapter_refs) distinct_chapter_refs;

SELECT media_type,count(*) events,count(DISTINCT target_id) targets,max(created_at) latest
FROM progress_sync_event GROUP BY media_type ORDER BY media_type;

ROLLBACK;
