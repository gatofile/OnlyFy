const assert=require("node:assert/strict"),fs=require("node:fs");
const {chromium}=require("playwright-core");
(async()=>{
 const browser=await chromium.launch({executablePath:process.env.CHROME||"/usr/bin/chromium",headless:true,args:["--no-sandbox"]});
 try {
 const page=await browser.newPage({viewport:{width:430,height:900}});
 await page.route("https://open.spotify.com/**",route=>route.fulfill({contentType:"text/html; charset=utf-8",body:`<!doctype html>
 <aside id="Desktop_LeftSidebar_Id"><button aria-pressed="true" onclick="window.filterClicks++">Playlists</button>
 <div data-testid="your-library-item" role="button" onclick="openEntity('/playlist/music')">
 <img src="https://mosaic.scdn.co/300/music"><span data-encore-id="text">Music</span><small>Playlist · gato_file</small></div></aside>
 <main id="main-view"></main><script>
 window.filterClicks=0;window.playCount=0;
 function openEntity(path){history.pushState({},'',path);render()}
 function render(){const root=document.querySelector('main');
 if(location.pathname==='/') root.innerHTML=\`
 <div><img src="https://i.scdn.co/image/juice"><a href="/artist/juice">Juice WRLD</a></div>
 <div><img src="https://i.scdn.co/image/na"><a href="/playlist/na">Na Zona</a></div>
 <section><h2>Albums featuring songs you like</h2>
 <article data-testid="card"><img src="https://i.scdn.co/image/trex"><a href="/album/trex">UM DIA VAIS PERCEBER</a></article>
 <article data-testid="card"><img src="https://i.scdn.co/image/van"><a href="/album/van">tá calor e a culpa é tua</a></article></section>
 <section><h2>Your top mixes</h2><a href="/playlist/mix">Mix</a></section>\`;
 else root.innerHTML=\`
 <div data-testid="action-bar"><button data-testid="play-button">Play all</button></div>
 <h2>Popular</h2><div data-testid="tracklist-row"><img src="https://i.scdn.co/image/lucid"><a href="/track/lucid">Lucid Dreams</a><a href="/artist/juice">Juice WRLD</a><a href="/album/goodbye">Goodbye</a><button data-testid="play-track-button" onclick="window.playCount++">Play</button></div>
 <div data-testid="tracklist-row"><span data-testid="tracklist-row-title">Hate Me</span><a href="/artist/ellie">Ellie Goulding</a><button data-testid="play-track-button" onclick="window.playCount++">Play</button></div>
 <section><h2>Discography</h2><a href="/album/other">Other album</a></section>\`;
 }
 document.addEventListener('click',e=>{const a=e.target.closest('a[href]');if(a){e.preventDefault();openEntity(a.getAttribute('href'))}});
 render();
 </script>`}));
 await page.route("https://i.scdn.co/**",r=>r.abort());
 await page.route("https://mosaic.scdn.co/**",r=>r.abort());
 await page.goto("https://open.spotify.com/");
 await page.addScriptTag({content:fs.readFileSync("app/src/main/assets/appearance/car-catalog.js","utf8")});
 const req=(action,target)=>page.evaluate(([action,target])=>onlyfyCatalog({action,target,allowScroll:false},{cancelled:false}),[action,target]);
 let home=await req("browse","home");
 assert.deepEqual(home.items.map(x=>x.title),["Juice WRLD","Na Zona","UM DIA VAIS PERCEBER","tá calor e a culpa é tua","Mix"]);
 assert.equal(home.items[0].artwork,"https://i.scdn.co/image/juice");
 assert.deepEqual(home.libraryItems.map(x=>x.title),["Music"]);
 assert.equal(home.items[2].group,"Albums featuring songs you like");
 assert.equal(home.items[3].artwork,"https://i.scdn.co/image/van");
 let lib=await req("browse","library");
 assert.deepEqual(lib.items.map(x=>x.title),["Music"]);
 assert.equal(lib.items[0].artwork,"https://mosaic.scdn.co/300/music");
 assert.equal(await page.evaluate(()=>window.filterClicks),0);
 let detail=await req("browse",lib.items[0].path);
 assert.deepEqual(detail.items.filter(x=>!x.playAll).map(x=>x.title),["Lucid Dreams","Hate Me"]);
 await page.evaluate(()=>openEntity('/'));
 let artist=await req("browse","/artist/juice");
 assert.deepEqual(artist.items.filter(x=>!x.playAll).map(x=>x.title),["Lucid Dreams","Hate Me"]);
 assert.ok(artist.items.filter(x=>!x.playAll).every(x=>x.path.includes("/track/")));
 assert.equal(artist.items[1].artwork,"https://i.scdn.co/image/lucid");
 await req("play","/track/lucid");
 assert.equal(await page.evaluate(()=>window.playCount),1);
 await req("play",artist.items.find(x=>x.title==="Hate Me").path);
 assert.equal(await page.evaluate(()=>window.playCount),2);
 console.log("PASS: real DOM shelf order, sibling artwork, unchanged library filters, playlist and artist song-only lists, track tap playback");
 }finally{await browser.close()}
})().catch(e=>{console.error(e);process.exitCode=1});
