#!/usr/bin/env python3
"""Baixa um inventario completo de animes do AniList em um intervalo de datas.

A consulta e dividida em janelas trimestrais porque o total informado pelo AniList
e limitado a 5.000 itens. Somente ``Media(type: ANIME)`` e aceito; formatos como
TV, TV_SHORT, MOVIE, OVA, ONA, SPECIAL e MUSIC permanecem distintos no relatorio.
"""

from __future__ import annotations

import argparse
import json
import sys
import time
import urllib.error
import urllib.request
from collections import Counter
from datetime import date, datetime, timezone
from pathlib import Path


ENDPOINT = "https://graphql.anilist.co"
QUERY = r"""
query ($page: Int!, $from: FuzzyDateInt!, $to: FuzzyDateInt!) {
  Page(page: $page, perPage: 50) {
    pageInfo { currentPage hasNextPage total }
    media(
      type: ANIME
      startDate_greater: $from
      startDate_lesser: $to
      sort: [START_DATE, ID]
    ) {
      id
      idMal
      type
      format
      status
      season
      seasonYear
      episodes
      duration
      countryOfOrigin
      source
      isAdult
      description(asHtml: false)
      averageScore
      meanScore
      popularity
      favourites
      startDate { year month day }
      endDate { year month day }
      title { romaji english native }
      synonyms
      genres
      coverImage { extraLarge large color }
      bannerImage
      siteUrl
      nextAiringEpisode { episode airingAt timeUntilAiring }
      trailer { id site thumbnail }
      studios(isMain: true) { nodes { id name siteUrl } }
      tags { name rank isMediaSpoiler }
      relations {
        edges {
          relationType
          node { id type format }
        }
      }
    }
  }
}
"""

# Complementa o intervalo com séries iniciadas antes dele, mas ainda em exibição
# ou encerradas dentro do período. Esses lançamentos são contexto editorial válido.
OVERLAP_QUERY = QUERY.replace(
    "startDate_greater: $from\n      startDate_lesser: $to",
    "startDate_lesser: $to\n      endDate_greater: $from",
)
RELEASING_BEFORE_QUERY = QUERY.replace(
    "startDate_greater: $from\n      startDate_lesser: $to",
    "startDate_lesser: $to\n      status: RELEASING",
).replace("$from: FuzzyDateInt!, ", "")


def fuzzy(value: date) -> int:
    return value.year * 10000 + value.month * 100 + value.day


def next_quarter(value: date) -> date:
    month = ((value.month - 1) // 3 + 1) * 3 + 1
    year = value.year
    if month > 12:
        month = 1
        year += 1
    return date(year, month, 1)


def windows(first: date, last: date):
    cursor = first
    exclusive_end = date.fromordinal(last.toordinal() + 1)
    while cursor < exclusive_end:
        boundary = min(next_quarter(cursor), exclusive_end)
        yield cursor, date.fromordinal(boundary.toordinal() - 1)
        cursor = boundary


def request_query(query: str, variables: dict) -> dict:
    payload = json.dumps({"query": query, "variables": variables}).encode()
    request = urllib.request.Request(
        ENDPOINT,
        data=payload,
        headers={
            "Accept": "application/json",
            "Content-Type": "application/json",
            "User-Agent": "NekoFlow-Catalog-Audit/1.0",
        },
        method="POST",
    )
    for attempt in range(8):
        try:
            with urllib.request.urlopen(request, timeout=45) as response:
                body = json.load(response)
            if body.get("errors"):
                raise RuntimeError(json.dumps(body["errors"], ensure_ascii=False))
            return body["data"]["Page"]
        except urllib.error.HTTPError as error:
            if error.code != 429 or attempt == 7:
                raise
            wait = int(error.headers.get("Retry-After", "60"))
            time.sleep(min(max(wait, 5), 120))
        except (urllib.error.URLError, TimeoutError):
            if attempt == 7:
                raise
            time.sleep(min(2 ** attempt, 30))
    raise RuntimeError("AniList nao respondeu apos as tentativas configuradas")


def request_page(page: int, first: date, last: date) -> dict:
    # Os filtros sao estritos, portanto usamos um dia antes/depois para incluir
    # exatamente as extremidades solicitadas.
    return request_query(QUERY, {
        "page": page,
        "from": fuzzy(date.fromordinal(first.toordinal() - 1)),
        "to": fuzzy(date.fromordinal(last.toordinal() + 1)),
    })


def collect_prior_overlap(first: date) -> tuple[list[dict], list[dict]]:
    by_id: dict[int, dict] = {}
    batches: list[dict] = []
    queries = [
        ("prior-ended-in-scope", OVERLAP_QUERY,
         fuzzy(date.fromordinal(first.toordinal() - 1))),
        ("prior-still-releasing", RELEASING_BEFORE_QUERY, 10000101),
    ]
    for label, query, lower_bound in queries:
        page_number = 1
        received = 0
        while True:
            page = request_query(query, {
                "page": page_number,
                "from": lower_bound,
                "to": fuzzy(first),
            })
            media = page.get("media") or []
            for item in media:
                by_id[int(item["id"])] = item
            received += len(media)
            print(f"{label} pagina {page_number}: {received}/{page['pageInfo'].get('total')}",
                  file=sys.stderr, flush=True)
            if not page["pageInfo"].get("hasNextPage"):
                break
            page_number += 1
            time.sleep(2.1)
        batches.append({"kind": label, "received": received})
        time.sleep(2.1)
    return list(by_id.values()), batches


def collect(first: date, last: date) -> tuple[list[dict], list[dict]]:
    by_id: dict[int, dict] = {}
    batches: list[dict] = []
    for window_first, window_last in windows(first, last):
        page_number = 1
        window_count = 0
        while True:
            page = request_page(page_number, window_first, window_last)
            media = page.get("media") or []
            for item in media:
                by_id[item["id"]] = item
            window_count += len(media)
            print(
                f"{window_first}..{window_last} pagina {page_number}: "
                f"{window_count}/{page['pageInfo'].get('total')}",
                file=sys.stderr,
                flush=True,
            )
            if not page["pageInfo"].get("hasNextPage"):
                break
            page_number += 1
            time.sleep(2.1)
        batches.append(
            {
                "from": window_first.isoformat(),
                "to": window_last.isoformat(),
                "reportedTotal": page["pageInfo"].get("total"),
                "received": window_count,
            }
        )
        time.sleep(2.1)
    overlap, overlap_batches = collect_prior_overlap(first)
    for item in overlap:
        by_id[int(item["id"])] = item
    batches.extend(overlap_batches)
    return sorted(by_id.values(), key=lambda item: item["id"]), batches


def summarize(items: list[dict]) -> dict:
    def label(value):
        return "UNKNOWN" if value is None else str(value)

    return {
        "count": len(items),
        "formats": dict(sorted(Counter(label(item.get("format")) for item in items).items())),
        "statuses": dict(sorted(Counter(label(item.get("status")) for item in items).items())),
        "seasons": dict(
            sorted(
                Counter(
                    f"{label(item.get('seasonYear'))}-{label(item.get('season'))}"
                    for item in items
                ).items()
            )
        ),
        "adult": sum(bool(item.get("isAdult")) for item in items),
        "withoutEpisodeCount": sum(item.get("episodes") is None for item in items),
        "withoutFormat": sum(item.get("format") is None for item in items),
    }


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("--from", dest="first", type=date.fromisoformat, default=date(2025, 1, 1))
    parser.add_argument("--to", dest="last", type=date.fromisoformat, default=date.today())
    parser.add_argument("--output", type=Path)
    args = parser.parse_args()
    if args.last < args.first:
        parser.error("--to deve ser igual ou posterior a --from")
    output = args.output or Path("reports") / (
        f"anilist-anime-{args.first.isoformat()}_{args.last.isoformat()}.json"
    )
    items, batches = collect(args.first, args.last)
    document = {
        "source": ENDPOINT,
        "mediaType": "ANIME",
        "from": args.first.isoformat(),
        "to": args.last.isoformat(),
        "retrievedAt": datetime.now(timezone.utc).isoformat(),
        "summary": summarize(items),
        "batches": batches,
        "media": items,
    }
    output.parent.mkdir(parents=True, exist_ok=True)
    output.write_text(json.dumps(document, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    print(json.dumps({"output": str(output), **document["summary"]}, ensure_ascii=False, indent=2))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
