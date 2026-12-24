// Talks to Rayan Browser.
// 1) Reading mode (top page only): when the app asks, it sends back the article text.
// 2) Video download button: a small round button on the corner of a playing video. It hides after a
//    few seconds and comes back when the video is tapped. Only videos that the site sends as one normal
//    file (mp4 / webm) can be saved; streamed videos (sent in pieces) and YouTube are never offered.
(function () {
  var top = window.top === window;

  if (top) {
    var article = function () {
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
    };
    var port = browser.runtime.connectNative('clipverse');
    port.onMessage.addListener(function (msg) {
      if (msg && msg.type === 'reader') port.postMessage({ type: 'reader', data: article() });
      if (msg && msg.type === 'grab') grab(msg.url, msg.id);
    });

    // A picture or file that exists only inside the page (address "blob:…", for example in chat pages): the app
    // cannot fetch it itself, so the page's script reads it and sends it over.
    var grab = function (url, id) {
      var answer = function (data) { port.postMessage({ type: 'grabbed', id: id, data: data || '' }); };
      var get = function (f) {
        return f(url).then(function (r) { return r.blob(); }).then(function (b) {
          if (!b.size || b.size > 80000000) throw new Error('size');
          return new Promise(function (ok, no) {
            var fr = new FileReader();
            fr.onload = function () { ok(fr.result); };
            fr.onerror = no;
            fr.readAsDataURL(b);
          });
        });
      };
      get(function (u) { return fetch(u); })
        .catch(function () { return get(function (u) { return content.fetch(u); }); })
        .then(answer, function () { answer(''); });
    };

    // The site's icon. The nearest size above 96 pixels is taken (the size the app keeps).
    var iconSent = '';
    var bestIcon = function () {
      var links = document.querySelectorAll('link[rel~="icon" i], link[rel~="apple-touch-icon" i], link[rel~="apple-touch-icon-precomposed" i]');
      var best = '', bestScore = -1;
      for (var i = 0; i < links.length; i++) {
        var l = links[i], href = l.href;
        if (!/^(https?|data):/i.test(href || '')) continue;
        if (l.media && !matchMedia(l.media).matches) continue;
        var sizes = l.getAttribute('sizes') || '', n = 0;
        if (/any/i.test(sizes) || /svg/i.test(l.type || '') || /\.svg(\?|#|$)/i.test(href)) n = 100;
        else {
          (sizes.match(/\d+(?=x\d+)/gi) || []).forEach(function (x) { n = Math.max(n, +x); });
          if (!n) n = /apple/i.test(l.rel) ? 180 : 32;
        }
        var score = n >= 96 ? 2000 - Math.min(n, 1900) : n;
        if (score > bestScore) { bestScore = score; best = href; }
      }
      return best || location.origin + '/favicon.ico';
    };
    var sendIcon = function () {
      if (!/^https?:$/.test(location.protocol) || browser.extension.inIncognitoContext) return;
      var u = bestIcon();
      if (u === iconSent) return;
      iconSent = u;
      browser.runtime.sendMessage({ type: 'icon', url: u }).then(function (r) {
        if (r && r.data) port.postMessage({ type: 'icon', url: location.href, data: r.data });
      }, function () {});
    };
    setTimeout(sendIcon, 200);
    // web apps often add their icon after they have started
    setTimeout(sendIcon, 4000);
  }

  // ---------- the keyboard came up: the field that the person types into stays in sight ----------
  // The engine moves the page to the field itself, but only when the keyboard comes within half a second. On a slow
  // phone (or the first time the keyboard starts) it comes later and would cover the field.
  var typing = function () {
    var el = document.activeElement;
    while (el && el.shadowRoot && el.shadowRoot.activeElement) el = el.shadowRoot.activeElement;
    if (!el) return null;
    if (el.isContentEditable || el.tagName === 'TEXTAREA') return el;
    return el.tagName === 'INPUT' && !/^(button|submit|reset|checkbox|radio|range|color|file|image|hidden)$/i.test(el.type || '') ? el : null;
  };
  var view = window.visualViewport;
  if (top && view) {
    var viewH = view.height * view.scale, viewW = view.width * view.scale, viewWait = 0;
    var inSight = function (el) {
      var r = el.getBoundingClientRect(), a = view.offsetTop, b = a + view.height;
      if (r.top >= a - 1 && r.bottom <= b + 1) return true;
      // an editor that is as high as the page: the engine follows the cursor in it
      return r.height > view.height * 0.7 && r.top < b - 60 && r.bottom > a + 60;
    };
    view.addEventListener('resize', function () {
      var h = view.height * view.scale, w = view.width * view.scale;
      var keyboard = h < viewH - 110 && Math.abs(w - viewW) < 2;
      viewH = h;
      viewW = w;
      if (!keyboard) return;
      clearTimeout(viewWait);
      viewWait = setTimeout(function () {
        var el = typing();
        if (el) {
          if (!inSight(el)) el.scrollIntoView({ block: 'center', inline: 'nearest' });
        } else if (document.activeElement && /^I?FRAME$/.test(document.activeElement.tagName)) {
          // the field is in a frame of the page: its own script moves it into sight
          try { browser.runtime.sendMessage({ type: 'keyboard' }).catch(function () {}); } catch (e) {}
        }
      }, 350);
    });
  } else if (!top) {
    browser.runtime.onMessage.addListener(function (m) {
      if (!m || m.type !== 'keyboard' || !document.hasFocus()) return;
      var el = typing();
      if (el) el.scrollIntoView({ block: 'nearest', inline: 'nearest' });
    });
  }

  // ---------- video download button ----------
  // The button itself is drawn by the app over the page (so no site can hide it). This part tells the app
  // where the video is and, when the button is tapped, which file the video plays.
  var host = (location.hostname || '').toLowerCase();
  var isYT = /(^|\.)(youtube\.com|youtu\.be|youtube-nocookie\.com|youtubekids\.com|googlevideo\.com)$/.test(host);

  var vport = null;
  try {
    vport = browser.runtime.connectNative('clipverse_video');
  } catch (e) { return; }

  // ---------- player commands from the app (seek and speed; volume and brightness are done by the app) ----------
  // The video that is full screen right now, or else the biggest one on the page.
  function ctlVideo() {
    var fe = document.fullscreenElement;
    if (fe) {
      if (fe.tagName === 'VIDEO') return fe;
      var inner = fe.querySelector ? fe.querySelector('video') : null;
      if (inner) return inner;
    }
    var all = document.getElementsByTagName('video'), best = null, score = -1;
    for (var i = 0; i < all.length; i++) {
      var r = all[i].getBoundingClientRect();
      var sc = r.width * r.height * (all[i].paused ? 1 : 4);
      if (sc > score) { score = sc; best = all[i]; }
    }
    return best;
  }
  function vctl(m) {
    var v = ctlVideo();
    if (!v) return;
    try {
      if (m.cmd === 'seek') {
        var t = v.currentTime + (m.delta || 0);
        if (isFinite(v.duration)) t = Math.min(t, Math.max(0, v.duration - 0.5));
        v.currentTime = Math.max(0, t);
      } else if (m.cmd === 'speed' && m.value > 0) {
        v.playbackRate = m.value;
      }
    } catch (e) {}
  }
  // YouTube: no download button there, only the player commands
  if (isYT) {
    vport.onMessage.addListener(function (m) { if (m && m.type === 'vctl') vctl(m); });
    return;
  }

  // every <video>. The normal ones come from the browser's own live list (no work at all); players built
  // with shadow DOM are looked for only now and then, when the phone is idle, because walking a big page
  // (Play Console, Gmail…) on every scroll or change made scrolling, zooming and buttons stutter.
  var plain = document.getElementsByTagName('video');
  var shadowVids = [], lastDeep = 0, deepBusy = false, noShadow = 0;
  function deepScan() {
    if (deepBusy) return;
    deepBusy = true;
    var run = function () {
      deepBusy = false;
      lastDeep = Date.now();
      var out = [], roots = 0, seen = 0;
      // the browser's own fast list of elements; only elements that carry a shadow root are opened
      var scan = function (root, depth) {
        var all = root.querySelectorAll('*');
        seen += all.length;
        for (var i = 0; i < all.length && seen < 150000; i++) {
          var sr = all[i].shadowRoot;
          if (!sr) continue;
          roots++;
          var inner = sr.querySelectorAll('video');
          for (var j = 0; j < inner.length; j++) out.push(inner[j]);
          if (depth < 12) scan(sr, depth + 1);
        }
      };
      scan(document, 0);
      shadowVids = out;
      // a page without any shadow DOM: look again much less often
      noShadow = roots ? 0 : noShadow + 1;
      if (out.length) hook();
    };
    if (typeof requestIdleCallback === 'function') requestIdleCallback(run, { timeout: 3000 });
    else setTimeout(run, 50);
  }
  function videos() {
    var out = Array.prototype.slice.call(plain);
    for (var i = 0; i < shadowVids.length; i++) if (shadowVids[i].isConnected) out.push(shadowVids[i]);
    return out;
  }

  function main() {
    var vs = videos(), best = null, score = -1;
    for (var i = 0; i < vs.length; i++) {
      var v = vs[i], r = v.getBoundingClientRect();
      var s = r.width * r.height * (v.paused ? 1 : 4);
      if (r.width > 60 && r.height > 40 && s > score) { score = s; best = v; }
    }
    return best;
  }

  var lastSent = 0;
  function report(force, why) {
    var v = main();
    if (!v) return;
    var now = Date.now();
    if (!force && now - lastSent < 700) return;
    lastSent = now;
    var r = v.getBoundingClientRect(), d = window.devicePixelRatio || 1;
    vport.postMessage({ type: 'state', why: why || 'event', top: top, playing: !v.paused && !v.ended,
      w: v.videoWidth || 0, h: v.videoHeight || 0,
      muted: !!(v.muted || v.volume === 0), duration: isFinite(v.duration) ? v.duration : (v.duration ? -1 : 0),
      cw: r.width, ch: r.height,
      rect: top ? [r.left * d, r.top * d, r.right * d, r.bottom * d] : null });
  }

  function fileLike(u) {
    if (!u || !/^https?:/i.test(u)) return false;
    return !/\.(m3u8|mpd)(\?|#|$)/i.test(u);
  }

  function label(el, v) {
    var a = el && (el.getAttribute('label') || el.getAttribute('size') || el.getAttribute('res') ||
      el.getAttribute('data-quality') || el.getAttribute('title'));
    if (a) return /^\d+$/.test(a) ? a + 'p' : a;
    if (v && v.videoHeight) return v.videoHeight + 'p';
    return 'Video';
  }

  function collect() {
    var v = main();
    if (!v) return;
    var items = [], seen = {};
    var add = function (u, l) { if (fileLike(u) && !seen[u]) { seen[u] = 1; items.push({ url: u, label: l }); } };
    add(v.currentSrc, label(null, v));
    add(v.getAttribute('src') && v.src, label(null, v));
    var ss = v.querySelectorAll('source');
    for (var i = 0; i < ss.length; i++) add(ss[i].src, label(ss[i], null));
    var og = document.querySelector('meta[property="og:title"]');
    var title = (og && og.content) || document.title || '';
    var streams = [];
    try { if (typeof cvStreams === 'function') streams = cvStreams(); } catch (e) {}
    if (!streams.length) {
      // the early sniffer is not shared here: read the page's own list of downloaded files
      try {
        var es = performance.getEntriesByType('resource');
        for (var k = 0; k < es.length; k++) {
          var n = es[k].name;
          if (/^https?:/i.test(n) && /m3u8|\.mpd(\?|#|$)/i.test(n) && streams.indexOf(n) < 0) streams.push(n);
        }
      } catch (e) {}
    }
    vport.postMessage({ type: 'video', top: top, title: title, duration: isFinite(v.duration) ? v.duration : 0,
      page: location.href, items: items, streams: streams, streamed: !items.length });
  }

  // ---------- floating video (picture in picture) ----------
  // The app's window becomes a small floating window; the video is spread over the whole page so only it
  // shows there. Everything is put back when the window opens again.
  var pipSaved = null;
  function keep(el, props) {
    pipSaved.push([el, el.getAttribute('style')]);
    for (var k in props) el.style.setProperty(k, props[k], 'important');
  }
  function pipOn() {
    if (pipSaved) return;
    var v = main(), target = v;
    if (!target && top) {
      // the player is inside a frame of another site: spread that frame instead
      var fs = document.querySelectorAll('iframe'), best = 0;
      for (var i = 0; i < fs.length; i++) {
        var r = fs[i].getBoundingClientRect(), a = r.width * r.height;
        if (r.width > 200 && r.height > 100 && a > best) { best = a; target = fs[i]; }
      }
    }
    if (!target) return;
    pipSaved = [];
    for (var p = target.parentElement; p && p !== document.documentElement; p = p.parentElement) {
      keep(p, { transform: 'none', filter: 'none', contain: 'none', perspective: 'none', 'will-change': 'auto', 'z-index': '2147483647' });
    }
    keep(target, { position: 'fixed', left: '0', top: '0', right: '0', bottom: '0', width: '100vw', height: '100vh',
      'max-width': 'none', 'max-height': 'none', margin: '0', border: '0', 'z-index': '2147483647', background: '#000',
      'object-fit': 'contain', transform: 'none', visibility: 'visible', opacity: '1' });
    if (v && v.videoWidth) vport.postMessage({ type: 'pipsize', w: v.videoWidth, h: v.videoHeight });
  }
  function pipOff() {
    if (!pipSaved) return;
    for (var i = pipSaved.length - 1; i >= 0; i--) {
      var el = pipSaved[i][0], st = pipSaved[i][1];
      if (st === null) el.removeAttribute('style'); else el.setAttribute('style', st);
    }
    pipSaved = null;
  }

  vport.onMessage.addListener(function (msg) {
    if (msg && msg.type === 'collect') collect();
    if (msg && msg.type === 'vctl') vctl(msg);
    if (msg && msg.type === 'pip') { if (msg.on) pipOn(); else pipOff(); }
  });

  var hooked = typeof WeakSet === 'function' ? new WeakSet() : null;
  function hook() {
    var vs = videos();
    for (var i = 0; i < vs.length; i++) {
      var v = vs[i];
      if (hooked && hooked.has(v)) continue;
      if (hooked) hooked.add(v);
      ['play', 'playing', 'pause', 'loadedmetadata', 'seeked'].forEach(function (e) {
        v.addEventListener(e, function () { report(true, 'event'); });
      });
    }
  }
  function hasVideo() { return plain.length > 0 || shadowVids.length > 0; }
  // a tap on the page: the app shows its button again if there is a video
  document.addEventListener('touchend', function () { if (hasVideo()) report(true, 'tap'); }, { capture: true, passive: true });
  // scrolling only moves the button; nothing at all is done on pages without a video
  var scrollWait = 0;
  addEventListener('scroll', function () {
    if (!hasVideo()) return;
    var now = Date.now();
    if (now - scrollWait < 300) return;
    scrollWait = now;
    report(false, 'scroll');
  }, { capture: true, passive: true });
  // full screen on or off: the video has its new place a moment later
  document.addEventListener('fullscreenchange', function () { setTimeout(function () { report(true, 'event'); }, 500); });
  // page changes: new <video> elements are hooked a moment later, once, not on every change
  var hookTimer = 0;
  new MutationObserver(function () {
    if (hookTimer) return;
    hookTimer = setTimeout(function () { hookTimer = 0; if (plain.length) hook(); }, 800);
  }).observe(document.documentElement, { childList: true, subtree: true });
  hook();
  deepScan();
  // players that start before this script runs, or swap their video later
  setInterval(function () {
    if (plain.length) hook();
    var wait = noShadow >= 2 ? 30000 : 6000;
    if (!document.hidden && Date.now() - lastDeep > wait) deepScan();
    if (hasVideo()) { var v = main(); if (v && !v.paused) report(false, 'poll'); }
  }, 2000);
})();
