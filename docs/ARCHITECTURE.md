# LeanTrack architecture

LeanTrack is a deliberately simple, offline-first Android app: one Gradle module (`:app`), manual dependency injection, a local Room database as the single source of truth, and pure-Kotlin domain logic that can be tested on the JVM without Android.

## 1. Stack

| Concern | Choice |
| --- | --- |
| Language | Kotlin 2.0.21, Java 17 target |
| UI | Jetpack Compose, Material 3, Navigation Compose, custom Canvas charts |
| Persistence | Room 2.6.1 (SQLite, FTS4), DataStore Preferences |
| Background work | WorkManager 2.10 (unique work, network constraint, exponential backoff) |
| Camera / scanning | CameraX 1.4.1, ML Kit barcode-scanning 17.3 + text-recognition 16.0.1 (bundled, on-device) |
| Networking | OkHttp 4.12, kotlinx.serialization JSON 1.7.3 |
| Build | AGP 8.7.3, Gradle 8.9, KSP, R8 minify + resource shrinking, compileSdk/targetSdk 35, minSdk 26 |
| DI | Manual `AppContainer` owned by `LeanTrackApp` (no Hilt/Koin) |

## 2. Layers

```
ui/            Compose screens, components, theme, AppViewModel, navigation
   │  StateFlow + actions
data/
  repository/  FoodRepository, DiaryRepository, ProgressRepository, DiscoveryRepository, DiscoveryProcessor
  db/          Room entities, DAOs, LeanTrackDatabase, FtsIndex
  prefs/       UserPreferences (DataStore): profile, onboarding, settings, search history, custom foods
  seed/        FoodAssetSeeder: assets/nutrition/*.json → Room + FTS
  export/      DataExporter: JSON backup of profile, diary, weights, water, custom foods, settings
  remote/      NutritionProvider, OpenFoodFactsProvider, UsdaFoodDataProvider, DiscoveryService
  work/        FoodDiscoveryWorker + DiscoveryScheduler
fitness/       EnergyCalculator, WeightTrendAnalyzer, InsightEngine      (pure Kotlin)
search/        FoodSearchEngine, SearchText                               (pure Kotlin)
scanner/       BarcodeValidator, NutritionLabelParser, OcrModels, NutritionValidationEngine, NutritionOcrCombiner,
               LabelScanPipeline (Android/ML Kit), LabelScanDiagnostics, ConsumptionCalculator, FoodCalculator
core/model/    Domain models shared across layers (Food, UserProfile, EnergyPlan, DiaryEntry, …)
```

Dependency direction is strictly downward: UI → repositories/domain → database/prefs/network. The `fitness`, `search` and `scanner` packages depend only on `core/model` (and standard library/Java), which is why the majority of tests are fast JVM tests.

### Dependency injection

`AppContainer` is created once in `LeanTrackApp.onCreate()` and exposed via `(application as LeanTrackApp).container`. It owns the database, repositories, in-memory `ScanSession`, OkHttp client, and starts `foodRepository.ensureSeeded()` on a background scope. `MainActivity` passes the container to `AppViewModel.factory(container)`. `FoodDiscoveryWorker` obtains its dependencies from `(applicationContext as LeanTrackApp).container` through the default `WorkerFactory` — no custom factory is needed.

## 3. Data storage

### Room database (`leantrack.db`, version 1)

| Table | Purpose |
| --- | --- |
| `foods` | Seeded + discovered + custom foods. Stores full nutrition XML/JSON fields as columns, aliases/regional names/serving sizes as JSON, source metadata, confidence, origin (`SEEDED`, `DISCOVERED`, `CUSTOM`), barcode, brand. |
| `food_search` | FTS4 virtual table (`unicode61`) over food name, aliases JSON, regional names JSON and category. Not a `@Entity`; synchronised manually by `FtsIndex` on insert/update/delete and rebuilt after seeding. |
| `diary_entries` | Snapshot of nutrition per logged portion: `dateEpochDay`, `meal`, `foodId`, `foodName`, `servingLabel`, `servingCount`, grams, plus calories/protein/carbs/fat/fibre/sugar/saturated fat/sodium. |
| `weight_entries` | One row per day (`epochDay` primary key): weight kg. |
| `water_logs` | `epochDay` primary key, millilitres. |
| `discovery_requests` | Queue of online lookups: query, normalised query, status (`PENDING` / `COMPLETED` / `NOT_FOUND` / `FAILED`), provider, result food id, attempts, timestamps, error. Indexed on normalised query and status. |
| `meta` | Key/value metadata such as seeded dataset version. |

`FtsIndex` builds queries from normalised tokens only (`token*` joined with `AND`) and limits token count/length, so FTS query syntax cannot be injected from user input.

### DataStore (`UserPreferences`)

- **Profile**: name, sex, age, height, weight, goal weight, activity level, diet preference, requested pace, `calorieAdjustment`, last adjustment day.
- **Onboarding flag**.
- **Settings**: `themeMode` (system / light / dark), `discoveryEnabled`, `usdaApiKeyOverride`.

Profile and settings are exposed as `Flow`s; `AppViewModel` combines them with the calorie plan (`EnergyCalculator`) and trends (`WeightTrendAnalyzer`) into screen state. Usage history is stored on the `foods` row (`timesSelected`, `lastSelectedAt`), updated by `FoodRepository.recordSelection` whenever a food is logged; it powers the search ranking boost, the "Recently used" section, and the custom-food list.

## 4. Food seeding

`FoodAssetSeeder` reads `assets/nutrition/manifest.json` and every listed JSON file, validates the manifest counts/bytes, parses with `kotlinx.serialization`, converts to `FoodEntity`, inserts in chunks inside a transaction, and triggers `FtsIndex.rebuild()`. The work is skipped when `meta.datasetVersion` equals the manifest's `dataset_version` and the row count matches. `SeedState` (`Loading` / `Seeding(progress)` / `Ready(total, generated)` / `Error`) is exposed to the UI.

The same data is checked at build time by `tools/db/validate_food_db.py` and at test time by `FoodDatabaseAssetsTest` (which parses the real assets) and `AppFlowTest` (which seeds the real assets into an in-memory Room database under Robolectric).

## 5. Search

`FoodSearchEngine` is pure Kotlin. `SearchText.normalize` lowercases, strips punctuation, collapses whitespace and Latin diacritics, and preserves Indic combining marks. `SearchText.canonicalTokens` applies a synonym map (e.g. *biriyani* ↔ *biryani*, *curd* ↔ *yoghurt*) and light singularisation.

Each query is scored against every `IndexedFood`:

| Match | Approx. score |
| --- | --- |
| Exact name | 1000 |
| Exact alias / regional name | 900 |
| Name prefix | 780 |
| Name contains | 660 |
| Alias contains | 580 |
| Token prefix | 450+ |
| Substring | 330+ |
| Fuzzy (edit-distance style) | 240–480 |
| Category / cuisine match | 170+ |

Adjustments: FTS pre-filter hit +40, search-history hit up to +70, `high` confidence +12 / `medium` +4, custom food +25. Results carry `matchType`, `score`, `approximate` and an optional explanatory `message`.

The repository passes IDs pre-filtered by FTS4 (`FtsIndex.searchIds`) when a query has tokens, but the engine remains correct without them (it scores the full set). This keeps offline search instant at 2,509 foods while preserving typo tolerance where FTS does not match (e.g. *biriyani*).

`shouldDiscover(rawQuery, best)` is true only when `rawQuery.length >= 3` and there is either no match or the best match is weak (below `DISCOVERY_THRESHOLD` and not an exact/prefix/strong match). This prevents spurious online lookups for well-known dishes.

Search results are filtered by category and sorted in memory (`RELEVANCE`, `NAME`, `CALORIES`, `PROTEIN`) with a limit. `FoodSearchEngine` rebuilds its index on each call (no stale cache); a `FoodIndex` abstraction exists for callers that want to reuse one.

## 6. Energy plan (`EnergyCalculator`)

1. **BMR** — Mifflin–St Jeor: `10·kg + 6.25·cm − 5·age + (5 male / −161 female)`.
2. **TDEE** — BMR × activity factor (sedentary → very active).
3. **Weekly target options** — fat loss offers `0.1, 0.2, 0.3, 0.4, 0.5, 0.6, 0.7, 0.8, 0.9, 1.0, 1.2, 1.5, 2.0` kg/week (`WEEKLY_PACE_OPTIONS`), with `PaceIntensity` bands Gradual 0.1–0.3, Moderate 0.4–0.6, Fast 0.7–1.0, Aggressive >1.0. Gain options stay 0.1–0.5 kg/week. `dailyDeficitForPace(pace) = pace × 7,700 / 7`.
4. **Desired vs recommended** — the exact selected pace is preserved as `requestedPaceKgPerWeek` (never silently rewritten). `desiredTargetKcal` / `desiredDeficitKcal` show the theoretical goal at that pace. `maxSafePaceKgPerWeek` applies the 1 % of body-weight/week guideline capped at 1.0 kg/week; `recommendedSafePaceKgPerWeek`, `recommendedTargetKcal`, `percentBodyWeightPerWeek`, `safetyStatus` (`SAFE` / `CAUTION` / `UNSAFE`) and `refused` describe LeanTrack's safer recommendation.
5. **Refusal rules** — for fat loss, the plan refuses any deficit (`refused = true`, effective pace 0, target = maintenance) when age < 18, current BMI < 18.5, or goal BMI < 18.5; warnings explain why and, for an underweight goal, show the minimum healthy weight for the user's height.
6. **Target** — `LOSE`: effective pace limited to the safe max, deficit capped at 25 % of TDEE, and target floored at 1,200 (female) / 1,500 (male) kcal; `GAIN`: surplus capped at 15 % and recommendations above 0.5 kg/week flagged; `MAINTAIN`: TDEE. Rounded to nearest 10 kcal.
7. **Macros** — protein = factor g/kg (diet preference), fat = fraction of target calories, carbs = remaining calories. Minimum protein/fat guardrails applied.
8. **Supporting targets** — fibre 14 g/1,000 kcal; saturated fat limit 10 % kcal / 9; added sugar limit 10 % kcal / 4; sodium 2,000 mg; water 35 ml/kg clamped 1,500–4,500 ml rounded to 50 ml.
9. **Timeline** — weight difference ÷ effective pace → weeks → target date.
10. **Warnings** — aggressive pace (>1.0 kg/week) not auto-recommended, above-1 % guideline with milder safe target, fast-pace caution, gain >0.5 kg/week, deficit/surplus cap, floor applied, BMI/goal-BMI checks, age ≥65/under-18 guidance, adaptive adjustment note.
11. **Adaptive adjustment** — `profile.calorieAdjustment` (± up to 400 kcal) is added to the formula target by the plan builder, with the calorie floor still enforced.

All constants live in `EnergyCalculator` and are documented in the Plan screen's “How this is calculated” card. `ProfileDraft.toProfileOrNull` preserves the selected pace (0–2) instead of clamping; `PaceFields` (shared by onboarding, Plan and Profile) renders a discrete 13-option slider, selected-pace/intensity card, daily kcal and body-weight % readout, band legend, safety banners, a refusal hint, and a one-tap “Use recommended … kg/week” action while leaving the user's slider untouched unless tapped.

## 7. Weight trend & adaptive feedback (`WeightTrendAnalyzer`)

- `smoothed(points)` — 7-day centred moving average over weigh-ins.
- Weekly trend — average of entries in the last 7 days vs the previous 7 days, converted to kg/week; direction is `LOSING` / `GAINING` / `STABLE` / `INSUFFICIENT`.
- Advice requires ≥ 14 days of history, ≥ 5 entries, and ≥ 2 entries in each of the last two 7-day windows, and at least 14 days since the last adjustment decision.
- Recommendation step: up to ±200 kcal/day based on the gap between actual and desired weekly change, clamped so cumulative adjustment stays within ±400 kcal/day. Recommendations are advisory — `AppViewModel.applyAdjustment` persists the adjustment and marks the day; `declineAdjustment` only marks the day; `resetAdjustment` removes it.
- `projection(profile, plan)` — weekly weight points from now to the goal date (capped at 52 weeks) for charts.

## 8. Diary

`DiaryRepository.addFood` copies the food's per-100 g nutrition scaled to the chosen grams into a `DiaryEntryEntity` snapshot. `updatePortion` rescales using the stored per-gram nutrition derived from the snapshot; `deleteEntry` removes it. `observeDailyTotals()` aggregates by `dateEpochDay` with SQL `GROUP BY`, and `observeEntryCounts()` counts entries per day. Water is clamped at zero.

## 9. Online discovery

```
SearchScreen / Scanner
        │ requestDiscovery(query | barcode)
        ▼
DiscoveryRepository ──► checks enabled, query length, existing food match,
        │               pending duplicates, NOT_FOUND (30 d) / FAILED (24 h) cooldown
        │ inserts discovery_requests row (PENDING)
        ▼
DiscoveryScheduler ──► WorkManager unique work "food_discovery_sync"
        │               (CONNECTED constraint, exponential backoff 30 s, tag food_discovery)
        ▼
FoodDiscoveryWorker ──► DiscoveryProcessor
        │                • re-checks discoveryEnabled
        │                • resolves barcode or text through DiscoveryService
        │                • sanitises candidate (name, kcal ≤ 900, macros ≤ 100 g,
        │                  sat-fat ≤ fat, basis, barcode checksum)
        │                • stores food via FoodRepository.upsertDiscovered + FTS
        │                • marks row COMPLETED / NOT_FOUND / retry (≤ 3) / FAILED
        ▼
Retry needed → worker returns Result.retry()
```

Providers implement `NutritionProvider` and throw `IOException` on network/server failures. `DiscoveryService` tries providers in order, records per-provider failure details, and returns `ProviderSearchOutcome.Success / NotFound / Unavailable` or `BarcodeOutcome.Found / NotFound / Unavailable`. USDA is skipped when no key is configured (build-time key or user override).

## 10. Scanner pipeline

1. `ScannerScreen` hosts a CameraX `PreviewView` with `ImageAnalysis` (barcode) and `ImageCapture`, bound to the lifecycle by `CameraBinder`; torch toggle; manual barcode entry; gallery pick (`PickVisualMedia`).
2. **Barcode** — ML Kit returns a raw value → `BarcodeValidator` checksum/length check → offline lookup by barcode → if not found and discovery enabled, OFF barcode lookup → else pre-fill custom food entry.
3. **Label capture** — `ImageCapture` to a cache file → EXIF rotation applied → interactive four-corner perspective crop (`Matrix.setPolyToPoly`, rotate/retake supported) → `LabelScanPipeline` runs structured ML Kit text recognition on up to three bounded preprocessing passes (original, auto-leveled grayscale + sharpen, tight crop when needed) and keeps blocks/lines/elements with bounding boxes in `OcrLayout`. `NutritionLabelParser` uses row/column geometry to separate per-100 g/ml, per-serving and per-pack columns without adding them together, normalises OCR digit confusions and decimal commas, handles kJ → kcal and salt → sodium only when sodium is absent, preserves printed raw values and applies the independent `NutritionValidationEngine`. `NutritionOcrCombiner` surfaces inter-pass disagreement as uncertainty instead of silently picking a conflicting value. Warnings, `validationIssues`, `rawValues`, `nutrientsByBasis` and `uncertainFields` are retained; nullable values live in `ParsedLabel.detectedNutrients` (null = not found, 0 = declared zero) so missing values are never invented without changing the `Nutrition`/Room schema.
4. **Review** — `LabelReview` pre-fills every field (including added sugars, trans fat, salt and sodium), highlights uncertain/missing/suspicious values against the tappable original photo, shows validation warnings and requires explicit confirmation when anything is uncertain; it lets the user pick a portion (servings, grams, ml, or fraction of pack) and uses `ConsumptionCalculator` to compute the nutrition for that portion. Debug builds show a diagnostics panel (`LabelScanDiagnostics`) with OCR passes/raw values; nothing sensitive is logged in production.
5. **Save** — creates a custom food (per 100 g/ml), optionally adds the computed portion to the selected meal and date, then returns to the diary. Scratch bitmaps live only in the in-memory `ScanSession` and the cache directory.
6. **Calculator scan mode** — `ScannerScreen(calculatorMode = true)` runs the same capture/crop/OCR pipeline but hands the `ParsedLabel` and cropped bitmap to `ScanSession.calculatorLabel`/`calculatorBitmap` and pops back to `FoodCalorieCalculatorScreen`, which opens the editable results view; the Manual side button returns a manual-entry flag instead. Gallery uploads and crop/retake work identically in both modes.

## 10c. Food Calorie Calculator (`FoodCalculator` + `FoodCalorieCalculatorScreen`)

`FoodCalculator` is a pure-Kotlin engine with nullable `NutrientValues` (null stays missing, 0 stays zero) and one canonical `CalorieProduct` holding a single normalized per-100 source plus derived per-serving/per-package records, serving/package weights and metadata (`EnergySource`, confidence, warnings, `uncertainFields`, original OCR text).

- **Entry builders**: `fromParsedLabel` (uses `detectedNutrients`, preserves kJ source and dual-column warnings, converts per-serving only with a serving weight and per-pack only with package weight, flags missing size/weight), `fromFood` (offline/online DB per-100 values and named serving sizes), `fromManual` (per 100 g/ml, per serving or per pack; kcal or kJ; all macros and optional nutrients; serving/package fields).
- **Energy rule**: `resolveEnergy` prefers declared kcal when `isDeclaredEnergyCredible` (0–900 kcal per 100, within 40 % of the 4/4/9 macro estimate when all three macros exist); missing or implausible energy falls back to the macro estimate, sets `EnergySource.ESTIMATED_FROM_MACROS`, `isEstimate = true` and adds a warning/uncertainty flag. kJ converts with `4.184 kJ/kcal` and is marked `CONVERTED_FROM_KJ`.
- **Formulas**: `caloriesFrom100g(kcalPer100, g)`, `caloriesFromServing(kcalPerServing, servings)`, `caloriesFromPackage(kcalPer100, packGrams, fraction)`, `gramsFor`, `calculateConsumedMacros`, `calculateConsumedCalories`, `summarize`, `withPackageWeight`, `withServingWeight`, `per100Nutrition`. Per-serving and per-100 columns are never added together: per-serving presets use the declared per-serving record when present, otherwise the per-100 source scaled by serving weight; gram/ml/custom amounts use per-100 scaled; package fractions use declared per-package or per-100 × package weight. Missing serving/package weight stays null and the UI asks for it.
- **Consumption options**: entire pack, 1/2 pack, 1/3 pack, 1 serving, 1/2 serving, or custom g/ml or servings. `summarize` returns consumed macros/calories, consumed grams/servings, remaining grams/calories/fraction, and rejects zero/negative/non-finite amounts. Remaining values are clamped at zero when more than one pack is entered, and the UI notes the portion exceeds a whole pack.
- **Results UI**: three sections — Entire product, Per serving, Your consumption with live recalculation; nutrient grids show protein/carbs/fat, fibre/total sugar/added sugar, saturated/trans fat/sodium; uncertain fields are highlighted in the edit form; original label photo + OCR text are viewable both on results and in edit mode; infection warnings and confidence/Estimate pills are shown. Source label, confidence and energy source are always visible.
- **Diary integration**: optional meal picker + confirmation dialog. Only on confirmation, `per100Nutrition(product)` builds a per-100 snapshot, the product is saved as a custom food (`saveCustomFood`, method `Calculated in Food Calorie Calculator; user confirmed consumed portion`), and `DiaryRepository.addFood` logs only the consumed grams/ml with `servingLabel`/`servingCount`. Logging requires a known serving/package weight so grams/ml are unambiguous; otherwise the UI explains what is missing. Nothing is logged automatically (including never the whole pack unless explicitly chosen and confirmed).
- **Offline-first search**: searches `FoodRepository.search` over the offline database; if no match and online discovery is enabled, shows the existing `DiscoveryRepository.requestDiscovery` online action/status and refreshes results when the background worker completes. No personal data is sent.

## 10b. Data export

Profile & settings → **Back up your data** launches Android's `CreateDocument("application/json")` picker with a date-stamped name (`leantrack-backup-YYYY-MM-DD.json`). `AppContainer.exportBackupJson()` snapshots the profile and settings from DataStore plus diary entries, weights, water rows and custom foods from Room, and `DataExporter` (pure Kotlin) maps them to a schema-versioned `leantrack-backup` JSON document with pretty printing, ISO dates, 2-decimal rounding and nulls omitted. The optional USDA API key and scan images are deliberately excluded. The UI writes the bytes to the user-chosen URI only; there is no network call and no built-in cloud destination. Import is not implemented in v1.2.0.

## 11. UI layer

- `LeanTrackRoot` switches between splash, onboarding and the main scaffold based on `onboardingComplete` and seed state.
- `MainNavHost` hosts `main` (5 tabs: Home, Diary, Progress, Plan, Profile), `search/{date}/{meal}`, `scanner`, `customFood`, `calculator`, `calculator/scan`. The selected tab and selected diary date are saved state. Calculator entry points live on the Home quick action and the Search top bar; `ScanSession` carries the scan result back when the calculator route resumes.
- A single `AppViewModel` exposes `StateFlow`s built from repository/preference flows and `viewModelScope` actions; screens are stateless where possible and collect with `collectAsStateWithLifecycle`.
- Theme: custom Material 3 palette (forest green primary, warm accent, semantic macro colours), light/dark schemes and dynamic system dark-mode support; `settings.themeMode` drives it.
- Charts are hand-drawn Compose `Canvas` composables (`LineChart`, `BarChart`, `Sparkline`) with no third-party chart library.
- All user-facing strings are in English; formatting helpers in `ui/util/Format.kt` handle kg, dates, signed numbers and one-decimal display.

## 12. Build & release

- R8 minification and resource shrinking are enabled for release; `proguard-rules.pro` keeps kotlinx.serialization serializers, Room entities/databases, ML Kit, OkHttp/Conscrypt/BC/OpenJSSE warnings and the WorkManager worker.
- Release signing uses `LEANTRACK_KEYSTORE_*` env vars when present, falling back to the debug keystore so CI artifacts remain installable.
- CI (`.github/workflows/android.yml`) validates the DB, runs `testDebugUnitTest`, builds the release APK, uploads artifacts and publishes a GitHub Release for `v*` tags.
