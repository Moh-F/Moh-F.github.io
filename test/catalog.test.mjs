import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { execFileSync } from 'node:child_process';
import os from 'node:os';
import { apkInfo } from '../scripts/apk.mjs';
import { files } from '../scripts/catalog.mjs';

const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..');

test('package and minSdk are read out of an APK with range requests only', async () => {
  const zip = fs.readFileSync(path.join(root, 'test', 'manifest.zip')); // the manifest of Mawaqit Alathan 1.0.4
  const read = async (_u, from, to) => zip.subarray(from, to + 1);
  const i = await apkInfo('x', zip.length, read);
  assert.equal(i.package, 'com.mohdev.alathan');
  assert.equal(i.minSdk, 24);
});

test('catalog files: main file first, smaller ones by processor, checksum only when GitHub gives one', () => {
  const a = (name, digest) => ({ name, digest, size: 5, browser_download_url: 'https://x/' + name });
  const sha = 'ab'.repeat(32);
  const list = [{ tag_name: 'v1.0', assets: [a('A-arm64-v8a.apk', 'sha256:' + sha), a('A-universal.apk', null), a('latest.json'), a('A-armeabi-v7a.apk')] }];
  const f = files({}, { tag: 'v1.0', file: 'A-universal.apk' }, list);
  assert.deepEqual(f.map((x) => x.abi), [null, 'arm64-v8a', 'armeabi-v7a']);
  assert.equal(f[1].sha256, sha);
  assert.equal(f[0].sha256, null);
});

test('catalog.json has every app; the store app stays hidden until it has a release', () => {
  const site = fs.mkdtempSync(path.join(os.tmpdir(), 'store-')); // build.test.mjs runs at the same time and uses _site
  execFileSync('node', ['scripts/build.mjs'], { cwd: root, env: { ...process.env, OFFLINE: '1', OUT: site }, stdio: 'pipe' });
  const c = JSON.parse(fs.readFileSync(path.join(site, 'catalog.json'), 'utf8'));
  const cfg = JSON.parse(fs.readFileSync(path.join(root, 'apps.json'), 'utf8'));
  assert.equal(c.v, 1);
  assert.deepEqual(c.apps.map((x) => x.slug), cfg.apps.map((x) => x.slug));
  for (const x of c.apps) {
    assert.ok(x.icon.startsWith('https://'));
    for (const l of ['ar', 'en', 'de']) assert.ok(x.name[l] && x.desc[l], `${x.slug} ${l}`);
  }
  assert.equal(c.store, null);
  assert.ok(!fs.existsSync(path.join(site, '0')));
  assert.ok(!fs.readFileSync(path.join(site, 'index.html'), 'utf8').includes('class="getapp"'));
});
