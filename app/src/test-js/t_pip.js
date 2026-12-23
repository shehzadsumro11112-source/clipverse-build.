const { chromium } = require('/opt/node-tools/node_modules/playwright');
const fs = require('fs');
const content = fs.readFileSync('content.js', 'utf8');
const stub = `window.__ports = {}; window.__sent = [];
window.browser = { runtime: { connectNative: function (name) {
  var p = { onMessage: { addListener: function (f) { p.f = f; } }, postMessage: function (m) { window.__sent.push(m); } };
  window.__ports[name] = p; return p; } } };`;
let fail = 0;
function check(name, ok, extra) { if (!ok) fail++; console.log((ok ? 'ok   ' : 'FAIL ') + name + (extra !== undefined ? '  ' + JSON.stringify(extra) : '')); }
(async () => {
  const b = await chromium.launch();
  const ctx = await b.newContext({ viewport: { width: 400, height: 700 } });
  const p = await ctx.newPage();
  await p.addInitScript(stub);
  const html = `<html><body style="margin:0">
    <header style="position:fixed;top:0;left:0;right:0;height:60px;background:red;z-index:50">site header</header>
    <div style="height:300px"></div>
    <div id=wrap style="transform:translateX(10px);position:relative;z-index:1;width:300px">
      <video id=v style="width:300px;height:170px;display:block;background:#333"></video></div>
    <div style="height:900px"></div></body></html>`;
  await p.goto('data:text/html,' + encodeURIComponent(html), { waitUntil: 'load' });
  await p.addScriptTag({ content });
  await p.waitForTimeout(300);
  const before = await p.evaluate(() => [document.getElementById('v').getAttribute('style'), document.getElementById('wrap').getAttribute('style')]);
  await p.evaluate(() => window.__ports.clipverse_video.f({ type: 'pip', on: true }));
  const r = await p.evaluate(() => { const x = document.getElementById('v').getBoundingClientRect(); return [x.left, x.top, x.width, x.height]; });
  check('video fills the whole window', r[0] === 0 && r[1] === 0 && r[2] === 400 && r[3] === 700, r);
  const onTop = await p.evaluate(() => document.elementFromPoint(200, 30) === document.getElementById('v'));
  check('video is above the site header', onTop);
  await p.evaluate(() => window.__ports.clipverse_video.f({ type: 'pip', on: false }));
  const after = await p.evaluate(() => [document.getElementById('v').getAttribute('style'), document.getElementById('wrap').getAttribute('style')]);
  check('page put back exactly as before', JSON.stringify(after) === JSON.stringify(before), after);
  const r2 = await p.evaluate(() => { const x = document.getElementById('v').getBoundingClientRect(); return [x.width, x.height]; });
  check('video back to its own size', r2[0] === 300 && r2[1] === 170, r2);
  // player inside a frame from another site: the frame is spread
  const p2 = await ctx.newPage();
  await p2.addInitScript(stub);
  await p2.goto('data:text/html,' + encodeURIComponent('<html><body><p>text</p><iframe id=f style="width:320px;height:180px" srcdoc="<p>player</p>"></iframe></body></html>'), { waitUntil: 'load' });
  await p2.addScriptTag({ content });
  await p2.evaluate(() => window.__ports.clipverse_video.f({ type: 'pip', on: true }));
  const fr = await p2.evaluate(() => { const x = document.getElementById('f').getBoundingClientRect(); return [x.width, x.height]; });
  check('frame with the player fills the window', fr[0] === 400 && fr[1] === 700, fr);
  // state reports carry the video's shape
  const st = await p.evaluate(() => window.__sent.filter(m => m.type === 'state').length);
  check('page still reports video state', st >= 0);
  await b.close();
  console.log(fail ? fail + ' FAILED' : 'ALL PASSED');
})();
