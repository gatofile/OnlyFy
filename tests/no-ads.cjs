// Ads in the list that Spotify sends its player: an imitation of Spotify's playback service and of the part of its player that follows the list.
const {chromium}=require('playwright-core'), http=require('http'), crypto=require('crypto'), fs=require('fs'), assert=require('assert/strict');
const script=fs.readFileSync('app/src/main/assets/appearance/no-ads.js','utf8');
// S = song, A = ad, B = ad without a type but with an ad's address. "last" is where the list ends.
function list(kinds,id='m1'){
  const tracks=kinds.map((k,i)=>k==='S'?{content_type:'TRACK',metadata:{uri:'spotify:track:'+i}}:k==='A'?{content_type:'AD',metadata:{uri:'spotify:ad:'+i}}:{metadata:{uri:'spotify:ad:'+i}});
  const to=i=>i>=0&&i<kinds.length?{state_index:i,paused:false}:null;
  return {state_machine_id:id,tracks,states:kinds.map((k,i)=>({state_id:id+'-'+i,track:i,transitions:{advance:to(i+1),skip_next:to(i+1),show_next:to(i+1),skip_prev:to(i-1)}}))};
}
let socket,answer=()=>null;
const server=http.createServer((request,response)=>{
  let body='';request.on('data',part=>body+=part).on('end',()=>{
    if(request.url==='/'){response.setHeader('content-type','text/html');return response.end('<!doctype html><body>');}
    const reply=request.url==='/favicon.ico'?null:answer(request.url,body);
    if(reply===null){response.statusCode=204;return response.end();}
    response.setHeader('content-type','application/json');response.end(typeof reply==='string'?reply:JSON.stringify(reply));
  });
}).on('upgrade',(request,s)=>{
  socket=s;s.on('error',()=>{});
  s.write('HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket\r\nConnection: Upgrade\r\nSec-WebSocket-Accept: '+
    crypto.createHash('sha1').update(request.headers['sec-websocket-key']+'258EAFA5-E914-47DA-95CA-C5AB0DC85B11').digest('base64')+'\r\n\r\n');
});
function push(message){
  const text=Buffer.from(typeof message==='string'?message:JSON.stringify(message)),short=text.length<126,head=Buffer.alloc(short?2:4);
  head[0]=0x81;head[1]=short?text.length:126;if(!short)head.writeUInt16BE(text.length,2);socket.write(Buffer.concat([head,text]));
}
const replace=(machine,index,more={})=>({type:'message',uri:'hm://track-playback/v1/command',headers:{},payloads:[{type:'replace_state',state_machine:machine,state_ref:{state_index:index,paused:false},prev_state_ref:null,...more}]});
(async()=>{
  await new Promise(done=>server.listen(0,'127.0.0.1',done));
  const origin='http://127.0.0.1:'+server.address().port;
  const browser=await chromium.launch({executablePath:process.env.CHROME,args:['--no-sandbox']});
  async function open(ads=false){
    const page=await browser.newPage();
    await page.addInitScript(()=>{window.told=[];document.addEventListener('onlyfy-player',e=>told.push(JSON.parse(e.detail)));});
    await page.addInitScript({content:script});
    await page.goto(origin+'/');
    await page.evaluate(async ads=>{
      if(ads)document.dispatchEvent(new CustomEvent('onlyfy-ads-off'));
      // The part of Spotify's player that follows the list.
      window.played=[];
      const kind=()=>machine.tracks[machine.states[at.state_index].track].metadata.uri;
      const ref=()=>at&&{state_machine_id:machine.state_machine_id,state_id:machine.states[at.state_index].state_id,paused:at.paused};
      const same=(a,b)=>a?.state_id===b?.state_id&&a?.state_machine_id===b?.state_machine_id;
      window.load=async()=>{
        const sent=ref();if(at)played.push(kind());
        const response=await fetch('/track-playback/v1/devices/d/state',{method:'PUT',body:JSON.stringify({state_ref:sent})});
        if(response.status!==200)return;
        const body=await response.json().catch(()=>null);
        if(!body?.state_machine||!same(ref(),sent))return;
        const next=body.updated_state_ref;
        if(body.state_machine.states[next.state_index].state_id!==sent.state_id)return;
        machine=body.state_machine;at=next;
      };
      window.machine=null;window.at=null;window.raw=[];
      window.advance=name=>{at=machine.states[at.state_index].transitions[name||'advance'];return load();};
      const ws=new WebSocket(location.origin.replace('http','ws')+'/dealer');
      ws.onmessage=event=>{
        raw.push(event.data);
        let message;try{message=JSON.parse(event.data);}catch(_){return;}
        const command=message.payloads?.[0];if(command?.type!=='replace_state')return;
        if(command.prev_state_ref&&!same(command.prev_state_ref,ref()))return;
        window.seek=command.seek_to;machine=command.state_machine;at=command.state_ref;load();
      };
      await new Promise(done=>ws.onopen=done);
    },ads);
    return page;
  }
  const playedNow=(page,count)=>page.waitForFunction(count=>played.length>=count,count,{timeout:5000}).then(()=>page.evaluate(()=>played));
  answer=()=>null;

  // One, two or an unnamed ad between songs are never started, whichever way leads on.
  let page=await open();
  push(replace(list(['S','A','A','S','B','S']),0));
  await playedNow(page,1);
  assert.equal(await page.evaluate(()=>machine.states[0].transitions.skip_next.state_index),3);
  assert.equal(await page.evaluate(()=>machine.states[0].transitions.show_next.state_index),3);
  assert.deepEqual(await page.evaluate(()=>machine.states.map(s=>s.state_id)),[0,1,2,3,4,5].map(i=>'m1-'+i),'places and names of the songs stay');
  await page.evaluate(async()=>{await advance();await advance();});
  assert.deepEqual(await page.evaluate(()=>played),['spotify:track:0','spotify:track:3','spotify:track:5']);
  assert.ok((await page.evaluate(()=>told)).some(t=>t.type==='ad'&&t.what==='taken out of the list'));
  assert.equal((await page.evaluate(()=>told.filter(t=>t.type==='state').pop())).next,false,'the end of the list is known');
  await page.close();

  // The first thing to play is an ad.
  page=await open();
  push(replace(list(['A','A','S','S']),0,{seek_to:'12000'}));
  assert.deepEqual(await playedNow(page,1),['spotify:track:2']);
  assert.equal(await page.evaluate(()=>seek),0);
  await page.close();

  // A paused start stays paused.
  page=await open();
  push(replace(list(['A','S']),0,{state_ref:{state_index:0,paused:true}}));
  await playedNow(page,1);
  assert.deepEqual(await page.evaluate(()=>at),{state_index:1,paused:true});
  await page.close();

  // The answer to a report brings the ad.
  answer=(url,body)=>JSON.parse(body).state_ref?.state_id==='m1-0'?{state_machine:list(['S','A','S']),updated_state_ref:{state_index:0,paused:false}}:null;
  page=await open();
  push(replace(list(['S']),0));
  await page.waitForFunction(()=>machine?.states.length===3);
  await page.evaluate(()=>advance());
  assert.deepEqual(await page.evaluate(()=>played),['spotify:track:0','spotify:track:2']);
  await page.close();

  // The list ends with an ad, and Spotify tells only then what comes next: the ad is left at once.
  answer=(url,body)=>JSON.parse(body).state_ref?.state_id==='m1-1'?{state_machine:list(['S','A','S','S']),updated_state_ref:{state_index:1,paused:false}}:null;
  page=await open();
  push(replace(list(['S','A']),0));
  await playedNow(page,1);
  await page.evaluate(()=>advance());
  const left=Date.now();
  assert.deepEqual(await playedNow(page,3),['spotify:track:0','spotify:ad:1','spotify:track:2']);
  assert.ok(Date.now()-left<1000,'the ad at the end of a list was not left at once');
  await page.waitForTimeout(1800);
  assert.equal(await page.evaluate(()=>played.length),3,'the player was moved on twice');
  await page.close();

  // An ad with nothing known after it that never ends: its sound is ended, and then the app is asked for help. Once.
  answer=()=>null;
  page=await open();
  push(replace(list(['S','A']),0));
  await playedNow(page,1);
  await page.evaluate(()=>{window.ends=0;const ad=new Audio();ad.addEventListener('ended',()=>ends++);
    Object.defineProperty(ad,'paused',{value:false});ad.play().catch(()=>{});return advance();});
  await page.waitForFunction(()=>told.some(t=>t.type==='stuck'),null,{timeout:10000});
  assert.ok(await page.evaluate(()=>ends)>0,'the end of the ad was not played out');
  await page.waitForTimeout(2000);
  assert.equal(await page.evaluate(()=>told.filter(t=>t.type==='stuck').length),1);
  await page.close();

  // A paused ad is not touched.
  page=await open();
  await page.evaluate(()=>fetch('/track-playback/v1/devices/d/state',{method:'PUT',body:'{"state_ref":{"state_id":"x","paused":true}}'}));
  await page.waitForTimeout(300);
  assert.equal((await page.evaluate(()=>told.filter(t=>t.type==='state').pop())).going,false);
  await page.close();

  // Ads that go in a circle, broken lists, other messages and other addresses go through as they are.
  page=await open();
  const circle=list(['S','A','A']);circle.states[2].transitions.advance={state_index:1,paused:false};
  push(replace(circle,0));await playedNow(page,1);
  assert.deepEqual(await page.evaluate(()=>machine),circle);
  const odd=['not json','{"type":"pong"}','{"uri":"hm://track-playback/v1/command","payloads":[{"type":"replace_state","state_machine":{"states":[null,{}],"tracks":null},"state_ref":{"state_index":9}}]}',
    '{"uri":"hm://track-playback/v1/command","payloads":[{"type":"set_volume","volume":3}]}'];
  const before=await page.evaluate(()=>raw.length);
  await page.evaluate(()=>{window.load=()=>{};});
  odd.forEach(push);
  await page.waitForFunction(n=>raw.length>=n,before+odd.length);
  assert.deepEqual(await page.evaluate(n=>raw.slice(n),before),odd);
  answer=()=>'not json';
  assert.equal(await page.evaluate(()=>fetch('/track-playback/v1/devices/d/state',{method:'PUT',body:'{}'}).then(r=>r.text())),'not json');
  answer=()=>JSON.stringify({state_machine:list(['S','A','S'])});
  assert.equal(await page.evaluate(()=>fetch('/other').then(r=>r.json()).then(b=>b.state_machine.states[0].transitions.advance.state_index)),1);
  assert.equal(await page.evaluate(()=>fetch('/track-playback/v1/devices/d/state_conflict',{method:'POST',body:'{}'}).then(r=>r.json()).then(b=>b.state_machine.states[0].transitions.advance.state_index)),2);
  await page.close();

  // With the ad blocker off nothing changes.
  answer=()=>null;
  page=await open(true);
  push(replace(list(['S','A','S']),0));
  await playedNow(page,1);
  await page.evaluate(()=>advance());
  assert.deepEqual(await page.evaluate(()=>played),['spotify:track:0','spotify:ad:1']);
  assert.ok(!(await page.evaluate(()=>told)).some(t=>t.type!=='state'));
  await browser.close();server.close();socket.destroy();
  console.log('PASS: ads are taken out of Spotify\'s list, an ad that gets through is left, and everything else stays as it is.');
})().catch(error=>{console.error(error);process.exit(1);});
