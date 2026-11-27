#!/usr/bin/env python3
"""Publica somente obras verificadas e com conteúdo no banco V2 isolado."""

from __future__ import annotations

import argparse
import json
import re
from urllib.parse import urlparse

import psycopg
from psycopg.rows import dict_row
from psycopg.types.json import Jsonb

ATTESTATION = "operator-attestation-2026-11-25"


def isolated(url: str) -> bool:
    name = urlparse(url).path.rsplit("/", 1)[-1].lower()
    return any(x in {"homolog", "isolated", "reset"} for x in re.split(r"[_-]+", name))


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("--db-url", required=True)
    parser.add_argument("--apply", action="store_true")
    parser.add_argument("--isolated-rebuild", action="store_true")
    parser.add_argument("--operator-attestation-reference", default="")
    args = parser.parse_args()
    if not isolated(args.db_url):
        parser.error("o destino deve ser isolado")
    if args.apply and (not args.isolated_rebuild or args.operator_attestation_reference != ATTESTATION):
        parser.error("publicação exige escopo isolado e declaração operacional exata")

    with psycopg.connect(args.db_url, row_factory=dict_row) as db:
        eligible = db.execute("""
            SELECT w.id,w.media_family FROM work w
            WHERE w.visibility='DRAFT' AND w.merged_into_id IS NULL
              AND NOT EXISTS(SELECT 1 FROM external_identifier bad WHERE bad.work_id=w.id
                             AND bad.match_status IN ('AMBIGUOUS','REVIEW','REJECTED'))
              AND ((w.media_family='ANIMATION'
                    AND EXISTS(SELECT 1 FROM external_identifier a WHERE a.work_id=w.id
                               AND a.provider='ANILIST' AND a.entity_scope='WORK' AND a.match_status='CONFIRMED')
                    AND EXISTS(SELECT 1 FROM external_identifier s WHERE s.work_id=w.id
                               AND s.provider='SUSHI_ANIMES' AND s.entity_scope='WORK' AND s.match_status='CONFIRMED')
                    AND EXISTS(SELECT 1 FROM season se JOIN episode e ON e.season_id=se.id
                               JOIN episode_source es ON es.episode_id=e.id
                               WHERE se.work_id=w.id AND es.enabled AND es.provider='Sushi Animes'))
                OR (w.media_family='READING'
                    AND EXISTS(SELECT 1 FROM external_identifier m WHERE m.work_id=w.id
                               AND m.provider='MANGALIVRE' AND m.entity_scope='WORK' AND m.match_status='CONFIRMED')
                    AND EXISTS(SELECT 1 FROM work_edition ed JOIN chapter c ON c.edition_id=ed.id
                               JOIN chapter_source cs ON cs.chapter_id=c.id
                               WHERE ed.work_id=w.id AND cs.enabled AND cs.provider='Manga Livre')))
            ORDER BY w.media_family,w.id
            """).fetchall()
        summary = {
            "eligibleAnimation": sum(x["media_family"] == "ANIMATION" for x in eligible),
            "eligibleReading": sum(x["media_family"] == "READING" for x in eligible),
            "eligibleTotal": len(eligible),
        }
        if args.apply and eligible:
            ids = [x["id"] for x in eligible]
            db.execute("UPDATE work SET visibility='PUBLISHED',updated_at=now() WHERE id=ANY(%s)", (ids,))
            db.execute("UPDATE season SET visibility='PUBLISHED' WHERE work_id=ANY(%s) AND visibility='DRAFT'", (ids,))
            db.execute("INSERT INTO catalog_audit_event(action,after_data) VALUES ('V2_VERIFIED_PUBLICATION',%s)",
                       (Jsonb(summary),))
            db.commit()
        else:
            db.rollback()
    print(json.dumps({**summary, "applied": args.apply}, ensure_ascii=False, indent=2))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
