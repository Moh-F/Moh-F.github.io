# CLAUDE.md — Moh Apps store

> Reply in Arabic. Code, commits and PRs in English. UI text ar (main, RTL) + en + de.
> Last update: 2026-12-08.

## What it is
Static Google Play–style store for Moh's apps on GitHub Pages, plus numeric short links (`/<n>/`) that redirect to the latest release asset.
Built by `scripts/build.mjs` from `apps.json` + GitHub Releases; `.github/workflows/pages.yml` rebuilds on push, hourly and on demand.

## Rules
- Never renumber or reuse an app number (`n`): links may be printed or saved on devices.
- Only public repos with release assets can be listed (private release assets are not downloadable).
- Tests: `node --test` (offline, uses `scripts/fixture.json`). Preview: `OFFLINE=1 node scripts/build.mjs` then serve `_site/`.
- Release notes in app repos are `ar --- en --- de`; anything else is shown as-is.
