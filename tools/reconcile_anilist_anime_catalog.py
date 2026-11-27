#!/usr/bin/env python3
"""Reconcilia um inventario AniList ANIME com o catalogo NekoFlow.

Por seguranca, a execucao e somente simulada sem ``--apply``. Obras oficiais sem
fonte entram como DRAFT; obras de provedores so recebem um ID AniList quando um
titulo oficial e unico, o ano e compativel e o formato nao conflita.
"""

from __future__ import annotations

import argparse
import html
import json
import re
import unicodedata
import uuid
from collections import defaultdict
from datetime import date
from pathlib import Path
from urllib.parse import urlparse

import psycopg
from psycopg.types.json import Jsonb
from psycopg.rows import dict_row


SOURCE_PROVIDERS = ["SUSHI_ANIMES"]
OPERATOR_ATTESTATION_REFERENCE = "operator-attestation-2026-11-25"
FORMAT = {
    "TV": "TV",
    "TV_SHORT": "TV",
    "MOVIE": "MOVIE",
    "ONA": "ONA",
    "OVA": "OVA",
    "SPECIAL": "SPECIAL",
    "MUSIC": "SPECIAL",
}
FORMAT_ACCEPTED = {
    "TV": {"TV", "SERIES"},
    "TV_SHORT": {"TV", "SERIES"},
    "MOVIE": {"MOVIE"},
    "ONA": {"ONA"},
    "OVA": {"OVA"},
    "SPECIAL": {"SPECIAL"},
    "MUSIC": {"SPECIAL"},
}
STORY_STATUS = {
    "RELEASING": "ONGOING",
    "FINISHED": "COMPLETED",
    "NOT_YET_RELEASED": "UPCOMING",
    "CANCELLED": "CANCELLED",
    "HIATUS": "HIATUS",
}
AIRING_STATUS = {
    "RELEASING": "Em lançamento",
    "FINISHED": "Completo",
    "NOT_YET_RELEASED": "Em breve",
    "CANCELLED": "Cancelado",
    "HIATUS": "Em hiato",
}


def norm(value: str | None) -> str:
    if not value:
        return ""
    text = unicodedata.normalize("NFKD", value)
    text = "".join(char for char in text if not unicodedata.combining(char)).lower()
    return re.sub(r"[^a-z0-9]+", " ", text).strip()


def slug(value: str, anilist_id: int) -> str:
    return (norm(value).replace(" ", "-") or "anime")[:300] + f"-{anilist_id}"


def title_values(item: dict) -> set[str]:
    values = set(item.get("synonyms") or [])
    values.update(value for value in (item.get("title") or {}).values() if value)
    return {value.strip() for value in values if value and value.strip()}


def comparable_titles(item: dict) -> set[str]:
    return {norm(value) for value in title_values(item) if norm(value)}


def start_year(item: dict) -> int | None:
    return (item.get("startDate") or {}).get("year") or item.get("seasonYear")


def iso_date(value: dict | None) -> date | None:
    if not value or not value.get("year") or not value.get("month") or not value.get("day"):
        return None
    try:
        return date(int(value["year"]), int(value["month"]), int(value["day"]))
    except ValueError:
        return None


def clean_description(value: str | None) -> str | None:
    if not value:
        return None
    text = re.sub(r"(?i)<br\s*/?>", "\n", value)
    text = re.sub(r"<[^>]+>", "", text)
    text = html.unescape(text).replace("\r", "")
    text = re.sub(r"[ \t]+\n", "\n", text)
    text = re.sub(r"\n{3,}", "\n\n", text).strip()
    return text or None


def country_language(country: str | None) -> str | None:
    return {"JP": "ja", "KR": "ko", "CN": "zh", "TW": "zh", "US": "en"}.get(country or "")


def isolated_database(db_url: str) -> bool:
    database = urlparse(db_url).path.rsplit("/", 1)[-1].lower()
    return any(token in {"homolog", "isolated", "reset"}
               for token in re.split(r"[_-]+", database))


def validate_apply_scope(args: argparse.Namespace, parser: argparse.ArgumentParser) -> None:
    if not args.apply:
        return
    if not args.provider_approved:
        parser.error("--apply exige --provider-approved")
    if not args.isolated_rebuild:
        parser.error("--apply exige --isolated-rebuild")
    if args.operator_attestation_reference != OPERATOR_ATTESTATION_REFERENCE:
        parser.error("--apply exige a referência exata da declaração operacional")
    if not isolated_database(args.db_url):
        parser.error("--apply só pode usar banco com marcador homolog, isolated ou reset")


def safe_provider_links(cursor, media: list[dict], existing: dict[int, int]) -> list[tuple[int, int]]:
    title_index: dict[str, set[int]] = defaultdict(set)
    by_id = {int(item["id"]): item for item in media}
    for item in media:
        for value in comparable_titles(item):
            title_index[value].add(int(item["id"]))
    cursor.execute(
        """
        SELECT w.id,w.title,w.alt_titles,w.year,w.work_format
        FROM work w
        WHERE w.media_family='ANIMATION' AND w.merged_into_id IS NULL
          AND EXISTS(SELECT 1 FROM external_identifier e WHERE e.work_id=w.id
                     AND e.provider=ANY(%s) AND e.match_status='CONFIRMED')
          AND NOT EXISTS(SELECT 1 FROM external_identifier e WHERE e.work_id=w.id
                         AND e.provider='ANILIST' AND e.match_status='CONFIRMED')
        ORDER BY w.id
        """,
        (SOURCE_PROVIDERS,),
    )
    links: list[tuple[int, int]] = []
    for row in cursor.fetchall():
        candidates: set[int] = set()
        for value in [row["title"], *re.split(r"\s*\|\s*", row["alt_titles"] or "")]:
            candidates.update(title_index.get(norm(value), set()))
        if len(candidates) != 1:
            continue
        anilist_id = next(iter(candidates))
        if anilist_id in existing:
            continue
        item = by_id[anilist_id]
        year = start_year(item)
        if row["year"] and year and abs(int(row["year"]) - int(year)) > 1:
            continue
        accepted = FORMAT_ACCEPTED.get(item.get("format"))
        if accepted and row["work_format"] and row["work_format"] not in accepted:
            continue
        links.append((int(row["id"]), anilist_id))
        existing[anilist_id] = int(row["id"])
    return links


def upsert_titles(cursor, work_id: int, item: dict) -> None:
    title = item.get("title") or {}
    typed = [
        (title.get("romaji"), "ROMAJI", "ja-Latn"),
        (title.get("english"), "ENGLISH", "en"),
        (title.get("native"), "ORIGINAL", country_language(item.get("countryOfOrigin"))),
    ]
    typed.extend((value, "ALIAS", None) for value in item.get("synonyms") or [])
    for value, title_type, language in typed:
        if not value or not value.strip():
            continue
        cursor.execute(
            """INSERT INTO work_title(work_id,title,title_norm,title_type,language)
               VALUES (%s,%s,lower(%s),%s,%s) ON CONFLICT DO NOTHING""",
            (work_id, value.strip()[:300], value.strip()[:300], title_type, language),
        )


def upsert_taxonomy(cursor, work_id: int, item: dict) -> None:
    for position, genre_name in enumerate(item.get("genres") or []):
        genre_slug = norm(genre_name).replace(" ", "-")[:80]
        cursor.execute(
            """INSERT INTO genre(slug,name) VALUES (%s,%s)
               ON CONFLICT(slug) DO UPDATE SET name=EXCLUDED.name RETURNING id""",
            (genre_slug, genre_name[:100]),
        )
        genre_id = cursor.fetchone()["id"]
        cursor.execute(
            """INSERT INTO work_genre(work_id,genre_id,position) VALUES (%s,%s,%s)
               ON CONFLICT(work_id,genre_id) DO UPDATE SET position=EXCLUDED.position""",
            (work_id, genre_id, position),
        )
    for tag in item.get("tags") or []:
        if tag.get("isMediaSpoiler") or int(tag.get("rank") or 0) < 40:
            continue
        name = tag.get("name")
        if not name:
            continue
        tag_slug = norm(name).replace(" ", "-")[:80]
        cursor.execute(
            """INSERT INTO tag(slug,name) VALUES (%s,%s)
               ON CONFLICT(slug) DO UPDATE SET name=EXCLUDED.name RETURNING id""",
            (tag_slug, name[:100]),
        )
        tag_id = cursor.fetchone()["id"]
        cursor.execute(
            "INSERT INTO work_tag(work_id,tag_id) VALUES (%s,%s) ON CONFLICT DO NOTHING",
            (work_id, tag_id),
        )


def upsert_studios(cursor, work_id: int, item: dict) -> None:
    for position, studio in enumerate(((item.get("studios") or {}).get("nodes") or [])):
        name = studio.get("name")
        if not name:
            continue
        person_id = uuid.uuid5(uuid.NAMESPACE_URL, f"https://anilist.co/studio/{studio.get('id')}")
        cursor.execute(
            "INSERT INTO person(id,name,name_norm) VALUES (%s,%s,%s) ON CONFLICT(id) DO UPDATE SET name=EXCLUDED.name,name_norm=EXCLUDED.name_norm",
            (person_id, name[:200], norm(name)[:200]),
        )
        cursor.execute(
            """INSERT INTO work_contributor(work_id,person_id,role,position)
               VALUES (%s,%s,'STUDIO',%s) ON CONFLICT DO NOTHING""",
            (work_id, person_id, position),
        )


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("inventory", type=Path)
    parser.add_argument("--db-url", required=True)
    parser.add_argument("--apply", action="store_true")
    parser.add_argument("--provider-approved", action="store_true")
    parser.add_argument("--isolated-rebuild", action="store_true")
    parser.add_argument("--operator-attestation-reference", default="")
    args = parser.parse_args()
    validate_apply_scope(args, parser)
    document = json.loads(args.inventory.read_text(encoding="utf-8"))
    all_media = document["media"]
    media = [item for item in all_media if item.get("format") in FORMAT]
    rejected = [
        {"anilistId": item.get("id"), "reason": "UNSUPPORTED_OR_MISSING_FORMAT"}
        for item in all_media if item.get("format") not in FORMAT
    ]
    by_id = {int(item["id"]): item for item in media}
    counters = {
        "safeLinks": 0,
        "created": 0,
        "updated": 0,
        "unchanged": 0,
        "relations": 0,
        "rejected": len(rejected),
        "rejections": rejected,
    }

    with psycopg.connect(args.db_url, row_factory=dict_row) as connection:
        with connection.cursor() as cursor:
            cursor.execute(
                """SELECT x.external_id::bigint anilist_id,x.work_id,s.payload
                   FROM external_identifier x
                   LEFT JOIN work_anilist_snapshot s ON s.work_id=x.work_id
                   WHERE x.provider='ANILIST' AND x.match_status='CONFIRMED'"""
            )
            existing_rows = cursor.fetchall()
            existing = {
                int(row["anilist_id"]): int(row["work_id"]) for row in existing_rows
            }
            existing_payloads = {
                int(row["anilist_id"]): row["payload"] for row in existing_rows
                if row["payload"] is not None
            }
            links = safe_provider_links(cursor, media, existing)
            counters["safeLinks"] = len(links)
            if not args.apply:
                connection.rollback()
                missing = sum(anilist_id not in existing for anilist_id in by_id)
                print(json.dumps({**counters, "wouldCreate": missing, "applied": False}, indent=2))
                return 0

            for work_id, anilist_id in links:
                item = by_id[anilist_id]
                cursor.execute(
                    "INSERT INTO external_identifier(work_id,provider,external_id) VALUES (%s,'ANILIST',%s) ON CONFLICT DO NOTHING",
                    (work_id, str(anilist_id)),
                )
                if item.get("idMal"):
                    cursor.execute(
                        "INSERT INTO external_identifier(work_id,provider,external_id) VALUES (%s,'MAL',%s) ON CONFLICT DO NOTHING",
                        (work_id, str(item["idMal"])),
                    )

            for anilist_id, item in by_id.items():
                work_id = existing.get(anilist_id)
                payload_unchanged = work_id is not None and existing_payloads.get(anilist_id) == item
                title_data = item.get("title") or {}
                display_title = title_data.get("romaji") or title_data.get("english") or title_data.get("native") or f"AniList {anilist_id}"
                year = start_year(item)
                release_date = iso_date(item.get("startDate"))
                description = clean_description(item.get("description"))
                work_format = FORMAT.get(item.get("format"), "SPECIAL")
                candidate_slug = slug(display_title, anilist_id)
                if work_id is None:
                    cursor.execute(
                        """SELECT id FROM work WHERE media_family='ANIMATION' AND slug=%s
                           AND merged_into_id IS NULL ORDER BY id LIMIT 1""",
                        (candidate_slug,),
                    )
                    same_slug = cursor.fetchone()
                    if same_slug is not None:
                        work_id = int(same_slug["id"])
                        existing[anilist_id] = work_id
                if work_id is None:
                    cursor.execute("SELECT EXISTS(SELECT 1 FROM work WHERE id=%s) AS present", (anilist_id,))
                    if not cursor.fetchone()["present"]:
                        work_id = anilist_id
                    else:
                        cursor.execute("SELECT GREATEST(COALESCE(MAX(id) FILTER(WHERE id>=900000000),899999999)+1,900000000) AS next_id FROM work")
                        work_id = int(cursor.fetchone()["next_id"])
                    cursor.execute(
                        """
                        INSERT INTO work(id,kind,title,alt_titles,cover,banner,year,total_units,available_units,
                          airing_status,popularity,slug,media_family,work_format,original_language,origin_country,
                          synopsis_short,synopsis_full,synopsis_source,synopsis_language,story_status,visibility,
                          original_release_date,content_rating,anilist_synced_at)
                        VALUES (%s,%s,%s,'',%s,%s,%s,%s,0,%s,%s,%s,'ANIMATION',%s,%s,%s,%s,%s,
                          'AniList','en',%s,'DRAFT',%s,%s,now())
                        """,
                        (
                            work_id, "filme" if item.get("format") == "MOVIE" else "anime", display_title[:300],
                            (item.get("coverImage") or {}).get("extraLarge") or (item.get("coverImage") or {}).get("large"),
                            item.get("bannerImage"), year, item.get("episodes"), AIRING_STATUS.get(item.get("status"), "Desconhecido"),
                            item.get("popularity"), candidate_slug, work_format,
                            country_language(item.get("countryOfOrigin")), item.get("countryOfOrigin"), description, description,
                            STORY_STATUS.get(item.get("status"), "UNKNOWN"), release_date,
                            "ADULT" if item.get("isAdult") else "GENERAL",
                        ),
                    )
                    existing[anilist_id] = work_id
                    counters["created"] += 1
                elif not payload_unchanged:
                    cursor.execute(
                        """
                        UPDATE work SET kind=%s,media_family='ANIMATION',work_format=%s,year=COALESCE(%s,year),
                          total_units=COALESCE(%s,total_units),airing_status=%s,popularity=COALESCE(%s,popularity),
                          cover=COALESCE(%s,cover),banner=COALESCE(%s,banner),original_language=COALESCE(%s,original_language),
                          origin_country=COALESCE(%s,origin_country),synopsis_short=COALESCE(NULLIF(synopsis_short,''),%s),
                          synopsis_full=COALESCE(NULLIF(synopsis_full,''),%s),synopsis_source=CASE WHEN synopsis_full IS NULL THEN 'AniList' ELSE synopsis_source END,
                          synopsis_language=CASE WHEN synopsis_full IS NULL THEN 'en' ELSE synopsis_language END,
                          story_status=%s,original_release_date=COALESCE(%s,original_release_date),
                          content_rating=CASE WHEN %s THEN 'ADULT' ELSE COALESCE(content_rating,'GENERAL') END,
                          anilist_synced_at=now(),updated_at=now() WHERE id=%s
                        """,
                        (
                            "filme" if item.get("format") == "MOVIE" else "anime", work_format, year,
                            item.get("episodes"), AIRING_STATUS.get(item.get("status"), "Desconhecido"), item.get("popularity"),
                            (item.get("coverImage") or {}).get("extraLarge") or (item.get("coverImage") or {}).get("large"),
                            item.get("bannerImage"), country_language(item.get("countryOfOrigin")), item.get("countryOfOrigin"),
                            description, description, STORY_STATUS.get(item.get("status"), "UNKNOWN"), release_date,
                            bool(item.get("isAdult")), work_id,
                        ),
                    )
                    counters["updated"] += 1
                else:
                    counters["unchanged"] += 1

                cursor.execute(
                    "INSERT INTO external_identifier(work_id,provider,external_id) VALUES (%s,'ANILIST',%s) ON CONFLICT DO NOTHING",
                    (work_id, str(anilist_id)),
                )
                if item.get("idMal"):
                    cursor.execute(
                        "INSERT INTO external_identifier(work_id,provider,external_id) VALUES (%s,'MAL',%s) ON CONFLICT DO NOTHING",
                        (work_id, str(item["idMal"])),
                    )
                if not payload_unchanged:
                    upsert_titles(cursor, work_id, item)
                    upsert_taxonomy(cursor, work_id, item)
                    upsert_studios(cursor, work_id, item)
                    cursor.execute(
                        """INSERT INTO work_anilist_snapshot(work_id,anilist_id,payload,fetched_at)
                           VALUES (%s,%s,%s,now()) ON CONFLICT(work_id) DO UPDATE SET
                           anilist_id=EXCLUDED.anilist_id,payload=EXCLUDED.payload,fetched_at=now()
                           WHERE work_anilist_snapshot.anilist_id IS DISTINCT FROM EXCLUDED.anilist_id
                              OR work_anilist_snapshot.payload IS DISTINCT FROM EXCLUDED.payload""",
                        (work_id, anilist_id, Jsonb(item)),
                    )
                cursor.execute("SELECT count(*) AS total FROM season WHERE work_id=%s", (work_id,))
                if cursor.fetchone()["total"] == 0:
                    season_title = "Filme" if item.get("format") == "MOVIE" else "Temporada 1"
                    cursor.execute(
                        """INSERT INTO season(work_id,title,display_number,sort_position,release_date,visibility)
                           VALUES (%s,%s,'1',1,%s,'DRAFT') ON CONFLICT DO NOTHING""",
                        (work_id, season_title, release_date),
                    )
                cursor.execute(
                    """UPDATE work SET available_units=(SELECT count(*) FROM season s JOIN episode e ON e.season_id=s.id WHERE s.work_id=work.id)
                       WHERE id=%s""",
                    (work_id,),
                )

            for anilist_id, item in by_id.items():
                source_work = existing.get(anilist_id)
                if source_work is None:
                    continue
                for edge in ((item.get("relations") or {}).get("edges") or []):
                    node = edge.get("node") or {}
                    target_work = existing.get(int(node.get("id") or 0))
                    relation = edge.get("relationType")
                    if node.get("type") != "ANIME" or target_work is None or not relation or source_work == target_work:
                        continue
                    cursor.execute(
                        """INSERT INTO work_relation(source_work_id,target_work_id,relation_type)
                           VALUES (%s,%s,%s) ON CONFLICT DO NOTHING""",
                        (source_work, target_work, relation[:24]),
                    )
                    counters["relations"] += cursor.rowcount

            cursor.execute(
                """INSERT INTO catalog_audit_event(action,after_data)
                   VALUES ('ANILIST_ANIME_RANGE_RECONCILE',%s)""",
                (Jsonb({**counters, "from": document["from"], "to": document["to"]}),),
            )
        connection.commit()
    print(json.dumps({**counters, "applied": True}, indent=2))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
