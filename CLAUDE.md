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
- Kotlin + Compose from App-Template, minSdk 24, phones + tablets + Android/Google/Fire TV. `ScreensTest` draws the real screens to `android/app/build/screens/` and walks through the TV layout with remote keys: look at the pictures after every UI change. It runs in the sandbox (SDK from dl.google.com, Gradle 8.10.2; when Maven Central answers 404/429 use Google's mirror `maven-central.storage-download.googleapis.com/maven2`, local init script only) and in `store-app.yml`, whose emulator job (API 25, 31, 34, 36) updates, removes and installs a real app with the release build (`scripts/test-store-app.py`).
- Shows Moh's apps like Google Play: install, update (one or all), open, remove; also lists the other apps on the device (open/remove only). Samsung apps are shown with their guide only.
- Reads `catalog.json`, written by `scripts/catalog.mjs` in every site build (`v: 1`; never change the meaning of a field, installed copies read it; new fields are fine). `package` per app comes from apps.json, or is read out of the APK (`scripts/apk.mjs`). The app also asks GitHub for newer releases itself, with the same tag/asset rules (`Releases.newest` must choose the same release as `pick()`).
- The store itself is number **0** (`apps.json` → `store`, `/0/`, `/apps/fa-store/`). Page and banner appear only once a `store-v*` release exists. It updates itself like any other app.
- Release (trial first, rule for all apps): a PR that raises `VERSION_NAME` in `android/gradle.properties` + `android/CHANGELOG.md` + `android/release_notes/{ar,en,de}.md` is built as the signed prerelease `trial-store-vX.Y.Z-bN`. Merge only after Moh tried it and wrote «اعتمد». A merge never publishes: after «اعتمد» run `store-app.yml` on main with `publish` = true, which releases exactly the tried file as `store-vX.Y.Z` (it must be built from the same source, so changes merged later need a new trial). A version already on main: run `store-app.yml` by hand without `publish` (trial). Needs the 4 signing secrets (`scripts/store-key.ps1`, run once by Moh).
- A download is installed only if its package is the expected one, and its SHA-256 matches when GitHub gives one. Android itself refuses an APK signed with another key.
- Samsung: a TV store app cannot install or remove apps. `tizen.package.install/uninstall` need the *platform* privilege `packagemanager.install` (Samsung docs, checked 12-24). Do not try again without new facts.
- Installing (`core/Installer.kt`, `core/InstallService.kt`): Android always wants one confirmation for the first installation of an app by a store that is not part of the system. On Android 14+ it is asked before the download (`requestUserPreapproval`, label = English catalog name = default label in the APK), then everything runs in the background; before that it comes at the end. Updates need none on Android 12+ when this store installed the app and its targetSdk is recent (`Rules.silentTarget`): Mawaqit Home (targetSdk 28) never qualifies. Do not use `setRequestUpdateOwnership`: Android would then ask when an app updates itself.
- Background updates (`updateMode`): auto (default since 12-26, Moh asked for Google Play behaviour), notify, off. An app in use is never replaced: Android 14+ checks it (`InstallConstraints`: not visible, no foreground service, no sound), Android 12-13 only while the device is idle; older Android only notifies. The dashboard's staged rollouts are not asked: the store offers a release to everyone.
- Device code (12-26, as in Mawaqit Home, no licences): `core/DeviceId.kt` sends two salted hashes (`fp`, `fp2`) with `/v1/ping`; the dashboard answers with the permanent code (`FS-…`), shown in the settings (tap = copy). Never change the salt or `DASH_APP` (`moh-store`), not even with a new app name or application id: every device would become a new one.
- Several test files run at once: a test that builds the site sets `OUT` to its own folder.

## Open
- Store app 0.1.0: tested on emulators only, never on a real device (Fire OS 6 install windows, real remotes, silent updates).
