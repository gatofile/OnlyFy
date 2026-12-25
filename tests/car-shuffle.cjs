// Play and Shuffle of a list, on a player like Spotify's: the list's page has its own shuffle switch, which
// decides how the list starts, and the player's switch shows the new state only a moment later.
const fs=require('fs'),vm=require('vm'),assert=require('assert/strict');
const script=fs.readFileSync(process.env.PLAYER||'app/src/main/assets/appearance/car-player.js','utf8');
async function run({bar,header,late,shuffled,playing,sameList,deadHeader}){
  let clock=0,receiver,seq=0;
  const timers=[],results=[],real={mode:bar,song:playing?'Other song':'',on:playing,list:sameList?'/playlist/a':'/playlist/b'};
  const at=(ms,f)=>timers.push({at:clock+ms,seq:seq++,f});
  let shown=bar,own=header;
  const show=()=>{const now=real.mode;at(late,()=>shown=now);};
  const seen={closest:()=>null,getClientRects:()=>[1],disabled:false};
  const press=n=>n==='aria-pressed'?null:null;
  const barButton={...seen,matches:s=>/button|control-button-shuffle/.test(s),getAttribute:n=>n==='aria-pressed'?['false','true','mixed'][shown]:press(n),
    click(){real.mode=(real.mode+1)%3;if(real.list==='/playlist/a'&&own!==null)own=real.mode?1:0;show();}};
  const headerButton={...seen,matches:s=>s.includes('button')&&!s.includes('control-button'),getAttribute:n=>n==='aria-pressed'?String(!!own):null,
    click(){if(deadHeader)return;own=1-own;if(real.list==='/playlist/a'){real.mode=own;show();}}};
  const next={...seen,getAttribute:()=>null,click(){real.song=real.mode?'Song 7':'Song 2';}};
  const main={querySelector:()=>null,querySelectorAll:()=>own===null?[]:[headerButton]};
  const document={addEventListener(){},querySelectorAll:()=>[],querySelector:s=>s.includes('skip-forward')?next:s.includes('playpause')||s.includes('now-playing')?null:
    s.includes('control-button-shuffle')?barButton:s.includes('control-button-repeat')?null:main};
  const start=shuffle=>{
    real.on=true;real.list='/playlist/a';
    if(own!==null)real.mode=own?1:0;
    real.song=shuffle&&real.mode?'Song 5':'Song 1';show();
  };
  const context={document,navigator:{mediaSession:{get metadata(){return real.song?{title:real.song}:null;},get playbackState(){return real.on?'playing':'paused';}}},
    location:{pathname:'/playlist/a',origin:'https://open.spotify.com'},URL,Date:{now:()=>clock},
    setTimeout:(f,ms)=>{if(f.name!=='poll')at(ms||0,f);},
    browser:{runtime:{connectNative:()=>({onMessage:{addListener:f=>receiver=f},onDisconnect:{addListener(){}},postMessage:r=>results.push(r)}),sendMessage:async()=>null}},
    onlyfyCatalog:async r=>r.action==='prepareList'?{ok:true,listPath:'/playlist/a',firstPath:'/track/1',firstTitle:'Song 1'}:
      r.action==='listState'?{ok:true,active:real.list==='/playlist/a'&&real.on}:(start(r.shuffle===true),{ok:true,requested:true,listButton:r.shuffle===true,firstTitle:'Song 1'})};
  context.window={};context.window.top=context.window;
  vm.runInNewContext(script,context);
  const tick=async()=>{for(let i=0;i<12;i++)await null;await new Promise(setImmediate);};
  await tick();
  receiver({id:1,action:'playList',target:'/playlist/a',shuffle:shuffled});
  const answer=()=>results.find(r=>r.id===1&&'ok' in r);
  while(clock<60000&&(!answer()||timers.length)){
    await tick();
    timers.sort((a,b)=>a.at-b.at||a.seq-b.seq);
    const t=timers.shift();if(!t){if(answer())break;continue;}
    clock=t.at;t.f();
  }
  await tick();
  return {ok:answer()?.ok,applied:answer()?.modeApplied,mode:real.mode,song:real.song,clock};
}
(async()=>{
  let bad=[],count=0,slowest=0;
  for(const bar of [0,1,2])for(const header of [null,0,1])for(const late of [0,300,1500])for(const playing of [false,true])for(const sameList of [false,true])for(const shuffled of [false,true])
  for(const deadHeader of header===null?[false]:[false,true]){
    if(sameList&&header!==null&&header!==(bar?1:0))continue;
    const c={bar,header,late,playing,sameList,shuffled,deadHeader},r=await run(c);count++;slowest=Math.max(slowest,r.clock);
    if(!r.ok||!r.applied||r.mode!==(shuffled?1:0)||(shuffled?r.song==='Song 1':r.song!=='Song 1'))bad.push({...c,...r});
  }
  if(bad.length){console.log(bad.slice(0,6));}
  assert.equal(bad.length,0,bad.length+' of '+count+' starts had the wrong shuffle');
  assert.ok(slowest<30000,'too slow: '+slowest);
  console.log('PASS: '+count+' starts of a list, each with the shuffle that was asked for.');
})().catch(e=>{console.error(e.message);process.exit(1);});
