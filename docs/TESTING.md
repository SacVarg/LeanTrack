# Testing LeanTrack

LeanTrack has three layers of automated checks, all run in CI on every push and pull request.

| Layer | Command | Where |
| --- | --- | --- |
| Nutrition database validation | `python3 tools/db/validate_food_db.py` | CI step + local |
| JVM unit tests | `./gradlew testDebugUnitTest` | CI + local (x86_64 for Robolectric) |
| Android build (R8) | `./gradlew assembleRelease` | CI + local |

## Test suites

### Pure-JVM tests (no Android runtime required)

| Class | Tests | Focus |
| --- | --- | --- |
| `fitness.EnergyCalculatorTest` | 16 | Mifflin–St Jeor BMR/TDEE, deficit/surplus caps, calorie floors, rounding, protein/fat/carbohydrate targets, fibre/sugar/saturated-fat/sodium/water limits, timeline, warnings, adaptive adjustment. |
| `fitness.WeightTrendAnalyzerTest` | 13 | 7-day smoothing, trend direction, weekly change, recommendations (14-day spacing, ±200 step, ±400 cumulative), projection. |
| `fitness.InsightEngineTest` | 7 | Logging streak, 7-day averages, protein/on-target day counts, 30-day weight change, days on plan. |
| `search.FoodSearchEngineTest` | 18 | Normalisation and Indic marks, synonyms/singularisation, exact/prefix/contains/alias/fuzzy ranking, FTS boost, confidence/custom boosts, discovery threshold for short and unmatched queries. |
| `scanner.NutritionLabelParserTest` | 19 | Indian and international label layouts, per-100 g/ml vs per-serving, kJ → kcal, salt → sodium, OCR spacing artifacts, warnings. |
| `scanner.ConsumptionCalculatorTest` | 7 | Serving/gram/ml/pack-fraction calculations. |
| `scanner.BarcodeValidatorTest` | 5 | EAN/UPC normalisation and checksum validation. |
| `data.ProvidersTest` | 5 | Open Food Facts and USDA parsing via MockWebServer, plausibility rejection, provider fallback, `DiscoveryService` sanitisation. |
| `data.DataExporterTest` | 3 | JSON backup format: schema/version, ordering, 2-decimal rounding, omitted nulls, skipped zero-water days, preferences without the USDA key, empty data, file naming. |
| `data.FoodDatabaseAssetsTest` | 10 | **Real bundled assets**: manifest integrity, ≥ 1,500 foods, per-source minimums, schema and non-negative/bounded nutrient values, calorie plausibility (≤ 910 kcal/100 g for pure oils), serving validity, traceable source/source URL/ID, unique IDs and names, alias collisions, Kerala coverage, lookup smoke tests (`idli`, `appam`, `puttu`). |

Total pure-JVM: **103 tests**.

### Robolectric integration tests

These run on an x86_64 host (GitHub Actions `ubuntu-latest`). Robolectric 4.14's native SQLite/graphics runtime does not support Linux aarch64, so on ARM Linux hosts only the pure-JVM suites can execute locally.

| Class | Tests | Focus |
| --- | --- | --- |
| `android.AppFlowTest` | 2 | Seeds the real bundled JSON assets into an in-memory Room database (asserts count = manifest and ≥ 1,500, FTS populated), repository search (`biriyani`, `idli`, `appam`, category filter/sort, unknown food discovery flag), custom food save/search/delete, re-seed no-op, diary snapshot semantics, portion edit, delete, weight upsert/delete, water clamp, DataStore preferences round-trip. |
| `android.DiscoveryFlowTest` | 3 | `DiscoveryProcessor` + `DiscoveryRepository` with a fake provider: sanitised result stored and searchable, `AlreadyFound` dedupe, invalid data rejected + 30-day `NOT_FOUND` cooldown, 3-attempt failure path + 24-hour `FAILED` cooldown, disabled-discovery guard, unconfigured provider skip, WorkManager test initialisation. |

Total Robolectric: **5 tests**.

### What is not covered by automated tests

- Camera capture, Crop UI drag gestures and ML Kit inference itself need a physical device / emulator with a camera; the parser and calculators they feed are unit-tested.
- Compose UI rendering and navigation flows are verified by compilation and manual smoke testing, not instrumented UI tests.

## Running locally

```bash
# 1. Validate the JSON nutrition database (stdlib Python only)
python3 tools/db/validate_food_db.py

# 2. Fast JVM suite (works on any OS/arch with JDK 17)
./gradlew testDebugUnitTest \
  --tests 'com.sacvarg.leantrack.fitness.*' \
  --tests 'com.sacvarg.leantrack.search.*' \
  --tests 'com.sacvarg.leantrack.scanner.*' \
  --tests 'com.sacvarg.leantrack.data.FoodDatabaseAssetsTest' \
  --tests 'com.sacvarg.leantrack.data.ProvidersTest'

# 3. Full suite, including Robolectric (x86_64 only)
./gradlew testDebugUnitTest
```

HTML reports: `app/build/reports/tests/testDebugUnitTest/index.html`. JUnit XML: `app/build/test-results/testDebugUnitTest/`.

## Adding data or tests

- After changing anything in `tools/db/` or `app/src/main/assets/nutrition/`, re-run `build_food_db.py` (if regenerating) and both `validate_food_db.py` and `FoodDatabaseAssetsTest`. The manifest's `total_foods`, `files[].count` and `files[].bytes` must match the files on disk.
- If a new provider or discovery rule is added, extend `ProvidersTest` with MockWebServer responses and rejection cases.
