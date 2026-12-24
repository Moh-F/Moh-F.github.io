// First page: search and device filter. ?q= and ?device= can be linked to.
(function () {
  function fold(s) { // same rule as Text.fold in the store app
    return s.toLowerCase().trim().replace(/[\u064B-\u0652\u0640]/g, '').replace(/[أإآ]/g, 'ا').replace(/ة/g, 'ه').replace(/ى/g, 'ي');
  }
  document.addEventListener('DOMContentLoaded', function () {
    var q = document.getElementById('q'), dev = '', none = document.getElementById('none');
    var cards = [].slice.call(document.querySelectorAll('[data-find]')), picks = [].slice.call(document.querySelectorAll('[data-dev-pick]'));
    function each(sel, fn) { [].forEach.call(document.querySelectorAll(sel), fn); }
    function run() {
      var text = fold(q.value), hits = 0;
      cards.forEach(function (c) {
        var ok = (!dev || c.getAttribute('data-dev').split(' ').indexOf(dev) >= 0) &&
          (!text || (/^\d+$/.test(text) ? c.querySelector('.num').textContent === text : fold(c.getAttribute('data-find')).indexOf(text) >= 0));
        c.hidden = !ok; if (ok) hits++;
      });
      each('[data-group]', function (g) { g.hidden = !g.querySelector('[data-find]:not([hidden])'); });
      each('[data-browse]', function (g) { g.hidden = !!(text || dev); });
      picks.forEach(function (b) { b.classList.toggle('on', b.getAttribute('data-dev-pick') === dev); b.setAttribute('aria-pressed', b.getAttribute('data-dev-pick') === dev); });
      none.hidden = hits > 0;
    }
    q.addEventListener('input', run);
    q.addEventListener('keydown', function (e) { // Enter opens the only result
      var open = cards.filter(function (c) { return !c.hidden; });
      if (e.key === 'Enter' && q.value && open.length === 1) location.href = open[0].href;
    });
    picks.forEach(function (b) { b.addEventListener('click', function () { dev = b.getAttribute('data-dev-pick'); run(); }); });
    var m = /[?&]q=([^&]*)/.exec(location.search), d = /[?&]device=([a-z]+)/.exec(location.search);
    if (m) q.value = decodeURIComponent(m[1].replace(/\+/g, ' '));
    if (d && picks.some(function (b) { return b.getAttribute('data-dev-pick') === d[1]; })) dev = d[1];
    run();
  });
})();
