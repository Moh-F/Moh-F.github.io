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
