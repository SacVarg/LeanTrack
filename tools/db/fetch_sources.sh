#!/usr/bin/env bash
# Download the upstream datasets needed to rebuild LeanTrack's offline food DB.
# Usage: tools/db/fetch_sources.sh   (then run build_food_db.py)
# The generated JSON assets are committed under app/src/main/assets/nutrition,
# so most contributors never need to run this.
set -euo pipefail

HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
DEST="${LEANTRACK_SRC:-$HERE/.sources}"
mkdir -p "$DEST/sr_legacy"

fetch() { # url dest
  if [ -s "$2" ]; then echo "[skip] $2"; else echo "[get ] $1"; curl -fsSL --retry 3 -o "$2" "$1"; fi
}

# 1. INDB (Indian Nutrient Databank, 2024) - recipe-level nutrient calculations.
fetch "https://raw.githubusercontent.com/lindsayjaacks/Indian-Nutrient-Databank-INDB-/main/INDB.xlsx" "$DEST/INDB.xlsx"

# 2. IFCT 2017 (ICMR-NIN) machine-readable composition table (nodef/ifct2017, Zenodo 7088653).
fetch "https://raw.githubusercontent.com/nodef/ifct2017/master/compositions/index.csv" "$DEST/ifct_compositions.csv"
# Regional names (Mal., Tam., Tel., H., ...) for IFCT codes.
fetch "https://raw.githubusercontent.com/nodef/ifct2017/master/descriptions/index.csv" "$DEST/ifct_descriptions.csv"

# 3. USDA FoodData Central SR Legacy (2018-04).
if [ ! -s "$DEST/sr_legacy/food_nutrient.csv" ]; then
  echo "[get ] USDA SR Legacy zip"
  curl -fsSL --retry 3 -o "$DEST/sr_legacy_csv.zip" "https://fdc.nal.usda.gov/fdc-datasets/FoodData_Central_sr_legacy_food_csv_2018-04.zip"
  rm -rf "$DEST/.sr_unzip" && mkdir -p "$DEST/.sr_unzip"
  unzip -q -o "$DEST/sr_legacy_csv.zip" -d "$DEST/.sr_unzip"
  SRC_DIR="$(find "$DEST/.sr_unzip" -maxdepth 2 -name food_nutrient.csv | head -1 | xargs dirname)"
  for f in food.csv food_nutrient.csv nutrient.csv food_portion.csv food_category.csv; do
    cp "$SRC_DIR/$f" "$DEST/sr_legacy/$f"
  done
  rm -rf "$DEST/.sr_unzip" "$DEST/sr_legacy_csv.zip"
fi

# 4. Open Food Facts packaged Indian products (writes curated/off_products.json).
echo "Done. To refresh Open Food Facts products run: python3 tools/db/fetch_off_products.py"
