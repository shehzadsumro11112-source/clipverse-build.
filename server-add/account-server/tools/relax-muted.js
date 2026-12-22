// Gives the sound back to every muted video whose song Gemini could not name (or was less than 90% sure about).
// Videos with a named famous song stay muted. Prints both lists.   node tools/relax-muted.js
import 'dotenv/config';
import fs from 'node:fs';
import admin from 'firebase-admin';

admin.initializeApp({ credential: admin.credential.cert(JSON.parse(fs.readFileSync(process.env.FIREBASE_SERVICE_ACCOUNT_FILE, 'utf8'))) });
const db = admin.firestore();
const snap = await db.collection('videos').where('crMuted', '==', true).get();
let back = 0, kept = 0;
for (const d of snap.docs) {
  const m = d.get('crMusic') || {};
  const song = String(m.song || '').trim();
  if (song.length >= 3 && Number(m.confidence) >= 0.9) {
    kept++;
    console.log(`STILL MUTED  ${d.id}  ${song}`);
  } else {
    await d.ref.update({ crMuted: false, crMusic: admin.firestore.FieldValue.delete() });
    back++;
  }
}
console.log(`SOUND BACK: ${back} videos | still muted (named song): ${kept}`);
process.exit(0);
