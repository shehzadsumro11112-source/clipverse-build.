// What the copyright check did lately:  node tools/list.js [how many, default 20]
import fs from 'node:fs';
const n = Number(process.argv[2]) || 20;
let lines = [];
try { lines = fs.readFileSync(new URL('../data/cr-log.jsonl', import.meta.url), 'utf8').trim().split('\n').filter(Boolean); } catch {}
const acted = lines.map(l => JSON.parse(l)).filter(x => x.action !== 'ok');
let st = {};
try { st = JSON.parse(fs.readFileSync(new URL('../data/cr-state.json', import.meta.url), 'utf8')); } catch {}
console.log(`checked ${st.checked || 0} | hidden ${st.hidden || 0} | removed ${st.removed || 0} | old videos done: ${st.oldDone ? 'yes' : 'not yet'}`);
for (const x of acted.slice(-n)) console.log(`${x.action.toUpperCase()}  ${x.id}  @${x.user || x.uid}  "${String(x.title || '').slice(0, 40)}"  ${x.kind} ${x.confidence}  ${x.reason}`);

// music
let mlines = [];
try { mlines = fs.readFileSync(new URL('../data/mu-log.jsonl', import.meta.url), 'utf8').trim().split('\n').filter(Boolean); } catch {}
let mst = {};
try { mst = JSON.parse(fs.readFileSync(new URL('../data/mu-state.json', import.meta.url), 'utf8')); } catch {}
console.log(`\nMUSIC: checked ${mst.checked || 0} | muted ${mst.muted || 0} | old videos done: ${mst.oldDone ? 'yes' : 'not yet'}`);
for (const x of mlines.map(l => JSON.parse(l)).filter(x => x.action === 'muted').slice(-n)) {
  console.log(`MUTED  ${x.id}  @${x.user || x.uid}  "${String(x.title || '').slice(0, 30)}"  ${x.confidence}  ${x.song || x.reason}`);
}
