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
  const work=Object.keys(all).filter(language=>!only||only.includes(language)).flatMap(language=>[[phone,language],[car,language]]);
  const browser=await chromium.launch({executablePath:process.env.CHROME,headless:true,args:['--no-sandbox']});
  const failed=[];
  try {
    await Promise.all(Array.from({length:4},async()=>{
      for (let next;(next=work.shift());) {
        const [test,language]=next;
        await test(browser,language,all[language]).catch(error=>failed.push(`${test===phone?'phone':'Android Auto'} ${language}: ${error.message}`));
      }
    }));
  } finally { await browser.close(); }
  // GitHub shows these on the page of the build.
  if (process.env.GITHUB_ACTIONS) for (const text of failed.slice(0,8)) console.log('::error::'+text.replace(/\s+/g,' ').slice(0,300));
  if (failed.length) { console.error(failed.sort().join('\n\n')); process.exit(1); }
  console.log(`PASS: the phone layout, the playlist window and Android Auto find Spotify's controls in ${only?only.join():supported.length+' languages'}.`);
})();
