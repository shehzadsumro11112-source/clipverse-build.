const { chromium } = require('/opt/node-tools/node_modules/playwright');
const fs = require('fs');
const src = fs.readFileSync(require('path').join(__dirname,'../main/assets/ext/clipverse/pass.js'),'utf8');
const mock = `
window.__sent = []; window.__listeners = [];
window.browser = { runtime: { connectNative: function(n){ return {
  postMessage: function(m){ window.__sent.push(m); },
  onMessage: { addListener: function(f){ window.__listeners.push(f); } },
  onDisconnect: { addListener: function(){} } }; } } };
`;
const html = (body) => `<html><body>${body}</body></html>`;
(async () => {
  const b = await chromium.launch();
  let fail = 0;
  const ok = (c, m) => { console.log((c ? 'PASS ' : 'FAIL ') + m); if (!c) fail++; };

  async function page(body, url) {
    const p = await b.newPage();
    await p.route('**/*', r => r.fulfill({ contentType: 'text/html', body: html(body) }));
    await p.addInitScript(mock);
    await p.goto(url || 'https://example.com/login');
    return p;
  }
  // 1. need message + fill
  let p = await page('<form id=f><input id=u type=text><input id=pw type=password><button id=go type=submit>Go</button></form>');
  await p.evaluate(src);
  let sent = await p.evaluate(() => window.__sent);
  ok(sent.length === 1 && sent[0].type === 'need' && sent[0].host === 'example.com', 'asks for logins when a password box is visible');
  await p.evaluate(() => window.__listeners.forEach(f => f({ type: 'fill', logins: [{ u: 'ali', p: 'secret1' }] })));
  ok(await p.inputValue('#u') === 'ali' && await p.inputValue('#pw') === 'secret1', 'fills username and password');

  // 2. does not overwrite typed text
  p = await page('<input id=u type=text><input id=pw type=password>');
  await p.evaluate(src);
  await p.fill('#u', 'typed');
  await p.evaluate(() => window.__listeners.forEach(f => f({ type: 'fill', logins: [{ u: 'ali', p: 'x' }] })));
  ok(await p.inputValue('#u') === 'typed', 'does not overwrite what the person typed');

  // 3. no fill on http
  p = await page('<input id=u type=text><input id=pw type=password>', 'http://example.com/login');
  await p.evaluate(src);
  await p.evaluate(() => window.__listeners.forEach(f => f({ type: 'fill', logins: [{ u: 'ali', p: 'x' }] })));
  ok(await p.inputValue('#pw') === '', 'does not fill on plain http');

  // 4. hidden password box is ignored
  p = await page('<input type=password style="display:none">');
  await p.evaluate(src);
  ok((await p.evaluate(() => window.__sent)).length === 0, 'ignores hidden password boxes');

  // 5. save on submit when form disappears (SPA)
  p = await page('<div id=box><input id=u type=text><input id=pw type=password><button id=go type=button>Sign in</button></div>');
  await p.evaluate(src);
  await p.fill('#u', 'bob'); await p.fill('#pw', 'pw12345');
  await p.click('#go');
  await p.evaluate(() => document.getElementById('box').remove());
  await p.waitForTimeout(2800);
  sent = await p.evaluate(() => window.__sent);
  const sv = sent.filter(m => m.type === 'save');
  ok(sv.length === 1 && sv[0].user === 'bob' && sv[0].pass === 'pw12345' && sv[0].host === 'example.com', 'sends save after sign-in when the form goes away');

  // 6. eye button: box stays, nothing saved
  p = await page('<input id=u type=text><input id=pw type=password><button id=eye type=button>show</button>');
  await p.evaluate(src);
  await p.fill('#u', 'bob'); await p.fill('#pw', 'pw12345');
  await p.click('#eye');
  await p.waitForTimeout(2800);
  ok((await p.evaluate(() => window.__sent)).filter(m => m.type === 'save').length === 0, 'eye/show button does not save');

  // 7. sign-up with confirm field uses the new pair
  p = await page('<div id=box><input id=u type=text><input id=old type=password><input id=n1 type=password><input id=n2 type=password><button id=go type=button>Change</button></div>');
  await p.evaluate(src);
  await p.fill('#u', 'cat'); await p.fill('#old', 'oldpass'); await p.fill('#n1', 'newpass1'); await p.fill('#n2', 'newpass1');
  await p.click('#go');
  await p.evaluate(() => document.getElementById('box').remove());
  await p.waitForTimeout(2800);
  const sv2 = (await p.evaluate(() => window.__sent)).filter(m => m.type === 'save');
  ok(sv2.length === 1 && sv2[0].pass === 'newpass1', 'change-password form saves the new password');

  // 8. React-style controlled input receives events
  p = await page('<input id=u type=text><input id=pw type=password><script>window.__ev=[];document.getElementById("pw").addEventListener("input",()=>window.__ev.push("input"));</script>');
  await p.evaluate(src);
  await p.evaluate(() => window.__listeners.forEach(f => f({ type: 'fill', logins: [{ u: 'z', p: 'q' }] })));
  ok((await p.evaluate(() => window.__ev)).includes('input'), 'fill fires input events so sites notice the value');

  await b.close();
  console.log(fail ? fail + ' FAILED' : 'ALL PASSED');
  process.exit(fail ? 1 : 0);
})();
