// Talks to ClipVerse Browser: when the app asks for reading mode, it sends back the article text.
(function () {
  if (window.top !== window) return;
  function article() {
    var best = null, bestLen = 0;
    var c = document.querySelectorAll('article, main, [role=main], section, div');
    for (var i = 0; i < c.length; i++) {
      var ps = c[i].querySelectorAll(':scope > p, :scope > div > p');
      var len = 0;
      for (var j = 0; j < ps.length; j++) len += (ps[j].innerText || '').length;
      if (len > bestLen) { bestLen = len; best = c[i]; }
    }
    var out = [];
    if (best) {
      var items = best.querySelectorAll('p, h2, h3, li, blockquote');
      for (var k = 0; k < items.length; k++) {
        var t = (items[k].innerText || '').trim();
        if (t.length > 1) out.push(t);
      }
    }
    if (out.length < 3) {
      out = (document.body ? document.body.innerText : '').split(/\n+/)
        .map(function (x) { return x.trim(); })
        .filter(function (x) { return x.length > 40; });
    }
    var h = document.querySelector('h1');
    return { title: (h && h.innerText) || document.title || '', paras: out.slice(0, 500) };
  }
  var port = browser.runtime.connectNative('clipverse');
  port.onMessage.addListener(function (msg) {
    if (msg && msg.type === 'reader') port.postMessage({ type: 'reader', data: article() });
  });
})();
