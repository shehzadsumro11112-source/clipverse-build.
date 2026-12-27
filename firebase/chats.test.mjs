import fs from 'node:fs';
import { initializeTestEnvironment } from '@firebase/rules-unit-testing';
import { doc, collection, getDoc, getDocs, setDoc, updateDoc, deleteDoc, query, where, limit, orderBy, writeBatch, arrayUnion, arrayRemove, increment, serverTimestamp, Timestamp, setLogLevel } from 'firebase/firestore';
// Messages between two people: the same writes that the app does, and what must be refused.
setLogLevel('silent');
const env = await initializeTestEnvironment({ projectId: 'clip-chats', firestore: { rules: fs.readFileSync('firestore.rules', 'utf8'), host: '127.0.0.1', port: 8089 } });
const db = uid => (uid ? env.authenticatedContext(uid) : env.unauthenticatedContext()).firestore();
const id = (a, b) => [a, b].sort().join('_');
let n = 0;
const last = (mid, by, t, k = 't') => ({ id: mid, by, t, k, at: serverTimestamp() });
const body = (from, t, more = {}) => ({ from, t, k: 't', at: serverTimestamp(), ...more });
/** the first message to somebody */
const first = async (me, other, text = 'hi', chat = {}, msg = {}, mid = 'm' + ++n) => {
  const d = db(me), c = doc(d, 'chats/' + id(me, other)), b = writeBatch(d);
  b.set(c, { u: [me, other].sort(), by: me, ok: [me], n: { [me]: 0, [other]: 1 }, last: last(mid, me, text), wait: 1, made: serverTimestamp(), ...chat }); b.set(doc(c, 'msgs/' + mid), body(me, text, msg)); await b.commit(); return mid; };
/** one more; like the app: the first answer says yes, before that the messages are counted */
const more = async (me, other, text = 'again', chat = {}, msg = {}, mid = 'm' + ++n) => {
  const d = db(me), c = doc(d, 'chats/' + id(me, other)), was = (await getDoc(c)).data(), b = writeBatch(d);
  b.update(c, { last: last(mid, me, text), ['n.' + other]: increment(1), ['n.' + me]: 0, ...(!was.ok.includes(me) ? { ok: arrayUnion(me) } : !was.ok.includes(other) ? { wait: increment(1) } : {}), ...chat }); b.set(doc(c, 'msgs/' + mid), body(me, text, msg)); await b.commit(); return mid; };
const friends = async (a, b) => { await first(a, b); await more(b, a, 'hello'); };
const seed = () => env.withSecurityRulesDisabled(async x => { const d = x.firestore();
  await setDoc(doc(d, 'users/hina'), { name: 'Hina', following: ['sara'] }); await setDoc(doc(d, 'users_private/hina'), { blocked: ['creep'] });
  await setDoc(doc(d, 'users/sara'), { name: 'Sara' }); await setDoc(doc(d, 'users/ali'), { name: 'Ali', following: [] }); await setDoc(doc(d, 'users/creep'), { name: 'X', following: ['hina'] });
  await setDoc(doc(d, 'users/quiet'), { name: 'Q', following: ['sara'] }); await setDoc(doc(d, 'users_private/quiet'), { safe: { dm: 'followed' } });
  await setDoc(doc(d, 'users/shut'), { name: 'S', following: ['sara'] }); await setDoc(doc(d, 'users_private/shut'), { safe: { dm: 'off' } }); });
const C = id('hina', 'ali');
const ok = {
  'nobody has written yet: looking is allowed': async () => { const s = await getDoc(doc(db('ali'), 'chats/' + C)); if (s.exists()) throw new Error('exists'); },
  'ali writes to hina': () => first('ali', 'hina'), 'an account without other data gets messages': () => first('hina', 'sara'),
  'ali writes three times before the answer': async () => { await first('ali', 'hina'); await more('ali', 'hina'); await more('ali', 'hina'); },
  'hina says yes, then ali writes on': async () => { await first('ali', 'hina'); await more('ali', 'hina'); await more('ali', 'hina'); await updateDoc(doc(db('hina'), 'chats/' + C), { ok: arrayUnion('hina') }); for (let i = 0; i < 4; i++) await more('ali', 'hina'); },
  'an answer is a yes': async () => { await friends('ali', 'hina'); for (let i = 0; i < 4; i++) await more('ali', 'hina'); },
  'hina follows sara: sara writes as often as she likes': async () => { await first('sara', 'hina'); for (let i = 0; i < 5; i++) await more('sara', 'hina'); },
  'only for people I follow: a followed one writes': () => first('sara', 'quiet'),
  'both see the list of chats': async () => { await friends('ali', 'hina'); for (const u of ['ali', 'hina']) { const s = await getDocs(query(collection(db(u), 'chats'), where('u', 'array-contains', u), limit(200))); if (s.size !== 1) throw new Error('size ' + s.size); } },
  'both read the messages': async () => { await friends('ali', 'hina'); for (const u of ['ali', 'hina']) { const s = await getDocs(query(collection(db(u), `chats/${C}/msgs`), orderBy('at', 'desc'), limit(60))); if (s.size !== 2) throw new Error('size ' + s.size); } },
  'hina has read them': async () => { await friends('ali', 'hina'); await more('ali', 'hina'); await updateDoc(doc(db('hina'), 'chats/' + C), { 'n.hina': 0 }); },
  'a video is sent': async () => { await friends('ali', 'hina'); await more('ali', 'hina', '', { last: last('vid1', 'ali', '', 'v') }, { k: 'v', v: 'abc123' }, 'vid1'); },
  'a heart, and away again': async () => { const m = await first('ali', 'hina'); const r = doc(db('hina'), `chats/${C}/msgs/${m}`); await updateDoc(r, { lk: arrayUnion('hina') }); await updateDoc(r, { lk: arrayRemove('hina') }); },
  'my last message is taken back': async () => { const m = await first('ali', 'hina'); const d = db('ali'), b = writeBatch(d); b.delete(doc(d, `chats/${C}/msgs/${m}`)); b.update(doc(d, 'chats/' + C), { 'last.t': 'Message deleted', 'last.k': 'x' }); await b.commit(); },
  'an older one is taken back': async () => { const m = await first('ali', 'hina'); await more('ali', 'hina'); await deleteDoc(doc(db('ali'), `chats/${C}/msgs/${m}`)); },
  'the chat is deleted for me, and comes back with a new message': async () => { await friends('ali', 'hina'); await updateDoc(doc(db('hina'), 'chats/' + C), { 'gone.hina': serverTimestamp(), 'n.hina': 0 }); await more('ali', 'hina'); await updateDoc(doc(db('ali'), 'chats/' + C), { 'gone.ali': serverTimestamp(), 'n.ali': 0 }); },
  'a report of a chat': () => setDoc(doc(db('hina'), 'reports/hina_chat_ali'), { vid: '', owner: 'ali', by: 'hina', reason: 'Spam', comment: 'x', kind: 'chat' }),
};
const no = {
  'a fourth message without an answer': async () => { await first('ali', 'hina'); await more('ali', 'hina'); await more('ali', 'hina'); await more('ali', 'hina'); },
  'the counter is left out': async () => { await first('ali', 'hina'); await more('ali', 'hina', 'x', { wait: 1 }); },
  'the counter goes back': async () => { await first('ali', 'hina'); await more('ali', 'hina'); await updateDoc(doc(db('ali'), 'chats/' + C), { wait: 0 }); },
  'ali says yes for hina': async () => { await first('ali', 'hina'); await updateDoc(doc(db('ali'), 'chats/' + C), { ok: arrayUnion('hina') }); }, 'ali begins with a yes for both': () => first('ali', 'hina', 'x', { ok: ['ali', 'hina'] }),
  'a message without the chat': async () => { await friends('ali', 'hina'); await setDoc(doc(db('ali'), `chats/${C}/msgs/lonely`), body('ali', 'x')); },
  'a chat without the message': () => { const d = db('ali'); return setDoc(doc(d, 'chats/' + C), { u: ['ali', 'hina'], by: 'ali', ok: ['ali'], n: { ali: 0, hina: 1 }, last: last('none', 'ali', 'x'), wait: 1, made: serverTimestamp() }); },
  'a blocked person writes': () => first('creep', 'hina'), 'a blocked person writes on': async () => { await friends('ali', 'hina'); await env.withSecurityRulesDisabled(x => setDoc(doc(x.firestore(), 'users_private/hina'), { blocked: ['ali'] })); await more('ali', 'hina'); },
  'only for people I follow: a stranger writes': () => first('ali', 'quiet'), 'nobody may write first': () => first('sara', 'shut'), 'to somebody who does not exist': () => first('ali', 'nobody'),
  'a third person reads the chat': async () => { await friends('ali', 'hina'); await getDoc(doc(db('sara'), 'chats/' + C)); }, 'a third person reads the messages': async () => { await friends('ali', 'hina'); await getDocs(query(collection(db('sara'), `chats/${C}/msgs`), limit(5))); },
  'a guest reads': async () => { await friends('ali', 'hina'); await getDoc(doc(db(), 'chats/' + C)); }, 'somebody asks whether two others have a chat': () => getDoc(doc(db('sara'), 'chats/' + C)),
  'all chats at once': async () => { await friends('ali', 'hina'); await getDocs(query(collection(db('sara'), 'chats'), limit(5))); }, 'the chats of somebody else': async () => { await friends('ali', 'hina'); await getDocs(query(collection(db('sara'), 'chats'), where('u', 'array-contains', 'ali'), limit(5))); },
  'a third person writes': async () => { await friends('ali', 'hina'); const d = db('sara'), b = writeBatch(d); b.update(doc(d, 'chats/' + C), { last: last('zz', 'sara', 'x') }); b.set(doc(d, `chats/${C}/msgs/zz`), body('sara', 'x')); await b.commit(); },
  'ali writes as hina': async () => { await friends('ali', 'hina'); await more('ali', 'hina', 'x', {}, { from: 'hina' }); }, 'the last words are not his': async () => { await friends('ali', 'hina'); await more('ali', 'hina', 'x', { last: last('q1', 'hina', 'x') }, {}, 'q1'); },
  'ali changes the words of hina': async () => { await friends('ali', 'hina'); await updateDoc(doc(db('ali'), 'chats/' + C), { 'last.t': 'I love you' }); }, 'words of a message are changed': async () => { const m = await first('ali', 'hina'); await updateDoc(doc(db('ali'), `chats/${C}/msgs/${m}`), { t: 'other' }); },
  'ali deletes the message of hina': async () => { await first('ali', 'hina'); const m = await more('hina', 'ali'); await deleteDoc(doc(db('ali'), `chats/${C}/msgs/${m}`)); }, 'a heart for somebody else': async () => { const m = await first('ali', 'hina'); await updateDoc(doc(db('ali'), `chats/${C}/msgs/${m}`), { lk: arrayUnion('hina') }); },
  'ali deletes the chat for hina': async () => { await friends('ali', 'hina'); await updateDoc(doc(db('ali'), 'chats/' + C), { 'gone.hina': serverTimestamp() }); }, 'the whole chat is removed': async () => { await friends('ali', 'hina'); await deleteDoc(doc(db('ali'), 'chats/' + C)); },
  'ali marks as read for hina': async () => { await friends('ali', 'hina'); await more('ali', 'hina'); await updateDoc(doc(db('ali'), 'chats/' + C), { 'n.hina': 0 }); }, 'ali says there are 500 new messages': async () => { await friends('ali', 'hina'); await more('ali', 'hina', 'x', { 'n.hina': 500 }); },
  'a very long message': async () => { await friends('ali', 'hina'); await more('ali', 'hina', 'x'.repeat(1001)); }, 'an empty message': async () => { await friends('ali', 'hina'); await more('ali', 'hina', ''); }, 'a wrong time': async () => { await friends('ali', 'hina'); await more('ali', 'hina', 'x', {}, { at: Timestamp.fromMillis(5) }); },
  'more fields in a message': async () => { await friends('ali', 'hina'); await more('ali', 'hina', 'x', {}, { html: '<b>' }); }, 'the names in the wrong order': () => { const d = db('ali'), b = writeBatch(d); b.set(doc(d, 'chats/hina_ali'), { u: ['hina', 'ali'], by: 'ali', ok: ['ali'], n: { ali: 0, hina: 1 }, last: last('w', 'ali', 'x'), wait: 1, made: serverTimestamp() }); b.set(doc(d, 'chats/hina_ali/msgs/w'), body('ali', 'x')); return b.commit(); },
  'a chat with two others': () => { const d = db('sara'), b = writeBatch(d); b.set(doc(d, 'chats/' + C), { u: ['ali', 'hina'], by: 'sara', ok: ['sara'], n: { ali: 0, hina: 1 }, last: last('w', 'sara', 'x'), wait: 1, made: serverTimestamp() }); b.set(doc(d, `chats/${C}/msgs/w`), body('sara', 'x')); return b.commit(); },
};
let bad = 0;
for (const [name, f] of Object.entries(ok)) { await env.clearFirestore(); await seed(); try { await f(); } catch (e) { bad++; console.log('SHOULD WORK but refused:', name, '|', String(e.message).slice(0, 200)); } }
for (const [name, f] of Object.entries(no)) { await env.clearFirestore(); await seed(); try { await f(); bad++; console.log('SHOULD BE REFUSED but worked:', name); } catch (e) { if (!/permission|PERMISSION|insufficient|false for|evaluation error|Null value|undefined on object/i.test(String(e.message))) { bad++; console.log('another error:', name, '|', String(e.message).slice(0, 200)); } } }
console.log(`${Object.keys(ok).length} allowed things, ${Object.keys(no).length} refused things, wrong: ${bad}`);
await env.cleanup(); process.exit(bad ? 1 : 0);
