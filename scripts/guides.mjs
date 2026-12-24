// User guides: one source per app (content/guides/<slug>.json) for the website and for the help screen inside the apps.
// Button and menu names are written as [[string_key]] and come from the app's own strings, so a guide always
// uses the words the user sees. `labels` holds them; scripts/guide-labels.mjs refreshes and checks it.
export const LANGS = ['ar', 'en', 'de'];
const KEY = /\[\[([A-Za-z0-9_.-]+)\]\]/g;
export const DEVICES = ['tv', 'phone'];

const texts = (guide) => [
  ['intro', guide.intro],
  ...guide.topics.flatMap((t) => [
    [`${t.id}.title`, t.title],
    ...t.steps.map((s, i) => [`${t.id}.steps[${i}]`, s]),
    ...(t.note ? [[`${t.id}.note`, t.note]] : []),
  ]),
];

export function usedKeys(guide) {
  const keys = new Set();
  for (const [, text] of texts(guide)) for (const l of LANGS) for (const m of String(text?.[l] ?? '').matchAll(KEY)) keys.add(m[1]);
  return [...keys].sort();
}

// Returns a list of problems; an empty list means the guide is complete in every language.
export function checkGuide(guide) {
  const bad = [];
  if (!/^\d+(\.\d+)+$/.test(guide.checked || '')) bad.push('checked: app version the guide was checked against is missing');
  const ids = guide.topics.map((t) => t.id);
  if (new Set(ids).size !== ids.length) bad.push('duplicate topic id');
  for (const t of guide.topics) {
    if (!/^[a-z][a-z0-9-]*$/.test(t.id)) bad.push(`${t.id}: bad id`);
    if (!t.steps.length || t.steps.length > 6) bad.push(`${t.id}: 1 to 6 steps, a TV shows them on one screen`);
    for (const s of t.steps) if (s.on && !DEVICES.includes(s.on)) bad.push(`${t.id}: unknown device ${s.on}`);
  }
  for (const [where, text] of texts(guide)) {
    const keys = LANGS.map((l) => {
      if (!text?.[l]?.trim()) bad.push(`${where}: ${l} is missing`);
      return [...new Set([...String(text?.[l] ?? '').matchAll(KEY)].map((m) => m[1]))].sort().join();
    });
    if (new Set(keys).size > 1) bad.push(`${where}: the languages name different buttons`);
  }
  for (const k of usedKeys(guide)) for (const l of LANGS) if (!guide.labels?.[k]?.[l]) bad.push(`label ${k}.${l} is missing, run scripts/guide-labels.mjs`);
  return bad;
}

// Splits a text into plain parts and button names: [{ text }, { label }]
export function parts(guide, text, lang) {
  const out = [];
  let at = 0;
  for (const m of text[lang].matchAll(KEY)) {
    if (m.index > at) out.push({ text: text[lang].slice(at, m.index) });
    out.push({ label: guide.labels[m[1]][lang] });
    at = m.index + m[0].length;
  }
  if (at < text[lang].length) out.push({ text: text[lang].slice(at) });
  return out;
}

// values/strings.xml -> { key: text }. Strings with placeholders are left out: they are not fixed button names.
export function parseStrings(xml) {
  const un = (s) => s.replace(/\\(['"@?])/g, '$1').replace(/&lt;/g, '<').replace(/&gt;/g, '>').replace(/&quot;/g, '"').replace(/&amp;/g, '&');
  const out = {};
  for (const m of xml.matchAll(/<string name="([^"]+)"[^>]*>([\s\S]*?)<\/string>/g)) if (!/%(\d+\$)?[sd]/.test(m[2])) out[m[1]] = un(m[2]).trim();
  return out;
}

const TEXT = '"((?:[^"\\\\]|\\\\.)*)"';
const unesc = (s) => s.replace(/\\n/g, ' ').replace(/\\(.)/g, '$1');

// Kotlin sources of Device-Agent and Mawaqit-Alathan: every text is a Tri("ar", "en", "de").
//   object Names { val copyLink = Tri(...) } -> Names.copyLink (outside an object: the file name)
//   FBool("autoStart", group, Tri(...))      -> f.autoStart
//   Section("security", "🔒", Tri(...))      -> section.security
export function parseTri(code, file) {
  const out = {};
  let owner = file;
  const tri = `Tri\\(${TEXT},\\s*${TEXT},\\s*${TEXT}\\)`;
  const re = new RegExp(`^(?:private |internal )?object (\\w+)|val (\\w+) = ${tri}|\\bF[A-Z]\\w+\\("(\\w+)", \\w+, ${tri}|\\bSection\\("(\\w+)", ${TEXT}, ${tri}`, 'gm');
  for (const m of code.matchAll(re)) {
    if (m[1]) { owner = m[1]; continue; }
    const [key, at] = m[2] ? [`${owner}.${m[2]}`, 3] : m[6] ? [`f.${m[6]}`, 7] : [`section.${m[10]}`, 12];
    const [ar, en, de] = m.slice(at, at + 3).map(unesc);
    if (!/%s/.test(ar)) out[key] = { ar, en, de };
  }
  return out;
}

// Device-Agent's control page (assets/panel.html): key:['ar','en','de'] -> page.key
export function parsePage(html) {
  html = html.replace(/^const TABS=.*$/m, '');                  // shorter tab names of the phone layout
  const out = {}, t = "'((?:[^'\\\\]|\\\\.)*)'";
  for (const m of html.matchAll(new RegExp(`(?:'([\\w-]+)'|\\b(\\w+)):\\[${t},${t},${t}\\]`, 'g'))) {
    out['page.' + (m[1] || m[2])] = { ar: unesc(m[3]), en: unesc(m[4]), de: unesc(m[5]) };
  }
  return out;
}

// FA IPTV on Samsung (tizen/js/strings.js): FA.STRINGS = {"en":{key:text},…}
export function parseTizen(code) {
  const at = code.indexOf('FA.STRINGS = ') + 'FA.STRINGS = '.length;
  const all = JSON.parse(code.slice(at, code.lastIndexOf('}}') + 2)), out = {};
  for (const k of Object.keys(all.en)) {
    if (LANGS.every((l) => all[l]?.[k] && !/\{\d\}/.test(all[l][k]))) out[k] = Object.fromEntries(LANGS.map((l) => [l, all[l][k]]));
  }
  return out;
}

// An app whose screens are only in Arabic ("ui": "ar"): the labels are written by hand, the Arabic text must be in the
// app's code, and the other languages show their translation followed by the Arabic words the user sees.
export function arabicOnlyProblems(guide, code) {
  const bad = [];
  for (const k of usedKeys(guide)) {
    const l = guide.labels?.[k];
    if (!l) { bad.push(`${k}: write its label by hand`); continue; }
    if (!code.includes(l.ar)) bad.push(`${k}.ar: "${l.ar}" is no longer in the app, rewrite the step that uses it`);
    for (const x of ['en', 'de']) if (!l[x]?.includes(l.ar)) bad.push(`${k}.${x}: must also show the Arabic words`);
  }
  return bad;
}
