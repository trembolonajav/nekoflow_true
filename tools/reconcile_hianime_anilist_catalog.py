#!/usr/bin/env python3
"""Cruza os sitemaps completos do HiAnime com um inventario AniList ANIME."""

from __future__ import annotations

import argparse
import json
import re
import time
import unicodedata
import urllib.error
import urllib.request
from collections import defaultdict
from datetime import datetime, timezone
from pathlib import Path
from urllib.parse import urlparse

import psycopg
from psycopg.rows import dict_row


ORIGIN = "https://hianime.fm"


def norm(value: str | None) -> str:
    if not value:
        return ""
    text = unicodedata.normalize("NFKD", value)
    text = "".join(char for char in text if not unicodedata.combining(char)).lower()
    return re.sub(r"[^a-z0-9]+", " ", text).strip()


def fetch(url: str) -> str:
    request = urllib.request.Request(url, headers={"User-Agent": "NekoFlow-Catalog-Audit/1.0"})
    for attempt in range(6):
        try:
            with urllib.request.urlopen(request, timeout=45) as response:
                return response.read().decode("utf-8", errors="replace")
        except urllib.error.HTTPError as error:
            if error.code != 429 or attempt == 5:
                raise
            time.sleep(min(10 * (attempt + 1), 60))
        except urllib.error.URLError:
            if attempt == 5:
                raise
            time.sleep(min(2 ** attempt, 20))
    raise RuntimeError(f"Falha ao ler {url}")


def anime_ids() -> list[str]:
    index = fetch(f"{ORIGIN}/sitemap.xml")
    maps = re.findall(r"<loc>([^<]*sitemap-anime-\d+\.xml)</loc>", index)
    found: list[str] = []
    for position, sitemap in enumerate(maps, 1):
        xml = fetch(sitemap)
        for url in re.findall(r"<loc>([^<]+)</loc>", xml):
            path = urlparse(url).path.removeprefix("/watch/").strip("/")
            if re.search(r"-\d+$", path):
                found.append(path)
        print(f"sitemap {position}/{len(maps)}: {len(found)} obras", flush=True)
        time.sleep(0.5)
    return sorted(set(found))


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("inventory", type=Path)
    parser.add_argument("--db-url", default="postgresql://nekoflow:nekoflow@localhost:9432/nekoflow")
    parser.add_argument("--output", type=Path)
    parser.add_argument("--apply", action="store_true")
    args = parser.parse_args()
    inventory = json.loads(args.inventory.read_text(encoding="utf-8"))
    media = inventory["media"]
    title_index: dict[str, set[int]] = defaultdict(set)
    media_by_id = {int(item["id"]): item for item in media}
    for item in media:
        values = set(item.get("synonyms") or [])
        values.update((item.get("title") or {}).values())
        for value in values:
            if norm(value):
                title_index[norm(value)].add(int(item["id"]))

    all_hianime = anime_ids()
    exact: dict[int, str] = {}
    ambiguous = []
    for external_id in all_hianime:
        base = re.sub(r"-\d+$", "", external_id)
        candidates = title_index.get(norm(base), set())
        if len(candidates) == 1:
            anilist_id = next(iter(candidates))
            # Um ID AniList deve apontar para uma unica ficha HiAnime. Quando ha
            # variantes, preferimos a de slug mais proximo ao titulo ingles/romaji.
            previous = exact.get(anilist_id)
            if previous is None or len(external_id) < len(previous):
                exact[anilist_id] = external_id
        elif len(candidates) > 1:
            ambiguous.append({"hianimeId": external_id, "anilistIds": sorted(candidates)})

    report = {
        "generatedAt": datetime.now(timezone.utc).isoformat(),
        "hianimeCatalog": len(all_hianime),
        "officialInventory": len(media),
        "exactMatches": len(exact),
        "ambiguous": ambiguous,
        "linked": [],
        "alreadyLinked": [],
        "conflicts": [],
    }
    with psycopg.connect(args.db_url, row_factory=dict_row) as connection:
        with connection.cursor() as cursor:
            cursor.execute(
                """SELECT external_id::bigint anilist_id,work_id FROM external_identifier
                   WHERE provider='ANILIST' AND match_status='CONFIRMED'
                     AND external_id=ANY(%s)""",
                ([str(value) for value in exact],),
            )
            local = {int(row["anilist_id"]): int(row["work_id"]) for row in cursor.fetchall()}
            cursor.execute(
                """SELECT external_id,work_id FROM external_identifier
                   WHERE provider='HIANIME' AND match_status='CONFIRMED'"""
            )
            hianime_owner = {row["external_id"]: int(row["work_id"]) for row in cursor.fetchall()}
            for anilist_id, external_id in sorted(exact.items()):
                work_id = local.get(anilist_id)
                if work_id is None:
                    continue
                owner = hianime_owner.get(external_id)
                item = {"anilistId": anilist_id, "workId": work_id, "hianimeId": external_id,
                        "title": (media_by_id[anilist_id].get("title") or {}).get("romaji")}
                if owner is not None and owner != work_id:
                    report["conflicts"].append({**item, "currentWorkId": owner})
                    continue
                if owner == work_id:
                    report["alreadyLinked"].append(item)
                else:
                    report["linked"].append(item)
                    if args.apply:
                        cursor.execute(
                            """INSERT INTO external_identifier(work_id,provider,external_id)
                               VALUES (%s,'HIANIME',%s) ON CONFLICT DO NOTHING""",
                            (work_id, external_id),
                        )
                if args.apply:
                    cursor.execute(
                        """INSERT INTO hianime_sync_work(work_id,season_id,enabled,auto_publish)
                           SELECT %s,s.id,TRUE,TRUE FROM season s WHERE s.work_id=%s
                           ORDER BY s.sort_position LIMIT 1
                           ON CONFLICT(work_id) DO UPDATE SET enabled=TRUE,
                             season_id=COALESCE(hianime_sync_work.season_id,EXCLUDED.season_id),updated_at=now()""",
                        (work_id, work_id),
                    )
        if args.apply:
            connection.commit()
        else:
            connection.rollback()
    output = args.output or args.inventory.with_name(args.inventory.stem + "-hianime.json")
    output.write_text(json.dumps(report, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    print(json.dumps({
        "output": str(output),
        "hianimeCatalog": report["hianimeCatalog"],
        "exactMatches": report["exactMatches"],
        "newLinks": len(report["linked"]),
        "alreadyLinked": len(report["alreadyLinked"]),
        "conflicts": len(report["conflicts"]),
        "applied": args.apply,
    }, ensure_ascii=False, indent=2))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
