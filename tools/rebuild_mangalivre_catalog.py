#!/usr/bin/env python3
"""Reconstrói fichas canônicas MangaLivre confirmadas em banco isolado.

É uma migração editorial única: o provedor não cria obras durante a sincronização normal.
Capítulos e fontes não são copiados do legado; serão reconstruídos pela API autorizada.
"""

from __future__ import annotations

import argparse
import json
import re
import uuid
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
        parser.error("origem e destino devem ser diferentes")
    if not isolated(args.target_db_url):
        parser.error("destino deve conter homolog, isolated ou reset")
    if args.apply and (not args.isolated_rebuild
                       or args.operator_attestation_reference != ATTESTATION):
        parser.error("--apply exige escopo isolado e declaração operacional exata")

    with psycopg.connect(args.source_db_url, row_factory=dict_row) as source:
        rows = source.execute("""
            SELECT w.*,m.external_id AS mangalivre_id,
                   (SELECT a.external_id FROM external_identifier a
                    WHERE a.work_id=w.id AND a.provider='ANILIST'
                      AND a.entity_scope='WORK' AND a.match_status='CONFIRMED'
                    ORDER BY a.external_id LIMIT 1) AS anilist_id
            FROM external_identifier m
            JOIN work w ON w.id=m.work_id
            WHERE m.provider='MANGALIVRE' AND m.entity_scope='WORK'
              AND m.match_status='CONFIRMED' AND w.media_family='READING'
              AND w.merged_into_id IS NULL
            ORDER BY w.id,m.external_id
            """).fetchall()

    counts = {"source": len(rows), "created": 0, "reusedByIdentity": 0,
              "unchanged": 0, "rejected": 0, "editions": 0,
              "mappedAniList": 0}
    with psycopg.connect(args.target_db_url, row_factory=dict_row) as target:
        target.execute("CREATE SCHEMA IF NOT EXISTS catalog_reset_archive")
        target.execute("""
            CREATE TABLE IF NOT EXISTS catalog_reset_archive.work_id_map(
              provider text NOT NULL,old_work_id bigint NOT NULL,new_work_id bigint NOT NULL,
              external_id text NOT NULL,anilist_id text,status text NOT NULL,
              created_at timestamptz NOT NULL DEFAULT now(),
              PRIMARY KEY(provider,old_work_id,external_id))
            """)
        target.execute("""
            CREATE TABLE IF NOT EXISTS catalog_reset_archive.edition_id_map(
              provider text NOT NULL,old_work_id bigint NOT NULL,new_work_id bigint NOT NULL,
              new_edition_id uuid NOT NULL,created_at timestamptz NOT NULL DEFAULT now(),
              PRIMARY KEY(provider,old_work_id))
            """)
        for row in rows:
            existing_ml = target.execute("""
                SELECT work_id FROM external_identifier
                WHERE provider='MANGALIVRE' AND external_id=%s
                  AND entity_scope='WORK' AND match_status='CONFIRMED'
                """, (row["mangalivre_id"],)).fetchone()
            if existing_ml:
                counts["unchanged"] += 1
                continue

            anilist_id = int(row["anilist_id"]) if row["anilist_id"] else None
            by_anilist = None
            if anilist_id:
                by_anilist = target.execute("""
                    SELECT x.work_id,w.media_family FROM external_identifier x
                    JOIN work w ON w.id=x.work_id
                    WHERE x.provider='ANILIST' AND x.external_id=%s
                      AND x.entity_scope='WORK' AND x.match_status='CONFIRMED'
                    """, (str(anilist_id),)).fetchone()
                if by_anilist and by_anilist["media_family"] != "READING":
                    counts["rejected"] += 1
                    continue

            if anilist_id:
                counts["mappedAniList"] += 1
            if by_anilist:
                counts["reusedByIdentity"] += 1

            new_id = int(by_anilist["work_id"]) if by_anilist else (
                anilist_id if anilist_id is not None else int(row["id"]))
            occupied = target.execute("SELECT media_family FROM work WHERE id=%s", (new_id,)).fetchone()
            # Um ID numérico nunca prova identidade. Só reutilizamos uma obra existente
            # quando a correspondência veio do identificador AniList confirmado acima.
            if occupied and not by_anilist:
                next_row = target.execute("""
                    SELECT GREATEST(COALESCE(MAX(id) FILTER(WHERE id>=920000000),919999999)+1,
                                    920000000) AS id FROM work
                    """).fetchone()
                new_id = int(next_row["id"])
                occupied = target.execute(
                    "SELECT media_family FROM work WHERE id=%s", (new_id,)
                ).fetchone()
                if occupied:
                    raise RuntimeError(f"ID alternativo inesperadamente ocupado: {new_id}")

            public_id = uuid.uuid5(
                uuid.NAMESPACE_URL,
                f"https://nekoflow.local/mangalivre/work/{row['mangalivre_id']}",
            )
            slug = row["slug"]
            if target.execute("SELECT 1 FROM work WHERE slug=%s", (slug,)).fetchone():
                slug = f"{slug}-manga-{row['mangalivre_id']}"

            if not by_anilist and args.apply:
                target.execute("""
                    INSERT INTO work(id,public_id,kind,title,alt_titles,cover,banner,webtoon,year,
                      total_units,available_units,airing_status,popularity,slug,media_family,
                      work_format,reading_category,presentation_format,original_language,
                      origin_country,synopsis_short,synopsis_full,synopsis_source,
                      synopsis_language,story_status,visibility,original_release_date,
                      content_rating,created_at,updated_at)
                    VALUES (%s,%s,%s,%s,%s,%s,%s,%s,%s,%s,0,%s,%s,%s,'READING',%s,%s,%s,%s,
                      %s,%s,%s,%s,%s,%s,'DRAFT',%s,%s,%s,%s)
                    """, (new_id,public_id,row["kind"],row["title"],row["alt_titles"],
                          row["cover"],row["banner"],row["webtoon"],row["year"],row["total_units"],
                          row["airing_status"],row["popularity"],slug,row["work_format"],
                          row["reading_category"],row["presentation_format"],row["original_language"],
                          row["origin_country"],row["synopsis_short"],row["synopsis_full"],
                          row["synopsis_source"],row["synopsis_language"],row["story_status"],
                          row["original_release_date"],row["content_rating"],row["created_at"],
                          row["updated_at"]))
                counts["created"] += 1
            elif not by_anilist:
                counts["created"] += 1

            if args.apply:
                target.execute("""
                    INSERT INTO external_identifier(work_id,provider,external_id,entity_scope,
                                                    match_status,verified_at,review_reason)
                    VALUES (%s,'MANGALIVRE',%s,'WORK','CONFIRMED',now(),
                            'Identidade confirmada migrada da V44 para reconstrução V2.')
                    ON CONFLICT(provider,external_id,work_id) DO NOTHING
                    """, (new_id,row["mangalivre_id"]))
                if anilist_id:
                    target.execute("""
                        INSERT INTO external_identifier(work_id,provider,external_id,entity_scope,
                                                        match_status,verified_at,review_reason)
                        VALUES (%s,'ANILIST',%s,'WORK','CONFIRMED',now(),
                                'Identidade de leitura confirmada migrada da V44.')
                        ON CONFLICT(provider,external_id,work_id) DO NOTHING
                        """, (new_id,str(anilist_id)))
                target.execute("""
                    INSERT INTO work_title(work_id,title,title_norm,title_type,language)
                    VALUES (%s,%s,lower(%s),'PRIMARY','pt-BR') ON CONFLICT DO NOTHING
                    """, (new_id,row["title"],row["title"]))
                proposed_edition_id = uuid.uuid5(uuid.NAMESPACE_URL,
                    f"https://nekoflow.local/mangalivre/edition/{row['mangalivre_id']}")
                edition_exists = target.execute("""
                    SELECT 1 FROM work_edition
                    WHERE work_id=%s AND name='Português — Manga Livre' AND language='pt-BR'
                    """, (new_id,)).fetchone()
                edition_id = target.execute("""
                    INSERT INTO work_edition(id,work_id,name,language,is_original,
                                             reading_mode,reading_direction)
                    VALUES (%s,%s,'Português — Manga Livre','pt-BR',FALSE,'VERTICAL','LTR')
                    ON CONFLICT(work_id,name,language) DO UPDATE SET
                      reading_mode=EXCLUDED.reading_mode,
                      reading_direction=EXCLUDED.reading_direction
                    RETURNING id
                    """, (proposed_edition_id,new_id)).fetchone()["id"]
                if not edition_exists:
                    counts["editions"] += 1
            else:
                existing_edition = target.execute("""
                    SELECT 1 FROM work_edition
                    WHERE work_id=%s AND name='Português — Manga Livre' AND language='pt-BR'
                    """, (new_id,)).fetchone()
                if not existing_edition:
                    counts["editions"] += 1

            if args.apply:
                target.execute("""
                    INSERT INTO catalog_reset_archive.work_id_map(
                      provider,old_work_id,new_work_id,external_id,anilist_id,status)
                    VALUES ('MANGALIVRE',%s,%s,%s,%s,'CONFIRMED') ON CONFLICT DO NOTHING
                    """, (row["id"],new_id,row["mangalivre_id"],row["anilist_id"]))
                target.execute("""
                    INSERT INTO catalog_reset_archive.edition_id_map(
                      provider,old_work_id,new_work_id,new_edition_id)
                    VALUES ('MANGALIVRE',%s,%s,%s) ON CONFLICT DO NOTHING
                    """, (row["id"],new_id,edition_id))

        if args.apply:
            target.execute("""
                INSERT INTO catalog_audit_event(action,after_data)
                VALUES ('MANGALIVRE_V2_REBUILD',%s)
                """, (Jsonb(counts),))
            target.commit()
        else:
            target.rollback()
    print(json.dumps({**counts,"applied":args.apply}, indent=2, ensure_ascii=False))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
