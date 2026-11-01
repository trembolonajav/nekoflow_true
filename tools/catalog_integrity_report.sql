\set ON_ERROR_STOP on
BEGIN READ ONLY;

SELECT installed_rank, version, description, installed_on
FROM flyway_schema_history
WHERE success
ORDER BY installed_rank DESC
LIMIT 5;

SELECT count(*) AS works,
       count(*) FILTER (WHERE visibility = 'PUBLISHED') AS published,
       count(*) FILTER (WHERE media_family = 'ANIMATION') AS animation,
       count(*) FILTER (WHERE media_family = 'READING') AS reading
FROM work;

SELECT count(*) AS conflicting_keys, coalesce(sum(link_count), 0) AS conflicting_links
FROM (
  SELECT count(*) AS link_count
  FROM external_identifier
  GROUP BY provider, external_id
  HAVING count(DISTINCT work_id) > 1
) conflicts;

SELECT provider, external_id, count(DISTINCT work_id) AS works
FROM external_identifier
GROUP BY provider, external_id
HAVING count(DISTINCT work_id) > 1
ORDER BY works DESC, provider, external_id
LIMIT 20;

SELECT count(*) AS exact_title_groups, coalesce(sum(work_count), 0) AS works_in_groups
FROM (
  SELECT count(*) AS work_count
  FROM work
  GROUP BY lower(trim(title))
  HAVING count(*) > 1
) duplicates;

SELECT count(*) AS available_gt_total FROM work WHERE available_units > total_units;
SELECT count(*) AS missing_original_language FROM work WHERE original_language IS NULL OR trim(original_language) = '';
SELECT count(*) AS missing_synopsis FROM work WHERE coalesce(trim(synopsis_full), '') = '';
SELECT count(*) AS missing_cover FROM work WHERE coalesce(trim(cover), '') = '';
SELECT count(*) AS missing_content_rating FROM work WHERE content_rating IS NULL;
SELECT count(*) AS ambiguous_anilist FROM anilist_link_attempt WHERE status = 'AMBIGUOUS';

SELECT count(*) AS franchises FROM franchise;
SELECT count(*) AS work_relations FROM work_relation;
SELECT source_type, count(*) FROM chapter_source WHERE enabled GROUP BY source_type ORDER BY source_type;
SELECT count(*) FILTER (WHERE page_count IS NULL) AS source_page_count_unknown,
       count(*) AS enabled_chapter_sources
FROM chapter_source
WHERE enabled;
SELECT count(*) AS stored_pages FROM chapter_page;

ROLLBACK;
