// Runs once for the whole browser.
// The app sends its settings here (data saver, dark websites); they are kept in storage so every page's
// script can read them at once. With data saver on, pictures are not downloaded at all.
(function () {
  var settings = { saver: false, allow: [], dark: false };
  var port = null;
  var blocked = 0, sent = 0;
  var sites = {};   // sites whose pictures were held back since the last report

  function connect() {
    try {
      port = browser.runtime.connectNative('rayan_bg');
    } catch (e) {
      port = null;
      setTimeout(connect, 5000);
      return;
    }
    port.onMessage.addListener(function (m) {
      if (!m || m.type !== 'settings') return;
      settings = { saver: !!m.saver, allow: m.allow || [], dark: !!m.dark };
      browser.storage.local.set({ rb: settings });
      updateFilter();
    });
    port.onDisconnect.addListener(function () {
      port = null;
      setTimeout(connect, 3000);
    });
    port.postMessage({ type: 'hello' });
  }

  function hostOf(u) {
    try { return new URL(u).hostname.toLowerCase(); } catch (e) { return ''; }
  }

  // the site the user is looking at (the top page, also for pictures inside its frames)
  function siteOf(d) {
    var a = d.frameAncestors;
    if (a && a.length) return hostOf(a[a.length - 1].url);
    return hostOf(d.documentUrl || d.originUrl || '');
  }

  function allowed(site) {
    if (!site) return false;
    for (var i = 0; i < settings.allow.length; i++) {
      var h = settings.allow[i];
      if (site === h || site.slice(-(h.length + 1)) === '.' + h) return true;
    }
    return false;
  }

  // The picture filter is only switched on while data saver is on. A blocking filter that is always there
  // makes every picture on every page wait for this script, even when it lets everything through.
  function filter(d) {
    if (!settings.saver) return {};
    var site = siteOf(d);
    if (allowed(site)) return {};
    blocked++;
    if (site) sites[site.replace(/^www\./, '')] = 1;
    return { cancel: true };
  }
  var filtering = false;
  function updateFilter() {
    if (settings.saver && !filtering) {
      browser.webRequest.onBeforeRequest.addListener(filter,
        { urls: ['http://*/*', 'https://*/*'], types: ['image', 'imageset'] }, ['blocking']);
      filtering = true;
    } else if (!settings.saver && filtering) {
      browser.webRequest.onBeforeRequest.removeListener(filter);
      filtering = false;
    }
  }

  // ---------- icons of websites (tabs, history, shortcuts) ----------
  // A page's script finds the address of the icon; here it is fetched (without cookies) and drawn as a small PNG,
  // because the app cannot show SVG and ICO files itself.
  var SIZE = 96;
  var icons = new Map();

  function sizedSvg(text) {
    var doc = new DOMParser().parseFromString(text, 'image/svg+xml'), e = doc.documentElement;
    if (!e || e.nodeName.toLowerCase() !== 'svg') throw new Error('no svg');
    if (!e.getAttribute('viewBox')) {
      var w = parseFloat(e.getAttribute('width')), h = parseFloat(e.getAttribute('height'));
      if (w > 0 && h > 0) e.setAttribute('viewBox', '0 0 ' + w + ' ' + h);
    }
    e.setAttribute('width', SIZE);
    e.setAttribute('height', SIZE);
    return new Blob([new XMLSerializer().serializeToString(doc)], { type: 'image/svg+xml' });
  }

  function draw(blob) {
    return new Promise(function (ok, no) {
      var u = URL.createObjectURL(blob), img = new Image();
      img.onload = function () {
        try {
          var c = document.createElement('canvas'), w = img.naturalWidth || SIZE, h = img.naturalHeight || SIZE;
          var k = Math.min(SIZE / w, SIZE / h), x = c.getContext('2d');
          c.width = c.height = SIZE;
          x.imageSmoothingQuality = 'high';
          x.drawImage(img, (SIZE - w * k) / 2, (SIZE - h * k) / 2, w * k, h * k);
          ok(c.toDataURL('image/png'));
        } catch (e) { no(e); }
        URL.revokeObjectURL(u);
      };
      img.onerror = function () { URL.revokeObjectURL(u); no(new Error('no picture')); };
      img.src = u;
    });
  }

  function icon(url) {
    var had = icons.get(url);
    if (had) return had;
    var p = fetch(url, { credentials: 'omit' }).then(function (r) {
      if (!r.ok) throw new Error('status ' + r.status);
      return r.blob();
    }).then(function (b) {
      if (!b.size || b.size > 3000000) throw new Error('size');
      if (/svg/i.test(b.type) || /\.svg(\?|#|$)/i.test(url)) return b.text().then(sizedSvg);
      return b;
    }).then(draw);
    icons.set(url, p);
    if (icons.size > 150) icons.delete(icons.keys().next().value);
    // not found now: asked again later, not on every page of the site
    p.catch(function () { setTimeout(function () { icons.delete(url); }, 60000); });
    return p;
  }

  browser.runtime.onMessage.addListener(function (m, from) {
    // the keyboard came up while the person types in a frame of the page: all frames of that page hear it
    if (m && m.type === 'keyboard' && from && from.tab) {
      browser.tabs.sendMessage(from.tab.id, { type: 'keyboard' }).catch(function () {});
      return;
    }
    if (!m || m.type !== 'icon' || !/^(https?|data):/i.test(m.url || '')) return;
    return icon(m.url).then(function (d) { return { data: d }; }, function () { return null; });
  });

  // the app counts the blocked pictures for "today"
  setInterval(function () {
    if (port && blocked !== sent) {
      port.postMessage({ type: 'blocked', n: blocked - sent, sites: Object.keys(sites) });
      sent = blocked;
      sites = {};
    }
  }, 1500);

  connect();
})();
