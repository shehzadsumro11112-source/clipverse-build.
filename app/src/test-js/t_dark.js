const { chromium } = require('/opt/node-tools/node_modules/playwright');
const fs = require('fs');
const dark = fs.readFileSync('dark.js', 'utf8');
const stub = (on) => `window.browser = { storage: { local: { get: () => Promise.resolve({ rb: { dark: ${on} } }) },
  onChanged: { addListener: (f) => { window.__ch = f; } } } };`;
let fail = 0;
function check(name, ok, extra) { if (!ok) fail++; console.log((ok ? 'ok   ' : 'FAIL ') + name + (extra ? '  ' + extra : '')); }
(async () => {
  const b = await chromium.launch();
  const ctx = await b.newContext();
  async function page(html, on) {
    const p = await ctx.newPage();
    await p.addInitScript(stub(on));
    await p.addInitScript(dark);
    await p.goto('data:text/html,' + encodeURIComponent(html), { waitUntil: 'load' });
    await p.waitForTimeout(1200);
    return p;
  }
  const filt = (p) => p.evaluate(() => getComputedStyle(document.documentElement).filter);
  let p = await page('<html><body style="background:#fff"><p>hello</p><img id=i src="data:image/gif;base64,R0lGODlhAQABAAAAACw="></body></html>', true);
  check('light page turned dark', (await filt(p)).includes('invert'), await filt(p));
  check('picture turned back', (await p.evaluate(() => getComputedStyle(document.getElementById('i')).filter)).includes('invert'));
  await p.evaluate(() => window.__ch({ rb: { newValue: { dark: false } } }));
  check('setting off removes it', !(await filt(p)).includes('invert'), await filt(p));
  await p.evaluate(() => window.__ch({ rb: { newValue: { dark: true } } }));
  check('setting on again', (await filt(p)).includes('invert'));
  p = await page('<html><body style="background:#121212;color:#eee"><p>already dark</p></body></html>', true);
  check('dark page left alone', !(await filt(p)).includes('invert'), await filt(p));
  p = await page('<html><body><p>no colour set</p></body></html>', true);
  check('page with no colour (white) turned dark', (await filt(p)).includes('invert'));
  p = await page('<html><body style="background:#fff"><p>setting off</p></body></html>', false);
  check('setting off: nothing changes', !(await filt(p)).includes('invert'));
  // a site that switches to its own dark colours after loading
  p = await page('<html><body style="background:#fff"><script>setTimeout(()=>document.body.style.background="#000",300)</script></body></html>', true);
  check('site that goes dark itself: filter taken away', !(await filt(p)).includes('invert'), await filt(p));
  await b.close();
  console.log(fail ? fail + ' FAILED' : 'ALL PASSED');
})();
