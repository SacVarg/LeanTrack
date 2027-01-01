# LeanTrack privacy & data handling

LeanTrack is designed so that your personal data never leaves your phone.

## What is stored, and where

| Data | Storage | Leaves the device? |
| --- | --- | --- |
| Name (optional display name), sex, age, height, weight, goal weight, activity level, diet preference, pace, adaptive adjustment | DataStore (`leantrack_prefs`), app-private storage | **No** |
| Diary entries, weigh-ins, water log | Room database (`leantrack.db`), app-private storage | **No** |
| Custom foods and scanned products | Room database, app-private storage | **No** |
| Theme, discovery toggle, optional USDA key override, last adjustment day | DataStore, app-private storage | **No** |
| Food database (2,509 foods) | Bundled read-only assets, copied to Room on first launch | **No** |
| Label photos during scanning (scanner and Food Calorie Calculator) | In-memory bitmap / app cache directory, cleared after the flow | **No** — OCR runs fully on-device via bundled ML Kit |
| Optional JSON export (on request) | Written only to the file/location you choose via Android's file picker | **No** — nothing is uploaded; the file is not encrypted and excludes the USDA API key and scan images |
| Search terms / barcodes (only when online discovery is ON) | Sent to Open Food Facts and (if configured) USDA FoodData Central | **Yes — only the search term or barcode** |
| Public food results returned by providers | Stored locally in Room with source attribution | n/a |

Android cloud backup is disabled (`android:allowBackup="false"`), so local data is not copied to Google Drive or another backup service.

## What is sent over the network

The app requests the `INTERNET` permission. Network calls happen only in these cases:

1. **Online food discovery** — when enabled (it can be switched off in Profile & settings) and the offline database has no strong match, or when a scanned barcode is not in the offline database. The query string or barcode is sent:
   - to **Open Food Facts** (`world.openfoodfacts.org`): `search_terms=<query>` or `/api/v2/product/<barcode>.json`;
   - to **USDA FoodData Central** (`api.nal.usda.gov`): `query=<query>` with the configured API key, only if a key is present.
2. No other background network calls exist. There are no ads, analytics, crash-reporting or telemetry SDKs.

The following are **never** sent: name, age, sex, height, weight, goal weight, diary entries, water log, custom foods, device identifiers, advertising IDs, location, contacts, or account credentials (there are no accounts).

## Third parties

| Provider | When contacted | Data sent | Privacy / terms |
| --- | --- | --- | --- |
| Open Food Facts | Discovery / barcode lookup when discovery is ON | Search term or barcode only | https://world.openfoodfacts.org/terms-of-use |
| USDA FoodData Central | Discovery when discovery is ON and a USDA key is configured | Search term + API key | https://fdc.nal.usda.gov/ |
| Google ML Kit (bundled) | Never — models are bundled with the APK and run on-device | Nothing | On-device processing |

## Permissions

| Permission | Why |
| --- | --- |
| `INTERNET` | Optional online discovery and barcode lookup (Open Food Facts / USDA). |
| `CAMERA` | Optional barcode and nutrition-label scanning; the app works without granting it using manual entry / gallery pick. |

No storage, location, contacts, microphone, notifications or health permissions are requested.

## API keys

- No API key is committed to the repository.
- A default USDA key can be injected at build time via the `USDA_API_KEY` Gradle property / environment variable / GitHub secret (compiled into `BuildConfig`).
- A user-supplied override key is stored only in app-private DataStore and can be cleared at any time.

## Your control

- **Discovery off**: Profile & settings → Online food discovery → toggle off. LeanTrack becomes completely offline.
- **Export your data**: Profile & settings → Back up your data → Export data (JSON). You choose the destination; nothing leaves the device unless you share the file yourself.
- **Delete data**: uninstalling the app (or clearing app storage in Android settings) removes the Room database, preferences and cached scan images.

See also [README.md](../README.md) and [ARCHITECTURE.md](ARCHITECTURE.md).
