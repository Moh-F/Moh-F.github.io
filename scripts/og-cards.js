// Draws og/<slug>.png (1200x630 share cards) for every app in apps.json. Needs Playwright + Chromium.
// Run: node scripts/og-cards.js   (then commit og/)
const fs = require('fs'), path = require('path');
const { chromium } = require('playwright');
const root = path.join(__dirname, '..');
const cfg = JSON.parse(fs.readFileSync(path.join(root, 'apps.json'), 'utf8'));
const host = cfg.site.url.replace(/^https?:\/\//, '');
const esc = (s) => String(s).replace(/[&<>"]/g, (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;' }[c]));
(async () => {
  fs.mkdirSync(path.join(root, 'og'), { recursive: true });
  const b = await chromium.launch();
  const p = await b.newPage({ viewport: { width: 1200, height: 630 } });
  for (const a of cfg.apps) {
    if (!a.icon) continue;
    const icon = 'data:image/' + (a.icon.endsWith('.svg') ? 'svg+xml' : 'png') + ';base64,' + fs.readFileSync(path.join(root, a.icon)).toString('base64');
    const dl = a.dl && a.platform !== 'tizen' ? `<div class="dl">Downloader: <b>${esc(a.dl)}</b></div>` : '';
    await p.setContent(`<html dir="rtl"><body style="margin:0"><div class="c">
      <img src="${icon}">
      <div class="t"><h1>${esc(a.name.ar)}</h1>${a.name.ar !== a.name.en ? `<h2 dir="ltr">${esc(a.name.en)}</h2>` : ''}<p>${esc(a.short.ar)}</p>
      <div class="link" dir="ltr">${esc(host)}/<b>${a.n}</b></div>${dl}</div></div>
      <style>
      body{font-family:"Noto Sans Arabic","Noto Sans",system-ui,sans-serif}
      .c{width:1200px;height:630px;box-sizing:border-box;padding:70px 80px;display:flex;gap:64px;align-items:center;
         background:radial-gradient(circle at 85% 20%,#163a4f,#0b1220 65%);color:#e8eef8}
      img{width:300px;height:300px;border-radius:66px;box-shadow:0 20px 60px #0008;flex:none}
      h1{font-size:68px;margin:0;line-height:1.1}h2{font-size:34px;margin:8px 0 0;color:#9fb0c8;font-weight:500;text-align:right}
      p{font-size:34px;color:#c7d2e2;margin:22px 0 30px;line-height:1.35}
      .link{display:inline-block;border:3px solid #22d3ee;border-radius:22px;padding:10px 30px;font-size:46px;font-weight:700}
      .link b{color:#22d3ee}.dl{margin-top:18px;font-size:30px;color:#34d399}.dl b{letter-spacing:3px}
      </style></body></html>`);
    await p.waitForTimeout(150);
    await p.screenshot({ path: path.join(root, 'og', a.slug + '.jpg'), type: 'jpeg', quality: 85 });
    console.log('og/' + a.slug + '.png');
  }
  await b.close();
})();
