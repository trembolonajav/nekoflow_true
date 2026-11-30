#!/usr/bin/env python3
"""Reconcilia o estado pessoal V44 -> V2 sem título, slug aproximado ou duplicação."""

from __future__ import annotations

import argparse
import hashlib
import json
import re
from collections import Counter, defaultdict
from datetime import date, datetime
from decimal import Decimal
from urllib.parse import urlparse
from uuid import UUID

import psycopg
from psycopg import sql
from psycopg.rows import dict_row
from psycopg.types.json import Jsonb


TABLES = (
    "favorite", "library_entry", "work_follow", "progress", "activity",
    "episode_progress", "chapter_progress", "progress_sync_event", "activity_history",
    "content_request", "request_history", "request_supporter", "notification",
)
KEYS = {
    "favorite": ("user_id", "work_id"),
    "library_entry": ("id",),
    "work_follow": ("user_id", "work_id"),
    "progress": ("id",),
    "activity": ("id",),
    "episode_progress": ("id",),
    "chapter_progress": ("id",),
    "progress_sync_event": ("user_id", "event_id"),
    "activity_history": ("id",),
    "content_request": ("id",),
    "request_history": ("id",),
    "request_supporter": ("request_id", "user_id"),
    "notification": ("id",),
}
SERIAL_TABLES = (
    "library_entry", "progress", "activity", "episode_progress", "chapter_progress",
    "activity_history", "content_request", "request_history", "notification",
)


def isolated(url: str) -> bool:
    name = urlparse(url).path.rsplit("/", 1)[-1].lower()
    return any(x in {"homolog", "isolated", "reset", "gate3"} for x in re.split(r"[_-]+", name))


def json_value(value):
    if isinstance(value, (UUID, datetime, date, Decimal)):
        return str(value)
    if isinstance(value, bytes):
        return value.hex()
    raise TypeError(type(value).__name__)


def stable_json(value) -> str:
    return json.dumps(value, default=json_value, ensure_ascii=False, sort_keys=True, separators=(",", ":"))


def jsonb(value):
    """Adapta UUID/datas sem perder o JSON determinístico usado na auditoria."""
    return Jsonb(value, dumps=lambda item: json.dumps(item, default=json_value, ensure_ascii=False))


def row_key(table: str, row: dict) -> str:
    return "|".join(str(row[k]) for k in KEYS[table])


def create_audit_tables(db) -> None:
    db.execute("CREATE SCHEMA IF NOT EXISTS personal_reconciliation")
    db.execute("""
        CREATE TABLE IF NOT EXISTS personal_reconciliation.snapshot_row(
          snapshot_key text NOT NULL,source_table text NOT NULL,source_key text NOT NULL,
          row_data jsonb NOT NULL,row_sha256 char(64) NOT NULL,
          PRIMARY KEY(snapshot_key,source_table,source_key))
        """)
    db.execute("""
        CREATE TABLE IF NOT EXISTS personal_reconciliation.work_map(
          snapshot_key text NOT NULL,old_id bigint NOT NULL,new_id bigint,status text NOT NULL,
          evidence jsonb NOT NULL,PRIMARY KEY(snapshot_key,old_id))
        """)
    db.execute("""
        CREATE TABLE IF NOT EXISTS personal_reconciliation.episode_map(
          snapshot_key text NOT NULL,old_id uuid NOT NULL,new_id uuid,status text NOT NULL,
          evidence jsonb NOT NULL,PRIMARY KEY(snapshot_key,old_id))
        """)
    db.execute("""
        CREATE TABLE IF NOT EXISTS personal_reconciliation.chapter_map(
          snapshot_key text NOT NULL,old_id uuid NOT NULL,new_id uuid,status text NOT NULL,
          evidence jsonb NOT NULL,PRIMARY KEY(snapshot_key,old_id))
        """)
    db.execute("""
        CREATE TABLE IF NOT EXISTS personal_reconciliation.decision(
          snapshot_key text NOT NULL,source_table text NOT NULL,source_key text NOT NULL,
          decision text NOT NULL,reason text NOT NULL,target_refs jsonb NOT NULL,
          PRIMARY KEY(snapshot_key,source_table,source_key))
        """)


def load_rows(source) -> dict[str, list[dict]]:
    result = {}
    for table in TABLES:
        order = sql.SQL(",").join(sql.Identifier(x) for x in KEYS[table])
        query = sql.SQL("SELECT * FROM {} ORDER BY {}").format(sql.Identifier(table), order)
        result[table] = list(source.execute(query).fetchall())
    return result


def validate_users(source, target):
    """Aceita somente rotação de senha para a mesma identidade exata."""
    identity_columns = "id,username,email,display_name,role,created_at"
    left = source.execute(f"SELECT {identity_columns},password_hash FROM app_user ORDER BY id").fetchall()
    right = target.execute(f"SELECT {identity_columns},password_hash FROM app_user ORDER BY id").fetchall()
    left_identity = [{k: v for k, v in row.items() if k != "password_hash"} for row in left]
    right_identity = [{k: v for k, v in row.items() if k != "password_hash"} for row in right]
    if stable_json(left_identity) != stable_json(right_identity):
        raise RuntimeError("Identidades de usuário da V44 final divergem do snapshot V2; reconciliação bloqueada")
    target_by_id = {int(row["id"]): row for row in right}
    password_updates = [row for row in left
                        if row["password_hash"] != target_by_id[int(row["id"])]["password_hash"]]
    return {int(x["id"]) for x in right}, password_updates


def build_maps(source, target, rows):
    work_refs = {int(r["work_id"]) for table in TABLES for r in rows[table]
                 if r.get("work_id") is not None}
    episode_refs = {r["episode_id"] for table in ("episode_progress", "activity_history")
                    for r in rows[table] if r.get("episode_id") is not None}
    chapter_refs = {r["chapter_id"] for table in ("chapter_progress", "activity_history")
                    for r in rows[table] if r.get("chapter_id") is not None}
    episode_refs.update(r["target_id"] for r in rows["progress_sync_event"]
                        if r["media_type"] == "EPISODE")
    chapter_refs.update(r["target_id"] for r in rows["progress_sync_event"]
                        if r["media_type"] == "CHAPTER")
    for item in rows["notification"]:
        match = re.fullmatch(r"/(?:animes|leituras)/.+-(\d+)", item.get("href") or "")
        if match:
            work_refs.add(int(match.group(1)))

    source_episodes = {}
    for item in sorted(episode_refs, key=str):
        row = source.execute("""
            SELECT e.id,s.work_id,s.sort_position season_position,e.sort_position episode_position,
                   e.absolute_number,e.source_page_url
            FROM episode e JOIN season s ON s.id=e.season_id WHERE e.id=%s
            """, (item,)).fetchone()
        if row:
            source_episodes[item] = row
            work_refs.add(int(row["work_id"]))

    source_chapters = {}
    for item in sorted(chapter_refs, key=str):
        row = source.execute("""
            SELECT c.id,e.work_id,e.language,c.sort_position,
                   (SELECT cs.source_url FROM chapter_source cs WHERE cs.chapter_id=c.id
                    AND cs.source_url IS NOT NULL ORDER BY cs.enabled DESC,cs.created_at DESC LIMIT 1) source_url
            FROM chapter c JOIN work_edition e ON e.id=c.edition_id WHERE c.id=%s
            """, (item,)).fetchone()
        if row:
            source_chapters[item] = row
            work_refs.add(int(row["work_id"]))

    work_map = {}
    for old_id in sorted(work_refs):
        identities = source.execute("""
            SELECT provider,external_id FROM external_identifier
            WHERE work_id=%s AND entity_scope='WORK' AND match_status='CONFIRMED'
              AND provider IN ('ANILIST','SUSHI_ANIMES','MANGALIVRE')
            ORDER BY provider,external_id
            """, (old_id,)).fetchall()
        candidates = set()
        for identity in identities:
            candidates.update(int(x["work_id"]) for x in target.execute("""
                SELECT work_id FROM external_identifier
                WHERE provider=%s AND external_id=%s AND entity_scope='WORK'
                  AND match_status='CONFIRMED'
                """, (identity["provider"], identity["external_id"])).fetchall())
        status = "MAPPED" if len(candidates) == 1 else "CONFLICT" if candidates else "UNRESOLVED"
        work_map[old_id] = {
            "new": next(iter(candidates)) if len(candidates) == 1 else None,
            "status": status,
            "evidence": {"identities": identities, "candidates": sorted(candidates)},
        }

    episode_map = {}
    for old_id in sorted(episode_refs, key=str):
        old = source_episodes.get(old_id)
        candidates, method = [], "SOURCE_MISSING"
        new_work = work_map.get(int(old["work_id"]), {}).get("new") if old else None
        if old and new_work is not None and old["source_page_url"]:
            candidates = target.execute("""
                SELECT e.id FROM episode e JOIN season s ON s.id=e.season_id
                WHERE s.work_id=%s AND e.source_page_url=%s
                """, (new_work, old["source_page_url"])).fetchall()
            method = "SOURCE_URL"
        if old and new_work is not None and len(candidates) != 1:
            candidates = target.execute("""
                SELECT e.id FROM episode e JOIN season s ON s.id=e.season_id
                WHERE s.work_id=%s AND s.sort_position=%s AND e.sort_position=%s
                """, (new_work, old["season_position"], old["episode_position"])).fetchall()
            method = "CANONICAL_POSITION"
        new_id = candidates[0]["id"] if len(candidates) == 1 else None
        episode_map[old_id] = {"new": new_id, "status": "MAPPED" if new_id else "UNRESOLVED",
                               "evidence": {"method": method, "candidateCount": len(candidates)}}

    chapter_map = {}
    for old_id in sorted(chapter_refs, key=str):
        old = source_chapters.get(old_id)
        candidates, method = [], "SOURCE_MISSING"
        new_work = work_map.get(int(old["work_id"]), {}).get("new") if old else None
        if old and new_work is not None and old["source_url"]:
            candidates = target.execute("""
                SELECT DISTINCT c.id FROM chapter c JOIN work_edition e ON e.id=c.edition_id
                JOIN chapter_source s ON s.chapter_id=c.id
                WHERE e.work_id=%s AND s.source_url=%s
                """, (new_work, old["source_url"])).fetchall()
            method = "SOURCE_URL"
        if old and new_work is not None and len(candidates) != 1:
            candidates = target.execute("""
                SELECT c.id FROM chapter c JOIN work_edition e ON e.id=c.edition_id
                WHERE e.work_id=%s AND e.language=%s AND c.sort_position=%s
                """, (new_work, old["language"], old["sort_position"])).fetchall()
            method = "EDITION_POSITION"
        new_id = candidates[0]["id"] if len(candidates) == 1 else None
        chapter_map[old_id] = {"new": new_id, "status": "MAPPED" if new_id else "UNRESOLVED",
                               "evidence": {"method": method, "candidateCount": len(candidates)}}
    return work_map, episode_map, chapter_map


def target_work(target, work_id: int):
    return target.execute("SELECT id,slug,media_family,visibility FROM work WHERE id=%s", (work_id,)).fetchone()


def classify(rows, target, users, work_map, episode_map, chapter_map):
    result = []
    restored_requests = set()

    def work_ref(old_id):
        mapped = work_map.get(int(old_id)) if old_id is not None else None
        if not mapped or mapped["status"] != "MAPPED":
            return None, "WORK_UNRESOLVED"
        work = target_work(target, mapped["new"])
        if not work or work["visibility"] != "PUBLISHED":
            return None, "WORK_NOT_PUBLISHED"
        return work, "MAPPED"

    def episode_ref(old_id):
        mapped = episode_map.get(old_id)
        if not mapped or mapped["status"] != "MAPPED":
            return None, "EPISODE_UNRESOLVED"
        unit = target.execute("""
            SELECT e.id,s.work_id,w.visibility FROM episode e JOIN season s ON s.id=e.season_id
            JOIN work w ON w.id=s.work_id WHERE e.id=%s
            """, (mapped["new"],)).fetchone()
        if not unit or unit["visibility"] != "PUBLISHED":
            return None, "EPISODE_WORK_NOT_PUBLISHED"
        return unit, "MAPPED"

    def chapter_ref(old_id):
        mapped = chapter_map.get(old_id)
        if not mapped or mapped["status"] != "MAPPED":
            return None, "CHAPTER_UNRESOLVED"
        unit = target.execute("""
            SELECT c.id,c.edition_id,e.work_id,w.visibility FROM chapter c
            JOIN work_edition e ON e.id=c.edition_id JOIN work w ON w.id=e.work_id WHERE c.id=%s
            """, (mapped["new"],)).fetchone()
        if not unit or unit["visibility"] != "PUBLISHED":
            return None, "CHAPTER_WORK_NOT_PUBLISHED"
        return unit, "MAPPED"

    order = ("content_request", "favorite", "library_entry", "work_follow", "progress", "activity",
             "episode_progress", "chapter_progress", "progress_sync_event", "activity_history",
             "request_history", "request_supporter", "notification")
    for table in order:
        for source_row in rows[table]:
            row = dict(source_row)
            decision, reason, refs = "RESTORE", "STRONG_REFERENCE", {}
            if row.get("user_id") is not None and int(row["user_id"]) not in users:
                decision, reason = "ARCHIVE", "USER_MISSING"
            elif table in {"favorite", "library_entry", "work_follow", "progress", "activity"}:
                work, reason = work_ref(row["work_id"])
                if work:
                    row["work_id"] = work["id"]
                    refs = {"workId": work["id"]}
                else:
                    decision = "ARCHIVE"
            elif table == "content_request":
                if row.get("work_id") is not None:
                    work, reason = work_ref(row["work_id"])
                    if work:
                        row["work_id"] = work["id"]
                        refs = {"workId": work["id"]}
                    else:
                        decision = "ARCHIVE"
                else:
                    reason = "NO_CATALOG_REFERENCE"
                if decision == "RESTORE":
                    restored_requests.add(int(row["id"]))
            elif table == "episode_progress":
                unit, reason = episode_ref(row["episode_id"])
                if unit:
                    row["episode_id"] = unit["id"]
                    refs = {"episodeId": unit["id"], "workId": unit["work_id"]}
                else:
                    decision = "ARCHIVE"
            elif table == "chapter_progress":
                unit, reason = chapter_ref(row["chapter_id"])
                if unit:
                    row["chapter_id"], row["edition_id"] = unit["id"], unit["edition_id"]
                    refs = {"chapterId": unit["id"], "editionId": unit["edition_id"], "workId": unit["work_id"]}
                else:
                    decision = "ARCHIVE"
            elif table == "progress_sync_event":
                if row["media_type"] == "EPISODE":
                    unit, reason = episode_ref(row["target_id"])
                else:
                    unit, reason = chapter_ref(row["target_id"])
                if unit:
                    row["target_id"] = unit["id"]
                    refs = {"targetId": unit["id"], "workId": unit["work_id"]}
                else:
                    decision = "ARCHIVE"
            elif table == "activity_history":
                work, work_reason = work_ref(row["work_id"])
                unit, unit_reason = (episode_ref(row["episode_id"]) if row.get("episode_id")
                                     else chapter_ref(row["chapter_id"]))
                if not work:
                    decision, reason = "ARCHIVE", work_reason
                elif not unit or int(unit["work_id"]) != int(work["id"]):
                    decision, reason = "ARCHIVE", unit_reason if not unit else "UNIT_WORK_MISMATCH"
                else:
                    row["work_id"] = work["id"]
                    if row.get("episode_id"):
                        row["episode_id"] = unit["id"]
                    else:
                        row["chapter_id"], row["edition_id"] = unit["id"], unit["edition_id"]
                    refs = {"workId": work["id"], "unitId": unit["id"]}
            elif table in {"request_history", "request_supporter"}:
                if int(row["request_id"]) not in restored_requests:
                    decision, reason = "ARCHIVE", "REQUEST_NOT_RESTORED"
                else:
                    reason, refs = "REQUEST_EXACT_ID", {"requestId": row["request_id"]}
            elif table == "notification":
                href = row.get("href") or ""
                match = re.fullmatch(r"/(animes|leituras)/.+-(\d+)", href)
                if match:
                    work, reason = work_ref(int(match.group(2)))
                    expected = "ANIMATION" if match.group(1) == "animes" else "READING"
                    if work and work["media_family"] == expected:
                        row["href"] = f"/{match.group(1)}/{work['slug']}"
                        refs = {"workId": work["id"]}
                    else:
                        decision = "ARCHIVE"
                        if work:
                            reason = "NOTIFICATION_MEDIA_MISMATCH"
                elif href == "/calendario" or href.startswith("/conta?") or href.startswith("/explorar?"):
                    reason = "NON_CATALOG_ROUTE"
                else:
                    decision, reason = "ARCHIVE", "NOTIFICATION_ROUTE_UNSAFE"
            result.append({"table": table, "key": row_key(table, source_row), "source": source_row,
                           "target": row, "decision": decision, "reason": reason, "refs": refs})
    return result


def upsert_audit(target, snapshot, decisions, work_map, episode_map, chapter_map):
    for item in decisions:
        raw = stable_json(item["source"])
        target.execute("""
            INSERT INTO personal_reconciliation.snapshot_row
              (snapshot_key,source_table,source_key,row_data,row_sha256)
            VALUES (%s,%s,%s,%s,%s) ON CONFLICT(snapshot_key,source_table,source_key) DO UPDATE SET
              row_data=EXCLUDED.row_data,row_sha256=EXCLUDED.row_sha256
            """, (snapshot, item["table"], item["key"], jsonb(item["source"]),
                  hashlib.sha256(raw.encode()).hexdigest()))
        target.execute("""
            INSERT INTO personal_reconciliation.decision
              (snapshot_key,source_table,source_key,decision,reason,target_refs)
            VALUES (%s,%s,%s,%s,%s,%s) ON CONFLICT(snapshot_key,source_table,source_key) DO UPDATE SET
              decision=EXCLUDED.decision,reason=EXCLUDED.reason,target_refs=EXCLUDED.target_refs
            """, (snapshot, item["table"], item["key"], item["decision"], item["reason"], jsonb(item["refs"])))
    for table, mapping, old_col, new_col in (
        ("work_map", work_map, "old_id", "new_id"),
        ("episode_map", episode_map, "old_id", "new_id"),
        ("chapter_map", chapter_map, "old_id", "new_id"),
    ):
        for old_id, value in mapping.items():
            target.execute(sql.SQL("""
                INSERT INTO personal_reconciliation.{}(snapshot_key,{}, {},status,evidence)
                VALUES (%s,%s,%s,%s,%s) ON CONFLICT(snapshot_key,{}) DO UPDATE SET
                  {}=EXCLUDED.{},status=EXCLUDED.status,evidence=EXCLUDED.evidence
                """).format(*(sql.Identifier(x) for x in (table, old_col, new_col, old_col, new_col, new_col))),
                (snapshot, old_id, value["new"], value["status"], jsonb(value["evidence"])))


def insert_row(target, table: str, row: dict) -> bool:
    available = {x["column_name"] for x in target.execute("""
        SELECT column_name FROM information_schema.columns
        WHERE table_schema='public' AND table_name=%s
        """, (table,)).fetchall()}
    values = {k: v for k, v in row.items() if k in available}
    columns = list(values)
    query = sql.SQL("INSERT INTO {} ({}) VALUES ({}) ON CONFLICT DO NOTHING").format(
        sql.Identifier(table), sql.SQL(",").join(map(sql.Identifier, columns)),
        sql.SQL(",").join(sql.Placeholder() for _ in columns))
    return target.execute(query, tuple(values[x] for x in columns)).rowcount == 1


def sync_sequences(target):
    for table in SERIAL_TABLES:
        sequence = target.execute("SELECT pg_get_serial_sequence(%s,'id') sequence", (table,)).fetchone()["sequence"]
        if sequence:
            target.execute(sql.SQL("SELECT setval(%s,COALESCE((SELECT max(id) FROM {}),1),true)").format(
                sql.Identifier(table)), (sequence,))


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("--source-db-url", required=True)
    parser.add_argument("--target-db-url", required=True)
    parser.add_argument("--snapshot-key", default="v44-final-20261128-174623")
    parser.add_argument("--apply", action="store_true")
    args = parser.parse_args()
    if args.source_db_url == args.target_db_url or not isolated(args.target_db_url):
        parser.error("origem e destino devem ser diferentes e o destino deve ser isolado")

    with psycopg.connect(args.source_db_url, row_factory=dict_row) as source, \
         psycopg.connect(args.target_db_url, row_factory=dict_row) as target:
        source.execute("SET TRANSACTION READ ONLY")
        create_audit_tables(target)
        users, password_updates = validate_users(source, target)
        rows = load_rows(source)
        work_map, episode_map, chapter_map = build_maps(source, target, rows)
        archived_episode_ids = {
            row["old_episode_id"] for row in target.execute(
                "SELECT old_episode_id FROM catalog_reset_archive.personal_episode_id_map"
            ).fetchall()
        }
        new_episode_refs = [
            {
                "oldEpisodeId": str(old_id),
                "status": value["status"],
                "newEpisodeId": str(value["new"]) if value["new"] else None,
                "evidence": value["evidence"],
            }
            for old_id, value in sorted(episode_map.items(), key=lambda item: str(item[0]))
            if old_id not in archived_episode_ids
        ]
        decisions = classify(rows, target, users, work_map, episode_map, chapter_map)
        upsert_audit(target, args.snapshot_key, decisions, work_map, episode_map, chapter_map)
        inserted = 0
        updated_passwords = 0
        if args.apply:
            for user in password_updates:
                updated_passwords += target.execute(
                    "UPDATE app_user SET password_hash=%s WHERE id=%s AND password_hash IS DISTINCT FROM %s",
                    (user["password_hash"], user["id"], user["password_hash"]),
                ).rowcount
            for item in decisions:
                if item["decision"] == "RESTORE":
                    inserted += insert_row(target, item["table"], item["target"])
            sync_sequences(target)
            target.commit()
        else:
            target.rollback()

    decision_counts = Counter(x["decision"] for x in decisions)
    reason_counts = Counter(x["reason"] for x in decisions if x["decision"] == "ARCHIVE")
    table_counts = defaultdict(Counter)
    for item in decisions:
        table_counts[item["table"]][item["decision"]] += 1
    summary = {
        "snapshot": args.snapshot_key,
        "sourceRows": len(decisions),
        "decisions": dict(sorted(decision_counts.items())),
        "archiveReasons": dict(sorted(reason_counts.items())),
        "byTable": {k: dict(sorted(v.items())) for k, v in sorted(table_counts.items())},
        "maps": {
            "works": Counter(x["status"] for x in work_map.values()),
            "episodes": Counter(x["status"] for x in episode_map.values()),
            "chapters": Counter(x["status"] for x in chapter_map.values()),
        },
        "newEpisodeReferences": new_episode_refs,
        "inserted": inserted,
        "passwordHashesUpdated": updated_passwords,
        "passwordHashesPending": len(password_updates),
        "applied": args.apply,
    }
    print(json.dumps(summary, ensure_ascii=False, indent=2, default=json_value))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
