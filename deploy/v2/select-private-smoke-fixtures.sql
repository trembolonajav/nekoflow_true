\pset format unaligned
\pset fieldsep '|'
\pset tuples_only on

SELECT 'ANIME',w.public_id,w.slug,e.id,es.id,es.source_type,
       es.audio_language,es.language
FROM work w
JOIN season s ON s.work_id=w.id
JOIN episode e ON e.season_id=s.id
JOIN episode_source es ON es.episode_id=e.id AND es.enabled
WHERE w.visibility='PUBLISHED' AND s.visibility='PUBLISHED'
  AND es.provider='Sushi Animes'
ORDER BY es.created_at DESC
LIMIT 1;

SELECT 'READING',w.public_id,w.slug,c.id,c.edition_id,cs.source_type,cs.language
FROM work w
JOIN work_edition ed ON ed.work_id=w.id
JOIN chapter c ON c.edition_id=ed.id
JOIN chapter_source cs ON cs.chapter_id=c.id AND cs.enabled
WHERE w.visibility='PUBLISHED' AND cs.provider='Manga Livre'
ORDER BY cs.created_at DESC
LIMIT 1;
