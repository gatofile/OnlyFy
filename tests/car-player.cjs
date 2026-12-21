const fs=require('fs'), vm=require('vm'), assert=require('assert/strict');
const script=fs.readFileSync('app/src/main/assets/appearance/car-player.js','utf8');
async function fixture(path,kind) {
  let receiver,results=[],clicks=0,clock=0,playing=false;
  const button={disabled:false,getAttribute:()=>null,getClientRects:()=>[1],click:()=>{clicks++;playing=true}};
  const anchor=(href)=>({...button,getAttribute:n=>n==='href'?href:null});
  const main={querySelector:()=>kind==='album'?button:null,querySelectorAll:()=>kind==='home'?[anchor('https://bad.example/track/evil'),anchor('/playlist/real123')]:[]};
  const mediaSession={metadata:null,get playbackState(){return playing?'playing':'paused'}};
  let shuffle=kind==='list'||kind==='shuffleAlreadyOn'?1:['smartAlreadyOn','smartPlainPlay'].includes(kind)?2:0,repeat=0,toggles=0,contextShuffle=kind==='contextList'?1:0,contextToggles=0;
  const headerShuffle={disabled:false,matches:s=>s.includes("button")&&!s.includes("control-button"),closest:()=>null,getAttribute:n=>n==="aria-pressed"?String(!!contextShuffle):null,click:()=>{contextShuffle=1-contextShuffle;contextToggles++}};
  if(kind==="contextList"||kind==="shuffleBefore")main.querySelectorAll=()=>[headerShuffle];
  const modeButton={shuffle:{getAttribute:n=>n==='aria-pressed'?(shuffle===2?'mixed':String(!!shuffle)):null,click:()=>{shuffle=(shuffle+1)%3;toggles++}},
    repeat:{getAttribute:n=>n==='aria-label'?['Enable repeat','Enable repeat one','Disable repeat'][repeat]:null,click:()=>{repeat=(repeat+1)%3;toggles++}}};
  const document={readyState:'loading',addEventListener(){},querySelector:s=>s.includes('control-button-playpause')?(kind==='resume'?button:null):
    s.includes('control-button-shuffle')?((['modes','list','contextList','shuffleBefore','shuffleAlreadyOn','smartAlreadyOn','smartPlainPlay','noHeaderShuffle'].includes(kind)||(kind==='coldList'&&clicks>0))?modeButton.shuffle:null):
    s.includes('control-button-repeat')?((['modes','list','contextList','shuffleBefore','shuffleAlreadyOn','smartAlreadyOn','smartPlainPlay','noHeaderShuffle'].includes(kind)||(kind==='coldList'&&clicks>0))?modeButton.repeat:null):main,querySelectorAll:()=>[]};
  const port={onMessage:{addListener:fn=>receiver=fn},onDisconnect:{addListener(){}},postMessage:r=>results.push(r)};
  const window={};window.top=window;
  const context={window,document,navigator:{mediaSession},location:{pathname:path,origin:'https://open.spotify.com'},URL,
    Date:{now:()=>clock+=1000},setTimeout:f=>{if(f.name!=='poll')queueMicrotask(f)},browser:{runtime:{connectNative:()=>port,sendMessage:async()=>null}}};
  let pollAgain;
  const revisions=[],restores=[];
  if(kind==='phoneRestore'){
    context.setTimeout=f=>{if(f.name==='poll')pollAgain=f;};
    context.onlyfyRestorePhoneLayout=mobile=>restores.push(mobile);
    context.browser.runtime.sendMessage=async ({data})=>{
      revisions.push(data.phoneLayoutRevision);
      return {phoneLayoutRevision:3,mobileLayout:true,pollDelay:450};
    };
  }
  if(kind==='contextList'||kind==='list'||kind==='coldList'||kind==='noMode'||kind==='stalledList'||['shuffleBefore','shuffleAlreadyOn','smartAlreadyOn','smartPlainPlay'].includes(kind)||kind==='noModeShuffle'||kind==='noHeaderShuffle')context.onlyfyCatalog=async request=>{
    if(request.action==='prepareList')return {ok:true,listPath:'/playlist/real123'};
    if(request.action==='listState')return {ok:true,active:playing};
    assert.equal(request.action,'playList');assert.equal(request.target,'/playlist/real123');
    if(kind==='contextList')assert.equal(contextShuffle,0,'header shuffle must be set before Play');
    if(request.shuffle){
      assert.equal(contextShuffle,0,'Shuffle Play must leave the header switch alone');
      assert.equal(shuffle,1,'regular Shuffle must be on before Play');
      assert.equal(playing,false,'a paused track can prepare Shuffle Play');
      clicks++;
      playing=true;
      return {ok:true,listButton:true,requested:true};
    }
    if(kind==='smartPlainPlay')assert.equal(shuffle,0,'regular Play must switch Smart Shuffle off before playback');
    clicks++;if(kind!=='stalledList')playing=true;return {ok:true};
  };
  let wireRequest;
  if(kind==='wire')context.onlyfyCatalog=async request=>{wireRequest=request;return {ok:true};};
  vm.runInNewContext(script,context);
  await new Promise(setImmediate);assert.equal(clicks,0,'no autoplay');
  assert.equal(!!receiver,true,'car transport connects before DOMContentLoaded');
  assert.equal(results[0].route,path);
  if(kind==='phoneRestore'){
    await pollAgain();
    assert.deepEqual(restores,[true]);
    assert.deepEqual(revisions,[0,3]);
    return;
  }
  if(kind==='wire'){
    const request={id:1,action:'browsePage',target:'/playlist/real123',entry:{path:'/playlist/real123',title:'Playlist'},cursor:{offset:320,scrollTop:6400}};
    await receiver({payload:JSON.stringify(request)});
    assert.equal(JSON.stringify(wireRequest),JSON.stringify(request));
    assert.equal(results.at(-1).ok,true);
    await receiver({payload:'invalid JSON'});assert.equal(results.at(-1).id,1);return;
  }
  if(['shuffleBefore','shuffleAlreadyOn','smartAlreadyOn','noHeaderShuffle','noModeShuffle'].includes(kind)){
    if(kind!=='noModeShuffle')mediaSession.metadata={title:'Paused song'};
    await receiver({id:1,action:'playList',target:'/playlist/real123',shuffle:true});
    if(kind==='noModeShuffle'){
      assert.equal(results.at(-1).ok,false);
      assert.equal(results.at(-1).reason,'shuffle_needs_track');
      assert.equal(clicks,0);
      assert.equal(toggles,0);
    }else{
      assert.equal(results.at(-1).ok,true);
      assert.equal(results.at(-1).modeApplied,true);
      assert.equal(clicks,1);
      assert.equal(toggles,kind==='shuffleAlreadyOn'?0:kind==='smartAlreadyOn'?2:1);
    }
    assert.equal(contextShuffle,0);
    return;
  }
  if(kind==='stalledList'){
    await receiver({id:1,action:'playList',target:'/playlist/real123'});
    assert.equal(results.at(-1).ok,false);assert.equal(clicks,1);return;
  }
  if(kind==='noMode'){
    await receiver({id:1,action:'playList',target:'/playlist/real123'});
    assert.equal(results.at(-1).ok,true);assert.equal(results.at(-1).modeApplied,true);assert.equal(clicks,1);return;
  }
  if(kind==='coldList'){
    await receiver({id:1,action:'playList',target:'/playlist/real123'});
    assert.equal(results.at(-1).ok,true);assert.equal(results.at(-1).modeApplied,true);assert.equal(clicks,1);assert.equal(shuffle,0);return;
  }
  if(kind==='contextList'){
    await receiver({id:1,action:'playList',target:'/playlist/real123'});
    assert.equal(results.at(-1).ok,true);assert.equal(results.at(-1).contextApplied,true);
    assert.equal(contextShuffle,0);assert.equal(shuffle,0);assert.equal(contextToggles,1);
    await receiver({id:2,action:'playList',target:'/playlist/real123'});
    assert.equal(results.at(-1).ok,true);assert.equal(contextShuffle,0);assert.equal(contextToggles,1);assert.equal(toggles,0);return;
  }
  if(kind==='list'||kind==='smartPlainPlay'){
    await receiver({id:1,action:'playList',target:'/playlist/real123'});
    assert.equal(results.at(-1).ok,true);assert.equal(shuffle,0);assert.equal(clicks,1);
    await receiver({id:2,action:'playList',target:'/playlist/real123'});
    assert.equal(results.at(-1).ok,true);assert.equal(shuffle,0);assert.equal(clicks,2);return;
  }
  if(kind==='modes'){
    for(const [id,action,expected] of [[1,'shuffle',1],[2,'shuffle',2],[3,'shuffle',0],[4,'repeat',1],[5,'repeat',2],[6,'repeat',0]]){
      await receiver({id,action});
      assert.equal(results.at(-1).ok,true);
      assert.equal(results.at(-1).modes[action],expected);
      await receiver({id,action}); // duplicated transport message must not double-toggle
      assert.equal(toggles,id);
    }
    await receiver({id:4,action:'repeat'});assert.equal(toggles,6);
    assert.equal(clicks,0,'mode action must not start audio');
    return;
  }
  const message={action:'resume',id:1};
  const pending=receiver(message);
  if(kind==='cancel') await receiver({action:'cancel',id:1});
  await pending;
  if(kind==='resume'||kind==='album'){assert.equal(clicks,1);assert.equal(results.at(-1).ok,true);}
  if(kind==='home'){assert.equal(clicks,0);assert.equal(results.at(-1).redirect,'/playlist/real123');}
  if(kind==='cancel'){assert.equal(clicks,0);assert.equal(results.length,1);}
  if(kind==='empty'){assert.equal(clicks,0);assert.equal(results.at(-1).ok,false);}
}
(async()=>{for(const [p,k] of [['/','resume'],['/','home'],['/playlist/real123','album'],['/','cancel'],['/collection/tracks','empty'],['/','modes'],['/playlist/real123','list'],['/playlist/real123','coldList'],['/playlist/real123','noMode'],['/playlist/real123','stalledList'],['/playlist/real123','contextList'],['/playlist/real123','wire'],['/playlist/real123','shuffleBefore'],['/playlist/real123','shuffleAlreadyOn'],['/playlist/real123','smartAlreadyOn'],['/playlist/real123','smartPlainPlay'],['/playlist/real123','noHeaderShuffle'],['/playlist/real123','noModeShuffle'],['/','phoneRestore']])await fixture(p,k);console.log('PASS: playback controls, duplicate commands and one-time phone layout restoration');})().catch(e=>{console.error(e);process.exitCode=1;});


