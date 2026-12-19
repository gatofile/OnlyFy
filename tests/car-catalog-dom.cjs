const assert=require("node:assert/strict"),fs=require("node:fs");
const {chromium}=require("playwright-core");
(async()=>{
 const browser=await chromium.launch({executablePath:process.env.CHROME||"/usr/bin/chromium",headless:true,args:["--no-sandbox"]});
 try {
 const page=await browser.newPage({viewport:{width:430,height:900}});
 await page.route("https://open.spotify.com/**",route=>route.fulfill({contentType:"text/html; charset=utf-8",body:`<!doctype html>
 <aside id="Desktop_LeftSidebar_Id"><button aria-pressed="true" onclick="window.filterClicks++">Playlists</button>
 <div role="grid" aria-label="Filters"><button>Preferences</button></div><div role="grid" aria-label="Your Library"><div role="row" onclick="openEntity('/playlist/music')"><div role="gridcell"><div data-encore-id="listRow">
 <img src="https://mosaic.scdn.co/300/music"><span data-encore-id="text">Music</span><small>Playlist · gato_file</small></div></div></div></div></aside>
 <main id="main-view"></main><script>
 window.filterClicks=0;window.playCount=0;window.listPlays=0;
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
 <div data-testid="playlist-header"><button data-testid="play-button" onclick="window.listPlays++">Play all</button></div>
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
 assert.equal((await req("prepareList","/playlist/music")).ok,true);
 assert.equal((await req("playList","/playlist/music")).ok,true);
 assert.equal(await page.evaluate(()=>window.listPlays),1);
 // The compact rail can expose filters but mount the real list elsewhere.
 await page.evaluate(()=>{
   openEntity("/");
   const row=document.querySelector('[aria-label="Your Library"]');
   const portal=document.createElement("div");
   portal.setAttribute("data-testid","your-library-items");
   portal.append(row);document.body.append(portal);
   row.querySelector("small").remove();
 });
 const libAgain=await req("browse","library");
 assert.deepEqual(libAgain.items.map(x=>x.title),["Music"]);
 const reopen=await req("browse",libAgain.items[0].path);
 assert.equal(reopen.ok,true);assert.ok(reopen.items.some(x=>x.title==="Lucid Dreams"));
 // Some rendered saved playlists use only plain divs and artwork.
 await page.evaluate(()=>{
   openEntity("/");
   const portal=document.querySelector('[data-testid="your-library-items"]');
   document.querySelector("#Desktop_LeftSidebar_Id button").removeAttribute("aria-pressed");
   portal.innerHTML='<div style="display:flex"><img src="https://mosaic.scdn.co/300/music"><div><p>Music</p><p>Playlist • gato_file</p></div></div>';
   portal.querySelector('p').onclick=()=>{
     history.pushState({},'','/playlist/music');
     setTimeout(()=>{
       render();
       const tracks=document.querySelectorAll('[data-testid="tracklist-row"]');
       for(const row of tracks){row.removeAttribute('data-testid');row.setAttribute('role','row');}
     },300);
   };
 });
 const plainLibrary=await req("browse","library");
 assert.deepEqual(plainLibrary.items.map(x=>[x.title,x.subtitle]),[["Music","Playlist • gato_file"]]);
 const plainDetail=await req("browse",plainLibrary.items[0].path);
 assert.equal(plainDetail.ok,true);assert.ok(plainDetail.items.some(x=>x.title==='Hate Me'));
 await page.evaluate(()=>openEntity('/'));
 let artist=await req("browse","/artist/juice");
 assert.deepEqual(artist.items.filter(x=>!x.playAll).map(x=>x.title),["Lucid Dreams","Hate Me"]);
 assert.ok(artist.items.filter(x=>!x.playAll).every(x=>x.path.includes("/track/")));
 assert.equal(artist.items[1].artwork,"https://i.scdn.co/image/lucid");
 await req("play","/track/lucid");
 assert.equal(await page.evaluate(()=>window.playCount),1);
 await req("play",artist.items.find(x=>x.title==="Hate Me").path);
 assert.equal(await page.evaluate(()=>window.playCount),2);

 await page.evaluate(()=>{
   const control=document.createElement("button");
   control.setAttribute("data-testid","control-button-queue");
   control.setAttribute("aria-controls","actual-queue");
   control.setAttribute("aria-pressed","false");
   control.onclick=()=>{
     control.setAttribute("aria-pressed","true");
     const aside=document.createElement("aside");
     aside.id="actual-queue";aside.setAttribute("data-testid","right-sidebar");
     aside.innerHTML='<h2>Queue</h2><div role="listitem"><a href="/artist/queueartist" data-encore-id="text">Queue Artist</a><span data-testid="queue-track-title">Upcoming song</span><button data-testid="play-track-button">Play</button></div>';
     aside.querySelector("button").onclick=()=>window.playCount++;
     document.body.append(aside);
   };
   document.body.append(control);
 });
 const queue=await req("browse","queue");
 assert.deepEqual(queue.items.map(x=>[x.title,x.subtitle]),[["Upcoming song","Queue Artist"]]);
 assert.equal((await req("play",queue.items[0].path)).ok,true);
 assert.equal(await page.evaluate(()=>window.playCount),3);
 await page.evaluate(()=>document.querySelector('[data-testid="queue-track-title"]').textContent="Next song");
 const changed=await req("queueSnapshot","queue");
 assert.deepEqual(changed.items.map(x=>x.title),["Next song"]);
 await page.evaluate(()=>document.querySelector("#actual-queue").innerHTML='<h2>Queue</h2><div data-testid="empty-queue">Your queue is empty</div>');
 const empty=await req("queueSnapshot","queue");assert.equal(empty.ok,true);assert.deepEqual(empty.items,[]);
 await page.evaluate(()=>{
   history.pushState({},"","/search/Juice%20WRLD");
   document.querySelector("main").innerHTML='<section><h2>Songs</h2>'+Array.from({length:35},(_,i)=>'<div data-testid="tracklist-row"><a href="/track/song'+i+'">Song '+i+'</a></div>').join("")+'</section><section><h2>Artists</h2><article data-testid="card"><a href="/artist/juice">Juice WRLD</a></article></section>';
 });
 const search=await req("searchBrowse","Juice WRLD");
 assert.equal(search.items[0].path,"/artist/juice");
 const artistFromSearch=await req("browse",search.items[0].path);
 assert.ok(artistFromSearch.items.some(x=>x.title==="Lucid Dreams"));
 await page.evaluate(()=>{
   history.pushState({},"","/search/Delayed%20song");
   document.querySelector("main").innerHTML="<section><h2>Artists</h2><a href=\"/artist/juice\">Juice WRLD</a></section>";
   setTimeout(()=>{document.querySelector("main").insertAdjacentHTML("beforeend",'<div role="row"><span data-testid="track-title">Delayed song</span><a href="/artist/juice">Juice WRLD</a><button data-testid="play-track-button">Play</button></div>');},500);
 });
 const delayed=await req("searchBrowse","Delayed song");assert.ok(delayed.items.some(x=>x.title==="Delayed song"));
 console.log("PASS: queue in a controlled sidebar, playable linkless queue row and artist search priority");
 console.log("PASS: real DOM shelf order, sibling artwork, unchanged library filters, playlist and artist song-only lists, track tap playback");
 }finally{await browser.close()}
})().catch(e=>{console.error(e);process.exitCode=1});
