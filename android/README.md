# Mofaro Store (Android app)

The store app for phones, tablets, Android TV, Google TV and Fire TV (Android 7.0+). It reads `catalog.json` from the
online store in this repository, compares it with the apps on the device, and installs, updates and removes them.

| File | What it does |
|---|---|
| `core/Catalog.kt` | catalog format, newest-release rules (same as `pick()` in `scripts/build.mjs`), app status |
| `core/Store.kt` | state of the store, downloads, background updates |
| `core/Installer.kt` | PackageInstaller sessions and Android's questions (what is silent, and when) |
| `core/InstallService.kt` | keeps downloads alive in the background; progress and result notifications |
| `core/Device.kt` | everything asked from Android's package manager |
| `core/Updater.kt`, `core/SilentUpdate.kt`, `core/UpdateNotes.kt`, `ui/UpdateUi.kt` | the store's own update: shared files from App-Template, do not edit here |
| `ui/Screens.kt` | apps, search, my device, app page |

- **Release:** raise `VERSION_NAME` in `gradle.properties` and edit `CHANGELOG.md` + `release_notes/`; the pull request gets a signed trial build. Merging publishes nothing: after the owner's approval, run the workflow `Store app` on `main` with `publish`, which releases that file as `store-vX.Y.Z`.
- **Signing (once):** repository secrets `KEYSTORE_B64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`, created by `scripts/store-key.ps1`. Without them there is no trial and no release.
- **Screen pictures:** `ScreensTest` draws the real screens; CI keeps them in the artifact `store-app`.
