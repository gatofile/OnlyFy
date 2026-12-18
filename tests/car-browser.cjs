const vm=require('vm'), fs=require('fs'), assert=require('assert/strict');
let listener, sent, plays=0, handshake=false, shuffle=false, repeat=0;
function link(href,text,row=null){return {textContent:text,getAttribute:n=>n==='href'?href:null,querySelector:()=>null,closest:()=>row,click(){location.pathname=href;main.textContent='Loaded '+href;}};}
const play={disabled:false,getAttribute:()=> 'Play',click:()=>plays++};
const artist=link('/artist/abc','Artist');
const track=link('/track/xyz','Test song',{querySelectorAll:()=>[artist],querySelector:()=>play});
const list=[link('/playlist/p1','My playlist'),artist,link('/album/alb','Album'),link('https://elsewhere.test/track/evil','Bad')];
let expanded=0, selected=0;
const uriItem={textContent:'New saved album',getAttribute:n=>n==='data-uri'?'spotify:album:album2':null,querySelector:()=>null,closest:()=>null};
const filter={textContent:'Albums',getAttribute:()=>null,click:()=>selected++};
const library={querySelectorAll:s=>s==='a[href]'?list:s==='[data-uri],[data-context-uri]'?[uriItem]:s.includes('role=tab')?[filter]:[],clientHeight:0,scrollHeight:0};
const localTrack={isConnected:true,textContent:'Rendered track',getAttribute:()=>null,
 matches:()=>true,querySelector:s=>s.includes('internal-track-link')?{textContent:'Rendered track',getAttribute:()=>null}:s.includes('play-button')?play:null,
 querySelectorAll:()=>[]};
const main={querySelectorAll:s=>s==='a[href]'?[track,artist]:s.includes('queue-track')?[localTrack]:[],querySelector:s=>s.includes('action-bar')?play:null,textContent:'Home',clientHeight:0,scrollHeight:0};
const location={origin:'https://open.spotify.com',pathname:'/'};
const window={};window.top=window;window.dispatchEvent=()=>{};
const shortcut={getAttribute:()=>expanded?'true':'false',click:()=>expanded++};
const shuffleButton={disabled:false,getAttribute:name=>name==='aria-pressed'?String(shuffle):null,click:()=>shuffle=!shuffle};
const repeatButton={disabled:false,getAttribute:name=>name==='aria-label'?['Enable repeat','Enable repeat one','Disable repeat'][repeat]:null,querySelector:()=>null,click:()=>repeat=(repeat+1)%3};
const document={querySelector:s=>s.includes('control-button-shuffle')?shuffleButton:s.includes('control-button-repeat')?repeatButton:s==='#onlyfy-library'?shortcut:s.includes('Desktop_LeftSidebar_Id')?library:s.includes('main-view')?main:null,querySelectorAll:s=>[...list,track]};
const context={window,document,location,URL,history:{pushState(a,b,p){location.pathname=p;main.textContent=p;}},PopStateEvent:class{},getComputedStyle:()=>({overflowY:'visible'}),setTimeout,Date,Map,browser:{runtime:{connectNative:application=>{assert.match(application,/^\w+(\.\w+)*$/);return {onMessage:{addListener:fn=>listener=fn},postMessage:msg=>{if(msg.ready)handshake=true;else if(!msg.type)sent(msg)}}}}}};
vm.runInNewContext(fs.readFileSync('app/src/main/assets/appearance/car-browser.js','utf8'),context);
let id=0; const req=(action,target)=>new Promise(resolve=>{sent=resolve;listener({id:++id,action,target})});
(async()=>{
assert.equal(handshake,true);
let r=await req('browse','library');assert.ok(r.items.some(x=>x.title==='My playlist'));assert.ok(r.items.some(x=>x.title==='Album'));assert.ok(r.items.some(x=>x.title==='Artist'));
r=await req('browse','search');assert.equal(r.redirect,'/search');
location.pathname='/search';r=await req('browse','search');assert.ok(r.items.some(x=>x.title==='Test song'));
location.pathname='/';
r=await req('control','shuffle');assert.equal(r.ok,true);assert.equal(r.controls.shuffle,1);
r=await req('control','shuffle');assert.equal(r.ok,true);assert.equal(r.controls.shuffle,0);
for(const expected of [1,2,0]) {r=await req('control','repeat');assert.equal(r.ok,true);assert.equal(r.controls.repeat,expected);}
r=await req('control','unknown');assert.equal(r.ok,false);
r=await req('browse','playlists');assert.equal(r.items.length,1);assert.equal(r.items[0].title,'My playlist');
r=await req('browse','artists');assert.equal(r.items[0].path,'/artist/abc');
r=await req('browse','albums');assert.equal(r.items[0].path,'/album/alb');assert.equal(r.items[1].path,'/album/album2');assert.equal(expanded,1);assert.equal(selected,1);
r=await req('browse','/playlist/p1');assert.equal(r.items[0].playAll,true);assert.equal(r.items[1].title,'Test song');
r=await req('play','/track/xyz');assert.equal(r.ok,true);assert.equal(plays,1);
r=await req('browse','/playlist/p1');const rendered=r.items.find(x=>x.title==='Rendered track');assert.ok(rendered.path.startsWith('/onlyfy-local/track/'));
r=await req('play',rendered.path);assert.equal(r.ok,true);assert.equal(plays,2);
r=await req('searchBrowse','Test song');assert.equal(r.redirect,'/search/Test%20song');
location.pathname='/search/Test%20song';r=await req('searchBrowse','Test song');assert.equal(r.ok,true);assert.ok(r.items.some(x=>x.title==='Test song'&&x.group==='Songs'));assert.equal(plays,2);
r=await req('browse','songs');assert.equal(r.redirect,'/collection/tracks');
r=await req('play','/track/notlinked');assert.equal(r.redirect,'/track/notlinked');
r=await req('play','https://elsewhere.test/track/evil');assert.equal(r.ok,false);assert.equal(plays,2);
console.log('PASS: simulated mixed library, discovery tab, shuffle/repeat, library categories, playlist track list, exact track playback, rendered row playback, readiness handshake, full-navigation fallback, external path rejection');
})().catch(err=>{console.error(err);process.exit(1)});
