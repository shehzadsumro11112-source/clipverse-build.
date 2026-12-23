// Runs first in every page and frame: notes the stream playlists (.m3u8) the page's player downloads,
// the same way a browser's own video sniffer does. content.js (same extension, same frame) reads them.
var cvFound = [];
function cvAdd(u) {
  if (typeof u !== 'string' || !/^https?:/i.test(u)) return;
  if (!/m3u8|\.mpd(\?|#|$)/i.test(u)) return;
  if (cvFound.indexOf(u) < 0) cvFound.push(u);
}
function cvStreams() {
  try {
    var es = performance.getEntriesByType('resource');
    for (var i = 0; i < es.length; i++) cvAdd(es[i].name);
  } catch (e) {}
  return cvFound.slice(0, 40);
}
try { performance.setResourceTimingBufferSize(20000); } catch (e) {}
try {
  new PerformanceObserver(function (list) {
    var es = list.getEntries();
    for (var i = 0; i < es.length; i++) cvAdd(es[i].name);
  }).observe({ type: 'resource', buffered: true });
} catch (e) {}
