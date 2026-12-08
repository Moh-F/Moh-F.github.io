#!/usr/bin/env node
// Builds the static store into _site/ from apps.json + the latest GitHub release of each app.
//   node scripts/build.mjs            (uses GITHUB_TOKEN if set; works without it at 60 API calls/hour)
//   OFFLINE=1 node scripts/build.mjs  (uses scripts/fixture.json instead of the API, for tests)
import fs from 'node:fs';
import path from 'node:path';
import { createRequire } from 'node:module';
import { fileURLToPath } from 'node:url';

const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..');
const out = path.join(root, '_site');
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

async function changelog(app) {
  const file = app.changelog || 'CHANGELOG.md';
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
    return {
      version,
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
const TL = (ar, en, de) => LANGS.map((l, i) => `<span data-t="${l}">${esc([ar, en, de][i]).replace(/\{link:([^}]*)\}/g, (_, n) => `<bdi dir="ltr"><code>${esc(HOST)}/${n}</code></bdi>`)}</span>`).join('');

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
    image ? `<meta property="og:image" content="${esc(image)}"><meta name="twitter:card" content="summary">` : '',
    url ? `<meta property="og:url" content="${esc(url)}">` : '',
  ].join('\n');
}
const ogApp = (app, rel, url) => og({
  title: `${app.name.ar === app.name.en ? app.name.en : app.name.ar + ' · ' + app.name.en}${rel ? ' ' + rel.version : ''}`,
  desc: `${app.short.ar} · ${app.short.en}`,
  image: app.icon && !app.icon.endsWith('.svg') ? `${SITE}/${app.icon}` : `${SITE}/assets/logo.png`,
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
${head}
<script src="${up}assets/lang.js"></script>
</head>
<body>
<header class="top">
  <a class="brand" href="${up}"><img src="${up}assets/logo.svg" alt="">${t(cfg.site.title)}</a>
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

function card(app, rel, up) {
  return `<a class="card" href="${up}apps/${app.slug}/">
  <img class="icon" src="${up}${app.icon}" alt="" loading="lazy">
  <div class="meta">
    <b>${t(app.name)}</b>
    <small>${t(app.short)}</small>
    <small class="sub">${t(app.category)}${rel ? ` · v${esc(rel.version)}` : ''}</small>
  </div>
  <span class="num" title="${esc(HOST)}/${app.n}">${app.n}</span>
</a>`;
}

function indexPage(items) {
  const groups = [
    ['android', T('تطبيقات Android و Fire TV', 'Android & Fire TV apps', 'Android- & Fire-TV-Apps')],
    ['tizen', T('تطبيقات تلفاز Samsung', 'Samsung TV apps', 'Samsung-TV-Apps')],
  ];
  const sections = groups.map(([p, h]) => {
    const list = items.filter((x) => x.app.platform === p);
    if (!list.length) return '';
    return `<section><h2>${h}</h2><div class="grid">${list.map((x) => card(x.app, x.rel, './')).join('\n')}</div></section>`;
  }).join('\n');
  const tip = `<section class="tip">
  <h2>${T('رابط قصير برقم', 'Short number links', 'Kurze Nummern-Links')}</h2>
  <p>${TL(
    `كل تطبيق له رقم. اكتب {link:رقم} في أي متصفح أو في تطبيق Downloader على Fire TV ليبدأ تحميل آخر إصدار مباشرة.`,
    `Every app has a number. Type {link:number} in any browser, or in the Downloader app on Fire TV, to download the latest version right away.`,
    `Jede App hat eine Nummer. Gib {link:Nummer} in einem Browser oder in der Downloader-App auf dem Fire TV ein, um sofort die neueste Version zu laden.`)}</p>
  <div class="links">${items.map((x) => `<div class="lrow"><span class="n">${x.app.n}</span><a class="lname" href="apps/${x.app.slug}/">${t(x.app.name)}</a>${linkBox(x.app, x.rel, { compact: true })}</div>`).join('')}</div>
</section>`;
  return layout({ title: cfg.site.title.en, body: sections + tip, depth: 0, head: og({
    title: `${cfg.site.title.ar} · ${cfg.site.title.en}`,
    desc: `كل تطبيقاتي بروابط قصيرة: ${HOST}/1 … · All my apps with short links`,
    image: `${SITE}/assets/logo.png`, url: `${SITE}/` }) });
}

function appPage(app, rel, hist, content) {
  const up = '../../';
  const short = `${SITE}/${app.n}`;
  const devices = app.devices.map((d) => `<span class="chip">${DEVICES[d][0]} ${T(DEVICES[d][1], DEVICES[d][2], DEVICES[d][3])}</span>`).join('');
  const install = rel
    ? `<a class="install" href="${esc(rel.url)}" download>${T('تثبيت', 'Install', 'Installieren')} <small dir="ltr">${mb(rel.size)}</small></a>`
    : `<span class="install off">${T('لا يوجد إصدار بعد', 'No release yet', 'Noch keine Version')}</span>`;
  const how = app.platform === 'tizen'
    ? `<p class="how">${T(
      'تلفاز Samsung لا يثبّت الملفات من المتصفح: نزّل ملف .wgt على الكمبيوتر وثبّته على التلفاز كما في الشرح.',
      'A Samsung TV cannot install files from its browser: download the .wgt on a computer and install it on the TV as shown in the guide.',
      'Ein Samsung-TV installiert keine Dateien aus dem Browser: lade die .wgt am Computer und installiere sie wie in der Anleitung.')}
      ${app.guide ? `<a href="${esc(app.guide)}">${T('شرح التثبيت', 'Install guide', 'Installationsanleitung')}</a>` : ''}</p>`
    : `<p class="how">${TL(
      `على Fire TV: ثبّت تطبيق Downloader من المتجر واكتب فيه ${app.dl ? app.dl + ' أو ' : ''}{link:${app.n}}. على الجوال: افتح الرابط واسمح بالتثبيت من هذا المصدر.`,
      `On Fire TV: install the Downloader app from the store and type ${app.dl ? app.dl + ' or ' : ''}{link:${app.n}}. On a phone: open the link and allow installs from this source.`,
      `Auf dem Fire TV: Downloader-App aus dem Store installieren und ${app.dl ? app.dl + ' oder ' : ''}{link:${app.n}} eingeben. Auf dem Handy: Link öffnen und Installation aus dieser Quelle erlauben.`)}</p>`;
  const info = rel
    ? `<section><h3>${T('معلومات', 'About', 'Info')}</h3><dl class="info">
      <dt>${T('الإصدار', 'Version', 'Version')}</dt><dd dir="ltr">${esc(rel.version)}</dd>
      <dt>${T('آخر تحديث', 'Updated', 'Aktualisiert')}</dt><dd dir="ltr">${day(rel.date)}</dd>
      <dt>${T('الحجم', 'Size', 'Größe')}</dt><dd dir="ltr">${mb(rel.size)}</dd>
      <dt>${T('التنزيلات', 'Downloads', 'Downloads')}</dt><dd dir="ltr">${count(rel.downloads)}</dd>
      ${app.minAndroid ? `<dt>${T('يتطلب', 'Requires', 'Benötigt')}</dt><dd dir="ltr">Android ${esc(app.minAndroid)}+</dd>` : ''}
      <dt>${T('الملف', 'File', 'Datei')}</dt><dd dir="ltr"><a href="${esc(rel.page)}">${esc(rel.file)}</a></dd>
    </dl></section>`
    : '';
  const stores = app.stores ? `<div class="stores">${Object.entries(app.stores).map(([k, u]) => `<a class="chip" href="${esc(u)}">${esc(k)}</a>`).join('')}</div>` : '';
  const body = `<article class="app">
  <div class="hero">
    <img class="icon big" src="${up}${app.icon}" alt="">
    <div>
      <h1>${t(app.name)}</h1>
      <p class="dev">${esc(cfg.site.developer)} · ${t(app.category)}</p>
      <div class="chips">${devices}</div>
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
  ${how}
  <section><h3>${T('عن التطبيق', 'About this app', 'Über diese App')}</h3><p>${t(app.desc)}</p></section>
  ${featuresHtml(content && content.features)}
  ${historyHtml(hist)}
  ${info}
</article>`;
  return layout({ title: `${app.name.en} · ${cfg.site.title.en}`, body, depth: 2, head: ogApp(app, rel, `${SITE}/apps/${app.slug}/`) });
}

function redirectPage(app, rel) {
  const target = rel ? rel.url : `${SITE}/apps/${app.slug}/`;
  return `<!DOCTYPE html>
<html><head><meta charset="utf-8"><meta name="robots" content="noindex">
<title>${esc(app.name.en)}${rel ? ' ' + esc(rel.version) : ''}</title>
<meta http-equiv="refresh" content="0; url=${esc(target)}">
<link rel="canonical" href="${esc(target)}">
${ogApp(app, rel, `${SITE}/${app.n}`)}
</head><body style="font-family:sans-serif;background:#0b1220;color:#e2e8f0;text-align:center;padding:3em">
<p>${esc(app.name.en)}${rel ? ' v' + esc(rel.version) : ''}</p>
<p><a style="color:#22d3ee" href="${esc(target)}">${esc(rel ? rel.file : target)}</a></p>
<p><a style="color:#94a3b8" href="${SITE}/apps/${app.slug}/">${esc(HOST)}</a></p>
<script>location.replace(${JSON.stringify(target)})</script>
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
  for (const app of cfg.apps) if (!app.icon) {
    app.icon = `icons/auto-${app.slug}.svg`;
    fs.writeFileSync(path.join(out, app.icon), letterIcon(app));
  }

  const items = [];
  const links = {};
  for (const app of cfg.apps) {
    const list = await releases(app.repo);
    const rel = pick(app, list);
    const cfile = path.join(root, 'content', app.slug + '.json');
    const content = fs.existsSync(cfile) ? JSON.parse(fs.readFileSync(cfile, 'utf8')) : null;
    const hist = history(app, list, content && content.history ? '' : await changelog(app), content);
    if (!rel) console.warn(`! ${app.slug}: no release matches tag ${app.tag} + asset ${app.asset}`);
    items.push({ app, rel });
    write(`apps/${app.slug}/index.html`, appPage(app, rel, hist, content));
    write(`${app.n}/index.html`, redirectPage(app, rel));
    links[app.n] = { slug: app.slug, name: app.name.en, version: rel?.version ?? null, url: rel?.url ?? null };
    console.log(`${String(app.n).padStart(3)}  ${app.slug.padEnd(22)} ${rel ? rel.version.padEnd(10) + rel.file : '(none)'}`);
  }
  write('index.html', indexPage(items));
  write('links.json', JSON.stringify({ updated: new Date().toISOString(), links }, null, 2) + '\n');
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
