#!/usr/bin/env python3
"""Prepara mapas de restauração pessoal sem qualquer correspondência por título."""

from __future__ import annotations

import argparse
import json
import re
from urllib.parse import urlparse

import psycopg
from psycopg.rows import dict_row
from psycopg.types.json import Jsonb


def isolated(url: str) -> bool:
    database = urlparse(url).path.rsplit("/", 1)[-1].lower()
    return any(x in {"homolog", "isolated", "reset"} for x in re.split(r"[_-]+", database))


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("--source-db-url", required=True)
    parser.add_argument("--target-db-url", required=True)
    parser.add_argument("--apply", action="store_true")
    args = parser.parse_args()
    if args.source_db_url == args.target_db_url or not isolated(args.target_db_url):
        parser.error("origem e destino devem ser diferentes e o destino deve ser isolado")

    with psycopg.connect(args.source_db_url, row_factory=dict_row) as source, \
         psycopg.connect(args.target_db_url, row_factory=dict_row) as target:
        target.execute("CREATE SCHEMA IF NOT EXISTS catalog_reset_archive")
        target.execute("""
            CREATE TABLE IF NOT EXISTS catalog_reset_archive.personal_work_id_map(
              old_work_id bigint PRIMARY KEY,new_work_id bigint,status text NOT NULL,evidence jsonb NOT NULL)
            """)
        target.execute("""
            CREATE TABLE IF NOT EXISTS catalog_reset_archive.personal_episode_id_map(
              old_episode_id uuid PRIMARY KEY,new_episode_id uuid,status text NOT NULL,evidence jsonb NOT NULL)
            """)
        target.execute("""
            CREATE TABLE IF NOT EXISTS catalog_reset_archive.personal_chapter_id_map(
              old_chapter_id uuid PRIMARY KEY,new_chapter_id uuid,status text NOT NULL,evidence jsonb NOT NULL)
            """)

        direct = target.execute("""
            SELECT DISTINCT (row_data->>'work_id')::bigint id
            FROM catalog_reset_archive.personal_state
            WHERE row_data ? 'work_id' AND row_data->>'work_id' ~ '^[0-9]+$'
            """).fetchall()
        episode_ids = target.execute("""
            SELECT DISTINCT (row_data->>'episode_id')::uuid id
            FROM catalog_reset_archive.personal_state
            WHERE row_data ? 'episode_id' AND NULLIF(row_data->>'episode_id','') IS NOT NULL
            """).fetchall()
        chapter_ids = target.execute("""
            SELECT DISTINCT (row_data->>'chapter_id')::uuid id
            FROM catalog_reset_archive.personal_state
            WHERE row_data ? 'chapter_id' AND NULLIF(row_data->>'chapter_id','') IS NOT NULL
            """).fetchall()

        old_work_ids = {int(x["id"]) for x in direct}
        episodes = []
        for item in episode_ids:
            row = source.execute("""
                SELECT e.id,s.work_id,s.sort_position season_position,e.sort_position episode_position,
                       e.absolute_number,e.source_page_url
                FROM episode e JOIN season s ON s.id=e.season_id WHERE e.id=%s
                """, (item["id"],)).fetchone()
            if row:
                episodes.append(row)
                old_work_ids.add(int(row["work_id"]))
        chapters = []
        for item in chapter_ids:
            row = source.execute("""
                SELECT c.id,e.work_id,e.language,c.sort_position,
                       (SELECT cs.source_url FROM chapter_source cs WHERE cs.chapter_id=c.id
                        AND cs.source_url IS NOT NULL ORDER BY cs.enabled DESC,cs.created_at DESC LIMIT 1) source_url
                FROM chapter c JOIN work_edition e ON e.id=c.edition_id WHERE c.id=%s
                """, (item["id"],)).fetchone()
            if row:
                chapters.append(row)
                old_work_ids.add(int(row["work_id"]))

        work_map: dict[int, int | None] = {}
        counts = {"worksMapped": 0, "worksUnresolved": 0, "worksConflict": 0,
                  "episodesMapped": 0, "episodesUnresolved": 0,
                  "chaptersMapped": 0, "chaptersUnresolved": 0}
        for old_id in sorted(old_work_ids):
            identities = source.execute("""
                SELECT provider,external_id FROM external_identifier
                WHERE work_id=%s AND entity_scope='WORK' AND match_status='CONFIRMED'
                  AND provider IN ('ANILIST','SUSHI_ANIMES','MANGALIVRE')
                ORDER BY provider,external_id
                """, (old_id,)).fetchall()
            candidates: set[int] = set()
            for identity in identities:
                candidates.update(int(x["work_id"]) for x in target.execute("""
                    SELECT work_id FROM external_identifier
                    WHERE provider=%s AND external_id=%s AND entity_scope='WORK'
                      AND match_status='CONFIRMED'
                    """, (identity["provider"], identity["external_id"])).fetchall())
            status = "MAPPED" if len(candidates) == 1 else "CONFLICT" if len(candidates) > 1 else "UNRESOLVED"
            new_id = next(iter(candidates)) if len(candidates) == 1 else None
            work_map[old_id] = new_id
            counts["worksMapped" if status == "MAPPED" else
                   "worksConflict" if status == "CONFLICT" else "worksUnresolved"] += 1
            target.execute("""
                INSERT INTO catalog_reset_archive.personal_work_id_map(old_work_id,new_work_id,status,evidence)
                VALUES (%s,%s,%s,%s) ON CONFLICT(old_work_id) DO UPDATE SET
                  new_work_id=EXCLUDED.new_work_id,status=EXCLUDED.status,evidence=EXCLUDED.evidence
                """, (old_id, new_id, status, Jsonb({"identities": identities, "candidates": sorted(candidates)})))

        for old in episodes:
            new_work = work_map.get(int(old["work_id"]))
            candidates = []
            evidence = "NONE"
            if new_work is not None and old["source_page_url"]:
                candidates = target.execute("""
                    SELECT e.id FROM episode e JOIN season s ON s.id=e.season_id
                    WHERE s.work_id=%s AND e.source_page_url=%s
                    """, (new_work, old["source_page_url"])).fetchall()
                evidence = "SOURCE_URL"
            if new_work is not None and len(candidates) != 1:
                candidates = target.execute("""
                    SELECT e.id FROM episode e JOIN season s ON s.id=e.season_id
                    WHERE s.work_id=%s AND s.sort_position=%s AND e.sort_position=%s
                    """, (new_work, old["season_position"], old["episode_position"])).fetchall()
                evidence = "CANONICAL_POSITION"
            new_id = candidates[0]["id"] if len(candidates) == 1 else None
            status = "MAPPED" if new_id else "UNRESOLVED"
            counts["episodesMapped" if new_id else "episodesUnresolved"] += 1
            target.execute("""
                INSERT INTO catalog_reset_archive.personal_episode_id_map(old_episode_id,new_episode_id,status,evidence)
                VALUES (%s,%s,%s,%s) ON CONFLICT(old_episode_id) DO UPDATE SET
                  new_episode_id=EXCLUDED.new_episode_id,status=EXCLUDED.status,evidence=EXCLUDED.evidence
                """, (old["id"], new_id, status, Jsonb({"method": evidence, "candidateCount": len(candidates)})))

        for old in chapters:
            new_work = work_map.get(int(old["work_id"]))
            candidates = []
            evidence = "NONE"
            if new_work is not None and old["source_url"]:
                candidates = target.execute("""
                    SELECT DISTINCT c.id FROM chapter c JOIN work_edition e ON e.id=c.edition_id
                    JOIN chapter_source s ON s.chapter_id=c.id
                    WHERE e.work_id=%s AND s.source_url=%s
                    """, (new_work, old["source_url"])).fetchall()
                evidence = "SOURCE_URL"
            if new_work is not None and len(candidates) != 1:
                candidates = target.execute("""
                    SELECT c.id FROM chapter c JOIN work_edition e ON e.id=c.edition_id
                    WHERE e.work_id=%s AND e.language=%s AND c.sort_position=%s
                    """, (new_work, old["language"], old["sort_position"])).fetchall()
                evidence = "EDITION_POSITION"
            new_id = candidates[0]["id"] if len(candidates) == 1 else None
            status = "MAPPED" if new_id else "UNRESOLVED"
            counts["chaptersMapped" if new_id else "chaptersUnresolved"] += 1
            target.execute("""
                INSERT INTO catalog_reset_archive.personal_chapter_id_map(old_chapter_id,new_chapter_id,status,evidence)
                VALUES (%s,%s,%s,%s) ON CONFLICT(old_chapter_id) DO UPDATE SET
                  new_chapter_id=EXCLUDED.new_chapter_id,status=EXCLUDED.status,evidence=EXCLUDED.evidence
                """, (old["id"], new_id, status, Jsonb({"method": evidence, "candidateCount": len(candidates)})))

        if args.apply:
            target.commit()
        else:
            target.rollback()
    print(json.dumps({**counts, "applied": args.apply}, ensure_ascii=False, indent=2))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
