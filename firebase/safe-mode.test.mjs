import fs from 'node:fs';
import { initializeTestEnvironment } from '@firebase/rules-unit-testing';
import { doc, collection, getDoc, getDocs, setDoc, addDoc, updateDoc, deleteDoc, query, where, limit, writeBatch, runTransaction, arrayUnion, arrayRemove, increment, serverTimestamp, Timestamp, setLogLevel } from 'firebase/firestore';
setLogLevel('silent');
const env = await initializeTestEnvironment({ projectId: 'clip-safe', firestore: { rules: fs.readFileSync('firestore.rules', 'utf8'), host: '127.0.0.1', port: 8089 } });
const db = uid => (uid ? env.authenticatedContext(uid) : env.unauthenticatedContext()).firestore();
const vid = (uid, more = {}) => ({ url: 'https://x/n.mp4', caption: 'c', user: uid, uid, type: 'short', duration: 12, views: 0, likedBy: [], comments: [], createdAt: serverTimestamp(), ...more });
const seed = () => env.withSecurityRulesDisabled(async x => { const d = x.firestore();
  await setDoc(doc(d, 'users/hina'), { name: 'Hina', following: [] }); await setDoc(doc(d, 'users_private/hina'), { blocked: ['creep'] });
  await setDoc(doc(d, 'users/sara'), { name: 'Sara', following: ['hina'] }); await setDoc(doc(d, 'users/creep'), { name: 'X', following: ['hina'] }); await setDoc(doc(d, 'users/ali'), { name: 'Ali', following: [] });
  await setDoc(doc(d, 'users/boss'), { name: 'Boss', admin: true }); await setDoc(doc(d, 'users/nolist'), { name: 'Old account' });
  for (const [id, c] of [['open', 'all'], ['fol', 'followers'], ['off', 'off']]) await setDoc(doc(d, 'videos/' + id), vid('hina', { cmt: c, createdAt: Timestamp.now(), comments: [{ uid: 'ali', user: 'Ali', text: 'a', time: 1 }] }));
  await setDoc(doc(d, 'videos/old'), vid('hina', { createdAt: Timestamp.now() }));
  await setDoc(doc(d, 'users/hina/followers_videos/f1'), vid('hina', { views: 3, likedBy: ['sara'], createdAt: Timestamp.now() })); await setDoc(doc(d, 'users/hina/followers_videos/foff'), vid('hina', { cmt: 'off', createdAt: Timestamp.now() }));
  await setDoc(doc(d, 'users/hina/only_me_videos/m1'), vid('hina', { createdAt: Timestamp.now() })); });
const say = (d, p, uid) => updateDoc(doc(d, p), { comments: arrayUnion({ uid, user: uid, text: 'hi', time: 9 }) });
const move = async (from, to, more = {}) => { const d = db('hina'); const s = await getDoc(doc(d, from)); const b = writeBatch(d); b.set(doc(d, to), { ...s.data(), monetized: false, ...more }); b.delete(doc(d, from)); await b.commit(); };
const F = 'users/hina/followers_videos', M = 'users/hina/only_me_videos';
const ok = {
  'hina posts for followers': () => addDoc(collection(db('hina'), F), vid('hina', { cmt: 'followers', noDuet: true })),
  'hina posts only for herself': () => addDoc(collection(db('hina'), M), vid('hina')),
  'hina sees both lists': async () => { await getDocs(query(collection(db('hina'), F), limit(100))); await getDocs(query(collection(db('hina'), M), limit(100))); },
  'a follower sees the list': () => getDocs(query(collection(db('sara'), F), limit(100))),
  'a follower opens one video': () => getDoc(doc(db('sara'), F + '/f1')),
  'a follower likes, unlikes, comments, views': async () => { const d = db('sara'), r = doc(d, F + '/f1'); await updateDoc(r, { likedBy: arrayRemove('sara') }); await updateDoc(r, { likedBy: arrayUnion('sara') }); await say(d, F + '/f1', 'sara'); await updateDoc(r, { views: increment(1) }); },
  'an admin can look at a reported follower video': () => getDoc(doc(db('boss'), F + '/f1')),
  'public -> followers': () => move('videos/open', F + '/open'), 'public -> only me': () => move('videos/fol', M + '/fol'),
  'only me -> everyone (starts at zero)': () => move(M + '/m1', 'videos/m1', { views: 0, likedBy: [], savedBy: [], comments: [], createdAt: serverTimestamp() }),
  'followers -> only me': () => move(F + '/f1', M + '/f1'),
  'hina changes comments and duet': () => updateDoc(doc(db('hina'), 'videos/open'), { cmt: 'off', noDuet: true }),
  'hina deletes a comment': () => runTransaction(db('hina'), async t => { const r = doc(db('hina'), 'videos/open'); }).then(() => updateDoc(doc(db('hina'), 'videos/open'), { comments: [] })),
  'everyone comments on an old video (no field)': () => say(db('ali'), 'videos/old', 'ali'), 'everyone comments when it is open': () => say(db('ali'), 'videos/open', 'ali'),
  'a follower comments when only followers may': () => say(db('sara'), 'videos/fol', 'sara'),
  'likes still work when comments are off': () => updateDoc(doc(db('ali'), 'videos/off'), { likedBy: arrayUnion('ali') }),
  'hina answers although comments are off': () => say(db('hina'), 'videos/off', 'hina'),
  'safe settings are saved': async () => { await setDoc(doc(db('hina'), 'users_private/hina'), { safe: { on: true, words: ['x'] } }, { mergeFields: ['safe'] }); await setDoc(doc(db('hina'), 'users/hina'), { safe: { num: true, hw: ['aa'] } }, { mergeFields: ['safe'] }); },
  'somebody else reads the public part': () => getDoc(doc(db(), 'users/hina')),
  'report of a comment': () => setDoc(doc(db('sara'), 'reports/sara_c_ali_1'), { vid: 'open', owner: 'ali', by: 'sara', reason: 'Threat', comment: 'a', kind: 'comment' }),
};
const no = {
  'a stranger sees the follower list': () => getDocs(query(collection(db('ali'), F), limit(100))), 'a stranger opens a follower video': () => getDoc(doc(db('ali'), F + '/f1')),
  'a guest opens a follower video': () => getDoc(doc(db(), F + '/f1')), 'a guest lists them': () => getDocs(query(collection(db(), F), limit(5))),
  'a blocked follower sees the list': () => getDocs(query(collection(db('creep'), F), limit(100))), 'a blocked follower opens one': () => getDoc(doc(db('creep'), F + '/f1')), 'a blocked follower comments there': () => say(db('creep'), F + '/f1', 'creep'),
  'an account without a list of follows': () => getDoc(doc(db('nolist'), F + '/f1')),
  'a follower opens an only-me video': () => getDoc(doc(db('sara'), M + '/m1')), 'a follower lists only-me videos': () => getDocs(query(collection(db('sara'), M), limit(5))), 'even an admin opens an only-me video': () => getDoc(doc(db('boss'), M + '/m1')),
  'sara posts into hina\'s folder': () => addDoc(collection(db('sara'), F), vid('sara')), 'sara posts there as hina': () => addDoc(collection(db('sara'), F), vid('hina')), 'hina posts there as sara': () => addDoc(collection(db('hina'), F), vid('sara')),
  'a follower deletes a video': () => deleteDoc(doc(db('sara'), F + '/f1')), 'a follower changes the text': () => updateDoc(doc(db('sara'), F + '/f1'), { caption: 'x' }), 'a follower likes for somebody else': () => updateDoc(doc(db('sara'), F + '/f1'), { likedBy: arrayUnion('ali') }),
  'a follower comments although it is off': () => say(db('sara'), F + '/foff', 'sara'), 'a stranger likes a follower video': () => updateDoc(doc(db('ali'), F + '/f1'), { likedBy: arrayUnion('ali') }),
  'a comment although comments are off': () => say(db('ali'), 'videos/off', 'ali'), 'a stranger comments when only followers may': () => say(db('ali'), 'videos/fol', 'ali'), 'a blocked person comments on a public video': () => say(db('creep'), 'videos/open', 'creep'),
  'somebody else turns comments on again': () => updateDoc(doc(db('ali'), 'videos/off'), { cmt: 'all' }), 'only me -> everyone with old likes': () => move(M + '/m1', 'videos/m1', { views: 500, likedBy: ['a'], comments: [] }),
  'somebody reads my hidden words': () => getDoc(doc(db('sara'), 'users_private/hina')), 'all follower videos of everybody at once': () => getDocs(query(collection(db('sara'), 'followers_videos'), limit(5))),
};
let bad = 0;
for (const [n, f] of Object.entries(ok)) { await env.clearFirestore(); await seed(); try { await f(); } catch (e) { bad++; console.log('SHOULD WORK but refused:', n, '|', String(e.message).slice(0, 160)); } }
for (const [n, f] of Object.entries(no)) { await env.clearFirestore(); await seed(); try { await f(); bad++; console.log('SHOULD BE REFUSED but worked:', n); } catch (e) { if (!/permission|PERMISSION|insufficient/i.test(String(e.code) + e.message)) console.log('refused for another reason:', n, e.message.slice(0, 100)); } }
console.log(`${Object.keys(ok).length} allowed things, ${Object.keys(no).length} refused things, wrong: ${bad}`);
await env.cleanup(); process.exit(bad ? 1 : 0);
