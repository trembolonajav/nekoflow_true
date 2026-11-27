#!/usr/bin/env python3
"""Seleciona uma allowlist determinística e representativa para o piloto AniList."""

from __future__ import annotations

import argparse
import json
from pathlib import Path


FORMATS = ("MOVIE", "ONA", "OVA", "SPECIAL", "MUSIC", "TV_SHORT")
REQUIRED_IDS = {191656}  # obra usada como regressão de episódios no NekoFlow


def popularity(item: dict) -> int:
    return int(item.get("popularity") or 0)


def eligible(item: dict) -> bool:
    return (not item.get("isAdult") and item.get("format")
            and item.get("status") in {"FINISHED", "RELEASING"})


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("inventory", type=Path)
    parser.add_argument("--output", type=Path, required=True)
    args = parser.parse_args()

    document = json.loads(args.inventory.read_text(encoding="utf-8"))
    media = [item for item in document["media"] if eligible(item)]
    selected: dict[int, dict] = {
        int(item["id"]): item for item in media if int(item["id"]) in REQUIRED_IDS
    }

    # Um TV de maior popularidade de cada temporada civil presente no intervalo.
    season_keys = sorted({(item.get("seasonYear"), item.get("season")) for item in media
                          if item.get("format") == "TV" and item.get("seasonYear")
                          and item.get("season")})
    for key in season_keys:
        candidates = [item for item in media if item.get("format") == "TV"
                      and (item.get("seasonYear"), item.get("season")) == key]
        chosen = max(candidates, key=popularity)
        selected[int(chosen["id"])] = chosen

    # Um lançamento de cada formato não-TV para validar os mapeamentos estruturais.
    for media_format in FORMATS:
        candidates = [item for item in media if item.get("format") == media_format]
        if candidates:
            chosen = max(candidates, key=popularity)
            selected[int(chosen["id"])] = chosen

    subset = sorted(selected.values(), key=lambda item: int(item["id"]))
    result = {
        **{key: value for key, value in document.items() if key not in {"media", "summary"}},
        "pilot": True,
        "selectionPolicy": "required regressions + top non-adult TV per season + top per other format",
        "sourceInventory": str(args.inventory),
        "summary": {
            "count": len(subset),
            "ids": [int(item["id"]) for item in subset],
            "formats": sorted({item.get("format") for item in subset}),
        },
        "media": subset,
    }
    args.output.parent.mkdir(parents=True, exist_ok=True)
    args.output.write_text(json.dumps(result, ensure_ascii=False, indent=2) + "\n",
                           encoding="utf-8")
    print(json.dumps(result["summary"], ensure_ascii=False, indent=2))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
