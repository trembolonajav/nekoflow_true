\set ON_ERROR_STOP on

DO $$
DECLARE
    catalog_rows bigint;
    invalid_registry bigint;
    hianime_active bigint;
BEGIN
    SELECT (SELECT count(*) FROM work)
         + (SELECT count(*) FROM season)
         + (SELECT count(*) FROM episode)
         + (SELECT count(*) FROM work_edition)
         + (SELECT count(*) FROM chapter)
    INTO catalog_rows;
    IF catalog_rows <> 0 THEN
        RAISE EXCEPTION 'Base não está limpa: % linhas estruturais', catalog_rows;
    END IF;

    SELECT count(*) INTO invalid_registry FROM provider_registry
    WHERE code NOT IN ('anilist','sushi-animes','mangalivre','hianime');
    IF invalid_registry <> 0 THEN
        RAISE EXCEPTION 'Registro contém % provedores removidos', invalid_registry;
    END IF;

    SELECT count(*) INTO hianime_active FROM provider_registry
    WHERE code='hianime' AND (enabled OR health_check_enabled);
    IF hianime_active <> 0 OR EXISTS (SELECT 1 FROM media_provider WHERE registry_code='hianime') THEN
        RAISE EXCEPTION 'HiAnime não está totalmente em quarentena';
    END IF;
END $$;

SELECT 'users' metric,count(*) value FROM app_user
UNION ALL SELECT 'archived_personal_rows',count(*) FROM catalog_reset_archive.personal_state
UNION ALL SELECT 'works',count(*) FROM work
UNION ALL SELECT 'seasons',count(*) FROM season
UNION ALL SELECT 'episodes',count(*) FROM episode
UNION ALL SELECT 'editions',count(*) FROM work_edition
UNION ALL SELECT 'chapters',count(*) FROM chapter
ORDER BY metric;

SELECT code,enabled,health_check_enabled FROM provider_registry ORDER BY code;
SELECT code,registry_code,enabled FROM media_provider ORDER BY code;
