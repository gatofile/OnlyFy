const fs=require('fs'), vm=require('vm'), assert=require('assert/strict');
const script=fs.readFileSync('app/src/main/assets/appearance/car-player.js','utf8');
async function fixture(path,kind) {
  let receiver,results=[],clicks=0,clock=0,playing=false;
  const button={disabled:false,getAttribute:()=>null,getClientRects:()=>[1],click:()=>{clicks++;playing=true}};
  const anchor=(href)=>({...button,getAttribute:n=>n==='href'?href:null});
  const main={querySelector:()=>kind==='album'?button:null,querySelectorAll:()=>kind==='home'?[anchor('https://bad.example/track/evil'),anchor('/playlist/real123')]:[]};
  const mediaSession={get playbackState(){return playing?'playing':'paused'}};
  const document={querySelector:s=>s.includes('control-button-playpause')?(kind==='resume'?button:null):main,querySelectorAll:()=>[]};
  const port={onMessage:{addListener:fn=>receiver=fn},onDisconnect:{addListener(){}},postMessage:r=>results.push(r)};
  const window={};window.top=window;
  const context={window,document,navigator:{mediaSession},location:{pathname:path,origin:'https://open.spotify.com'},URL,
    Date:{now:()=>clock+=1000},setTimeout:f=>{if(f.name!=='poll')queueMicrotask(f)},browser:{runtime:{connectNative:()=>port,sendMessage:async()=>null}}};
  vm.runInNewContext(script,context);
  await new Promise(setImmediate);assert.equal(clicks,0,'no autoplay');
  const message={action:'resume',id:1};
  const pending=receiver(message);
  if(kind==='cancel') await receiver({action:'cancel',id:1});
  await pending;
  if(kind==='resume'||kind==='album'){assert.equal(clicks,1);assert.equal(results.at(-1).ok,true);}
  if(kind==='home'){assert.equal(clicks,0);assert.equal(results.at(-1).redirect,'/playlist/real123');}
  if(kind==='cancel'){assert.equal(clicks,0);assert.equal(results.length,1);}
  if(kind==='empty'){assert.equal(clicks,0);assert.equal(results.at(-1).ok,false);}
}
(async()=>{for(const [p,k] of [['/','resume'],['/','home'],['/playlist/real123','album'],['/','cancel'],['/collection/tracks','empty']])await fixture(p,k);console.log('PASS: explicit resume, cold selection, safe URL, cancellation and empty player');})().catch(e=>{console.error(e);process.exitCode=1;});
