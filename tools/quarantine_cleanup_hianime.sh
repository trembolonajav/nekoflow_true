#!/usr/bin/env bash
# Remove de uma obra os episódios criados por um vínculo HiAnime errado.
#
#   tools/quarantine_cleanup_hianime.sh <work_id> <hianime_id_errado> [hianime_id_correto] [--apply]
#
# Sem --apply só mostra o que seria alterado (dry-run). Com --apply grava um
# backup CSV em audit/backups/ e executa tudo numa transação. Recusa apagar se
# algum episódio afetado tiver progresso, histórico ou denúncia de usuário.
set -euo pipefail
WORK=$1; BAD=$2; GOOD=${3:-}; APPLY=${4:-}
[[ $GOOD == --apply ]] && { APPLY=--apply; GOOD=; }
PG=(docker exec -i nekoflow_true-postgres-1 psql -U nekoflow -d nekoflow -v ON_ERROR_STOP=1)
EPS="SELECT b.episode_id FROM hianime_episode_binding b WHERE b.work_id=$WORK AND b.external_anime_id='$BAD'"

"${PG[@]}" -F'|' -A <<SQL
SELECT 'episodios' t, count(*) FROM ($EPS) x
UNION ALL SELECT 'fontes', count(*) FROM episode_source WHERE episode_id IN ($EPS)
UNION ALL SELECT 'episodios que ficam', count(*) FROM season se JOIN episode e ON e.season_id=se.id
          WHERE se.work_id=$WORK AND e.id NOT IN ($EPS)
UNION ALL SELECT 'referencias de usuario', (SELECT count(*) FROM episode_progress WHERE episode_id IN ($EPS))
          + (SELECT count(*) FROM activity_history WHERE episode_id IN ($EPS))
          + (SELECT count(*) FROM media_issue_report WHERE episode_id IN ($EPS));
SQL
[[ $APPLY == --apply ]] || { echo "(dry-run: nada alterado)"; exit 0; }

DIR=audit/backups/p0-1b-$WORK-$(date +%Y%m%d-%H%M); mkdir -p "$DIR"
dump() { docker exec nekoflow_true-postgres-1 psql -U nekoflow -d nekoflow -c "\copy ($2) to stdout with csv header" > "$DIR/$1.csv"; }
dump episode "SELECT * FROM episode WHERE id IN ($EPS)"
dump episode_source "SELECT * FROM episode_source WHERE episode_id IN ($EPS)"
dump hianime_episode_binding "SELECT * FROM hianime_episode_binding WHERE work_id=$WORK AND external_anime_id='$BAD'"
dump hianime_sync_candidate "SELECT * FROM hianime_sync_candidate WHERE work_id=$WORK"
dump external_identifier "SELECT * FROM external_identifier WHERE work_id=$WORK"
dump hianime_sync_work "SELECT * FROM hianime_sync_work WHERE work_id=$WORK"
echo "backup: $DIR"

"${PG[@]}" <<SQL
BEGIN;
DO \$\$ BEGIN
  IF EXISTS (SELECT 1 FROM episode_progress WHERE episode_id IN ($EPS))
     OR EXISTS (SELECT 1 FROM activity_history WHERE episode_id IN ($EPS))
     OR EXISTS (SELECT 1 FROM media_issue_report WHERE episode_id IN ($EPS)) THEN
    RAISE EXCEPTION 'Há referências de usuário nesses episódios; limpeza abortada.';
  END IF;
END \$\$;
DELETE FROM episode WHERE id IN ($EPS);
UPDATE hianime_sync_candidate SET status='IGNORED', reason='WRONG_WORK_BINDING', updated_at=now()
 WHERE work_id=$WORK AND external_anime_id='$BAD';
UPDATE external_identifier SET match_status='REJECTED', conflict_kind=NULL, review_priority=NULL,
       review_reason='P0-1b: vínculo de outra obra; episódios removidos (backup em $DIR)'
 WHERE work_id=$WORK AND provider LIKE 'HIANIME%' AND external_id='$BAD';
$( [[ -n $GOOD ]] && cat <<GOODSQL
UPDATE external_identifier SET match_status='CONFIRMED', conflict_kind=NULL, review_priority=NULL, review_reason=NULL
 WHERE work_id=$WORK AND provider='HIANIME' AND external_id='$GOOD';
UPDATE hianime_sync_work SET enabled=true, auto_publish=true, last_error=NULL, updated_at=now() WHERE work_id=$WORK;
GOODSQL
)
UPDATE work w SET available_units=(SELECT count(DISTINCT e.id) FROM season se JOIN episode e ON e.season_id=se.id
       JOIN episode_source es ON es.episode_id=e.id AND es.enabled WHERE se.work_id=w.id), updated_at=now()
 WHERE w.id=$WORK;
COMMIT;
SQL
"${PG[@]}" -F'|' -A -c "SELECT count(e.id) episodios, w.total_units oficial, w.available_units FROM work w
  JOIN season se ON se.work_id=w.id LEFT JOIN episode e ON e.season_id=se.id WHERE w.id=$WORK GROUP BY w.id"
