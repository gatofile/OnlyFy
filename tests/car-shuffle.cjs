// Play and Shuffle of a list, on a player like Spotify's. Only the player's own switch may be pressed: the one
// above the list needs Premium. With Premium that one can still decide how the list starts. The player's switch
// shows a new state only a moment later, and is not there (cold) before the first song.
const fs=require('fs'),vm=require('vm'),assert=require('assert/strict');
const script=fs.readFileSync(process.env.PLAYER||'app/src/main/assets/appearance/car-player.js','utf8');
async function run({bar,header,late,shuffled,playing,sameList,deadHeader,cold,stale}){
  let clock=0,receiver,seq=0;
  let pressed=0,modeAtStart=-1;
  const timers=[],results=[],real={mode:bar,song:playing?'Other song':'',on:playing,list:sameList?'/playlist/a':'/playlist/b'};
  const at=(ms,f)=>timers.push({at:clock+ms,seq:seq++,f});
  // stale: for a moment the switch shows "off" although shuffle is on.
  let shown=stale?0:bar,own=header,presses=0;
  const show=()=>{const now=real.mode;at(late,()=>shown=now);};
  const seen={closest:()=>null,getClientRects:()=>[1],disabled:false};
  const press=n=>n==='aria-pressed'?null:null;
  const barButton={...seen,matches:s=>/button|control-button-shuffle/.test(s),getAttribute:n=>n==='aria-pressed'?['false','true','mixed'][shown]:press(n),
    click(){presses++;real.mode=(real.mode+1)%3;if(real.list==='/playlist/a'&&own!==null)own=real.mode?1:0;show();}};
  const headerButton={...seen,matches:s=>s.includes('button')&&!s.includes('control-button'),getAttribute:n=>n==='aria-pressed'?String(!!own):null,
    click(){pressed++;}};
  const next={...seen,getAttribute:()=>null,click(){real.song=real.mode?'Song 7':'Song 2';}};
  const main={querySelector:()=>null,querySelectorAll:()=>own===null?[]:[headerButton]};
  const document={addEventListener(){},querySelectorAll:()=>[],querySelector:s=>s.includes('skip-forward')?next:s.includes('playpause')||s.includes('now-playing')?null:
    s.includes('control-button-shuffle')?(cold&&!real.on?null:barButton):s.includes('control-button-repeat')?null:main};
  const start=shuffle=>{
    real.on=true;real.list='/playlist/a';
    modeAtStart=real.mode;
    if(own!==null&&!deadHeader)real.mode=own?1:0;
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
  if(stale)at(300,()=>{shown=real.mode;});
  receiver({id:1,action:'playList',target:'/playlist/a',shuffle:shuffled});
  const answer=()=>results.find(r=>r.id===1&&'ok' in r);
  while(clock<60000&&(!answer()||timers.length)){
    await tick();
    timers.sort((a,b)=>a.at-b.at||a.seq-b.seq);
    const t=timers.shift();if(!t){if(answer())break;continue;}
    clock=t.at;t.f();
  }
  await tick();
  return {ok:answer()?.ok,applied:answer()?.modeApplied,mode:real.mode,song:real.song,clock,pressed,modeAtStart,presses};
}
(async()=>{
  let bad=[],count=0,slowest=0;
  for(const bar of [0,1,2])for(const header of [null,0,1])for(const late of [0,300,1500])for(const playing of [false,true])for(const sameList of [false,true])for(const shuffled of [false,true])
  for(const deadHeader of header===null?[false]:[false,true])for(const cold of playing||sameList?[false]:[false,true])for(const stale of bar&&!cold?[false,true]:[false]){
    if(sameList&&header!==null&&header!==(bar?1:0))continue;
    const c={bar,header,late,playing,sameList,shuffled,deadHeader,cold,stale},r=await run(c);count++;slowest=Math.max(slowest,r.clock);
    // Off, on, Smart Shuffle: a switch that is right already is not pressed at all.
    const needed=shuffled?[1,0,2][bar]:[0,2,1][bar],free=(header===null||deadHeader);
    if(free&&r.presses!==needed||r.pressed||!cold&&r.modeAtStart!==(shuffled?1:0)||!r.ok||!r.applied||r.mode!==(shuffled?1:0)||(shuffled?r.song==='Song 1':r.song!=='Song 1'))bad.push({...c,...r});
  }
  if(bad.length){console.log(bad.slice(0,6));}
  assert.equal(bad.length,0,bad.length+' of '+count+' starts had the wrong shuffle');
  assert.ok(slowest<30000,'too slow: '+slowest);
  for(const [bar,shuffled,presses] of [[1,true,0],[0,false,0],[0,true,1],[1,false,2],[2,true,2],[2,false,1]])
    assert.equal((await run({bar,header:null,late:300,playing:true,sameList:false,shuffled,deadHeader:false,cold:false,stale:false})).presses,presses);
  console.log('PASS: '+count+' starts of a list, each with the shuffle that was asked for.');
})().catch(e=>{console.error(e.message);process.exit(1);});
