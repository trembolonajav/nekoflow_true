#!/usr/bin/env python3
"""Compara o inventario oficial ANIME do AniList com o catalogo NekoFlow."""

from __future__ import annotations

import argparse
import json
import re
import unicodedata
from collections import defaultdict
from datetime import datetime, timezone
from pathlib import Path

import psycopg
from psycopg.rows import dict_row


FORMAT_ACCEPTED = {
    "TV": {"TV", "SERIES"},
    "TV_SHORT": {"TV", "SERIES"},
    "MOVIE": {"MOVIE"},
    "ONA": {"ONA"},
    "OVA": {"OVA"},
    "SPECIAL": {"SPECIAL"},
    "MUSIC": {"SPECIAL"},
}
SOURCE_PROVIDERS = {"FIBANIME", "HIANIME", "HIANIME_API", "SUSHI_ANIMES"}


def key(value: str | None) -> str:
    if not value:
        return ""
    text = unicodedata.normalize("NFKD", value)
    text = "".join(char for char in text if not unicodedata.combining(char)).lower()
    return re.sub(r"[^a-z0-9]+", " ", text).strip()


def titles(item: dict) -> set[str]:
    values = set(item.get("synonyms") or [])
    values.update((item.get("title") or {}).values())
    return {key(value) for value in values if key(value)}


def local_catalog(connection, official_ids: set[int]) -> tuple[dict[int, dict], list[dict], list[dict]]:
    with connection.cursor(row_factory=dict_row) as cursor:
        cursor.execute(
            """
            WITH target AS (
              SELECT x.work_id,x.external_id::bigint AS anilist_id
              FROM external_identifier x
              WHERE x.provider='ANILIST' AND x.match_status='CONFIRMED'
                AND x.external_id=ANY(%s)
            ), providers AS (
              SELECT e.work_id,array_agg(DISTINCT e.provider ORDER BY e.provider) providers
              FROM external_identifier e JOIN target t ON t.work_id=e.work_id
              WHERE e.match_status='CONFIRMED' GROUP BY e.work_id
            ), episodes AS (
              SELECT s.work_id,count(DISTINCT s.id) season_count,count(ep.id) episode_count,
                     count(ep.id) FILTER (WHERE EXISTS(
                       SELECT 1 FROM episode_source es WHERE es.episode_id=ep.id AND es.enabled
                         AND (es.available_from IS NULL OR es.available_from<=now())
                         AND (es.available_until IS NULL OR es.available_until>now()))) playable_count
              FROM season s JOIN target t ON t.work_id=s.work_id
              LEFT JOIN episode ep ON ep.season_id=s.id GROUP BY s.work_id
            )
            SELECT w.id,w.title,w.alt_titles,w.media_family,w.work_format,w.year,w.total_units,
                   w.available_units,w.visibility,w.merged_into_id,t.anilist_id,p.providers,
                   COALESCE(ep.season_count,0) season_count,COALESCE(ep.episode_count,0) episode_count,
                   COALESCE(ep.playable_count,0) playable_count
            FROM target t JOIN work w ON w.id=t.work_id
            LEFT JOIN providers p ON p.work_id=w.id LEFT JOIN episodes ep ON ep.work_id=w.id
            ORDER BY w.id
            """,
            ([str(value) for value in sorted(official_ids)],),
        )
        linked_rows = cursor.fetchall()
        linked = {int(row["anilist_id"]): row for row in linked_rows}
        cursor.execute(
            """
            SELECT w.id,w.title,w.alt_titles,w.year,w.work_format,w.visibility,
                   ARRAY(SELECT DISTINCT e.provider FROM external_identifier e
                         WHERE e.work_id=w.id AND e.match_status='CONFIRMED' ORDER BY e.provider) providers
            FROM work w
            WHERE w.media_family='ANIMATION' AND w.merged_into_id IS NULL
              AND EXISTS(SELECT 1 FROM external_identifier e WHERE e.work_id=w.id
                         AND e.provider=ANY(%s) AND e.match_status='CONFIRMED')
              AND NOT EXISTS(SELECT 1 FROM external_identifier e WHERE e.work_id=w.id
                             AND e.provider='ANILIST' AND e.match_status='CONFIRMED')
            ORDER BY w.id
            """,
            (list(SOURCE_PROVIDERS),),
        )
        provider_without_anilist = cursor.fetchall()
        cursor.execute(
            """
            SELECT x.external_id::bigint AS anilist_id,w.id,w.title,w.year,w.media_family,w.work_format
            FROM external_identifier x JOIN work w ON w.id=x.work_id
            WHERE x.provider='ANILIST' AND x.match_status='CONFIRMED'
              AND w.media_family='ANIMATION' AND w.year BETWEEN 2025 AND 2026
            ORDER BY w.id
            """
        )
        dated_local = cursor.fetchall()
    return linked, provider_without_anilist, dated_local


def compact_local(row: dict) -> dict:
    return {
        "workId": row["id"],
        "title": row["title"],
        "family": row["media_family"],
        "format": row["work_format"],
        "year": row["year"],
        "visibility": row["visibility"],
        "providers": row["providers"],
        "seasonCount": row["season_count"],
        "episodeCount": row["episode_count"],
        "playableCount": row["playable_count"],
        "declaredTotal": row["total_units"],
        "declaredAvailable": row["available_units"],
    }


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("inventory", type=Path)
    parser.add_argument("--db-url", default="postgresql://nekoflow:nekoflow@localhost:9432/nekoflow")
    parser.add_argument("--output", type=Path)
    args = parser.parse_args()
    source = json.loads(args.inventory.read_text(encoding="utf-8"))
    media = source["media"]
    official = {int(item["id"]): item for item in media}
    title_index: dict[str, set[int]] = defaultdict(set)
    for item in media:
        for title_key in titles(item):
            title_index[title_key].add(int(item["id"]))

    with psycopg.connect(args.db_url) as connection:
        local, provider_without_anilist, dated_local = local_catalog(connection, set(official))

    missing = []
    mismatches = []
    available = []
    for anilist_id, item in official.items():
        row = local.get(anilist_id)
        title = item.get("title") or {}
        base = {
            "anilistId": anilist_id,
            "title": title.get("romaji") or title.get("english") or title.get("native"),
            "format": item.get("format"),
            "status": item.get("status"),
            "season": item.get("season"),
            "seasonYear": item.get("seasonYear"),
            "episodes": item.get("episodes"),
            "startDate": item.get("startDate"),
            "isAdult": item.get("isAdult"),
        }
        if row is None:
            missing.append(base)
            continue
        problems = []
        if row["media_family"] != "ANIMATION":
            problems.append("WRONG_MEDIA_FAMILY")
        accepted = FORMAT_ACCEPTED.get(item.get("format"))
        if accepted and row["work_format"] not in accepted:
            problems.append("WRONG_FORMAT")
        start_year = (item.get("startDate") or {}).get("year")
        if start_year and row["year"] and int(row["year"]) != int(start_year):
            problems.append("WRONG_YEAR")
        expected_episodes = item.get("episodes")
        if expected_episodes and row["total_units"] and int(row["total_units"]) != int(expected_episodes):
            problems.append("WRONG_DECLARED_EPISODE_COUNT")
        if row["available_units"] != row["episode_count"]:
            problems.append("STALE_AVAILABLE_COUNT")
        if row["episode_count"] > row["playable_count"]:
            problems.append("UNPLAYABLE_EPISODES")
        if row["merged_into_id"] is not None:
            problems.append("LINKED_TO_MERGED_WORK")
        providers = set(row["providers"] or [])
        if providers & SOURCE_PROVIDERS:
            available.append({**base, "local": compact_local(row)})
        if problems:
            mismatches.append({**base, "problems": problems, "local": compact_local(row)})

    suggestions = []
    no_suggestion = []
    for row in provider_without_anilist:
        candidate_ids: set[int] = set()
        raw_titles = [row["title"]] + re.split(r"\s*\|\s*", row.get("alt_titles") or "")
        for value in raw_titles:
            candidate_ids.update(title_index.get(key(value), set()))
        target = suggestions if len(candidate_ids) == 1 else no_suggestion
        target.append(
            {
                "workId": row["id"],
                "title": row["title"],
                "year": row["year"],
                "format": row["work_format"],
                "providers": row["providers"],
                "candidateAniListIds": sorted(candidate_ids),
            }
        )

    outside_inventory = [row for row in dated_local if int(row["anilist_id"]) not in official]
    result = {
        "generatedAt": datetime.now(timezone.utc).isoformat(),
        "inventory": str(args.inventory),
        "summary": {
            "officialAnime": len(official),
            "linkedLocally": len(official) - len(missing),
            "missingLocally": len(missing),
            "withAvailableProvider": len(available),
            "withDataProblems": len(mismatches),
            "providerWorksWithoutAniList": len(provider_without_anilist),
            "uniqueExactMatchSuggestions": len(suggestions),
            "local2025To2026OutsideInventory": len(outside_inventory),
        },
        "missing": missing,
        "available": available,
        "mismatches": mismatches,
        "providerWorksWithoutAniList": suggestions + no_suggestion,
        "local2025To2026OutsideInventory": outside_inventory,
    }
    output = args.output or args.inventory.with_name(args.inventory.stem + "-coverage.json")
    output.write_text(json.dumps(result, ensure_ascii=False, indent=2, default=str) + "\n", encoding="utf-8")
    print(json.dumps({"output": str(output), **result["summary"]}, ensure_ascii=False, indent=2))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
