// "New" / "Update" badges on the app icons.
// Build-time release data sits in data-* attributes; the newest release is then read live from the GitHub API,
// because the scheduled rebuild can be hours late. A badge disappears once the visitor opens the app's page
// (per version, kept in localStorage) or when the release is older than FRESH days.
(function (root) {
  var DAY = 864e5, FRESH = 7, NEWAPP = 14, TTL = 15 * 6e4;

  // '' | 'new' (the app itself is new) | 'update'
  function badge(r, seen, now) {
    var d = Date.parse(r.d);
    if (!r.v || isNaN(d) || seen === r.v || now - d > (r.first && now - Date.parse(r.first) <= NEWAPP * DAY ? NEWAPP : FRESH) * DAY) return '';
    return r.first && now - Date.parse(r.first) <= NEWAPP * DAY ? 'new' : 'update';
  }

  // Same choice as pick() in scripts/build.mjs, on a live release list.
  function newest(app, list) {
    var tag = new RegExp(app.tag), asset = new RegExp(app.asset), tv = app.tvAsset ? new RegExp(app.tvAsset) : null;
    list = list.filter(function (x) { return !x.draft && !x.prerelease && tag.test(x.tag_name); })
      .sort(function (a, b) { return Date.parse(b.published_at) - Date.parse(a.published_at); });
    for (var i = 0; i < list.length; i++) {
      var x = list[i], f = null, g = null;
      (x.assets || []).forEach(function (a) { if (!f && asset.test(a.name)) f = a; if (tv && !g && tv.test(a.name)) g = a; });
      if (!f) continue;
      var m = app.versionFrom === 'name' || !/\d/.test(x.tag_name) ? /(\d+(?:\.\d+)+)/.exec(x.name || '') : null;
      return {
        v: m ? m[1] : x.tag_name.replace(/^[a-z-]*v/i, ''), d: x.published_at,
        url: f.browser_download_url, size: f.size, file: f.name, page: x.html_url,
        tv: g && g.browser_download_url, tvSize: g && g.size
      };
    }
    return null;
  }

  function ago(iso, lang, now) {
    if (typeof Intl === 'undefined' || !Intl.RelativeTimeFormat) return '';
    var min = Math.max(1, Math.round((now - Date.parse(iso)) / 6e4));
    var f = new Intl.RelativeTimeFormat(lang === 'ar' ? 'ar-u-nu-latn' : lang, { numeric: 'always' });
    return min < 60 ? f.format(-min, 'minute') : min < 1440 ? f.format(-Math.floor(min / 60), 'hour') : f.format(-Math.floor(min / 1440), 'day');
  }

  root.StoreNews = { badge: badge, newest: newest, ago: ago };
  if (typeof document === 'undefined') return;

  function load(key) { try { return JSON.parse(localStorage.getItem(key)) || {}; } catch (e) { return {}; } }
  function save(key, val) { try { localStorage.setItem(key, JSON.stringify(val)); } catch (e) {} }
  function mb(n) { return (n / 1048576).toFixed(n < 10485760 ? 1 : 0) + ' MB'; }
  function each(sel, el, fn) { [].forEach.call(el.querySelectorAll(sel), fn); }
  var shown = {}; // app page: keep the badge for this visit although the version is marked as seen

  function render(el) {
    var app = JSON.parse(el.getAttribute('data-app')), live = load('live')[app.slug], r = app, now = Date.now();
    if (live && Date.parse(live.d) > Date.parse(app.d || 0)) {
      r = live; r.first = app.first;
      each('[data-f=version]', el, function (x) { x.textContent = r.v; });
      each('[data-f=date]', el, function (x) { x.textContent = r.d.slice(0, 10); });
      each('[data-f=size]', el, function (x) { x.textContent = mb(r.size); });
      each('[data-f=file]', el, function (x) { x.textContent = r.file; x.href = r.page; });
      each('a.install', el, function (x) {
        var tv = root.storeIsTV && r.tv;
        x.href = tv ? r.tv : r.url;
        var s = x.querySelector('small'); if (s) s.textContent = mb(tv ? r.tvSize : r.size);
      });
    }
    var seen = load('seen'), page = el.hasAttribute('data-page');
    var kind = badge(r, page && shown[app.slug] === r.v ? null : seen[app.slug], now);
    if (page && r.v && seen[app.slug] !== r.v) { shown[app.slug] = r.v; seen[app.slug] = r.v; save('seen', seen); }
    each('[data-badge]', el, function (x) { x.hidden = x.getAttribute('data-badge') !== kind; });
    each('.ago', el, function (x) {
      x.hidden = !kind;
      if (kind) each('[data-t]', x, function (s) { s.textContent = ago(r.d, s.getAttribute('data-t'), now); });
    });
  }
  function renderAll() { each('[data-app]', document, render); }

  function refresh() {
    if (!root.fetch) return;
    var repos = {}, live = load('live'), now = Date.now();
    each('[data-app]', document, function (el) {
      var app = JSON.parse(el.getAttribute('data-app')), c = live[app.slug];
      if (!c || !(now - c.at < TTL)) (repos[app.repo] = repos[app.repo] || []).push(app);
    });
    Object.keys(repos).forEach(function (repo) {
      fetch('https://api.github.com/repos/' + repo + '/releases?per_page=30').then(function (r) {
        if (!r.ok) throw new Error(r.status);
        return r.json();
      }).then(function (list) {
        var all = load('live');
        repos[repo].forEach(function (app) { var n = newest(app, list) || {}; n.at = Date.now(); all[app.slug] = n; });
        save('live', all);
        renderAll();
      }).catch(function () {}); // offline or rate limited: the build-time data stays
    });
  }

  document.addEventListener('DOMContentLoaded', function () { renderAll(); refresh(); });
  window.addEventListener('pageshow', function (e) { if (e.persisted) { renderAll(); refresh(); } }); // back button
})(typeof window === 'undefined' ? globalThis : window);
