#!/usr/bin/env bash
# Divide os episódios de uma série nas temporadas que o Sushi Animes indica
# (a URL da fonte traz a temporada: one-piece-708-4-season-100-episode = T4, ep 100).
#
#   tools/resplit_seasons_from_sushi.sh <work_id> [--apply]
#
# O episódio só muda de temporada: id, número, fontes e progresso continuam os mesmos.
# Regras: vale a URL legendada (a dublada só na falta dela); se o Sushi listar o mesmo
# episódio em duas temporadas, fica a menor; episódio sem fonte do Sushi segue a
# temporada do episódio anterior. Arcos na posição de uma temporada voltam a ser
# temporada. Sem --apply só mostra o plano; com --apply grava backup CSV e aplica numa
# transação.
set -euo pipefail
WORK=$1; APPLY=${2:-}
PG=(docker exec -i nekoflow_true-postgres-1 psql -U nekoflow -d nekoflow -v ON_ERROR_STOP=1)
PLAN="
WITH sushi AS (
  SELECT e.id, e.absolute_number, se.sort_position AS current_season,
         coalesce(min((regexp_match(s.source_url, '-([0-9]+)-season-[0-9.]+-episode\$'))[1]::int)
                    FILTER (WHERE s.source_url !~ '-dublado-'),
                  min((regexp_match(s.source_url, '-([0-9]+)-season-[0-9.]+-episode\$'))[1]::int)) AS sushi_season
  FROM episode e JOIN season se ON se.id = e.season_id AND se.kind = 'SEASON'
  LEFT JOIN episode_source s ON s.episode_id = e.id AND s.provider = 'Sushi Animes'
  WHERE se.work_id = $WORK AND e.absolute_number IS NOT NULL
  GROUP BY e.id, e.absolute_number, se.sort_position)
SELECT id, absolute_number, current_season::int AS current_season,
       coalesce(max(sushi_season) OVER (ORDER BY absolute_number ROWS UNBOUNDED PRECEDING),
                current_season::int) AS target_season
FROM sushi"

"${PG[@]}" -F'|' -A <<SQL
SELECT target_season AS temporada, count(*) AS episodios, min(absolute_number)::int AS de,
       max(absolute_number)::int AS ate, count(*) FILTER (WHERE target_season <> current_season) AS mudam
FROM ($PLAN) p GROUP BY 1 ORDER BY 1;
SQL
[[ $APPLY == --apply ]] || { echo "(dry-run: nada alterado)"; exit 0; }

DIR=audit/backups/resplit-$WORK-$(date +%Y%m%d-%H%M); mkdir -p "$DIR"
dump() { docker exec nekoflow_true-postgres-1 psql -U nekoflow -d nekoflow -c "\copy ($2) to stdout with csv header" > "$DIR/$1.csv"; }
dump season "SELECT * FROM season WHERE work_id=$WORK"
dump episode_season "SELECT e.id, e.season_id FROM episode e JOIN season se ON se.id=e.season_id WHERE se.work_id=$WORK"
echo "backup: $DIR"

"${PG[@]}" <<SQL
BEGIN;
CREATE TEMP TABLE plan ON COMMIT DROP AS $PLAN;
-- Temporada de destino: reaproveita a da mesma posição (arco volta a ser temporada).
UPDATE season se SET kind='SEASON', first_absolute=NULL, last_absolute=NULL, visibility='PUBLISHED'
WHERE se.work_id=$WORK AND se.sort_position IN (SELECT DISTINCT target_season FROM plan);
INSERT INTO season(work_id, title, display_number, sort_position, visibility)
SELECT DISTINCT $WORK, 'Temporada ' || target_season, target_season::text, target_season, 'PUBLISHED'
FROM plan WHERE NOT EXISTS (SELECT 1 FROM season x WHERE x.work_id=$WORK AND x.sort_position=plan.target_season);
UPDATE episode e SET season_id=se.id
FROM plan p JOIN season se ON se.work_id=$WORK AND se.sort_position=p.target_season
WHERE e.id=p.id AND e.season_id<>se.id;
-- Com várias temporadas, a primeira deixa de levar o nome da obra (padrão "Temporada N").
UPDATE season se SET title='Temporada ' || se.sort_position::int
FROM work w WHERE w.id=se.work_id AND se.work_id=$WORK AND lower(se.title)=lower(w.title)
  AND (SELECT count(DISTINCT target_season) FROM plan) > 1;
-- Temporada que ficou sem episódios sai da página (rascunho), sem apagar.
UPDATE season se SET visibility='DRAFT'
WHERE se.work_id=$WORK AND se.kind='SEASON' AND NOT EXISTS (SELECT 1 FROM episode e WHERE e.season_id=se.id);
INSERT INTO catalog_audit_event(work_id, action, after_data)
VALUES ($WORK, 'RESPLIT_SEASONS_FROM_SUSHI', jsonb_build_object('workId', $WORK, 'backup', '$DIR',
        'moved', (SELECT count(*) FROM plan WHERE target_season<>current_season)));
SELECT se.sort_position::int AS temporada, se.title, count(e.id) AS episodios,
       min(e.absolute_number)::int AS de, max(e.absolute_number)::int AS ate
FROM season se LEFT JOIN episode e ON e.season_id=se.id
WHERE se.work_id=$WORK AND se.visibility='PUBLISHED' GROUP BY se.id ORDER BY se.sort_position;
COMMIT;
SQL
