#!/usr/bin/env node
// Copies the button names a guide uses from the app's own source into content/guides/<slug>.json.
//   node scripts/guide-labels.mjs <slug> <source>... [--check]    (--check only reports; exit 1 when out of date)
// A source is an Android res folder, a Kotlin or Java file or folder, or a .js / .html file of the app (examples in the README).
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { LANGS, arabicOnlyProblems, parsePage, parseStrings, parseTizen, parseTri, usedKeys } from './guides.mjs';

const args = process.argv.slice(2), check = args.includes('--check');
const [slug, ...sources] = args.filter((a) => a !== '--check');
if (!slug || !sources.length) { console.error('usage: guide-labels.mjs <slug> <source>... [--check]'); process.exit(2); }
const file = path.join(path.dirname(fileURLToPath(import.meta.url)), '..', 'content', 'guides', slug + '.json');
const guide = JSON.parse(fs.readFileSync(file, 'utf8'));

const files = (p) => (fs.statSync(p).isDirectory() ? fs.readdirSync(p).flatMap((f) => files(path.join(p, f))) : [p]);
const read = (p) => fs.readFileSync(p, 'utf8');

if (guide.ui === 'ar') {
  const code = sources.flatMap(files).filter((f) => /\.(java|kt|js)$/.test(f)).map(read).join('\n');
  const bad = arabicOnlyProblems(guide, code);
  for (const p of bad) console.log('! ' + p);
  if (!bad.length) console.log(`${slug}: ${usedKeys(guide).length} button names are in the app`);
  process.exit(bad.length ? 1 : 0);
}

const strings = {};
for (const src of sources) {
  if (fs.existsSync(path.join(src, 'values', 'strings.xml'))) {
    const by = Object.fromEntries(LANGS.map((l) => [l, parseStrings(read(path.join(src, l === 'en' ? 'values' : 'values-' + l, 'strings.xml')))]));
    for (const k of Object.keys(by.en)) strings[k] = Object.fromEntries(LANGS.map((l) => [l, by[l][k]]));
  } else {
    for (const f of files(src)) {
      if (f.endsWith('.kt')) Object.assign(strings, parseTri(read(f), path.basename(f, '.kt')));
      else if (f.endsWith('.html')) Object.assign(strings, parsePage(read(f)));
      else if (f.endsWith('strings.js')) Object.assign(strings, parseTizen(read(f)));
    }
  }
}

const labels = {}, problems = [];
for (const k of usedKeys(guide)) {
  labels[k] = {};
  for (const l of LANGS) {
    const now = strings[k]?.[l], was = guide.labels?.[k]?.[l];
    if (!now) problems.push(`${k}.${l}: no longer in the app, rewrite the step that uses it`);
    else if (was !== now) problems.push(`${k}.${l}: "${was ?? ''}" is now "${now}"`);
    labels[k][l] = now ?? was;
  }
}
for (const p of problems) console.log('! ' + p);
if (check) process.exit(problems.length ? 1 : 0);
fs.writeFileSync(file, JSON.stringify({ ...guide, labels }, null, 1) + '\n');
console.log(`${slug}: ${Object.keys(labels).length} button names written`);
if (problems.some((p) => p.includes('no longer'))) process.exit(1);
