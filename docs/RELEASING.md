# Releasing LeanTrack

Releases are built and published by GitHub Actions from `.github/workflows/android.yml`.

## Trigger summary

| Event | What runs |
| --- | --- |
| Push to `main` | Validate DB → tests → `assembleRelease` → upload `LeanTrack-main-apk` artifact + test reports. |
| Push to `v*` branch | Same as above; also publishes a GitHub Release for that branch name. |
| Pull request to `main` | Validate DB → tests → `assembleRelease` (artifacts uploaded; no release). |
| `workflow_dispatch` | Same as a push to the selected ref. |
| Push tag `v*` (e.g. `v1.0.0`) | Same build, then publishes a GitHub Release with the APK attached and generated release notes. |

## Cutting a release

```bash
cd LeanTrack
# ensure main is green in Actions, then:
git tag -a v1.0.0 -m "LeanTrack v1.0.0"
git push origin v1.0.0
```

The workflow checks out the tagged commit, runs all unit tests, builds the minified release APK, renames it to `LeanTrack-v1.0.0.apk`, uploads it as an artifact and attaches it to the GitHub Release.

### Version bumps

`versionCode` and `versionName` live in `app/build.gradle.kts` (`defaultConfig`). Bump both before tagging a new feature release (e.g. `v1.2.0` → `versionCode = 4`, `versionName = "1.2.0"`).

## Release signing

Every LeanTrack release must be signed with the same persistent release key so an installed copy can be updated in place (for example through AppVault). The four secrets below are therefore required for `v*` tags; the workflow refuses to publish a tagged release without them. Non-tag branch/PR builds still fall back to a debug key so artifacts remain installable.

Add these repository secrets (**Settings → Secrets and variables → Actions**):

| Secret | Value |
| --- | --- |
| `LEANTRACK_KEYSTORE_BASE64` | `base64 -w0 release.keystore` |
| `LEANTRACK_KEYSTORE_PASSWORD` | Keystore password |
| `LEANTRACK_KEY_ALIAS` | Key alias |
| `LEANTRACK_KEY_PASSWORD` | Key password |

The workflow decodes the keystore to `$RUNNER_TEMP/release.keystore` and exports `LEANTRACK_KEYSTORE_PATH`, `LEANTRACK_KEYSTORE_PASSWORD`, `LEANTRACK_KEY_ALIAS`, `LEANTRACK_KEY_PASSWORD`; `app/build.gradle.kts` picks them up automatically.

> Keep your keystore safe (and back it up outside the repository): future APK updates must be signed with the same key to install over an existing copy. Never commit the keystore or its passwords. On tagged releases the workflow fails if signing secrets are missing, is incomplete, or the resulting APK is still debug-signed.

## Optional USDA API key

Add `USDA_API_KEY` as a repository secret to compile a default USDA FoodData Central key into `BuildConfig.USDA_API_KEY`. Without it, USDA lookups are skipped and users can still paste their own key in Profile & settings.

## Manual local release build

```bash
export ANDROID_HOME=/path/to/android-sdk
./gradlew testDebugUnitTest assembleRelease
ls app/build/outputs/apk/release/app-release.apk
```

The release build runs R8 minification and resource shrinking. `app/proguard-rules.pro` keeps kotlinx.serialization serializers, Room entities/databases, ML Kit, OkHttp/Conscrypt/BC/OpenJSSE warnings and the WorkManager worker.
