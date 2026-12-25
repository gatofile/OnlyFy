const vm=require('vm'), fs=require('fs'), assert=require('assert/strict');
let listener, sent, plays=0, handshake=false, shuffle=false, repeat=0;
function link(href,text,row=null){return {textContent:text,getAttribute:n=>n==='href'?href:null,querySelector:()=>null,closest:s=>s.startsWith('footer')||s.includes('language-')?null:row,contains:()=>false,compareDocumentPosition:()=>4,click(){location.pathname=href;main.textContent='Loaded '+href;}};}
const play={disabled:false,getAttribute:()=> 'Play',click:()=>plays++};
const artist=link('/artist/abc','Artist');
const track=link('/track/xyz','Test song',{querySelectorAll:()=>[artist],querySelector:()=>play,contains:other=>other===track||other===artist});
const list=[link('/playlist/p1','My playlist'),artist,link('/album/alb','Album'),link('https://elsewhere.test/track/evil','Bad')];
let expanded=0, selected=0;
const uriItem={textContent:'New saved album',getAttribute:n=>n==='data-uri'?'spotify:album:album2':null,querySelector:()=>null,closest:()=>null};
const filter={textContent:'Albums',getAttribute:()=>null,click:()=>selected++};
const library={querySelectorAll:s=>s==='a[href],[data-uri],[data-context-uri],[data-spotify-uri],[data-entity-uri]'?[...list,uriItem]:s.includes('role=tab')?[filter]:[],clientHeight:0,scrollHeight:0};
const localTrack={isConnected:true,closest:()=>null,contains:()=>false,compareDocumentPosition:()=>2,textContent:'Rendered track',getAttribute:()=>null,
 matches:()=>true,querySelector:s=>s.includes('internal-track-link')?{textContent:'Rendered track',getAttribute:()=>null}:s.includes('play-button')?play:null,
 querySelectorAll:()=>[]};
const main={querySelectorAll:s=>s==='a[href],[data-uri],[data-context-uri],[data-spotify-uri],[data-entity-uri]'?[track,artist]:s.includes('queue-track')?[localTrack]:[],querySelector:s=>s.includes('action-bar')?play:null,textContent:'Home',clientHeight:0,scrollHeight:0};
const location={origin:'https://open.spotify.com',pathname:'/'};
const window={};window.top=window;window.dispatchEvent=()=>{};
const shortcut={getAttribute:()=>expanded?'true':'false',click:()=>expanded++};
const shuffleButton={disabled:false,getAttribute:name=>name==='aria-pressed'?String(shuffle):null,click:()=>shuffle=!shuffle};
const repeatButton={disabled:false,getAttribute:name=>name==='aria-label'?['Enable repeat','Enable repeat one','Disable repeat'][repeat]:null,querySelector:()=>null,click:()=>repeat=(repeat+1)%3};
let queueOpen=false,queueReady=false;
const queueButton={click(){queueOpen=true;setTimeout(()=>queueReady=true,180);}};
const queuePanel={querySelectorAll:s=>s==='a[href],[data-uri],[data-context-uri],[data-spotify-uri],[data-entity-uri]'?(queueReady?[track]:[]):[],querySelector:()=>null};
const document={querySelector:s=>s.includes('control-button-queue')?queueButton:s.includes('queue-panel')?(queueOpen?queuePanel:null):s.includes('control-button-shuffle')?shuffleButton:s.includes('control-button-repeat')?repeatButton:s==='#onlyfy-library'?shortcut:s.includes('Desktop_LeftSidebar_Id')?library:s.includes('main-view')?main:null,querySelectorAll:s=>s.includes("Desktop_LeftSidebar_Id")?[library]:[...list,track]};
const context={window,document,location,URL,history:{pushState(){},replaceState(){}},PopStateEvent:class{},getComputedStyle:()=>({overflowY:'visible'}),setTimeout,Date,Map,browser:{runtime:{connectNative:application=>{assert.match(application,/^\w+(\.\w+)*$/);return {onMessage:{addListener:fn=>listener=fn},postMessage:msg=>{if(msg.ready)handshake=true;else if(!msg.type)sent(msg)}}}}}};
context.globalThis=context;
vm.runInNewContext(fs.readFileSync('app/src/main/assets/appearance/car-catalog.js','utf8'),context);
let id=0; const req=(action,target)=>context.onlyfyCatalog({id:++id,action,target},{cancelled:false});
(async()=>{
 let r=await req('browse','home');assert.ok(r.items.some(x=>x.title==='Test song'));
 r=await req('browse','queue');assert.equal(queueOpen,true);assert.ok(r.items.some(x=>x.title==='Test song'));
 r=await req('browse','library');assert.ok(r.items.some(x=>x.title==='My playlist'));assert.ok(r.items.some(x=>x.title==='Album'));
 r=await req('browse','playlists');assert.equal(r.items[0].path,'/playlist/p1');
 r=await req('browse','/playlist/p1');assert.ok(r.items.some(x=>x.title==='Test song'));assert.ok(r.items.some(x=>x.playAll));
 assert.equal(plays,0,'browse never starts playback');
 r=await req('play','/track/xyz');assert.equal(r.ok,true);assert.equal(plays,1);
 r=await req('searchBrowse','Test song');assert.equal(r.redirect,'/search/Test%20song');
 location.pathname='/search/Test%20song';main.textContent='Search Test song';r=await req('searchBrowse','Test song');assert.ok(r.items.some(x=>x.title==='Test song'));
 r=await req('play','https://elsewhere.test/track/evil');assert.equal(r.ok,false);assert.equal(plays,1);
 console.log('PASS: home, delayed queue, rendered library, playlist, track selection, search and external URL rejection');
})().catch(e=>{console.error(e);process.exitCode=1;});

