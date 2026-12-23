const fs = require('fs'); const vm = require('vm');
let fail = 0;
function check(name, ok, extra) { if (!ok) fail++; console.log((ok ? 'ok   ' : 'FAIL ') + name + (extra !== undefined ? '  ' + JSON.stringify(extra) : '')); }
const sent = [], stored = [];
let onMsg = null, listener = null, filter = null, extra = null, adds = 0, removes = 0;
const port = { onMessage: { addListener: f => onMsg = f }, onDisconnect: { addListener: () => {} }, postMessage: m => sent.push(m) };
const browser = {
  runtime: { connectNative: name => { if (!/^\w+(\.\w+)*$/.test(name)) throw new Error('bad native app name ' + name); return port; } },
  storage: { local: { set: o => stored.push(o) } },
  webRequest: { onBeforeRequest: { addListener: (f, fl, ex) => { listener = f; filter = fl; extra = ex; adds++; }, removeListener: f => { if (f === listener) { listener = null; removes++; } } } }
};
vm.runInNewContext(fs.readFileSync('background.js', 'utf8'), { browser, URL, setInterval, setTimeout, console });
check('says hello to the app', sent[0] && sent[0].type === 'hello');
check('saver off: no picture filter at all (pages not slowed)', listener === null);
const img = (url, doc, anc) => listener ? listener({ url, type: 'image', documentUrl: doc, frameAncestors: anc || [] }) : {};
onMsg({ type: 'settings', saver: false, allow: [], dark: true });
check('settings without saver: still no filter', listener === null && adds === 0);
onMsg({ type: 'settings', saver: true, allow: ['allowed.com'], dark: true });
check('saver on: filter added once, pictures only, blocking', adds === 1 && filter.types.join() === 'image,imageset' && extra.includes('blocking'));
onMsg({ type: 'settings', saver: true, allow: ['allowed.com'], dark: true });
check('same settings again: not added twice', adds === 1);
check('settings kept in storage', stored.length === 3 && stored[2].rb.saver === true && stored[2].rb.dark === true, stored[2]);
check('saver on: picture blocked', img('https://cdn.x.com/a.png', 'https://news.com/a').cancel === true);
check('allowed site still shows pictures', !img('https://cdn.y.com/a.png', 'https://allowed.com/page').cancel);
check('sub-site of allowed site too', !img('https://cdn.y.com/a.png', 'https://m.allowed.com/page').cancel);
check('similar name not allowed', img('https://cdn.y.com/a.png', 'https://notallowed.com/page').cancel === true);
check('picture in a frame of an allowed page', !img('https://ads.z.com/b.gif', 'https://ads.z.com/frame', [{ url: 'https://allowed.com/top', frameId: 0 }]).cancel);
onMsg({ type: 'settings', saver: false, allow: [], dark: false });
check('saver off again: filter removed', listener === null && removes === 1);
setTimeout(() => {
  const b = sent.filter(m => m.type === 'blocked');
  check('blocked count sent to app', b.length === 1 && b[0].n === 2, b);
  check('with the sites', b[0].sites.join() === 'news.com,notallowed.com', b[0].sites);
  console.log(fail ? fail + ' FAILED' : 'ALL PASSED');
  process.exit(fail ? 1 : 0);
}, 3300);
