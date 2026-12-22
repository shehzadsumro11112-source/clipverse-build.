// Puts a video back on ClipVerse after the copyright check took it away (when the check was wrong).
//   node tools/restore.js <videoId>
import 'dotenv/config';
import fs from 'node:fs';
import admin from 'firebase-admin';

const id = process.argv[2];
if (!id) { console.log('Usage: node tools/restore.js <videoId>'); process.exit(1); }
admin.initializeApp({ credential: admin.credential.cert(JSON.parse(fs.readFileSync(process.env.FIREBASE_SERVICE_ACCOUNT_FILE, 'utf8'))) });
const db = admin.firestore();
for (const from of ['videos_hidden', 'videos_removed']) {
  const ref = db.collection(from).doc(id);
  const snap = await ref.get();
  if (!snap.exists) continue;
  const { cr, crAt, ...data } = snap.data();
  await db.collection('videos').doc(id).set({ ...data, crOk: true });
  await ref.delete();
  console.log(`RESTORED ${id} (was in ${from}: ${cr?.reason || ''})`);
  process.exit(0);
}
console.log(`NOT FOUND: ${id} is not hidden or removed.`);
process.exit(1);
