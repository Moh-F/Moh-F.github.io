# CLAUDE.md — FA Store (called "Moh Apps" / "Moh Store" until 2026-12-26)

> Reply in Arabic. Code, commits and PRs in English. UI text ar (main, RTL) + en + de.
> Last update: 2026-12-26.

## What it is
Static Google Play–style store for Moh's apps on GitHub Pages, plus numeric short links (`/<n>/`) that redirect to the latest release asset.
Built by `scripts/build.mjs` from `apps.json` + GitHub Releases; `.github/workflows/pages.yml` rebuilds on push, every 10 minutes and on demand.

## Rules
- Name (Moh 12-26): the page and the app are both "FA Store", the address stays moh-f.github.io. Internal names stay: package `com.mohdev.store`, `DASH_APP` "moh-store", the signing key's file and alias.
- Never renumber or reuse an app number (`n`): links may be printed or saved on devices.
- New apps are auto-discovered every run (`DISCOVER=1`): public, non-fork, non-archived repos of `site.owner` with an .apk/.wgt release get the next number, committed back to apps.json by the workflow. `exclude` hides repos. `dl` = AFTVnews Downloader code.
- App page = about + features (`content/<slug>.json` → `features`, 4 shown) + version history (release notes, gaps from the repo's CHANGELOG.md via `changelog`; or `content/<slug>.json` → `history`). Keep it short: collapsed by default.
- Only public repos with release assets can be listed (private release assets are not downloadable).
- Forks are never auto-discovered; add them by hand and credit the original author in `developer` and `desc` (7 = TizenTube, unsigned .wgt built by its own workflow when a `v*` release is created).
- Tests: `node --test` (offline, uses `scripts/fixture.json`). Preview: `OFFLINE=1 node scripts/build.mjs` then serve `_site/`.
- Short links resolve the newest release live in the browser (GitHub API, 2.5 s timeout, falls back to the build-time URL), so downloads never depend on the schedule. GitHub schedules fire only every ~5 h (seen 12-24).
- Share previews: `og/<slug>.jpg` cards (1200x630) drawn by `node scripts/og-cards.js` (Playwright, run locally, commit); redirect pages have og tags, JS redirect, meta refresh only in noscript, no canonical (crawlers followed it to the APK).
- Store page: search (names, numbers, Arabic letter forms) + device filter in `assets/find.js`, "Latest updates" (4), installable (manifest + `assets/sw.js`, network first).
- Icon badges (`assets/news.js`): "Update" 7 days after a release, "New" for an app's first 14 days; hidden per version once the visitor opens the app page (localStorage `seen`). Release data is refreshed live in the browser (cache 15 min), since schedules run only every ~5 h; `newest()` must choose the same release as `pick()` (tested).
- User guides: `content/guides/<slug>.json` is the only source, for the page `/apps/<slug>/guide/` and for `/guides/<slug>.json` (the help screen inside the apps bundles a copy, made by `scripts/update-guide.mjs` in the app's repo: published in FA IPTV, next Device Agent). All store apps but TizenTube (7) have one. Button names are `[[key]]`, filled from the app's source by `scripts/guide-labels.mjs` (commands and key forms in README); Mawaqit Home is Arabic-only (`"ui": "ar"`, labels by hand, checked against the code); `checked` = app version verified. Published features only, no screenshots. Topic ids are public links: do not rename them.
- Release notes in app repos are `ar --- en --- de`; anything else is shown as-is.

## Store app (`android/`, "FA Store" in every language, `com.mohdev.store`)
- Kotlin + Compose from App-Template, minSdk 24, phones + tablets + Android/Google/Fire TV. `ScreensTest` draws the real screens to `android/app/build/screens/` and walks through the TV layout with remote keys: look at the pictures after every UI change. It runs in the sandbox (SDK from dl.google.com, Gradle 8.10.2; when Maven Central answers 404/429 use Google's mirror `maven-central.storage-download.googleapis.com/maven2`, local init script only) and in `store-app.yml`, whose emulator job (API 25 + 34) updates, removes and installs a real app with the release build (`scripts/test-store-app.py`).
- Shows Moh's apps like Google Play: install, update (one or all), open, remove; also lists the other apps on the device (open/remove only). Samsung apps are shown with their guide only.
- Reads `catalog.json`, written by `scripts/catalog.mjs` in every site build (`v: 1`; never change the meaning of a field, installed copies read it; new fields are fine). `package` per app comes from apps.json, or is read out of the APK (`scripts/apk.mjs`). The app also asks GitHub for newer releases itself, with the same tag/asset rules (`Releases.newest` must choose the same release as `pick()`).
- The store itself is number **0** (`apps.json` → `store`, `/0/`, `/apps/fa-store/`). Page and banner appear only once a `store-v*` release exists. It updates itself with the shared update system of App-Template: `core/{Updater,SilentUpdate,UpdateNotes}.kt` + `ui/UpdateUi.kt` are copies, never edit them here (`python3 scripts/sync-updater.py ../moh-f.github.io/android` in App-Template; rules in its `docs/UPDATE-SYSTEM.md`). `Store.updates()` therefore leaves the store itself out. Settings: `checkUpdates` + `updateMode` = the store itself, `appsUpdateMode` = the other apps.
- Release (trial first, rule for all apps): a PR that raises `VERSION_NAME` in `android/gradle.properties` + `android/CHANGELOG.md` + `android/release_notes/{ar,en,de}.md` is built as the signed prerelease `trial-vX.Y.Z-bN` with `latest.json`; the dashboard offers it to the test devices chosen there (app `moh-store`). versionCode = N = 1000 + run number of `store-app.yml` (do not rename that file), so a second trial of the same version is an update too. Release notes: `## X.Y.Z` + `- New: / Better: / Fixed:` points (ar جديد/أفضل/أُصلح, de Neu/Besser/Behoben). Merge only after Moh tried it and wrote «اعتمد». A merge never publishes: after «اعتمد» run `store-app.yml` on main with `publish` = true, which releases exactly the tried file as `store-vX.Y.Z` (it must be built from the same source, so changes merged later need a new trial). A version already on main: run `store-app.yml` by hand without `publish` (trial). Needs the 4 signing secrets (`scripts/store-key.ps1`, run once by Moh).
- A download is installed only if its package is the expected one, and its SHA-256 matches when GitHub gives one. Android itself refuses an APK signed with another key.
- Samsung: a TV store app cannot install or remove apps. `tizen.package.install/uninstall` need the *platform* privilege `packagemanager.install` (Samsung docs, checked 12-24). Do not try again without new facts.
- Background updates of the other apps (`appsUpdateMode`): notify (default), auto (only while the device is idle; silent only on Android 12+ for apps this store installed), off. "notify" is the default on purpose: a prayer-times screen closed by an update from outside does not open again, and the apps already update themselves carefully. The dashboard's staged rollouts are not asked: the store offers a release to everyone.
- Several test files run at once: a test that builds the site sets `OUT` to its own folder.

## Open
- Store app 0.1.0: tested on emulators only, never on a real device (Fire OS 6 install windows, real remotes, silent updates).
- Self-update (12-26): checked on emulators with debug builds only. Trials reach devices only once the dashboard knows `moh-store`; the first trial (b10) predates the system and must be updated by hand once.
