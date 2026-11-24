#!/usr/bin/env bash
# Junta as cópias de um mesmo episódio (mesmo número absoluto, temporadas diferentes)
# no episódio canônico da temporada mais antiga. P0-2, docs/catalogo-plano-2026-11.md.
#
#   tools/consolidate_episode_copies.sh <work_id> [--arcs] [--apply]
#
# Sem --apply só mostra o que mudaria. Com --apply grava backup CSV em audit/backups/
# e executa numa transação: fontes, marcadores, traduções e bindings HiAnime passam ao
# episódio canônico; o título real substitui um genérico; o mapa antigo→novo fica em
# merged_unit. Temporadas que ficam vazias viram arco (--arcs, só filtro de navegação
# sobre a faixa absoluta que continham) ou rascunho. Recusa se houver progresso,
# histórico ou denúncia de usuário nas cópias.
set -euo pipefail
WORK=$1; shift
ARCS=false; APPLY=false
for arg in "$@"; do
  case $arg in --arcs) ARCS=true ;; --apply) APPLY=true ;; *) echo "opção desconhecida: $arg"; exit 2 ;; esac
done
PG=(docker exec -i nekoflow_true-postgres-1 psql -U nekoflow -d nekoflow -v ON_ERROR_STOP=1)
# Mapa cópia → canônico (o primeiro da lista é a temporada mais antiga).
MAP="SELECT unnest(episode_ids[2:]) AS old_id, episode_ids[1] AS new_id FROM episode_canonical_conflict WHERE work_id=$WORK"
GENERIC="'^(epis[oó]dio|episode|t[0-9]+ ep)\\s*[0-9]'"

"${PG[@]}" -F'|' -A <<SQL
SELECT 'copias a remover' t, count(*)::text n FROM ($MAP) m
UNION ALL SELECT 'fontes que passam ao canonico', count(*)::text FROM episode_source s JOIN ($MAP) m ON s.episode_id=m.old_id
  WHERE NOT EXISTS (SELECT 1 FROM episode_source x WHERE x.episode_id=m.new_id AND x.source_type=s.source_type AND x.source_url=s.source_url)
UNION ALL SELECT 'fontes repetidas (descartadas)', count(*)::text FROM episode_source s JOIN ($MAP) m ON s.episode_id=m.old_id
  WHERE EXISTS (SELECT 1 FROM episode_source x WHERE x.episode_id=m.new_id AND x.source_type=s.source_type AND x.source_url=s.source_url)
UNION ALL SELECT 'titulos reais recuperados', count(*)::text FROM ($MAP) m JOIN episode o ON o.id=m.old_id JOIN episode c ON c.id=m.new_id
  WHERE (c.title IS NULL OR c.title ~* $GENERIC) AND o.title IS NOT NULL AND o.title !~* $GENERIC
UNION ALL SELECT 'referencias de usuario', ((SELECT count(*) FROM episode_progress WHERE episode_id IN (SELECT old_id FROM ($MAP) m))
  + (SELECT count(*) FROM activity_history WHERE episode_id IN (SELECT old_id FROM ($MAP) m))
  + (SELECT count(*) FROM media_issue_report WHERE episode_id IN (SELECT old_id FROM ($MAP) m)))::text
UNION ALL SELECT 'temporadas que ficam vazias', coalesce(string_agg(se.title, ', ' ORDER BY se.sort_position), '-')
  FROM season se WHERE se.work_id=$WORK AND se.kind='SEASON' AND EXISTS (SELECT 1 FROM episode e WHERE e.season_id=se.id)
  AND NOT EXISTS (SELECT 1 FROM episode e WHERE e.season_id=se.id AND e.id NOT IN (SELECT old_id FROM ($MAP) m));
SQL
$APPLY || { echo "(dry-run: nada alterado; vazias viram $($ARCS && echo arco || echo rascunho))"; exit 0; }

DIR=audit/backups/p0-2-$WORK-$(date +%Y%m%d-%H%M); mkdir -p "$DIR"
dump() { docker exec nekoflow_true-postgres-1 psql -U nekoflow -d nekoflow -c "\copy ($2) to stdout with csv header" > "$DIR/$1.csv"; }
dump map "$MAP"
dump episode "SELECT e.* FROM episode e JOIN season se ON se.id=e.season_id WHERE se.work_id=$WORK"
dump episode_source "SELECT s.* FROM episode_source s JOIN ($MAP) m ON s.episode_id IN (m.old_id, m.new_id)"
dump hianime_episode_binding "SELECT b.* FROM hianime_episode_binding b JOIN ($MAP) m ON b.episode_id IN (m.old_id, m.new_id)"
dump episode_marker "SELECT x.* FROM episode_marker x JOIN ($MAP) m ON x.episode_id=m.old_id"
dump episode_translation "SELECT x.* FROM episode_translation x JOIN ($MAP) m ON x.episode_id=m.old_id"
dump season "SELECT * FROM season WHERE work_id=$WORK"
echo "backup: $DIR"

"${PG[@]}" <<SQL
BEGIN;
CREATE TEMP TABLE copy_map ON COMMIT DROP AS $MAP;
DO \$\$ BEGIN
  IF EXISTS (SELECT 1 FROM episode_progress WHERE episode_id IN (SELECT old_id FROM copy_map))
     OR EXISTS (SELECT 1 FROM activity_history WHERE episode_id IN (SELECT old_id FROM copy_map))
     OR EXISTS (SELECT 1 FROM media_issue_report WHERE episode_id IN (SELECT old_id FROM copy_map)) THEN
    RAISE EXCEPTION 'Há referências de usuário nas cópias; consolidação abortada.';
  END IF;
END \$\$;
-- Faixa absoluta de cada temporada antes de remover as cópias (vira o intervalo do arco).
CREATE TEMP TABLE season_range ON COMMIT DROP AS
  SELECT se.id, min(e.absolute_number) AS first_abs, max(e.absolute_number) AS last_abs
  FROM season se JOIN episode e ON e.season_id=se.id WHERE se.work_id=$WORK GROUP BY se.id;

WITH m AS (
  INSERT INTO work_merge(target_work_id, source_work_id, mode, plan, summary)
  VALUES ($WORK, $WORK, 'PARTIAL', 'P0-2: cópias de episódio por número absoluto (backup em $DIR)',
          (SELECT json_build_object('copies', count(*))::text FROM copy_map))
  RETURNING id)
INSERT INTO merged_unit(old_id, new_id, unit_type, merge_id)
SELECT c.old_id, c.new_id, 'EPISODE', m.id FROM copy_map c, m;

UPDATE episode c SET title=o.title, thumbnail_url=COALESCE(c.thumbnail_url,o.thumbnail_url),
       duration_seconds=COALESCE(c.duration_seconds,o.duration_seconds)
FROM copy_map m JOIN episode o ON o.id=m.old_id
WHERE c.id=m.new_id AND (c.title IS NULL OR c.title ~* $GENERIC) AND o.title IS NOT NULL AND o.title !~* $GENERIC;

UPDATE episode_source s SET episode_id=m.new_id, updated_at=now() FROM copy_map m
WHERE s.episode_id=m.old_id AND NOT EXISTS (SELECT 1 FROM episode_source x
  WHERE x.episode_id=m.new_id AND x.source_type=s.source_type AND x.source_url=s.source_url);
UPDATE hianime_episode_binding b SET episode_id=m.new_id FROM copy_map m
WHERE b.episode_id=m.old_id AND NOT EXISTS (SELECT 1 FROM hianime_episode_binding x WHERE x.episode_id=m.new_id);
UPDATE episode_marker x SET episode_id=m.new_id FROM copy_map m
WHERE x.episode_id=m.old_id AND NOT EXISTS (SELECT 1 FROM episode_marker y WHERE y.episode_id=m.new_id AND y.kind=x.kind);
UPDATE episode_translation x SET episode_id=m.new_id FROM copy_map m
WHERE x.episode_id=m.old_id AND NOT EXISTS (SELECT 1 FROM episode_translation y WHERE y.episode_id=m.new_id AND y.language=x.language);

DELETE FROM episode WHERE id IN (SELECT old_id FROM copy_map);

UPDATE season se SET $($ARCS && echo "kind='ARC', first_absolute=r.first_abs, last_absolute=r.last_abs" || echo "visibility='DRAFT'")
FROM season_range r
WHERE r.id=se.id AND se.work_id=$WORK AND se.kind='SEASON' AND NOT EXISTS (SELECT 1 FROM episode e WHERE e.season_id=se.id);

SELECT (SELECT count(*) FROM episode_canonical_conflict WHERE work_id=$WORK) AS conflitos_restantes,
       (SELECT count(*) FROM episode e JOIN season se ON se.id=e.season_id WHERE se.work_id=$WORK) AS episodios,
       (SELECT count(*) FROM season WHERE work_id=$WORK AND kind='SEASON' AND visibility='PUBLISHED') AS temporadas,
       (SELECT count(*) FROM season WHERE work_id=$WORK AND kind='ARC') AS arcos;
COMMIT;
SQL
