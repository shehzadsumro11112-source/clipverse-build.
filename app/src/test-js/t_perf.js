const { chromium } = require('/opt/node-tools/node_modules/playwright');
const fs=require('fs');
const mock = `window.__msgs=[];window.browser={runtime:{connectNative:function(n){return {postMessage:function(m){window.__msgs.push(m)},onMessage:{addListener:function(){}}}}}};`;
async function run(file){
  const b=await chromium.launch(); const p=await b.newPage();
  await p.goto('data:text/html,<html><body></body></html>');
  await p.evaluate(()=>{ const r=document.body; for(let i=0;i<4000;i++){const d=document.createElement('div');for(let j=0;j<4;j++){const s=document.createElement('span');s.textContent='x';d.appendChild(s)}r.appendChild(d)} document.body.style.height='50000px';});
  await p.evaluate(mock); await p.evaluate(fs.readFileSync(file,'utf8'));
  // heavy page: 300 scroll events and 300 DOM changes, time the main thread
  const t=await p.evaluate(async()=>{const t0=performance.now();for(let i=0;i<300;i++){window.dispatchEvent(new Event('scroll'));document.body.firstChild.setAttribute('a',i);document.body.appendChild(document.createElement('i'));await Promise.resolve();}
    await new Promise(r=>setTimeout(r,50)); return performance.now()-t0;});
  // long task total over 3s of idle with mutations every 50ms
  const busy=await p.evaluate(async()=>{let busy=0;const end=Date.now()+3000;while(Date.now()<end){document.body.appendChild(document.createElement('b'));const a=performance.now();await new Promise(r=>setTimeout(r,50));busy+=Math.max(0,performance.now()-a-50);}return busy;});
  // function: a video appears and plays
  await p.evaluate(()=>{window.__msgs=[];const v=document.createElement('video');v.style.width='640px';v.style.height='360px';v.style.display='block';document.body.prepend(v);});
  await p.waitForTimeout(1500);
  await p.evaluate(()=>{document.querySelector('video').dispatchEvent(new Event('play'));window.dispatchEvent(new Event('scroll'));});
  const st=await p.evaluate(()=>window.__msgs.filter(m=>m.type==='state').map(m=>m.why));
  // shadow DOM video
  await p.evaluate(()=>{window.__msgs=[];document.querySelector('video').remove();const h=document.createElement('div');document.body.prepend(h);const sr=h.attachShadow({mode:'open'});const v=document.createElement('video');v.style.width='640px';v.style.height='360px';v.style.display='block';sr.appendChild(v);window.__sv=v;});
  await p.waitForTimeout(8500);
  await p.evaluate(()=>window.__sv.dispatchEvent(new Event('play')));
  const sh=await p.evaluate(()=>window.__msgs.filter(m=>m.type==='state').length);
  console.log(file, 'burst ms', t.toFixed(0), 'idle-busy ms', busy.toFixed(0), 'plain video reports', JSON.stringify(st), 'shadow reports', sh);
  await b.close();
}
(async()=>{await run('old.js');await run('new.js');})();
