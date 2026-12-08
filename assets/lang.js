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
    try { localStorage.setItem('lang', l); } catch (e) {}
  }
  set(pick());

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
    if ((b = e.target.closest('[data-zoom]'))) { sheet('<div class="qr-big">' + b.innerHTML + '</div><p class="qr-url" dir="ltr">' + b.title.replace(/^https?:\/\//, '') + '</p><button class="ib wide" data-close>' + MSG.close[lang()] + '</button>'); }
  });
  document.addEventListener('keydown', function (e) { if (e.key === 'Escape') close(); });
})();
