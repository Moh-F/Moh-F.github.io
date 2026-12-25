// catalog.json: everything the store app (android/) needs, in one file. Read by core/Catalog.kt.
// Changing a field here needs the same change there; add fields freely, never rename or remove one (old app versions).
const HISTORY = 15;
const SDK = { '5.0': 21, '5.1': 22, '6.0': 23, '7.0': 24, '7.1': 25, '8.0': 26, '8.1': 27, 9: 28, 10: 29, 11: 30, 12: 31, 13: 33, 14: 34, 15: 35, 16: 36 };
const ABI = /armeabi-v7a|arm64-v8a|x86_64|x86/i;

const file = (a) => ({
  abi: (ABI.exec(a.name) || [null])[0],
  url: a.browser_download_url,
  size: a.size,
  sha256: /^sha256:[0-9a-f]{64}$/.test(a.digest || '') ? a.digest.slice(7) : null,
});

/** The main file first, then the smaller ones made for one processor. */
export function files(app, rel, list) {
  const r = list.find((x) => x.tag_name === rel.tag);
  const main = r.assets.find((a) => a.name === rel.file);
  const ext = main.name.slice(main.name.lastIndexOf('.'));
  return [main, ...r.assets.filter((a) => a !== main && a.name.endsWith(ext) && ABI.test(a.name))].map(file);
}

export function entry(app, { rel, list, hist, content, privacy, screens, banner, howTo, info, site }) {
  return {
    n: app.n,
    slug: app.slug,
    platform: app.platform,
    package: app.package || info?.package || null,
    minSdk: info?.minSdk || SDK[app.minAndroid] || 0,
    minAndroid: app.minAndroid || null,
    devices: app.devices,
    icon: `${site}/${app.icon}`,
    banner: banner ? `${site}/${banner}` : null,
    category: app.category,
    name: app.name,
    short: app.short,
    desc: app.desc,
    features: content?.features || [],
    screens: screens.map((s) => `${site}/${s}`),
    history: hist.slice(0, HISTORY).map((h) => ({ version: h.version || null, date: h.date || null, notes: h.notes })),
    dl: app.dl || null,
    privacy: privacy ? `${site}/apps/${app.slug}/privacy/` : null,
    guide: app.guide || null,
    howTo: howTo ? `${site}/apps/${app.slug}/guide/` : null,
    rule: { repo: app.repo, tag: app.tag, asset: app.asset, versionFromName: app.versionFrom === 'name' },
    release: rel ? { version: rel.version, date: rel.date, downloads: rel.downloads, page: rel.page, files: files(app, rel, list) } : null,
  };
}

export const catalog = (site, apps, store) => ({ v: 1, generated: new Date().toISOString(), site, store, apps });
