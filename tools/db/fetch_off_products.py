#!/usr/bin/env python3
"""Fetch Indian packaged-food nutrition data from Open Food Facts.

Usage:
    python3 tools/db/fetch_off_products.py

Writes tools/db/curated/off_products.json. The output is committed so the
database build is reproducible without network access. Open Food Facts data is
available under the ODbL licence (see https://world.openfoodfacts.org/terms-of-use).
"""
from __future__ import annotations

import json
import re
import sys
import time
import urllib.parse
import urllib.request
from datetime import date
from pathlib import Path

OUT = Path(__file__).resolve().parent / "curated" / "off_products.json"
UA = "LeanTrack/1.0 (https://github.com/SacVarg/LeanTrack; nutrition data build script)"

QUERIES = [
    # Top Indian packaged-food brands (biscuits, snacks, dairy, beverages, etc.)
    "Britannia", "Parle", "Amul", "Maggi", "Nestle India", "Cadbury", "Haldiram",
    "Mother Dairy", "Lays", "Kurkure", "Bingo", "Bournvita", "Horlicks", "Complan",
    "Boost", "MTR", "Gits", "Aashirvaad", "Fortune", "Saffola", "Sundrop", "Dabur",
    "Patanjali", "Tata Tea", "Red Label", "Nescafe", "Bru", "Frooti", "Maaza",
    "Thums Up", "Sprite", "Coca Cola", "Pepsi", "Real juice", "Tropicana", "Red Bull",
    "Sting", "Limca", "Appy", "Paper Boat", "Balaji", "Wagh Bakri", "Everest",
    "MDH", "Yoga Bar", "The Whole Truth", "Protinex", "Ensure", "Pediasure",
    "Kelloggs", "Quaker Oats", "Saffola Oats", "Bagrrys", "Timios", "Slurrp Farm",
    "Hersheys India", "Oreo India", "Hide Seek", "Good Day", "Bourbon", "Little Hearts",
    "Bingo Mad Angles", "Uncle Chipps", "Cheetos India", "Kissan", "Veeba", "Dr Oetker",
    "Domino's", "Act II", "Pintola", "MyFitness", "Nutrela", "Sofit", "Epigamia",
    "Yakult", "Go Cheese", "Kwality Walls", "Havmor", "Vadilal", "Baskin Robbins",
    # Category searches
    "biscuit india", "namkeen india", "chips india", "instant noodles india",
    "protein bar india", "breakfast cereal india", "peanut butter india",
    "ice cream india", "chocolate india", "soft drink india", "fruit juice india",
    "lassi india", "paneer india", "ghee india", "atta india", "besan india",
    "ready to eat india", "ready to cook india", "masala india", "pasta india",
    "bread india", "milk tetra pack india", "curd india", "sprouts india",
    "muesli india", "granola india", "chikki india", "energy drink india",
    "coconut water india", "tea bags india", "coffee india", "milk powder india",
]


def fetch(query: str, page_size: int = 24) -> list[dict]:
    params = {
        "search_terms": query,
        "search_simple": "1",
        "action": "process",
        "json": "1",
        "page_size": str(page_size),
        "fields": "code,product_name,brands,quantity,serving_size,nutriments,categories_tags,url,countries_tags",
    }
    url = "https://in.openfoodfacts.org/cgi/search.pl?" + urllib.parse.urlencode(params)
    req = urllib.request.Request(url, headers={"User-Agent": UA, "Accept": "application/json"})
    with urllib.request.urlopen(req, timeout=40) as resp:
        payload = json.loads(resp.read().decode("utf-8", errors="replace"))
    return payload.get("products", []) or []


def num(value) -> float | None:
    if isinstance(value, bool):
        return None
    if isinstance(value, (int, float)):
        return float(value)
    if isinstance(value, str):
        try:
            return float(value.replace(",", ".").strip())
        except ValueError:
            return None
    return None


def parse_servings(value) -> float | None:
    if not value:
        return None
    m = re.search(r"(\d+(?:[.,]\d+)?)\s*(?:g|ml)\b", str(value), re.I)
    return float(m.group(1).replace(",", ".")) if m else None


def clean_text(value) -> str:
    return re.sub(r"\s+", " ", str(value or "")).strip()


def is_indian(product: dict, query: str) -> bool:
    tags = [str(t).lower() for t in (product.get("countries_tags") or [])]
    if not tags:
        return True
    if "en:india" in tags:
        return True
    # Brand-specific queries may legitimately return global products sold in India.
    return True


def normalize(product: dict, query: str) -> dict | None:
    code = clean_text(product.get("code"))
    if not re.fullmatch(r"\d{8,14}", code):
        return None
    name = clean_text(product.get("product_name"))
    brand = clean_text(product.get("brands")).split(",")[0].strip()
    if len(name) < 2 or not brand:
        return None
    n = product.get("nutriments") or {}
    kcal = num(n.get("energy-kcal_100g"))
    if kcal is None:
        kj = num(n.get("energy_100g"))
        if kj is not None:
            kcal = kj / 4.184
    protein = num(n.get("proteins_100g"))
    carbs = num(n.get("carbohydrates_100g"))
    fat = num(n.get("fat_100g"))
    if None in (kcal, protein, carbs, fat):
        return None
    # Sanity validation of label data entered by OFF contributors.
    if not (0 <= kcal <= 900) or any(not (0 <= v <= 100) for v in (protein, carbs, fat)):
        return None
    if protein + carbs + fat > 105:
        return None
    macro_kcal = 4 * protein + 4 * carbs + 9 * fat
    if macro_kcal > 40 and abs(macro_kcal - kcal) > max(90.0, 0.45 * max(kcal, macro_kcal)):
        return None
    sat = num(n.get("saturated-fat_100g"))
    fiber = num(n.get("fiber_100g"))
    sugars = num(n.get("sugars_100g"))
    sodium_g = num(n.get("sodium_100g"))
    if sodium_g is None:
        salt_g = num(n.get("salt_100g"))
        sodium_g = salt_g / 2.5 if salt_g is not None else None
    nutrition = {
        "calories_kcal": round(kcal, 1),
        "protein_g": round(protein, 2),
        "carbs_g": round(carbs, 2),
        "fat_g": round(fat, 2),
        "fiber_g": round(fiber, 2) if fiber is not None and 0 <= fiber <= 100 else None,
        "sugar_g": round(sugars, 2) if sugars is not None and 0 <= sugars <= 100 else None,
        "saturated_fat_g": round(sat, 2) if sat is not None and 0 <= sat <= 100 else None,
        "sodium_mg": round(sodium_g * 1000, 1) if sodium_g is not None and 0 <= sodium_g <= 30 else None,
    }
    liquid = any(k in name.lower() for k in (
        "drink", "juice", "water", "cola", "soda", "tea", "coffee", "milk", "lassi",
        "shake", "beverage", "energy", "soft", "tonic", "buttermilk", "chaas", "soda"))
    basis = "per_100ml" if liquid and any(
        str(c).lower() in ("en:beverages", "en:drinks", "en:beverages-and-beverages-alternatives")
        for c in (product.get("categories_tags") or [])) else "per_100g"
    serving_g = parse_servings(product.get("serving_size"))
    return {
        "barcode": code,
        "name": name,
        "brand": brand,
        "quantity": clean_text(product.get("quantity")) or None,
        "serving_size": clean_text(product.get("serving_size")) or None,
        "serving_grams": serving_g,
        "nutrition_basis": basis,
        "nutrition": nutrition,
        "source": "Open Food Facts",
        "source_id": code,
        "source_url": f"https://world.openfoodfacts.org/product/{code}",
        "confidence": "medium",
        "retrieved_date": date.today().isoformat(),
        "matched_query": query,
    }


def main() -> int:
    products: dict[str, dict] = {}
    queries = sys.argv[1:] or QUERIES
    for i, q in enumerate(queries):
        try:
            results = fetch(q)
        except Exception as exc:  # noqa: BLE001 - network fetch script reports and continues
            print(f"[warn] {q!r}: {exc}", file=sys.stderr)
            time.sleep(1.0)
            continue
        kept = 0
        for p in results:
            item = normalize(p, q)
            if not item or not is_indian(p, q):
                continue
            if item["barcode"] not in products:
                products[item["barcode"]] = item
                kept += 1
        print(f"[{i + 1}/{len(queries)}] {q!r}: {len(results)} results, {kept} new")
        time.sleep(0.35)
    OUT.parent.mkdir(parents=True, exist_ok=True)
    OUT.write_text(json.dumps(list(products.values()), indent=1, ensure_ascii=False), encoding="utf-8")
    print(f"wrote {len(products)} products to {OUT}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
