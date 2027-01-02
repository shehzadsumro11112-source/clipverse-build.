// The copyright check became softer in January 2027. This puts the videos back that it had taken away only because of the
// watermark of another app, or without being very sure (less than 90%). Films, music videos and broadcasts stay away,
// and so does everything that was taken away in the Admin Panel.
//   node tools/relax-hidden.js          only shows them
//   node tools/relax-hidden.js --back   puts them back
import 'dotenv/config';
import fs from 'node:fs';
import admin from 'firebase-admin';

const back = process.argv.includes('--back');
admin.initializeApp({ credential: admin.credential.cert(JSON.parse(fs.readFileSync(process.env.FIREBASE_SERVICE_ACCOUNT_FILE, 'utf8'))) });
const db = admin.firestore();
let soft = 0, kept = 0;
for (const from of ['videos_hidden', 'videos_removed']) {
  for (const d of (await db.collection(from).get()).docs) {
    const { cr, crAt, ...data } = d.data();
    const auto = cr && ['film_tv', 'music_video', 'sports', 'news', 'other_app'].includes(cr.kind);
    if (!auto || !(cr.kind === 'other_app' || Number(cr.confidence) < 0.9)) { kept++; continue; }
    soft++;
    console.log(`${back ? 'BACK' : 'CAN COME BACK'}  ${d.id}  ${String(data.title || data.caption || '').slice(0, 40)}  (${cr.kind}: ${cr.reason || ''})`);
    if (back) {
      const b = db.batch();
      b.set(db.collection('videos').doc(d.id), { ...data, crOk: true });
      b.delete(d.ref);
      await b.commit();
    }
  }
}
console.log(back ? `PUT BACK: ${soft} videos | still away: ${kept}` : `CAN COME BACK: ${soft} videos | stay away: ${kept}${soft ? '   (to put them back: node tools/relax-hidden.js --back)' : ''}`);
process.exit(0);
