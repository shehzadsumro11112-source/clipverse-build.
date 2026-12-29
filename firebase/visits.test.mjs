import fs from 'node:fs';
import { initializeTestEnvironment } from '@firebase/rules-unit-testing';
import { doc, collection, getDocs, getDoc, setDoc, deleteDoc, query, orderBy, limit, Timestamp, setLogLevel } from 'firebase/firestore';
setLogLevel('silent');
const env = await initializeTestEnvironment({ projectId: 'clip-visit', firestore: { rules: fs.readFileSync('firestore.rules', 'utf8'), host: '127.0.0.1', port: 8089 } });
const db = uid => (uid ? env.authenticatedContext(uid) : env.unauthenticatedContext()).firestore();
await env.withSecurityRulesDisabled(async x => { const d = x.firestore(); await setDoc(doc(d, 'users/boss'), { admin: true }); await setDoc(doc(d, 'users/ali'), { name: 'Ali' }); await setDoc(doc(d, 'reports/ali_v1'), { vid: 'v1', by: 'ali', reason: 'Other', createdAt: Timestamp.now() }); await setDoc(doc(d, 'videos/v1'), { uid: 'hina' }); });
const one = (more = {}) => ({ device: 'a'.repeat(32), uid: '', guest: true, country: 'PK', model: 'X', app: '5.10.0', day: '20261229', last: Timestamp.now(), ...more }); const id = 'a'.repeat(32) + '_20261229';
const ok = {
  'a visit as the old app writes it': () => setDoc(doc(db(), 'visits/' + id), one(), { merge: true }),
  'and then where the person came from': () => setDoc(doc(db(), 'visits/' + id), { from: 'facebook' }, { merge: true }),
  'the next visit of the day keeps it': () => setDoc(doc(db(), 'visits/' + id), one(), { merge: true }),
  'an admin reads visits and reports': async () => { const d = db('boss'); const s = await getDocs(query(collection(d, 'visits'), orderBy('last', 'desc'), limit(30))); if (s.docs[0].data().from !== 'facebook') throw new Error('lost'); await getDocs(query(collection(d, 'reports'), orderBy('createdAt', 'desc'), limit(60))); },
  'an admin finishes a report': () => deleteDoc(doc(db('boss'), 'reports/ali_v1')),
};
const no = {
  'a long word': () => setDoc(doc(db(), 'visits/' + id), { from: 'x'.repeat(25) }, { merge: true }), 'a number': () => setDoc(doc(db(), 'visits/' + id), { from: 5 }, { merge: true }),
  'something else': () => setDoc(doc(db(), 'visits/' + id), { name: 'x' }, { merge: true }), 'a member reads visits': () => getDocs(collection(db('ali'), 'visits')), 'a member reads reports': () => getDocs(collection(db('ali'), 'reports')),
  'a member takes a video of others away': () => deleteDoc(doc(db('ali'), 'videos/v1')), 'a member looks at removed videos': () => getDoc(doc(db('ali'), 'videos_removed/v1')), 'an admin app reads them only through the server': () => getDoc(doc(db('boss'), 'videos_removed/v1')),
  'nobody makes a note in the name of ClipVerse': () => setDoc(doc(db('ali'), 'notifications/n1'), { to: 'hina', from: 'ali', fromName: 'ClipVerse', type: 'admin', text: 'x' }),
};
let bad = 0; for (const [k, f] of Object.entries(ok)) try { await f(); console.log('ok   ', k); } catch (e) { bad++; console.log('WRONG', k, String(e.code || e.message)); }
for (const [k, f] of Object.entries(no)) try { await f(); bad++; console.log('WRONG (allowed)', k); } catch (e) { console.log('ok no', k, e.code); }
console.log(bad ? `${bad} WRONG` : 'ALL RIGHT'); await env.cleanup(); process.exit(bad ? 1 : 0);
