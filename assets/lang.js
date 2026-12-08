(function () {
  var L = ['ar', 'en', 'de'];
  function pick() {
    try { var s = localStorage.getItem('lang'); if (L.indexOf(s) >= 0) return s; } catch (e) {}
    var n = (navigator.language || 'ar').slice(0, 2).toLowerCase();
    return L.indexOf(n) >= 0 ? n : 'en';
  }
  function set(l) {
    var h = document.documentElement;
    h.setAttribute('data-l', l); h.lang = l; h.dir = l === 'ar' ? 'rtl' : 'ltr';
    try { localStorage.setItem('lang', l); } catch (e) {}
  }
  set(pick());
  document.addEventListener('click', function (e) {
    var b = e.target.closest('[data-set]');
    if (b) { set(b.getAttribute('data-set')); return; }
    var c = e.target.closest('[data-copy]');
    if (c && navigator.clipboard) {
      navigator.clipboard.writeText(c.getAttribute('data-copy'));
      c.classList.add('done'); setTimeout(function () { c.classList.remove('done'); }, 1200);
    }
  });
})();
