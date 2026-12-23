const { chromium } = require('/opt/node-tools/node_modules/playwright');
const fs = require('fs');
const src = fs.readFileSync(require('path').join(__dirname,'../main/assets/ext/clipverse/content.js'),'utf8');
const mock = `
window.__ports = {}; 
window.browser = { runtime: { connectNative: function(n){ var p = { name:n, sent:[], ls:[],
  postMessage: function(m){ p.sent.push(m); }, onMessage: { addListener: function(f){ p.ls.push(f); } } };
  window.__ports[n] = p; return p; } } };
`;
(async () => {
  const b = await chromium.launch(); let fail = 0;
  const ok = (c, m) => { console.log((c ? 'PASS ' : 'FAIL ') + m); if (!c) fail++; };
  for (const url of ['https://www.youtube.com/watch', 'https://example.com/v']) {
    const p = await b.newPage();
    await p.route('**/*', r => r.fulfill({ contentType: 'text/html', body: '<html><body><video id=v width=320 height=180></video></body></html>' }));
    await p.addInitScript(mock);
    await p.goto(url);
    await p.evaluate(src);
    const has = await p.evaluate(() => !!window.__ports['clipverse_video']);
    ok(has, url + ': video port connected');
    await p.evaluate(() => window.__ports['clipverse_video'].ls.forEach(f => f({ type: 'vctl', cmd: 'speed', value: 2 })));
    ok(await p.evaluate(() => document.getElementById('v').playbackRate) === 2, url + ': speed command works');
    await p.evaluate(() => window.__ports['clipverse_video'].ls.forEach(f => f({ type: 'vctl', cmd: 'speed', value: 0.5 })));
    ok(await p.evaluate(() => document.getElementById('v').playbackRate) === 0.5, url + ': slow speed works');
    // seek must not throw on a video without media
    const err = await p.evaluate(() => { try { window.__ports['clipverse_video'].ls.forEach(f => f({ type: 'vctl', cmd: 'seek', delta: 10 })); return ''; } catch (e) { return String(e); } });
    ok(err === '', url + ': seek command does not throw');
    if (url.includes('example')) ok(await p.evaluate(() => !!window.__ports['clipverse'] ), 'reader port still connected on normal sites');
    else ok(await p.evaluate(() => !window.__ports['clipverse_video'].sent.length), 'YouTube: no download reports');
  }
  await b.close(); console.log(fail ? fail+' FAILED' : 'ALL PASSED'); process.exit(fail?1:0);
})();
