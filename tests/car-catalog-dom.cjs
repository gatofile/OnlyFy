const assert=require("node:assert/strict"),fs=require("node:fs");
const {chromium}=require("playwright-core");
(async()=>{
 const browser=await chromium.launch({executablePath:process.env.CHROME||"/usr/bin/chromium",headless:true,args:["--no-sandbox"]});
 try {
 const page=await browser.newPage({viewport:{width:430,height:900}});
 await page.route("https://open.spotify.com/**",route=>route.fulfill({contentType:"text/html; charset=utf-8",body:`<!doctype html>
 <aside id="Desktop_LeftSidebar_Id"><button aria-pressed="true" onclick="window.filterClicks++;this.setAttribute('aria-pressed','false')">Playlists</button>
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
 const req=async(action,target,extra={})=>{
   let result=await page.evaluate(([action,target,extra])=>onlyfyCatalog({action,target,allowScroll:false,...extra},{cancelled:false}),[action,target,extra]);
   if(result.redirect && /^\/(playlist|album|artist)\//.test(result.redirect)){
     const resolvedRoute=result.redirect;
     await page.evaluate(p=>openEntity(p),resolvedRoute);
     result=await page.evaluate(([action,target,extra,resolvedRoute])=>onlyfyCatalog({action,target,allowScroll:false,...extra,resolvedRoute},{cancelled:false}),[action,target,extra,resolvedRoute]);
   }
   return result;
 };
 let home=await req("browse","home");
 assert.deepEqual(home.items.map(x=>x.title),["Juice WRLD","Na Zona","UM DIA VAIS PERCEBER","tá calor e a culpa é tua","Mix"]);
 assert.equal(home.items[0].artwork,"https://i.scdn.co/image/juice");
 assert.equal(home.libraryItems,undefined,"Filtered snapshots must not replace the all-items library");
 assert.equal(home.items[2].group,"Albums featuring songs you like");
 assert.equal(home.items[3].artwork,"https://i.scdn.co/image/van");
 let lib=await req("browse","library");
 assert.deepEqual(lib.items.map(x=>x.title),["Music"]);
 assert.equal(lib.items[0].artwork,"https://mosaic.scdn.co/300/music");
 assert.equal(await page.evaluate(()=>window.filterClicks),1);
 let detail=await req("browse",lib.items[0].path);
 assert.deepEqual(detail.items.filter(x=>!x.playAll).map(x=>x.title),["Lucid Dreams","Hate Me"]);
 assert.equal((await req("prepareList","/playlist/music")).ok,true);
 assert.equal((await req("playList","/playlist/music")).ok,true);
 assert.equal(await page.evaluate(()=>window.listPlays),0);
 assert.equal(await page.evaluate(()=>window.playCount),1);
 await page.evaluate(()=>window.playCount=0);
 // The compact rail can expose filters but mount the real list elsewhere.
 await page.evaluate(()=>{
   openEntity("/");
   document.querySelector("#Desktop_LeftSidebar_Id button").setAttribute("aria-pressed","true");
   const row=document.querySelector('[aria-label="Your Library"]');
   const portal=document.createElement("div");
   portal.setAttribute("data-testid","your-library-items");
   portal.append(row);document.body.append(portal);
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
       for(const row of tracks){row.removeAttribute('data-testid');row.removeAttribute('role');}
     },300);
   };
 });
 const plainLibrary=await req("browse","library");
 assert.deepEqual(plainLibrary.items.map(x=>[x.title,x.subtitle]),[["Music","Playlist • gato_file"]]);
 const plainDetail=await req("browse",plainLibrary.items[0].path);
 assert.equal(plainDetail.ok,true);assert.ok(plainDetail.items.some(x=>x.title==='Hate Me'));
 await page.evaluate(()=>{
   const filters=document.querySelector("#Desktop_LeftSidebar_Id");
   const rail=document.querySelector('[data-testid="your-library-items"]');
   filters.innerHTML='<button aria-selected="true">Playlists</button>';
   rail.innerHTML='<a href="/playlist/music">Music</a>';
   filters.querySelector("button").onclick=event=>{
     event.currentTarget.setAttribute("aria-selected","false");
     rail.insertAdjacentHTML("beforeend",'<a href="/artist/juice">Juice WRLD</a><a href="/album/album2093">2093</a>');
     const pinned=document.createElement("aside");
     pinned.dataset.testid="library-content";
     pinned.innerHTML='<div data-uri="spotify:collection:tracks" aria-label="Liked Songs"></div>';
     document.body.append(pinned);
   };
 });
 const mixedLibrary=await req("browse","library");
 assert.deepEqual(mixedLibrary.items.map(x=>x.path),["/playlist/music","/artist/juice","/album/album2093","/collection/tracks"]);
 await page.evaluate(()=>{
   const rail=document.querySelector('[data-testid="your-library-items"]');
   rail.querySelector('[href="/artist/juice"]').remove();
   const artists=document.createElement("div");
   artists.setAttribute("data-testid","library-list");
   document.body.append(artists);
   const button=document.createElement("button");
   button.textContent="Artists";
   button.setAttribute("aria-pressed","false");
   document.querySelector("#Desktop_LeftSidebar_Id").append(button);
   const appendArtist=()=>artists.insertAdjacentHTML("beforeend",'<a href="/artist/juice">Juice WRLD</a>');
   setTimeout(appendArtist,250);
   button.onclick=()=>{
     const active=button.getAttribute("aria-pressed")==="true";
     button.setAttribute("aria-pressed",String(!active));
     artists.replaceChildren();
     setTimeout(appendArtist,250);
   };
 });
 for(let i=0;i<2;i++){
   const stable=await req("browse","library");
   assert.ok(stable.items.some(row=>row.path==="/artist/juice"),"Artists remain available when reopening Library");
 }
 await page.evaluate(()=>{
   const duplicate=document.createElement("div");
   duplicate.dataset.testid="library-list";
   duplicate.innerHTML='<a href="/artist/seen">Already rendered artist</a>';
   document.body.append(duplicate);
   const filter=[...document.querySelectorAll('#Desktop_LeftSidebar_Id button')].find(button=>button.textContent==="Artists");
   filter.setAttribute("aria-pressed","true");
   const original=filter.onclick;
   filter.onclick=event=>{duplicate.remove(); original(event);};
 });
 const captured=await req("browse","library");
 assert.ok(!captured.items.some(item=>item.path==="/artist/seen"),"Do not mix stale filtered rows into the current Library");
 assert.ok(captured.items.some(item=>item.path==="/artist/juice"));
 for(const filter of ["artists","playlists","artists"]){
   const list=await req("browse",filter);
   assert.ok(list.ok,filter+" loads after switching Library filters");
   if(filter==="artists")assert.deepEqual(list.items.map(row=>row.path),["/artist/juice"]);
   else assert.deepEqual(list.items.map(row=>row.path),["/playlist/music","/collection/tracks"]);
 }
 await page.evaluate(()=>openEntity('/'));
 const artistWhilePlaying=await page.evaluate(()=>onlyfyCatalog({
   action:"browse",target:"/artist/juice",entry:{source:"library"}
 },{preservePlayback:true}));
 assert.ok(artistWhilePlaying.items.some(item=>item.title==="Lucid Dreams"));
 await page.evaluate(()=>openEntity('/'));
 const missingArtistWhilePlaying=await page.evaluate(()=>onlyfyCatalog({
   action:"browse",target:"/artist/missing",entry:{source:"library"}
 },{preservePlayback:true}));
 assert.deepEqual(missingArtistWhilePlaying,{ok:false,preservePlayback:true});
 const revisitedArtist=await page.evaluate(async ()=>{
   openEntity("/");
   document.querySelectorAll('a[href="/artist/juice"]').forEach(link=>link.remove());
   const input=document.createElement("input");
   input.dataset.testid="search-input";
   input.oninput=()=>{
     history.pushState({},"","/search/"+encodeURIComponent(input.value));
     document.querySelector("main").innerHTML='<section><a href="/artist/juice">Juice WRLD</a></section>';
   };
   document.body.append(input);
   try {
     const before=window.playCount;
     const result=await onlyfyCatalog({
       action:"browse",target:"/artist/juice",entry:{source:"/",title:"Juice WRLD"}
     },{preservePlayback:true});
     return {result,pathname:location.pathname,untouched:window.playCount===before};
   } finally { input.remove(); }
 });
 assert.ok(revisitedArtist.result.items.some(item=>item.path==="/track/lucid"));
 assert.equal(revisitedArtist.pathname,"/artist/juice", "Reopening an artist must load the real Spotify page");
 assert.equal(revisitedArtist.untouched,true,"Opening the artist must not start another song");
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
 await page.evaluate(()=>setTimeout(()=>{
   document.querySelector('[data-testid="queue-track-title"]').textContent="Fresh queue after opening";
 },250));
 const reopenedQueue=await req("browse","queue");
 assert.deepEqual(reopenedQueue.items.map(x=>x.title),["Fresh queue after opening"]);
 // The button says that the queue is open, but it is not.
 await page.evaluate(()=>{
   const button=document.querySelector('[data-testid="control-button-queue"]'),panel=document.querySelector("#actual-queue"),before=button.onclick;
   panel.remove();button.setAttribute("aria-pressed","true");
   button.onclick=()=>{
     const open=button.getAttribute("aria-pressed")!=="true";
     button.setAttribute("aria-pressed",String(open));
     if(open){document.body.append(panel);button.onclick=before;button.removeAttribute("aria-pressed");}
   };
 });
 assert.deepEqual((await req("browse","queue")).items.map(x=>x.title),["Fresh queue after opening"]);
 await page.evaluate(()=>document.querySelector('[data-testid="queue-track-title"]').textContent="Next song");
 const changed=await req("browse","queue");
 assert.deepEqual(changed.items.map(x=>x.title),["Next song"]);
 await page.evaluate(()=>{
   const row=(id,title,position)=>`<div data-testid="queue-track-row"><a href="/track/${id}">${title}</a><button data-testid="play-track-button" onclick="window.queuePlayed=${position}">Play</button></div>`;
   document.querySelector("#actual-queue").innerHTML=row("duplicate","Repeated track",1)+row("other","Other track",2)+row("duplicate","Repeated track",3);
 });
 const duplicates=await req("browse","queue");
 assert.deepEqual(duplicates.items.map(x=>x.title),["Repeated track","Other track","Repeated track"]);
 const ids=duplicates.items.map(x=>x.path);
 assert.equal(new Set(ids).size,3);
 assert.deepEqual((await req("browse","queue")).items.map(x=>x.path),ids);
 assert.equal((await req("play",ids[2])).ok,true);
 assert.equal(await page.evaluate(()=>window.queuePlayed),3);
 await page.evaluate(()=>document.querySelector("#actual-queue").lastElementChild.remove());
 assert.equal((await req("play",ids[2])).ok,false,"A removed occurrence must not play another copy");
 await page.evaluate(()=>document.querySelector("#actual-queue").innerHTML='<h2>Queue</h2><div data-testid="empty-queue">Your queue is empty</div>');
 const empty=await req("browse","queue");assert.equal(empty.ok,true);assert.deepEqual(empty.items,[]);
 await page.evaluate(()=>{
   history.pushState({},"","/search/Juice%20WRLD");
   document.querySelector("main").innerHTML='<section><h2>Songs</h2>'+Array.from({length:35},(_,i)=>'<div data-testid="tracklist-row"><a href="/track/song'+i+'">Song '+i+'</a></div>').join("")+'</section><section><h2>Artists</h2><article data-testid="card"><a href="/artist/juice">Juice WRLD</a></article></section>';
 });
 const search=await req("searchBrowse","Juice WRLD");
 // The order of the page: 35 songs, then the artist.
 assert.deepEqual(search.items.map(x=>x.path),[...Array.from({length:35},(_,i)=>"/track/song"+i),"/artist/juice"]);
 assert.deepEqual([search.items[0].group,search.items[35].group],["Songs","Artists"]);
 const artistFromSearch=await req("browse",search.items[35].path);
 assert.ok(artistFromSearch.items.some(x=>x.title==="Lucid Dreams"));
 await page.evaluate(()=>{
   history.pushState({},"","/search/Delayed%20song");
   document.querySelector("main").innerHTML="<section><h2>Artists</h2><a href=\"/artist/juice\">Juice WRLD</a></section>";
   setTimeout(()=>{document.querySelector("main").insertAdjacentHTML("beforeend",'<div role="row"><span data-testid="track-title">Delayed song</span><a href="/artist/juice">Juice WRLD</a><button data-testid="play-track-button">Play</button></div>');},500);
 });
 const delayed=await req("searchBrowse","Delayed song");assert.ok(delayed.items.some(x=>x.title==="Delayed song"));
 // Songs arrive first; the exact album result arrives considerably later,
 // with an artist metadata link preceding the actual album link.
 await page.evaluate(()=>{
   history.pushState({},"","/search/2093");
   document.querySelector("main").innerHTML='<section><h2>Songs</h2><div data-testid="tracklist-row"><a href="/track/early">Early song</a></div></section>';
   setTimeout(()=>document.querySelector("main").insertAdjacentHTML("beforeend",'<section><h2>Albums</h2><article data-testid="card"><a href="/artist/yeat">Yeat</a><a href="/album/album2093">2093</a></article></section>'),1700);
 });
 const albumSearch=await req("searchBrowse","2093");assert.deepEqual(albumSearch.items.map(x=>[x.path,x.title,x.group]),[["/track/early","Early song","Songs"],["/album/album2093","2093","Albums"]]);
 await page.evaluate(()=>{
   history.pushState({},"","/search/dont%20tap%20the%20glass");
   document.querySelector("main").innerHTML=`
     <div data-testid="top-result-card" role="row">
       <img src="https://i.scdn.co/image/glass">
       <h2>DON'T TAP THE GLASS</h2>
       <div><span>Album</span><span aria-hidden="true">·</span><span><a href="/artist/tyler" data-testid="artist-name">Tyler, The Creator</a></span></div>
       <button aria-label="Play DON'T TAP THE GLASS">Play</button>
     </div>
     <section><h2>Songs</h2><div data-testid="tracklist-row"><a href="/track/glasstrack">Don't Tap That Glass</a></div></section>`;
   document.querySelector('[data-testid="top-result-card"] h2').onclick=()=>openEntity('/album/glass');
 });
 const glassSearch=await req("searchBrowse","dont tap the glass");
 assert.deepEqual(glassSearch.items.map(x=>[x.title,x.group]),[["DON'T TAP THE GLASS","Albums"],["Don't Tap That Glass","Songs"]]);
 assert.match(glassSearch.items[0].path,/^\/onlyfy-local\/album\//);
 const openedGlass=await req("browse",glassSearch.items[0].path);
 assert.equal(new URL(page.url()).pathname,"/album/glass");
 assert.ok(openedGlass.items.some(x=>x.path==="/track/lucid"),"The album result opens its track list");
 await page.evaluate(()=>{
   history.pushState({},"","/search/hidden%20album");
   const root=document.querySelector("main");
   root.innerHTML='<button role="tab">Albums</button><div data-testid="top-result-card" role="row"><h2>Hidden Album</h2><a href="/artist/tyler" data-testid="artist-name">Tyler</a><button aria-label="Play Hidden Album">Play</button></div><section><h2>Songs</h2><div data-testid="tracklist-row"><a href="/track/related">Hidden Album</a></div></section>';
   root.querySelector("button").onclick=()=>{
     history.pushState({},"","/search/hidden%20album/albums");
     setTimeout(()=>{
       root.innerHTML='<button role="tab">All</button><article data-testid="card"><a href="/album/hidden">Hidden Album</a></article>';
       root.querySelector("button").onclick=()=>history.pushState({},"","/search/hidden%20album");
     },750);
   };
 });
 const filteredSearch=await req("searchBrowse","hidden album");
 assert.deepEqual(filteredSearch.items.map(x=>x.title),["Hidden Album","Hidden Album"]);
 assert.notEqual(filteredSearch.items[0].path,"/artist/tyler","The artist's link is not the result");
 assert.equal(filteredSearch.items[1].path,"/track/related");
 assert.equal(new URL(page.url()).pathname,"/search/hidden%20album");
 await page.evaluate(()=>{
   const root=document.querySelector("main");
   root.innerHTML='<div data-testid="tracklist-row"><a href="/track/old">Old result</a></div>';
   const input=document.createElement("input");
   input.setAttribute("data-testid","search-input");
   document.body.prepend(input);
   input.addEventListener("input",()=>{
     history.pushState({},"","/search/Fresh%20song");
     root.prepend("Updated heading");
     setTimeout(()=>root.innerHTML='<div data-testid="tracklist-row"><a href="/track/fresh">Fresh song</a></div>',650);
   });
 });
 const fresh=await req("searchBrowse","Fresh song");
 assert.deepEqual(fresh.items.map(x=>x.path),["/track/fresh"]);
 await page.evaluate(()=>{
   document.querySelector('[data-testid="search-input"]').remove();
   history.pushState({},"","/search/Stalled");
   document.querySelector("main").textContent="Loading…";
 });
 const stalled=await req("searchBrowse","Stalled");
 assert.equal(stalled.redirect,"/search/Stalled");
 await page.evaluate(()=>{
   const root=document.querySelector("main");
   root.innerHTML='<a href="/track/old">Previous search result</a>';
   const home=document.createElement("button");
   home.dataset.testid="home-button";
   document.body.prepend(home);
   window.homeClicks=0;
   home.onclick=()=>{
     window.homeClicks++;
     history.pushState({},"","/");
     root.prepend("Home");
     setTimeout(()=>root.innerHTML='<a href="/collection/tracks">Liked Songs</a>',650);
   };
 });
 const returnedHome=await req("browse","home",{refresh:true});
 assert.deepEqual(returnedHome.items.map(x=>[x.title,x.artwork]),[["Liked Songs","https://misc.scdn.co/liked-songs/liked-songs-640.png"]]);
 assert.equal(await page.evaluate(()=>window.homeClicks),1);
 const searchWhilePlaying=await page.evaluate(async ()=>{
   const root=document.querySelector("main");
   const button=document.createElement("button");
   button.dataset.testid="search-icon";
   document.body.prepend(button);
   button.onclick=()=>{
     const input=document.createElement("input");
     input.dataset.testid="search-input";
     button.replaceWith(input);
     input.addEventListener("keydown",event=>{
       if(event.key!=="Enter")return;
       history.pushState({},"","/search/"+encodeURIComponent(input.value));
       root.innerHTML='<a href="/track/playingsearch">Search while playing</a>';
     });
   };
   const before=document;
   const result=await onlyfyCatalog({action:"searchBrowse",target:"Search while playing",allowScroll:false},{preservePlayback:true});
   document.querySelector('[data-testid="search-input"]').remove();
   return {sameDocument:document===before,result};
 });
 assert.equal(searchWhilePlaying.sameDocument,true);
 assert.deepEqual(searchWhilePlaying.result.items.map(x=>x.path),["/track/playingsearch"]);
 const noPlaybackReload=await page.evaluate(async ()=>{
   history.pushState({},"","/search/Unresponsive");
   document.querySelector("main").textContent="Loading…";
   return onlyfyCatalog({action:"searchBrowse",target:"Unresponsive"},{preservePlayback:true});
 });
 assert.deepEqual(noPlaybackReload,{ok:false,preservePlayback:true});
 // The music stopped after the search began: nothing is lost by loading the page again.
 const stoppedSince=await Promise.all([true,false].map(still=>page.evaluate(still=>{
   document.querySelector("main").textContent="Loading…";
   return onlyfyCatalog({action:"searchBrowse",target:"Unresponsive"},{preservePlayback:true,stillPlaying:()=>still});
 },still)));
 assert.deepEqual(stoppedSince,[{ok:false,preservePlayback:true},{ok:false,redirect:"/search/Unresponsive"}]);
 // The header can appear immediately while the actual list is still blank.
 await page.evaluate(()=>{
   history.pushState({},"","/playlist/longlist");
   document.querySelector("main").innerHTML='<div data-testid="action-bar"><button data-testid="play-button" onclick="window.listPlays++">Play all</button></div><div data-testid="tracklist-skeleton">Loading</div>';
   setTimeout(()=>{
     document.querySelector('[data-testid="tracklist-skeleton"]').outerHTML='<div role="grid" aria-rowcount="420" data-testid="playlist-tracklist">'+Array.from({length:420},(_,i)=>'<div role="row" aria-rowindex="'+(i+1)+'" data-testid="tracklist-row"><a href="/track/long'+i+'">Song '+(i+1)+'</a><a href="/artist/artist">Artist</a><button data-testid="play-track-button" onclick="window.lastPlayed='+i+'">Play</button></div>').join("")+'</div>';
   },900);
 });
 const long=await req("browse","/playlist/longlist");
 assert.equal(long.ok,true);assert.equal(long.items[1].title,"Song 1");assert.equal(long.items[8].title,"Song 8");
 assert.equal(long.items.length,51);assert.ok(long.nextCursor);
 let batch=await req("browse","/playlist/longlist",{trackBatchSize:50});
 assert.equal(batch.items.length,51);
 const songs=batch.items.slice(1);
 for(let offset=50;offset<420;offset+=50){
   assert.ok(batch.nextCursor);
   batch=await req("browsePage","/playlist/longlist",{cursor:batch.nextCursor,trackBatchSize:50});
   assert.ok(batch.ok);
   assert.equal(batch.items.length,Math.min(50,420-offset)+1);
   songs.push(...batch.items.slice(1));
 }
 assert.equal(batch.nextCursor,undefined);
 assert.deepEqual(songs.map(x=>x.title),Array.from({length:420},(_,i)=>"Song "+(i+1)));
 const bookmark=songs[325];
 const earlier=await req("browsePage","/playlist/longlist",{
   cursor:{scroll:bookmark.scrollTop,skip:bookmark.pageSkip},trackBatchSize:25
 });
 assert.deepEqual(earlier.items.slice(1).map(x=>x.title),songs.slice(325,350).map(x=>x.title));
 assert.equal((await req("play","/track/long7",{entry:long.items[8]})).ok,true);
 assert.equal(await page.evaluate(()=>window.lastPlayed),7);
 assert.equal((await req("playList","/playlist/longlist")).ok,true);
 assert.equal(await page.evaluate(()=>window.lastPlayed),0);
 const shuffled=await req("prepareList","/playlist/longlist",{shuffle:true});
 const started=await req("playList","/playlist/longlist",{shuffle:true,firstPath:shuffled.firstPath});
 assert.equal(started.ok,true);
 assert.equal(started.listButton,true);
 assert.equal(await page.evaluate(()=>window.listPlays),1);
 await page.evaluate(()=>{
   document.querySelector('[data-testid="action-bar"]').remove();
   window.originalRandom=Math.random;Math.random=()=>0.999999;
 });
 const fallback=await req("playList","/playlist/longlist",{shuffle:true,firstPath:shuffled.firstPath});
 await page.evaluate(()=>{Math.random=window.originalRandom;});
 assert.equal(fallback.ok,true);
 assert.equal(fallback.firstPath,"/track/long419");
 assert.equal(await page.evaluate(()=>window.lastPlayed),419);
 // Virtualized lists swap actual rows as the viewport scrolls.
 await page.evaluate(()=>{
   history.pushState({},"","/playlist/virtual");
   const root=document.querySelector("main");
   root.innerHTML='<div data-onlyfy-scroll-owner style="height:380px;overflow:auto"><div id="virtual" data-testid="playlist-tracklist" style="height:300px;overflow:auto"><div id="spacer" style="height:1350px;position:relative"></div></div><div style="height:1000px"></div></div>';
   let scroller=document.querySelector("#virtual"),space=document.querySelector("#spacer");
   let count=65,loading=false;
   space.style.height="3250px";
   window.requestedVirtualTail=false;
   function rows(){
     const start=Math.floor(scroller.scrollTop/50);
     space.innerHTML=Array.from({length:Math.min(10,count-start)},(_,k)=>{const i=start+k;return '<div data-testid="tracklist-row" style="position:absolute;top:'+(i*50)+'px;height:50px"><a href="/track/virtual'+i+'">Virtual '+(i+1)+'</a><a href="/artist/artist">Artist</a><button data-testid="play-track-button" onclick="window.lastPlayed='+i+'">Play</button></div>'}).join("");
     if(!loading&&scroller.scrollTop+scroller.clientHeight>=scroller.scrollHeight){
       loading=true;
       window.requestedVirtualTail=true;
       setTimeout(()=>{
         const position=scroller.scrollTop,next=scroller.cloneNode(true);
         scroller.replaceWith(next);scroller=next;space=next.firstElementChild;
         count=78;space.style.height="3900px";scroller.scrollTop=position;
         scroller.addEventListener("scroll",rows);rows();
       },2400);
     }
   }
   scroller.addEventListener("scroll",rows);rows();
 });
 const virtual=await req("browse","/playlist/virtual");
 assert.equal(virtual.items.length,51);assert.ok(virtual.nextCursor);
 assert.equal(await page.evaluate(()=>window.requestedVirtualTail),false,"Opening should not reach Spotify's list end");
 const virtualSongs=new Map(virtual.items.slice(1).map(row=>[row.path,row]));
 batch=virtual;let tails=0;
 for(let i=0;batch.nextCursor&&i<5;i++){
   batch=await req("browsePage","/playlist/virtual",{cursor:batch.nextCursor});
   if(batch.tail){tails++;assert.ok(batch.items.length>1&&batch.nextCursor);}
   assert.ok(batch.ok&&batch.items.length<=51);
   for(const row of batch.items.slice(1))virtualSongs.set(row.path,row);
 }
 assert.equal(batch.nextCursor,undefined);
 assert.deepEqual([...virtualSongs.values()].map(x=>x.title),Array.from({length:78},(_,i)=>"Virtual "+(i+1)));
 const far=[...virtualSongs.values()].find(x=>x.title==="Virtual 74");assert.ok(far.scrollTop>0);
 assert.equal((await req("play",far.path,{entry:far})).ok,true);
 assert.equal(await page.evaluate(()=>window.lastPlayed),73);
 assert.ok(tails>=1,"The songs before a possible late tail are handed over first");
 console.log("PASS: 420 ordered tracks in batches of 50, deferred virtual loading and late-track playback");
 // Rows that render late after each scroll must neither be skipped nor slow paging down.
 await page.evaluate(()=>{
   history.pushState({},"","/playlist/late");
   document.querySelector("main").innerHTML='<div id="late" data-onlyfy-scroll-owner style="height:600px;overflow:auto"><div data-testid="playlist-tracklist" style="height:11200px;position:relative"></div></div>';
   const scroller=document.querySelector("#late"),space=scroller.firstElementChild;
   const rows=()=>{const first=Math.max(0,Math.floor(scroller.scrollTop/56)-1);
     space.innerHTML=Array.from({length:Math.min(14,200-first)},(_,k)=>{const i=first+k;return '<div data-testid="tracklist-row" style="position:absolute;width:100%;top:'+i*56+'px;height:56px"><img src="https://i.scdn.co/image/late'+i+'"><a href="/track/late'+i+'">Late '+(i+1)+'</a></div>'}).join("");};
   scroller.addEventListener("scroll",()=>setTimeout(rows,90));rows();
 });
 batch=await req("browse","/playlist/late");
 const late=batch.items.slice(1);
 const pageTimes=[];
 while(batch.nextCursor&&pageTimes.length<8){
   const started=Date.now();
   batch=await req("browsePage","/playlist/late",{cursor:batch.nextCursor});
   pageTimes.push(Date.now()-started);assert.ok(batch.ok);
   late.push(...batch.items.slice(1));
 }
 assert.deepEqual(late.map(x=>x.title),Array.from({length:200},(_,i)=>"Late "+(i+1)));
 assert.ok(late.every(x=>x.artwork),"A row was read before its cover");
 console.log("PASS: 200 late-rendering rows in order with covers; page times "+pageTimes.join(", ")+" ms");
 // The car reads a long playlist in pages of 20 songs, one for each tap on Next songs.
 await page.evaluate(()=>{
   history.pushState({},"","/playlist/whole");
   document.querySelector("main").innerHTML='<div id="whole" data-onlyfy-scroll-owner style="height:600px;overflow:auto"><div role="grid" aria-rowcount="421" data-testid="playlist-tracklist" style="height:23520px;position:relative"></div></div>';
   const scroller=document.querySelector("#whole"),space=scroller.firstElementChild;
   const rows=()=>{const first=Math.max(0,Math.floor(scroller.scrollTop/56)-1);
     space.innerHTML=Array.from({length:Math.min(14,420-first)},(_,k)=>{const i=first+k;return '<div role="row" aria-rowindex="'+(i+2)+'" data-testid="tracklist-row" style="position:absolute;width:100%;top:'+i*56+'px;height:56px"><img src="https://i.scdn.co/image/whole'+i+'"><a href="/track/whole'+i+'">Whole '+(i+1)+'</a></div>'}).join("");};
   scroller.addEventListener("scroll",()=>setTimeout(rows,90));rows();
 });
 batch=await req("browse","/playlist/whole",{trackBatchSize:20});
 const whole=batch.items.slice(1);let wholeRequests=1;
 let slowestPage=0;
 while(batch.nextCursor&&wholeRequests<30){
   const pageStarted=Date.now();
   batch=await req("browsePage","/playlist/whole",{cursor:batch.nextCursor,trackBatchSize:20});
   slowestPage=Math.max(slowestPage,Date.now()-pageStarted);
   wholeRequests++;assert.ok(batch.ok);assert.equal(batch.items.slice(1).length,20);whole.push(...batch.items.slice(1));
 }
 assert.equal(batch.nextCursor,undefined);
 assert.deepEqual(whole.map(x=>x.title),Array.from({length:420},(_,i)=>"Whole "+(i+1)));
 assert.ok(whole.every(x=>x.artwork),"A row was read before its cover");
 console.log("PASS: whole 420-track playlist read in "+wholeRequests+" pages of 20, slowest page "+slowestPage+" ms");
 // Below the last song the page goes on with suggestions. They are neither read nor scrolled through.
 await page.evaluate(()=>{
   history.pushState({},"","/playlist/below");
   document.querySelector("main").innerHTML='<div id="below" data-onlyfy-scroll-owner style="height:700px;overflow:auto"><div style="height:300px">Header</div><div role="grid" aria-rowcount="260" data-testid="playlist-tracklist" style="height:14504px;position:relative"></div><div style="height:5000px"><div data-testid="tracklist-row"><a href="/track/suggested">Suggested</a></div></div></div>';
   const scroller=document.querySelector("#below"),space=scroller.children[1];window.belowFurthest=0;window.belowUps=0;let belowLast=0;
   const rows=()=>{const first=Math.min(240,Math.max(0,Math.floor((scroller.scrollTop-300)/56)-8));
     space.innerHTML=Array.from({length:Math.min(30,259-first)},(_,k)=>{const i=first+k;return '<div role="row" aria-rowindex="'+(i+2)+'" data-testid="tracklist-row" style="position:absolute;width:100%;top:'+i*56+'px;height:56px"><img src="https://i.scdn.co/image/below'+i+'"><a href="/track/below'+i+'">Below '+(i+1)+'</a></div>'}).join("");};
   scroller.addEventListener("scroll",()=>{belowFurthest=Math.max(belowFurthest,scroller.scrollTop);if(scroller.scrollTop<belowLast)belowUps++;belowLast=scroller.scrollTop;setTimeout(rows,60);});rows();
 });
 batch=await req("browse","/playlist/below");
 const below=batch.items.slice(1),belowTimes=[];
 while(batch.nextCursor&&belowTimes.length<8){
   const started=Date.now();
   batch=await req("browsePage","/playlist/below",{cursor:batch.nextCursor,trackBatchSize:100});
   belowTimes.push(Date.now()-started);assert.ok(batch.ok);
   below.push(...batch.items.slice(1));
 }
 assert.deepEqual(below.map(x=>x.title),Array.from({length:259},(_,i)=>"Below "+(i+1)));
 assert.ok(below.every(x=>x.artwork),"A row was read before its cover");
 assert.equal(batch.complete,true);
 assert.ok(await page.evaluate(()=>belowFurthest)<14804,"The suggestions were scrolled through");
 assert.ok(belowTimes.at(-1)<2000,"The end of the list took "+belowTimes.at(-1)+" ms");
 await page.waitForTimeout(100);
 assert.deepEqual(await page.evaluate(()=>[belowUps,document.querySelector("#below").scrollTop]),[1,0],"The page goes back to the top once, after the last song");
 // Without a next part it goes back by itself.
 batch=await req("browse","/playlist/below");
 batch=await req("browsePage","/playlist/below",{cursor:batch.nextCursor,trackBatchSize:100});
 assert.ok(batch.nextCursor);
 assert.ok(await page.evaluate(()=>document.querySelector("#below").scrollTop)>1000,"The page stays in place between parts");
 await page.waitForTimeout(1900);
 assert.equal(await page.evaluate(()=>document.querySelector("#below").scrollTop),0);
 console.log("PASS: 259 songs with suggestions below them; page times "+belowTimes.join(", ")+" ms");
 // A fully mounted short playlist opens without waiting for more tracks.
 for(const [declared,complete] of [[13,true],[80,undefined]]){
   await page.evaluate(declared=>{
     history.pushState({},"","/playlist/short"+declared);
     document.querySelector("main").innerHTML='<div data-onlyfy-scroll-owner style="height:380px;overflow:auto"><div role="grid" aria-rowcount="'+declared+'" data-testid="playlist-tracklist">'+
       Array.from({length:12},(_,i)=>'<div role="row" aria-rowindex="'+(i+2)+'" data-testid="tracklist-row" style="height:50px"><a href="/track/short'+i+'">Short '+(i+1)+'</a></div>').join("")+'</div></div>';
   },declared);
   const short=await req("browse","/playlist/short"+declared);
   assert.equal(short.items.length,13);assert.equal(short.complete,complete);
   assert.ok(short.nextCursor,"Late rows must stay reachable");
   // Songs that fill the page exactly must still be recognised as the whole list.
   const exact=await req("browse","/playlist/short"+declared,{trackBatchSize:12});
   assert.equal(exact.items.length,13);assert.equal(exact.complete,complete);
 }
 console.log("PASS: queue in a controlled sidebar, playable linkless queue row and artist search priority");
 await page.evaluate(()=>{
   openEntity("/");
   for(const node of document.querySelectorAll('#Desktop_LeftSidebar_Id,[data-testid="library-list"],[data-testid="your-library-items"],[data-testid="library-content"]'))node.remove();
   const library=document.createElement("aside");
   library.id="Desktop_LeftSidebar_Id";
   document.body.append(library);
   const filters=document.createElement("div");
   const rows=document.createElement("div");
   rows.dataset.testid="your-library-items";
   library.append(filters,rows);
   window.nativeLibraryClicks=[];
   const render=(selected)=>{
     filters.innerHTML=selected?
       '<button aria-label="Clear filter">×</button><button aria-label="Remove '+selected+' filter">'+selected+'</button>':
       '<button aria-label="Filter by Playlists">Playlists</button><button aria-label="Filter by Artists">Artists</button>';
     filters.querySelectorAll("button").forEach(button=>button.onclick=()=>{
       const name=button.textContent;
       window.nativeLibraryClicks.push(name);
       render(name==="×"||name===selected?"":name);
     });
     rows.innerHTML=selected==="Artists"?Array.from({length:105},(_,i)=>
       '<div><img src="https://i.scdn.co/image/artist'+i+'" alt="" width="24" height="24"><div><span>Saved musician '+i+'</span></div></div>').join(""):
       '<a href="/playlist/mine">My Playlist</a>';
   };
   render("Playlists");
   document.querySelector("main").innerHTML=
     '<section data-testid="component-shelf"><h2>Made for you</h2><a href="/section/made-for-you">Show all</a>'+
     '<article data-testid="card"><picture><img data-lazy-src="https://pickasso.spotifycdn.com/image/ab67c0de0000bada/dt/v1/img/dw/cover"></picture><a href="/playlist/discover">Discover Weekly</a></article>'+
     '<article data-testid="card"><style>.mix-cover{background-image:url(https://seed-mix-image.spotifycdn.com/mix)}</style><div class="mix-cover" role="img"></div><a href="/playlist/mixes">Daily Mix</a></article>'+
     '<article data-testid="card"><svg><image href="https://pickasso.spotifycdn.com/image/radar"></image></svg><a href="/playlist/radar">Release Radar</a></article></section>';
 });
 const covers=await req("browse","home");
 assert.deepEqual(covers.items.map(row=>row.artwork),[
   "https://pickasso.spotifycdn.com/image/ab67c0de0000bada/dt/v1/img/dw/cover",
   "https://seed-mix-image.spotifycdn.com/mix","https://pickasso.spotifycdn.com/image/radar"
 ]);
 const artistPage=await req("browse","artists");
 assert.equal(artistPage.items.length,80);
 assert.ok(artistPage.nextCursor,"An Artists page must expose its continuation");
 const remaining=await req("browsePage","artists",{cursorScroll:artistPage.nextCursor.scroll,cursorSkip:artistPage.nextCursor.skip});
 assert.deepEqual([...artistPage.items,...remaining.items].map(row=>row.title),
   Array.from({length:105},(_,i)=>"Saved musician "+i));
 const playlistPage=await req("browse","playlists");
 assert.deepEqual(playlistPage.items.map(row=>row.path),["/playlist/mine"]);
 assert.deepEqual(await page.evaluate(()=>window.nativeLibraryClicks),["×","Artists","×","Playlists"]);
 await page.evaluate(()=>{
   const library=document.querySelector("#Desktop_LeftSidebar_Id");
   const rows=library.querySelector('[data-testid="your-library-items"]');
   const clear=library.querySelector('[aria-label="Clear filter"]');
   clear.onclick=()=>{
     window.nativeLibraryClicks.push("×");
     clear.remove();
     library.querySelector('[aria-label="Remove Playlists filter"]').remove();
     rows.innerHTML='<div><img src="https://i.scdn.co/image/juice"><span>Juice WRLD</span><small>Artist</small></div>'+
       '<div><img src="https://i.scdn.co/image/mine"><span>My Playlist #2</span><small>Playlist • owner</small></div>';
     setTimeout(()=>rows.insertAdjacentHTML("beforeend",
       '<div><img src="https://i.scdn.co/image/music"><span>Music</span><small>Playlist • another owner</small></div>'+
       '<div><img src="https://i.scdn.co/image/eminem"><span>Eminem</span><small>Artist</small></div>'),470);
   };
 });
 const combined=await req("browse","library");
 assert.deepEqual(combined.items.map(row=>row.title),["Juice WRLD","My Playlist #2","Music","Eminem"]);
 assert.equal(combined.items.filter(row=>row.path.startsWith("/onlyfy-local/artist/")).length,2);
 assert.equal(await page.evaluate(()=>window.nativeLibraryClicks.at(-1)),"×");

 await page.evaluate(()=>{
   const main=document.querySelector("main");
   main.style.cssText="height:150px;overflow:auto";
   main.innerHTML='<section><a href="/section/made">Show all</a><div style="height:360px"></div>'+
     '<div><div data-testid="card"><a href="/playlist/lategallery">Late recommendation</a></div>'+
     '<div data-testid="card-image" role="img"></div></div><div style="height:180px"></div></section>';
   main.onscroll=()=>{
     if(main.scrollTop>130)main.querySelector('[data-testid="card-image"]').style.backgroundImage=
       "url(https://dailymix-images.scdn.co/image/late)";
   };
 });
 const lateArtwork=await req("browse","home");
 assert.equal(lateArtwork.items.find(row=>row.path==="/playlist/lategallery").artwork,
   "https://dailymix-images.scdn.co/image/late");
 assert.ok(!lateArtwork.items.some(row=>row.path==="/section/made"));
 assert.equal(await page.evaluate(()=>document.querySelector("main").scrollTop),0);
 // Spotify in German, and in a language we have no names for: a song's play button has only a name.
 await page.addScriptTag({content:fs.readFileSync("app/src/main/assets/appearance/spotify-labels.js","utf8")});
 for(const [name,save] of [["Lucid Dreams von Juice WRLD wiedergeben","Zu Lieblingssongs hinzufügen"],["Qwe Lucid Dreams","Asd"]]){
   await page.evaluate(()=>openEntity("/playlist/music"));
   await page.evaluate(([name,save])=>{
     window.playCount=0;window.saved=0;
     for(const row of document.querySelectorAll('[data-testid="tracklist-row"]')){
       const play=row.querySelector('[data-testid="play-track-button"]');
       play.removeAttribute("data-testid");play.textContent="";play.setAttribute("aria-label",name);row.prepend(play);
       const add=document.createElement("button");add.setAttribute("aria-label",save);add.onclick=()=>window.saved++;row.append(add);
     }
   },[name,save]);
   assert.equal((await req("play","/track/lucid")).ok,true,name);
   assert.deepEqual(await page.evaluate(()=>[window.playCount,window.saved]),[1,0],name);
 }
 // The same song twice in a playlist: two rows, and each plays its own.
 await page.evaluate(()=>{
   openEntity("/playlist/twice");
   window.played=[];
   const main=document.querySelector("main");
   main.onscroll=null;main.style.cssText="height:600px;overflow:auto";
   main.innerHTML='<div data-testid="playlist-header"><h1>Twice</h1></div><div role="grid" aria-rowcount="5" data-testid="playlist-tracklist">'+
     ["one","two","one","three"].map((id,i)=>'<div role="row" aria-rowindex="'+(i+2)+'"><div data-testid="tracklist-row" style="height:50px"><a href="/track/'+id+'">Song '+id+
     '</a><a href="/artist/a">A</a><button data-testid="play-track-button" onclick="window.played.push('+(i+1)+')">Play</button></div></div>').join("")+'</div>';
 });
 const twiceSongs=async()=>(await req("browse","/playlist/twice",{allowScroll:true})).items.filter(row=>row.title!=="Play all");
 const twice=await twiceSongs();
 assert.deepEqual(twice.map(row=>row.title),["Song one","Song two","Song one","Song three"]);
 assert.equal(new Set(twice.map(row=>row.path)).size,4);
 assert.deepEqual((await twiceSongs()).map(row=>row.path),twice.map(row=>row.path));
 for(const row of [twice[2],twice[0]])assert.equal((await req("play",row.path,{entry:row})).ok,true);
 assert.deepEqual(await page.evaluate(()=>window.played),[3,1]);
 // The library's types and its filter have other names in other languages.
 for(const [playlist,artist,album,filter,clear] of [["Playlist","Künstler*in","Album","Künstler*innen","Filter löschen"],
     ["Playlista","Wykonawca","Album","Wykonawcy","Wyczyść filtry"],["プレイリスト","アーティスト","アルバム","アーティスト","検索条件をクリア"]]){
   // A new page each time: the library keeps what it has seen.
   const other=await browser.newPage({viewport:{width:430,height:900}});
   await other.route("**/*",route=>route.request().url()==="https://open.spotify.com/"?route.fulfill({contentType:"text/html; charset=utf-8",
     body:'<main id="main-view"></main><aside id="Desktop_LeftSidebar_Id"></aside>'}):route.abort());
   await other.goto("https://open.spotify.com/");
   for(const file of ["spotify-labels.js","car-catalog.js"])await other.addScriptTag({content:fs.readFileSync("app/src/main/assets/appearance/"+file,"utf8")});
   await other.evaluate(([playlist,artist,album,filter,clear])=>{
     document.querySelector("aside").innerHTML='<button id="only" aria-pressed="true"></button><button id="all"></button><div role="grid" aria-label="Lib"></div>';
     const only=document.querySelector("#only"),all=document.querySelector("#all"),grid=document.querySelector("aside [role=grid]");
     only.textContent=filter;all.setAttribute("aria-label",clear);all.textContent="x";
     const draw=on=>{only.setAttribute("aria-pressed",on);all.hidden=!on;grid.innerHTML=[["My mix",playlist+" · me"],["ABBA",artist],["Arrival",album+" · ABBA"]]
       .filter((_,i)=>!on||i===1).map(([title,type],i)=>'<div role="row"><div role="gridcell"><div data-encore-id="listRow"><img width="40" height="40" src="https://i.scdn.co/image/l'+title.length+
         '"><span data-encore-id="text">'+title+'</span><small>'+type+'</small></div></div></div>').join("");};
     all.onclick=()=>draw(false);draw(true);
   },[playlist,artist,album,filter,clear]);
   const items=(await other.evaluate(()=>onlyfyCatalog({action:"browse",target:"library",allowScroll:true},{cancelled:false}))).items;
   assert.deepEqual(items.map(row=>[row.title,row.path.split("/").at(-2)]),[["My mix","playlist"],["ABBA","artist"],["Arrival","album"]],artist);
   await other.close();
 }
 {
   // Spotify's search page as it is now: the car shows the same sections in the same order.
   const other=await browser.newPage({viewport:{width:430,height:900}});
   await other.route("**/*",route=>route.request().url().startsWith("https://open.spotify.com/")?route.fulfill({contentType:"text/html; charset=utf-8",
     body:'<main id="main-view"></main><button data-testid="control-button-playpause" aria-label="Play"></button>'}):route.abort());
   await other.goto("https://open.spotify.com/search/one%20more");
   for(const file of ["spotify-labels.js","car-catalog.js"])await other.addScriptTag({content:fs.readFileSync("app/src/main/assets/appearance/"+file,"utf8")});
   await other.evaluate(()=>{
     const section=(name,body)=>'<section aria-label="'+name+'"><div data-testid="rich-title-row-shelf-header"><h2>'+name+'</h2></div>'+body+'</section>';
     const card=(path,title,sub)=>'<div data-encore-id="card"><div role="button" tabindex="0"></div><img data-testid="card-image" src="https://i.scdn.co/image/'+title.length+'"><button data-testid="play-button" aria-label="Play '+title+
       '"></button><a href="'+path+'"><p data-encore-id="cardTitle" title="'+title+'">'+title+'</p></a><div data-encore-id="cardSubtitle">'+sub+'</div></div>';
     const song=(id,title)=>'<div role="row"><div data-testid="tracklist-row"><button aria-label="Play '+title+' by Duo" data-song="'+id+'"></button><a data-testid="internal-track-link" href="/track/'+id+'"><div data-encore-id="text">'+title+
       '</div></a><span data-encore-id="text"><a href="/artist/duo">Duo</a></span><div data-encore-id="text">5:20</div></div></div>';
     document.querySelector("main").innerHTML='<div role="listbox"><a href="/search/one%20more/albums"><button role="option">Albums</button></a></div><div data-testid="grid-search-results">'+
       section("Top result",'<div data-testid="top-result-card"><a title="Duo" href="/artist/duo"><div>Duo</div></a><span data-encore-id="text">Artist</span></div>')+
       section("Songs",'<section data-testid="search-tracks-result">'+song("one","One More")+song("two","One Less")+'</section>')+
       section("Featuring Duo",card("/playlist/duo","This Is Duo","By Spotify"))+
       section("Artists",card("/artist/duo","Duo","Artist")+card("/artist/trio","Trio","Artist"))+
       section("Albums",card("/album/disc","Discover",'2001 • <a href="/artist/duo">Duo</a>'))+
       section("Podcasts",card("/show/talk","Talk","Someone"))+
       section("Episodes",card("/episode/talk1","Talk 1",'<span data-encore-id="text">Jul 2025</span><span data-encore-id="text">5 min</span>'))+'</div><footer><a href="/playlist/footer">Popular</a></footer>';
     // The player: while a song plays, "mode" decides which press a new song needs.
     window.audio={paused:true};window.presses=[];window.mode="works";
     const bar=document.querySelector('[data-testid="control-button-playpause"]');
     const start=title=>{audio.paused=false;navigator.mediaSession.metadata=new MediaMetadata({title,artist:"Duo"});navigator.mediaSession.playbackState="playing";bar.setAttribute("aria-label","Pause");};
     bar.onclick=()=>{if(audio.paused)start(navigator.mediaSession.metadata.title);else{audio.paused=true;navigator.mediaSession.playbackState="paused";bar.setAttribute("aria-label","Play");presses.push("pause");}};
     for(const button of document.querySelectorAll("[data-song]"))button.onclick=()=>{presses.push(button.dataset.song);if(audio.paused&&mode!=="dead"||mode==="works")start(button.getAttribute("aria-label"));};
   });
   const ask=(action,target,extra={})=>other.evaluate(request=>onlyfyCatalog(request,{cancelled:false}),{action,target,...extra});
   const found=await ask("searchBrowse","one more");
   assert.deepEqual(found.items.map(x=>[x.group,x.title,x.subtitle]),[["Top result","Duo","Artist"],["Songs","One More","Duo"],["Songs","One Less","Duo"],
     ["Featuring Duo","This Is Duo","By Spotify"],["Artists","Duo","Artist"],["Artists","Trio","Artist"],["Albums","Discover","2001 • Duo"]]);
   assert.equal(new Set(found.items.map(x=>x.path)).size,found.items.length,"The same result in two sections needs two ids");
   assert.equal(found.items[4].resolvedRoute,"/artist/duo");
   // Another song while one plays: at once, or only after a pause as on some phones.
   const plays=()=>other.evaluate(()=>[navigator.mediaSession.metadata?.title,!audio.paused,presses.splice(0)]);
   assert.equal((await ask("play","/track/one",{entry:found.items[1]})).ok,true);
   assert.deepEqual(await plays(),["Play One More by Duo",true,["one"]]);
   assert.equal((await ask("play","/track/two",{entry:found.items[2]})).ok,true);
   assert.deepEqual(await plays(),["Play One Less by Duo",true,["two"]]);
   await other.evaluate(()=>{mode="pause";});
   assert.equal((await ask("play","/track/one",{entry:found.items[1]})).ok,true);
   assert.deepEqual(await plays(),["Play One More by Duo",true,["one","pause","one"]]);
   await other.evaluate(()=>{mode="dead";});
   assert.equal((await ask("play","/track/two",{entry:found.items[2]})).ok,false);
   assert.deepEqual((await plays()).slice(0,2),["Play One More by Duo",true],"The song from before goes on when nothing works");
   await other.close();
 }
 // A library row without a link opens by the address in its title's id. Where that does nothing, it is clicked.
 for(const kind of ["playlist","artist"])for(const routed of [true,false]){
   const other=await browser.newPage({viewport:{width:1080,height:900}});
   await other.route("https://open.spotify.com/**",route=>route.fulfill({contentType:"text/html; charset=utf-8",body:`<!doctype html><html><body>
     <aside id="Desktop_LeftSidebar_Id"><div role="grid"><div role="row"><div role="gridcell"><div role="group" data-encore-id="listRow" aria-labelledby="listrow-title-spotify:${kind}:roadtrip"><div class="layer"></div>
       <img src="https://i.scdn.co/image/road" width="48" height="48"><div><p data-encore-id="text" id="listrow-title-spotify:${kind}:roadtrip">Road trip</p><p id="listrow-subtitle-spotify:${kind}:roadtrip">${kind==="artist"?"Artist":"Playlist • me"}</p></div></div></div></div></div></aside>
     <main id="main-view">Home</main>
     <script>window.clicks=0;const open=()=>{document.querySelector("main").innerHTML='<h1>Road trip</h1><div role="grid" aria-rowcount="4" data-testid="playlist-tracklist">'+
         [1,2,3].map(i=>'<div role="row" aria-rowindex="'+(i+1)+'" data-testid="tracklist-row"><a href="/track/road'+i+'">Road '+i+'</a></div>').join("")+'</div>';};
       ${routed?'addEventListener("popstate",()=>{if(location.pathname==="/'+kind+'/roadtrip")open();});':""}
       document.querySelector("aside").addEventListener("click",e=>{clicks++;if(e.target.className==="layer"||e.target.id.startsWith("listrow-title")){history.pushState({},"","/${kind}/roadtrip");open();}});</script></body></html>`}));
   await other.route(/scdn\.co/,r=>r.abort());
   await other.goto("https://open.spotify.com/");
   await other.addScriptTag({content:fs.readFileSync("app/src/main/assets/appearance/car-catalog.js","utf8")});
   const ask=(action,target,extra={})=>other.evaluate(x=>onlyfyCatalog({allowScroll:true,...x},{cancelled:false,preservePlayback:true}),{action,target,...extra});
   const library=await ask("browse","library"),item=library.items.find(x=>x.title==="Road trip");
   assert.ok(item.path.startsWith("/onlyfy-local/"+kind+"/"));assert.equal(item.resolvedRoute,"/"+kind+"/roadtrip");
   const started=Date.now(),opened=await ask("browse",item.path,{entry:item,trackBatchSize:10}),took=Date.now()-started;
   assert.deepEqual(opened.items.map(x=>x.title),["Play all","Road 1","Road 2","Road 3"]);
   assert.equal(await other.evaluate(()=>clicks>0),!routed);
   if(routed)assert.ok(took<2300,"Opening by address took "+took+" ms");
   console.log("PASS: linkless library "+kind+" "+(routed?"opened by its address":"clicked when its address did nothing")+", "+took+" ms");
   await other.close();
 }
 {
   // Spotify's hidden list of languages keeps the address of the page that was loaded first.
   const other=await browser.newPage({viewport:{width:430,height:900}});
   const rows=Array.from({length:7},(_,i)=>`<article data-testid="card"><img src="https://i.scdn.co/image/c${i}"><a href="/playlist/list${i}">List ${i}</a></article>`).join("");
   await other.route("https://open.spotify.com/**",route=>route.fulfill({contentType:"text/html; charset=utf-8",body:`<!doctype html><html lang="pt-PT"><body>
     <main id="main-view"><section><h2>For today</h2>${rows}<article data-testid="card"><a href="/playlist/nocover">No cover</a></article></section></main>
     <div role="row"><img src="https://mosaic.scdn.co/300/saved"><p id="listrow-title-spotify:playlist:saved1">Saved list</p><p id="listrow-subtitle-spotify:playlist:saved1">Playlist • me</p></div>
     <div data-testid="language-selection-modal" style="display:none">${["genre/pop","playlist/first","album/first","artist/first"].map(p=>
       `<a data-testid="language-option-ar" href="https://open.spotify.com/intl-ar/${p}">Arabic</a><a data-testid="language-option-pt" href="https://open.spotify.com/intl-pt/${p}">Portuguese</a>`).join("")}</div>
     <footer><a href="https://open.spotify.com/intl-de/playlist/first">Deutsch</a></footer>
     <script>window.languages=[];document.addEventListener("click",e=>{const a=e.target.closest("a");if(a){e.preventDefault();languages.push(a.href);}});</script></body></html>`}));
   await other.route(/scdn\.co/,r=>r.abort());
   await other.goto("https://open.spotify.com/");
   await other.evaluate(()=>{window.sent=[];window.browser={runtime:{connectNative(){throw new Error("no port");},sendMessage:async m=>{sent.push(m.data);return null;}}};});
   for(const name of ["car-catalog","car-player"])await other.addScriptTag({content:fs.readFileSync("app/src/main/assets/appearance/"+name+".js","utf8")});
   for(const target of ["/genre/pop","/playlist/first","/album/first","/artist/first"]){
     await other.evaluate(target=>Promise.race([onlyfyCatalog({action:"browse",target,allowScroll:false},{cancelled:false}),new Promise(done=>setTimeout(done,4000))]),target);
     assert.deepEqual(await other.evaluate(()=>languages.splice(0)),[],"Opening "+target+" pressed a language");
   }
   await other.evaluate(()=>document.querySelector('[data-testid="language-option-ar"]').click());
   assert.deepEqual(await other.evaluate(()=>languages.splice(0)),[],"A script can still choose a language");
   await other.evaluate(()=>{document.querySelector('[data-testid="language-selection-modal"]').style.display="block";});
   await other.click('[data-testid="language-option-pt"]');
   assert.equal((await other.evaluate(()=>languages.splice(0))).length,1,"A real tap must still choose a language");
   // Home on the phone hands its lists over for "For you" in the car.
   await other.evaluate(()=>history.pushState({},"","/"));
   await other.waitForFunction(()=>sent.some(m=>m.type==="forYou"),null,{timeout:15000});
   const lists=await other.evaluate(()=>sent.find(m=>m.type==="forYou"));
   assert.deepEqual(lists.home.map(x=>x.path),Array.from({length:7},(_,i)=>"/playlist/list"+i));
   assert.ok(lists.home.every(x=>x.title&&x.artwork));
   assert.deepEqual(lists.library.map(x=>[x.path,x.title,x.subtitle,x.artwork]),[["/playlist/saved1","Saved list","Playlist • me","https://mosaic.scdn.co/300/saved"]]);
   await other.close();
 }
 console.log("PASS: real DOM shelf order, sibling artwork, mixed library categories, playlist and artist song-only lists, track tap playback");
 }finally{await browser.close()}
})().catch(e=>{console.error(e);process.exitCode=1});


