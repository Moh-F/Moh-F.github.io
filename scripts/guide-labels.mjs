#!/usr/bin/env node
// Copies the button names a guide uses from the app's own strings into content/guides/<slug>.json.
//   node scripts/guide-labels.mjs fa-iptv ../FA-IPTV/app/src/main/res          (update)
//   node scripts/guide-labels.mjs fa-iptv ../FA-IPTV/app/src/main/res --check  (only report; exit 1 when out of date)
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { LANGS, parseStrings, usedKeys } from './guides.mjs';

const [slug, res, flag] = process.argv.slice(2);
if (!slug || !res) { console.error('usage: guide-labels.mjs <slug> <app res folder> [--check]'); process.exit(2); }
const file = path.join(path.dirname(fileURLToPath(import.meta.url)), '..', 'content', 'guides', slug + '.json');
const guide = JSON.parse(fs.readFileSync(file, 'utf8'));
const strings = Object.fromEntries(LANGS.map((l) => [l, parseStrings(fs.readFileSync(path.join(res, l === 'en' ? 'values' : 'values-' + l, 'strings.xml'), 'utf8'))]));

const labels = {}, problems = [];
for (const k of usedKeys(guide)) {
  labels[k] = {};
  for (const l of LANGS) {
    const now = strings[l][k], was = guide.labels?.[k]?.[l];
    if (!now) problems.push(`${k}.${l}: no longer in the app, rewrite the step that uses it`);
    else if (was !== now) problems.push(`${k}.${l}: "${was ?? ''}" is now "${now}"`);
    labels[k][l] = now ?? was;
  }
}
for (const p of problems) console.log('! ' + p);
if (flag === '--check') process.exit(problems.length ? 1 : 0);
fs.writeFileSync(file, JSON.stringify({ ...guide, labels }, null, 1) + '\n');
console.log(`${slug}: ${Object.keys(labels).length} button names written`);
if (problems.some((p) => p.includes('no longer'))) process.exit(1);
