package com.desk.browser

/**
 * Injected at document start (before the site's own scripts) when Desktop Mode is ON.
 * Makes the page see a Windows desktop Chrome: no touch, Win32 platform,
 * userAgentData.mobile = false, 1920px screen and a 1920px wide viewport.
 */
object DesktopSpoof {
    /** Client hints (Sec-CH-UA-* headers) of Windows desktop Chrome, the same as the user agent. */
    fun metadata(major: String): androidx.webkit.UserAgentMetadata {
        fun brand(name: String, major: String, full: String) =
            androidx.webkit.UserAgentMetadata.BrandVersion.Builder()
                .setBrand(name).setMajorVersion(major).setFullVersion(full).build()
        return androidx.webkit.UserAgentMetadata.Builder()
            .setBrandVersionList(listOf(
                brand("Not_A Brand", "8", "8.0.0.0"),
                brand("Chromium", major, "$major.0.0.0"),
                brand("Google Chrome", major, "$major.0.0.0")))
            .setFullVersion("$major.0.0.0")
            .setPlatform("Windows")
            .setPlatformVersion("15.0.0")
            .setArchitecture("x86")
            .setModel("")
            .setMobile(false)
            .setBitness(64)
            .setWow64(false)
            .build()
    }

    /** The script, with the phone's real Chrome version in place of 120. */
    fun script(major: String): String = SCRIPT.replace("'120'", "'$major'").replace("'120.0.0.0'", "'$major.0.0.0'")

    private val SCRIPT = """
(function(){
if (window.__deskSpoof) return; window.__deskSpoof = true;
var W = 1920, H = 1080;
function def(o, p, v){ try { Object.defineProperty(o, p, {get: function(){ return v; }, configurable: true}); } catch(e){} }
try {
  var N = Navigator.prototype;
  def(N, 'platform', 'Win32');
  def(N, 'maxTouchPoints', 0);
  def(N, 'vendor', 'Google Inc.');
  var brands = [{brand:'Not_A Brand', version:'8'}, {brand:'Chromium', version:'120'}, {brand:'Google Chrome', version:'120'}];
  var full = [{brand:'Not_A Brand', version:'8.0.0.0'}, {brand:'Chromium', version:'120.0.0.0'}, {brand:'Google Chrome', version:'120.0.0.0'}];
  var uad = {
    brands: brands, mobile: false, platform: 'Windows',
    getHighEntropyValues: function(){ return Promise.resolve({brands: brands, mobile: false, platform: 'Windows', platformVersion: '15.0.0', architecture: 'x86', bitness: '64', model: '', uaFullVersion: '120.0.0.0', fullVersionList: full, wow64: false}); },
    toJSON: function(){ return {brands: brands, mobile: false, platform: 'Windows'}; }
  };
  def(N, 'userAgentData', uad);
} catch(e){}
try {
  var S = Screen.prototype;
  def(S, 'width', W); def(S, 'height', H);
  def(S, 'availWidth', W); def(S, 'availHeight', H - 40);
} catch(e){}
try {
  ['ontouchstart','ontouchend','ontouchmove','ontouchcancel','onorientationchange','orientation'].forEach(function(k){
    try { delete Window.prototype[k]; } catch(e){}
    try { delete window[k]; } catch(e){}
    try { delete Document.prototype[k]; } catch(e){}
    try { delete HTMLElement.prototype[k]; } catch(e){}
    try { delete Element.prototype[k]; } catch(e){}
    try { delete SVGElement.prototype[k]; } catch(e){}
  });
} catch(e){}
try {
  var mm = window.matchMedia;
  window.matchMedia = function(q){
    var s = String(q), r = mm.call(window, s), fake = null;
    if (/\(\s*(any-)?pointer\s*:\s*coarse\s*\)/i.test(s) || /\(\s*(any-)?hover\s*:\s*none\s*\)/i.test(s)) fake = false;
    else if (/\(\s*(any-)?pointer\s*:\s*fine\s*\)/i.test(s) || /\(\s*(any-)?hover\s*:\s*hover\s*\)/i.test(s)) fake = true;
    if (fake !== null) { try { Object.defineProperty(r, 'matches', {get: function(){ return fake; }, configurable: true}); } catch(e){} }
    return r;
  };
} catch(e){}
function vp(){
  try {
    var c = 'width=' + W;
    var ms = document.querySelectorAll('meta[name="viewport"]');
    if (!ms.length) {
      var m = document.createElement('meta'); m.name = 'viewport'; m.content = c;
      (document.head || document.documentElement).appendChild(m);
      return;
    }
    for (var i = 0; i < ms.length; i++) { if (ms[i].getAttribute('content') !== c) ms[i].setAttribute('content', c); }
  } catch(e){}
}
vp();
try { new MutationObserver(function(){ vp(); }).observe(document.documentElement || document, {childList: true, subtree: true, attributes: true, attributeFilter: ['content']}); } catch(e){}
document.addEventListener('DOMContentLoaded', vp);
})();
"""
}
