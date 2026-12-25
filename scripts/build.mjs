#!/usr/bin/env node
// Builds the static store into _site/ from apps.json + the latest GitHub release of each app.
//   node scripts/build.mjs            (uses GITHUB_TOKEN if set; works without it at 60 API calls/hour)
//   OFFLINE=1 node scripts/build.mjs  (uses scripts/fixture.json instead of the API, for tests)
import fs from 'node:fs';
import path from 'node:path';
import { createRequire } from 'node:module';
import { fileURLToPath } from 'node:url';
import { apkInfo } from './apk.mjs';
import { catalog, entry } from './catalog.mjs';
import { checkGuide, parts } from './guides.mjs';

const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..');
const out = path.resolve(root, process.env.OUT || '_site'); // tests that run side by side build into their own folder
const require = createRequire(import.meta.url);
require('./qrcode.js');
const qrcode = globalThis.qrcode;

const cfg = JSON.parse(fs.readFileSync(path.join(root, 'apps.json'), 'utf8'));
const LANGS = ['ar', 'en', 'de'];
const SITE = cfg.site.url.replace(/\/$/, '');
const HOST = SITE.replace(/^https?:\/\//, '');

// ---------- GitHub ----------
const cache = new Map();
async function releases(repo) {
  if (cache.has(repo)) return cache.get(repo);
  let data;
  if (process.env.OFFLINE) {
    data = JSON.parse(fs.readFileSync(path.join(root, 'scripts', 'fixture.json'), 'utf8'))[repo] || [];
  } else {
    const headers = { Accept: 'application/vnd.github+json', 'User-Agent': 'apps-store-build' };
    if (process.env.GITHUB_TOKEN) headers.Authorization = 'Bearer ' + process.env.GITHUB_TOKEN;
    const r = await fetch(`https://api.github.com/repos/${repo}/releases?per_page=100`, { headers });
    if (!r.ok) throw new Error(`${repo}: HTTP ${r.status} ${await r.text()}`);
    data = await r.json();
  }
  cache.set(repo, data);
  return data;
}

const changelog = (app) => repoFile(app, app.changelog || 'CHANGELOG.md');
async function repoFile(app, file) {
  const key = `${app.repo}/${file}`;
  if (cache.has(key)) return cache.get(key);
  let text = '';
  if (process.env.OFFLINE) {
    text = (JSON.parse(fs.readFileSync(path.join(root, 'scripts', 'fixture.json'), 'utf8'))._changelogs || {})[key] || '';
  } else {
    const headers = { Accept: 'application/vnd.github.raw', 'User-Agent': 'apps-store-build' };
    if (process.env.GITHUB_TOKEN) headers.Authorization = 'Bearer ' + process.env.GITHUB_TOKEN;
    const r = await fetch(`https://api.github.com/repos/${app.repo}/contents/${file}`, { headers });
    if (r.ok) text = await r.text();
  }
  cache.set(key, text);
  return text;
}

// "## 1.2.3 ..." sections of a CHANGELOG.md -> { "1.2.3": "- ...\n- ..." }
export function parseChangelog(text) {
  const out = {};
  let cur = null;
  for (const line of String(text).replace(/\r/g, '').split('\n')) {
    const h = /^##\s+\[?v?(\d+(?:\.\d+)+)/.exec(line);
    if (h) { cur = h[1]; out[cur] = ''; continue; }
    if (/^#\s/.test(line)) { cur = null; continue; }
    if (cur) out[cur] += line + '\n';
  }
  for (const k of Object.keys(out)) out[k] = out[k].trim();
  return out;
}

const cmpVer = (a, b) => {
  const x = a.split('.').map(Number), y = b.split('.').map(Number);
  for (let i = 0; i < Math.max(x.length, y.length); i++) if ((x[i] || 0) !== (y[i] || 0)) return (y[i] || 0) - (x[i] || 0);
  return 0;
};

// Version history: release notes (ar/en/de) first, the repo's CHANGELOG.md fills the gaps.
export function history(app, list, changelogText, content) {
  if (content && content.history) {
    return content.history.map((h) => ({ version: h.version || '', date: h.date, notes: { ar: h.ar, en: h.en, de: h.de } }));
  }
  const tag = new RegExp(app.tag);
  const cl = parseChangelog(changelogText || '');
  const byVer = new Map();
  for (const r of list) {
    if (r.draft || r.prerelease || !tag.test(r.tag_name)) continue;
    const m = /(\d+(?:\.\d+)+)/.exec(r.tag_name);
    if (!m) continue;
    const notes = splitNotes(r.body || '');
    byVer.set(m[1], { version: m[1], date: r.published_at, notes: notes.ar ? notes : null });
  }
  for (const v of Object.keys(cl)) if (!byVer.has(v)) byVer.set(v, { version: v, date: null, notes: null });
  const out = [];
  for (const h of byVer.values()) {
    if (!h.notes && cl[h.version]) h.notes = { ar: cl[h.version], en: cl[h.version], de: cl[h.version] };
    if (h.notes) out.push(h);
  }
  return out.sort((a, b) => cmpVer(a.version, b.version));
}

export function pick(app, list) {
  const tag = new RegExp(app.tag);
  const asset = new RegExp(app.asset);
  const matching = list.filter((r) => !r.draft && !r.prerelease && tag.test(r.tag_name));
  matching.sort((a, b) => Date.parse(b.published_at) - Date.parse(a.published_at));
  for (const rel of matching) {
    const a = (rel.assets || []).find((x) => asset.test(x.name));
    if (!a) continue;
    const downloads = matching.reduce((s, r) => s + (r.assets || []).filter((x) => asset.test(x.name)).reduce((t, x) => t + (x.download_count || 0), 0), 0);
    const fromName = app.versionFrom === 'name' || !/\d/.test(rel.tag_name) ? /(\d+(?:\.\d+)+)/.exec(rel.name || '') : null;
    const version = fromName ? fromName[1] : rel.tag_name.replace(/^[a-z-]*v/i, '');
    const tv = app.tvAsset ? (rel.assets || []).find((x) => new RegExp(app.tvAsset).test(x.name)) : null;
    return {
      version,
      tvUrl: tv ? tv.browser_download_url : null,
      tvSize: tv ? tv.size : null,
      tag: rel.tag_name,
      date: rel.published_at,
      url: a.browser_download_url,
      file: a.name,
      size: a.size,
      downloads,
      page: rel.html_url,
      notes: splitNotes(app.versionFrom === 'name' ? '' : rel.body || ''),
    };
  }
  return null;
}

// Date of the app's first release, or null when it cannot be known (a rolling tag such as "latest", or a cut-off list).
export function firstRelease(app, list) {
  const tag = new RegExp(app.tag);
  const own = list.filter((r) => !r.draft && !r.prerelease && tag.test(r.tag_name));
  if (list.length >= 100 || !own.length || own.some((r) => !/\d/.test(r.tag_name))) return null;
  return own.map((r) => r.published_at).sort((a, b) => Date.parse(a) - Date.parse(b))[0];
}

// Release notes are "ar --- en --- de" in Moh's repos. Anything else is shown as-is in every language.
export function splitNotes(body) {
  const parts = body.replace(/\r/g, '').split(/\n-{3,}\n/).map((s) => s.trim()).filter(Boolean);
  if (parts.length === 3) return { ar: parts[0], en: parts[1], de: parts[2] };
  if (parts.length === 2) return { ar: parts[0], en: parts[1], de: parts[1] };
  const all = body.trim();
  return { ar: all, en: all, de: all };
}

// ---------- HTML helpers ----------
export const esc = (s) => String(s ?? '').replace(/[&<>"']/g, (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]));
const t = (obj, tag = 'span') => LANGS.map((l) => `<${tag} data-t="${l}">${esc(obj[l] ?? obj.en ?? '')}</${tag}>`).join('');
const T = (ar, en, de) => t({ ar, en, de });
// Like T, but the strings may hold {link:N} which becomes an LTR-isolated short link (keeps Arabic text readable).
const TL = (ar, en, de) => LANGS.map((l, i) => `<span data-t="${l}">${esc([ar, en, de][i]).replace(/&lt;(\/?b)&gt;/g, '<$1>').replace(/\{link:([^}]*)\}/g, (_, n) => `<bdi dir="ltr"><code>${esc(HOST)}/${n}</code></bdi>`)}</span>`).join('');

function md(text) {
  const lines = text.replace(/^#{1,6} .*\d+\.\d+.*\n/, '').split('\n');
  let html = '', inList = false;
  for (const raw of lines) {
    const line = raw.trim();
    const li = /^[-*] (.*)/.exec(line);
    if (li) { if (!inList) { html += '<ul>'; inList = true; } html += `<li dir="auto">${inline(li[1])}</li>`; continue; }
    if (inList) { html += '</ul>'; inList = false; }
    if (!line) continue;
    const h = /^#{1,6} (.*)/.exec(line);
    html += h ? `<h4 dir="auto">${inline(h[1])}</h4>` : `<p dir="auto">${inline(line)}</p>`;
  }
  if (inList) html += '</ul>';
  return html;
}
const inline = (s) => esc(s).replace(/\*\*(.+?)\*\*/g, '<b>$1</b>').replace(/`(.+?)`/g, '<code>$1</code>');

function firstLine(text) {
  const l = text.replace(/^#{1,6} .*\n/, '').split('\n').map((x) => x.replace(/^[-*]\s+/, '').trim()).find(Boolean) || '';
  const c = l.replace(/\*\*|`/g, '').replace(/^(الإصدار|Version)\s+[\d.]+:\s*/, '');
  const d = c.charAt(0).toUpperCase() + c.slice(1);
  return d.length > 90 ? d.slice(0, 88).replace(/\s+\S*$/, '') + '…' : d;
}

function featuresHtml(feats) {
  if (!feats || !feats.length) return '';
  const tile = (f) => `<div class="feat"><span class="fi">${esc(f.i)}</span><div>${LANGS.map((l) => `<div data-t="${l}"><b>${esc(f[l][0])}</b><small>${esc(f[l][1])}</small></div>`).join('')}</div></div>`;
  const SHOW = 4;
  const more = feats.length > SHOW
    ? `<details class="more"><summary>${T('عرض كل الميزات', 'Show all features', 'Alle Funktionen')} <span class="cnt">${feats.length}</span></summary><div class="feats">${feats.slice(SHOW).map(tile).join('')}</div></details>`
    : '';
  return `<section><h3>${T('الميزات', 'Features', 'Funktionen')}</h3><div class="feats">${feats.slice(0, SHOW).map(tile).join('')}</div>${more}</section>`;
}

function historyHtml(hist) {
  if (!hist.length) return '';
  const item = (h, i) => `<li><details${i === 0 ? ' open' : ''}><summary>
    ${h.version ? `<b class="ver" dir="ltr">${esc(h.version)}</b>` : ''}${h.date ? `<time dir="ltr">${day(h.date)}</time>` : ''}
    ${i === 0 ? `<span class="new">${T('الأحدث', 'Latest', 'Neu')}</span>` : ''}
    <span class="sum">${LANGS.map((l) => `<span data-t="${l}" dir="auto">${esc(firstLine(h.notes[l]))}</span>`).join('')}</span>
  </summary>${LANGS.map((l) => `<div class="notes" data-t="${l}">${md(h.notes[l])}</div>`).join('')}</details></li>`;
  const SHOW = 5;
  const rest = hist.length > SHOW
    ? `<details class="more"><summary>${T('كل الإصدارات', 'All versions', 'Alle Versionen')} <span class="cnt">${hist.length}</span></summary><ol class="timeline">${hist.slice(SHOW).map((h, i) => item(h, i + SHOW)).join('')}</ol></details>`
    : '';
  return `<section><h3>${T('سجل الإصدارات', 'Version history', 'Versionsverlauf')}</h3><ol class="timeline">${hist.slice(0, SHOW).map(item).join('')}</ol>${rest}</section>`;
}

const mb = (n) => (n / 1048576).toFixed(n < 10485760 ? 1 : 0) + ' MB';
const day = (d) => d.slice(0, 10);
const count = (n) => (n >= 1000 ? (n / 1000).toFixed(1).replace(/\.0$/, '') + 'K' : String(n)) + '+';

const DEVICES = {
  phone: ['📱', 'جوال وتابلت', 'Phone & tablet', 'Handy & Tablet'],
  tv: ['📺', 'Android TV / Google TV', 'Android TV / Google TV', 'Android TV / Google TV'],
  firetv: ['🔥', 'Fire TV', 'Fire TV', 'Fire TV'],
  samsung: ['🖥️', 'تلفاز Samsung', 'Samsung TV', 'Samsung-TV'],
};


// Short link row: tappable link + copy + share (+ Downloader code when the app has one).
function linkBox(app, rel, { compact = false } = {}) {
  const url = `${SITE}/${app.n}`;
  const v = rel ? ` ${rel.version}` : '';
  const share = {
    ar: `حمّل ${app.name.ar}${v}: ${url}`,
    en: `Download ${app.name.en}${v}: ${url}`,
    de: `${app.name.de}${v} herunterladen: ${url}`,
  };
  const attrs = LANGS.map((l) => `data-text-${l}="${esc(share[l])}"`).join(' ');
  const dl = app.dl && app.platform !== 'tizen' // Downloader runs on Fire TV / Android TV, not on Samsung TVs
    ? `<div class="dl"><span class="dl-l">${T('في تطبيق Downloader اكتب', 'In the Downloader app type', 'In der Downloader-App eingeben')}</span>
       <button class="code" data-copy="${esc(app.dl)}" dir="ltr" title="Downloader">${esc(app.dl)}</button></div>`
    : '';
  return `<div class="linkbox${compact ? ' compact' : ''}">
  <div class="lb-row">
    <a class="sl" href="${esc(url)}" dir="ltr" title="${esc(url)}">${esc(HOST)}/<b>${app.n}</b></a>
    <button class="ib" data-copy="${esc(url)}" aria-label="copy"><svg viewBox="0 0 24 24"><rect x="8" y="8" width="12" height="12" rx="2"/><path d="M16 8V6a2 2 0 0 0-2-2H6a2 2 0 0 0-2 2v8a2 2 0 0 0 2 2h2"/></svg><span class="lbl">${T('نسخ', 'Copy', 'Kopieren')}</span></button>
    <button class="ib" data-share="${esc(url)}" data-title="${esc(app.name.en)}" ${attrs} aria-label="share"><svg viewBox="0 0 24 24"><circle cx="18" cy="5" r="3"/><circle cx="6" cy="12" r="3"/><circle cx="18" cy="19" r="3"/><path d="m8.6 13.5 6.8 4M15.4 6.5l-6.8 4"/></svg><span class="lbl">${T('مشاركة', 'Share', 'Teilen')}</span></button>
  </div>
  ${dl}
</div>`;
}

function qrSvg(text) {
  const q = qrcode(0, 'M');
  q.addData(text);
  q.make();
  return q.createSvgTag({ cellSize: 4, margin: 2, scalable: true, alt: text });
}

function og({ title, desc, image, url }) {
  return [
    `<meta property="og:type" content="website">`,
    `<meta property="og:site_name" content="${esc(cfg.site.title.ar)} · ${esc(cfg.site.title.en)}">`,
    `<meta property="og:title" content="${esc(title)}">`,
    desc ? `<meta property="og:description" content="${esc(desc)}"><meta name="description" content="${esc(desc)}">` : '',
    image ? `<meta property="og:image" content="${esc(image)}">` + (image.includes('/og/')
      ? `<meta property="og:image:width" content="1200"><meta property="og:image:height" content="630"><meta property="og:image:type" content="image/jpeg"><meta name="twitter:card" content="summary_large_image">`
      : `<meta name="twitter:card" content="summary">`) : '',
    url ? `<meta property="og:url" content="${esc(url)}">` : '',
  ].join('\n');
}
const ogApp = (app, rel, url) => og({
  title: `${app.name.ar === app.name.en ? app.name.en : app.name.ar + ' · ' + app.name.en}${rel ? ' ' + rel.version : ''}`,
  desc: `${app.short.ar} · ${app.short.en}`,
  image: fs.existsSync(path.join(root, 'og', app.slug + '.jpg')) ? `${SITE}/og/${app.slug}.jpg`
    : app.icon && !app.icon.endsWith('.svg') ? `${SITE}/${app.icon}` : `${SITE}/assets/logo.png`,
  url,
});

function layout({ title, body, depth, head = '' }) {
  const up = depth ? '../'.repeat(depth) : './';
  return `<!DOCTYPE html>
<html lang="ar" dir="rtl" data-l="ar">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1">
<title>${esc(title)}</title>
<link rel="stylesheet" href="${up}assets/store.css">
<link rel="icon" href="${up}assets/logo.svg">
<link rel="manifest" href="${up}manifest.webmanifest">
<link rel="apple-touch-icon" href="${up}assets/app-192.png">
<meta name="theme-color" content="#0b1220">
${head}
<script src="${up}assets/lang.js"></script>
<script src="${up}assets/news.js"></script>
</head>
<body>
<header class="top">
  <a class="brand" href="${up}"><img src="${up}assets/logo.svg" alt="">${t(cfg.site.title)}</a>
  <a class="help" href="${up}help/">${T('كيف أثبّت؟', 'How to install', 'Anleitung')}</a>
  <nav class="langs"><button data-set="ar">ع</button><button data-set="en">EN</button><button data-set="de">DE</button></nav>
</header>
<main>
${body}
</main>
<footer>${T('كل التطبيقات من تطوير ' + cfg.site.developer + ' · تُحدَّث تلقائياً من GitHub', 'All apps by ' + cfg.site.developer + ' · updated automatically from GitHub', 'Alle Apps von ' + cfg.site.developer + ' · automatisch aus GitHub aktualisiert')}</footer>
</body>
</html>
`;
}

// What assets/news.js needs to show the badge and to look for a newer release live.
const newsData = (app, rel) => `data-app="${esc(JSON.stringify({
  slug: app.slug, repo: app.repo, tag: app.tag, asset: app.asset, tvAsset: app.tvAsset, versionFrom: app.versionFrom,
  v: rel?.version, d: rel?.date, first: rel?.first,
}))}"`;
const iconHtml = (app, up, big) => `<span class="ico"><img class="icon${big ? ' big' : ''}" src="${up}${app.icon}" alt=""${big ? '' : ' loading="lazy"'}>
    <span class="badge" data-badge="new" hidden>${T('جديد', 'New', 'Neu')}</span><span class="badge up" data-badge="update" hidden>${T('تحديث', 'Update', 'Update')}</span></span>`;

function card(app, rel, up) {
  const find = LANGS.flatMap((l) => [app.name[l], app.short[l], app.category[l]]).concat(String(app.n)).join(' ');
  return `<a class="card" data-find="${esc(find)}" data-dev="${app.devices.join(' ')}" ${newsData(app, rel)} href="${up}apps/${app.slug}/">
  ${iconHtml(app, up)}
  <div class="meta">
    <b>${t(app.name)}</b>
    <small>${t(app.short)}</small>
    <small class="sub">${t(app.category)}${rel ? ` · <bdi dir="ltr">v<span data-f="version">${esc(rel.version)}</span></bdi>` : ''}<span class="ago" hidden> · ${T('', '', '')}</span></small>
  </div>
  <span class="num" title="${esc(HOST)}/${app.n}">${app.n}</span>
</a>`;
}

// The store's own Android app: a banner on the first page, once it has a release.
function storeBanner(store) {
  if (!store?.rel) return '';
  return `<section class="getapp">
  <img src="./${esc(store.app.icon)}" alt="">
  <div><h2>${t(store.app.name)}</h2><p>${t(store.app.short)}</p></div>
  <div class="getapp-go"><a class="install" href="./apps/${store.app.slug}/">${T('احصل على التطبيق', 'Get the app', 'App holen')}</a>
  <bdi dir="ltr"><code>${esc(HOST)}/${store.app.n}</code></bdi></div>
</section>`;
}

function toolbar(items) {
  const has = Object.keys(DEVICES).filter((d) => items.some((x) => x.app.devices.includes(d)));
  const hint = { ar: 'ابحث عن تطبيق أو اكتب رقمه', en: 'Search for an app or type its number', de: 'App suchen oder Nummer eingeben' };
  return `<div class="finder" role="search">
  <input id="q" type="search" autocomplete="off" enterkeyhint="search" aria-label="${esc(hint.en)}" ${LANGS.map((l) => `data-hint-${l}="${esc(hint[l])}"`).join(' ')}>
  <div class="chips"><button class="chip on" data-dev-pick="">${T('الكل', 'All', 'Alle')}</button>${has.map((d) => `<button class="chip" data-dev-pick="${d}">${DEVICES[d][0]} ${T(DEVICES[d][1], DEVICES[d][2], DEVICES[d][3])}</button>`).join('')}</div>
</div>
<p class="none" id="none" hidden>${T('لا نتائج', 'No results', 'Keine Treffer')}</p>`;
}

// What changed lately, across all apps.
function latestHtml(items) {
  const list = items.filter((x) => x.rel).sort((a, b) => Date.parse(b.rel.date) - Date.parse(a.rel.date)).slice(0, 4);
  if (!list.length) return '';
  return `<section class="latest" data-browse><h2>${T('آخر التحديثات', 'Latest updates', 'Neueste Updates')}</h2><div class="grid">${list.map((x) => {
    const h = x.hist.find((v) => v.version === x.rel.version);
    return `<a class="news" href="./apps/${x.app.slug}/"><img src="./${esc(x.app.icon)}" alt="" loading="lazy"><div><b>${t(x.app.name)}</b> <small dir="ltr">${esc(x.rel.version)} · ${day(x.rel.date)}</small>
      ${h ? `<p>${LANGS.map((l) => `<span data-t="${l}" dir="auto">${esc(firstLine(h.notes[l]))}</span>`).join('')}</p>` : ''}</div></a>`;
  }).join('')}</div></section>`;
}

function indexPage(items, store) {
  const groups = [
    ['android', T('تطبيقات Android و Fire TV', 'Android & Fire TV apps', 'Android- & Fire-TV-Apps')],
    ['tizen', T('تطبيقات تلفاز Samsung', 'Samsung TV apps', 'Samsung-TV-Apps')],
  ];
  const sections = groups.map(([p, h]) => {
    const list = items.filter((x) => x.app.platform === p);
    if (!list.length) return '';
    return `<section data-group><h2>${h}</h2><div class="grid">${list.map((x) => card(x.app, x.rel, './')).join('\n')}</div></section>`;
  }).join('\n');
  const tip = `<section class="tip">
  <h2>${T('رابط قصير برقم', 'Short number links', 'Kurze Nummern-Links')}</h2>
  <p>${TL(
    `كل تطبيق له رقم. اكتب {link:رقم} في أي متصفح أو في تطبيق Downloader على Fire TV ليبدأ تحميل آخر إصدار مباشرة.`,
    `Every app has a number. Type {link:number} in any browser, or in the Downloader app on Fire TV, to download the latest version right away.`,
    `Jede App hat eine Nummer. Gib {link:Nummer} in einem Browser oder in der Downloader-App auf dem Fire TV ein, um sofort die neueste Version zu laden.`)}</p>
  <div class="links">${items.map((x) => `<div class="lrow"><span class="n">${x.app.n}</span><a class="lname" href="apps/${x.app.slug}/">${t(x.app.name)}</a>${linkBox(x.app, x.rel, { compact: true })}</div>`).join('')}</div>
</section>`;
  return layout({ title: cfg.site.title.en, body: storeBanner(store) + toolbar(items) + sections + latestHtml(items) + tip, depth: 0, head: `<script src="./assets/find.js"></script>\n` + og({
    title: `${cfg.site.title.ar} · ${cfg.site.title.en}`,
    desc: `كل تطبيقاتي بروابط قصيرة: ${HOST}/1 … · All my apps with short links`,
    image: `${SITE}/assets/logo.png`, url: `${SITE}/` }) });
}

// Privacy text: content/privacy/<slug>.md wins, else the repo's PRIVACY.md. Template hints are dropped.
export function cleanPrivacy(text) {
  return String(text || '').replace(/\r/g, '').split('\n')
    .filter((l) => !/^>\s/.test(l.trim()))
    .map((l) => l.replace(/\s*(Add every other endpoint your app uses here\.|Weitere Endpunkte hier ergänzen\.|أضف هنا أي اتصال آخر يستخدمه تطبيقك\.)/g, ''))
    .join('\n').replace(/^# .*\n/, '').trim();
}
function privacyBody(text) {
  const parts = {};
  const re = /^## (العربية|English|Deutsch)\s*$/gm;
  const keys = { 'العربية': 'ar', English: 'en', Deutsch: 'de' };
  const marks = [...text.matchAll(re)];
  if (marks.length === 3) {
    marks.forEach((m, i) => { parts[keys[m[1]]] = text.slice(m.index + m[0].length, i + 1 < marks.length ? marks[i + 1].index : undefined).trim(); });
    return LANGS.map((l) => `<div class="doc" data-t="${l}">${md(parts[l])}</div>`).join('');
  }
  return `<div class="doc" dir="auto">${md(text)}</div>`;
}
function privacyPage(app, text) {
  const up = '../../../';
  const body = `<article class="app">
  <p><a href="../">← ${t(app.name)}</a></p>
  <h1>${T('الخصوصية', 'Privacy', 'Datenschutz')}: ${t(app.name)}</h1>
  ${privacyBody(text)}
</article>`;
  return layout({ title: `Privacy · ${app.name.en}`, body, depth: 3 });
}
function screenFiles(app) {
  const dir = path.join(root, 'screens', app.slug);
  if (!fs.existsSync(dir)) return [];
  return fs.readdirSync(dir).filter((f) => /\.(png|jpe?g|webp)$/i.test(f)).sort().map((f) => `screens/${app.slug}/${f}`);
}
const bannerFile = (app) => (fs.existsSync(path.join(root, 'og', app.slug + '.jpg')) ? `og/${app.slug}.jpg` : null);
function screensHtml(app, up) {
  const files = screenFiles(app);
  if (!files.length) return '';
  return `<div class="shots">${files.map((f) => `<button class="shot" data-shot="${up}${esc(f)}"><img src="${up}${esc(f)}" alt="" loading="lazy"></button>`).join('')}</div>`;
}

function helpPage() {
  const step = (ar, en, de) => `<li>${TL(ar, en, de)}</li>`;
  const sec = (icon, h, steps, id) => `<section class="guide" id="${id}"><h2><span class="gi">${icon}</span>${h}</h2><ol>${steps.join('')}</ol></section>`;
  const body = `<article class="app">
  <h1>${T('كيف أثبّت التطبيق؟', 'How do I install an app?', 'Wie installiere ich eine App?')}</h1>
  <p class="dev">${T('خطوات بسيطة لكل جهاز. مرة واحدة فقط، وبعدها تتحدّث التطبيقات وحدها.', 'Simple steps for each device. Only once; after that the apps update themselves.', 'Einfache Schritte für jedes Gerät. Nur einmal; danach aktualisieren sich die Apps selbst.')}</p>
  <nav class="chips jump"><a class="chip" href="#firetv">🔥 Fire TV</a><a class="chip" href="#googletv">📺 Google TV / Android TV</a><a class="chip" href="#phone">📱 ${T('جوال', 'Phone', 'Handy')}</a><a class="chip" href="#samsung">🖥️ Samsung TV</a></nav>
  ${sec('🔥', 'Amazon Fire TV', [
    step('من الشاشة الرئيسية ابحث عن <b>Downloader</b> وثبّته (مجاني، أيقونة برتقالية).', 'On the home screen search for <b>Downloader</b> and install it (free, orange icon).', 'Auf dem Startbildschirm nach <b>Downloader</b> suchen und installieren (kostenlos, orange).'),
    step('الإعدادات ← My Fire TV ← خيارات المطوّر ← تثبيت التطبيقات غير المعروفة ← فعّل <b>Downloader</b>.', 'Settings → My Fire TV → Developer options → Install unknown apps → switch <b>Downloader</b> on.', 'Einstellungen → Mein Fire TV → Entwickleroptionen → Unbekannte Apps installieren → <b>Downloader</b> an.'),
    step('لا ترى «خيارات المطوّر»؟ الإعدادات ← My Fire TV ← حول، واضغط OK على اسم الجهاز 7 مرات، ثم ارجع.', 'No “Developer options”? Settings → My Fire TV → About, press OK on the device name 7 times, then go back.', 'Keine „Entwickleroptionen“? Einstellungen → Mein Fire TV → Info, 7× OK auf den Gerätenamen, dann zurück.'),
    step('افتح Downloader واكتب رقم التطبيق (مثلاً <b>9463687</b>) أو {link:1} ثم Go.', 'Open Downloader, type the app number (e.g. <b>9463687</b>) or {link:1}, then Go.', 'Downloader öffnen, App-Nummer (z. B. <b>9463687</b>) oder {link:1} eingeben, dann Go.'),
    step('عند انتهاء التحميل اضغط <b>Install</b> ثم <b>Open</b>. يمكنك حذف الملف بعدها لتوفير المساحة.', 'When the download ends press <b>Install</b>, then <b>Open</b>. You may delete the file afterwards to save space.', 'Nach dem Download <b>Installieren</b>, dann <b>Öffnen</b>. Die Datei danach löschen spart Platz.'),
  ], 'firetv')}
  ${sec('📺', 'Google TV / Android TV', [
    step('من Google Play ثبّت <b>Downloader</b> (من AFTVnews).', 'Install <b>Downloader</b> (by AFTVnews) from Google Play.', '<b>Downloader</b> (von AFTVnews) aus Google Play installieren.'),
    step('الإعدادات ← النظام ← حول ← اضغط على «إصدار نظام التشغيل Android TV» 7 مرات لتفعيل وضع المطوّر.', 'Settings → System → About → press “Android TV OS build” 7 times to become a developer.', 'Einstellungen → System → Info → 7× auf „Android TV OS-Build“ drücken.'),
    step('الإعدادات ← التطبيقات ← الأمان والقيود ← مصادر غير معروفة ← فعّل <b>Downloader</b>.', 'Settings → Apps → Security & restrictions → Unknown sources → switch <b>Downloader</b> on.', 'Einstellungen → Apps → Sicherheit & Einschränkungen → Unbekannte Quellen → <b>Downloader</b> an.'),
    step('افتح Downloader واكتب رقم التطبيق أو الرابط القصير، ثم Install.', 'Open Downloader, type the app number or short link, then Install.', 'Downloader öffnen, Nummer oder Kurzlink eingeben, dann Installieren.'),
  ], 'googletv')}
  ${sec('📱', T('جوال أو تابلت Android', 'Android phone or tablet', 'Android-Handy oder Tablet'), [
    step('افتح الرابط القصير في المتصفح، مثلاً {link:3}، أو امسح رمز QR من صفحة التطبيق.', 'Open the short link in the browser, e.g. {link:3}, or scan the QR code on the app page.', 'Kurzlink im Browser öffnen, z. B. {link:3}, oder den QR-Code der App-Seite scannen.'),
    step('عند انتهاء التحميل اضغط على الملف ← إذا سألك اختر «الإعدادات» ← فعّل «السماح من هذا المصدر» ← ارجع.', 'When the download ends tap the file → if asked tap “Settings” → allow “from this source” → go back.', 'Nach dem Download die Datei antippen → bei Nachfrage „Einstellungen“ → „Aus dieser Quelle zulassen“ → zurück.'),
    step('اضغط <b>تثبيت</b>. إذا ظهر Play Protect اختر «التثبيت على أي حال»: التطبيق موقّع لكنه ليس من Google Play.', 'Tap <b>Install</b>. If Play Protect appears choose “Install anyway”: the app is signed but not from Google Play.', '<b>Installieren</b> tippen. Bei Play Protect „Trotzdem installieren“: die App ist signiert, aber nicht aus Google Play.'),
  ], 'phone')}
  ${sec('🖥️', 'Samsung Smart TV', [
    step('تلفاز Samsung لا يثبّت الملفات من متصفحه. يلزم كمبيوتر بنظام Windows على نفس الشبكة، مرة واحدة.', 'A Samsung TV cannot install files from its browser. You need a Windows PC on the same network, once.', 'Ein Samsung-TV installiert nichts aus dem Browser. Einmalig wird ein Windows-PC im selben Netz gebraucht.'),
    step('على التلفاز: التطبيقات ← اضغط 1 2 3 4 5 ← فعّل <b>Developer mode</b> واكتب عنوان IP للكمبيوتر، ثم أعد تشغيل التلفاز.', 'On the TV: Apps → press 1 2 3 4 5 → turn <b>Developer mode</b> on and enter the PC’s IP address, then restart the TV.', 'Am TV: Apps → 1 2 3 4 5 drücken → <b>Developer mode</b> an, IP-Adresse des PCs eintragen, TV neu starten.'),
    step('على الكمبيوتر حمّل ملف التطبيق من {link:5} أو {link:6} واتبع «شرح التثبيت» في صفحة التطبيق.', 'On the PC download the app file from {link:5} or {link:6} and follow the “Install guide” on the app page.', 'Am PC die App-Datei von {link:5} oder {link:6} laden und der „Installationsanleitung“ auf der App-Seite folgen.'),
  ], 'samsung')}
  <section class="tip"><h2>${T('بعد التثبيت', 'After installing', 'Nach der Installation')}</h2><p>${T('كل التطبيقات تبحث عن الإصدار الجديد وتحدّث نفسها، فلا تحتاج تكرار هذه الخطوات.', 'Every app looks for new versions and updates itself, so you never repeat these steps.', 'Jede App sucht selbst nach neuen Versionen und aktualisiert sich, die Schritte sind also einmalig.')}</p></section>
</article>`;
  return layout({ title: 'Install guide · ' + cfg.site.title.en, body, depth: 1, head: og({ title: 'كيف أثبّت التطبيق؟ · How to install', desc: 'Fire TV · Google TV · Android · Samsung TV', image: `${SITE}/assets/logo.png`, url: `${SITE}/help/` }) });
}

// Opens this app inside the installed store app; without it the browser goes to the store app's own page.
const openInApp = (app, store) => `<a class="chip inapp" hidden data-android href="intent://app/${app.slug}#Intent;scheme=mohstore;package=${store.package};S.browser_fallback_url=${encodeURIComponent(`${SITE}/apps/${store.slug}/`)};end">${T('افتح في تطبيق المتجر', 'Open in the store app', 'In der Store-App öffnen')}</a>`;

// How to use one app: content/guides/<slug>.json. Topics are <details>, opened by their #id (links from the app or an update note).
function guidePage(app, guide) {
  const up = '../../../';
  const say = (text) => LANGS.map((l) => `<span data-t="${l}">${parts(guide, text, l).map((p) => (p.label ? `<b class="key">${esc(p.label)}</b>` : esc(p.text))).join('')}</span>`).join('');
  const on = { tv: T('التلفاز', 'TV', 'TV'), phone: T('الجوال', 'Phone', 'Handy') };
  const topic = (x, i) => `<details class="topic" id="${esc(x.id)}"${i === 0 ? ' open' : ''}>
    <summary><span class="gi">${esc(x.i)}</span>${t(x.title)}</summary>
    <ol>${x.steps.map((s) => `<li>${s.on ? `<span class="on">${on[s.on]}</span> ` : ''}${say(s)}</li>`).join('')}</ol>
    ${x.note ? `<p class="how">${say(x.note)}</p>` : ''}
  </details>`;
  const body = `<article class="app guide-page">
  <p><a href="../">${t({ ar: '→ ' + app.name.ar, en: '← ' + app.name.en, de: '← ' + app.name.de })}</a></p>
  <h1>${T('شرح الاستخدام', 'How to use', 'So geht’s')}: ${t(app.name)}</h1>
  <p class="how">${say(guide.intro)}</p>
  <div class="guide">${guide.topics.map(topic).join('')}</div>
  <p class="checked">${T('الشرح مطابق للإصدار', 'Checked with version', 'Geprüft mit Version')} <bdi dir="ltr">${esc(guide.checked)}</bdi></p>
</article>`;
  const js = `<script>(function(){function o(){var e=location.hash&&document.getElementById(location.hash.slice(1));if(e&&e.tagName==='DETAILS'){[].forEach.call(document.querySelectorAll('.topic[open]'),function(d){d.open=d===e;});e.open=true;e.scrollIntoView();}}addEventListener('hashchange',o);document.addEventListener('DOMContentLoaded',o);})();</script>`;
  return layout({ title: `How to use ${app.name.en}`, body, depth: 3, head: og({
    title: `شرح استخدام ${app.name.ar} · How to use ${app.name.en}`, desc: `${app.short.ar} · ${app.short.en}`,
    image: fs.existsSync(path.join(root, 'og', app.slug + '.jpg')) ? `${SITE}/og/${app.slug}.jpg` : `${SITE}/assets/logo.png`,
    url: `${SITE}/apps/${app.slug}/guide/` }) + js });
}

function appPage(app, rel, hist, content, privacy, store, guide) {
  const up = '../../';
  const short = `${SITE}/${app.n}`;
  const devices = app.devices.map((d) => `<span class="chip">${DEVICES[d][0]} ${T(DEVICES[d][1], DEVICES[d][2], DEVICES[d][3])}</span>`).join('');
  const install = rel
    ? `<a class="install" href="${esc(rel.url)}"${rel.tvUrl ? ` data-tv="${esc(rel.tvUrl)}" data-tv-size="${mb(rel.tvSize)}"` : ''} download>${T('تثبيت', 'Install', 'Installieren')} <small dir="ltr">${mb(rel.size)}</small></a>`
    : `<span class="install off">${T('لا يوجد إصدار بعد', 'No release yet', 'Noch keine Version')}</span>`;
  const how = app.platform === 'tizen'
    ? `<p class="how">${T(
      'تلفاز Samsung لا يثبّت الملفات من المتصفح: نزّل ملف .wgt على الكمبيوتر وثبّته على التلفاز كما في الشرح.',
      'A Samsung TV cannot install files from its browser: download the .wgt on a computer and install it on the TV as shown in the guide.',
      'Ein Samsung-TV installiert keine Dateien aus dem Browser: lade die .wgt am Computer und installiere sie wie in der Anleitung.')}
      <a href="${up}help/#samsung">${T('كيف أثبّت؟', 'How to install', 'Anleitung')}</a> ·
      ${app.guide ? `<a href="${esc(app.guide)}">${T('شرح التثبيت', 'Install guide', 'Installationsanleitung')}</a>` : ''}</p>`
    : `<p class="how">${TL(
      `على Fire TV: ثبّت تطبيق Downloader من المتجر واكتب فيه ${app.dl ? app.dl + ' أو ' : ''}{link:${app.n}}. على الجوال: افتح الرابط واسمح بالتثبيت من هذا المصدر.`,
      `On Fire TV: install the Downloader app from the store and type ${app.dl ? app.dl + ' or ' : ''}{link:${app.n}}. On a phone: open the link and allow installs from this source.`,
      `Auf dem Fire TV: Downloader-App aus dem Store installieren und ${app.dl ? app.dl + ' oder ' : ''}{link:${app.n}} eingeben. Auf dem Handy: Link öffnen und Installation aus dieser Quelle erlauben.`)}
      <a href="${up}help/">${T('خطوات التثبيت بالتفصيل', 'Step-by-step install guide', 'Schritt-für-Schritt-Anleitung')}</a></p>`;
  const info = rel
    ? `<section><h3>${T('معلومات', 'About', 'Info')}</h3><dl class="info">
      <dt>${T('الإصدار', 'Version', 'Version')}</dt><dd dir="ltr" data-f="version">${esc(rel.version)}</dd>
      <dt>${T('آخر تحديث', 'Updated', 'Aktualisiert')}</dt><dd dir="ltr" data-f="date">${day(rel.date)}</dd>
      <dt>${T('الحجم', 'Size', 'Größe')}</dt><dd dir="ltr" data-f="size">${mb(rel.size)}</dd>
      <dt>${T('التنزيلات', 'Downloads', 'Downloads')}</dt><dd dir="ltr">${count(rel.downloads)}</dd>
      ${app.minAndroid ? `<dt>${T('يتطلب', 'Requires', 'Benötigt')}</dt><dd dir="ltr">Android ${esc(app.minAndroid)}+</dd>` : ''}
      ${privacy ? `<dt>${T('الخصوصية', 'Privacy', 'Datenschutz')}</dt><dd><a href="privacy/">${T('سياسة الخصوصية', 'Privacy policy', 'Datenschutzerklärung')}</a></dd>` : ''}
      <dt>${T('الملف', 'File', 'Datei')}</dt><dd dir="ltr"><a data-f="file" href="${esc(rel.page)}">${esc(rel.file)}</a></dd>
    </dl></section>`
    : '';
  const stores = app.stores ? `<div class="stores">${Object.entries(app.stores).map(([k, u]) => `<a class="chip" href="${esc(u)}">${esc(k)}</a>`).join('')}</div>` : '';
  const body = `<article class="app" data-page ${newsData(app, rel)}>
  <div class="hero">
    ${iconHtml(app, up, true)}
    <div>
      <h1>${t(app.name)}</h1>
      <p class="dev">${esc(app.developer || cfg.site.developer)} · ${t(app.category)}</p>
      <div class="chips">${devices}${store?.rel && app.platform === 'android' && app !== store.app ? openInApp(app, store.app) : ''}</div>
    </div>
  </div>
  <div class="actions">
    ${install}
    <div class="short">
      <small>${T('الرابط القصير: اكتبه في متصفح أي شاشة', 'Short link: type it in any screen\'s browser', 'Kurzlink: in den Browser jedes Bildschirms eingeben')}</small>
      ${linkBox(app, rel)}
    </div>
    <button class="qr" data-zoom title="${esc(short)}">${qrSvg(short)}</button>
  </div>
  ${stores}
  ${guide ? `<p><a class="ib guide-link" href="guide/">📖 ${T('شرح الاستخدام', 'How to use', 'So geht’s')}</a></p>` : ''}
  ${how}
  ${screensHtml(app, up)}
  <section><h3>${T('عن التطبيق', 'About this app', 'Über diese App')}</h3><p>${t(app.desc)}</p></section>
  ${featuresHtml(content && content.features)}
  ${historyHtml(hist)}
  ${info}
</article>`;
  return layout({ title: `${app.name.en} · ${cfg.site.title.en}`, body, depth: 2, head: ogApp(app, rel, `${SITE}/apps/${app.slug}/`) });
}

function redirectPage(app, rel) {
  const target = rel ? rel.url : `${SITE}/apps/${app.slug}/`;
  // Share previews: link crawlers (WhatsApp, Telegram…) run no JavaScript, so they stay here and read the og: tags.
  // No canonical link and no bare meta refresh: some crawlers follow those to the APK and then show no preview.
  const isTV = '/AFT|\\bTV\\b|BRAVIA|Chromecast|Leanback|SHIELD|SmartTV/i.test(navigator.userAgent)';
  // Live lookup: ask GitHub for the newest matching release at click time (works even before the next rebuild).
  // Falls back to the URL baked in at build time after 2.5 s or on any error.
  const js = `var u=${JSON.stringify(target)},tvu=${JSON.stringify(rel && rel.tvUrl || '')},tv=${isTV},done=0;
if(tv&&tvu)u=tvu;
function go(x){if(!done){done=1;location.replace(x);}}
setTimeout(function(){go(u);},2500);
try{fetch('https://api.github.com/repos/${app.repo}/releases?per_page=30').then(function(r){return r.json();}).then(function(l){
var t=new RegExp(${JSON.stringify(app.tag)}),a=new RegExp(${JSON.stringify(app.asset)}),v=${JSON.stringify(app.tvAsset || '')};v=v&&new RegExp(v);
l=l.filter(function(x){return !x.draft&&!x.prerelease&&t.test(x.tag_name);}).sort(function(x,y){return Date.parse(y.published_at)-Date.parse(x.published_at);});
for(var i=0;i<l.length;i++){var as=l[i].assets||[],f=null,g=null;for(var j=0;j<as.length;j++){if(!f&&a.test(as[j].name))f=as[j];if(v&&!g&&v.test(as[j].name))g=as[j];}
if(f){go((tv&&g?g:f).browser_download_url);return;}}go(u);}).catch(function(){go(u);});}catch(e){go(u);}`;
  return `<!DOCTYPE html>
<html><head><meta charset="utf-8">
<title>${esc(app.name.en)}${rel ? ' ' + esc(rel.version) : ''}</title>
${ogApp(app, rel, `${SITE}/${app.n}`)}
<script>${js}</script>
<noscript><meta http-equiv="refresh" content="0; url=${esc(target)}"></noscript>
<meta name="viewport" content="width=device-width,initial-scale=1">
</head><body style="font-family:sans-serif;background:#0b1220;color:#e2e8f0;text-align:center;padding:3em">
<p>${esc(app.name.en)}${rel ? ' v' + esc(rel.version) : ''}</p>
<p><a style="color:#22d3ee" href="${esc(target)}">${esc(rel ? rel.file : target)}</a></p>
<p><a style="color:#94a3b8" href="${SITE}/apps/${app.slug}/">${esc(HOST)}/apps/${esc(app.slug)}</a></p>
</body></html>
`;
}


// ---------- auto-discovery ----------
// Every public, non-fork, non-archived repo of the owner whose releases carry an .apk or .wgt
// becomes an app with the next free number. Numbers are written back to apps.json so they never change.
const KINDS = [
  { platform: 'android', ext: /\.apk$/i },
  { platform: 'tizen', ext: /\.wgt$/i },
];

export function tagPattern(tag) {
  const m = /^(.*?)(\d+(?:\.\d+)*)(.*)$/.exec(tag);
  if (!m) return '^' + reEsc(tag) + '$';
  return '^' + reEsc(m[1]) + '\\d';
}
export function assetPattern(names, ext) {
  const hits = names.filter((n) => ext.test(n));
  const uni = hits.find((n) => /universal/i.test(n));
  const e = ext.source.replace(/\$$/, '');
  if (uni) return 'universal' + e + '$';
  return e + '$';
}
const reEsc = (s) => s.replace(/[.*+?^${}()|[\]\\]/g, '\\$&');
const pretty = (repo) => repo.replace(/[-_]+/g, ' ').replace(/\b([a-z])/g, (c) => c.toUpperCase());

export function discoverFrom(cfg, repos, releasesOf) {
  const added = [];
  const skip = new Set((cfg.exclude || []).map((r) => r.toLowerCase()));
  const self = new URL(cfg.site.url).hostname.toLowerCase();
  let next = Math.max(0, ...cfg.apps.map((a) => a.n)) + 1;
  for (const repo of repos) {
    const full = repo.full_name;
    if (repo.private || repo.fork || repo.archived || skip.has(full.toLowerCase()) || repo.name.toLowerCase() === self) continue;
    const rels = (releasesOf(full) || []).filter((r) => !r.draft && !r.prerelease)
      .sort((a, b) => Date.parse(b.published_at) - Date.parse(a.published_at));
    for (const k of KINDS) {
      if (cfg.apps.some((a) => a.repo.toLowerCase() === full.toLowerCase() && a.platform === k.platform)) continue;
      const rel = rels.find((r) => (r.assets || []).some((x) => k.ext.test(x.name)));
      if (!rel) continue;
      const name = pretty(repo.name) + (k.platform === 'tizen' ? ' (Samsung TV)' : '');
      let slug = repo.name.toLowerCase().replace(/[^a-z0-9]+/g, '-') + (k.platform === 'tizen' ? '-samsung' : '');
      while (cfg.apps.some((a) => a.slug === slug)) slug += '-2';
      const d = repo.description || '';
      const app = {
        n: next++,
        slug,
        repo: full,
        platform: k.platform,
        tag: tagPattern(rel.tag_name),
        asset: assetPattern(rel.assets.map((x) => x.name), k.ext),
        auto: true,
        category: { ar: 'تطبيقات', en: 'Apps', de: 'Apps' },
        devices: k.platform === 'tizen' ? ['samsung'] : ['phone', 'tv', 'firetv'],
        name: { ar: name, en: name, de: name },
        short: { ar: d || name, en: d || name, de: d || name },
        desc: { ar: d || name, en: d || name, de: d || name },
      };
      cfg.apps.push(app);
      added.push(app);
    }
  }
  return added;
}

async function listRepos(owner) {
  const headers = { Accept: 'application/vnd.github+json', 'User-Agent': 'apps-store-build' };
  if (process.env.GITHUB_TOKEN) headers.Authorization = 'Bearer ' + process.env.GITHUB_TOKEN;
  const all = [];
  for (let page = 1; page < 10; page++) {
    const r = await fetch(`https://api.github.com/users/${owner}/repos?type=owner&per_page=100&page=${page}`, { headers });
    if (!r.ok) throw new Error(`repos: HTTP ${r.status}`);
    const list = await r.json();
    all.push(...list);
    if (list.length < 100) break;
  }
  return all;
}

// Letter icon for apps that have none yet.
export function letterIcon(app) {
  let h = 0;
  for (const c of app.slug) h = (h * 31 + c.charCodeAt(0)) % 360;
  const letter = esc((app.name.en || app.slug).trim().charAt(0).toUpperCase());
  return `<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 64 64"><defs><linearGradient id="g" x1="0" y1="0" x2="1" y2="1"><stop offset="0" stop-color="hsl(${h},70%,45%)"/><stop offset="1" stop-color="hsl(${(h + 40) % 360},70%,30%)"/></linearGradient></defs><rect width="64" height="64" fill="url(#g)"/><text x="32" y="43" font-family="system-ui,sans-serif" font-size="30" font-weight="700" fill="#fff" text-anchor="middle">${letter}</text>${app.platform === 'tizen' ? '<rect x="14" y="50" width="36" height="4" rx="2" fill="#fff" opacity=".7"/>' : ''}</svg>`;
}

// Package name and minSdk, read from the published APK. Not reachable = the store app learns them when it installs.
async function packageInfo(app, rel) {
  if (process.env.OFFLINE || !rel || app.platform !== 'android') return null;
  try { return await apkInfo(rel.url, rel.size); } catch (e) { console.warn(`! ${app.slug}: package not read (${e.message})`); return null; }
}

// ---------- build ----------
async function main() {
  if (process.env.DISCOVER) {
    const owner = cfg.site.owner;
    const repos = await listRepos(owner);
    const rel = {};
    for (const r of repos) if (!r.private && !r.fork && !r.archived) rel[r.full_name] = await releases(r.full_name);
    const added = discoverFrom(cfg, repos, (full) => rel[full]);
    if (added.length) {
      fs.writeFileSync(path.join(root, 'apps.json'), JSON.stringify(cfg, null, 2) + '\n');
      for (const a of added) console.log(`+ new app ${a.n}: ${a.repo} (${a.platform})`);
    }
  }
  const nums = new Set(), slugs = new Set();
  for (const app of cfg.apps) {
    if (!Number.isInteger(app.n) || app.n < 1) throw new Error(`${app.slug}: n must be a positive integer`);
    if (nums.has(app.n)) throw new Error(`duplicate number ${app.n}`);
    if (slugs.has(app.slug)) throw new Error(`duplicate slug ${app.slug}`);
    nums.add(app.n); slugs.add(app.slug);
    if (app.icon && !fs.existsSync(path.join(root, app.icon))) throw new Error(`${app.slug}: missing ${app.icon}`);
  }

  fs.rmSync(out, { recursive: true, force: true });
  fs.mkdirSync(out, { recursive: true });
  fs.cpSync(path.join(root, 'assets'), path.join(out, 'assets'), { recursive: true });
  fs.cpSync(path.join(root, 'icons'), path.join(out, 'icons'), { recursive: true });
  if (fs.existsSync(path.join(root, 'og'))) fs.cpSync(path.join(root, 'og'), path.join(out, 'og'), { recursive: true });
  if (fs.existsSync(path.join(root, 'screens'))) fs.cpSync(path.join(root, 'screens'), path.join(out, 'screens'), { recursive: true });
  for (const app of cfg.apps) if (!app.icon) {
    app.icon = `icons/auto-${app.slug}.svg`;
    fs.writeFileSync(path.join(out, app.icon), letterIcon(app));
  }

  const links = {};
  const load = async (app) => {
    const list = await releases(app.repo);
    const rel = pick(app, list);
    if (rel) rel.first = firstRelease(app, list);
    const cfile = path.join(root, 'content', app.slug + '.json');
    const content = fs.existsSync(cfile) ? JSON.parse(fs.readFileSync(cfile, 'utf8')) : null;
    const hist = history(app, list, content && content.history ? '' : await changelog(app), content);
    const pfile = path.join(root, 'content', 'privacy', app.slug + '.md');
    const privacy = cleanPrivacy(fs.existsSync(pfile) ? fs.readFileSync(pfile, 'utf8') : await repoFile(app, app.privacy || 'PRIVACY.md'));
    const item = entry(app, { rel, list, hist, content, privacy, screens: screenFiles(app), banner: bannerFile(app), howTo: fs.existsSync(path.join(root, 'content', 'guides', app.slug + '.json')), info: await packageInfo(app, rel), site: SITE });
    return { app, rel, content, hist, privacy, item };
  };
  const publish = ({ app, rel, hist, content, privacy }) => {
    if (privacy) write(`apps/${app.slug}/privacy/index.html`, privacyPage(app, privacy));
    const gfile = path.join(root, 'content', 'guides', app.slug + '.json');
    const guide = fs.existsSync(gfile) ? JSON.parse(fs.readFileSync(gfile, 'utf8')) : null;
    if (guide) {
      const bad = checkGuide(guide);
      if (bad.length) throw new Error(`guide ${app.slug}:\n  ${bad.join('\n  ')}`);
      write(`apps/${app.slug}/guide/index.html`, guidePage(app, guide));
      write(`guides/${app.slug}.json`, JSON.stringify(guide)); // read by the help screen inside the app
    }
    write(`apps/${app.slug}/index.html`, appPage(app, rel, hist, content, privacy, store, guide));
    write(`${app.n}/index.html`, redirectPage(app, rel));
    links[app.n] = { slug: app.slug, name: app.name.en, version: rel?.version ?? null, url: rel?.url ?? null };
    console.log(`${String(app.n).padStart(3)}  ${app.slug.padEnd(22)} ${rel ? rel.version.padEnd(10) + rel.file : '(none)'}`);
  };
  const store = cfg.store ? await load(cfg.store) : null;
  const items = [];
  for (const app of cfg.apps) {
    const x = await load(app);
    if (!x.rel) console.warn(`! ${app.slug}: no release matches tag ${app.tag} + asset ${app.asset}`);
    items.push(x);
    publish(x);
  }
  if (store?.rel) publish(store); // no page and no /0 before the store app has a release
  write('index.html', indexPage(items, store));
  write('catalog.json', JSON.stringify(catalog(SITE, items.map((x) => x.item), store?.rel ? store.item : null)));
  write('help/index.html', helpPage());
  write('links.json', JSON.stringify({ updated: new Date().toISOString(), links }, null, 2) + '\n');
  write('manifest.webmanifest', JSON.stringify({
    name: cfg.site.title.ar, short_name: cfg.site.title.en, start_url: './', scope: './', display: 'standalone', lang: 'ar', dir: 'rtl',
    background_color: '#0b1220', theme_color: '#0b1220',
    icons: [192, 512].map((n) => ({ src: `assets/app-${n}.png`, sizes: `${n}x${n}`, type: 'image/png', purpose: 'any maskable' })),
  }));
  fs.cpSync(path.join(root, 'assets', 'sw.js'), path.join(out, 'sw.js')); // a service worker only controls its own folder and below
  write('404.html', layout({ title: 'Not found', depth: 0, head: `<base href="${SITE}/">`,
    body: `<section class="tip"><h2>${T('غير موجود', 'Not found', 'Nicht gefunden')}</h2><p><a href="${SITE}/">${T('العودة إلى المتجر', 'Back to the store', 'Zurück zum Store')}</a></p></section>` }));
  write('.nojekyll', '');
}

function write(rel, content) {
  const f = path.join(out, rel);
  fs.mkdirSync(path.dirname(f), { recursive: true });
  fs.writeFileSync(f, content);
}

if (process.argv[1] && path.resolve(process.argv[1]) === fileURLToPath(import.meta.url)) {
  main().catch((e) => { console.error(e); process.exit(1); });
}
