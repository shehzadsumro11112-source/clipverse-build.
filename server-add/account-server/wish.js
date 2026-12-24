// ClipVerse wish videos: https://v.clipverse.click/w  and  /w/<design>
//  - The link that goes with every wish video. Phones with ClipVerse open it in the app (with that design); without the app
//    the page shows the design and leads to Google Play.
//  - Counts how many videos were made and sent, how many people opened the link and how many went on to Google Play.
//    Only numbers per day and design: no names, no addresses, no accounts. Page with the numbers: /w/stats
//  - The videos themselves are made on the phone; nothing of them comes to this server.
import fs from 'node:fs';
import path from 'node:path';

const PKG = 'com.clipverse.app';
const PLAY = `https://play.google.com/store/apps/details?id=${PKG}`;

export const DESIGNS = [
  ['midnight', 'Midnight', 'New Year'], ['gold', 'Gold Party', 'New Year'], ['neon', 'Neon', 'New Year'], ['lanterns', 'Lanterns', 'New Year'],
  ['pop', 'Party Pop', 'New Year'], ['memories', 'Memories', 'New Year'], ['balloons', 'Balloons', 'Birthday'], ['rosegold', 'Rose Gold', 'Birthday'],
  ['crescent', 'Crescent', 'Eid'], ['sunrise', 'Sunrise', 'Jumma'], ['petals', 'Rose Petals', 'Wedding'],
  ['henna', 'Henna Night', 'Mehndi'], ['twohearts', 'Two Hearts', 'Anniversary'], ['littlestar', 'Little Star', 'Baby Shower'], ['formom', 'For Mom', "Mother's Day"],
].map(([id, name, occasion]) => ({ id, name, occasion }));
const byId = new Map(DESIGNS.map(d => [d.id, d]));
const TITLE = { 'New Year': 'Happy New Year', Birthday: 'Happy Birthday', Eid: 'Eid Mubarak', Jumma: 'Jumma Mubarak', Wedding: 'Wedding wishes',
  Mehndi: 'Mehndi Mubarak', Anniversary: 'Happy Anniversary', 'Baby Shower': 'Baby shower', "Mother's Day": "Mother's Day" };
const WHO = { Wedding: "the couple's names", Anniversary: "the couple's names", Mehndi: "the bride's name", 'Baby Shower': 'her name', "Mother's Day": "your mom's name" };
const EVENTS = ['made', 'whatsapp', 'share', 'post', 'opened', 'play'];

/** Google Play with a note where the person came from: Play Console > Statistics shows installs from "wish". */
export const playLink = id => `${PLAY}&referrer=${encodeURIComponent(`utm_source=wish&utm_medium=video&utm_campaign=${id || 'all'}`)}`;

function page({ d, base }) {
  const id = d?.id || '';
  const url = `${base}/w${id ? `/${id}` : ''}`;
  const image = `${base}/w/img/${id || 'all'}-card.jpg`;
  const who = WHO[d?.occasion] || "your friend's name";
  const title = d ? `${TITLE[d.occasion]} video with ${who}` : "Wish videos with your friend's name";
  const desc = 'Write the name, send the video on WhatsApp. Free, ready in seconds.';
  const go = `${base}/w/go${id ? `?d=${id}` : ''}`;
  const intent = `intent://${url.replace(/^https:\/\//, '')}#Intent;scheme=https;package=${PKG};S.browser_fallback_url=${encodeURIComponent(go)};end`;
  const others = DESIGNS.filter(x => x.id !== id);
  return `<!doctype html><html lang="en"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<title>${title} · ClipVerse</title><meta name="description" content="${desc}">
<meta property="og:site_name" content="ClipVerse"><meta property="og:type" content="website"><meta property="og:title" content="${title}"><meta property="og:description" content="${desc}">
<meta property="og:url" content="${url}"><meta property="og:image" content="${image}"><meta property="og:image:secure_url" content="${image}"><meta property="og:image:type" content="image/jpeg"><meta property="og:image:width" content="1200"><meta property="og:image:height" content="630">
<meta name="twitter:card" content="summary_large_image"><meta name="twitter:title" content="${title}"><meta name="twitter:image" content="${image}">
<meta property="al:android:package" content="${PKG}"><meta property="al:android:url" content="${url}"><meta property="al:android:app_name" content="ClipVerse">
<link rel="icon" href="/w/img/icon.jpg">
<style>
*{box-sizing:border-box}body{margin:0;background:radial-gradient(120% 60% at 50% 0,#3a1266 0,#12071f 60%,#0b0614 100%) no-repeat #0b0614;color:#fff;font-family:system-ui,-apple-system,Segoe UI,Roboto,sans-serif}
.c{max-width:460px;margin:0 auto;padding:18px 20px 40px;text-align:center}
.logo{display:flex;align-items:center;justify-content:center;gap:8px;font-weight:800;font-size:18px;margin-bottom:14px}.logo img{width:30px;height:30px;border-radius:8px}
h1{font-size:25px;line-height:1.22;margin:0 0 6px;text-wrap:balance}p{color:#cabfe0;margin:0 0 16px;font-size:15px}
.pic{width:min(64vw,270px);aspect-ratio:9/16;object-fit:cover;border-radius:22px;display:block;margin:0 auto 18px;box-shadow:0 18px 50px #0009;border:2px solid #ffffff26}
a.b{display:block;padding:17px;border-radius:30px;text-decoration:none;font-weight:800;font-size:17px;color:#fff;background:linear-gradient(90deg,#d13fc8,#8b3df0);box-shadow:0 8px 26px #8b3df055}
.n{color:#a597c2;font-size:13px;margin:10px 0 0}
h2{font-size:17px;margin:32px 0 12px;text-align:left}
.g{display:grid;grid-template-columns:repeat(3,1fr);gap:10px}.g a{color:#fff;text-decoration:none;font-size:12px;font-weight:600}.g img{width:100%;aspect-ratio:9/16;object-fit:cover;border-radius:12px;display:block;margin-bottom:5px;background:#241a38}
</style></head><body><div class="c">
<div class="logo"><img src="/w/img/icon.jpg" alt="">ClipVerse</div>
<h1>${title}</h1><p>${desc}</p>
<img class="pic" src="/w/img/${id || 'gold'}.jpg" alt="${d ? d.name : 'Wish video'}">
<a class="b" data-go href="${go}">Make mine free</a>
<div class="n" id="n">Opens in the ClipVerse app</div>
<h2>More designs</h2><div class="g">${others.map(x => `<a href="/w/${x.id}"><img loading="lazy" src="/w/img/${x.id}.jpg" alt="">${x.occasion}</a>`).join('')}</div>
</div><script>
(function(){var ua=navigator.userAgent;if(/android/i.test(ua)){document.querySelector('[data-go]').href=${JSON.stringify(intent)};}
else{document.getElementById('n').textContent='ClipVerse is an app for Android phones';}})();
</script></body></html>`;
}

export function createWish({ dir, img, env = process.env, now = () => new Date() }) {
  const file = path.join(dir, 'wish-counts.json');
  const base = () => String(env.SHARE_BASE || 'https://v.clipverse.click').replace(/\/$/, '');
  let data = { total: {}, days: {} };
  try { const j = JSON.parse(fs.readFileSync(file, 'utf8')); if (j?.total && j?.days) data = j; } catch { /* first start */ }
  let timer = null;
  const save = () => {
    timer = null;
    const tmp = `${file}.tmp`;
    try { fs.mkdirSync(dir, { recursive: true }); fs.writeFileSync(tmp, JSON.stringify(data)); fs.renameSync(tmp, file); } catch (e) { console.error('[wish] save', e.message); }
  };
  const count = (event, id) => {
    if (!EVENTS.includes(event)) return false;
    const key = byId.has(id) ? id : 'all';
    const t = (data.total[event] ||= {}); t[key] = (t[key] || 0) + 1;
    const day = now().toISOString().slice(0, 10);
    const d = (data.days[day] ||= {}); d[event] = (d[event] || 0) + 1;
    const old = Object.keys(data.days).sort(); for (const x of old.slice(0, Math.max(0, old.length - 120))) delete data.days[x];
    if (!timer) { timer = setTimeout(save, 4000); timer.unref?.(); }
    return true;
  };
  const sum = e => Object.values(data.total[e] || {}).reduce((a, b) => a + b, 0);
  // previews by WhatsApp & co. and search engines are not people
  const bot = ua => /bot|crawl|spider|whatsapp|facebookexternalhit|facebot|telegram|twitter|slack|preview|curl|wget|python|node|okhttp|headless/i.test(ua || 'bot');

  function mount(app, limit = (req, res, next) => next()) {
    app.get('/w/img/:name', (req, res) => {
      const m = /^([a-z]{2,20})(-card)?\.jpg$/.exec(req.params.name);
      const f = m && (byId.has(m[1]) || m[0] === 'all-card.jpg' || m[0] === 'icon.jpg') ? path.join(img, m[0]) : null;
      if (!f || !fs.existsSync(f)) return res.status(404).end();
      res.set('Cache-Control', 'public, max-age=604800').type('image/jpeg').sendFile(f);
    });
    app.get('/w/go', limit, (req, res) => {
      const id = byId.has(req.query.d) ? req.query.d : '';
      if (!bot(req.get('user-agent'))) count('play', id);
      res.set('Cache-Control', 'no-store').redirect(302, playLink(id));
    });
    app.post('/w/count', limit, (req, res) => {
      const e = String(req.query.e || '');
      // these two are counted by the pages themselves
      const ok = !['opened', 'play'].includes(e) && count(e, String(req.query.d || ''));
      res.set('Cache-Control', 'no-store').status(ok ? 204 : 400).end();
    });
    app.get('/w/stats', limit, (req, res) => {
      const days = Object.keys(data.days).sort().reverse().slice(0, 30);
      const cols = [['made', 'Videos made'], ['whatsapp', 'Sent on WhatsApp'], ['share', 'Shared'], ['post', 'Posted'], ['opened', 'Link opened'], ['play', 'To Google Play']];
      const best = Object.entries(data.total.made || {}).sort((a, b) => b[1] - a[1]).slice(0, 5);
      res.set('Cache-Control', 'no-store').set('X-Robots-Tag', 'noindex').type('html').send(`<!doctype html><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"><meta name="robots" content="noindex"><title>Wish videos: numbers</title>
<style>body{background:#0b0614;color:#fff;font-family:system-ui,sans-serif;margin:0;padding:18px}h1{font-size:20px}h2{font-size:16px;margin-top:26px}.k{display:grid;grid-template-columns:1fr 1fr;gap:10px}.k div{background:#1e1530;border-radius:14px;padding:14px;font-size:13px;color:#b9b0cc}.k b{display:block;font-size:26px;color:#fff}.t{overflow-x:auto}table{border-collapse:collapse;font-size:13px;width:100%}td,th{padding:7px 9px;border-bottom:1px solid #2a1f40;text-align:right;white-space:nowrap}td:first-child,th:first-child{text-align:left}</style>
<h1>Wish videos</h1><div class="k">${cols.map(([k, l]) => `<div><b>${sum(k).toLocaleString('en')}</b>${l}</div>`).join('')}</div>
<h2>Favourite designs</h2><div>${best.length ? best.map(([k, n]) => `${byId.get(k)?.name || k}: ${n.toLocaleString('en')}`).join('<br>') : 'No videos yet'}</div>
<h2>Last 30 days</h2><div class="t"><table><tr><th>Day</th>${cols.map(c => `<th>${c[1]}</th>`).join('')}</tr>${days.map(d => `<tr><td>${d}</td>${cols.map(c => `<td>${data.days[d][c[0]] || 0}</td>`).join('')}</tr>`).join('')}</table></div>`);
    });
    app.get(['/w', '/w/:id'], limit, (req, res) => {
      const d = req.params.id ? byId.get(req.params.id) : null;
      if (req.params.id && !d) return res.redirect(302, '/w');
      if (!bot(req.get('user-agent'))) count('opened', d?.id);
      res.set('Cache-Control', 'no-store').type('html').send(page({ d, base: base() }));
    });
  }
  return { mount, count, save, get data() { return data; } };
}
