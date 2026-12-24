// node --test   (offline: uses scripts/fixture.json)
import { test } from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import { execFileSync } from 'node:child_process';
import { pick, splitNotes, esc } from '../scripts/build.mjs';

const fixture = JSON.parse(fs.readFileSync(new URL('../scripts/fixture.json', import.meta.url)));
const cfg = JSON.parse(fs.readFileSync(new URL('../apps.json', import.meta.url)));
const app = (slug) => cfg.apps.find((a) => a.slug === slug);

test('picks newest Android release, ignoring tizen tags', () => {
  const r = pick(app('fa-iptv'), fixture['Moh-F/FA-IPTV']);
  assert.match(r.file, /^FA-IPTV-v[\d.]+-universal\.apk$/);
  assert.ok(!r.tag.startsWith('tizen'));
});

test('picks tizen .wgt for Samsung entries', () => {
  const r = pick(app('fa-iptv-samsung'), fixture['Moh-F/FA-IPTV']);
  assert.match(r.file, /\.wgt$/);
  assert.match(r.tag, /^tizen-v/);
});

test('Mawaqit Home takes version from the release name of tag "latest"', () => {
  const r = pick(app('mawaqit-home'), fixture['Moh-F/Mawaqit-Home']);
  assert.equal(r.tag, 'latest');
  assert.match(r.version, /^2\.1\.\d+$/);
});

test('skips drafts, prereleases and releases without a matching asset', () => {
  const a = { tag: '^v', asset: '\\.apk$' };
  const list = [
    { tag_name: 'v3', draft: true, published_at: '2026-03-01', assets: [{ name: 'x.apk' }] },
    { tag_name: 'v2', prerelease: true, published_at: '2026-02-01', assets: [{ name: 'x.apk' }] },
    { tag_name: 'v1.5', published_at: '2026-01-15', assets: [{ name: 'notes.txt' }] },
    { tag_name: 'v1', published_at: '2026-01-01', body: '', assets: [{ name: 'x.apk', size: 1, download_count: 4, browser_download_url: 'u' }] },
  ];
  const r = pick(a, list);
  assert.equal(r.tag, 'v1');
  assert.equal(r.downloads, 4);
});

test('release notes split into ar/en/de', () => {
  assert.deepEqual(splitNotes('عربي\n\n---\n\nEnglish\n\n---\n\nDeutsch'), { ar: 'عربي', en: 'English', de: 'Deutsch' });
  assert.equal(splitNotes('only one').de, 'only one');
});

test('escapes HTML', () => assert.equal(esc('<a href="x">'), '&lt;a href=&quot;x&quot;&gt;'));

test('apps.json: unique numbers and slugs, icons exist', () => {
  const n = cfg.apps.map((a) => a.n), s = cfg.apps.map((a) => a.slug);
  assert.equal(new Set(n).size, n.length);
  assert.equal(new Set(s).size, s.length);
  for (const a of cfg.apps) {
    assert.ok(fs.existsSync(new URL('../' + a.icon, import.meta.url)), a.icon);
    for (const k of ['name', 'short', 'desc', 'category']) for (const l of ['ar', 'en', 'de']) assert.ok(a[k][l], `${a.slug}.${k}.${l}`);
  }
});

test('full offline build writes store, app pages and number redirects', () => {
  execFileSync(process.execPath, ['scripts/build.mjs'], { env: { ...process.env, OFFLINE: '1' }, cwd: new URL('..', import.meta.url) });
  const site = new URL('../_site/', import.meta.url);
  for (const a of cfg.apps) {
    const r = fs.readFileSync(new URL(`${a.n}/index.html`, site), 'utf8');
    assert.match(r, /http-equiv="refresh" content="0; url=https:\/\/github\.com\/Moh-F\//);
    assert.ok(fs.existsSync(new URL(`apps/${a.slug}/index.html`, site)));
  }
  const links = JSON.parse(fs.readFileSync(new URL('links.json', site)));
  assert.equal(Object.keys(links.links).length, cfg.apps.length);
});

import { tagPattern, assetPattern, discoverFrom } from '../scripts/build.mjs';

test('tag and asset patterns derived from a release', () => {
  assert.equal(tagPattern('v1.2.3'), '^v\\d');
  assert.equal(tagPattern('tizen-v1.7.1'), '^tizen-v\\d');
  assert.equal(tagPattern('latest'), '^latest$');
  assert.equal(assetPattern(['A-v1-arm64.apk', 'A-v1-universal.apk', 'latest.json'], /\.apk$/i), 'universal\\.apk$');
  assert.equal(assetPattern(['A-v1.apk'], /\.apk$/i), '\\.apk$');
});

test('discovery adds new public repos with the next free number and never touches existing ones', () => {
  const c = JSON.parse(JSON.stringify(cfg));
  const before = c.apps.map((a) => a.n);
  const next = Math.max(...before) + 1;
  const repos = [
    { full_name: 'Moh-F/FA-IPTV', name: 'FA-IPTV' },
    { full_name: 'Moh-F/New-App', name: 'New-App', description: 'Something new' },
    { full_name: 'Moh-F/Forked', name: 'Forked', fork: true },
    { full_name: 'Moh-F/Secret', name: 'Secret', private: true },
    { full_name: 'Moh-F/TizenTube-Samsung-Smart-TV', name: 'TizenTube-Samsung-Smart-TV' },
    { full_name: 'Moh-F/Docs-Only', name: 'Docs-Only' },
  ];
  const rel = (tag, ...names) => ({ tag_name: tag, published_at: '2026-12-01', assets: names.map((name) => ({ name })) });
  const releasesOf = (full) => ({
    'Moh-F/FA-IPTV': fixture['Moh-F/FA-IPTV'],
    'Moh-F/New-App': [rel('v2.0.0', 'New-App-v2.0.0.apk'), rel('tv-v1.0', 'New-App.wgt')],
    'Moh-F/Forked': [rel('v1', 'x.apk')],
    'Moh-F/Secret': [rel('v1', 'x.apk')],
    'Moh-F/TizenTube-Samsung-Smart-TV': [rel('v1', 'x.wgt')],
    'Moh-F/Docs-Only': [rel('v1', 'notes.pdf')],
  })[full];
  const added = discoverFrom(c, repos, releasesOf);
  assert.deepEqual(added.map((a) => [a.repo, a.platform, a.n]), [['Moh-F/New-App', 'android', next], ['Moh-F/New-App', 'tizen', next + 1]]);
  assert.equal(added[0].tag, '^v\\d');
  assert.equal(added[1].tag, '^tv-v\\d');
  assert.equal(added[0].short.ar, 'Something new');
  assert.deepEqual(c.apps.slice(0, before.length).map((a) => a.n), before);
  assert.equal(discoverFrom(c, repos, releasesOf).length, 0, 'second run adds nothing');
});

import { parseChangelog, history } from '../scripts/build.mjs';

test('changelog sections are parsed by version', () => {
  const c = parseChangelog('# Changelog\n\n## 1.2.0\n- b\n- c\n## [1.1.0] - 2026-01-01\n- a\n');
  assert.deepEqual(c, { '1.2.0': '- b\n- c', '1.1.0': '- a' });
});

test('history: trilingual release notes win, changelog fills releases without notes, newest first', () => {
  const app = { tag: '^v\\d' };
  const list = [
    { tag_name: 'v1.1.0', published_at: '2026-02-01', body: 'ع\n---\nE\n---\nD' },
    { tag_name: 'v1.0.0', published_at: '2026-01-01', body: '' },
    { tag_name: 'tizen-v9.0.0', published_at: '2026-03-01', body: 'x' },
  ];
  const h = history(app, list, '## 1.10.0\n- ten\n## 1.1.0\n- cl\n## 1.0.0\n- first\n', null);
  assert.deepEqual(h.map((x) => x.version), ['1.10.0', '1.1.0', '1.0.0']);
  assert.equal(h[1].notes.ar, 'ع');
  assert.equal(h[2].notes.de, '- first');
  assert.equal(h[0].date, null);
});

test('every Android/Tizen app in the fixture gets a history and features', () => {
  execFileSync(process.execPath, ['scripts/build.mjs'], { env: { ...process.env, OFFLINE: '1' }, cwd: new URL('..', import.meta.url) });
  for (const a of cfg.apps) {
    const html = fs.readFileSync(new URL(`../_site/apps/${a.slug}/index.html`, import.meta.url), 'utf8');
    assert.match(html, /class="timeline"/, a.slug);
    assert.match(html, /class="feats"/, a.slug);
  }
});

import { cleanPrivacy } from '../scripts/build.mjs';

test('privacy text drops template hints and draft notes', () => {
  const c = cleanPrivacy('# Privacy\n\nNo data. Add every other endpoint your app uses here.\n\n> Draft for a private app.\n');
  assert.equal(c, 'No data.');
});

test('help page, privacy pages, TV variant and share previews are built', () => {
  const site = new URL('../_site/', import.meta.url);
  assert.ok(fs.existsSync(new URL('help/index.html', site)));
  for (const a of cfg.apps) assert.ok(fs.existsSync(new URL(`apps/${a.slug}/privacy/index.html`, site)), a.slug);
  const r1 = fs.readFileSync(new URL('1/index.html', site), 'utf8');
  assert.match(r1, /armeabi-v7a\.apk/);
  assert.match(r1, /og:image" content="https:\/\/moh-f\.github\.io\/og\/fa-iptv\.jpg"/);
  assert.doesNotMatch(r1, /rel="canonical"/);
});

import '../assets/news.js';
import { firstRelease } from '../scripts/build.mjs';
const { badge, newest, ago } = globalThis.StoreNews;

test('badge: update for 7 days, new app for 14, gone once that version was seen', () => {
  const now = Date.parse('2026-12-24T12:00:00Z');
  const r = { v: '1.2.0', d: '2026-12-20T12:00:00Z', first: '2026-11-27T00:00:00Z' };
  assert.equal(badge(r, undefined, now), 'update');
  assert.equal(badge(r, '1.1.0', now), 'update', 'a newer version brings it back');
  assert.equal(badge(r, '1.2.0', now), '');
  assert.equal(badge({ ...r, d: '2026-12-17T11:00:00Z' }, undefined, now), '');
  assert.equal(badge({ ...r, first: '2026-12-20T12:00:00Z' }, undefined, now), 'new');
  assert.equal(badge({ v: '1', d: '2026-12-12T12:00:00Z', first: '2026-12-12T12:00:00Z' }, undefined, now), 'new');
  assert.equal(badge({ ...r, first: null }, undefined, now), 'update');
  assert.equal(badge({}, undefined, now), '');
});

test('the live lookup in the browser picks the same release as the build', () => {
  for (const a of cfg.apps) {
    const list = fixture[a.repo];
    if (!list) continue;
    const b = pick(a, list), n = newest(a, list);
    assert.deepEqual([n.v, n.d, n.url, n.tv || null], [b.version, b.date, b.url, b.tvUrl], a.slug);
  }
});

test('first release date is unknown for a rolling tag; relative time uses western digits', () => {
  assert.equal(firstRelease(app('mawaqit-home'), fixture['Moh-F/Mawaqit-Home']), null);
  assert.ok(firstRelease(app('fa-iptv'), fixture['Moh-F/FA-IPTV']));
  assert.match(ago('2026-12-24T00:00:00Z', 'ar', Date.parse('2026-12-24T05:00:00Z')), /5/);
});

import { arabicOnlyProblems, checkGuide, parsePage, parseStrings, parseTizen, parseTri, parts, usedKeys } from '../scripts/guides.mjs';

const guides = fs.readdirSync(new URL('../content/guides/', import.meta.url)).filter((f) => f.endsWith('.json'))
  .map((f) => [f.replace('.json', ''), JSON.parse(fs.readFileSync(new URL('../content/guides/' + f, import.meta.url), 'utf8'))]);

test('every guide belongs to an app, is complete in ar/en/de and becomes a page and a JSON file', () => {
  for (const [slug, g] of guides) {
    assert.ok(app(slug), slug);
    assert.deepEqual(checkGuide(g), [], slug);
    assert.deepEqual(Object.keys(g.labels).sort(), usedKeys(g), slug + ': unused or missing labels');
    const site = new URL('../_site/', import.meta.url);
    const html = fs.readFileSync(new URL(`apps/${slug}/guide/index.html`, site), 'utf8');
    for (const x of g.topics) assert.ok(html.includes(`id="${x.id}"`), x.id);
    assert.doesNotMatch(html, /\[\[/);
    assert.match(fs.readFileSync(new URL(`apps/${slug}/index.html`, site), 'utf8'), /href="guide\/"/);
    assert.deepEqual(JSON.parse(fs.readFileSync(new URL(`guides/${slug}.json`, site), 'utf8')), g);
  }
});

test('a guide with a missing language, button name or version is refused', () => {
  const g = { checked: '1.0', intro: { ar: 'ا', en: 'a', de: 'a' }, labels: {}, topics: [{ id: 'x', title: { ar: 'ا', en: 'a', de: '' }, steps: [{ ar: '[[k]]', en: 'k', de: '[[k]]' }] }] };
  const bad = checkGuide(g).join('\n');
  assert.match(bad, /x\.title: de is missing/);
  assert.match(bad, /different buttons/);
  assert.match(bad, /label k\.ar is missing/);
  assert.match(checkGuide({ ...g, checked: '' }).join(), /checked/);
});

test('button names come from strings.xml; strings with placeholders are not button names', () => {
  const s = parseStrings('<string name="a">Don\\\'t &amp; go</string><string name="b">Resume at %1$s</string>');
  assert.deepEqual(s, { a: "Don't & go" });
  assert.deepEqual(parts({ labels: { a: { en: 'Go' } } }, { en: 'Press [[a]].' }, 'en'), [{ text: 'Press ' }, { label: 'Go' }, { text: '.' }]);
});

test('button names are read from Kotlin, the control page and the Samsung strings', () => {
  const k = parseTri(`object Names {
    val copyLink = Tri("نسخ", "Copy", "Kopieren")
    val wants = Tri("%s", "%s wants", "%s will")
}
object Schema {
    val a = Section("security", "🔒", Tri("ا", "Security", "S"))
    FBool("autoStart", gStart, Tri("ت", "Say \\"hi\\"", "H"), true)
}`, 'Names');
  assert.deepEqual(k, { 'Names.copyLink': { ar: 'نسخ', en: 'Copy', de: 'Kopieren' }, 'section.security': { ar: 'ا', en: 'Security', de: 'S' }, 'f.autoStart': { ar: 'ت', en: 'Say "hi"', de: 'H' } });
  assert.deepEqual(parsePage("const I={agent:['ا','Agent & log','Log'],'scr-x':['ب','It\\'s','X']};\nconst TABS={agent:['ا','Agent','Agent']};"),
    { 'page.agent': { ar: 'ا', en: 'Agent & log', de: 'Log' }, 'page.scr-x': { ar: 'ب', en: "It's", de: 'X' } });
  assert.deepEqual(parseTizen('(function(g){ g.FA.STRINGS = {"en":{"a":"A","n":"{0} x"},"ar":{"a":"ا","n":"{0}"},"de":{"a":"Ä","n":"{0}"}}; })(this);'), { a: { ar: 'ا', en: 'A', de: 'Ä' } });
});

test('an Arabic-only app: a renamed button, or a label without the Arabic words, is reported', () => {
  const g = { intro: { ar: '[[k]]', en: '[[k]]', de: '[[k]]' }, topics: [], labels: { k: { ar: 'الأذان', en: 'Adhan · الأذان', de: 'Adhan' } } };
  assert.deepEqual(arabicOnlyProblems(g, 'l.add("الأذان")'), ['k.de: must also show the Arabic words']);
  assert.match(arabicOnlyProblems(g, '')[0], /no longer in the app/);
});
