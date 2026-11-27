\set ON_ERROR_STOP on

BEGIN;

DO $$
BEGIN
    IF current_database() !~* '(reset|homolog|isolated)' THEN
        RAISE EXCEPTION 'CATALOG RESET BLOQUEADO: o banco % não tem nome isolado', current_database();
    END IF;
    IF COALESCE((SELECT version FROM flyway_schema_history WHERE success
                 ORDER BY installed_rank DESC LIMIT 1), '0') <> '44' THEN
        RAISE EXCEPTION 'CATALOG RESET BLOQUEADO: esperado Flyway V44';
    END IF;
END $$;

SELECT pg_advisory_xact_lock(hashtext('nekoflow:catalog-reset-v2'));

CREATE SCHEMA IF NOT EXISTS catalog_reset_archive;
CREATE TABLE IF NOT EXISTS catalog_reset_archive.batch (
    id uuid PRIMARY KEY,
    created_at timestamptz NOT NULL DEFAULT now(),
    database_name text NOT NULL,
    flyway_version text NOT NULL,
    reason text NOT NULL
);
CREATE TABLE IF NOT EXISTS catalog_reset_archive.personal_state (
    batch_id uuid NOT NULL REFERENCES catalog_reset_archive.batch(id),
    source_table text NOT NULL,
    row_data jsonb NOT NULL
);

CREATE TEMP TABLE nk_reset_batch(id uuid PRIMARY KEY) ON COMMIT DROP;
INSERT INTO nk_reset_batch VALUES (gen_random_uuid());
INSERT INTO catalog_reset_archive.batch(id,database_name,flyway_version,reason)
SELECT id,current_database(),'44','Catálogo v2: AniList + Sushi Animes + MangaLivre; HiAnime em quarentena'
FROM nk_reset_batch;

INSERT INTO catalog_reset_archive.personal_state
SELECT b.id,'favorite',to_jsonb(t) FROM nk_reset_batch b CROSS JOIN favorite t;
INSERT INTO catalog_reset_archive.personal_state
SELECT b.id,'library_entry',to_jsonb(t) FROM nk_reset_batch b CROSS JOIN library_entry t;
INSERT INTO catalog_reset_archive.personal_state
SELECT b.id,'progress',to_jsonb(t) FROM nk_reset_batch b CROSS JOIN progress t;
INSERT INTO catalog_reset_archive.personal_state
SELECT b.id,'episode_progress',to_jsonb(t) FROM nk_reset_batch b CROSS JOIN episode_progress t;
INSERT INTO catalog_reset_archive.personal_state
SELECT b.id,'chapter_progress',to_jsonb(t) FROM nk_reset_batch b CROSS JOIN chapter_progress t;
INSERT INTO catalog_reset_archive.personal_state
SELECT b.id,'activity',to_jsonb(t) FROM nk_reset_batch b CROSS JOIN activity t;
INSERT INTO catalog_reset_archive.personal_state
SELECT b.id,'activity_history',to_jsonb(t) FROM nk_reset_batch b CROSS JOIN activity_history t;
INSERT INTO catalog_reset_archive.personal_state
SELECT b.id,'work_follow',to_jsonb(t) FROM nk_reset_batch b CROSS JOIN work_follow t;
INSERT INTO catalog_reset_archive.personal_state
SELECT b.id,'content_request',to_jsonb(t) FROM nk_reset_batch b CROSS JOIN content_request t;
INSERT INTO catalog_reset_archive.personal_state
SELECT b.id,'request_history',to_jsonb(t) FROM nk_reset_batch b CROSS JOIN request_history t;
INSERT INTO catalog_reset_archive.personal_state
SELECT b.id,'request_supporter',to_jsonb(t) FROM nk_reset_batch b CROSS JOIN request_supporter t;
INSERT INTO catalog_reset_archive.personal_state
SELECT b.id,'progress_sync_event',to_jsonb(t) FROM nk_reset_batch b CROSS JOIN progress_sync_event t;
INSERT INTO catalog_reset_archive.personal_state
SELECT b.id,'notification',to_jsonb(t) FROM nk_reset_batch b CROSS JOIN notification t;

TRUNCATE TABLE
    activity, activity_history, favorite, library_entry, progress, episode_progress,
    chapter_progress, work_follow, content_request, request_history, request_supporter,
    progress_sync_event, notification, release_event,
    catalog_audit_event, catalog_field_lock, catalog_import_item, catalog_import_run,
    anilist_link_attempt, work_identity_decision, merged_unit, work_merge,
    hianime_sync_run_item, hianime_sync_candidate, hianime_episode_binding,
    hianime_sync_work, hianime_sync_run, hianime_sync_lock, hianime_provider_health,
    media_issue_report, source_health, server_health, media_subtitle_track,
    chapter_page, chapter_import, chapter_source, chapter, volume, work_edition,
    episode_marker, episode_translation, episode_source, episode,
    external_identifier, work_anilist_snapshot, character_translation,
    work_contributor, work_genre, work_tag, work_relation, work_slug_alias,
    work_title, work_translation, franchise_work, media_asset, season, work
RESTART IDENTITY;

DELETE FROM media_provider
WHERE registry_code IS DISTINCT FROM 'sushi-animes'
  AND registry_code IS DISTINCT FROM 'mangalivre';

DELETE FROM provider_health_check
WHERE provider_code NOT IN ('anilist','sushi-animes','mangalivre');

DELETE FROM provider_registry
WHERE code NOT IN ('anilist','sushi-animes','mangalivre','hianime');

UPDATE provider_registry
SET enabled=false, health_check_enabled=false,
    role_description='Código preservado em quarentena; nenhuma operação permitida'
WHERE code='hianime';

UPDATE provider_registry
SET enabled=true, health_check_enabled=true
WHERE code IN ('anilist','sushi-animes','mangalivre');

COMMIT;

SELECT b.id AS reset_batch,b.created_at,b.database_name,b.flyway_version,
       (SELECT count(*) FROM catalog_reset_archive.personal_state p WHERE p.batch_id=b.id) archived_rows
FROM catalog_reset_archive.batch b ORDER BY b.created_at DESC LIMIT 1;
