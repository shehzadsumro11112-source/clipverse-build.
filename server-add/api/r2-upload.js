// ClipVerse video upload to Cloudflare R2: /api/r2-upload  (website repo: api/r2-upload.js, no npm packages needed)
//   GET                         -> { ready, missing: [names] }   (setup check, never shows values)
//   POST { idToken, size }      -> { uploadUrl, publicUrl }      (the app then PUTs the mp4 to uploadUrl)
// Vercel env: R2_ACCOUNT_ID, R2_BUCKET, R2_PUBLIC_URL, R2_ACCESS_KEY_ID, R2_SECRET_ACCESS_KEY, FIREBASE_API_KEY
const crypto = require('crypto');

const NAMES = ['R2_ACCOUNT_ID', 'R2_BUCKET', 'R2_PUBLIC_URL', 'R2_ACCESS_KEY_ID', 'R2_SECRET_ACCESS_KEY'];
const WEB_KEY = 'AIzaSyDTojXopKRBdTGrTPzCXzpjvKIgeSdEBMo'; // public web key, same as mux-upload.js
const MAX = 1024 * 1024 * 1024; // 1 GB
const clean = v => String(v || '').replace(/^[\s\[\]"']+|[\s\[\]"']+$/g, '');
const sha = s => crypto.createHash('sha256').update(s).digest('hex');
const hmac = (k, s) => crypto.createHmac('sha256', k).update(s).digest();
const enc = s => encodeURIComponent(s).replace(/[!'()*]/g, c => '%' + c.charCodeAt(0).toString(16).toUpperCase());

// AWS Signature V4 link for one PUT; the size and type are signed, so nothing else can be sent with it
function presign(c, key, size, now = new Date()) {
  const host = c.R2_ACCOUNT_ID + '.r2.cloudflarestorage.com';
  const amz = now.toISOString().replace(/[-:]|\.\d{3}/g, '');
  const day = amz.slice(0, 8);
  const scope = day + '/auto/s3/aws4_request';
  const path = '/' + [c.R2_BUCKET, ...key.split('/')].map(enc).join('/');
  const signed = 'content-length;content-type;host';
  const q = {
    'X-Amz-Algorithm': 'AWS4-HMAC-SHA256',
    'X-Amz-Credential': c.R2_ACCESS_KEY_ID + '/' + scope,
    'X-Amz-Date': amz,
    'X-Amz-Expires': '3600',
    'X-Amz-SignedHeaders': signed
  };
  const query = Object.keys(q).sort().map(k => enc(k) + '=' + enc(q[k])).join('&');
  const canonical = ['PUT', path, query,
    'content-length:' + size + '\ncontent-type:video/mp4\nhost:' + host + '\n',
    signed, 'UNSIGNED-PAYLOAD'].join('\n');
  const toSign = ['AWS4-HMAC-SHA256', amz, scope, sha(canonical)].join('\n');
  const sk = hmac(hmac(hmac(hmac('AWS4' + c.R2_SECRET_ACCESS_KEY, day), 'auto'), 's3'), 'aws4_request');
  return 'https://' + host + path + '?' + query + '&X-Amz-Signature=' + hmac(sk, toSign).toString('hex');
}

async function firebaseUid(token) {
  for (const k of [clean(process.env.FIREBASE_API_KEY), WEB_KEY].filter(Boolean)) {
    const r = await fetch('https://identitytoolkit.googleapis.com/v1/accounts:lookup?key=' + k, {
      method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ idToken: token })
    });
    if (!r.ok) continue;
    const j = await r.json().catch(() => ({}));
    const id = (((j.users || [])[0]) || {}).localId;
    if (id) return id;
  }
  return '';
}

module.exports = async (req, res) => {
  res.setHeader('Access-Control-Allow-Origin', '*');
  res.setHeader('Access-Control-Allow-Headers', 'Authorization, Content-Type');
  res.setHeader('Cache-Control', 'no-store');
  if (req.method === 'OPTIONS') return res.status(204).end();
  const c = {};
  NAMES.forEach(n => { c[n] = clean(process.env[n]); });
  const missing = NAMES.filter(n => !c[n]);
  if (req.method === 'GET') return res.status(200).json({ ready: !missing.length, missing });
  if (req.method !== 'POST') return res.status(405).json({ error: true, message: 'POST or GET only' });
  if (missing.length) return res.status(500).json({ error: true, message: 'Server is missing ' + missing.join(', ') });
  try {
    const body = typeof req.body === 'string' ? JSON.parse(req.body) : (req.body || {});
    const token = body.idToken || (req.headers.authorization || '').replace(/^Bearer\s+/i, '');
    const uid = token ? await firebaseUid(token) : '';
    if (!uid) return res.status(401).json({ error: true, message: 'Please log in again' });
    const size = Number(body.size);
    if (!Number.isInteger(size) || size <= 0 || size > MAX) return res.status(413).json({ error: true, message: 'The video must be smaller than 1 GB' });
    const key = 'videos/' + uid.replace(/[^A-Za-z0-9_-]/g, '') + '/' + Date.now() + '-' + crypto.randomBytes(6).toString('hex') + '.mp4';
    return res.status(200).json({
      uploadUrl: presign(c, key, size),
      publicUrl: c.R2_PUBLIC_URL.replace(/\/+$/, '') + '/' + key
    });
  } catch (e) {
    return res.status(500).json({ error: true, message: 'Upload server failed' });
  }
};
module.exports.presign = presign;
