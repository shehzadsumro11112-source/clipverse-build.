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
