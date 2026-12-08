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

export function pick(app, list) {
  const tag = new RegExp(app.tag);
  const asset = new RegExp(app.asset);
  const matching = list.filter((r) => !r.draft && !r.prerelease && tag.test(r.tag_name));
  matching.sort((a, b) => Date.parse(b.published_at) - Date.parse(a.published_at));
  for (const rel of matching) {
    const a = (rel.assets || []).find((x) => asset.test(x.name));
    if (!a) continue;
    const downloads = matching.reduce((s, r) => s + (r.assets || []).filter((x) => asset.test(x.name)).reduce((t, x) => t + (x.download_count || 0), 0), 0);
    const fromName = app.versionFrom === 'name' ? /(\d+(?:\.\d+)+)/.exec(rel.name || '') : null;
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
  const lines = text.split('\n');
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

const mb = (n) => (n / 1048576).toFixed(n < 10485760 ? 1 : 0) + ' MB';
const day = (d) => d.slice(0, 10);
const count = (n) => (n >= 1000 ? (n / 1000).toFixed(1).replace(/\.0$/, '') + 'K' : String(n)) + '+';

const DEVICES = {
  phone: ['📱', 'جوال وتابلت', 'Phone & tablet', 'Handy & Tablet'],
  tv: ['📺', 'Android TV / Google TV', 'Android TV / Google TV', 'Android TV / Google TV'],
  firetv: ['🔥', 'Fire TV', 'Fire TV', 'Fire TV'],
  samsung: ['🖥️', 'تلفاز Samsung', 'Samsung TV', 'Samsung-TV'],
};

function qrSvg(text) {
  const q = qrcode(0, 'M');
  q.addData(text);
  q.make();
  return q.createSvgTag({ cellSize: 4, margin: 2, scalable: true, alt: text });
}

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
  <table class="links">${items.map((x) => `<tr><td class="n">${x.app.n}</td><td>${t(x.app.name)}</td><td dir="ltr"><code>${esc(HOST)}/${x.app.n}</code></td></tr>`).join('')}</table>
</section>`;
  return layout({ title: cfg.site.title.en, body: sections + tip, depth: 0 });
}

function appPage(app, rel) {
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
      `على Fire TV: ثبّت تطبيق Downloader من المتجر واكتب فيه {link:${app.n}}. على الجوال: افتح الرابط واسمح بالتثبيت من هذا المصدر.`,
      `On Fire TV: install the Downloader app from the store and type {link:${app.n}}. On a phone: open the link and allow installs from this source.`,
      `Auf dem Fire TV: Downloader-App aus dem Store installieren und {link:${app.n}} eingeben. Auf dem Handy: Link öffnen und Installation aus dieser Quelle erlauben.`)}</p>`;
  const notes = rel && rel.notes.ar
    ? `<section><h3>${T('ما الجديد', "What's new", 'Neuigkeiten')}</h3>${LANGS.map((l) => `<div class="notes" data-t="${l}">${md(rel.notes[l])}</div>`).join('')}</section>`
    : '';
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
      <small>${T('الرابط القصير', 'Short link', 'Kurzlink')}</small>
      <button class="copy" data-copy="${esc(short)}" dir="ltr">${esc(HOST)}/<b>${app.n}</b></button>
    </div>
    <div class="qr" title="${esc(short)}">${qrSvg(short)}</div>
  </div>
  ${stores}
  ${how}
  <section><h3>${T('عن التطبيق', 'About this app', 'Über diese App')}</h3><p>${t(app.desc)}</p></section>
  ${notes}
  ${info}
</article>`;
  return layout({ title: `${app.name.en} · ${cfg.site.title.en}`, body, depth: 2 });
}

function redirectPage(app, rel) {
  const target = rel ? rel.url : `${SITE}/apps/${app.slug}/`;
  return `<!DOCTYPE html>
<html><head><meta charset="utf-8"><meta name="robots" content="noindex">
<title>${esc(app.name.en)}${rel ? ' ' + esc(rel.version) : ''}</title>
<meta http-equiv="refresh" content="0; url=${esc(target)}">
<link rel="canonical" href="${esc(target)}">
</head><body style="font-family:sans-serif;background:#0b1220;color:#e2e8f0;text-align:center;padding:3em">
<p>${esc(app.name.en)}${rel ? ' v' + esc(rel.version) : ''}</p>
<p><a style="color:#22d3ee" href="${esc(target)}">${esc(rel ? rel.file : target)}</a></p>
<p><a style="color:#94a3b8" href="${SITE}/apps/${app.slug}/">${esc(HOST)}</a></p>
<script>location.replace(${JSON.stringify(target)})</script>
</body></html>
`;
}

// ---------- build ----------
async function main() {
  const nums = new Set(), slugs = new Set();
  for (const app of cfg.apps) {
    if (!Number.isInteger(app.n) || app.n < 1) throw new Error(`${app.slug}: n must be a positive integer`);
    if (nums.has(app.n)) throw new Error(`duplicate number ${app.n}`);
    if (slugs.has(app.slug)) throw new Error(`duplicate slug ${app.slug}`);
    nums.add(app.n); slugs.add(app.slug);
    if (!fs.existsSync(path.join(root, app.icon))) throw new Error(`${app.slug}: missing ${app.icon}`);
  }

  fs.rmSync(out, { recursive: true, force: true });
  fs.mkdirSync(out, { recursive: true });
  fs.cpSync(path.join(root, 'assets'), path.join(out, 'assets'), { recursive: true });
  fs.cpSync(path.join(root, 'icons'), path.join(out, 'icons'), { recursive: true });

  const items = [];
  const links = {};
  for (const app of cfg.apps) {
    const rel = pick(app, await releases(app.repo));
    if (!rel) console.warn(`! ${app.slug}: no release matches tag ${app.tag} + asset ${app.asset}`);
    items.push({ app, rel });
    write(`apps/${app.slug}/index.html`, appPage(app, rel));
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
