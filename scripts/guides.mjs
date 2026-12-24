// User guides: one source per app (content/guides/<slug>.json) for the website and for the help screen inside the apps.
// Button and menu names are written as [[string_key]] and come from the app's own strings, so a guide always
// uses the words the user sees. `labels` holds them; scripts/guide-labels.mjs refreshes and checks it.
export const LANGS = ['ar', 'en', 'de'];
const KEY = /\[\[([a-z0-9_]+)\]\]/g;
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
