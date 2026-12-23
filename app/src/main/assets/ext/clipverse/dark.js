// Dark websites: when the setting is on, a page that is still light (it has no dark look of its own)
// is shown with its colours turned around. Pictures and videos are turned back, so they look normal.
(function () {
  var ID = '__rayan_dark';
  var on = false;
  var CSS =
    'html{filter:invert(1) hue-rotate(180deg)!important;background:#fff!important}' +
    'img,video,picture,canvas,iframe,embed,object,svg image,' +
    '[style*="background-image"],[style*="background: url"],[style*="background:url"]' +
    '{filter:invert(1) hue-rotate(180deg)!important}';

  function rgba(s) {
    var m = /rgba?\(([^)]+)\)/.exec(s || '');
    if (!m) return null;
    var p = m[1].split(/[ ,\/]+/).filter(Boolean).map(parseFloat);
    return { r: p[0], g: p[1], b: p[2], a: p.length > 3 ? p[3] : 1 };
  }

  // how bright the page's own background is (0 dark … 1 white)
  function light() {
    var els = [document.body, document.documentElement];
    for (var i = 0; i < els.length; i++) {
      if (!els[i]) continue;
      var c = rgba(getComputedStyle(els[i]).backgroundColor);
      if (c && c.a > 0.5) return (0.2126 * c.r + 0.7152 * c.g + 0.0722 * c.b) / 255 > 0.45;
    }
    // no colour set: the browser paints it white
    return true;
  }

  function remove() {
    var s = document.getElementById(ID);
    if (s) s.remove();
  }

  function apply() {
    if (!on) { remove(); return; }
    if (document.getElementById(ID)) return;
    if (!document.documentElement) return;
    if (!light()) return;
    var s = document.createElement('style');
    s.id = ID;
    s.textContent = CSS;
    (document.head || document.documentElement).appendChild(s);
  }

  function check() {
    // the page may get its own dark colours later (sites that follow the phone's dark setting)
    var s = document.getElementById(ID);
    if (s) {
      s.remove();
      var still = light();
      if (on && still) (document.head || document.documentElement).appendChild(s);
    } else apply();
  }

  function set(v) {
    on = !!(v && v.dark);
    if (document.readyState === 'loading') return;
    if (on) apply(); else remove();
  }

  try {
    browser.storage.local.get('rb').then(function (r) { set(r && r.rb); });
    browser.storage.onChanged.addListener(function (ch) { if (ch.rb) set(ch.rb.newValue); });
  } catch (e) { return; }

  document.addEventListener('DOMContentLoaded', apply);
  addEventListener('load', function () { setTimeout(check, 800); });
})();
