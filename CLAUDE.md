# CLAUDE.md — Moh Apps store

> Reply in Arabic. Code, commits and PRs in English. UI text ar (main, RTL) + en + de.
> Last update: 2026-12-24.

## What it is
Static Google Play–style store for Moh's apps on GitHub Pages, plus numeric short links (`/<n>/`) that redirect to the latest release asset.
Built by `scripts/build.mjs` from `apps.json` + GitHub Releases; `.github/workflows/pages.yml` rebuilds on push, every 10 minutes and on demand.

## Rules
- Never renumber or reuse an app number (`n`): links may be printed or saved on devices.
- New apps are auto-discovered every run (`DISCOVER=1`): public, non-fork, non-archived repos of `site.owner` with an .apk/.wgt release get the next number, committed back to apps.json by the workflow. `exclude` hides repos. `dl` = AFTVnews Downloader code.
- App page = about + features (`content/<slug>.json` → `features`, 4 shown) + version history (release notes, gaps from the repo's CHANGELOG.md via `changelog`; or `content/<slug>.json` → `history`). Keep it short: collapsed by default.
- Only public repos with release assets can be listed (private release assets are not downloadable).
- Tests: `node --test` (offline, uses `scripts/fixture.json`). Preview: `OFFLINE=1 node scripts/build.mjs` then serve `_site/`.
- Short links resolve the newest release live in the browser (GitHub API, 2.5 s timeout, falls back to the build-time URL), so downloads never depend on the schedule. GitHub schedules did not fire for this repo on 12-08 even after Moh edited the cron (*/15) from his account.
- Share previews: `og/<slug>.jpg` cards (1200x630) drawn by `node scripts/og-cards.js` (Playwright, run locally, commit); redirect pages have og tags, JS redirect, meta refresh only in noscript, no canonical (crawlers followed it to the APK).
- Icon badges (`assets/news.js`): "Update" 7 days after a release, "New" for an app's first 14 days; hidden per version once the visitor opens the app page (localStorage `seen`). Release data is refreshed live in the browser (cache 15 min), since schedules run only every ~5 h; `newest()` must choose the same release as `pick()` (tested).
- User guides: `content/guides/<slug>.json` is the only source, for the page `/apps/<slug>/guide/` and for `/guides/<slug>.json` (meant for a help screen inside the apps, not built yet). All six store apps have one. Button names are `[[key]]`, filled from the app's source by `scripts/guide-labels.mjs` (commands and key forms in README); Mawaqit Home is Arabic-only (`"ui": "ar"`, labels by hand, checked against the code); `checked` = app version verified. Published features only, no screenshots. Topic ids are public links: do not rename them.
- Release notes in app repos are `ar --- en --- de`; anything else is shown as-is.
