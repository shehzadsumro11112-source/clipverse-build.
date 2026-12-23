// Saved passwords (top page only).
// 1) When a page shows a visible password box, the app is told the site name ("need"). If passwords are saved
//    for that site the app answers with "fill" and the boxes are filled (only on https:// pages, and only boxes
//    that are empty and really visible).
// 2) When the person signs in (submit, Enter, or a button press) the typed login is held for a moment. It is
//    sent to the app ("save") only if the page goes away or the password box disappears, i.e. the sign-in
//    probably worked. A "show password" eye button does not send anything because the box stays on screen.
(function () {
  if (window.top !== window) return;
  var port = null;
  try {
    port = browser.runtime.connectNative('rayan_pass');
  } catch (e) {
    return;
  }
  var host = (location.hostname || '').toLowerCase();
  var secure = location.protocol === 'https:' || host === 'localhost' || host === '127.0.0.1';

  function visible(el) {
    try {
      var r = el.getBoundingClientRect();
      if (r.width < 4 || r.height < 4) return false;
      var cs = getComputedStyle(el);
      return cs.visibility !== 'hidden' && cs.display !== 'none';
    } catch (e) { return false; }
  }

  function pwFields() {
    var all = document.querySelectorAll('input[type=password]');
    var out = [];
    for (var i = 0; i < all.length; i++) if (visible(all[i])) out.push(all[i]);
    return out;
  }

  // the box just before the password box that looks like a username / email / phone box
  function userFieldFor(pw) {
    var scope = pw.form || document;
    var inputs = scope.querySelectorAll('input');
    var prev = null;
    for (var i = 0; i < inputs.length; i++) {
      var el = inputs[i];
      if (el === pw) break;
      var t = (el.getAttribute('type') || 'text').toLowerCase();
      if ((t === 'text' || t === 'email' || t === 'tel' || t === 'search' || t === '') && visible(el)) prev = el;
    }
    return prev;
  }

  function setValue(el, v) {
    el.focus();
    el.value = v;
    el.dispatchEvent(new Event('input', { bubbles: true }));
    el.dispatchEvent(new Event('change', { bubbles: true }));
  }

  // ---------- fill ----------
  var asked = false;
  function ask() {
    if (asked) return;
    if (!pwFields().length) return;
    asked = true;
    try { port.postMessage({ type: 'need', host: host, secure: secure }); } catch (e) {}
  }

  port.onMessage.addListener(function (m) {
    if (!m || m.type !== 'fill' || !secure || !m.logins || !m.logins.length) return;
    var l = m.logins[0];
    var pws = pwFields();
    if (!pws.length) return;
    var pw = pws[0];
    var u = userFieldFor(pw);
    if (u && !u.value && l.u) setValue(u, l.u);
    if (!pw.value) setValue(pw, l.p);
  });

  // ---------- save ----------
  var pending = null, pendingTimer = 0, lastSent = '';

  function capture() {
    var pws = pwFields();
    var vals = [];
    for (var i = 0; i < pws.length; i++) if (pws[i].value) vals.push(pws[i]);
    if (!vals.length) return;
    var pick = vals[0];
    // sign-up / change password: "new password" and "type it again" are equal, the new one is the last pair
    if (vals.length >= 2 && vals[vals.length - 1].value === vals[vals.length - 2].value) pick = vals[vals.length - 1];
    var u = userFieldFor(pick);
    pending = { host: host, user: u ? u.value : '', pass: pick.value, el: pick };
    clearTimeout(pendingTimer);
    // if the password box is still on screen a moment later, the sign-in did not happen (or it was the eye button)
    pendingTimer = setTimeout(function () {
      if (pending && pending.el && document.contains(pending.el) && visible(pending.el)) { pending = null; return; }
      flush();
    }, 2500);
  }

  function flush() {
    if (!pending) return;
    var key = pending.host + '\n' + pending.user + '\n' + pending.pass;
    var p = pending;
    pending = null;
    if (key === lastSent) return;
    lastSent = key;
    try { port.postMessage({ type: 'save', host: p.host, user: p.user, pass: p.pass }); } catch (e) {}
  }

  document.addEventListener('submit', capture, true);
  document.addEventListener('keydown', function (e) { if (e.key === 'Enter') capture(); }, true);
  document.addEventListener('click', function (e) {
    var t = e.target;
    while (t && t !== document) {
      var tag = (t.tagName || '').toLowerCase();
      if (tag === 'button' || (tag === 'input' && /^(submit|button|image)$/i.test(t.type || '')) ||
          (t.getAttribute && t.getAttribute('role') === 'button')) { capture(); return; }
      t = t.parentNode;
    }
  }, true);
  window.addEventListener('pagehide', flush);

  // ---------- look for password boxes (also on pages that build the form later) ----------
  ask();
  var tries = 0;
  var timer = setInterval(function () {
    ask();
    if (asked || ++tries > 20) clearInterval(timer);
  }, 1000);
})();
