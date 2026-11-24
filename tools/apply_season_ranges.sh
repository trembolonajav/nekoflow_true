#!/usr/bin/env bash
# Organiza uma série em temporadas editoriais por faixa de episódio absoluto.
#
#   tools/apply_season_ranges.sh <work_id> <arquivo-de-faixas> [--apply]
#
# Arquivo: uma linha por temporada, "primeiro-último|nome" (ex.: "62-135|Alabasta");
# a última pode ficar aberta ("1086-|Saga Final"). A temporada N vira
# "Temporada N (nome)" com a faixa gravada em first_absolute/last_absolute, e os
# importadores passam a colocar episódios novos na faixa que os contém.
# O episódio só muda de temporada (id, fontes e progresso continuam). Temporadas
# fora da lista ficam em rascunho, sem apagar. Sem --apply só mostra o plano.
set -euo pipefail
WORK=$1; FILE=$2; APPLY=${3:-}
PG=(docker exec -i nekoflow_true-postgres-1 psql -U nekoflow -d nekoflow -v ON_ERROR_STOP=1)

VALUES=""; N=0
while IFS='|' read -r range name; do
  [[ -z "${range// }" || $range == \#* ]] && continue
  N=$((N + 1)); first=${range%-*}; last=${range#*-}
  [[ -z $last ]] && last=NULL
  name=${name//\'/\'\'}
  VALUES+="${VALUES:+,}($N,$first,$last,'$name')"
done < "$FILE"
(( N > 0 )) || { echo "nenhuma faixa em $FILE"; exit 2; }
RANGES="SELECT * FROM (VALUES $VALUES) AS r(position, first_abs, last_abs, name)"
PLAN="SELECT e.id, e.absolute_number, cur.sort_position::int AS current_position, r.position AS target_position
FROM episode e JOIN season cur ON cur.id = e.season_id AND cur.kind = 'SEASON'
JOIN ($RANGES) r ON e.absolute_number >= r.first_abs AND (r.last_abs IS NULL OR e.absolute_number <= r.last_abs)
WHERE cur.work_id = $WORK"

"${PG[@]}" -F'|' -A <<SQL
SELECT r.position AS temporada, r.name AS nome, r.first_abs AS de, coalesce(r.last_abs::text, 'aberta') AS ate,
       count(p.id) AS episodios, count(p.id) FILTER (WHERE p.target_position <> p.current_position) AS mudam
FROM ($RANGES) r LEFT JOIN ($PLAN) p ON p.target_position = r.position GROUP BY 1,2,3,4 ORDER BY 1;
SELECT 'fora de qualquer faixa' AS aviso, count(*) FROM episode e JOIN season se ON se.id = e.season_id
WHERE se.work_id = $WORK AND se.kind = 'SEASON' AND e.id NOT IN (SELECT id FROM ($PLAN) p);
SQL
[[ $APPLY == --apply ]] || { echo "(dry-run: nada alterado)"; exit 0; }

DIR=audit/backups/season-ranges-$WORK-$(date +%Y%m%d-%H%M); mkdir -p "$DIR"
dump() { docker exec nekoflow_true-postgres-1 psql -U nekoflow -d nekoflow -c "\copy ($2) to stdout with csv header" > "$DIR/$1.csv"; }
dump season "SELECT * FROM season WHERE work_id=$WORK"
dump episode_season "SELECT e.id, e.season_id FROM episode e JOIN season se ON se.id=e.season_id WHERE se.work_id=$WORK"
cp "$FILE" "$DIR/"
echo "backup: $DIR"

"${PG[@]}" <<SQL
BEGIN;
CREATE TEMP TABLE ranges ON COMMIT DROP AS $RANGES;
CREATE TEMP TABLE plan ON COMMIT DROP AS $PLAN;
DO \$\$ BEGIN
  IF EXISTS (SELECT 1 FROM episode e JOIN season se ON se.id = e.season_id
             WHERE se.work_id = $WORK AND se.kind = 'SEASON' AND e.id NOT IN (SELECT id FROM plan)) THEN
    RAISE EXCEPTION 'Há episódios fora de qualquer faixa; ajuste o arquivo antes de aplicar.';
  END IF;
END \$\$;
-- Temporadas fora da lista saem da página antes de reaproveitar as posições.
UPDATE season SET visibility='DRAFT', first_absolute=NULL, last_absolute=NULL
WHERE work_id=$WORK AND sort_position NOT IN (SELECT position FROM ranges);
UPDATE season se SET kind='SEASON', visibility='PUBLISHED', title='Temporada ' || r.position || ' (' || r.name || ')',
       display_number=r.position::text, first_absolute=r.first_abs, last_absolute=r.last_abs
FROM ranges r WHERE se.work_id=$WORK AND se.sort_position=r.position;
INSERT INTO season(work_id, title, display_number, sort_position, visibility, first_absolute, last_absolute)
SELECT $WORK, 'Temporada ' || r.position || ' (' || r.name || ')', r.position::text, r.position, 'PUBLISHED',
       r.first_abs, r.last_abs
FROM ranges r WHERE NOT EXISTS (SELECT 1 FROM season x WHERE x.work_id=$WORK AND x.sort_position=r.position);
UPDATE episode e SET season_id=se.id
FROM plan p JOIN season se ON se.work_id=$WORK AND se.sort_position=p.target_position
WHERE e.id=p.id AND e.season_id<>se.id;
INSERT INTO catalog_audit_event(work_id, action, after_data)
VALUES ($WORK, 'APPLY_SEASON_RANGES', jsonb_build_object('backup', '$DIR',
        'moved', (SELECT count(*) FROM plan WHERE target_position<>current_position)));
SELECT se.sort_position::int AS temporada, se.title, count(e.id) AS episodios,
       min(e.absolute_number)::int AS de, max(e.absolute_number)::int AS ate
FROM season se LEFT JOIN episode e ON e.season_id=se.id
WHERE se.work_id=$WORK AND se.visibility='PUBLISHED' GROUP BY se.id ORDER BY se.sort_position;
COMMIT;
SQL
