// ClipVerse "Safe music": songs everyone may use in their videos, from Openverse (openly licensed music, mostly
// Jamendo). Only licences that allow use in any video, also commercial: CC0, Public Domain Mark and CC BY
// (CC BY: the artist is named in the video's sound line, which the app does). Videos using one of these tracks
// are never muted by the music check.
//   GET /music/search?q=<words>&page=1      -> { items: [...] }
//   GET /music/moods                         -> { moods: [...] }

import fs from 'node:fs';
import path from 'node:path';

const API = 'https://api.openverse.org/v1';
const WEEK = 7 * 24 * 3600_000;
const OK_LICENSES = new Set(['cc0', 'pdm', 'by']);
export const MOODS = ['happy', 'chill', 'lofi', 'romantic', 'sad', 'dance', 'cinematic', 'hip hop', 'piano', 'acoustic', 'electronic', 'rock', 'sitar'];

export function createMusic({ env = process.env, doFetch = fetch, now = () => Date.now(), dir = null } = {}) {
  const cache = new Map(); // key -> { at, value }
  const keep = (k, v, ms) => { cache.set(k, { at: now() + ms, value: v }); if (cache.size > 8000) cache.delete(cache.keys().next().value); return v; };
  const fresh = k => { const c = cache.get(k); return c && c.at > now() ? c.value : undefined; };
  // Found songs stay for a week, also over a restart: free use of Openverse has a small limit for one day, and all users share it.
  const file = dir && path.join(dir, 'music-cache.json'); const lists = new Map();   // "s:<words>:<page>" -> { at, value }
  if (file) try { for (const [k, c] of Object.entries(JSON.parse(fs.readFileSync(file, 'utf8')))) { lists.set(k, c); for (const x of c.value.items) keep('t:' + x.id, x, WEEK); } } catch { /* first start */ }
  function keepList(k, v) {
    lists.delete(k); lists.set(k, { at: now(), value: v }); while (lists.size > 300) lists.delete(lists.keys().next().value);
    if (file) try { fs.writeFileSync(file + '.tmp', JSON.stringify(Object.fromEntries(lists))); fs.renameSync(file + '.tmp', file); } catch (e) { console.error('[music] save:', e.message); }
    return v;
  }
  let token = null;
  // Openverse answers about one request per second for free users: every call waits its turn (one at a time, 1.1 s apart)
  let queue = Promise.resolve();
  let last = 0;
  const gap = Number(env.OPENVERSE_GAP_MS ?? 1100);
  const call = (url, opts) => {
    const run = queue.then(async () => {
      const wait = last + gap - now();
      if (wait > 0) await new Promise(r => setTimeout(r, wait));
      try { return await doFetch(url, opts); } finally { last = now(); }
    });
    queue = run.catch(() => {});
    return run;
  };

  async function auth() {
    if (!env.OPENVERSE_CLIENT_ID || !env.OPENVERSE_CLIENT_SECRET) return {};
    if (token && token.until > now()) return { authorization: `Bearer ${token.value}` };
    try {
      const r = await doFetch(`${API}/auth_tokens/token/`, {
        method: 'POST', headers: { 'content-type': 'application/x-www-form-urlencoded' },
        body: new URLSearchParams({ grant_type: 'client_credentials', client_id: env.OPENVERSE_CLIENT_ID, client_secret: env.OPENVERSE_CLIENT_SECRET }),
        signal: AbortSignal.timeout(15000),
      });
      const j = await r.json();
      if (j.access_token) token = { value: j.access_token, until: now() + (Number(j.expires_in) || 3600) * 900 };
    } catch { token = null; }
    return token ? { authorization: `Bearer ${token.value}` } : {};
  }

  const item = a => {
    const license = String(a.license || '').toLowerCase();
    if (!OK_LICENSES.has(license) || !a.url || !/^https:\/\//.test(a.url)) return null;
    const artist = String(a.creator || '').trim() || 'Unknown artist';
    const title = String(a.title || '').trim() || 'Untitled';
    const lic = license === 'by' ? `CC BY ${a.license_version || ''}`.trim() : license === 'cc0' ? 'CC0' : 'Public domain';
    return {
      id: 'ov:' + a.id, title, artist, url: a.url, ms: Number(a.duration) || 0,
      license: lic, licenseUrl: a.license_url || '', page: a.foreign_landing_url || '',
      thumb: a.thumbnail || '', source: a.source || a.provider || '',
      // what the app writes as the video's sound line (names the artist: what CC BY asks for)
      by: `${title} · ${artist} (${lic})`,
    };
  };

  async function search(q, page = 1) {
    q = String(q || '').trim().slice(0, 60) || 'music';
    page = Math.max(1, Math.min(10, Number(page) || 1));
    const key = `s:${q.toLowerCase()}:${page}`;
    const hit = lists.get(key);
    if (hit && now() - hit.at < WEEK) return hit.value;
    try { return await ask(q, page, key); } catch (e) { if (hit) return hit.value; throw e; }   // busy or not reachable: the older list is still good
  }
  async function ask(q, page, key) {
    // strict first (music, mp3), then looser: some songs have no category or come as .ogg. The licence rule never loosens.
    const tries = [{ category: 'music' }, {}];
    let items = [], j = {};
    for (const extra of tries) {
      const qs = new URLSearchParams({ q, license: 'cc0,by,pdm', mature: 'false', page_size: '20', page: String(page), ...extra });
      const r = await call(`${API}/audio/?${qs}`, {
        headers: { accept: 'application/json', 'user-agent': 'ClipVerse/1.0 (+https://policy.clipverse.click)', ...(await auth()) },
        signal: AbortSignal.timeout(20000),
      });
      if (r.status === 429) { if (items.length) break; throw Object.assign(new Error('Music library is busy. Try again in a few seconds.'), { status: 429 }); }
      if (!r.ok) throw Object.assign(new Error(`Music library error (${r.status})`), { status: 502 });
      j = await r.json();
      items = (j.results || []).map(item).filter(Boolean).filter(x => !x.ms || (x.ms >= 15000 && x.ms <= 900000));
      console.log(`[music] "${q}" ${JSON.stringify(extra)}: ${(j.results || []).length} found, ${items.length} usable`);
      if (items.length) break;
    }
    for (const x of items) keep('t:' + x.id, x, WEEK);
    return keepList(key, { items, page, more: (j.page_count || 0) > page });
  }

  /** Is this sound id one of our safe tracks? true / false, or null when Openverse could not be asked (try later). */
  async function isSafe(soundId) {
    if (!/^ov:[0-9a-f-]{20,40}$/i.test(String(soundId || ''))) return false;
    const known = fresh('t:' + soundId);
    if (known) return true;
    const ok = fresh('v:' + soundId);
    if (ok !== undefined) return ok;
    try {
      const r = await call(`${API}/audio/${soundId.slice(3)}/`, { headers: { accept: 'application/json', 'user-agent': 'ClipVerse/1.0 (+https://policy.clipverse.click)', ...(await auth()) }, signal: AbortSignal.timeout(15000) });
      if (!r.ok) return r.status === 404 ? keep('v:' + soundId, false, 24 * 3600_000) : null; // other errors: unsure, ask again later
      return keep('v:' + soundId, item(await r.json()) !== null, 7 * 24 * 3600_000);
    } catch {
      return null;
    }
  }

  /** gets the lists of the moods one after the other, so a tap on a mood never waits; returns the next one that is missing */
  const missing = () => MOODS.find(m => { const c = lists.get(`s:${m}:1`); return !c || now() - c.at > WEEK - 24 * 3600_000; });

  return { search, isSafe, missing };
}
