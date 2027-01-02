# LeanTrack

**LeanTrack** is a privacy-friendly, offline-first Android app for sustainable fat loss, built for Indian — and especially Kerala — kitchens. It pairs a transparent calorie/macro plan with a 2,509-food offline nutrition database, fast fuzzy search, an on-device nutrition-label scanner, a standalone Food Calorie Calculator (whole pack, per serving and your portion), a daily diary, weight-trend analytics and adaptive (but always user-approved) plan adjustments.

No account. No ads. No analytics. No personal data leaves the device.

<p>
  <img alt="Kotlin" src="https://img.shields.io/badge/Kotlin-2.0.21-7F52FF?style=flat-square">
  <img alt="Android" src="https://img.shields.io/badge/Android-8.0%2B%20(API%2026–35)-3DDC84?style=flat-square">
  <img alt="Compose" src="https://img.shields.io/badge/Jetpack%20Compose-Material%203-4285F4?style=flat-square">
  <img alt="Offline" src="https://img.shields.io/badge/Offline--first-2%2C509%20foods-orange?style=flat-square">
</p>

---

## Download & install

1. Open the [**Releases**](https://github.com/SacVarg/LeanTrack/releases) page.
2. Download the latest `LeanTrack-vX.Y.Z.apk`.
3. On your Android phone (Android 8.0 / API 26 or newer), open the APK and allow **Install unknown apps** for your browser or file manager when prompted.
4. Launch **LeanTrack**, complete the short onboarding, and start logging.

> **Note on signing:** Tagged LeanTrack releases are signed with the persistent release keystore configured in the `LEANTRACK_KEYSTORE_*` repository secrets, so future versions can update over an installed copy. Non-tag CI builds fall back to the Android debug keystore for testing. Older releases (up to v1.3.0) were each signed with a different debug key, so uninstall that copy once before installing a persistently signed release.

Every push to `main` also uploads an APK artifact from the **Actions** tab (`LeanTrack-<ref>-apk`).

---

## Features

### Onboarding & plan
- Five-step onboarding: about you (name, sex, age, height, weight), routine (activity level), goal weight & pace, diet style (vegetarian / eggetarian / non-vegetarian / vegan), and a live plan preview.
- **Mifflin–St Jeor** resting energy, activity-adjusted maintenance (TDEE), and a pace-based deficit or surplus (1 kg ≈ 7,700 kcal; daily deficit = weekly target × 7,700 ÷ 7).
- **Weekly target scale (fat loss)**: 13 discrete options — 0.1, 0.2, 0.3, 0.4, 0.5, 0.6, 0.7, 0.8, 0.9, 1.0, 1.2, 1.5 and 2.0 kg/week — grouped into intensity bands: Gradual 0.1–0.3, Moderate 0.4–0.6, Fast 0.7–1.0 and Aggressive above 1.0. Gain options stay conservative at 0.1–0.5 kg/week.
- **Propagation**: the exact selected pace is saved from onboarding into the profile, shown and editable in Onboarding, Plan and Profile, restored from DataStore on restart, and drives the calorie plan. It is never silently clamped or rewritten.
- **Safety guardrails**: deficit capped at 25 % of TDEE, surplus capped at 15 %, daily calories never below a sex-specific floor (1,200 kcal female / 1,500 kcal male), target rounded to the nearest 10 kcal. The plan separates your **desired goal** (selected pace and theoretical target) from LeanTrack's **recommended safe target** (1 % of body weight/week, max 1.0 kg/week), warns on Fast pace, and refuses a fat-loss deficit for under-18s, a current BMI below 18.5 or a goal BMI below 18.5 while keeping maintenance. You can apply the safer recommendation with one tap; the slider value stays visible and unchanged otherwise.
- The pace slider is rendered in Onboarding, Plan and Profile with a prominent selected-pace card, daily kcal and % body-weight/week readout, band legend, safety banners and a minimum-healthy-weight hint.
- **Macro & limit targets**: protein by diet preference, fat as a share of calories, carbs by difference, fibre 14 g per 1,000 kcal, added-sugar and saturated-fat limits under 10 % of energy, sodium under 2,000 mg, water 35 ml/kg (clamped 1.5–4.5 L).
- Full methodology is shown in-app on the **Plan** tab — no black boxes.

### Food database (offline, 2,509 foods)
- **2,509 validated foods** shipped as modular JSON assets (12 files + manifest), loaded into Room on first launch and indexed with SQLite FTS4.
- Coverage: IFCT 2017 raw foods, INDB 2024 Indian recipes, USDA SR Legacy international foods, Open Food Facts packaged products sold in India, and 49 calculated Kerala/Indian classics (parotta, puttu, kadala curry, meen pollichathu, …).
- Every record carries `source`, `source_id`, `source_url`, `verified_date`, `confidence` (high / medium / low) and provenance metadata shown in the app.
- No LLM-generated or invented nutrition values: the entire pipeline is reproducible in [`tools/db/`](tools/db/README.md) and checked by [`validate_food_db.py`](tools/db/validate_food_db.py) plus unit tests.

### Smart search
- Typo-tolerant, token-prefix and fuzzy search across names, aliases and romanised regional names (e.g. *biriyani* → Biryani, *appam*, *kadala*, *puttu*), with a synonym map, light singularisation and ranking by match quality.
- FTS4 pre-filter, category chips, sort options (relevance / name / calories / protein), browse-all, recent history learning, and an empty state that offers custom foods or online discovery.
- Category and cuisine boosts, plus confidence and custom-food boosts so the best-matching everyday foods surface first.

### Diary & daily tracking
- Four meals (breakfast, lunch, snack, dinner), date navigation, weekly calorie bar chart against target.
- Portion entry by gram, millilitre or named serving (idli, dosa, cup, bowl, parotta, …), with instant calorie/macro preview.
- Edit portion or meal, delete entries, and **snapshot semantics**: diary entries keep the nutrition values at logging time, so later edits to a custom food never rewrite history.
- Custom foods (per 100 g or 100 ml) with nutrition, serving sizes and category.
- Water tracker (+250 / +500 / −250 ml) on the Home screen.

### Progress & insights
- Weight log with quick entry for today/yesterday, editable history and delete.
- Chart of raw weigh-ins plus a 7-day smoothed trend line and goal-weight target line.
- Weekly trend analysis (`WeightTrendAnalyzer`): 7-day change, total change, direction (losing / gaining / stable / insufficient).
- **Adaptive plan check**: after ≥ 14 days and ≥ 5 weigh-ins (with entries in both the latest and previous 7-day windows), compares recent trend with the plan and may suggest a change of up to ±200 kcal/day (cumulative limit ±400, at most once every 14 days). The user chooses whether to apply, decline or reset it.
- Projected weight path toward the goal date.
- Insights: logging streak, days logged in the last 7 days, days within 10 % of target, averages for calories, protein and fibre, protein-target days, 30-day weight change and days on plan.

### Barcode & nutrition-label scanner
- CameraX preview with ML Kit **on-device** barcode scanning (torch toggle, manual barcode fallback, gallery image pick).
- Barcode lookup order: offline database → Open Food Facts (when online discovery is enabled) → guided custom-food entry.
- Nutrition-label scanning: capture or pick an image, drag the four corners to apply a perspective crop, rotate or retake, then run an on-device, bounded multi-pass ML Kit OCR pipeline (`LabelScanPipeline`) over the original, an enhanced grayscale/contrast/sharpened variant and (when needed) a tight crop. Structured ML Kit blocks/lines/elements with bounding boxes are preserved so `NutritionLabelParser` can parse Indian and international label layouts spatially (per 100 g/ml, per serving, per pack, dual per-100/per-serving columns, kJ/kcal, salt/sodium kept separate, saturated fat, trans fat, total/added sugars, fibre), then review and correct every field before saving.
- Parser uncertainty metadata: missing core nutrients, unusual values, energy/macronutrient mismatches, kJ conversion, salt-derived sodium, OCR digit/decimal ambiguity (for example `0 01 g` or `001 g` is never silently read as `1 g`), blurry/empty scans, multi-pass disagreement and dual-column layouts are flagged as warnings, `validationIssues` and `uncertainFields` instead of being invented or treated as zero. The review screen highlights uncertain fields, shows the original photo and requires explicit confirmation before saving; debug builds additionally show a diagnostics panel (never written to production logs).
- Portion calculator converts per-100 g/ml values to the amount you will eat (servings, grams, ml, pack fraction), saves the product as a custom food and adds it directly to the current meal.

### Food Calorie Calculator (standalone)
Open from the Home quick action or the calculator icon in food search. Three entry methods:
- **Scan nutrition label** — reuses the CameraX + ML Kit OCR flow (camera capture, gallery upload, four-corner crop, rotate, retake). OCR results open in the calculator with uncertain fields highlighted, an editable form and the original photo/OCR text for comparison.
- **Search food database** — searches the offline 2,509-food database first; when there is no match and online discovery is enabled, you can queue the existing Open Food Facts / USDA lookup. Picked foods use their per-100 g/ml values and named serving sizes.
- **Manual entry** — product name, brand, calories per 100 g/ml or per serving (kcal or kJ), protein, carbs, fat, saturated/trans fat, total/added sugars, fibre, sodium, serving size, servings per pack and net/package weight. Blank stays missing (never silently zero).

Calculations use a reusable, pure-Kotlin `FoodCalculator` engine:
- `caloriesFrom100g()`, `caloriesFromServing()`, `caloriesFromPackage()`, `calculateConsumedCalories()` and `calculateConsumedMacros()`.
- Example: 150 g at 520 kcal/100 g = **780 kcal**; 30 g serving at 156 kcal/serving with 5 servings = **780 kcal**.
- One canonical per-100 source; per-serving labels are converted only with a known serving weight, and per-serving and per-100 columns are never added or double-counted. Declared energy is preferred when credible; if energy is missing or implausible, calories are estimated from protein/carbs/fat (4/4/9) and clearly marked as an estimate. kJ is converted at 4.184 kJ/kcal.
- Missing serving size or package weight is requested inline; you can fill it in without losing the declared values.
- Results screen has three sections: **Entire product**, **Per serving** and **Your consumption** with live updates for whole pack, half pack, 1/3 pack, 1 or 1/2 serving, or custom g/ml or servings, including remaining quantity, % eaten and remaining calories.
- Optional diary logging asks for the meal, shows a confirmation dialog, and logs only the user-confirmed consumed quantity (converted to grams/ml with correct macro snapshot) — a whole pack is never logged automatically. Results update the diary and home totals.
- Barcode validation (EAN-8/12/13/14, UPC-A, GS1 checksum).
- All OCR runs on-device; label images stay in the app cache and are never uploaded.

### Online discovery (optional, on by default, one switch to turn off)
- Toggle in **Profile & settings → Online food discovery**; the app is fully functional offline with it off.
- When the offline database has no strong match, LeanTrack can queue a background lookup via **WorkManager** (unique work `food_discovery_sync`, network-constrained, exponential backoff).
- Providers:
  - **Open Food Facts** (search + barcode v2 API) — no key required.
  - **USDA FoodData Central** — optional API key (built in via `USDA_API_KEY` build property/env, or a per-device override key saved in settings); skipped cleanly when not configured.
- Results are sanitised (plausibility bounds, macro/sat-fat consistency, name/length rules) and stored with source attribution and `medium`/`low` confidence, then become searchable offline.
- Request de-duplication, 30-day “not found” cooldown, 24-hour failure cooldown, and a cap of three attempts before a request is parked as failed.
- Only the search term or barcode is sent — never profile, diary, weight, device or account data.

### Backup & export
- **Export my data**: choose a location with Android's file picker and save a readable JSON backup of your profile, diary, weigh-ins, water log, custom foods and settings (schema v1, date-stamped filename). Nothing is uploaded, and the export excludes your optional USDA API key and scan images.
- Import/restore is not included in this version; the export is a plain JSON snapshot for safekeeping or your own analysis.

### Privacy & security
- No login, no ads, no analytics SDK, no crash reporter, no third-party trackers.
- All user data lives in a private on-device Room database and DataStore; Android cloud backup is disabled (`android:allowBackup="false"`).
- Internet permission is used only for opt-in online discovery and barcode lookups; camera permission only for the scanner.
- All food assets are bundled; the app works fully in airplane mode.
- No API keys are committed. `USDA_API_KEY` is injected at build time from Gradle property / environment / GitHub secret, and a user-supplied key is stored only in on-device preferences.

---

## Screens

| Tab | What it does |
| --- | --- |
| **Home** | Today's calorie ring, macro and fibre/limit bars, meals with quick add, Food Calorie Calculator quick action, water tracker, quick weight entry, weekly insight summary, adaptive-adjustment prompt. |
| **Diary** | Day-by-day diary with date navigation, energy breakdown, weekly bar chart, per-meal entries with edit/delete, and food search. |
| **Progress** | Weight trend chart, log/delete weigh-ins, adaptive plan check, projected path, insights tiles, weight history. |
| **Plan** | Current targets, timeline & projection, macro/limit progress, plan editor (goal weight, pace, activity, diet), methodology and safety notes. |
| **Profile** | Profile editor, appearance (system/light/dark), discovery toggle with privacy explanation, optional USDA key override, food database stats, sources & attribution, privacy statement, about/version. |

On-demand routes: onboarding, food search (per date/meal), scanner (barcode + label crop/OCR/review), Food Calorie Calculator and its label-scan mode, custom food.

---

## Architecture

LeanTrack is a single `:app` module written in Kotlin with Jetpack Compose (Material 3), Room, DataStore, WorkManager, CameraX, ML Kit and OkHttp/kotlinx.serialization.

```
app/src/main/java/com/sacvarg/leantrack/
├── core/model/        Immutable domain models (Food, UserProfile, EnergyPlan, DiaryEntry, …)
├── data/
│   ├── db/            Room entities, DAOs, database, FtsIndex (FTS4 sync)
│   ├── export/        DataExporter (JSON backup of user data)
│   ├── prefs/         DataStore preferences (profile, onboarding, settings, history, catalogs)
│   ├── seed/          FoodAssetSeeder (JSON assets → Room + FTS)
│   ├── remote/        NutritionProvider, Open Food Facts, USDA FDC, DiscoveryService
│   ├── repository/    FoodRepository, DiaryRepository, ProgressRepository, DiscoveryRepository, DiscoveryProcessor
│   └── work/          FoodDiscoveryWorker + DiscoveryScheduler
├── fitness/           EnergyCalculator, WeightTrendAnalyzer, InsightEngine (pure Kotlin)
├── search/            FoodSearchEngine + SearchText (pure Kotlin, JVM-testable)
├── scanner/           BarcodeValidator, NutritionLabelParser, OcrModels, NutritionValidationEngine, NutritionOcrCombiner, LabelScanPipeline, ConsumptionCalculator, FoodCalculator
├── ui/
│   ├── theme/         Material 3 light/dark theme
│   ├── components/    Reusable cards, fields, chips, rings, bars, Canvas charts (LineChart, BarChart, Sparkline)
│   ├── screens/       Onboarding, Home, Diary, Search, FoodDetail, Progress, Plan, Profile, Scanner, LabelReview, CustomFood, FoodCalorieCalculator
│   ├── navigation/    Navigation Compose graph (5 bottom tabs + scanner/search/custom food/calculator)
│   ├── util/          Formatting helpers
│   └── AppViewModel.kt Single ViewModel exposing StateFlows + actions
├── AppContainer.kt    Manual dependency injection (no Hilt)
├── LeanTrackApp.kt    Application
└── MainActivity.kt    Edge-to-edge Compose host
```

Design highlights:

- **Offline-first**: the bundled JSON database is loaded into Room on first launch (re-seeded when `dataset_version` changes); every search/read path works without a network.
- **Pure-Kotlin logic**: calculators, search ranking, parser and trend analysis are free of Android dependencies so they are fast to unit test on the JVM; UI and persistence stay thin.
- **Single source of truth**: Room + DataStore flows drive Compose state; the ViewModel combines them into UI state.
- **No hidden magic**: manual DI via `AppContainer`, no reflection-based DI framework, default WorkManager factory, explicit ProGuard rules for serialization/Room/ML Kit/OkHttp.

More detail: [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md).

---

## Food database

| Metric | Value |
| --- | --- |
| Total foods | **2,509** (requirement ≥ 1,500) |
| ICMR–NIN IFCT 2017 (raw foods) | 539 |
| INDB 2024 Indian recipes | 888 |
| USDA FoodData Central SR Legacy | 278 |
| Open Food Facts (packaged, India) | 755 |
| LeanTrack calculated recipes (Kerala/Indian) | 49 |
| Confidence | high 817 · medium 1,677 · low 15 |
| Excluded by validation | 21 duplicates/inconsistent rows (documented in `tools/db/build_report.json`) |

| Source | Attribution / licence |
| --- | --- |
| **IFCT 2017** — Indian Food Composition Tables, ICMR-NIN | Factual data, attributed to ICMR-NIN; machine-readable tables via `nodef/ifct2017` (Zenodo 7088653). |
| **INDB 2024** — Indian Nutrient Databank | CC BY 4.0, `lindsayjaacks/Indian-Nutrient-Databank-INDB-`. |
| **USDA FoodData Central — SR Legacy (2018-04)** | Public domain (USDA). |
| **Open Food Facts** | ODbL 1.0 — https://world.openfoodfacts.org/terms-of-use. |
| **LeanTrack curated recipes** | Calculated from IFCT 2017 ingredient data; recipe definitions MIT (LeanTrack). |

The build pipeline, schema, quality filters and source fetch scripts live in [`tools/db/`](tools/db/README.md). `tools/db/validate_food_db.py` enforces uniqueness, required fields, non-negative/sane nutrient bounds, calorie plausibility, serving validity and source traceability, and is run both in unit tests and in CI.

---

## Tests

| Suite | What it covers |
| --- | --- |
| `fitness.EnergyCalculatorTest` | BMR/TDEE, deficits/surpluses, caps, floors, macros, limits, timeline, warnings, underweight-goal refusal. |
| `fitness.WeeklyTargetSafetyTest` | All 13 weekly options, intensity bands, 7,700 kcal/kg deficit math, desired-vs-recommended targets, 1 % body-weight limit, Fast caution, gain >0.5 safety, refusal for under-18/underweight/goal BMI <18.5, floors. |
| `ui.ProfilePaceTest` | ProfileDraft preserves every selected pace (including through maintenance and back), draft → profile → draft round-trip. |
| `fitness.WeightTrendAnalyzerTest` | Smoothing, weekly trend direction, adaptive recommendations, adjustment spacing/cumulative limits, projection. |
| `fitness.InsightEngineTest` | Streaks, 7-day averages, on-target days, 30-day change. |
| `search.FoodSearchEngineTest` | Normalisation, synonyms, Indic marks, typos, ranking, discovery thresholds. |
| `scanner.NutritionLabelParserTest` | Label parsing (Indian/international layouts), per-serving/per-pack, dual columns, kJ, warnings. |
| `scanner.NutritionLabelReworkTest` | Fixture-driven OCR/parser rework: Indian/chocolate/biscuit/chips/cereal/protein-bar/US labels, spatial box-based columns, ambiguous decimals (`0 01 g`, `001 g`), kJ/kcal disagreement, salt/sodium distinction, validation engine, multi-pass combiner and diagnostics. |
| `scanner.FoodCalculatorTest` | Whole-package/serving/consumption math, per-serving and per-pack conversion, kJ, missing vs zero, credible energy fallback, macro-derived estimates, package/serving weight prompts, added sugar/trans fat, remaining quantities, invalid amounts. |
| `scanner.ConsumptionCalculatorTest`, `BarcodeValidatorTest` | Serving/gram/ml/pack-fraction calculations and barcode checksums. |
| `data.FoodDatabaseAssetsTest` | Real bundled assets: ≥ 1,500 foods, manifest integrity, schema, bounds, sources, uniqueness. |
| `data.ProvidersTest` (MockWebServer) | Open Food Facts & USDA parsing, error handling, discovery fallback and sanitisation. |
| `data.DataExporterTest` | JSON backup contents, ordering/rounding, omitted nulls and USDA key, empty-data export, file naming. |
| `android.AppFlowTest` (Robolectric) | Real assets → Room seeding, FTS, search, custom foods, diary snapshot/portion edits, weights, water, preferences. |
| `android.DiscoveryFlowTest` (Robolectric) | Request queueing, sanitisation, cooldowns, failure backoff, disabled-mode behaviour, WorkManager setup. |
| `android.WeeklyTargetPersistenceTest` (Robolectric) | Weekly pace saved to DataStore, restored by a fresh preferences instance for all 13 options, and unsafe pace persisted exactly while the plan exposes a safer recommendation. |

Totals: **136 pure-JVM tests** and **7 Robolectric integration tests** (143 total).

```bash
# All JVM tests (run by CI)
./gradlew testDebugUnitTest

# Just the pure-JVM suites (fast, no Robolectric)
./gradlew testDebugUnitTest \
  --tests 'com.sacvarg.leantrack.fitness.*' \
  --tests 'com.sacvarg.leantrack.search.*' \
  --tests 'com.sacvarg.leantrack.scanner.*' \
  --tests 'com.sacvarg.leantrack.ui.ProfilePaceTest' \
  --tests 'com.sacvarg.leantrack.data.FoodDatabaseAssetsTest' \
  --tests 'com.sacvarg.leantrack.data.ProvidersTest'

# Validate the bundled food database
python3 tools/db/validate_food_db.py
```

The Robolectric integration tests require an x86_64 host (standard on GitHub Actions `ubuntu-latest`); they cover the real Room database and bundled assets. See [docs/TESTING.md](docs/TESTING.md).

---

## Build from source

Requirements: JDK 17, Android SDK platform 35 + build-tools 35.0.0, Python 3 (only for the DB validation script; the app build itself does not need Python).

```bash
# 1. Clone
git clone https://github.com/SacVarg/LeanTrack.git
cd LeanTrack

# 2. Point Gradle at your Android SDK (or set ANDROID_HOME)
echo "sdk.dir=$ANDROID_HOME" > local.properties

# 3. Debug build
./gradlew assembleDebug          # → app/build/outputs/apk/debug/app-debug.apk

# 4. Release build (R8 minified + resource shrinking; debug-signed unless keystore env vars are set)
./gradlew assembleRelease        # → app/build/outputs/apk/release/app-release.apk

# 5. Tests
./gradlew testDebugUnitTest
```

Optional configuration:

| Variable / property | Purpose |
| --- | --- |
| `USDA_API_KEY` (env or `-PUSDA_API_KEY=…`) | Default USDA FoodData Central key compiled into `BuildConfig`. |
| `LEANTRACK_KEYSTORE_PATH` | Path to a release keystore. |
| `LEANTRACK_KEYSTORE_PASSWORD` | Keystore password. |
| `LEANTRACK_KEY_ALIAS` | Key alias. |
| `LEANTRACK_KEY_PASSWORD` | Key password. |

If the keystore variables are absent, release builds are signed with the debug keystore so sideloading still works.

---

## CI/CD & releases

[`.github/workflows/android.yml`](.github/workflows/android.yml) runs on pushes to `main` and `v*` branches, pull requests to `main`, `workflow_dispatch`, and `v*` tags:

1. Validates the bundled nutrition database with `tools/db/validate_food_db.py`.
2. Sets up JDK 17, Android SDK 35 and Gradle with caching.
3. Decodes the persistent release keystore from repository secrets (`LEANTRACK_KEYSTORE_BASE64`, `LEANTRACK_KEYSTORE_PASSWORD`, `LEANTRACK_KEY_ALIAS`, `LEANTRACK_KEY_PASSWORD`). `v*` tag builds fail if these are missing or if the APK ends up debug-signed.
4. Runs `./gradlew testDebugUnitTest assembleRelease`.
5. Uploads test reports (always) and the release APK artifact (`LeanTrack-<ref>-apk`).
6. For `v*` tags, publishes a GitHub Release with the APK attached and auto-generated release notes.

Release history is on the [Releases](https://github.com/SacVarg/LeanTrack/releases) page. See [docs/RELEASING.md](docs/RELEASING.md).

---

## Limitations & known constraints

- **Estimates, not measurements**: packaged-food and recipe values are typical values. Brand variants, cooking oil absorption, portion sizes and label rounding vary; always check the label or weigh food when precision matters.
- **Not medical advice**: LeanTrack is a general wellness tool, not a medical device. It does not diagnose or treat any condition. Consult a qualified professional before major dietary changes, especially during pregnancy/breastfeeding, under 18, or with a medical condition.
- **Online providers depend on third parties**: Open Food Facts is crowd-sourced and may have incomplete or outdated labels; USDA coverage is strongest for US foods. Both require internet access and may be rate-limited or unavailable; local data is not affected.
- **Text recognition accuracy**: label OCR works well on clean, printed English nutrition panels; blurred, curved, multilingual or handwritten labels may need manual correction. Uncertain or missing fields are highlighted, the original photo/OCR text remains visible, and every value is editable. Calculator portion logging needs a serving size or package weight so a portion can be converted to grams/ml; until one is supplied, calories can still be calculated for declared servings/packs but the portion cannot be added to the diary.
- **No sensor/health-connect integration**: weight and water are entered manually (or from the scanner); there is no Google Fit/Health Connect sync. Personal data can be exported to a JSON file from Profile & settings, but importing a backup is not supported in this version. Deleting the app removes all local data.
- **Language**: the UI and food names are in English; Indian regional names are stored as romanised aliases, not native scripts.
- **Database freshness**: the bundled dataset is a snapshot generated on 2027-01-01 (dataset version 1). It can be regenerated offline with `tools/db/`; in-app dataset downloads are not implemented.
- **Barcode coverage**: only packaged products in the offline DB or found online resolve; otherwise the app guides you to create a custom food.
- **Formats**: phones/tablets with Android 8.0+ (API 26+); there is no Wear OS or web client.

---

## Disclaimer

LeanTrack provides general nutrition information and weight-management calculations for educational and personal tracking purposes only. Nutrition values are derived from public databases and estimated recipes and may contain errors or be incomplete. Nothing in the app is medical advice or a substitute for consultation with a qualified healthcare professional. Use at your own discretion.

Data sources are attributed in-app and in [`tools/db/README.md`](tools/db/README.md).

## Licence

App source code: MIT. (Export format: `leantrack-backup` schema v1.) Bundled datasets remain under their respective licences (see the table above); Open Food Facts data is ODbL 1.0.
