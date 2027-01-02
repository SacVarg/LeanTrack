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
| `fitness.EnergyCalculatorTest` | 17 | Mifflin–St Jeor BMR/TDEE, deficit/surplus caps, calorie floors, rounding, protein/fat/carbohydrate targets, fibre/sugar/saturated-fat/sodium/water limits, timeline, warnings, adaptive adjustment, underweight-goal refusal. |
| `fitness.WeeklyTargetSafetyTest` | 13 | All 13 weekly options, intensity bands, 0.1–2.0 kg/week, 7,700 kcal/kg deficit math, desired vs recommended preservation, unsafe pace capping/recommendation, 1 % body-weight guideline, Fast caution, gain >0.5 safety, refusal for under-18 / underweight current BMI / underweight goal BMI, maintenance preserved pace, floor. |
| `ui.ProfilePaceTest` | 2 | `ProfileDraft.toProfileOrNull` preserves all 13 selected paces without clamping, round-trips draft ↔ profile, keeps pace through maintenance and back to fat loss. |
| `fitness.WeightTrendAnalyzerTest` | 13 | 7-day smoothing, trend direction, weekly change, recommendations (14-day spacing, ±200 step, ±400 cumulative), projection. |
| `fitness.InsightEngineTest` | 7 | Logging streak, 7-day averages, protein/on-target day counts, 30-day weight change, days on plan. |
| `search.FoodSearchEngineTest` | 18 | Normalisation and Indic marks, synonyms/singularisation, exact/prefix/contains/alias/fuzzy ranking, FTS boost, confidence/custom boosts, discovery threshold for short and unmatched queries. |
| `scanner.NutritionLabelParserTest` | 19 | Indian and international label layouts, per-100 g/ml vs per-serving vs per-pack, kJ → kcal, salt → sodium, OCR spacing artifacts, warnings. |
| `scanner.NutritionLabelReworkTest` | 20 | Representative fixtures (Indian, chocolate, biscuits, chips, cereal, protein bar, US Nutrition Facts, blurry OCR), structured box-based spatial columns, ambiguous decimals (`0 01 g`, `001 g`, `1.0 g` hazard), kcal/kJ disagreement, salt/sodium separation, validation engine, multi-pass combiner and diagnostics. |
| `scanner.FoodCalculatorTest` | 17 | `caloriesFrom100g`/`caloriesFromServing`/`caloriesFromPackage` (150 g @ 520 kcal/100 g = 780; 30 g serving, 156 kcal, 5 servings = 780), per-serving and per-pack conversion, package/serving weight prompts and fill-in, added sugar/trans fat parsing & scaling, kJ, missing vs zero, credible declared energy vs macro fallback, macro-derived estimate marking, dual-column no double counting, consumption presets and remaining values, invalid/zero rejection, food-record calculations. |
| `scanner.ConsumptionCalculatorTest` | 7 | Serving/gram/ml/pack-fraction calculations. |
| `scanner.BarcodeValidatorTest` | 5 | EAN/UPC normalisation and checksum validation. |
| `data.ProvidersTest` | 5 | Open Food Facts and USDA parsing via MockWebServer, plausibility rejection, provider fallback, `DiscoveryService` sanitisation. |
| `data.DataExporterTest` | 3 | JSON backup format: schema/version, ordering, 2-decimal rounding, omitted nulls, skipped zero-water days, preferences without the USDA key, empty data, file naming. |
| `data.FoodDatabaseAssetsTest` | 10 | **Real bundled assets**: manifest integrity, ≥ 1,500 foods, per-source minimums, schema and non-negative/bounded nutrient values, calorie plausibility (≤ 910 kcal/100 g for pure oils), serving validity, traceable source/source URL/ID, unique IDs and names, alias collisions, Kerala coverage, lookup smoke tests (`idli`, `appam`, `puttu`). |

Total pure-JVM: **156 tests** (fixtures in `app/src/test/resources/fixtures/`).

### Robolectric integration tests

These run on an x86_64 host (GitHub Actions `ubuntu-latest`). Robolectric 4.14's native SQLite/graphics runtime does not support Linux aarch64, so on ARM Linux hosts only the pure-JVM suites can execute locally.

| Class | Tests | Focus |
| --- | --- | --- |
| `android.AppFlowTest` | 2 | Seeds the real bundled JSON assets into an in-memory Room database (asserts count = manifest and ≥ 1,500, FTS populated), repository search (`biriyani`, `idli`, `appam`, category filter/sort, unknown food discovery flag), custom food save/search/delete, re-seed no-op, diary snapshot semantics, portion edit, delete, weight upsert/delete, water clamp, DataStore preferences round-trip. |
| `android.DiscoveryFlowTest` | 3 | `DiscoveryProcessor` + `DiscoveryRepository` with a fake provider: sanitised result stored and searchable, `AlreadyFound` dedupe, invalid data rejected + 30-day `NOT_FOUND` cooldown, 3-attempt failure path + 24-hour `FAILED` cooldown, disabled-discovery guard, unconfigured provider skip, WorkManager test initialisation. |
| `android.WeeklyTargetPersistenceTest` | 2 | Saves every 0.1–2.0 weekly pace to DataStore, restores it via a fresh `UserPreferences` instance and verifies the plan uses the exact requested pace/deficit with safety limits; unsafe 1.5 kg/week on a 60 kg profile persists unchanged while the plan exposes the 0.6 kg/week safe recommendation and higher target. |

Total Robolectric: **7 tests**. Grand total: **163 tests**.

### What is not covered by automated tests

- Camera capture, Crop UI drag gestures, perspective warp and ML Kit inference itself need a physical device / emulator with a camera; the structured parser, validation engine, combiner, diagnostics and calculators they feed are unit-tested.
- Compose UI rendering and navigation flows (including the calculator scan hand-off, edit form and diary confirmation dialog) are verified by compilation and manual smoke testing, not instrumented UI tests.
- Diary logging from the calculator is covered indirectly by `AppFlowTest` diary snapshot tests and `FoodCalculatorTest.per100Nutrition` conversions; the Compose click-through is not automated.

## Running locally

```bash
# 1. Validate the JSON nutrition database (stdlib Python only)
python3 tools/db/validate_food_db.py

# 2. Fast JVM suite (works on any OS/arch with JDK 17)
./gradlew testDebugUnitTest \
  --tests 'com.sacvarg.leantrack.fitness.*' \
  --tests 'com.sacvarg.leantrack.search.*' \
  --tests 'com.sacvarg.leantrack.scanner.*' \
  --tests 'com.sacvarg.leantrack.ui.ProfilePaceTest' \
  --tests 'com.sacvarg.leantrack.data.FoodDatabaseAssetsTest' \
  --tests 'com.sacvarg.leantrack.data.ProvidersTest'

# 3. Full suite, including Robolectric (x86_64 only)
./gradlew testDebugUnitTest
```

HTML reports: `app/build/reports/tests/testDebugUnitTest/index.html`. JUnit XML: `app/build/test-results/testDebugUnitTest/`.

## Adding data or tests

- After changing anything in `tools/db/` or `app/src/main/assets/nutrition/`, re-run `build_food_db.py` (if regenerating) and both `validate_food_db.py` and `FoodDatabaseAssetsTest`. The manifest's `total_foods`, `files[].count` and `files[].bytes` must match the files on disk.
- If a new provider or discovery rule is added, extend `ProvidersTest` with MockWebServer responses and rejection cases.
