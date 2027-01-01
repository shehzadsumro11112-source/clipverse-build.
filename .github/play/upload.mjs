// Puts a finished ClipVerse release (AAB) on Google Play through Google's own Play Developer API.
// Runs only in the workflow play-upload.yml. No password, no key file: GitHub proves "I am this project, branch play"
// and Google answers with a pass that is valid for one hour (Workload Identity Federation).
//   release.json: { "run": 123, "track": "production" | "internal" | ..., "status": "check" | "draft" | "completed", "name": "5.2.0", "notes": "..." }
//     check = only look (login, permission, what is on Play now), changes nothing;  draft = waits in Play Console;  completed = goes to Google's review
//     "store": true = the words of the store page (store.txt: line 1 the name, line 2 the short text, after --- the long one) go with this release
//   google.json:  { "projectNumber": "...", "serviceAccount": "...@....iam.gserviceaccount.com" }
import fs from 'node:fs';
import path from 'node:path';
import { pathToFileURL } from 'node:url';

const PKG = 'com.clipverse.app';
const env = process.env;
const host = h => (env.PLAY_TEST_BASE ? `${env.PLAY_TEST_BASE}/${h}` : `https://${h}`);     // tests answer in place of Google

class Stop extends Error {}

async function ask(what, url, { method = 'GET', headers = {}, json, body } = {}) {
  const r = await fetch(url, { method, headers: { ...headers, ...(json ? { 'content-type': 'application/json' } : {}) }, body: json ? JSON.stringify(json) : body, ...(body ? { duplex: 'half' } : {}) });
  const text = await r.text();
  let j = null; try { j = text ? JSON.parse(text) : {}; } catch { /* no JSON */ }
  if (!r.ok) {
    const msg = j?.error?.message || j?.error_description || text.slice(0, 300);
    throw Object.assign(new Error(`${what}: HTTP ${r.status} ${msg}`), { status: r.status, msg: String(msg) });
  }
  return j;
}

/** GitHub's proof -> Google's pass for the helper account. Nothing secret is stored anywhere. */
export async function login(google) {
  if (!google?.projectNumber || !google?.serviceAccount) throw new Stop('The Google side is not set up yet (google.json is empty). See .github/play/setup.sh');
  if (!env.ACTIONS_ID_TOKEN_REQUEST_URL) throw new Stop('This only runs inside the GitHub workflow (permission id-token: write).');
  const provider = `projects/${google.projectNumber}/locations/global/workloadIdentityPools/github/providers/clipverse`;
  const id = await ask('GitHub proof', `${env.ACTIONS_ID_TOKEN_REQUEST_URL}&audience=${encodeURIComponent(`https://iam.googleapis.com/${provider}`)}`, { headers: { authorization: `bearer ${env.ACTIONS_ID_TOKEN_REQUEST_TOKEN}` } });
  let sts;
  try {
    sts = await ask('Google login', `${host('sts.googleapis.com')}/v1/token`, { method: 'POST', json: {
      audience: `//iam.googleapis.com/${provider}`, grantType: 'urn:ietf:params:oauth:grant-type:token-exchange', requestedTokenType: 'urn:ietf:params:oauth:token-type:access_token',
      scope: 'https://www.googleapis.com/auth/cloud-platform', subjectTokenType: 'urn:ietf:params:oauth:token-type:jwt', subjectToken: id.value } });
  } catch (e) { throw new Stop(`${e.message}\n-> Google does not know this GitHub project yet: run .github/play/setup.sh in Cloud Shell once (or wait 5 minutes after it).`); }
  try {
    const t = await ask('Pass for the helper account', `${host('iamcredentials.googleapis.com')}/v1/projects/-/serviceAccounts/${google.serviceAccount}:generateAccessToken`, {
      method: 'POST', headers: { authorization: `Bearer ${sts.access_token}` }, json: { scope: ['https://www.googleapis.com/auth/androidpublisher'], lifetime: '3600s' } });
    return t.accessToken;
  } catch (e) { throw new Stop(`${e.message}\n-> The helper account does not trust this project yet: run .github/play/setup.sh again (or wait 5 minutes after it).`); }
}

const apiOf = () => `${host('androidpublisher.googleapis.com')}/androidpublisher/v3/applications/${PKG}`;

async function openEdit(auth) {
  try { return await ask('Open an edit', `${apiOf()}/edits`, { method: 'POST', headers: auth, json: {} }); } catch (e) {
    if (e.status === 401 || e.status === 403) throw new Stop(`${e.message}\n-> In Play Console: Users and permissions > Invite new users > the helper's email > App permissions > ClipVerse > "Release to production, exclude devices, and use Play App Signing". It can take a while until Google accepts it.`);
    throw e;
  }
}

/** Only looks: may this project release, and what is on Google Play now? Nothing is changed. */
export async function look({ token, log = console.log }) {
  const auth = { authorization: `Bearer ${token}` };
  const edit = await openEdit(auth);
  const base = `${apiOf()}/edits/${edit.id}`;
  try {
    const { tracks = [] } = await ask('Read the tracks', `${base}/tracks`, { headers: auth });
    for (const t of tracks) for (const r of t.releases || []) log(`${t.track}: ${r.name || '(no name)'} [${(r.versionCodes || []).join(',')}] ${r.status}`);
    const { bundles = [] } = await ask('Uploaded versions', `${base}/bundles`, { headers: auth });
    const newest = Math.max(0, ...bundles.map(b => b.versionCode));
    log(`newest version on Play: ${newest || 'none'}`);
    return { tracks, newest };
  } finally { await ask('Close the edit', base, { method: 'DELETE', headers: auth }).catch(() => {}); }
}

/** store.txt -> { title, shortDescription, fullDescription }, with Google's limits */
export function storeWords(text) {
  const [head, ...rest] = text.replace(/\r/g, '').split('\n---\n'); const full = rest.join('\n---\n').trim(); const [title = '', short = ''] = head.trim().split('\n').map(x => x.trim());
  if (!title || title.length > 30) throw new Stop(`Name on the store page: 1 to 30 letters, this is ${title.length}`);
  if (!short || short.length > 80) throw new Stop(`Short description: 1 to 80 letters, this is ${short.length}`);
  if (!full || full.length > 4000) throw new Stop(`Full description: 1 to 4000 letters, this is ${full.length}`);
  return { title, shortDescription: short, fullDescription: full };
}

/**
 * Only looks: what does the store page say now, and may this project change its words? The same words are written into an edit that is
 * thrown away afterwards, so nothing on Google Play changes.
 */
export async function storePage({ token, log = console.log }) {
  const auth = { authorization: `Bearer ${token}` };
  const edit = await openEdit(auth);
  const base = `${apiOf()}/edits/${edit.id}`;
  try {
    const { listings = [] } = await ask('Store texts', `${base}/listings`, { headers: auth });
    for (const l of listings) log(`store page ${l.language}: "${l.title}" | ${l.shortDescription} | ${String(l.fullDescription || '').replace(/\s*\n+\s*/g, ' / ').slice(0, 700)}`);
    const l = listings[0]; if (!l) return { listings, may: false };
    try { await ask('Try the store texts', `${base}/listings/${l.language}`, { method: 'PUT', headers: auth, json: l }); log('store texts: this project MAY change them'); return { listings, may: true }; } catch (e) {
      log(`store texts: may NOT be changed from here (${e.message}). Play Console: Users and permissions > the helper > "Manage store presence"`); return { listings, may: false };
    }
  } finally { await ask('Close the edit', base, { method: 'DELETE', headers: auth }).catch(() => {}); }
}

/**
 * Only looks: takes one small part of the app exactly as Google Play gives it to phones. It shows with which key Google signs ClipVerse
 * ("Continue with Google" works only when this key is known in Firebase). Nothing is changed.
 */
export async function fromPlay({ token, version, file, log = console.log }) {
  const auth = { authorization: `Bearer ${token}` };
  const { generatedApks = [] } = await ask('Apps made by Play', `${apiOf()}/generatedApks/${version}`, { headers: auth });
  const g = generatedApks[0]; if (!g) throw new Error('Play has made no app of this version yet');
  log(`Play signs version ${version} with SHA-256 ${g.certificateSha256Hash}`);
  const parts = [...(g.generatedSplitApks || []), ...(g.generatedStandaloneApks || [])].map(x => x.downloadId).concat(g.generatedUniversalApk?.downloadId || []).filter(Boolean);
  // a language part is only a few KB and has the same signature
  let best = null;
  for (const id of (g.generatedSplitApks || []).filter(x => x.splitId && /^config\.[a-z]{2}$/.test(x.splitId)).map(x => x.downloadId).concat(parts).slice(0, 1)) {
    const r = await fetch(`${apiOf()}/generatedApks/${version}/downloads/${id}:download?alt=media`, { headers: auth });
    if (!r.ok) throw new Error(`Take the app from Play: HTTP ${r.status} ${(await r.text()).slice(0, 200)}`);
    fs.writeFileSync(file, Buffer.from(await r.arrayBuffer())); best = file;
  }
  return best;
}

export async function publish({ token, aab, release, log = console.log }) {
  const { track, status, name, notes } = release;
  if (!['draft', 'completed'].includes(status)) throw new Stop(`status must be draft or completed, not "${status}"`);
  if (!/^[a-z][\w:-]{2,60}$/i.test(track || '')) throw new Stop('track is missing (production, internal ...)');
  if (!name || name.length > 50) throw new Stop('The release name is missing or longer than 50 letters');
  if (!notes || notes.length > 500) throw new Stop(`Release notes: 1 to 500 letters, these are ${notes?.length || 0}`);
  const auth = { authorization: `Bearer ${token}` };
  const api = apiOf();
  const edit = await openEdit(auth);
  const base = `${api}/edits/${edit.id}`;
  try {
    const before = await ask('Read the track', `${base}/tracks/${track}`, { headers: auth }).catch(e => { if (e.status === 404) return { releases: [] }; throw e; });
    for (const r of before.releases || []) log(`now on ${track}: ${r.name || '(no name)'} [${(r.versionCodes || []).join(',')}] ${r.status}`);
    // the notes go into the language of the store page
    const lang = (await ask('Store page', `${base}/details`, { headers: auth })).defaultLanguage || 'en-US';
    let code;
    try {
      const b = await ask('Upload the AAB', `${host('androidpublisher.googleapis.com')}/upload/androidpublisher/v3/applications/${PKG}/edits/${edit.id}/bundles?uploadType=media`, {
        method: 'POST', headers: { ...auth, 'content-type': 'application/octet-stream', 'content-length': String(fs.statSync(aab).size) }, body: fs.createReadStream(aab) });
      code = b.versionCode;
    } catch (e) {
      // it was uploaded by hand before: use that one
      const m = /version code (\d+) has already been used/i.exec(e.msg || '');
      const have = m && (await ask('Uploaded versions', `${base}/bundles`, { headers: auth })).bundles?.some(b => b.versionCode === Number(m[1]));
      if (!have) throw e;
      code = Number(m[1]); log(`version ${code} is already on Play, using it`);
    }
    const max = Math.max(0, ...(before.releases || []).flatMap(r => r.status === 'draft' ? [] : (r.versionCodes || []).map(Number)));
    if (code <= max) throw new Stop(`Version ${code} is not newer than ${max}, which is on ${track} already.`);
    await ask('Put it on the track', `${base}/tracks/${track}`, { method: 'PUT', headers: auth, json: { track, releases: [{ name, versionCodes: [String(code)], status, releaseNotes: [{ language: lang, text: notes }] }] } });
    // the words of the store page go with the release; without the permission for it the release goes out alone
    let store = false;
    if (release.words) {
      try {
        const now = await ask('Store text', `${base}/listings/${lang}`, { headers: auth });
        await ask('New store text', `${base}/listings/${lang}`, { method: 'PUT', headers: auth, json: { language: lang, title: now.title, ...(now.video ? { video: now.video } : {}), ...release.words } }); store = true;
      } catch (e) { log(`the store text stays as it was (${e.message})`); }
    }
    let review = true;
    try { await ask('Send', `${base}:commit`, { method: 'POST', headers: auth }); } catch (e) {
      if (!/changesNotSentForReview/i.test(e.msg || '')) throw e;
      await ask('Send', `${base}:commit?changesNotSentForReview=true`, { method: 'POST', headers: auth }); review = false;
    }
    return { code, track, status, lang, review, store };
  } catch (e) {
    // nothing half-done stays behind
    await ask('Close the edit', base, { method: 'DELETE', headers: auth }).catch(() => {});
    throw e;
  }
}

/** Only the words of the store page, no new app version. (status "store" in release.json) */
export async function publishStore({ token, words, log = console.log }) {
  const auth = { authorization: `Bearer ${token}` };
  const edit = await openEdit(auth);
  const base = `${apiOf()}/edits/${edit.id}`;
  try {
    const lang = (await ask('Store page', `${base}/details`, { headers: auth })).defaultLanguage || 'en-US';
    const now = await ask('Store text', `${base}/listings/${lang}`, { headers: auth });
    log(`before: "${now.title}" | ${now.shortDescription}`);
    await ask('New store text', `${base}/listings/${lang}`, { method: 'PUT', headers: auth, json: { language: lang, ...(now.video ? { video: now.video } : {}), ...words } });
    let review = true;
    try { await ask('Send', `${base}:commit`, { method: 'POST', headers: auth }); } catch (e) {
      if (!/changesNotSentForReview/i.test(e.msg || '')) throw e;
      await ask('Send', `${base}:commit?changesNotSentForReview=true`, { method: 'POST', headers: auth }); review = false;
    }
    log(`after: "${words.title}" | ${words.shortDescription}`);
    return { lang, review };
  } catch (e) { await ask('Close the edit', base, { method: 'DELETE', headers: auth }).catch(() => {}); throw e; }
}

async function main() {
  const dir = path.dirname(new URL(import.meta.url).pathname);
  const read = f => JSON.parse(fs.readFileSync(path.join(dir, f), 'utf8'));
  const release = read('release.json');
  const aab = process.argv[2];
  const only = release.status === 'check'; const words = release.status === 'store';
  if (!only && !words && (!aab || !fs.existsSync(aab))) throw new Stop('The AAB of the release build was not found');
  const token = await login(read('google.json'));
  if (env.GITHUB_ACTIONS) console.log(`::add-mask::${token}`);
  console.log('LOGIN: Google knows this project');
  if (only) {
    const { tracks } = await look({ token }); console.log('PLAY CHECK: allowed to release ClipVerse');
    await storePage({ token }).catch(e => console.log(`(${e.message})`));
    const live = Math.max(0, ...tracks.filter(t => t.track === 'production').flatMap(t => t.releases || []).flatMap(r => (r.versionCodes || []).map(Number)));
    if (live && process.argv[2]) await fromPlay({ token, version: live, file: process.argv[2] }).catch(e => console.log(`(${e.message})`));
    return;
  }
  if (words) { const r = await publishStore({ token, words: storeWords(fs.readFileSync(path.join(dir, 'store.txt'), 'utf8')) }); console.log(`STORE PAGE: new words for ${r.lang}${r.review ? ', sent to Google for review' : '. In Play Console: Publishing overview > Send for review'}`); return; }
  const r = await publish({ token, aab, release: { ...release, words: release.store === true ? storeWords(fs.readFileSync(path.join(dir, 'store.txt'), 'utf8')) : null } });
  if (release.store === true) console.log(`STORE TEXT: ${r.store ? 'the new words go with this release' : 'NOT changed'}`);
  console.log(`PLAY UPLOAD: version ${r.code} "${release.name}" is on ${r.track} as ${r.status}${r.status === 'completed' ? (r.review ? ' and was sent to Google for review' : '. In Play Console: Publishing overview > Send for review') : '. In Play Console: open the draft and roll it out'}`);
}

if (process.argv[1] && import.meta.url === pathToFileURL(process.argv[1]).href) main().catch(e => { console.error(`STOPPED: ${e.message}`); process.exit(1); });
