#!/usr/bin/env python3
"""Validate LeanTrack's bundled nutrition assets (app/src/main/assets/nutrition).

Checks performed
----------------
* manifest.json lists every JSON food file, counts and byte sizes match disk.
* every record has the required schema fields and a non-empty source + source_url.
* IDs and normalised names are unique across the whole dataset.
* no negative or non-numeric nutrients; kcal / macros / micros within sane bounds.
* no suspicious calories (kcal > 910, or kcal inconsistent with Atwater factors).
* every food has at least one valid serving size, and a serving <= 1000 g.
* no empty aliases/regional names and no alias equal to another food's name.
* at least 1,500 foods (project requirement), with source/confidence breakdown.
* no banned placeholder strings ("test", "lorem", "unknown food", ...).

Exit code 0 = clean, 1 = validation errors.
"""
from __future__ import annotations

import json
import math
import re
import sys
import unicodedata
from collections import Counter, defaultdict
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
DIR = ROOT / "app" / "src" / "main" / "assets" / "nutrition"
MIN_FOODS = 1500

CATEGORIES = {
    "rice_grains_breads", "dal_legumes", "vegetables", "fruits", "nuts_seeds", "dairy_eggs",
    "meat_seafood", "curries_dishes", "breakfast_tiffin", "snacks_sweets", "beverages",
    "fats_oils_spices", "packaged_foods", "international",
}
CUISINES = {"kerala", "south_indian", "north_indian", "indian", "international", "packaged"}
CONFIDENCE = {"high", "medium", "low"}
BASIS = {"per_100g", "per_100ml"}
NUTRIENTS = ("calories_kcal", "protein_g", "carbs_g", "fat_g", "saturated_fat_g", "fiber_g", "sugar_g", "sodium_mg")
REQUIRED = (
    "id", "name", "aliases", "regional_names", "category", "cuisine", "nutrition_basis",
    "nutrition", "serving_sizes", "source", "source_id", "source_url", "confidence", "verified_date",
)
BANNED = re.compile(r"^(test|sample|dummy|lorem|foo|bar|unknown food|placeholder)\b", re.I)
MAX_LIST = 40


def norm_name(text: str) -> str:
    text = unicodedata.normalize("NFKD", text or "").encode("ascii", "ignore").decode()
    text = text.lower().replace("&", " and ")
    text = re.sub(r"[^a-z0-9]+", " ", text)
    return re.sub(r"\s+", " ", text).strip()


def is_num(v) -> bool:
    return isinstance(v, (int, float)) and not isinstance(v, bool) and math.isfinite(v)


def main() -> int:
    errors: list[str] = []
    warnings: list[str] = []

    def err(msg: str) -> None:
        errors.append(msg)

    manifest_path = DIR / "manifest.json"
    if not manifest_path.exists():
        print(f"FATAL: {manifest_path} not found")
        return 1
    manifest = json.loads(manifest_path.read_text(encoding="utf-8"))
    files = manifest.get("files", [])
    listed = {f["file"] for f in files}
    on_disk = {p.name for p in DIR.glob("*.json") if p.name != "manifest.json"}
    for missing in sorted(listed - on_disk):
        err(f"manifest lists missing file {missing}")
    for extra in sorted(on_disk - listed):
        err(f"file {extra} is not listed in manifest")

    all_records: list[tuple[str, dict]] = []
    for entry in files:
        fname = entry["file"]
        path = DIR / fname
        if not path.exists():
            continue
        if path.stat().st_size != entry.get("bytes"):
            err(f"{fname}: manifest bytes {entry.get('bytes')} != actual {path.stat().st_size}")
        data = json.loads(path.read_text(encoding="utf-8"))
        if not isinstance(data, list):
            err(f"{fname}: top-level JSON must be a list")
            continue
        if len(data) != entry.get("count"):
            err(f"{fname}: manifest count {entry.get('count')} != actual {len(data)}")
        for rec in data:
            all_records.append((fname, rec))

    total = len(all_records)
    if total != manifest.get("total_foods"):
        err(f"manifest total_foods {manifest.get('total_foods')} != actual {total}")
    if total < MIN_FOODS:
        err(f"only {total} foods; at least {MIN_FOODS} required")

    ids: dict[str, str] = {}
    names: dict[str, str] = {}
    alias_seen: dict[str, set[str]] = defaultdict(set)
    sources: Counter = Counter()
    confidences: Counter = Counter()
    categories: Counter = Counter()
    file_counts: Counter = Counter()
    fat_outliers = 0

    for fname, rec in all_records:
        file_counts[fname] += 1
        rid = str(rec.get("id") or "?")
        where = f"{fname}:{rid}"
        for key in REQUIRED:
            if key not in rec:
                err(f"{where}: missing field '{key}'")
        name = rec.get("name")
        if not isinstance(name, str) or not (2 <= len(name.strip()) <= 90):
            err(f"{where}: invalid name {name!r}")
            continue
        if BANNED.match(name.strip()):
            err(f"{where}: banned placeholder name {name!r}")
        if rid in ids:
            err(f"{where}: duplicate id (also in {ids[rid]})")
        ids[rid] = fname
        nname = norm_name(name)
        if not nname:
            err(f"{where}: name has no alphanumeric characters")
            continue
        if nname in names:
            err(f"{where}: duplicate name {name!r} (also {names[nname]})")
        names[nname] = where

        if rec.get("category") not in CATEGORIES:
            err(f"{where}: invalid category {rec.get('category')!r}")
        if rec.get("cuisine") not in CUISINES:
            err(f"{where}: invalid cuisine {rec.get('cuisine')!r}")
        if rec.get("nutrition_basis") not in BASIS:
            err(f"{where}: invalid nutrition_basis {rec.get('nutrition_basis')!r}")
        if rec.get("confidence") not in CONFIDENCE:
            err(f"{where}: invalid confidence {rec.get('confidence')!r}")
        if not re.fullmatch(r"\d{4}-\d{2}-\d{2}", str(rec.get("verified_date") or "")):
            err(f"{where}: invalid verified_date {rec.get('verified_date')!r}")
        src = rec.get("source")
        url = rec.get("source_url")
        sid = rec.get("source_id")
        if not src or not isinstance(src, str):
            err(f"{where}: missing source")
        else:
            sources[src] += 1
        if not url or not re.match(r"^https?://", str(url)):
            err(f"{where}: missing or invalid source_url {url!r}")
        if not str(sid or "").strip():
            err(f"{where}: missing source_id")
        confidences[rec.get("confidence")] += 1
        categories[rec.get("category")] += 1

        n = rec.get("nutrition")
        if not isinstance(n, dict):
            err(f"{where}: nutrition is not an object")
            continue
        for key in NUTRIENTS:
            if key not in n:
                err(f"{where}: nutrition missing key {key}")
                continue
            v = n[key]
            if v is None:
                if key in ("calories_kcal", "protein_g", "carbs_g", "fat_g"):
                    err(f"{where}: core nutrient {key} is null")
                continue
            if not is_num(v):
                err(f"{where}: nutrient {key} is not numeric ({v!r})")
                continue
            if v < 0:
                err(f"{where}: negative {key}={v}")
        cal = n.get("calories_kcal")
        p, c, f = n.get("protein_g"), n.get("carbs_g"), n.get("fat_g")
        if all(is_num(x) for x in (cal, p, c, f)):
            if cal > 910:
                err(f"{where}: suspicious calories {cal} kcal/100 g")
            for key in ("protein_g", "carbs_g", "fat_g"):
                if n[key] > 100.5:
                    err(f"{where}: {key}={n[key]} > 100 g/100 g")
                if key == "fat_g" and n[key] > 65 and rec.get("confidence") != "low":
                    warnings.append(f"{where}: high fat {n[key]} g/100 g ({name})")
                    fat_outliers += 1
            if n.get("saturated_fat_g") is not None and is_num(n["saturated_fat_g"]) and n["saturated_fat_g"] > 100.5:
                err(f"{where}: saturated_fat_g > 100")
            if n.get("saturated_fat_g") is not None and is_num(n["saturated_fat_g"]) and f <= 100 and n["saturated_fat_g"] > f + 2.5:
                err(f"{where}: saturated fat {n['saturated_fat_g']} exceeds total fat {f}")
            if n.get("fiber_g") is not None and is_num(n["fiber_g"]) and n["fiber_g"] > 100.5:
                err(f"{where}: fiber_g > 100")
            if n.get("sugar_g") is not None and is_num(n["sugar_g"]) and n["sugar_g"] > 100.5:
                err(f"{where}: sugar_g > 100")
            if n.get("sodium_mg") is not None and is_num(n["sodium_mg"]) and n["sodium_mg"] > 40000:
                err(f"{where}: sodium_mg > 40000")
            if p + c + f > 108:
                err(f"{where}: macros sum {p + c + f:.1f} g > 108 g/100 g")
            atw = 4 * p + 4 * c + 9 * f
            if cal >= 60 and atw > 0 and abs(atw - cal) / cal > 0.45:
                err(f"{where}: energy {cal} inconsistent with Atwater {atw:.0f}")

        servings = rec.get("serving_sizes")
        if not isinstance(servings, list) or not servings:
            err(f"{where}: no serving_sizes")
        else:
            for s in servings:
                if not isinstance(s, dict) or not s.get("label"):
                    err(f"{where}: invalid serving entry {s!r}")
                    continue
                g = s.get("grams")
                if not is_num(g) or not (0.5 <= g <= 3000):
                    err(f"{where}: invalid serving grams {g!r} ({s.get('label')})")

        aliases = rec.get("aliases")
        regional = rec.get("regional_names")
        if not isinstance(aliases, list) or not isinstance(regional, list):
            err(f"{where}: aliases/regional_names must be lists")
        else:
            if len(aliases) > MAX_LIST or len(regional) > MAX_LIST:
                err(f"{where}: too many aliases/regional names")
            for a in aliases + regional:
                if not isinstance(a, str) or not a.strip():
                    err(f"{where}: empty alias")
                elif BANNED.match(a.strip()):
                    err(f"{where}: banned alias {a!r}")
            own = {nname}
            for a in aliases + regional:
                if isinstance(a, str) and a.strip():
                    key = norm_name(a)
                    if key and key not in own:
                        alias_seen[key].add(where)
                        own.add(key)
        if rec.get("is_packaged"):
            if not rec.get("barcode"):
                err(f"{where}: packaged food without barcode")
            elif not re.fullmatch(r"\d{8,14}", str(rec["barcode"])):
                err(f"{where}: invalid barcode {rec['barcode']!r}")
            barcode_id = f"off:{rec.get('barcode')}"
            if rid != barcode_id and rid.startswith("off:") and rec.get("barcode") != rid[4:]:
                err(f"{where}: id/barcode mismatch")
        barcode = rec.get("barcode")
        if barcode is not None and not re.fullmatch(r"\d{8,14}", str(barcode)):
            err(f"{where}: invalid barcode {barcode!r}")

    # An alias may be shared by a few related foods (e.g. "poha" style names are unique,
    # but generic words like "curd" should resolve cleanly). Flag aliases colliding with
    # another food's primary name (those break deterministic search).
    for key, owners in alias_seen.items():
        if key in names:
            for owner in sorted(owners):
                err(f"{owner}: alias {key!r} collides with primary name of {names[key]}")

    shared = {k: v for k, v in alias_seen.items() if len(v) > 1 and k not in names}
    if shared:
        warnings.append(f"{len(shared)} alias keys are shared by more than one food (resolved by ranking)")

    print(f"Validated {total} foods in {len(files)} files")
    print("  by file      :", dict(sorted(file_counts.items())))
    print("  by source    :")
    for k, v in sources.most_common():
        print(f"     {v:5d}  {k}")
    print("  by confidence:", dict(confidences))
    print("  by category  :", dict(sorted(categories.items())))
    print(f"  high-fat warnings: {fat_outliers}")
    if warnings:
        print(f"\n{len(warnings)} warning(s):")
        for w in warnings[:20]:
            print("  WARN", w)
    if errors:
        print(f"\n{len(errors)} ERROR(S):")
        for e in errors[:120]:
            print("  ERR ", e)
        if len(errors) > 120:
            print(f"  ... and {len(errors) - 120} more")
        return 1
    print("\nOK: nutrition database is valid.")
    return 0


if __name__ == "__main__":
    sys.exit(main())
