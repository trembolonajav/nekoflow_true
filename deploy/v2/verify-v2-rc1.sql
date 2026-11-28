\set ON_ERROR_STOP on

BEGIN TRANSACTION ISOLATION LEVEL REPEATABLE READ READ ONLY;

DO $$
DECLARE
    latest_flyway text;
    invalid_provider_count bigint;
    active_hianime_count bigint;
    invalid_episode_sources bigint;
    invalid_chapter_sources bigint;
    publication_violations bigint;
BEGIN
    SELECT version INTO latest_flyway
    FROM flyway_schema_history
    WHERE success
    ORDER BY installed_rank DESC
    LIMIT 1;
    IF latest_flyway <> '44' THEN
        RAISE EXCEPTION 'Flyway divergente: esperado 44, encontrado %', latest_flyway;
    END IF;

    IF (SELECT count(*) FROM work) <> 2387 THEN RAISE EXCEPTION 'work divergente'; END IF;
    IF (SELECT count(*) FROM season) <> 1625 THEN RAISE EXCEPTION 'season divergente'; END IF;
    IF (SELECT count(*) FROM episode) <> 2296 THEN RAISE EXCEPTION 'episode divergente'; END IF;
    IF (SELECT count(*) FROM episode_source WHERE provider='Sushi Animes') <> 2691 THEN
        RAISE EXCEPTION 'fontes Sushi divergentes';
    END IF;
    IF (SELECT count(*) FROM work_edition) <> 762 THEN RAISE EXCEPTION 'work_edition divergente'; END IF;
    IF (SELECT count(*) FROM chapter) <> 61960 THEN RAISE EXCEPTION 'chapter divergente'; END IF;
    IF (SELECT count(*) FROM chapter_source WHERE provider='Manga Livre') <> 62245 THEN
        RAISE EXCEPTION 'fontes MangaLivre divergentes';
    END IF;
    IF (SELECT count(*) FROM external_identifier) <> 4350 THEN
        RAISE EXCEPTION 'identificadores externos divergentes';
    END IF;
    IF (SELECT count(*) FROM work WHERE media_family='ANIMATION' AND visibility='PUBLISHED') <> 110 THEN
        RAISE EXCEPTION 'publicação de anime divergente';
    END IF;
    IF (SELECT count(*) FROM work WHERE media_family='READING' AND visibility='PUBLISHED') <> 752 THEN
        RAISE EXCEPTION 'publicação de leitura divergente';
    END IF;

    SELECT count(*) INTO invalid_provider_count
    FROM provider_registry
    WHERE code NOT IN ('anilist','sushi-animes','mangalivre','hianime');
    IF invalid_provider_count <> 0 THEN
        RAISE EXCEPTION 'provedores antigos presentes: %', invalid_provider_count;
    END IF;

    SELECT count(*) INTO active_hianime_count
    FROM provider_registry
    WHERE code='hianime' AND (enabled OR health_check_enabled);
    IF active_hianime_count <> 0
       OR EXISTS (SELECT 1 FROM media_provider WHERE registry_code='hianime' AND enabled) THEN
        RAISE EXCEPTION 'HiAnime não está integralmente desativado';
    END IF;

    SELECT count(*) INTO invalid_episode_sources
    FROM episode_source
    WHERE provider <> 'Sushi Animes';
    IF invalid_episode_sources <> 0 THEN
        RAISE EXCEPTION 'fontes de episódio não autorizadas: %', invalid_episode_sources;
    END IF;

    SELECT count(*) INTO invalid_chapter_sources
    FROM chapter_source
    WHERE provider <> 'Manga Livre';
    IF invalid_chapter_sources <> 0 THEN
        RAISE EXCEPTION 'fontes de capítulo não autorizadas: %', invalid_chapter_sources;
    END IF;

    SELECT count(*) INTO publication_violations
    FROM work w
    WHERE w.visibility='PUBLISHED'
      AND (EXISTS (SELECT 1 FROM external_identifier x WHERE x.work_id=w.id
                   AND x.match_status IN ('AMBIGUOUS','REVIEW','REJECTED'))
           OR (w.media_family='ANIMATION' AND NOT EXISTS (
               SELECT 1 FROM season s JOIN episode e ON e.season_id=s.id
               JOIN episode_source es ON es.episode_id=e.id
               WHERE s.work_id=w.id AND es.enabled AND es.provider='Sushi Animes'))
           OR (w.media_family='READING' AND NOT EXISTS (
               SELECT 1 FROM work_edition ed JOIN chapter c ON c.edition_id=ed.id
               JOIN chapter_source cs ON cs.chapter_id=c.id
               WHERE ed.work_id=w.id AND cs.enabled AND cs.provider='Manga Livre')));
    IF publication_violations <> 0 THEN
        RAISE EXCEPTION 'violações da política de publicação: %', publication_violations;
    END IF;
END $$;

SELECT 'works' metric,count(*) value FROM work
UNION ALL SELECT 'published_animation',count(*) FROM work WHERE media_family='ANIMATION' AND visibility='PUBLISHED'
UNION ALL SELECT 'published_reading',count(*) FROM work WHERE media_family='READING' AND visibility='PUBLISHED'
UNION ALL SELECT 'seasons',count(*) FROM season
UNION ALL SELECT 'episodes',count(*) FROM episode
UNION ALL SELECT 'sushi_sources',count(*) FROM episode_source WHERE provider='Sushi Animes'
UNION ALL SELECT 'editions',count(*) FROM work_edition
UNION ALL SELECT 'chapters',count(*) FROM chapter
UNION ALL SELECT 'mangalivre_sources',count(*) FROM chapter_source WHERE provider='Manga Livre'
UNION ALL SELECT 'external_identifiers',count(*) FROM external_identifier
UNION ALL SELECT 'archived_personal_rows',count(*) FROM catalog_reset_archive.personal_state
ORDER BY metric;

SELECT code,enabled,health_check_enabled FROM provider_registry ORDER BY code;
SELECT code,registry_code,enabled FROM media_provider ORDER BY code;

ROLLBACK;
