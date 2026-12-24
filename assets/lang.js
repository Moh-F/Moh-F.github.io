(function () {
  var L = ['ar', 'en', 'de'];
  var MSG = {
    copied: { ar: 'تم النسخ ✓', en: 'Copied ✓', de: 'Kopiert ✓' },
    share: { ar: 'مشاركة عبر', en: 'Share via', de: 'Teilen über' },
    close: { ar: 'إغلاق', en: 'Close', de: 'Schließen' },
    email: { ar: 'بريد', en: 'Email', de: 'E-Mail' }
  };
  function pick() {
    try { var s = localStorage.getItem('lang'); if (L.indexOf(s) >= 0) return s; } catch (e) {}
    var n = (navigator.language || 'ar').slice(0, 2).toLowerCase();
    return L.indexOf(n) >= 0 ? n : 'en';
  }
  function lang() { return document.documentElement.getAttribute('data-l') || 'ar'; }
  function set(l) {
    var h = document.documentElement;
    h.setAttribute('data-l', l); h.lang = l; h.dir = l === 'ar' ? 'rtl' : 'ltr';
    hints();
    try { localStorage.setItem('lang', l); } catch (e) {}
  }
  // Placeholders cannot hold three languages like the texts do.
  function hints() { [].forEach.call(document.querySelectorAll('[data-hint-ar]'), function (i) { i.placeholder = i.getAttribute('data-hint-' + lang()); }); }
  set(pick());
  document.addEventListener('DOMContentLoaded', hints);
  // "Open in the store app" works on Android only.
  document.addEventListener('DOMContentLoaded', function () {
    if (/Android/i.test(navigator.userAgent)) [].forEach.call(document.querySelectorAll('[data-android]'), function (a) { a.hidden = false; });
  });
  // Can be installed like an app, and the last visit still opens without internet.
  if ('serviceWorker' in navigator && location.protocol === 'https:') {
    var me = document.currentScript && document.currentScript.src;
    if (me) navigator.serviceWorker.register(me.replace(/assets\/lang\.js.*$/, 'sw.js')).catch(function () {});
  }

  // TVs get the smaller TV build where an app has one.
  var isTV = /AFT|\bTV\b|BRAVIA|Chromecast|Leanback|SHIELD|SmartTV/i.test(navigator.userAgent);
  window.storeIsTV = isTV; // also used by news.js
  document.addEventListener('DOMContentLoaded', function () {
    if (!isTV) return;
    [].forEach.call(document.querySelectorAll('[data-tv]'), function (a) {
      a.href = a.getAttribute('data-tv');
      var sm = a.querySelector('small'); if (sm) sm.textContent = a.getAttribute('data-tv-size');
    });
  });

  var toastEl, toastT;
  function toast(text) {
    if (!toastEl) { toastEl = document.createElement('div'); toastEl.className = 'toast'; toastEl.setAttribute('role', 'status'); document.body.appendChild(toastEl); }
    toastEl.textContent = text; toastEl.classList.add('on');
    clearTimeout(toastT); toastT = setTimeout(function () { toastEl.classList.remove('on'); }, 1600);
  }
  function copy(text, btn) {
    function ok() {
      toast(MSG.copied[lang()]);
      if (btn) { btn.classList.add('done'); setTimeout(function () { btn.classList.remove('done'); }, 1200); }
    }
    if (navigator.clipboard && window.isSecureContext) { navigator.clipboard.writeText(text).then(ok, function () { legacy(text) && ok(); }); }
    else if (legacy(text)) ok();
  }
  function legacy(text) {
    var ta = document.createElement('textarea');
    ta.value = text; ta.setAttribute('readonly', ''); ta.style.cssText = 'position:fixed;opacity:0';
    document.body.appendChild(ta); ta.select();
    var r = false; try { r = document.execCommand('copy'); } catch (e) {}
    document.body.removeChild(ta); return r;
  }
  function sheet(html) {
    close();
    var o = document.createElement('div'); o.className = 'overlay'; o.innerHTML = '<div class="sheet">' + html + '</div>';
    o.addEventListener('click', function (e) { if (e.target === o || e.target.closest('[data-close]')) close(); });
    document.body.appendChild(o);
    var f = o.querySelector('a,button'); if (f) f.focus();
  }
  function close() { var o = document.querySelector('.overlay'); if (o) o.parentNode.removeChild(o); }
  function share(btn) {
    var l = lang(), url = btn.getAttribute('data-share'), text = btn.getAttribute('data-text-' + l) || url;
    if (navigator.share) { navigator.share({ title: btn.getAttribute('data-title'), text: text }).catch(function () {}); return; }
    var e = encodeURIComponent;
    sheet('<h3>' + MSG.share[l] + '</h3><div class="targets">' +
      '<a target="_blank" rel="noopener" href="https://wa.me/?text=' + e(text) + '">WhatsApp</a>' +
      '<a target="_blank" rel="noopener" href="https://t.me/share/url?url=' + e(url) + '&text=' + e(text.replace(url, '').trim()) + '">Telegram</a>' +
      '<a href="mailto:?subject=' + e(btn.getAttribute('data-title')) + '&body=' + e(text) + '">' + MSG.email[l] + '</a>' +
      '<a href="sms:?&body=' + e(text) + '">SMS</a>' +
      '</div><button class="ib wide" data-copy="' + url + '">' + url.replace(/^https?:\/\//, '') + '</button>' +
      '<button class="ib wide" data-close>' + MSG.close[l] + '</button>');
  }

  document.addEventListener('click', function (e) {
    var b;
    if ((b = e.target.closest('[data-set]'))) { set(b.getAttribute('data-set')); return; }
    if ((b = e.target.closest('[data-copy]'))) { e.preventDefault(); copy(b.getAttribute('data-copy'), b); return; }
    if ((b = e.target.closest('[data-share]'))) { e.preventDefault(); share(b); return; }
    if ((b = e.target.closest('[data-shot]'))) { sheet('<img class="shot-big" src="' + b.getAttribute('data-shot') + '" alt=""><button class="ib wide" data-close>' + MSG.close[lang()] + '</button>'); e.preventDefault(); return; }
    if ((b = e.target.closest('[data-zoom]'))) { sheet('<div class="qr-big">' + b.innerHTML + '</div><p class="qr-url" dir="ltr">' + b.title.replace(/^https?:\/\//, '') + '</p><button class="ib wide" data-close>' + MSG.close[lang()] + '</button>'); }
  });
  // TV remotes: arrow keys move the focus to the nearest button/link in that direction.
  var DIRS = { ArrowUp: [0, -1], ArrowDown: [0, 1], ArrowLeft: [-1, 0], ArrowRight: [1, 0] };
  function focusables() {
    var root = document.querySelector('.overlay') || document;
    return [].filter.call(root.querySelectorAll('a[href],button,summary,input'), function (el) {
      var r = el.getBoundingClientRect();
      if (!(r.width > 0 && r.height > 0) || el.closest('[data-t]:not([data-t="' + lang() + '"])')) return false;
      for (var d = el.parentElement; d; d = d.parentElement) {  // skip what sits inside a closed <details>
        if (d.tagName === 'DETAILS' && !d.open && !(el.tagName === 'SUMMARY' && el.parentElement === d)) return false;
      }
      return true;
    });
  }
  function move(dx, dy) {
    var cur = document.activeElement, list = focusables();
    if (!cur || cur === document.body || list.indexOf(cur) < 0) { if (list[0]) list[0].focus(); return true; }
    var a = cur.getBoundingClientRect(), best = null, bd = 1e9;
    function gap(a1, a2, b1, b2) { return b1 > a2 ? b1 - a2 : a1 > b2 ? a1 - b2 : 0; }
    list.forEach(function (el) {
      if (el === cur) return;
      var b = el.getBoundingClientRect();
      // distance along the direction (edge to edge), must be ahead
      var px = dy > 0 ? b.top - a.bottom : dy < 0 ? a.top - b.bottom : dx > 0 ? b.left - a.right : a.left - b.right;
      if (px < -2) return;
      if (dy && b.top + b.height / 2 <= a.top + a.height / 2 && dy > 0) return;
      if (dy && b.top + b.height / 2 >= a.top + a.height / 2 && dy < 0) return;
      var off = dy ? gap(a.left, a.right, b.left, b.right) : gap(a.top, a.bottom, b.top, b.bottom);
      var d = Math.max(px, 0) + off * 3;
      if (d < bd) { bd = d; best = el; }
    });
    if (best) { best.focus(); best.scrollIntoView({ block: 'nearest', behavior: 'smooth' }); return true; }
    return false;
  }
  document.addEventListener('keydown', function (e) {
    if (e.key === 'Escape' || e.key === 'Backspace' && document.querySelector('.overlay')) { close(); return; }
    var t = e.target;
    if (t && (t.tagName === 'INPUT' || t.tagName === 'TEXTAREA') && e.key !== 'ArrowDown' && e.key !== 'ArrowUp') return;
    var d = DIRS[e.key];
    if (d && move(d[0], d[1])) e.preventDefault();
  });
})();
