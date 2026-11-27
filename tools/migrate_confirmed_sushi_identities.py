#!/usr/bin/env python3
"""Migra somente vínculos Sushi/AniList já confirmados para uma homologação isolada."""

from __future__ import annotations

import argparse
import json
import re
from urllib.parse import urlparse

import psycopg
from psycopg.rows import dict_row
from psycopg.types.json import Jsonb


ATTESTATION = "operator-attestation-2026-11-25"


def isolated(db_url: str) -> bool:
    database = urlparse(db_url).path.rsplit("/", 1)[-1].lower()
    return any(part in {"homolog", "isolated", "reset"}
               for part in re.split(r"[_-]+", database))


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("--source-db-url", required=True)
    parser.add_argument("--target-db-url", required=True)
    parser.add_argument("--apply", action="store_true")
    parser.add_argument("--isolated-rebuild", action="store_true")
    parser.add_argument("--operator-attestation-reference", default="")
    args = parser.parse_args()
    if args.source_db_url == args.target_db_url:
        parser.error("origem e destino devem ser bancos diferentes")
    if not isolated(args.target_db_url):
        parser.error("o destino deve ser um banco homolog, isolated ou reset")
    if args.apply and (not args.isolated_rebuild
                       or args.operator_attestation_reference != ATTESTATION):
        parser.error("--apply exige reconstrução isolada e a declaração operacional exata")

    with psycopg.connect(args.source_db_url, row_factory=dict_row) as source:
        pairs = source.execute("""
            SELECT DISTINCT a.external_id AS anilist_id,s.external_id AS sushi_id
            FROM external_identifier a
            JOIN external_identifier s ON s.work_id=a.work_id
            WHERE a.provider='ANILIST' AND a.entity_scope='WORK'
              AND a.match_status='CONFIRMED'
              AND s.provider='SUSHI_ANIMES' AND s.entity_scope='WORK'
              AND s.match_status='CONFIRMED'
            ORDER BY a.external_id,s.external_id
            """).fetchall()

    inserted = 0
    eligible = 0
    with psycopg.connect(args.target_db_url, row_factory=dict_row) as target:
        for pair in pairs:
            work = target.execute("""
                SELECT work_id FROM external_identifier
                WHERE provider='ANILIST' AND external_id=%s
                  AND entity_scope='WORK' AND match_status='CONFIRMED'
                """, (pair["anilist_id"],)).fetchone()
            if work is None:
                continue
            eligible += 1
            if args.apply:
                inserted += target.execute("""
                    INSERT INTO external_identifier(
                        work_id,provider,external_id,entity_scope,match_status,verified_at,review_reason)
                    VALUES (%s,'SUSHI_ANIMES',%s,'WORK','CONFIRMED',now(),
                            'Vínculo confirmado migrado da base V44 anterior.')
                    ON CONFLICT(provider,external_id,work_id) DO NOTHING
                    """, (work["work_id"], pair["sushi_id"])).rowcount
        if args.apply:
            target.execute("""
                INSERT INTO catalog_audit_event(action,after_data)
                VALUES ('SUSHI_IDENTITY_MIGRATION',%s)
                """, (Jsonb({"sourcePairs": len(pairs), "eligible": eligible,
                              "inserted": inserted}),))
            target.commit()
        else:
            target.rollback()
    print(json.dumps({"sourcePairs": len(pairs), "eligible": eligible,
                      "inserted": inserted, "applied": args.apply}, indent=2))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
