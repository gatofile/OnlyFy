const vm=require('vm'), fs=require('fs'), assert=require('assert/strict');
let listener, sent, plays=0;
function link(href,text,row=null){return {textContent:text,getAttribute:n=>n==='href'?href:null,querySelector:()=>null,closest:()=>row,click(){location.pathname=href;main.textContent='Loaded '+href;}};}
const play={disabled:false,getAttribute:()=> 'Play',click:()=>plays++};
const artist=link('/artist/abc','Artist');
const track=link('/track/xyz','Test song',{querySelectorAll:()=>[artist],querySelector:()=>play});
const list=[link('/playlist/p1','My playlist'),artist,link('/album/alb','Album'),link('https://elsewhere.test/track/evil','Bad')];
let expanded=0, selected=0;
const uriItem={textContent:'New saved album',getAttribute:n=>n==='data-uri'?'spotify:album:album2':null,querySelector:()=>null,closest:()=>null};
const filter={textContent:'Albums',getAttribute:()=>null,click:()=>selected++};
const library={querySelectorAll:s=>s==='a[href]'?list:s==='[data-uri],[data-context-uri]'?[uriItem]:s.includes('role=tab')?[filter]:[],clientHeight:0,scrollHeight:0};
const main={querySelectorAll:s=>s==='a[href]'?[track,artist]:[],querySelector:s=>s.includes('action-bar')?play:null,textContent:'Home',clientHeight:0,scrollHeight:0};
const location={origin:'https://open.spotify.com',pathname:'/'};
const window={};window.top=window;window.dispatchEvent=()=>{};
const shortcut={getAttribute:()=>expanded?'true':'false',click:()=>expanded++};
const document={querySelector:s=>s==='#onlyfy-library'?shortcut:s.includes('Desktop_LeftSidebar_Id')?library:s.includes('main-view')?main:null,querySelectorAll:s=>[...list,track]};
const context={window,document,location,URL,history:{pushState(a,b,p){location.pathname=p;main.textContent=p;}},PopStateEvent:class{},getComputedStyle:()=>({overflowY:'visible'}),setTimeout,Date,Map,browser:{runtime:{connectNative:()=>({onMessage:{addListener:fn=>listener=fn},postMessage:msg=>sent(msg)})}}};
vm.runInNewContext(fs.readFileSync('app/src/main/assets/appearance/car-browser.js','utf8'),context);
let id=0; const req=(action,target)=>new Promise(resolve=>{sent=resolve;listener({id:++id,action,target})});
(async()=>{
let r=await req('browse','playlists');assert.equal(r.items.length,1);assert.equal(r.items[0].title,'My playlist');
r=await req('browse','artists');assert.equal(r.items[0].path,'/artist/abc');
r=await req('browse','albums');assert.equal(r.items[0].path,'/album/alb');assert.equal(r.items[1].path,'/album/album2');assert.equal(expanded,1);assert.equal(selected,1);
r=await req('browse','/playlist/p1');assert.equal(r.items[0].playAll,true);assert.equal(r.items[1].title,'Test song');
r=await req('play','/track/xyz');assert.equal(r.ok,true);assert.equal(plays,1);
r=await req('play','https://elsewhere.test/track/evil');assert.equal(r.ok,false);assert.equal(plays,1);
console.log('PASS: simulated car library categories, playlist track list, exact track playback, external path rejection');
})().catch(err=>{console.error(err);process.exit(1)});
