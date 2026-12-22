// Gives a video its sound back after the music check muted it (when the check was wrong).
//   node tools/unmute.js <videoId>
import 'dotenv/config';
import fs from 'node:fs';
import admin from 'firebase-admin';

const id = process.argv[2];
if (!id) { console.log('Usage: node tools/unmute.js <videoId>'); process.exit(1); }
admin.initializeApp({ credential: admin.credential.cert(JSON.parse(fs.readFileSync(process.env.FIREBASE_SERVICE_ACCOUNT_FILE, 'utf8'))) });
const ref = admin.firestore().collection('videos').doc(id);
const snap = await ref.get();
if (!snap.exists) { console.log(`NOT FOUND: ${id}`); process.exit(1); }
await ref.update({ crMuted: false, crMusicOk: true, crMusic: admin.firestore.FieldValue.delete() });
console.log(`SOUND BACK ON: ${id}`);
process.exit(0);
