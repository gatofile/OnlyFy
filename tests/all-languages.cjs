// OnlyFy with Spotify in each language it supports: the phone layout and Android Auto have to find Spotify's
// controls by the names Spotify really gives them (tests/spotify-names.json, written by scripts/spotify-labels.py).
const assert=require('node:assert/strict'),fs=require('node:fs');
const {chromium}=require('playwright-core');
const dir='app/src/main/assets/appearance/',read=file=>fs.readFileSync(dir+file,'utf8');
const all=JSON.parse(fs.readFileSync('tests/spotify-names.json','utf8'));
const files={'pt-PT':'pt'};
const fill=text=>text.replace('{0}','Lucid Dreams').replace('{1}','Juice WRLD');
const esc=text=>text.replace(/&/g,'&amp;').replace(/"/g,'&quot;').replace(/</g,'&lt;');

async function open(browser,url,body,scripts,css) {
  const page=await browser.newPage({hasTouch:true,isMobile:true,viewport:{width:360,height:640}});
  page.setDefaultTimeout(15000);
  await page.route('**/*',route=>route.request().url().startsWith('https://open.spotify.com/')?
    route.fulfill({contentType:'text/html; charset=utf-8',body}):route.abort());
  await page.goto(url);
  if (css) await page.addStyleTag({content:css});
  await page.evaluate(()=>{
    window.prompt=()=>null;
    window.results=[];
    window.browser={storage:{local:{get:async()=>({onlyfyMobileLayout:true}),set:async()=>{}}},runtime:{
      connectNative:()=>({onMessage:{addListener:fn=>window.command=fn},onDisconnect:{addListener(){}},postMessage:m=>window.results.push(m)}),
      sendMessage:async()=>null}};
  });
  for (const file of scripts) await page.addScriptTag({content:read(file)});
  return page;
}

// No test ids: only the names are left to go by.
async function phone(browser,language,name) {
  const button=(id,label,more='')=>`<button id="${id}" aria-label="${esc(fill(label))}" ${more}>x</button>`;
  const page=await open(browser,'https://open.spotify.com/',`<!doctype html><html lang="${language}"><meta name="viewport" content="width=1000">
    <style>body{margin:0;background:#121212;color:white}button{height:44px;min-width:44px}footer{min-width:620px}#controls{display:flex}</style>
    <div id="main"><div data-testid="root"><div id="shell">
    <div id="global-nav-bar"><div><button data-testid="home-button">H</button>${button('search',name.search[0])}</div><div>${button('friends',name.friendActivity[0])}<button data-testid="user-widget-link">C</button></div></div>
    <div id="Desktop_LeftSidebar_Id"><nav><div id="library-body">${button('library',name.libraryOpen[0])}${button('create',name.create[0])}</div></nav></div>
    <div id="main-view"><main><h1>Home</h1><section id="recent" aria-label="${esc(name.recentSearches[0])}">Old</section>
      <div data-testid="tracklist-row"><a href="/track/lucid">Lucid Dreams</a>${button('more',name.moreFor[1])}</div><div style="height:900px"></div></main></div>
    <aside id="playing-view" aria-label="${esc(name.nowPlayingView[0])}">Now</aside>
    <footer class="Root__now-playing-bar"><aside data-testid="now-playing-bar"><div id="row">
      <div data-testid="now-playing-widget"><a data-testid="context-item-link" href="/track/lucid">Lucid Dreams</a></div>
      <div id="controls" data-testid="player-controls"><div data-testid="general-controls">${button('shuffle',name.shuffleOff[0])}${button('previous',name.previous[0])}${button('play',name.play[1])}${button('next',name.next[0])}${button('repeat',name.repeatOff[0])}</div></div>
      <div id="utils">${button('lyrics',name.lyrics[0])}${button('queue',name.queue[0])}${button('devices',name.connectDevice[0])}</div>
    </div></aside></footer></div></div></div>`,['accent.js','spotify-labels.js','mobile-layout.js'],read('dark.css'));
  try {
    await page.waitForFunction(()=>document.querySelectorAll('footer [data-onlyfy-transport-slot]').length===5);
    const slots=await page.evaluate(()=>['shuffle','previous','play','next','repeat'].map(id=>document.getElementById(id).closest('[data-onlyfy-transport-slot]')?.getAttribute('data-onlyfy-transport-slot')));
    assert.deepEqual(slots,['1','2','3','4','5'],'player buttons');
    await page.waitForFunction(()=>['friends','playing-view','devices'].every(id=>!document.getElementById(id).getClientRects().length))
      .catch(async()=>assert.deepEqual(await page.evaluate(()=>['friends','playing-view','devices'].filter(id=>document.getElementById(id).getClientRects().length)),[],'still shown'));
    for (const id of ['lyrics','queue']) assert.ok((await page.locator('#'+id).boundingBox())?.height>=40,id+' button');
    // Spotify draws the new page after changing the address; that is what OnlyFy reacts to.
    await page.evaluate(()=>{history.pushState({},'','/search/song');document.querySelector('h1').textContent='Results';});
    await page.waitForFunction(()=>getComputedStyle(document.querySelector('#recent')).display==='none').catch(()=>assert.fail('recent searches are shown on the search page'));
    await page.evaluate(()=>{history.pushState({},'','/');document.querySelector('h1').textContent='Home';});
    // The names the selectors stand for, on exactly these controls.
    const found=await page.evaluate(()=>{
      const own=(id,...names)=>[...document.querySelectorAll(onlyfySpotify.named('button',...names))].map(el=>el.id).join()===id;
      return {search:own('search','search'),more:own('more','moreOptions','moreFor'),queue:own('queue','queue'),lyrics:own('lyrics','lyrics'),devices:own('devices','connectDevice'),
        previous:own('previous','previous'),next:own('next','next'),shuffle:own('shuffle','shuffle'),repeat:own('repeat','repeat')};
    });
    assert.deepEqual(Object.entries(found).filter(([,ok])=>!ok).map(([id])=>id),[],'controls that were not found, or mixed up');

    // The playlist window: its list stays between the search field and Done, in both ways Spotify places it.
    await page.setViewportSize({width:360,height:360});
    for (const detached of [false,true]) {
      await page.evaluate(([find,cancel,done,create,liked,add,detached])=>{
        document.body.insertAdjacentHTML('beforeend',`<div id="fixture" style="transform:translateX(0)"><section id="picker" role="dialog" style="position:absolute;top:400px;left:100px;width:292px">
          <h2></h2><input aria-controls="list"><footer id="picker-footer"><button id="cancel"></button><button id="done"></button></footer></section></div>`);
        const box=document.querySelector('#fixture'),list=document.createElement('div');
        list.id='list';list.setAttribute('role','menu');list.style.cssText='position:absolute;top:-180px;left:-80px;width:340px';
        for (const text of [create,liked,...Array.from({length:24},(_,i)=>'Mix '+i)]) {
          const row=document.createElement('button');row.setAttribute('role','menuitem');row.textContent=text;list.append(row);
        }
        box.querySelector('h2').textContent=add;box.querySelector('input').placeholder=find;
        box.querySelector('#cancel').textContent=cancel;box.querySelector('#done').textContent=done;
        if (detached) box.append(list); else box.querySelector('footer').before(list);
        window.saved=false;box.querySelector('#done').onclick=()=>{window.saved=true;box.remove();};
      },[name.findPlaylist[0],name.cancel[1],name.done[0],...name.newPlaylist,name.addToPlaylist[0],detached]);
      const where=()=>page.evaluate(()=>{
        const [list,input,footer]=['#list','#picker input','#picker-footer'].map(s=>document.querySelector(s).getBoundingClientRect());
        return {ok:list.top>=input.bottom-1&&list.bottom<=footer.top+1&&footer.bottom<=361&&input.top>=0&&list.height>40,list:[list.top,list.bottom],input:input.bottom,footer:[footer.top,footer.bottom]};
      });
      let now;for (let n=0;n<100&&!(now=await where()).ok;n++) await page.waitForTimeout(100);
      assert.ok(now.ok,`the playlist window (list ${detached?'outside':'inside'}): `+JSON.stringify(now));
      await page.locator('#done').tap();
      assert.equal(await page.evaluate(()=>window.saved),true,'Done');
    }
  } finally { await page.close(); }
}

// What OnlyFy hides or reacts to in Spotify's menus, tips and messages. Beside each stands something that has to stay.
async function extras(browser,language,name) {
  const page=await open(browser,'https://open.spotify.com/',`<!doctype html><html lang="${language}"><meta name="viewport" content="width=device-width">
    <style>body{margin:0;background:#121212;color:white}button{height:44px;min-width:44px}[role=menu]{position:fixed;top:60px;left:10px;width:300px}</style>
    <nav id="global-nav-bar"><button data-testid="home-button">H</button><button data-testid="user-widget-link"><span data-testid="user-widget-avatar">T</span></button></nav>
    <main id="main-view"><div data-testid="home-page">
      <section id="tips-1" data-testid="component-shelf"><h2></h2><a href="/playlist/a">A</a><button></button></section>
      <section id="tips-2" data-testid="component-shelf"><h2></h2><a href="/playlist/a">A</a><button></button></section>
      <section id="music" data-testid="component-shelf"><h2>New music</h2><a href="/playlist/b">B</a></section></div></main>
    <div id="tooltip" role="tooltip"><button></button></div><div id="other-tooltip" role="tooltip"><button>Volume</button></div>
    <footer><aside data-testid="now-playing-bar"><div data-testid="now-playing-widget"><a href="/track/lucid">Lucid Dreams</a></div>
      <button id="queue" aria-pressed="false">q</button></aside></footer>
    <div id="remote" class="EgAo7_ZXuNWqXBv5I4ag"></div><div id="not-remote" class="EgAo7_ZXuNWqXBv5I4ag">Lucid Dreams</div>`,
    ['accent.js','spotify-labels.js','mobile-layout.js'],read('dark.css'));
  const hidden=(ids,what)=>page.waitForFunction(ids=>ids.every(id=>!document.getElementById(id).getClientRects().length),ids)
    .catch(async()=>assert.deepEqual(await page.evaluate(ids=>ids.filter(id=>document.getElementById(id).getClientRects().length),ids),[],what+' still shown'));
  const shown=async(ids,what)=>assert.deepEqual(await page.evaluate(ids=>ids.filter(id=>!document.getElementById(id).getClientRects().length),ids),[],what+' hidden by mistake');
  const menu=rows=>page.evaluate(rows=>{
    document.querySelector('#menu')?.remove();
    const menu=document.createElement('div');menu.id='menu';menu.setAttribute('role','menu');
    for (const [id,text,tag='button'] of rows) {
      const row=document.createElement(tag);row.id=id;row.textContent=text;
      if (tag==='button') row.setAttribute('role','menuitem'); else if (tag==='a') row.href='/account/overview';
      menu.append(row);
    }
    document.body.append(menu);
  },rows);
  try {
    // Tips for new accounts.
    await page.evaluate(([started,tips])=>{
      for (const [i,id] of ['tips-1','tips-2'].entries()) {
        document.querySelector('#'+id+' h2').textContent=started[i];document.querySelector('#'+id+' button').textContent=tips[i];
      }
      document.querySelector('#tooltip button').textContent=tips[0];
    },[name.gettingStarted,name.moreTips]);
    await hidden(['tips-1','tips-2','tooltip'],'tips');
    await shown(['music','other-tooltip'],'other parts of the page');

    // The profile menu: no offers of Spotify's own app, no news.
    await menu([['account','Account','a'],['install',name.installApp[0]],['download',name.installApp[1]],['desktop',name.desktopApp[0]],['news-item',name.updates[0]+' 3'],['keep','Lucid Dreams']]);
    await page.waitForSelector('#onlyfy-settings-button');
    await hidden(['install','download','desktop','news-item'],'profile menu items');
    await shown(['account','keep','onlyfy-settings-button'],'profile menu items');
    await menu([['account','Account','a'],['news-title',name.updates[0],'h2'],['news-followers','12 '+name.followers[0],'div'],['keep','Lucid Dreams','div']]);
    await page.waitForSelector('#onlyfy-settings-button');
    await hidden(['news-title','news-followers'],'news in the profile menu');
    await shown(['account','keep'],'the rest of the profile menu');

    // A song's menu keeps its own Download, and "Go to ..." closes the open queue.
    await menu([['desktop',name.desktopApp[0]],['download',name.installApp[1]],['stay','Lucid Dreams'],...name.goTo.map((text,i)=>['go-'+i,text])]);
    await hidden(['desktop'],'"open in the desktop app"');
    await shown(['download','stay',...name.goTo.map((_,i)=>'go-'+i)],'song menu items');
    await page.evaluate(label=>{
      const queue=document.querySelector('#queue');queue.setAttribute('aria-label',label);
      queue.onclick=()=>queue.setAttribute('aria-pressed',String(queue.getAttribute('aria-pressed')!=='true'));
    },name.queue[0]);
    for (const id of ['stay',...name.goTo.map((_,i)=>'go-'+i)]) {
      const open=await page.evaluate(async id=>{
        const queue=document.querySelector('#queue');queue.setAttribute('aria-pressed','true');
        document.getElementById(id).click();
        for (let n=0;n<(id==='stay'?20:200)&&queue.getAttribute('aria-pressed')==='true';n++) await new Promise(done=>setTimeout(done,20));
        return queue.getAttribute('aria-pressed')==='true';
      },id);
      assert.equal(open,id==='stay',`the queue after "${id==='stay'?'another item':name.goTo[Number(id.slice(3))]}"`);
    }
    await page.evaluate(()=>document.querySelector('#menu').remove());

    // The bar that says another device plays.
    await page.evaluate(text=>{document.querySelector('#remote').textContent=text;},name.playingOn[0].replace('{0}','Living room'));
    await page.waitForFunction(()=>document.querySelector('#remote').hasAttribute('data-onlyfy-remote-playback')).catch(()=>assert.fail('the bar of another device was not found'));
    assert.equal(await page.evaluate(()=>document.querySelector('#not-remote').hasAttribute('data-onlyfy-remote-playback')),false,'another bar was taken for the one of another device');
  } finally { await page.close(); }
}

// Spotify's questions and messages, and the title of the open queue.
async function messages(browser,language,name) {
  const page=await open(browser,'https://open.spotify.com/',`<!doctype html><html lang="${language}"><meta name="viewport" content="width=device-width">
    <style>body{margin:0;background:#121212;color:white}button{height:44px;min-width:44px}</style>
    <div id="main"><div data-testid="root"><div id="shell"><div id="main-view"><main><h1>Home</h1></main></div>
    <aside id="side" hidden><div id="queue-top"><div id="queue-head"><h2>${esc(name.queue[0])}</h2><button>x</button></div>
      <h3>${esc(name.queueSection[0])}</h3></div><ul><li><a href="/track/lucid">Lucid Dreams</a></li></ul></aside>
    <footer class="Root__now-playing-bar"><aside data-testid="now-playing-bar"><div data-testid="now-playing-widget"><a href="/track/lucid">Lucid Dreams</a></div>
      <button id="queue" aria-label="${esc(name.queue[0])}" aria-pressed="false">q</button></aside></footer></div></div></div>`,
    ['accent.js','spotify-labels.js','mobile-layout.js'],read('dark.css'));
  try {
    // "Clear queue?" and "Already added" become a card with both of their buttons.
    for (const [type,title,no,yes] of [...name.clearQueue.map(yes=>['queue',name.clearQueueQuestion[0],name.cancel[0],yes]),['duplicate',name.alreadyAdded[0],name.dontAdd[0],name.addAnyway[0]]]) {
      await page.evaluate(([title,no,yes])=>{
        document.querySelector('#question')?.remove();
        document.body.insertAdjacentHTML('beforeend','<div id="question"><div><h2></h2><p>Lucid Dreams</p></div><div><button id="no"></button><button id="yes"></button></div></div>');
        document.querySelector('#question h2').textContent=title;document.querySelector('#no').textContent=no;document.querySelector('#yes').textContent=yes;
      },[title,no,yes]);
      await page.waitForFunction(type=>document.querySelector('#question').getAttribute('data-onlyfy-confirmation')===type&&
        document.querySelector('#no').hasAttribute('data-onlyfy-confirm-cancel')&&document.querySelector('#yes').hasAttribute('data-onlyfy-confirm-action'),type)
        .catch(()=>assert.fail(`the question "${title}" with "${no}" and "${yes}" was not recognised`));
    }
    await page.evaluate(()=>document.querySelector('#question').remove());

    // Messages about smart shuffle stay away, others are shown.
    for (const [i,text] of name.shuffleNotice.entries()) {
      await page.evaluate(([i,text])=>{
        for (const [id,words] of [['notice-'+i,text],['other-'+i,'Lucid Dreams']]) {
          const box=document.createElement('div');box.id=id;box.setAttribute('role','status');box.innerHTML='<span></span>';box.firstChild.textContent=words;document.body.append(box);
        }
      },[i,text]);
      await page.waitForFunction(i=>!document.querySelector('#notice-'+i).getClientRects().length,i).catch(()=>assert.fail(`the message "${text}" is shown`));
      assert.equal(await page.evaluate(i=>document.querySelector('#other-'+i).getClientRects().length>0,i),true,'another message is hidden');
    }

    // The queue opens as a page of its own, with its title above the songs.
    await page.evaluate(()=>{document.querySelector('#side').hidden=false;document.querySelector('#queue').setAttribute('aria-pressed','true');});
    await page.waitForFunction(()=>document.querySelector('#side').getAttribute('data-onlyfy-player-pane')==='queue').catch(()=>assert.fail('the open queue was not found'));
    await page.waitForFunction(()=>document.querySelector('#queue-head').hasAttribute('data-onlyfy-queue-header'))
      .catch(async()=>assert.fail('the title of the queue was not found: '+await page.evaluate(()=>document.querySelector('[data-onlyfy-queue-header]')?.id||'nothing')));
  } finally { await page.close(); }
}

// Android Auto's Library filters, search and empty queue.
async function carPages(browser,language,name) {
  const page=await open(browser,'https://open.spotify.com/search/nothing',`<!doctype html><html lang="${language}"><main id="main-view"></main>
    <aside id="Desktop_LeftSidebar_Id"><div id="filters"></div><div role="grid" id="lib"></div></aside><aside id="side" hidden></aside>
    <footer data-testid="now-playing-bar"><button id="queue" aria-pressed="false" aria-label="${esc(name.queue[0])}">q</button></footer>`,
    ['spotify-labels.js','car-catalog.js']);
  const catalog=async(action,target)=>{
    const started=Date.now(),answer=await page.evaluate(request=>onlyfyCatalog(request,{cancelled:false}),{action,target,allowScroll:true});
    return {...answer,ms:Date.now()-started};
  };
  const titles=answer=>answer.items?.map(row=>row.title);
  try {
    // Nothing found is an answer, not a page that has yet to load.
    await page.evaluate(text=>{const p=document.createElement('h1');p.textContent=text;document.querySelector('main').append(p);},name.noResults[0].replace('{0}','nothing'));
    const none=await catalog('searchBrowse','nothing');
    assert.deepEqual([none.ok,none.items],[true,[]],'a search without results');

    // Results without a link are told apart by the title of their section.
    await page.evaluate(sections=>{
      document.querySelector('main').innerHTML='';
      for (const [title,heading] of sections) {
        const section=document.createElement('section');section.innerHTML='<h2></h2><div data-encore-id="card"><img width="80" height="80" src="https://i.scdn.co/image/a"><span data-encore-id="text"></span></div>';
        section.firstChild.textContent=heading;section.querySelector('span').textContent=title;document.querySelector('main').append(section);
      }
    },[['One',name.playlists[2]],['Two',name.artists[1]],['Three',name.albums[1]]]);
    const found=await catalog('searchBrowse','nothing');
    assert.deepEqual(found.items?.map(row=>[row.title,row.path.split('/').at(-2)]),[['One','playlist'],['Two','artist'],['Three','album']],'sections of a search');

    // The Library is shown whole, also when a filter was left on.
    await page.evaluate(name=>{
      const all=[['My mix',name.playlist[0],'playlists'],['ABBA',name.artist[0],'artists'],['Arrival',name.album[0],'albums']];
      window.draw=chosen=>{
        const filters=document.querySelector('#filters'),lib=document.querySelector('#lib');filters.innerHTML=lib.innerHTML='';
        const add=(text,label,next)=>{const b=document.createElement('button');b.textContent=text;if(label)b.setAttribute('aria-label',label);b.onclick=()=>draw(next);filters.append(b);};
        if (chosen) { add('x',name.clearFilters[0],''); add(name[chosen][0],'',''); }
        else for (const kind of ['playlists','artists','albums']) add(name[kind][0],'',kind);
        for (const [title,type,kind] of all) if (!chosen||kind===chosen) lib.insertAdjacentHTML('beforeend','<div role="row"><div role="gridcell"><div data-encore-id="listRow"><img width="40" height="40" src="https://i.scdn.co/image/l'+title.length+'"><span data-encore-id="text">'+title+'</span><small>'+type+'</small></div></div></div>');
      };
      draw('artists');
    },name);
    assert.deepEqual(titles(await catalog('browse','library')),['My mix','ABBA','Arrival'],'the Library with a filter left on');
    for (const [kind,title] of [['playlists','My mix'],['artists','ABBA'],['albums','Arrival']])
      assert.deepEqual(titles(await catalog('browse',kind)),[title],kind+' in the Library');

    // The queue opens by its button, and an empty one is not waited for.
    for (const text of name.queueEmpty) {
      await page.evaluate(([title,text])=>{
        const side=document.querySelector('#side'),queue=document.querySelector('#queue');side.className='Root__right-sidebar';side.hidden=true;
        side.innerHTML='<h2></h2><div><p></p></div>';side.querySelector('h2').textContent=title;side.querySelector('p').textContent=text;
        queue.setAttribute('aria-pressed','false');queue.onclick=()=>{queue.setAttribute('aria-pressed','true');side.hidden=false;};
      },[name.queue[0],text]);
      const empty=await catalog('browse','queue');
      assert.deepEqual([empty.ok,empty.items],[true,[]],'the empty queue');
      assert.ok(empty.ms<7000,`an empty queue ("${text}") is waited for: ${empty.ms} ms`);
    }
  } finally { await page.close(); }
}

async function car(browser,language,name) {
  const page=await open(browser,'https://open.spotify.com/playlist/music',`<!doctype html><html lang="${language}"><main id="main-view"></main>
    <div id="lists"><div role="grid" id="lib"></div></div>
    <button id="filter" aria-pressed="false"></button>
    <footer data-testid="now-playing-bar"><div data-testid="player-controls"><button id="shuffle">s</button><button id="play">p</button><button id="repeat">r</button></div></footer>`,
    ['spotify-labels.js','car-catalog.js','car-player.js']);
  try {
    await page.evaluate(([name,play,pause])=>{
      const shuffle=document.querySelector('#shuffle'),repeat=document.querySelector('#repeat');
      window.states={shuffle:0,repeat:0};
      const draw=()=>{
        shuffle.setAttribute('aria-label',[name.shuffleOff[0],name.shuffleOn[0],name.shuffleSmart[0]][states.shuffle]);
        repeat.setAttribute('aria-label',[name.repeatOff[0],name.repeatAll[0],name.repeatOne[0]][states.repeat]);
        repeat.setAttribute('aria-checked',['false','true','mixed'][states.repeat]);
      };
      shuffle.onclick=()=>{states.shuffle=(states.shuffle+1)%3;draw();};
      repeat.onclick=()=>{states.repeat=(states.repeat+1)%3;draw();};
      draw();
      window.pressed=[];
      const main=document.querySelector('main');
      const button=(id,label,parent)=>{const b=document.createElement('button');b.setAttribute('aria-label',label);b.onclick=()=>pressed.push(id);parent.append(b);return b;};
      main.innerHTML='<div data-testid="playlist-header"><h1>Music</h1></div><div data-testid="action-bar"></div>'+
        '<div data-testid="tracklist-row"><a href="/track/lucid">Lucid Dreams</a><a href="/artist/juice">Juice WRLD</a></div>';
      const bar=main.querySelector('[data-testid=action-bar]');
      button('list shuffle',name.shuffleOff[2].replace('{0}','Music'),bar);
      button('list',play[0].replace('Lucid Dreams','Music'),bar);
      button('list more',name.moreFor[0].replace('{0}','Music'),bar);
      const row=main.querySelector('[data-testid=tracklist-row]');
      button('song',play[1],row);button('add',name.addToPlaylist[0],row);button('song more',name.moreFor[1].replace('{0}','Lucid Dreams').replace('{1}','Juice WRLD'),row);
      const lib=document.querySelector('#lib');lib.setAttribute('aria-label',name.yourLibrary[0]);
      for (const [title,type] of [['My mix',name.playlist[0]+' · me'],['ABBA',name.artist[0]],['Arrival',name.album[0]+' · ABBA']])
        lib.insertAdjacentHTML('beforeend','<div role="row"><div role="gridcell"><div data-encore-id="listRow"><img width="40" height="40" src="https://i.scdn.co/image/l'+title.length+'"><span data-encore-id="text">'+title+'</span><small>'+type+'</small></div></div></div>');
    },[name,name.play.slice(2).map(fill),name.pause.slice(2).map(fill)]);
    let id=0;
    const ask=async(action,target)=>{
      const mine=++id;
      await page.evaluate(([id,action,target])=>window.command({id,action,target}),[mine,action,target]);
      await page.waitForFunction(id=>window.results.some(r=>r.id===id),mine,{timeout:15000});
      return page.evaluate(id=>window.results.find(r=>r.id===id),mine);
    };
    for (const kind of ['shuffle','repeat']) for (const state of [1,2,0]) {
      const answer=await ask(kind);
      assert.equal(answer.ok,true,kind+' '+state);
      assert.equal(answer.modes[kind],state,`${kind} is shown as ${answer.modes[kind]} in place of ${state}`);
    }
    const catalog=(action,target,more={})=>page.evaluate(request=>onlyfyCatalog(request,{cancelled:false}),{action,target,allowScroll:true,...more});
    const library=await catalog('browse','library');
    assert.deepEqual(library.items?.map(row=>[row.title,row.path.split('/').at(-2)]),[['My mix','playlist'],['ABBA','artist'],['Arrival','album']],'library');
    assert.equal((await catalog('play','/track/lucid')).ok,true,'song');
    assert.deepEqual(await page.evaluate(()=>window.pressed.splice(0)),['song'],'the song\'s button');
    // Shuffled, a list starts with its own button.
    await catalog('playList','/playlist/music',{shuffle:true});
    assert.equal((await page.evaluate(()=>window.pressed))[0],'list','the button of the list: '+await page.evaluate(()=>window.pressed.join()));
  } finally { await page.close(); }
}

(async()=>{
  const supported=fs.readdirSync('app/src/main/assets/languages').map(file=>file.replace('.json','')).concat('en').sort();
  assert.deepEqual(Object.keys(all).map(language=>files[language]||language).sort(),supported,'Spotify\'s names are missing for a language of the app');
  const only=process.env.ONLY?.split(',');
  const work=Object.keys(all).filter(language=>!only||only.includes(language)).flatMap(language=>[[phone,language],[extras,language],[messages,language],[car,language],[carPages,language]]);
  const browser=await chromium.launch({executablePath:process.env.CHROME,headless:true,args:['--no-sandbox']});
  const failed=[];
  try {
    await Promise.all(Array.from({length:8},async()=>{
      for (let next;(next=work.shift());) {
        const [test,language]=next;
        await test(browser,language,all[language]).catch(error=>failed.push(`${[car,carPages].includes(test)?'Android Auto':'phone'} ${language}: ${error.message}`));
      }
    }));
  } finally { await browser.close(); }
  // GitHub shows these on the page of the build.
  if (process.env.GITHUB_ACTIONS) for (const text of failed.slice(0,8)) console.log('::error::'+text.replace(/\s+/g,' ').slice(0,300));
  if (failed.length) { console.error(failed.sort().join('\n\n')); process.exit(1); }
  console.log(`PASS: the phone layout, the playlist window, Spotify's menus, tips and messages, and Android Auto find Spotify's controls in ${only?only.join():supported.length+' languages'}.`);
})();
