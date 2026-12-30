// Synthetic signed-in controls. Run with playwright-core and CHROME=/path/to/chrome.
const { chromium } = require('playwright-core');
const assert = require('node:assert/strict'), fs = require('node:fs'), path = require('node:path');
// Two fingers moving apart: the phone layout stays as it is, the desktop layout zooms.
async function testNoZoom(browser) {
  for (const mobile of [true,false]) {
    const page = await browser.newPage({hasTouch:true,isMobile:true,viewport:{width:390,height:844}});
    await page.route('https://open.spotify.com/**',route=>route.fulfill({contentType:'text/html; charset=utf-8',body:fixture}));
    await page.goto('https://open.spotify.com/');
    await page.evaluate(mobile=>{
      window.prompt=(message,mode)=>{ window.mode=mode; };
      window.browser={storage:{local:{get:async()=>({onlyfyMobileLayout:mobile}),set:async()=>{}}}};
    },mobile);
    await page.addStyleTag({path:dir+'dark.css'});
    for (const file of ['spotify-labels.js','mobile-layout.js']) await page.addScriptTag({path:dir+file});
    await page.waitForFunction(mobile=>document.documentElement.classList.contains('onlyfy-mobile-layout')===mobile,mobile);
    await page.waitForTimeout(500);
    const before = await page.evaluate(()=>visualViewport.scale);
    const devtools = await page.context().newCDPSession(page);
    const fingers = (type,gap)=>devtools.send('Input.dispatchTouchEvent',{type,
      touchPoints:type==='touchEnd'?[]:[{x:195,y:400-gap,id:0},{x:195,y:400+gap,id:1}]});
    await fingers('touchStart',30);
    for (let gap=40; gap<=200; gap+=10) { await fingers('touchMove',gap); await page.waitForTimeout(16); }
    await fingers('touchEnd');
    await page.waitForTimeout(300);
    const after = await page.evaluate(()=>visualViewport.scale);
    if (mobile) assert.deepEqual([before,after],[1,1],'The phone layout must not zoom');
    else assert.ok(after > before*1.2,`The desktop layout can be zoomed: ${before} to ${after}`);
    await page.close();
  }
  console.log('PASS: two fingers zoom the desktop layout, never the phone layout.');
}
// The full player is open and its opening movement is over.
const playerSettled = async page => {
  await page.locator('[data-onlyfy-now-playing]').waitFor();
  await page.waitForFunction(()=>document.querySelector('[data-onlyfy-now-playing]').getAnimations({subtree:true}).length===0);
};
const dir = 'app/src/main/assets/appearance/';
const fixture = `<!doctype html><meta charset="utf-8"><meta name="viewport" content="width=1000">
<style>
body{margin:0;color:white;background:#121212;font:15px system-ui}
body>div:not([id],[class]){display:none}
#main{min-width:800px} #shell{display:grid;grid-template-areas:"top-banner top-banner top-banner" "global-nav global-nav global-nav" "left-sidebar main-view right-sidebar" "now-playing-bar now-playing-bar now-playing-bar";grid-template-columns:280px 1fr 40px;height:100vh}
#global-nav-bar{grid-area:global-nav;display:flex;background:black}#main-view{grid-area:main-view;overflow:auto}
#Desktop_LeftSidebar_Id{grid-area:left-sidebar}
#main-view,.main-view-container__scroll-node,.main-view-container__scroll-node>div{height:100%;min-height:0;box-sizing:border-box}
.main-view-container__scroll-node>div,main{overflow:auto}
main{max-height:100%}
#lyrics-cinema{grid-area:1 / 2 / 4 / -1;background:#174d58;overflow:auto;z-index:20}
#shell.cinema #global-nav-bar,#shell.cinema footer{visibility:hidden;opacity:0}
#shell.cinema #main-view{visibility:hidden}
#shell.lingering{background:#a02445;transition:background 600ms}
#lyrics-cinema[hidden]{display:none}
#lyrics-cinema p{font-size:36px;font-weight:bold;padding:10px 0}
#native-rail{grid-area:right-sidebar;min-width:0}
#native-rail[hidden],#late-cinema[hidden]{display:none}
#late-cinema{grid-area:1 / 1 / -1 / -1;z-index:20;transform:translateY(12px);overflow:clip;container:cinema/size}
#late-cinema #routed-lyrics{height:100vh;background:#174d58}
#shell.late #global-nav-bar,#shell.late footer,[data-npb-layer].dimmed{opacity:0;visibility:hidden}
#library-body.compact #library-title,#library-body.compact [role=tablist],#library-body.compact [data-encore-id=text]{display:none}
#library-body:not(.compact) #library-icon{display:none}
#library-body .list-scroll{overflow:auto;flex:1;min-height:0}
#library-body{display:flex;flex-direction:column;height:100%}
#library-body .list-scroll a{min-height:54px;padding:8px;color:white;text-decoration:none}
#library-body .list-scroll i{height:48px;background:#486b8d;border-radius:4px}
footer{grid-area:now-playing-bar;margin:-8px;min-width:620px}
#row,#general,#controls,#track,#utils,#left{display:flex;align-items:center}#row{height:72px}#row>div{width:30%;min-width:180px}
#controls{flex-direction:column}#general{justify-content:center;gap:12px}
#track{gap:10px}#art{width:42px;height:42px;flex-shrink:0;background:#278085;border-radius:4px}
button{color:white;background:#292929;border-radius:30px;border:0;height:44px;min-width:44px;font:inherit}
#left>[data-testid=home-button],#left>[data-testid=search-icon]{width:48px;height:48px;border-radius:50%;background:#1f1f1f}
#play{background:white;color:black}#left{gap:4px}small{color:#bbb}input{width:90%}
[role=menu]{position:fixed;top:56px;right:4px;background:#282828;width:200px;z-index:20}
</style>
<div id="main"><div data-testid="root"><div id="shell">
<div id="global-nav-bar"><div id="left"><button data-testid="home-button">⌂</button><button data-testid="search-icon">⌕</button></div><div><div style="display:flex"><button title="Notifications" id="bell"></button><button data-testid="friend-activity-button" aria-label="Friends">F</button><button data-testid="user-widget-link">C</button></div></div></div>
<div id="Desktop_LeftSidebar_Id"><nav style="width:72px"><div id="library-body" class="compact" style="width:72px;overflow:auto;height:100%">
<header style="display:flex;align-items:center;gap:6px"><button data-testid="collapse-library-button" aria-label="Expand Your Library"><svg id="library-icon" width="18" height="18" viewBox="0 0 18 18" aria-hidden="true"><path stroke="white" stroke-width="2" d="M3 2v14m6-14v14m6-14v14"/></svg><span id="library-title">Your Library</span></button><button aria-label="Create">+</button><button id="native-resize-library" aria-label="Show more"><svg width="16" height="16" viewBox="0 0 16 16" aria-hidden="true"><path stroke="white" d="M2 14l4-4m4-4l4-4"/></svg></button></header>
<button data-testid="expand-button" aria-label="Expand library sidebar">↗</button><div role="tablist"><button>Playlists</button><button>Artists</button></div>
<div class="list-scroll"><div role="grid" style="min-width:500px"><div role="row"><div role="gridcell">
<a href="#mix" data-encore-id="listRow" style="display:flex"><i style="width:48px;flex:none"></i>
<div style="min-width:0"><div data-encore-id="text">A really long playlist name that should fit on a single line without pushing anything away</div></div></a></div></div>
${Array.from({length:24},(_,i)=>'<div role="row"><div role="gridcell"><a href="#mix'+i+'" data-encore-id="listRow" style="display:flex"><i style="width:48px;flex:none;background:hsl('+i*43+',38%,37%)"></i><div style="min-width:0"><div data-encore-id="text">Playlist '+(i+1)+'</div><small data-encore-id="text">Playlist · Local account</small></div></a></div></div>').join('')}</div></div></div></nav></div>
<div id="main-view"><div class="main-view-container__scroll-node"><div id="home-scroll"><div class="main-view-container__scroll-node-child"><main><div data-testid="home-page" style="min-height:1800px;padding-bottom:200px"><div class="h1AjDPMDbQn9UTUl6owY" style="height:1400px;background:linear-gradient(red,black)">Playlist</div></div></main></div></div></div></div>
<div id="lyrics-cinema" hidden><div data-testid="lyrics-page">${Array.from({length:24},(_,i)=>'<p data-testid="lyrics-line">Lyric line '+i+' with words for wrapping</p>').join('')}</div></div>
<footer class="Root__now-playing-bar"><aside data-testid="now-playing-bar"><div data-npb-layer id="row">
<div><div id="track" data-testid="now-playing-widget"><img id="art" data-testid="cover-art-image" src="data:image/gif;base64,R0lGODlhAQABAIAAAAAAAP///yH5BAEAAAAALAAAAAABAAEAAAIBRAA7"><div style="min-width:0"><div data-testid="context-item-info-title"><a style="color:inherit;text-decoration:none" data-testid="context-item-link" href="/track/4cOdK2wGLETKBW3PvgPWqT?si=fixture">A track with a very long title that cannot fit on a single line</a></div><a id="native-artist" href="/artist/testartist">Artist name</a></div><button id="native-add-track" aria-label="Add to playlist">+</button></div></div>
<div><div id="controls" data-testid="player-controls"><div id="general" data-testid="general-controls"><div><button data-testid="control-button-shuffle">⤨</button></div><div id="transport-middle" style="display:flex;gap:12px"><button data-testid="control-button-skip-back">◀</button><div><button id="play" style="position:relative;left:-14px;transform:translateX(-4px);margin-inline-end:14px" data-testid="control-button-playpause"><span id="play-face" style="position:relative;left:-12px;transform:translateX(-4px);display:inline-grid;width:32px;height:32px;place-items:center">▶</span></button></div><button data-testid="control-button-skip-forward">▶</button></div><button data-testid="control-button-repeat">↻</button></div><input type="range" data-testid="playback-progressbar"></div></div>
<div><div id="utils"><button data-testid="lyrics-button" aria-label="Lyrics" aria-pressed="false">♩</button><button data-testid="control-button-queue" aria-label="Queue" aria-pressed="false">≡</button><button data-testid="connect-device-button" aria-label="Connect to a device">▣</button><button data-testid="fullscreen-mode-button">Fullscreen</button><div data-testid="volume-bar">Volume</div></div></div>
</div><div data-testid="connect-bar" style="min-height:18px"> </div></aside></footer>
<div id="expanded-panel-portal" style="grid-area:right-sidebar"><section><h2>Now Playing</h2><ol><li>Related song</li></ol></section></div>
<div id="native-rail" hidden><div style="width:286px"><h2>Queue</h2><ol>${Array.from({length:24},(_,i)=>`<li data-testid="queue-track" style="min-height:44px;display:flex;align-items:center;justify-content:space-between"><span>Track ${i+1}</span>${i%2===0?'<div style="opacity:0;visibility:hidden;display:none" data-testid="context-menu-button"><button data-testid="more-button" aria-label="More options" style="opacity:0">⋯</button></div>':''}</li>`).join('')}</ol></div></div>
</div></div></div>`;
// "Playing on ..." opens Spotify's own list of devices: in the panel on the right, or in a pop-up above a button the phone layout hides.
async function testDevices(browser) {
  for (const kind of ['panel','popup']) {
    const page = await browser.newPage({viewport:{width:390,height:844},hasTouch:true,isMobile:true});
    page.setDefaultTimeout(5000);
    await page.route('https://open.spotify.com/**',r=>r.fulfill({contentType:'text/html',body:`<!doctype html><meta name="viewport" content="width=device-width">
      <style>body{margin:0;background:#121212;color:white;font:16px system-ui}
      #shell{display:grid;height:100vh;grid-template:"global-nav global-nav global-nav" 56px "left-sidebar main-view right-sidebar" 1fr "now-playing-bar now-playing-bar now-playing-bar" 200px / 0 1fr 0}
      #global-nav-bar{grid-area:global-nav;display:flex}#global-nav-bar button{width:48px;height:48px}#Desktop_LeftSidebar_Id{grid-area:left-sidebar;overflow:hidden}
      #main-view{grid-area:main-view;overflow:auto}#album{display:block;height:400px}footer{grid-area:now-playing-bar;background:#000}
      .dMf_PkfPVTEuSmc11MZp{grid-area:right-sidebar;overflow:hidden;transform:translateX(10px)}
      .SwoI_U_X4O3wXD7db3su{height:100%;position:relative;overflow:hidden}.scroll{height:100%;overflow:auto}
      .hgYcPkpsyCzFmUdgrJ_U{display:contents}
      .OWScoE7Q2JnLiPvYVyBm{position:absolute;left:0;top:0;width:360px;min-height:480px;max-height:560px;display:flex;flex-direction:column}
      .EgAo7_ZXuNWqXBv5I4ag{display:flex;justify-content:flex-end;align-items:center;height:24px;padding-inline:2px 8px;--background-base:#5aa9ff;--text-base:#000;background:var(--background-base);color:var(--text-base)}
      .EgAo7_ZXuNWqXBv5I4ag>svg{margin-inline-end:8px;flex:none}.Di786CSUVvZf8FY_rEXk{display:flex;align-items:center;background:none;border:0;color:inherit;font:700 13px system-ui;text-decoration:underline}</style>
      <div data-testid="root"><div id="shell"><nav id="global-nav-bar"><div><button data-testid="home-button">H</button></div><div><button data-testid="search-icon">S</button></div></nav>
      <nav id="Desktop_LeftSidebar_Id"><h2>Your Library</h2></nav>
      <main id="main-view"><h1>Home</h1><a id="album" href="/album/one">Album</a></main>
      <div class="dMf_PkfPVTEuSmc11MZp"><div id="rail" class="IZcjIS3GveeQ1JB2E7EF" style="width:0;height:100%"></div></div>
      <footer class="Root__now-playing-bar"><div data-testid="now-playing-bar"><div data-testid="now-playing-widget"><div data-testid="cover-art-button"><img data-testid="cover-art-image" id="art" style="width:42px;height:42px" src="data:image/svg+xml,%3Csvg xmlns='http://www.w3.org/2000/svg' width='42' height='42'%3E%3C/svg%3E"></div>
      <div data-testid="context-item-info-title"><a data-testid="context-item-link" href="/track/one">Song</a></div><div data-testid="context-item-info-subtitles"><a data-testid="context-item-info-artist" href="/artist/one">Artist</a></div></div>
      <div data-testid="player-controls"><button data-testid="control-button-playpause" aria-label="Play">P</button></div>
      <button data-testid="lyrics-button" aria-label="Lyrics" aria-pressed="false">L</button><button data-testid="control-button-queue" aria-label="Queue" aria-pressed="false">Q</button>
      <button id="connect" aria-label="Connect to a device" aria-pressed="false">D</button>
      <div id="bar" class="EgAo7_ZXuNWqXBv5I4ag encore-bright-accent-set Pf4VQZyvjNQ0m3VwO1Qw"><svg class="qmB3vdYEVntKC9QqMvTf" role="presentation" width="16" height="16" viewBox="0 0 16 16"><circle cx="8" cy="8" r="7"/></svg><button id="words" class="Di786CSUVvZf8FY_rEXk"><span>Playing on Web Player (Firefox)</span></button></div>
      </div></footer></div></div>`}));
    await page.goto('https://open.spotify.com/');
    await page.evaluate(kind=>{
      window.replies = {}; window.albumClicks = 0;
      window.browser = {storage:{local:{get:async()=>({onlyfyMobileLayout:true})}},
        runtime:{connectNative:()=>({onMessage:{addListener:callback=>window.phoneMessage=callback},onDisconnect:{addListener:()=>{}},
          postMessage:message=>{ if (message.back) window.replies[message.back] = message.handled; }})}};
      window.prompt = ()=>null;
      const connect = document.getElementById('connect');
      document.getElementById('album').addEventListener('click',event=>{ event.preventDefault(); window.albumClicks++; });
      window.toggleDevices = ()=>{
        const open = document.getElementById('devices');
        connect.setAttribute('aria-pressed',String(!open));
        if (open) {
          // Spotify puts its own view of the current song back: at once, beside the list that is still leaving, or once it has loaded.
          const song = ()=>document.getElementById('rail').insertAdjacentHTML('beforeend','<aside data-testid="now-playing-view" aria-label="Now playing view"><p>Song</p></aside>');
          document.querySelector('[data-testid=now-playing-view]')?.remove();
          if (kind !== 'panel') { open.remove(); return; }
          const way = window.songWay = ((window.songWay ?? -1)+1)%3;
          if (way === 1) { song(); setTimeout(()=>open.remove(),200); return; }
          open.remove();
          way ? setTimeout(song,3000) : song();
          return;
        }
        document.querySelector('[data-testid=now-playing-view]')?.remove();
        const rows = '<div role="group">' + Array.from({length:14},(_,i)=>`<div role="button" style="height:56px" class="device" data-testid="device-picker-row-sidepanel">Device ${i}</div>`).join('') + '</div>';
        if (kind === 'panel') document.getElementById('rail').innerHTML = `<aside id="Desktop_PanelContainer_Id" class="SwoI_U_X4O3wXD7db3su" aria-label="Connect to a device" tabindex="-1"><div class="scroll"><h1>Connect</h1><button id="close-devices" aria-label="Close">x</button>${rows}</div></aside>`;
        else document.body.insertAdjacentHTML('beforeend',`<div class="popover OWScoE7Q2JnLiPvYVyBm" data-encore-id="popover" role="dialog"><div class="hgYcPkpsyCzFmUdgrJ_U"><h3>Connect</h3><div class="scroll">${rows}</div></div></div>`);
        const list = document.querySelector(kind === 'panel' ? '#rail aside' : '[data-encore-id=popover]');
        list.dataset.fixture = 'devices';
        list.querySelectorAll('.device').forEach(row=>row.addEventListener('click',()=>window.chosen = row.textContent));
        list.querySelector('#close-devices')?.addEventListener('click',()=>window.toggleDevices());
      };
      // The list is found by its mark; its real id belongs to Spotify.
      const byId = document.getElementById.bind(document);
      document.getElementById = id=>id === 'devices' ? document.querySelector('[data-fixture=devices]') : byId(id);
      connect.addEventListener('click',()=>window.toggleDevices());
      document.getElementById('words').addEventListener('click',()=>window.toggleDevices());
      // Spotify remembers its panel for the next start.
      if (kind === 'panel') window.toggleDevices();
    },kind);
    await page.addStyleTag({path:dir+'dark.css'});
    for (const file of ['spotify-labels.js','mobile-layout.js']) await page.addScriptTag({path:dir+file});
    await page.evaluate(()=>window.phoneMessage({phoneSurface:true}));
    const list = page.locator('[data-fixture=devices]'), bar = page.locator('#bar');
    await page.waitForFunction(()=>document.querySelector('#bar').hasAttribute('data-onlyfy-remote-playback'));
    await page.waitForTimeout(400);
    assert.equal(await list.count(),0,kind+': a list left open does not come back at the next start');
    const main = ()=>page.locator('#main-view').evaluate(el=>{ const {x,y,width,height}=el.getBoundingClientRect(); return [x,y,width,height]; });
    const before = await main();
    const opened = async ()=>{
      await list.waitFor();
      // Until its opening movement is over.
      await page.waitForFunction(()=>!document.querySelector('[data-onlyfy-opening]') &&
        document.querySelector('[data-fixture=devices][data-onlyfy-devices]')?.getBoundingClientRect().bottom <= innerHeight);
      const box = await list.boundingBox();
      assert.ok(box.x >= 0 && box.y >= 0 && box.x+box.width <= 391 && box.y+box.height <= 845 && box.width > 350 && box.height > 400 && Math.abs(box.x-(390-box.x-box.width)) <= 1,kind+': '+JSON.stringify(box));
    };
    const player = page.locator('[data-onlyfy-now-playing]');
    const closed = async open=>{
      await list.waitFor({state:'detached'});
      if (kind === 'panel') await page.locator('[data-testid=now-playing-view]').waitFor({state:'attached'});
      await page.waitForTimeout(700);
      assert.equal(await player.count(),open ? 1 : 0,kind+': closing the list leaves the screen as it was');
    };
    // The words themselves; choose a device, also one further down.
    await page.locator('#words').tap(); await opened();
    assert.deepEqual(await main(),before,kind+': the page behind stays in place');
    await list.locator('.device').first().tap();
    assert.equal(await page.evaluate(()=>window.chosen),'Device 0');
    await list.locator('.device').last().tap();
    assert.equal(await page.evaluate(()=>window.chosen),'Device 13');
    if (process.env.SCREENSHOTS) await page.screenshot({path:process.env.SCREENSHOTS+'/devices-'+kind+'.png'});
    // A tap beside it only closes it.
    await page.touchscreen.tap(195,110); await closed();
    assert.equal(await page.evaluate(()=>window.albumClicks),0);
    // The blue beside the words opens it as well; Back closes it.
    await bar.tap({position:{x:20,y:12}}); await opened();
    await page.evaluate(()=>window.phoneMessage({type:'back',id:1,expires:Date.now()+700})); await closed();
    assert.equal(await page.evaluate(()=>window.replies[1]),true);
    if (kind === 'panel') { await page.locator('#words').tap(); await opened(); await page.locator('#close-devices').tap(); await closed(); }
    // Over the full player, which is still there afterwards.
    await page.locator('#art').tap(); await playerSettled(page);
    const pill = await bar.evaluate(el=>{
      const box = node=>node.getBoundingClientRect(), own = box(el), icon = box(el.querySelector('svg')), words = box(el.querySelector('#words'));
      return [own.height,icon.left-own.left,words.left-icon.right,own.right-words.right,Math.abs(own.left+own.right-innerWidth) <= 2,getComputedStyle(el.querySelector('#words')).textDecorationLine]
        .map(value=>typeof value === 'number' ? Math.round(value) : value);
    });
    assert.deepEqual(pill,[32,14,8,14,true,'none'],'the pill in the full player');
    if (process.env.SCREENSHOTS) await page.screenshot({path:process.env.SCREENSHOTS+'/pill.png'});
    await page.locator('#words').tap(); await opened();
    await list.locator('.device').nth(1).tap();
    assert.equal(await page.evaluate(()=>window.chosen),'Device 1');
    if (process.env.SCREENSHOTS) await page.screenshot({path:process.env.SCREENSHOTS+'/devices-player-'+kind+'.png'});
    await page.evaluate(()=>window.phoneMessage({type:'back',id:2,expires:Date.now()+700})); await closed(true);
    assert.equal(await page.locator('[data-onlyfy-now-playing]').isVisible(),true);
    assert.equal(await page.locator('[data-onlyfy-devices],[data-onlyfy-devices-path]').count(),0);
    await page.close();
  }
  console.log('PASS: "Playing on ..." opens the list of devices, also from the full player; Back and a tap beside it close it.');
}
async function test(browser) {
  const page = await browser.newPage({hasTouch:true, isMobile:true,viewport:{width:390,height:844}});
  page.setDefaultTimeout(2500);
  await page.route('https://open.spotify.com/', route => route.fulfill({contentType:'text/html; charset=utf-8',body:fixture}));
  await page.goto('https://open.spotify.com/');
  await page.addStyleTag({path:dir+'dark.css'});
  assert.equal(await page.locator('html').evaluate(el=>getComputedStyle(el).backgroundColor),'rgb(15, 15, 15)');
  // Menus are measured here where they end up; testMenuAnimation covers their movement.
  await page.evaluate(()=>{
    const animate = Element.prototype.animate;
    Element.prototype.animate = function(...args) {
      const motion = animate.apply(this,args);
      if (args[1]?.duration === 220) motion.finish();
      return motion;
    };
  });
  await page.evaluate(()=>{
    window.prompt=(message,mode)=>{
      if(message==="__ONLYFY_SETTINGS__") {window.openedOnlyFySettings=mode; return window.nextOnlyFyMode||mode;}
      window.mode=mode;
    };
    window.browser={storage:{local:{get:async()=>window.setting===undefined?{}:{onlyfyMobileLayout:window.setting},set:async obj=>{await new Promise(r=>setTimeout(r,25));window.setting=obj.onlyfyMobileLayout}}}};
    window.browser.runtime={connectNative:name=>{
      if(name!=="onlyfy_phone") throw new Error("Unexpected native port");
      return {
        onMessage:{addListener:listener=>window.receivePhoneMessage=listener},
        onDisconnect:{addListener:listener=>window.disconnectPhonePort=listener},
        postMessage:state=>{
          if ("pong" in state) {window.phonePong=state.pong; return;}
          if(state.playbackStalled){window.phonePlaybackStalled=true;return;}
          window.reportedPhoneMenu=state.menuOpen;
          window.reportedPageReady=state.pageReady;
        }
      };
    }};
  });
  await page.addScriptTag({path:dir+'accent.js'});
  await page.addScriptTag({path:dir+'spotify-labels.js'});
  await page.addScriptTag({path:dir+'mobile-layout.js'});
  await page.waitForFunction(()=>window.mode==="mobile"&&document.getElementById("onlyfy-library"));
  await page.evaluate(()=>document.body.insertAdjacentHTML('beforeend',
    '<div class="spotify" aria-live="polite"><div role="status" id="smart-added"><span>Added Smart Shuffle recommendations to Queue.</span></div>' +
    '<div role="status" id="smart-removed">Removed Smart Shuffle recommendations.</div>' +
    '<div role="status" id="normal-toast">Added to playlist.</div></div>'));
  await page.locator('#smart-added').waitFor({state:'hidden'});
  await page.locator('#smart-removed').waitFor({state:'hidden'});
  assert.ok(await page.locator('#normal-toast').isVisible());
  await page.locator('#normal-toast').evaluate(el=>el.parentElement.remove());
  assert.equal(await page.evaluate(()=>window.reportedPageReady),false);
  await page.evaluate(()=>{
    document.querySelector('main').insertAdjacentHTML('beforeend',
      '<h2 id="ready-heading">Home</h2><div id="footer-slot" style="min-height:180px;padding:24px"><footer id="corporate-footer"><a href="https://newsroom.spotify.com/">Company</a></footer></div>');
  });
  await page.waitForTimeout(600);
  assert.equal(await page.evaluate(()=>window.reportedPageReady),false);
  await page.evaluate(()=>document.querySelector('#ready-heading').insertAdjacentHTML('afterend',
    '<a id="startup-track" href="/track/fixture" aria-busy="true">Ready song</a>'));
  await page.waitForTimeout(600);
  assert.equal(await page.evaluate(()=>window.reportedPageReady),false);
  await page.locator('#startup-track').evaluate(el=>el.removeAttribute('aria-busy'));
  await page.waitForFunction(()=>window.reportedPageReady);
  await page.evaluate(() => {
    window.oldPhoneListener = window.receivePhoneMessage;
    window.disconnectPhonePort();
  });
  await page.waitForFunction(()=>window.receivePhoneMessage!==window.oldPhoneListener);
  await page.evaluate(()=>window.receivePhoneMessage({type:"probe",id:9,refresh:true}));
  await page.waitForFunction(()=>window.phonePong===9 && window.reportedPageReady);
  await page.evaluate(()=>{
    const nativeTimeout=window.setTimeout;
    window.setTimeout=(callback,delay,...args)=>nativeTimeout(callback,delay===10000?60:delay,...args);
    window.restorePlaybackTimer=()=>{window.setTimeout=nativeTimeout;};
  });
  await page.locator('#play').tap();
  await page.waitForFunction(()=>window.phonePlaybackStalled);
  await page.evaluate(()=>window.restorePlaybackTimer());
  assert.equal(await page.locator('#footer-slot').isVisible(),false);
  assert.ok(await page.locator('footer.Root__now-playing-bar').isVisible());
  await page.evaluate(()=>document.querySelectorAll('#ready-heading,#footer-slot,#startup-track').forEach(el=>el.remove()));
  await page.evaluate(()=>{
    document.querySelector('[data-testid="home-page"]').insertAdjacentHTML('beforeend',
      '<section id="home-tail-fixture"><a href="/show/test" style="display:block;height:140px">Last show</a><div style="height:760px"></div></section>');
  });
  await page.waitForFunction(()=>document.querySelector('[data-onlyfy-home-end]'));
  const clipped = page.locator('#home-scroll');
  assert.ok(await clipped.evaluate(el=>el.scrollHeight>=1540 && el.scrollHeight<=1566));
  await page.evaluate(()=>document.querySelector('#home-tail-fixture').insertAdjacentHTML('beforeend',
    '<a href="/show/late" style="display:block;height:80px">Late loading show</a>'));
  await page.waitForFunction(()=>document.querySelector('#home-scroll').scrollHeight>=2380);
  await page.evaluate(()=>document.querySelector('#home-tail-fixture').remove());
  await page.evaluate(()=>{
    window.dispatchEvent(new Event("onlyfy:car-library-open"));
    document.querySelector('meta[name=viewport]').content="width=1000, initial-scale=2";
  });
  assert.ok(await page.evaluate(()=>document.documentElement.classList.contains("onlyfy-library-open")));
  const phoneLayout=await page.evaluate(()=>{
    window.onlyfyRestorePhoneLayout(true);
    return [document.querySelector('meta[name=viewport]').content,document.documentElement.classList.contains("onlyfy-library-open")];
  });
  assert.deepEqual(phoneLayout,["width=device-width, initial-scale=1, maximum-scale=1, user-scalable=no",false]);
  await page.evaluate(()=>{
    document.querySelector('#bell').addEventListener('click',()=>{
      document.body.insertAdjacentHTML('beforeend','<div class="spotify" role="tooltip">Notifications</div>');
    },{once:true});
    document.querySelector('#main-view').addEventListener('dblclick',()=>document.body.requestFullscreen());
    window.libraryToggles=0;
    const library=document.querySelector('#library-body');
    const toggle=library.querySelector('[data-testid="collapse-library-button"]');
    window.setCompact=compact=>{
      library.classList.toggle('compact',compact);
      toggle.setAttribute('aria-label',compact?'Expand Your Library':'Collapse Your Library');
    };
    toggle.addEventListener('click',()=>{window.libraryToggles++;window.setCompact(!library.classList.contains('compact'))});
    const queue=document.querySelector('[data-testid=control-button-queue]');
    const nativeRail=document.querySelector('#native-rail');
    const nativeContents=nativeRail.innerHTML;
    nativeRail.replaceChildren();
    window.queueMeasurements=[];
    queue.addEventListener('click',()=>{
      const open=queue.getAttribute('aria-pressed')!=='true';
      queue.setAttribute('aria-pressed',String(open));
      nativeRail.hidden=!open;
      if (!open) { nativeRail.replaceChildren(); return; }
      // Reproduce a list that refuses to mount if its desktop grid rail
      // is hidden or zero-width at the moment Spotify handles the click.
      const size=nativeRail.getBoundingClientRect();
      window.queueMeasurements.push([innerWidth,size.width,size.height]);
      if(size.width<100 || size.height<80) return;
      setTimeout(()=>{
        if(queue.getAttribute('aria-pressed')!=='true') return;
        if (innerWidth===320) {
          nativeRail.innerHTML=nativeContents;
          return;
        }
        const label = queue.getAttribute('aria-label');
        nativeRail.innerHTML = '<div class="IZcjIS3GveeQ1JB2E7EF" style="width:24px;height:100%;position:relative;container:panel-slot/size"><div class="kZoNS_e7FIElxakwzOff" style="position:absolute;inset:0;overflow:clip"><div class="nl5bXOJ0vdWM2WEZY_ep" style="height:100%;opacity:0;transform:translateY(200px)"><aside id="Desktop_PanelContainer_Id" aria-label="'+label+'">'+nativeContents.replace('<h2>Queue</h2>','<header style="position:absolute;top:0;background:#121212" class="Zd85PTpVPKbaRgAxiDDr">'+label+'</header>')+'</aside></div></div></div>';
      },180);
    });
    const lyrics=document.querySelector('[data-testid=lyrics-button]');
    lyrics.addEventListener('click',()=>{
      const open=lyrics.getAttribute('aria-pressed')!=='true';
      lyrics.setAttribute('aria-pressed',String(open));
      const current = document.querySelector('#lyrics-cinema') || document.querySelector('#routed-lyrics');
      const shell = document.querySelector('#shell');
      shell.classList.toggle('cinema',open);
      const existing = document.querySelector('#late-cinema');
      if (open) {
        current.hidden = false;
        if (existing) existing.hidden = false;
      }
      if (!open) {
        shell.classList.add('lingering');
        setTimeout(()=>{
          shell.classList.remove('lingering');
          if (lyrics.getAttribute('aria-pressed')==='true') return;
          current.hidden = true;
          if (existing) existing.hidden = true;
        },600);
        document.querySelector('#shell').classList.remove('late');
        document.querySelector('[data-npb-layer]').classList.remove('dimmed');
      } else if (innerWidth === 430 && !existing) {
        setTimeout(()=>{
          if (current.hidden) return;
          const host = document.createElement('div');
          host.id = 'late-cinema';
          const viewport = document.createElement('div');
          viewport.style.cssText = 'position:fixed;inset:0;transform:scale(1.05);contain:paint';
          // Replace the previous container the way the production cinema view does.
          const loaded = current.cloneNode(true);
          current.remove();
          viewport.append(loaded);
          host.append(viewport);
          document.querySelector('#shell').append(host);
          document.querySelector('#shell').classList.add('late');
          document.querySelector('[data-npb-layer]').classList.add('dimmed');
        },3100);
      }
    });
  });
  assert.equal(await page.locator('#onlyfy-navigation,#onlyfy-player-actions').count(),0);
  assert.equal(await page.locator('[data-testid=friend-activity-button]').isVisible(),false);
  assert.equal(await page.locator('[data-testid=connect-device-button]').isVisible(),false);
  const libraryControl = page.locator('#onlyfy-library');
  await libraryControl.waitFor();
  const connectBar = page.locator('[data-testid=connect-bar]');
  assert.equal(await connectBar.isVisible(),false);
  await connectBar.evaluate(el=>{el.firstChild.data='Playing on Living Room'});
  await connectBar.waitFor();
  await page.locator('[data-testid=connect-device-button]').evaluate(el=>el.addEventListener('click',()=>{document.body.dataset.devicePickerOpened='yes';}));
  await connectBar.tap();
  assert.equal(await page.locator('body').getAttribute('data-device-picker-opened'),'yes');
  await connectBar.evaluate(el=>{el.firstChild.data=' '});
  await connectBar.waitFor({state:'hidden'});
  const nativeConnect = page.locator('.EgAo7_ZXuNWqXBv5I4ag');
  await connectBar.evaluate(el=>el.insertAdjacentHTML('afterend','<div class="EgAo7_ZXuNWqXBv5I4ag Pf4VQZyvjNQ0m3VwO1Qw" style="height:24px">Jam</div>'));
  assert.equal(await nativeConnect.isVisible(),false);
  await nativeConnect.evaluate(el=>el.innerHTML='<button class="Di786CSUVvZf8FY_rEXk">Playing on Living Room</button>');
  await nativeConnect.waitFor();
  await nativeConnect.evaluate(el=>el.remove());
  await page.locator('#bell').tap();
  assert.equal(await page.locator('[role=tooltip]').isVisible(),false);
  assert.equal(await page.locator('#bell').getAttribute('title'),null);
  assert.equal(await page.locator('#bell').getAttribute('aria-label'),'Notifications');
  assert.equal(await page.locator('[data-testid=fullscreen-mode-button]').isVisible(),false);
  await page.locator('#main-view').dblclick();
  await page.waitForTimeout(150);
  assert.equal(await page.evaluate(()=>!!document.fullscreenElement), false);
  await page.evaluate(()=>getSelection()?.removeAllRanges());
  for (const [width,height] of [[320,568],[360,740],[390,844],[430,932],[844,390]]) {
    await page.setViewportSize({width,height});
    await page.waitForFunction(w=>innerWidth===w,width);
    for(const selector of ['#main-view','#onlyfy-library','#track','#bell','[data-testid=user-widget-link]','#general button','#controls input','#utils button:visible']) {
      const boxes=await page.locator(selector).evaluateAll(els=>els.map(el=> {
        const {x,y,width,height}=el.getBoundingClientRect();
        return [x,y,width,height,el.contains(document.elementFromPoint(x+width/2,y+height/2))];
      }));
      assert.ok(boxes.length);
      for(const [x,y,w,h,hit] of boxes) {
        assert.ok(x>=-1 && y>=-1 && x+w<=width+1 && y+h<=height+1 && hit, selector+': '+[width,x,y,w,h,hit]);
        if(selector.includes('button')) assert.ok(w>=44 && h>=44);
      }
    }
    assert.equal(await page.locator("#onlyfy-share-track").count(),0);
    assert.ok(await page.locator('#play').evaluate((el,portrait)=>{
      const {x,width}=el.getBoundingClientRect();
      const row=el.closest('[data-testid="general-controls"]').getBoundingClientRect();
      const [previous,next]=['skip-back','skip-forward'].map(id=>{
        const rect=document.querySelector('[data-testid="control-button-'+id+'"]').getBoundingClientRect();
        return rect.x+rect.width/2;
      });
      const face=el.querySelector('#play-face').getBoundingClientRect();
      return Math.abs(face.x+face.width/2-(previous+next)/2)<1 &&
        Math.abs((x+width/2)-(previous+next)/2)<1 && Math.abs(x+width/2-(portrait?innerWidth/2:row.x+row.width/2))<3;
    },height>width));
    // Home has a single vertical scroll owner. Navigation and play controls
    // must not move when the page itself scrolls.
    const mainScroll=page.locator('#home-scroll');
    await page.waitForFunction(()=>document.querySelector('#home-scroll').hasAttribute('data-onlyfy-scroll-owner'));
    assert.ok(await mainScroll.evaluate(el=>Math.abs(el.scrollHeight-1400)<=2));
    const scrollInfo=await mainScroll.evaluate(el=>{
      el.scrollTop=180;
      return [el.scrollTop,getComputedStyle(el).overflowY,getComputedStyle(el).scrollbarWidth,
        getComputedStyle(document.querySelector('main')).overflowY,
        getComputedStyle(document.querySelector('#main-view')).overflowY];
    });
    assert.deepEqual(scrollInfo,[180,'auto','thin','visible','hidden']);
    if(process.env.SHOTS && width===390) { await mainScroll.evaluate(el=>el.scrollTop=0); await page.screenshot({path:'phone-screens/home390.jpg',quality:80}); }
    assert.equal(await libraryControl.getAttribute('aria-label'),'Library');
    assert.equal(await libraryControl.locator('svg path').getAttribute('d'),await page.locator('#library-icon path').getAttribute('d'));
    const libraryBox = await libraryControl.boundingBox();
    const libraryColor = await libraryControl.evaluate(el=>getComputedStyle(el).backgroundColor);
    const home = page.locator('[data-testid=home-button]');
    const searchIcon = page.locator('[data-testid=search-icon]');
    const homeBox = await home.boundingBox();
    const searchBox = await searchIcon.boundingBox();
    assert.equal(libraryBox.width,homeBox.width);
    assert.equal(libraryBox.height,homeBox.height);
    const homeGap = libraryBox.x - homeBox.x - homeBox.width;
    const searchGap = searchBox.x - libraryBox.x - libraryBox.width;
    assert.ok(homeGap > 0 && Math.abs(homeGap - searchGap) < 1,'Navigation gaps should be equal and nonzero');
    assert.equal(await libraryControl.evaluate(el=>getComputedStyle(el).borderRadius),'50%');
    assert.equal(libraryColor,await home.evaluate(el=>getComputedStyle(el).backgroundColor));
    const navBefore=await page.locator('#global-nav-bar').boundingBox();
    const playerBefore=await page.locator('footer').boundingBox();
    if (width === 390) await page.evaluate(()=>{
      const routed = document.querySelector('[data-testid=lyrics-page]');
      routed.id = 'routed-lyrics';
      routed.hidden = true;
      routed.removeAttribute('data-testid');
      routed.style.setProperty('--lyrics-color-background','#174d58');
      routed.style.background = '#174d58';
      document.querySelector('main').style.transform = 'translateZ(0)';
      document.querySelector('main').appendChild(routed);
      document.querySelector('#lyrics-cinema').remove();
    });
    const lyricsButton = page.locator('[data-testid=lyrics-button]');
    const queueButton = page.locator('[data-testid=control-button-queue]');
    await queueButton.evaluate((el,w)=>el.setAttribute('aria-label',w===360?'Warteschlange':'Queue'),width);
    for (const [kind, button] of [['lyrics',lyricsButton],['queue',queueButton]]) {
      await button.tap();
      const panel = page.locator(`[data-onlyfy-player-pane="${kind}"]`);
      await panel.waitFor();
      if (kind === 'lyrics' && width === 430) {
        await page.locator('#late-cinema [data-onlyfy-player-pane="lyrics"]').waitFor({timeout:6000});
        assert.ok(await lyricsButton.isVisible());
      }
      if (kind === 'queue') {
        const panelId = width===320?'native-rail':'Desktop_PanelContainer_Id';
        assert.equal(await panel.getAttribute('id'),panelId);
        assert.ok(await page.evaluate(()=>window.queueMeasurements.every(([w,r,h])=>r>=w-1&&h>80)), 'Native rail must be measurable before list mount');
        const header=panel.locator('[data-onlyfy-queue-header]');
        await header.waitFor();
        assert.equal(await header.evaluate(el=>getComputedStyle(el).position),'relative');
        const firstTrack = panel.locator('li').first();
        assert.ok((await firstTrack.textContent()).includes('Track 1'));
        try {
          await firstTrack.waitFor({state:'visible', timeout:4000});
          await page.waitForFunction(w=>{
            const pane=document.querySelector('[data-onlyfy-player-pane="queue"]');
            return pane && pane.clientWidth===w && pane.firstElementChild?.clientWidth===w;
          },width,{timeout:4000});
          await firstTrack.scrollIntoViewIfNeeded();
          const dots=firstTrack.locator('[data-onlyfy-song-menu]');
          await dots.waitFor();
          assert.ok(await dots.evaluate(el=>{let b=el.getBoundingClientRect();return b.width>=44&&b.height>=44&&el.contains(document.elementFromPoint(b.x+b.width/2,b.y+b.height/2));}));
          await dots.evaluate(el=>el.addEventListener("click",()=>window.queueNativeOpened=true,{once:true}));
          await dots.tap(); assert.equal(await page.evaluate(()=>window.queueNativeOpened),true);
          const fallback=panel.locator('li').nth(1).locator('[data-onlyfy-song-fallback]');
          await fallback.waitFor();
          await fallback.evaluate(el=>el.closest('li').addEventListener('contextmenu',e=>{e.preventDefault();window.queueContextOpened=true;},{once:true}));
          await fallback.tap();
          await page.waitForFunction(()=>window.queueContextOpened===true);
          await page.evaluate(()=>window.queueContextOpened=false);
          // Overlay styling changes the native grid position. Repeated
          // observer scans must retain the real rail, not the empty portal.
          for (let scan=0;scan<3;scan++) {
            await page.evaluate(()=>document.querySelector('#expanded-panel-portal').classList.toggle('scan-probe'));
            await page.waitForTimeout(100);
            assert.equal(await panel.getAttribute('id'),panelId);
            assert.ok(await firstTrack.isVisible(),'Queue rows disappeared after observer scan');
          }
        } catch (error) {
          console.error('Queue visibility diagnostics', width, await firstTrack.evaluate(el=>{
            const nodes=[];
            for(let n=el;n;n=n.parentElement) {
              const s=getComputedStyle(n), r=n.getBoundingClientRect();
              nodes.push({tag:n.tagName,id:n.id,display:s.display,visibility:s.visibility,contentVisibility:s.contentVisibility,rect:[r.x,r.y,r.width,r.height],scroll:n.scrollTop,hidden:n.hidden});
            }
            return nodes;
          }));
          throw error;
        }
        assert.equal(await panel.locator(':scope > div').evaluate(el=>el.clientWidth),width);
        if (width!==320) assert.equal(await page.locator('.nl5bXOJ0vdWM2WEZY_ep').evaluate(el=>getComputedStyle(el).opacity),'1');
        assert.ok(await firstTrack.isVisible(), 'Queue song row must be visible');
        assert.ok(await firstTrack.evaluate(el=>{
          const r=el.getBoundingClientRect();
          return r.width>0 && r.height>0 && el.contains(document.elementFromPoint(r.x+r.width/2,r.y+r.height/2));
        }), 'Queue song row must not be hidden behind another panel');
      }
      const box = await panel.boundingBox();
      assert.ok(box.y>=navBefore.y+navBefore.height-1 && box.y+box.height<=playerBefore.y+1 && box.height>80,JSON.stringify(box));
      assert.deepEqual(await page.locator('#global-nav-bar').boundingBox(),navBefore);
      assert.deepEqual(await page.locator('footer').boundingBox(),playerBefore);
      assert.equal(await page.evaluate(()=>!!document.fullscreenElement), false);
      if (width===390) {
        await page.evaluate(()=>window.receivePhoneMessage({type:'playback-started'}));
        assert.equal(await page.locator('[data-onlyfy-now-playing]').count(),0);
        await page.getByRole('button',{name:'Open Now Playing'}).tap();
        const expanded=page.locator('[data-onlyfy-now-playing]');
        await playerSettled(page);
        assert.ok(await expanded.evaluate(el=>{
          const art=el.querySelector('[data-onlyfy-now-playing-art]').getBoundingClientRect();
          const controls=el.querySelector('[data-testid="player-controls"]').getBoundingClientRect();
          return getComputedStyle(el).display==='grid' && art.width>innerWidth*.7 &&
            art.bottom<=controls.top && controls.bottom<=innerHeight;
        }));
        if (kind === 'lyrics') assert.equal(await button.getAttribute('aria-pressed'),'false');
        await page.waitForFunction(()=>window.reportedPhoneMenu===true);
        await page.evaluate(()=>window.receivePhoneMessage({type:'back'}));
        await expanded.waitFor({state:'detached'});
        // The song page was opened from this pane, so Back shows it again.
        await panel.waitFor();
      }
      if(process.env.SHOTS) await page.screenshot({path:'phone-screens/'+kind+width+'.jpg',quality:80});
      assert.ok(await panel.evaluate(el=>{el.scrollTop=180;return el.scrollTop>0}));
      if (kind === 'lyrics') {
        await libraryControl.tap();
        await page.locator('#library-title').waitFor();
        await page.waitForFunction(()=>getComputedStyle(document.querySelector('[data-onlyfy-player-pane]')).contentVisibility==='hidden');
        await libraryControl.tap();
        await page.waitForFunction(()=>getComputedStyle(document.querySelector('[data-onlyfy-player-pane]')).contentVisibility==='visible');
        // Desktop can leave Lyrics open behind Queue. Keep each native pane
        // reachable and present only the selected one in the phone viewport.
        await queueButton.tap();
        const queue = page.locator('[data-onlyfy-player-pane="queue"]');
        await queue.waitFor();
        await panel.waitFor({state:'detached'});
        assert.ok(await lyricsButton.isVisible());
        await queueButton.tap();
        await panel.waitFor();
      }
      await button.tap();
      await panel.waitFor({state:'detached'});
      assert.equal(await page.locator('#main-view').isVisible(),true);
      if (kind === 'lyrics') {
        const shell = page.locator('#shell');
        assert.deepEqual(await shell.evaluate(el=>[el.classList.contains('lingering'),getComputedStyle(el).backgroundColor]),[true,'rgb(18, 18, 18)']);
        assert.equal(await page.locator('.h1AjDPMDbQn9UTUl6owY').evaluate(el=>getComputedStyle(el).backgroundImage),'none');
      }
    }

    await page.evaluate(()=>{
      window.setCompact(true);
      // A shared test ID with a localized accessible name, without aria-expanded.
      if(innerWidth===360) document.querySelector('[data-testid=collapse-library-button]').setAttribute('aria-label','Biblioteca');
    });
    const clicks=await page.evaluate(()=>window.libraryToggles);
    await page.locator('#onlyfy-library').tap();
    await page.locator('#library-title').waitFor();
    assert.equal(await page.getByRole('button',{name:'Expand library sidebar',includeHidden:true}).isVisible(),false);
    await page.locator('#native-resize-library').waitFor({state:'hidden'});
    assert.ok(await page.getByRole('button',{name:'Create'}).isVisible());
    assert.equal(await page.evaluate(()=>window.libraryToggles),clicks+1);
    assert.equal(await libraryControl.getAttribute('aria-label'),'Library');
    assert.equal(await libraryControl.getAttribute('aria-expanded'),'true');
    assert.deepEqual(await libraryControl.boundingBox(),libraryBox);
    assert.equal(await libraryControl.evaluate(el=>getComputedStyle(el).backgroundColor),libraryColor);
    assert.ok(await page.locator('[role=tablist]').isVisible());
    assert.ok(await page.locator('[data-encore-id=text]').first().isVisible());
    assert.equal(await page.locator('#main-view').isVisible(),false);
    const library=page.locator('#Desktop_LeftSidebar_Id');
    const info=await library.evaluate(el=>{
      const rect=el.getBoundingClientRect();
      const scroller=el.querySelector('.list-scroll');
      scroller.scrollTop=120;
      return [rect.width,rect.y,rect.bottom,el.scrollWidth,scroller.scrollWidth,scroller.scrollTop];
    });
    assert.equal(info[0],width);
    assert.ok(info[1]>0 && info[2]<height && info[3]<=width && info[4]<=width && info[5]>0,JSON.stringify(info));
    await page.locator('[data-testid=user-widget-link]').tap();
    assert.ok(await library.isVisible());
    await library.locator('.list-scroll').evaluate(el=>el.scrollTop=0);
    if(process.env.SHOTS) await page.screenshot({path:'phone-screens/library-signedin'+width+'.jpg',quality:80});
    await libraryControl.tap();
    assert.equal(await page.locator('#main-view').isVisible(),true);
    if(process.env.SHOTS) await page.screenshot({path:'phone-screens/controls'+width+'.jpg',quality:80});
  }
  await page.setViewportSize({width:320,height:680});
  await page.locator('[data-testid=control-button-queue]').tap();
  await page.locator('[data-onlyfy-player-pane=queue]').waitFor();
  await page.evaluate(()=>{
    const home = document.querySelector('[data-testid=home-button]');
    home.parentElement.insertAdjacentHTML('beforeend',`<form role="search">
      <input data-testid="search-input" placeholder="Search" value="" aria-expanded="true">
      <button type="button" data-testid="clear-button" aria-label="Clear search"></button>
      <div id="search-dropdown" role="listbox" style="position:absolute;left:100px;width:175px">
        <section data-testid="recent-searches">Recent searches</section>
        <div role="row"><button type="button" aria-label="Play Suggested song">Play</button>
          <div role="gridcell" style="display:none"><button type="button" data-testid="more-button" aria-label="More options for Suggested song">More</button></div>
        </div>
      </div>
    </form>`);
    const form = home.parentElement.querySelector("form");
    const input = form.querySelector("input");
    const dropdown = form.querySelector("#search-dropdown");
    input.addEventListener("keydown",event=>{
      if(event.key!=="Escape") return;
      dropdown.hidden=true;
      input.setAttribute("aria-expanded","false");
    });
    form.querySelector('[data-testid=clear-button]').addEventListener('click',()=>{
      input.value='';
      dropdown.hidden=false;
      input.setAttribute("aria-expanded","true");
    });
    dropdown.querySelector('[aria-label^=Play]').addEventListener('click',()=>{window.suggestionPlayed=true});
    home.addEventListener('click',()=>{
      if (!window.searchPlayback) throw new Error('Search closed before playback was handled');
      history.pushState({}, '', '/');
      form.remove();
    });
    window.searchQueue = [];
    window.openTrackMenu = track => {
      document.body.insertAdjacentHTML('beforeend','<div class="spotify" role="menu"><button role="menuitem">Add to queue</button><button role="menuitem">Add to playlist</button></div>');
      const menu = document.querySelector('[role=menu]');
      menu.firstElementChild.addEventListener('click',()=>{window.searchQueue.push(track);menu.remove()});
    };
    dropdown.querySelector('[data-testid=more-button]').addEventListener('click',()=>window.openTrackMenu('Suggested song'));
  });
  // Native queue context navigation should dismiss the queue, while Add to queue stays open.
  await page.evaluate(()=>{
    document.body.insertAdjacentHTML('beforeend','<div role="menu" id="queue-nav-menu"><button role="menuitem">Add to queue</button><button role="menuitem">Go to artist</button></div>');
    document.querySelector('#queue-nav-menu button').onclick=()=>{document.querySelector('#queue-nav-menu').remove()};
  });
  await page.getByRole('menuitem',{name:'Add to queue'}).tap();
  assert.equal(await page.locator('[data-onlyfy-player-pane=queue]').isVisible(),true);
  await page.evaluate(()=>{
    document.body.insertAdjacentHTML('beforeend','<div role="menu" id="queue-nav-menu"><button role="menuitem">Go to artist</button></div>');
    document.querySelector('#queue-nav-menu button').onclick=()=>{
      history.pushState({},'', '/artist/example');
      document.querySelector('#queue-nav-menu').remove();
    };
  });
  await page.getByRole('menuitem',{name:'Go to artist'}).tap();
  await page.locator('[data-onlyfy-player-pane=queue]').waitFor({state:'hidden'});
  assert.match(page.url(), /artist\/example$/);
  await page.locator('[data-testid=control-button-queue]').tap();
  await page.locator('[data-onlyfy-player-pane=queue]').waitFor();
  const search = page.locator('[data-testid=search-input]');
  await search.tap();
  await page.locator('[data-onlyfy-player-pane=queue]').waitFor({state:'hidden'});
  const suggestions = page.locator('#search-dropdown');
  await suggestions.waitFor({state:'hidden'});
  await search.fill('   ');
  await suggestions.waitFor({state:'hidden'});
  await search.fill('test');
  await suggestions.waitFor({state:'visible'});
  assert.equal(await suggestions.locator('[data-testid=recent-searches]').isVisible(),false);
  await search.fill('');
  await suggestions.waitFor({state:'hidden'});
  await search.fill('test');
  await suggestions.waitFor({state:'visible'});
  const suggestionMore = suggestions.locator('[data-testid=more-button]');
  await suggestionMore.tap();
  assert.ok((await suggestionMore.boundingBox()).width>=44);
  const dropdown = await suggestions.boundingBox();
  assert.ok(dropdown.x>=7 && dropdown.x+dropdown.width<=313 && dropdown.width>=302);
  await page.getByRole('menuitem',{name:'Add to queue'}).tap();
  assert.equal(await search.inputValue(),'test');
  await suggestions.getByRole('button',{name:'Play Suggested song'}).tap();
  await suggestions.waitFor({state:'hidden'});
  assert.equal(await search.inputValue(),'');
  assert.equal(await page.evaluate(()=>window.suggestionPlayed),true);

  await page.evaluate(()=>{
    history.pushState({}, '', '/search/test');
    document.querySelector('[data-testid=search-input]').value='test';
    document.querySelector('main').innerHTML = `<div role="row" style="display:flex;align-items:center">
      <span>Result song</span><div data-testid="context-menu-button" style="display:none">
        <button data-testid="more-button" aria-label="More options for Result song" style="opacity:0">More</button>
      </div><button data-testid="play-button">Play track</button></div>`;
    document.querySelector('[data-testid=context-menu-button] button').addEventListener('click',()=>window.openTrackMenu('Result song'));
    document.querySelector('[data-testid=play-button]').addEventListener('click',()=>{window.searchPlayback=true});
  });
  await page.getByRole('button',{name:'More options for Result song'}).tap();
  await page.getByRole('menuitem',{name:'Add to queue'}).tap();
  assert.deepEqual(await page.evaluate(()=>window.searchQueue),['Suggested song','Result song']);
  assert.match(page.url(),/\/search\/test$/);
  const searchQueueButton=page.locator('[data-testid=control-button-queue]');
  await searchQueueButton.tap();
  await page.locator('[data-onlyfy-player-pane=queue]').waitFor();
  await searchQueueButton.tap();
  await page.locator('[data-onlyfy-player-pane=queue]').waitFor({state:'hidden'});
  await page.locator('[data-testid=play-button]').tap();
  assert.equal(await page.evaluate(()=>window.searchPlayback),true);
  assert.match(page.url(),/\/search\/test$/);
  await page.getByTestId("home-button").click();
  await page.waitForURL('https://open.spotify.com/');
  const assertDockInViewport=async()=>{
    const bounds=await page.locator('#global-nav-bar').evaluate(el=>({left:el.getBoundingClientRect().left,right:el.getBoundingClientRect().right,width:innerWidth,scrollX:window.scrollX}));
    assert.ok(bounds.left>=-1&&bounds.right>=bounds.width-1&&bounds.right<=bounds.width+1&&bounds.scrollX===0,JSON.stringify(bounds));
  };
  // Persistent options on album/playlist song rows, a home song card and a
  // row whose menu is mounted only after pointer hover.
  await page.setViewportSize({width:390,height:844});
  await page.evaluate(()=>{
    document.querySelector('main').innerHTML='<div id="song-menu-fixture"><div data-testid="tracklist-row" id="album-track" style="min-height:54px"><div role="gridcell">1</div><div role="gridcell"><a href="/track/4cOdK2wGLETKBW3PvgPWqT">Album song</a></div><div role="gridcell"><div style="display:none;opacity:0" data-testid="context-menu-button"><button data-testid="more-button" style="opacity:0">⋯</button></div></div></div><div role="listitem" id="playlist-track" style="min-height:54px;display:flex;align-items:center"><a href="/track/7m4dWtTAd7OhgM8eyfhYfS">Playlist song</a></div><div data-encore-id="card" id="song-card" style="height:100px;background:#282828"><a href="/track/4cOdK2wGLETKBW3PvgPWqT">Home song card</a></div></div>';
    window.songActions=[];
    document.querySelector('#album-track button').onclick=()=>window.songActions.push("album");
    document.querySelector('#playlist-track').addEventListener('mouseover',()=>{
      if(document.querySelector('#playlist-track [data-testid=more-button]'))return;
      const button=document.createElement('button');button.dataset.testid='more-button';button.textContent='⋯';button.onclick=()=>window.songActions.push("playlist");document.querySelector('#playlist-track').appendChild(button);
    });
    document.querySelector('#song-card').addEventListener('contextmenu',e=>{e.preventDefault();window.songActions.push("card")});
  });
  const albumDots=page.locator('#album-track [data-onlyfy-song-menu]');
  const playlistDots=page.locator('#playlist-track [data-onlyfy-song-fallback]');
  const cardDots=page.locator('#song-card [data-onlyfy-song-fallback]');
  await albumDots.waitFor(); await playlistDots.waitFor(); await cardDots.waitFor();
  if(process.env.SHOTS) await page.screenshot({path:'phone-screens/song-menus390.jpg',quality:85});
  await albumDots.tap();
  await playlistDots.tap();
  await page.waitForFunction(()=>window.songActions.includes("playlist"));
  await cardDots.tap();
  await page.waitForFunction(()=>window.songActions.includes("card"));
  assert.deepEqual(await page.evaluate(()=>window.songActions),["album","playlist","card"]);
  await page.evaluate(()=>document.querySelector('#song-menu-fixture').remove());
  // Reproduce the phone screenshot: a desktop submenu opens into a
  // 48px strip beside a parent menu inside a clipped, transformed portal.
  for (const width of [320,390,480]) {
    await page.setViewportSize({width,height:780});
    await page.evaluate(()=>{
      document.body.insertAdjacentHTML('beforeend', `<div id="menu-fixture" style="position:fixed;inset:0;transform:translateX(0);overflow:hidden;pointer-events:none">
        <div role="menu" id="track-menu" style="left:160px;top:380px;width:280px;pointer-events:auto">
         <button role="menuitem" id="playlist-entry">Add to playlist</button>
         <button role="menuitem" id="share-entry" aria-haspopup="menu" aria-expanded="false">Share</button>
         <button role="menuitem">Go to artist</button>
        </div></div>`);
      window.nativeMenuActions=[];
      const mount = (entry, name, nested) => {
        entry.setAttribute('aria-expanded','true');
        const host = nested ? entry.parentElement : document.querySelector('#menu-fixture');
        host.insertAdjacentHTML('beforeend', `<div id="child-menu" role="menu" style="position:absolute;left:-42px;top:90px;width:48px;max-width:48px;pointer-events:auto"><button role="menuitem" style="min-width:210px">Copy song link</button><button role="menuitem">Share to friends</button>${name==='playlist'?Array.from({length:20},(_,i)=>'<button role="menuitem">Playlist '+(i+1)+'</button>').join(''):''}</div>`);
        document.querySelector('#child-menu').onkeydown=event=>{
          if(event.key==='ArrowLeft') {
            event.currentTarget.remove();
            entry.setAttribute('aria-expanded','false');
          }
        };
        document.querySelector('#child-menu').querySelectorAll('button').forEach(button=>button.addEventListener('click',()=>{
          window.nativeMenuActions.push(button.textContent);document.querySelector('#child-menu').remove();entry.setAttribute('aria-expanded','false');
        }));
      };
      document.querySelector('#share-entry').onclick=e=>mount(e.currentTarget,'share',true);
      document.querySelector('#playlist-entry').onclick=e=>mount(e.currentTarget,'playlist',false);
    });
    const checkMenu=async selector=>{
      const menu=page.locator(selector);
      await page.waitForFunction(sel=>document.querySelector(sel)?.hasAttribute('data-onlyfy-floating-menu'),selector);
      const geometry=await menu.evaluate(el=>{const r=el.getBoundingClientRect();return {left:r.left,right:r.right,top:r.top,bottom:r.bottom,width:r.width,scrollWidth:el.scrollWidth,clientWidth:el.clientWidth}});
      assert.ok(geometry.width>=Math.min(width-20,280),JSON.stringify(geometry));
      assert.ok(geometry.left>=7&&geometry.right<=width-7&&geometry.top>=7&&geometry.bottom<=781,JSON.stringify(geometry));
      assert.ok(geometry.scrollWidth<=geometry.clientWidth+1,JSON.stringify(geometry));
    };
    await checkMenu('#track-menu');
    await page.locator('#share-entry').tap();
    await checkMenu('#child-menu');
    assert.equal(await page.locator('#track-menu').evaluate(el=>getComputedStyle(el).visibility),'hidden');
    await page.locator('#child-menu [data-onlyfy-menu-back]').tap();
    await page.waitForFunction(()=>getComputedStyle(document.querySelector('#track-menu')).visibility==='visible');
    assert.equal(await page.locator('#child-menu').count(),0);
    await page.locator('#share-entry').tap();
    await checkMenu('#child-menu');
    await assertDockInViewport();
    if(process.env.SHOTS && width===390) await page.screenshot({path:'phone-screens/share390.jpg',quality:80});
    await page.locator('#child-menu').getByRole('menuitem',{name:'Copy song link'}).tap();
    assert.deepEqual(await page.evaluate(()=>window.nativeMenuActions),['Copy song link']);
    await page.locator('#playlist-entry').tap();
    await checkMenu('#child-menu');
    assert.equal(await page.locator('#track-menu').evaluate(el=>getComputedStyle(el).visibility),'hidden');
    const last=page.locator('#child-menu').getByRole('menuitem',{name:'Playlist 20',exact:true});
    await last.scrollIntoViewIfNeeded();
    await last.tap();
    assert.deepEqual(await page.evaluate(()=>window.nativeMenuActions),['Copy song link','Playlist 20']);
    await page.evaluate(()=>document.querySelector('#menu-fixture').remove());
  }
  await page.setViewportSize({width:320,height:620});
  const nowPlayingDots=page.getByRole('button',{name:'More options for current song'});
  assert.equal(await nowPlayingDots.count(),0);
  const compactPlaySize=await page.locator('#play').boundingBox();
  const cover=page.getByRole('button',{name:'Open Now Playing'});
  const expanded=page.locator('[data-onlyfy-now-playing]');
  const fullCover=expanded.locator('[data-onlyfy-now-playing-art]');
  await page.evaluate(()=>{
    window.expandedPlayClicks=0;
    window.playerLinkClicks=[];
    window.originalPlay=document.querySelector('#play');
    window.originalPlay.addEventListener('click',()=>window.expandedPlayClicks++);
    for (const selector of ['[data-testid="context-item-link"]','#native-artist','#native-add-track']) {
      document.querySelector(selector).addEventListener('click',event=>{
        event.preventDefault();
        window.playerLinkClicks.push(selector);
      });
    }
  });
  await page.locator('#native-add-track').tap();
  assert.equal(await expanded.count(),0);
  const nativeTitle=page.locator('#track [data-testid="context-item-link"]');
  await nativeTitle.tap();
  await playerSettled(page);
  const back=expanded.getByRole('button',{name:'Close Now Playing'});
  assert.equal(await back.textContent(),'');
  assert.equal(await back.evaluate(el=>getComputedStyle(el,'::before').borderLeftWidth),'3px');
  const shuffle = expanded.locator('[data-testid="control-button-shuffle"]');
  await shuffle.evaluate(el=>{
    const labels=['Enable shuffle','Enable Smart Shuffle','Disable Smart Shuffle'];
    let mode=0;
    window.shuffleClicks=0;
    el.setAttribute('aria-label',labels[mode]);
    el.onclick=()=>{window.shuffleClicks++;setTimeout(()=>{mode=(mode+1)%3;el.setAttribute('aria-label',labels[mode]);},70)};
  });
  await shuffle.tap();
  await shuffle.tap();
  await page.waitForFunction(()=>document.querySelector('[data-testid="control-button-shuffle"]').getAttribute('aria-label')==='Enable Smart Shuffle');
  assert.equal(await page.evaluate(()=>window.shuffleClicks),1);
  await page.waitForTimeout(305);
  await shuffle.tap();
  await page.waitForFunction(()=>document.querySelector('[data-testid="control-button-shuffle"]').getAttribute('aria-label')==='Disable Smart Shuffle');
  await page.waitForTimeout(305);
  await shuffle.tap();
  await page.waitForFunction(()=>document.querySelector('[data-testid="control-button-shuffle"]').getAttribute('aria-label')==='Enable shuffle');
  const expandedPlaySize=await expanded.locator('#play').boundingBox();
  assert.ok(expandedPlaySize.width>compactPlaySize.width && expandedPlaySize.height>compactPlaySize.height);
  assert.deepEqual(await page.evaluate(()=>window.playerLinkClicks),['#native-add-track']);
  assert.equal(await expanded.getByRole('heading',{name:'Now playing'}).count(),0);
  assert.ok(await nowPlayingDots.evaluate(el=>{
    const header=el.closest('[data-onlyfy-now-playing-header]');
    const bounds=el.getBoundingClientRect();
    return header && bounds.right>=header.getBoundingClientRect().right-8 && bounds.top<innerHeight*.15;
  }));
  await page.evaluate(()=>{
    document.querySelector('[data-testid="now-playing-widget"]').addEventListener('contextmenu', event=>{
      event.preventDefault();
      window.expandedSongMenuOpened=event.target.getAttribute('href');
      document.body.insertAdjacentHTML('beforeend','<div role="menu" id="expanded-song-actions"><button role="menuitem">Go to album</button></div>');
      const menu=document.querySelector('#expanded-song-actions');
      menu.onkeydown=key=>{if(key.key==='Escape') menu.remove()};
    },{once:true});
  });
  await nowPlayingDots.tap();
  await page.waitForFunction(()=>window.expandedSongMenuOpened?.startsWith('/track/'));
  const songActions=page.locator('#expanded-song-actions');
  await page.waitForFunction(()=>document.querySelector('#expanded-song-actions')?.hasAttribute('data-onlyfy-floating-menu'));
  await page.evaluate(()=>window.receivePhoneMessage({type:'back'}));
  await songActions.waitFor({state:'detached'});
  assert.ok(await expanded.isVisible());
  assert.ok(await fullCover.evaluate(el=>el.getBoundingClientRect().width>innerWidth*.7 && el.src===document.querySelector('#art').src));
  const expandedTitle=expanded.locator('[data-onlyfy-now-playing-title]');
  assert.ok(await expandedTitle.evaluate(el=>{
    const art=el.previousElementSibling.getBoundingClientRect();
    const rect=el.getBoundingClientRect();
    return rect.top>art.bottom && Math.abs(rect.left+rect.width/2-innerWidth/2)<2 &&
      parseFloat(getComputedStyle(el).fontSize)>=24;
  }));
  assert.equal(await nativeTitle.isVisible(),false);
  const nativeArtist=page.locator('#native-artist');
  assert.ok(await nativeArtist.evaluate(el=>{
    const artist=el.getBoundingClientRect();
    const add=document.querySelector('#native-add-track').getBoundingClientRect();
    return Math.abs(artist.y+artist.height/2-add.y-add.height/2)<2 &&
      parseFloat(getComputedStyle(el).fontSize)>=17;
  }));
  await expandedTitle.tap();
  await nativeArtist.tap();
  assert.deepEqual(await page.evaluate(()=>window.playerLinkClicks),
    ['#native-add-track','[data-testid="context-item-link"]','#native-artist']);
  assert.ok(await expanded.locator('#play').evaluate(el=>{
    const r=el.getBoundingClientRect();
    const [previous,next]=['skip-back','skip-forward'].map(id=>{
        const rect=document.querySelector('[data-testid="control-button-'+id+'"]').getBoundingClientRect();
        return rect.x+rect.width/2;
      });
      const face=el.querySelector('#play-face').getBoundingClientRect();
      return Math.abs(face.x+face.width/2-(previous+next)/2)<1 &&
        Math.abs((r.x+r.width/2)-(previous+next)/2)<1 && Math.abs(r.x+r.width/2-innerWidth/2)<2;
  }));
  await expanded.locator('#play').tap();
  assert.equal(await page.evaluate(()=>window.expandedPlayClicks),1);
  assert.ok(await expanded.locator('#play').evaluate(el=>el===window.originalPlay));
  await page.evaluate(()=>document.querySelector('#art').src+='#next-cover');
  await page.waitForFunction(()=>document.querySelector('[data-onlyfy-now-playing-art]')?.src.endsWith('#next-cover'));
  await expanded.getByRole('button',{name:'Close Now Playing'}).tap();
  await expanded.waitFor({state:'detached'});
  assert.equal(await cover.getAttribute('aria-expanded'),'false');
  await nativeArtist.tap();
  await expanded.waitFor();
  assert.equal(await page.evaluate(()=>window.playerLinkClicks.length),3);
  await expanded.getByRole('button',{name:'Close Now Playing'}).tap();
  await expanded.waitFor({state:'detached'});
  await cover.press('Enter');
  await expanded.waitFor();
  await page.keyboard.press('Escape');
  await expanded.waitFor({state:'detached'});
  await cover.tap();
  await expanded.waitFor();
  await page.evaluate(()=>{
    const widget=document.querySelector('[data-testid="now-playing-widget"]');
    const plus=document.createElement('button');
    plus.setAttribute('aria-haspopup','menu');
    plus.onclick=()=>{window.openedWrongMenu=true};
    widget.append(plus);
    widget.addEventListener('contextmenu',event=>{
      event.preventDefault();
      window.currentSongContext=event.target.getAttribute('href');
    },{once:true});
  });
  await nowPlayingDots.tap();
  await page.waitForFunction(()=>window.currentSongContext?.startsWith('/track/'));
  assert.equal(await page.evaluate(()=>window.openedWrongMenu),undefined);
  const fallbackOptions=page.getByRole('menu',{name:'Current song options'});
  await fallbackOptions.waitFor();
  await fallbackOptions.getByRole('menuitem',{name:'Add to playlist'}).tap();
  assert.equal(await page.evaluate(()=>window.playerLinkClicks.at(-1)),'#native-add-track');
  await fallbackOptions.waitFor({state:'detached'});
  await page.evaluate(()=>{
    const widget=document.querySelector('[data-testid="now-playing-widget"]');
    widget.querySelector('button[aria-haspopup="menu"]').remove();
    const more=document.createElement('button');
    more.setAttribute('data-testid','more-button');
    more.hidden=true;
    more.onclick=()=>{
      window.openedNativeCurrentSongMenu=true;
      const link=widget.querySelector('a[href^="/track/"]');
      link.replaceWith(link.cloneNode(true));
    };
    widget.append(more);
  });
  await nowPlayingDots.tap();
  assert.equal(await page.evaluate(()=>window.openedNativeCurrentSongMenu),true);
  // A native trigger can accept a click without mounting a menu. The shared
  // fallback must still provide the original artist action.
  await fallbackOptions.waitFor();
  await fallbackOptions.getByRole('menuitem',{name:'Go to Artist name'}).tap();
  assert.equal(await page.evaluate(()=>window.playerLinkClicks.at(-1)),'#native-artist');
  await fallbackOptions.waitFor({state:'detached'});
  await page.evaluate(()=>document.querySelector('[data-testid="now-playing-widget"] [data-testid="more-button"]').remove());
  await page.evaluate(()=>{
    const title=document.querySelector('[data-testid="context-item-info-title"]');
    const track=title.firstElementChild;
    title.textContent=track.textContent;
    title.addEventListener('contextmenu',()=>{window.openedPlainTitleMenu=true},{once:true});
    window.restoreTrackLink=()=>title.replaceChildren(track);
  });
  await nowPlayingDots.tap();
  await page.waitForFunction(()=>window.openedPlainTitleMenu);
  await fallbackOptions.waitFor();
  await page.evaluate(()=>window.receivePhoneMessage({type:'back'}));
  await fallbackOptions.waitFor({state:'detached'});
  await page.evaluate(()=>window.restoreTrackLink());
  await expanded.getByRole('button',{name:'Close Now Playing'}).tap();
  await expanded.waitFor({state:'detached'});
  // The now-playing picker can place its results inside the popup or use
  // a separate positioner. Both must fit between the native search and footer.
  for (const detached of [false,true]) {
    await page.setViewportSize({width:360,height:360});
    await page.evaluate(detached=>{
      document.body.insertAdjacentHTML('beforeend',`<div id="picker-fixture" style="transform:translateX(0)">
        <section id="picker" role="dialog" style="position:absolute;top:400px;left:100px;width:292px">
          <h2>Add to playlist</h2><input placeholder="Find a playlist" aria-controls="picker-list">
          <footer><button id="picker-cancel">Cancel</button><button id="picker-done">Done</button></footer>
        </section></div>`);
      const fixture=document.querySelector('#picker-fixture');
      const list=`<div role="menu" id="picker-list" style="position:absolute;top:-180px;left:-80px;width:340px">
        <button role="menuitem">New playlist</button><button role="menuitemcheckbox" aria-checked="true">Liked Songs</button>
        ${Array.from({length:24},(_,i)=>`<button role="menuitem">Mix ${i+1}</button>`).join('')}
        <button role="menuitemcheckbox" aria-checked="false">My Playlist #2</button></div>`;
      if(detached) fixture.insertAdjacentHTML('beforeend',list);
      else fixture.querySelector('footer').insertAdjacentHTML('beforebegin',list);
      const input=fixture.querySelector('input');
      const target=fixture.querySelector('[aria-checked="false"]');
      input.oninput=()=>{target.hidden=!target.textContent.toLowerCase().includes(input.value.toLowerCase())};
      target.onclick=()=>target.setAttribute('aria-checked','true');
      fixture.querySelector('#picker-done').onclick=()=>{
        window.playlistSaved=target.getAttribute('aria-checked')==='true';
        fixture.remove();
      };
    },detached);
    await page.waitForFunction(()=>{
      const list=document.querySelector('#picker-list')?.getBoundingClientRect();
      const input=document.querySelector('#picker input')?.getBoundingClientRect();
      const footer=document.querySelector('#picker footer')?.getBoundingClientRect();
      return list && input && footer && list.top>=input.bottom-1 && list.bottom<=footer.top+1;
    }).catch(async error=>{
      const bounds=await page.locator('#picker, #picker-list, #picker input, #picker footer').evaluateAll(nodes=>
        nodes.map(el=>[el.tagName,el.id,el.getBoundingClientRect().toJSON()]));
      throw new Error(`Playlist picker bounds (detached=${detached}): ${JSON.stringify(bounds)}`,{cause:error});
    });
    const done=page.getByRole('button',{name:'Done'});
    const footer=await done.boundingBox();
    assert.ok(footer.y>=0 && footer.y+footer.height<=360,
      JSON.stringify(await page.locator('#picker, #picker-list, #picker-done').evaluateAll(nodes=>nodes.map(el=>({
        id:el.id, rect:el.getBoundingClientRect().toJSON(), scrollHeight:el.scrollHeight,
        clientHeight:el.clientHeight, cap:el.style.getPropertyValue('--of-menu-height'),
        limited:el.hasAttribute('data-onlyfy-playlist-limited')
      })))));
    const list=page.locator('#picker-list');
    assert.equal(await list.evaluate(el=>{
      el.scrollTop=el.scrollHeight;
      return el.scrollTop>0 && document.querySelector('#picker').scrollTop===0;
    }),true);
    assert.deepEqual(await done.boundingBox(),footer);
    const filter=page.getByPlaceholder('Find a playlist');
    await filter.fill('other');
    await page.getByRole('menuitemcheckbox',{name:'My Playlist #2'}).waitFor({state:'hidden'});
    await filter.fill('my playlist');
    await page.getByRole('menuitemcheckbox',{name:'My Playlist #2'}).tap();
    await done.tap();
    assert.equal(await page.evaluate(()=>window.playlistSaved),true);
  }
  // Library sort popups can be positioned listboxes with wide desktop rows.
  await page.evaluate(()=>{
    document.body.insertAdjacentHTML('beforeend',`<div id="sort-fixture" style="position:fixed;inset:0;transform:translateX(0);overflow:hidden;pointer-events:none">
      <button style="pointer-events:auto" aria-controls="sort-list" aria-expanded="true">Sort by</button>
      <div role="listbox" id="sort-list" style="position:absolute;left:290px;top:380px;width:420px;pointer-events:auto">
        <button role="option" style="min-width:500px">Recently added</button><button role="option">Alphabetical</button>
      </div></div>`);
    const sort=document.querySelector('#sort-list');
    sort.onclick=event=>{window.sortSelected=event.target.textContent;sort.remove()};
  });
  const sort=page.locator('#sort-list');
  await page.waitForFunction(()=>document.querySelector('#sort-list')?.hasAttribute('data-onlyfy-menu-sheet'));
  assert.ok(await sort.evaluate(el=>el.getBoundingClientRect().right<=innerWidth-7 && el.scrollWidth<=el.clientWidth+1));
  await sort.getByRole('option',{name:'Alphabetical'}).tap();
  assert.equal(await page.evaluate(()=>window.sortSelected),'Alphabetical');
  await page.evaluate(()=>document.querySelector('#sort-fixture').remove());

  // A duplicate warning can open while the song's menu is still mounted.
  for (const action of ["Don't add","Add anyway"]) {
    await page.setViewportSize({width:320,height:480});
    await page.evaluate(fromPicker=>{
      document.body.insertAdjacentHTML('beforeend',fromPicker ?
        '<div role="dialog" id="duplicate-source"><input placeholder="Find a playlist"><button>Add to playlist</button><button>Cancel</button></div>' :
        '<div role="menu" id="duplicate-source"><button role="menuitem">Add to playlist</button></div>');
      document.querySelector('#duplicate-source button').onclick=()=>{
        document.body.insertAdjacentHTML('beforeend',`<div id="duplicate-overlay" role="alertdialog" aria-modal="true"
          style="position:fixed;inset:0;display:grid;place-items:center;background:#0009;z-index:99">
          <section id="duplicate-panel" style="width:520px;min-width:520px;padding:32px;background:white;color:black">
            <header><h2>Already added</h2><p>This is already in your 'My Playlist #2' playlist.</p></header>
            <footer style="display:flex;flex-direction:column;align-items:flex-end;width:460px">
              <button style="min-width:170px"><span>Add anyway</span></button>
              <button style="min-width:170px"><span>Don't add</span></button>
            </footer></section></div>`);
        document.querySelectorAll('#duplicate-panel button').forEach(button=>button.onclick=()=>{
          window.duplicateChoice=button.textContent;
          document.querySelector('#duplicate-overlay').remove();
        });
      };
    }, action==="Add anyway");
    await page.locator('#duplicate-source button').first().tap();
    await page.waitForFunction(()=>document.querySelector('#duplicate-panel')?.getAttribute('data-onlyfy-confirmation')==='duplicate' &&
      document.querySelector('#duplicate-source')?.hasAttribute('data-onlyfy-menu-covered'));
    const panel=page.locator('#duplicate-panel');
    assert.ok(await panel.evaluate(el=>{
      const rect=el.getBoundingClientRect();
      const buttons=[...el.querySelectorAll('button')].map(btn=>btn.getBoundingClientRect());
      return getComputedStyle(el).backgroundColor==='rgb(38, 38, 38)' &&
        rect.left>=8 && rect.right<=innerWidth-8 && rect.bottom<=innerHeight-8 &&
        buttons.every(btn=>btn.height>=44 && btn.right<=rect.right) && Math.abs(buttons[0].y-buttons[1].y)<1;
    }));
    await panel.getByRole('button',{name:action}).tap();
    assert.equal(await page.evaluate(()=>window.duplicateChoice),action);
    await page.locator('#duplicate-source').waitFor();
    await page.evaluate(()=>document.querySelector('#duplicate-source').remove());
  }
  await page.setViewportSize({width:320,height:780});
  await page.evaluate(()=>{
    document.body.insertAdjacentHTML('beforeend','<div id="playlist-modal" role="dialog" aria-modal="true" style="position:fixed;top:80px;left:8px;min-width:500px;width:500px;z-index:99;background:#222;padding:12px"><label for="playlist-name">Name</label><input id="playlist-name" style="min-width:400px"><button id="save-playlist">Save</button></div>');
    document.querySelector('#save-playlist').onclick=()=>{window.savedPlaylist=document.querySelector('#playlist-name').value;document.querySelector('#playlist-modal').remove()};
  });
  const modal=page.locator('#playlist-modal');
  await page.waitForFunction(()=>document.querySelector('#playlist-modal')?.hasAttribute('data-onlyfy-dialog-panel'));
  assert.ok(await modal.evaluate(el=>el.getBoundingClientRect().right<=innerWidth-7 && el.scrollWidth<=el.clientWidth+1));
  await page.locator('#playlist-name').fill('My playlist');
  await page.locator('#save-playlist').tap();
  assert.equal(await page.evaluate(()=>window.savedPlaylist),'My playlist');
  // A desktop confirmation has a full-screen role=dialog backdrop, a
  // separately sized panel, and fixed-width nested content / action footer.
  // Check real hit targets and that both native outcomes are preserved.
  for (const [width,height] of [[320,568],[360,780],[390,844],[480,900],[640,360]]) {
    await page.setViewportSize({width,height});
    await page.evaluate(({anonymous,localized})=>{
      document.body.insertAdjacentHTML('beforeend','<div id="confirm-fixture"><div id="playing-song">Now playing</div><div class="queued-song">Next 1</div><div class="queued-song">Next 2</div><button id="clear-queue">Clear queue</button></div>');
      const open=document.querySelector('#clear-queue');
      open.onclick=()=>{
        document.body.insertAdjacentHTML('beforeend', `<div id="confirm-backdrop" ${anonymous?'':'role="dialog" aria-modal="true"'} style="position:fixed;inset:0;background:#0009;z-index:99;display:flex;align-items:center;justify-content:center;${anonymous?'transform:translateX(0);overflow:hidden':''}">
          <style>#confirm-clear::after{content:'';position:absolute;inset:-10px;border:3px solid #536079;border-radius:40px}#confirm-clear span{background:red;border-radius:40px;padding:15px}</style><section id="confirm-panel" style="width:520px;min-width:520px;background:white;color:black;border-radius:8px;padding:32px;transform:translateX(10px)">
            <div style="width:500px;min-width:500px;padding:12px">${anonymous?'<div style="font-size:24px;font-weight:bold">'+(localized?'Limpar fila?':'Clear queue?')+'</div>':'<h2>Clear queue?</h2>'}<p>You can't undo this.</p></div>
            <div id="confirm-actions" style="display:flex;justify-content:flex-end;gap:12px;width:500px;min-width:500px;padding:18px">
              <div style="min-width:160px"><button id="cancel-clear" style="min-width:160px;padding:20px">${localized?'Cancelar':'Cancel'}</button></div>
              <div style="min-width:180px;min-height:84px;transform:scale(1.05);padding:10px"><div style="height:80px;padding:12px"><button id="confirm-clear" style="min-width:180px;height:76px;min-height:76px;padding:20px;background:#d11"><span style="display:inline-block;min-width:180px;min-height:64px;height:64px;line-height:48px;transform:translateY(-8px)">${localized?'Limpar':anonymous?'Clear':'Clear queue permanently'}</span></button></div></div>
            </div>
          </section></div>`);
        document.querySelector('#confirm-clear').focus();
        const close=()=>{document.querySelector('#confirm-backdrop').remove();open.focus()};
        document.querySelector('#cancel-clear').onclick=close;
        document.querySelector('#confirm-clear').onclick=()=>{document.querySelectorAll('.queued-song').forEach(el=>el.remove());close()};
      };
      // Place the queue control in the viewport, above the native dock.
      document.querySelector('#confirm-fixture').style.cssText='position:fixed;top:66px;left:8px;z-index:50;background:#222';
    },{anonymous:width===390||width===480,localized:width===480});
    const checkDialog=async()=>{
      await page.waitForFunction(()=>document.querySelector('#confirm-panel')?.hasAttribute('data-onlyfy-confirmation'));
      const measured=await page.locator('#confirm-panel').evaluate(panel=>{
        const r=panel.getBoundingClientRect();
        const actions=[...panel.querySelectorAll('button')].map(button=>{const b=button.getBoundingClientRect();return {left:b.left,right:b.right,top:b.top,bottom:b.bottom,width:b.width,height:b.height,hit:button.contains(document.elementFromPoint((b.left+b.right)/2,(b.top+b.bottom)/2))}});
        return {left:r.left,right:r.right,top:r.top,bottom:r.bottom,width:r.width,overflow:panel.scrollWidth-panel.clientWidth,actions,bg:getComputedStyle(panel).backgroundColor,clearBg:getComputedStyle(panel.querySelector('#confirm-clear')).backgroundColor,ring:getComputedStyle(panel.querySelector('#confirm-clear'),'::after').content};
      });
      assert.ok(measured.left>=7&&measured.right<=width-7&&measured.top>=7&&measured.bottom<=height-7,JSON.stringify(measured));
      assert.ok(measured.overflow<=1,JSON.stringify(measured));
      assert.equal(measured.bg,'rgb(38, 38, 38)');
      assert.equal(measured.clearBg,'rgb(219, 22, 54)');
      assert.equal(measured.ring,'none');
      assert.ok(Math.abs(measured.actions[0].height-measured.actions[1].height)<=1,JSON.stringify(measured));
      if(width<=380) assert.ok(measured.actions[1].top>=measured.actions[0].bottom-1,JSON.stringify(measured));
      else assert.ok(Math.abs(measured.actions[0].top-measured.actions[1].top)<=1,JSON.stringify(measured));
      for(const b of measured.actions) {
        assert.ok(b.left>=7&&b.right<=width-7&&b.height>=44&&b.width>=44,JSON.stringify(b));
      }
    };
    await page.locator('#clear-queue').tap(); await checkDialog();
    await assertDockInViewport();
    if(process.env.SHOTS) await page.screenshot({path:'phone-screens/confirm'+width+'.jpg',quality:85});
    await page.locator('#cancel-clear').scrollIntoViewIfNeeded();
    await page.locator('#cancel-clear').tap();
    assert.equal(await page.locator('.queued-song').count(),2);
    assert.equal(await page.locator('#playing-song').count(),1);
    assert.equal(await page.locator('#confirm-panel').count(),0);
    await page.locator('#clear-queue').tap(); await checkDialog();
    await page.locator('#confirm-clear').scrollIntoViewIfNeeded();
    await page.locator('#confirm-clear').tap();
    assert.equal(await page.locator('.queued-song').count(),0);
    assert.equal(await page.locator('#playing-song').count(),1);
    assert.equal(await page.locator('#confirm-panel').count(),0);
    await page.evaluate(()=>document.querySelector('#confirm-fixture').remove());
  }
  await page.setViewportSize({width:320,height:780});
  // Spotify has interactive announcements inside tooltip-role Tippy popups.
  await page.evaluate(()=>{
    document.body.insertAdjacentHTML('beforeend','<div id="tip-root" data-tippy-root><div class="tippy-box encore-announcement-set" id="interactive-tip" role="tooltip" style="position:fixed;top:60px;left:200px;width:360px;background:#282828;color:white"><div data-testid="createPlaylist-hook" style="min-width:300px"><p>Create a playlist</p><button id="tip-dismiss">Not now</button></div></div></div><div id="passive-tip" role="tooltip">Passive tooltip</div>');
    document.querySelector('#tip-dismiss').onclick=()=>{window.tipDismissed=true;document.querySelector('#tip-root').remove()};
  });
  await page.waitForFunction(()=>document.querySelector('#interactive-tip')?.hasAttribute('data-onlyfy-floating-menu'));
  assert.ok(await page.locator('#interactive-tip').isVisible());
  assert.ok(!(await page.locator('#passive-tip').isVisible()));
  if(process.env.SHOTS) await page.screenshot({path:'phone-screens/announcement320.jpg',quality:85});
  await page.locator('#tip-dismiss').tap();
  assert.equal(await page.evaluate(()=>window.tipDismissed),true);
  await page.evaluate(()=>document.querySelector('#passive-tip').remove());
  // Native HTML dialog keeps its modal semantics, form inputs and Escape.
  await page.evaluate(()=>{
    document.body.insertAdjacentHTML('beforeend','<dialog id="native-edit" style="width:480px;min-width:480px;padding:32px"><form method="dialog" style="min-width:420px"><h2>Edit playlist</h2><input aria-label="Playlist title" style="min-width:400px"><footer style="display:flex;min-width:420px"><button value="cancel">Cancel</button><button value="save">Save changes</button></footer></form></dialog>');
    document.querySelector('#native-edit').showModal();
  });
  const edit=page.locator('#native-edit');
  await page.waitForFunction(()=>document.querySelector('#native-edit')?.hasAttribute('data-onlyfy-dialog-panel'));
  assert.ok(await edit.evaluate(el=>{const r=el.getBoundingClientRect();return r.left>=7&&r.right<=innerWidth-7&&el.scrollWidth<=el.clientWidth+1}));
  await page.getByRole('textbox',{name:'Playlist title'}).fill('Edited');
  await page.keyboard.press('Escape');
  await edit.waitFor({state:'hidden'});
  await page.waitForFunction(()=>!document.querySelector('#native-edit').hasAttribute('data-onlyfy-dialog-panel'));
  await page.evaluate(()=>document.querySelector('#native-edit').remove());
  await page.locator('[data-testid=user-widget-link]').tap();
  await page.evaluate(()=>document.body.insertAdjacentHTML('beforeend','<div class="spotify" role="menu" style="width:540px;right:-60px;top:-20px"><button role="menuitem" style="min-width:600px">Account</button><section id="profile-updates"><h2><span>Your Updates</span></h2><div>Say hello to Your Updates. Check here for news on your followers.</div></section></div>'));
  const toggle=page.locator('#onlyfy-settings-button');
  await toggle.waitFor();
  assert.equal(await page.locator('#profile-updates').isVisible(),false);
  assert.equal(await toggle.textContent(),'OnlyFy settings');
  assert.equal(await toggle.getAttribute('aria-haspopup'),'dialog');
  // A new version puts a dot on the way to the settings, and takes no room.
  const dots=()=>page.evaluate(()=>['[data-testid=user-widget-link]','#onlyfy-settings-button'].map(name=>{ const dot=getComputedStyle(document.querySelector(name),'::after'); return dot.display + ' ' + dot.content + ' ' + dot.width; }));
  const size=()=>page.locator('[data-testid=user-widget-link]').evaluate(el=>[el.offsetWidth,el.offsetHeight]);
  const plain=await size();
  assert.ok(!(await dots()).some(dot=>dot.endsWith('10px')));
  await page.evaluate(()=>document.documentElement.setAttribute('data-onlyfy-update',''));
  assert.deepEqual(await dots(),['block "" 10px','block "" 10px']);
  assert.deepEqual(await size(),plain);
  if(process.env.SHOTS) await page.screenshot({path:'phone-screens/update-dot.png'});
  await page.evaluate(()=>document.documentElement.removeAttribute('data-onlyfy-update'));
  assert.equal(await page.locator('#onlyfy-mobile-layout-toggle,#onlyfy-app-version').count(),0);
  await page.evaluate(()=>{window.edits=0;new MutationObserver(()=>window.edits++).observe(document.querySelector('[role=menu]'),{childList:true,subtree:true})});
  await page.waitForTimeout(150);
  assert.equal(await page.evaluate(()=>window.edits),0);
  assert.ok(await page.locator('[role=menu]').evaluate(el=>{
    const rect=el.getBoundingClientRect();
    return rect.left>=7 && rect.right<=innerWidth-7 && rect.top>=7 && el.scrollWidth<=el.clientWidth;
  }));
  await toggle.tap();
  assert.equal(await page.evaluate(()=>window.openedOnlyFySettings),"mobile");
  assert.equal(await page.evaluate(()=>window.mode),"mobile");
  await page.evaluate(()=>window.nextOnlyFyMode="desktop");
  await toggle.tap();
  await page.waitForFunction(()=>window.mode==="desktop");
  assert.deepEqual(await page.evaluate(()=>[window.setting,window.mode,document.querySelector('meta[name=viewport]').content,document.documentElement.className]),[false,'desktop','width=1000','']);
  await page.waitForFunction(()=>!document.querySelector('[data-onlyfy-floating-menu]'));
  assert.equal(await page.locator('[data-onlyfy-floating-menu]').count(),0);
  assert.equal(await page.locator('[popover=manual]').count(),0);
  assert.equal(await page.locator('#onlyfy-library').count(),0);
  assert.equal(await page.locator('#onlyfy-share-track').count(),0);
  assert.equal(await page.locator('#bell').getAttribute('title'),'Notifications');
  assert.equal(await page.locator('#bell').getAttribute('aria-label'),null);
  assert.ok(await page.locator('[data-testid=fullscreen-mode-button]').isVisible());
  // Desktop mode must keep song menus visible without hovering a row.
  await page.setViewportSize({width:1280,height:800});
  await page.evaluate(()=>{
    document.querySelector('[role=menu]')?.remove();
    document.querySelector('main').innerHTML='<div data-testid="tracklist-row" id="desktop-track" style="display:flex;justify-content:space-between"><span>Desktop song</span><div style="opacity:0;visibility:hidden;display:none"><button data-testid="more-button" style="opacity:0">⋯</button></div></div><div role="listitem" id="desktop-menu-fallback" style="min-height:54px"><a href="/track/4cOdK2wGLETKBW3PvgPWqT">Desktop fallback song</a></div>';
    window.desktopMenuActions=[];
    document.querySelector('#desktop-track button').onclick=()=>window.desktopMenuActions.push('native');
    document.querySelector('#desktop-menu-fallback').oncontextmenu=e=>{e.preventDefault();window.desktopMenuActions.push('fallback')};
  });
  const desktopNative=page.locator('#desktop-track [data-onlyfy-song-menu]');
  const desktopFallback=page.locator('#desktop-menu-fallback [data-onlyfy-song-fallback]');
  await desktopNative.waitFor(); await desktopFallback.waitFor();
  assert.equal(await desktopNative.evaluate(el=>getComputedStyle(el).opacity),'1');
  await desktopNative.click(); await desktopFallback.click();
  await page.waitForFunction(()=>window.desktopMenuActions.length===2);
  assert.deepEqual(await page.evaluate(()=>window.desktopMenuActions),['native','fallback']);
  // The app's own More settings switch reaches the page through the phone port.
  await page.evaluate(()=>window.receivePhoneMessage({type:'layout',mobile:true}));
  await page.waitForFunction(()=>window.mode==='mobile'&&window.setting===true&&document.documentElement.classList.contains('onlyfy-mobile-layout'));
  await page.evaluate(()=>window.receivePhoneMessage({type:'layout',mobile:false}));
  await page.waitForFunction(()=>window.mode==='desktop'&&window.setting===false&&!document.documentElement.classList.contains('onlyfy-mobile-layout'));
  console.log('PASS: desktop persistent menus; 5 viewports; persistent song menus; equal-height queue actions; no horizontal page shift; interactive announcements; native Queue and Lyrics; search menus, nested Share / playlist flyouts, clear-queue cancel/confirm at five sizes, native modal form and dismissal, queue actions and dismissal; device strip and desktop restoration');
}

async function testNativeNowPlaying(browser) {
  for (const mobile of [true,false]) {
    const page = await browser.newPage({viewport:{width:390,height:844},hasTouch:mobile,isMobile:mobile});
    await page.route('https://open.spotify.com/**',r=>r.fulfill({contentType:'text/html',body:fixture}));
    await page.goto('https://open.spotify.com/');
    await page.evaluate(mobile=>{
      window.browser = {
        storage:{local:{get:async()=>({onlyfyMobileLayout:mobile})}},
        runtime:{connectNative:()=>({
          onMessage:{addListener:callback=>window.phoneMessage=callback},
          onDisconnect:{addListener:()=>{}},
          postMessage:message=>{
            if (message.homeOpened) window.launchHomeAcknowledged = true;
            if (message.playbackStalled) window.stalledPlayback = message;
            if (message.playbackShown) window.shownPlayback = message;
          }
        })}
      };
      window.prompt = () => null;
      const button = document.createElement('button');
      button.dataset.testid = 'control-button-npv';
      button.textContent = 'Spotify Now Playing';
      button.onclick = () => window.nativeButtonClicked = true;
      document.querySelector('#utils').append(button);
      document.querySelector('#expanded-panel-portal').hidden = true;
      const home = document.querySelector('[data-testid="home-button"]');
      home.onclick = () => history.pushState({},'','/');
      if (mobile) {
        const wrapper = document.createElement('div');
        home.before(wrapper);
        wrapper.append(home);
        home.style.cssText = 'width:48px;height:48px';
        const search = document.querySelector('[data-testid="search-icon"]');
        const searchWrapper = document.createElement('div');
        search.before(searchWrapper);
        searchWrapper.append(search);
        searchWrapper.style.paddingInlineStart = '10px';
        search.style.cssText = 'width:48px;height:48px';
      }
      document.body.insertAdjacentHTML('beforeend',`
        <ul role="menu" id="track-options"><li id="desktop-track"><button>Open in desktop app</button></li><li><button id="save-track">Save song</button></li><li><button id="track-download">Download</button></li></ul>
        <div class="spotify" data-testid="user-widget-dropdown"><button id="desktop-account" aria-label="Open in desktop app">App</button><a id="account-download" href="https://www.spotify.com/download" role="menuitem">Download<svg></svg></a><button id="account-setting">Settings</button></div>
        <div class="spotify" data-testid="context-menu"><a href="spotify:track:abc" id="desktop-other">Abrir na aplicação para computador</a><a href="/track/abc" id="view-track">Go to song</a></div>
      `);
    },mobile);
    await page.addStyleTag({path:dir+'dark.css'});
    await page.addScriptTag({path:dir+'accent.js'});
  await page.addScriptTag({path:dir+'spotify-labels.js'});
    await page.addScriptTag({path:dir+'mobile-layout.js'});
    const custom = page.locator('[data-onlyfy-now-playing]');
    const native = page.locator('[data-testid="NPV_Panel_OpenDiv"]');
    await page.evaluate(()=>{
      window.phoneMessage({phoneSurface:false});
      const portal = document.querySelector('#expanded-panel-portal');
      portal.hidden = false;
      portal.innerHTML = '<section data-testid="NPV_Panel_OpenDiv"><button>Switch to video</button></section>';
    });
    assert.equal(await native.count(),1);
    assert.equal(await native.isVisible(),false);
    assert.equal(await custom.count(),0,'The private car browser must not switch to the phone player');
    await page.evaluate(()=>window.phoneMessage({phoneSurface:true}));
    for (const id of ['desktop-track','desktop-account','desktop-other','account-download']) await page.locator('#'+id).waitFor({state:'hidden'});
    for (const id of ['save-track','track-download','account-setting','view-track']) assert.ok(await page.locator('#'+id).isVisible());
    await page.evaluate(()=>{
      for (const id of ['track-options','account-setting','view-track']) {
        const el = document.getElementById(id);
        (id === 'track-options' ? el : el.parentElement).remove();
      }
    });
    await page.waitForTimeout(150);
    assert.equal(await custom.count(),0,'A saved Spotify panel should not open the custom player at startup');
    if (mobile) {
      const home = await page.getByTestId('home-button').boundingBox();
      const library = await page.locator('#onlyfy-library').boundingBox();
      const search = await page.getByTestId('search-icon').boundingBox();
      assert.ok(library.x > home.x + home.width);
      assert.ok(Math.abs((library.x - home.x - home.width) - (search.x - library.x - library.width)) < 1);
    }
    await page.getByTestId('home-button').click();
    await page.evaluate(()=>document.querySelector('[data-testid="NPV_Panel_OpenDiv"]').hidden = true);
    await page.waitForTimeout(150);
    await page.evaluate(()=>document.querySelector('[data-testid="NPV_Panel_OpenDiv"]').hidden = false);
    await playerSettled(page);
    assert.equal(await native.isVisible(),false);
    if (mobile) {
      await page.evaluate(()=>{
        window.trackChanges=[];
        document.querySelector('[data-testid="control-button-skip-forward"]').onclick=()=>window.trackChanges.push('next');
        document.querySelector('[data-testid="control-button-skip-back"]').onclick=()=>window.trackChanges.push('previous');
      });
      const cover = custom.locator('[data-onlyfy-now-playing-art]');
      await cover.evaluate(el=>{el.style.touchAction='none';});
      const frame = await cover.boundingBox();
      const client = await page.context().newCDPSession(page);
      // Sideways changes the song. Down is not here: it closes the player, see testSleepTimerAndSwipes.
      for (const [dx,dy] of [[-1,0],[1,0],[0,-1]]) {
        const x = frame.x + frame.width * (0.5 - dx * 0.35);
        const y = frame.y + frame.height * (0.5 - dy * 0.35);
        await client.send('Input.dispatchTouchEvent',{type:'touchStart',touchPoints:[{x,y}]});
        await client.send('Input.dispatchTouchEvent',{type:'touchMove',touchPoints:[{
          x:x + dx * frame.width * 0.7,
          y:y + dy * frame.height * 0.7
        }]});
        await client.send('Input.dispatchTouchEvent',{type:'touchEnd',touchPoints:[]});
        // Also when Spotify has no other song to show.
        await page.waitForFunction(()=>{
          const art = document.querySelector('[data-onlyfy-now-playing-art]');
          return !art.style.translate && !art.getAnimations().length;
        });
        assert.deepEqual(await cover.boundingBox(),frame);
      }
      assert.deepEqual(await page.evaluate(()=>window.trackChanges),['next','previous']);
      await page.evaluate(()=>{ window.trackChanges = []; });
      await client.detach();
      await custom.getByTestId('control-button-skip-back').press('Enter');
      await custom.getByTestId('control-button-skip-forward').press('Enter');
      assert.deepEqual(await page.evaluate(()=>window.trackChanges),['previous','next']);
    }
    await custom.getByRole('button',{name:'Close Now Playing'}).click();
    await custom.waitFor({state:'detached'});
    await page.evaluate(()=>document.querySelector('[data-testid="NPV_Panel_OpenDiv"]').append(document.createElement('span')));
    await page.waitForTimeout(150);
    assert.equal(await custom.count(),0,'Closing the custom player must not reopen an existing native panel');
    assert.equal(await page.locator('html').evaluate(el=>el.classList.contains('onlyfy-mobile-layout')),mobile);
    if (mobile) {
      await page.evaluate(()=>{
        const queue = document.querySelector('[data-testid="control-button-queue"]');
        const rail = document.querySelector('#native-rail');
        const portal = document.querySelector('#expanded-panel-portal');
        portal.firstElementChild.hidden = true;
        queue.onclick = ()=>{
          const opening = queue.getAttribute('aria-pressed') !== 'true';
          queue.setAttribute('aria-pressed',String(opening));
          rail.hidden = !opening;
          if (opening) setTimeout(()=>{portal.firstElementChild.hidden = false;},100);
        };
      });
      await page.getByTestId('control-button-queue').click();
      await page.locator('[data-onlyfy-player-pane="queue"]').waitFor();
      await page.waitForTimeout(1150);
      assert.equal(await custom.count(),0,'A native Now Playing portal remount must not take over Queue');
      assert.equal(await page.getByTestId('control-button-queue').getAttribute('aria-pressed'),'true');
    }
    await page.getByTestId('control-button-npv').click();
    await custom.waitFor();
    assert.equal(await page.evaluate(()=>window.nativeButtonClicked),undefined,'Spotify must not receive the original trigger');
    assert.equal(await native.isVisible(),false);
    await page.evaluate(()=>{
      history.pushState({},'','/playlist/kept');
      window.phoneMessage({phoneSurface:true,type:'probe',refresh:true});
    });
    await page.waitForURL('**/playlist/kept');
    assert.equal(await page.evaluate(()=>window.launchHomeAcknowledged),undefined,'Warm resume should not navigate home');
    await page.evaluate(()=>window.phoneMessage({phoneSurface:true,openHome:true}));
    await page.waitForURL('https://open.spotify.com/');
    await page.waitForFunction(()=>window.launchHomeAcknowledged);
    await custom.waitFor({state:'detached'});
    if (mobile) {
      await page.evaluate(()=>{
        const play = document.querySelector('#play');
        play.setAttribute('aria-label','Play');
        window.playAttempts = 0;
        play.onclick = () => window.playAttempts++;
        const realNow = performance.now.bind(performance);
        performance.now = () => realNow() + 61_000;
      });
      await page.locator('#play').click();
      await page.waitForFunction(()=>window.playAttempts===2);
      await page.waitForFunction(()=>window.stalledPlayback?.resumeTrack===
        document.querySelector('[data-testid="context-item-link"]').pathname,{},{timeout:8000});
      await page.evaluate(()=>window.phoneMessage({phoneSurface:true,resumeTrack:window.stalledPlayback.resumeTrack,path:'/'}));
      await page.waitForFunction(()=>window.playAttempts===3);
      // Music that did start and was paused again elsewhere is no failed start.
      await page.evaluate(()=>{
        window.stalledPlayback = null;
        document.querySelector('#play').onclick = () => {
          const sound = new Audio();
          sound.play().catch(()=>{});
          sound.dispatchEvent(new Event('playing'));
        };
      });
      await page.locator('#play').click();
      await page.waitForTimeout(8000);
      assert.equal(await page.evaluate(()=>window.stalledPlayback),null,'Music that was paused again counted as a failed start');
      // After a call Spotify can show Pause without any sound. Only the app knows, so it is asked.
      await page.evaluate(()=>{
        const play = document.querySelector('#play');
        play.onclick = () => play.setAttribute('aria-label','Pause');
      });
      await page.locator('#play').click();
      await page.waitForFunction(()=>window.shownPlayback?.path==='/' && window.shownPlayback.resumeTrack===
        document.querySelector('[data-testid="context-item-link"]').pathname,{},{timeout:12000});
    }
    await page.close();
  }
  console.log('PASS: Spotify Now Playing redirects to the custom player in both phone layouts and stays closed in the car browser.');
}

async function testPlayerAnimation(browser) {
  const page = await browser.newPage({viewport:{width:390,height:844},hasTouch:true,isMobile:true});
  page.setDefaultTimeout(4000);
  await page.route('https://open.spotify.com/**',r=>r.fulfill({contentType:'text/html',body:fixture}));
  await page.goto('https://open.spotify.com/');
  await page.evaluate(()=>{
    window.browser = {
      storage:{local:{get:async()=>({onlyfyMobileLayout:true})}},
      runtime:{connectNative:()=>({
        onMessage:{addListener:callback=>window.phoneMessage=callback},
        onDisconnect:{addListener:()=>{}},
        postMessage:message=>{ if ('menuOpen' in message) window.menuOpen = message.menuOpen; }
      })}
    };
    window.prompt = () => null;
    // A square picture makes the cover visible in screenshots.
    document.querySelector('#art').src = 'data:image/svg+xml,' + encodeURIComponent(
      '<svg xmlns="http://www.w3.org/2000/svg" width="300" height="300"><rect width="300" height="300" fill="#e0527a"/><circle cx="150" cy="150" r="90" fill="#fff"/></svg>');
    // Hold every movement at its start so each stage can be measured.
    const animate = Element.prototype.animate;
    window.motions = [];
    Element.prototype.animate = function(...args) {
      const motion = animate.apply(this,args);
      if (window.hold) motion.pause();
      motion.born = window.time || 0;
      window.motions.push(motion);
      return motion;
    };
    // Move a held closing to this many milliseconds, ending what should have ended.
    window.closeAt = time => {
      window.time = time;
      for (const motion of [...window.motions]) {
        if (motion.playState === 'idle') continue; // cancelled by the player
        if (time-motion.born >= motion.effect.getTiming().duration) motion.finish();
        else motion.currentTime = time-motion.born;
      }
    };
    window.at = part => window.motions.forEach(motion=>{ motion.currentTime = motion.effect.getTiming().duration * part; });
  });
  await page.addStyleTag({path:dir+'dark.css'});
  await page.addScriptTag({path:dir+'accent.js'});
  await page.addScriptTag({path:dir+'spotify-labels.js'});
  await page.addScriptTag({path:dir+'mobile-layout.js'});
  const open = page.getByRole('button',{name:'Open Now Playing'});
  const player = page.locator('[data-onlyfy-now-playing],[data-onlyfy-player-closing]');
  const art = page.locator('[data-onlyfy-now-playing-art]');
  await open.waitFor();
  const small = await page.locator('#art').boundingBox();
  // Where each button of the small player sits, measured from the player's top.
  const buttons = ()=>page.evaluate(()=>{
    const player = document.querySelector('[data-testid="now-playing-bar"]'), top = player.getBoundingClientRect().top;
    return [...player.querySelectorAll('button')].filter(button=>!button.closest('[data-onlyfy-now-playing-header]') && button.getClientRects().length)
      .map(button=>{ const {x,y,width,height} = button.getBoundingClientRect(); return [x,y-top,width,height].map(Math.round); });
  });
  const visibility = ()=>page.evaluate(()=>Number(getComputedStyle(
    [...document.querySelector('[data-testid="now-playing-bar"]').children].find(el=>el.querySelector('[data-testid="player-controls"]'))).opacity));
  const smallButtons = await buttons();
  assert.ok(smallButtons.length>3);
  const bar = await page.locator('[data-testid="now-playing-bar"]').boundingBox();
  const near = (a,b,message)=>assert.ok(Math.abs(a-b)<2,message + ': ' + a + ' instead of ' + b);
  const atSmallPlayer = async when => {
    const cover = await art.boundingBox();
    for (const side of ['x','y','width']) near(cover[side],small[side],'Cover ' + side + ' ' + when);
    near((await player.boundingBox()).y,bar.y,'Player top ' + when);
  };
  const shot = async name => { if (process.env.SHOTS) await page.screenshot({path:'phone-screens/player-' + name + '.png'}); };

  // The background actually drawn at the top of the player, where the small one sits.
  const topColor = async()=>{
    const {y} = await player.boundingBox();
    const png = await page.screenshot({clip:{x:2,y:Math.ceil(y)+3,width:1,height:1}});
    return page.evaluate(async src=>{
      const image = new Image(); image.src = src; await image.decode();
      const context = document.createElement('canvas').getContext('2d');
      context.drawImage(image,0,0);
      return [...context.getImageData(0,0,1,1).data].slice(0,3);
    },'data:image/png;base64,' + png.toString('base64'));
  };
  const barColor = [9,20,33];
  await page.evaluate(color=>{ document.querySelector('[data-testid="now-playing-bar"]').style.backgroundColor = 'rgb(' + color + ')'; },barColor);
  await page.evaluate(()=>{ window.hold = true; });
  await open.tap();
  await player.waitFor();
  await atSmallPlayer('when opening starts');
  assert.deepEqual(await topColor(),barColor,'The player opened in another color than the small one');
  let previous = await art.boundingBox();
  for (const part of [.1,.25,.5]) {
    await page.evaluate(part=>window.at(part),part);
    const now = await art.boundingBox();
    assert.ok(now.width>previous.width && now.y<previous.y+2,'The cover should grow and rise while opening');
    assert.ok(now.y>=(await player.boundingBox()).y,'The cover left the player');
    await shot('open-' + part);
    previous = now;
  }
  await page.evaluate(()=>window.motions.forEach(motion=>motion.finish()));
  await playerSettled(page);
  await shot('open-1');
  assert.ok((await topColor())[0]>40,'The full player lost its own background');
  const full = await art.boundingBox();
  assert.ok(full.width>390*.7 && (await player.boundingBox()).y===0);
  assert.equal(await player.evaluate(el=>getComputedStyle(el).translate),'none');

  // Back closes it; the app is told at once, so another Back is not swallowed.
  await page.waitForFunction(()=>window.menuOpen===true);
  await page.evaluate(()=>{ window.motions = []; window.phoneMessage({type:'back'}); });
  await page.waitForFunction(()=>window.menuOpen===false);
  assert.equal(await player.count(),1);
  for (const side of ['x','y','width']) near((await art.boundingBox())[side],full[side],'Cover ' + side + ' when closing starts');
  await page.evaluate(()=>window.closeAt(80));
  assert.ok(await visibility()<.2,'The full controls should be gone before they change');
  await page.evaluate(()=>window.closeAt(89.9));
  const before = await art.boundingBox();
  await page.evaluate(()=>window.closeAt(90));
  await page.locator('[data-onlyfy-player-closing]').waitFor();
  const after = await art.boundingBox();
  for (const side of ['x','y','width']) near(after[side],before[side],'Cover ' + side + ' when the controls change');
  let shown = await visibility();
  assert.ok(shown<.1);
  for (const time of [130,170,210,240,279]) {
    await page.evaluate(time=>window.closeAt(time),time);
    await shot('close-' + time);
    assert.deepEqual(await buttons(),smallButtons,'The small controls are out of place at ' + time);
    const now = await visibility();
    assert.ok(now>shown,'The small controls should fade in while closing');
    shown = now;
    if (time>=240) assert.deepEqual(await topColor(),barColor,'The closing player flashes in another color at ' + time);
  }
  assert.ok(shown>.95,'The small controls appeared out of nowhere: ' + shown);
  await atSmallPlayer('when closing ends');
  await page.evaluate(()=>{ window.hold = false; window.motions.forEach(motion=>{ if (motion.playState !== 'idle') motion.finish(); }); });
  await player.waitFor({state:'detached'});
  assert.equal(await visibility(),1);
  assert.deepEqual(await buttons(),smallButtons);
  assert.deepEqual(await page.locator('[data-testid="now-playing-bar"]').boundingBox(),bar);
  assert.equal(await open.getAttribute('aria-expanded'),'false');

  // Closing halfway through opening turns around instead of jumping.
  await page.evaluate(()=>{ window.hold = true; window.motions = []; });
  await open.tap();
  await player.waitFor();
  await page.evaluate(()=>{ window.at(.3); window.hold = false; });
  const halfway = await art.boundingBox();
  await page.evaluate(()=>{ window.phoneMessage({type:'back'}); window.motions.forEach(motion=>motion.pause()); });
  assert.ok((await art.boundingBox()).width<=halfway.width+1,'Closing early made the cover jump');
  assert.equal(await page.evaluate(()=>window.motions.length),await page.evaluate(()=>new Set(window.motions).size));
  await page.evaluate(()=>window.motions.forEach(motion=>motion.play()));
  await player.waitFor({state:'detached'});

  // A page hidden during the movement must still finish closing.
  await open.tap();
  await playerSettled(page);
  await page.evaluate(()=>{ window.hold = true; window.phoneMessage({type:'back'}); });
  await player.waitFor({state:'detached'});
  await page.evaluate(()=>{ window.hold = false; });

  // The switch in More settings, and Android's own setting, turn it off.
  const instant = async message => {
    await page.evaluate(()=>{ window.motions = []; });
    await open.tap();
    await player.waitFor();
    assert.ok((await art.boundingBox()).width>390*.7,message);
    await page.evaluate(()=>window.phoneMessage({type:'back'}));
    assert.equal(await player.count(),0,message);
    assert.equal(await page.evaluate(()=>window.motions.length),0,message);
  };
  await page.evaluate(()=>window.phoneMessage({type:'playerAnimation',enabled:false}));
  await instant('The player moved with the animation switched off');
  await page.evaluate(()=>window.phoneMessage({type:'playerAnimation',enabled:true}));
  await page.emulateMedia({reducedMotion:'reduce'});
  await instant('The player moved although animations are reduced');
  await page.close();
  console.log('PASS: the player opens from and closes to its small cover, turns around, and can be switched off.');
}

// A tap beside an open menu closes the menu and does nothing else.
async function testTapBesideMenu(browser) {
  const page = await browser.newPage({viewport:{width:390,height:844},hasTouch:true,isMobile:true});
  page.setDefaultTimeout(4000);
  await page.route('https://open.spotify.com/**',r=>r.fulfill({contentType:'text/html',body:
    `<!doctype html><meta name="viewport" content="width=device-width"><body style="margin:0;background:#121212;color:white;font:16px system-ui"><main id="main-view"><h1>Home</h1>
    <a id="album" href="/album/one" style="display:block;height:120px">Album</a><input id="field" style="height:40px"><div id="bar" style="height:40px">Bar</div>
    <button id="more" style="height:50px">More</button></main></body>`}));
  await page.goto('https://open.spotify.com/');
  await page.evaluate(()=>{
    window.browser = {storage:{local:{get:async()=>({onlyfyMobileLayout:true})}},
      runtime:{connectNative:()=>({onMessage:{addListener:callback=>window.phoneMessage=callback},onDisconnect:{addListener:()=>{}},postMessage:()=>{}})}};
    window.prompt = ()=>null;
    window.did = [];
    const main = document.getElementById('main-view');
    for (const type of ['pointerdown','mousedown','touchstart','click','contextmenu']) main.addEventListener(type,event=>window.did.push(type + ' ' + event.target.id));
    document.getElementById('album').addEventListener('click',event=>event.preventDefault());
    window.items = names=>names.map(name=>`<button role="menuitem" style="display:block">${name}</button>`).join('');
    window.chosen = [];
    // How the menu closes: when the finger comes down, with a click, with Escape, or not at all.
    window.open_ = (how,sub)=>{
      const make = (id,names)=>{ const el = document.createElement('div'); el.id = id; el.setAttribute('role','menu'); el.style.cssText = 'position:absolute;left:100px;top:300px;width:200px'; el.innerHTML = window.items(names);
        el.addEventListener('click',event=>window.chosen.push(event.target.textContent)); document.body.append(el); return el; };
      const menus = [make('menu',['Share','Go to artist'])];
      if (sub) document.querySelector('#menu button').addEventListener('click',()=>menus.push(make('sub',['Copy link'])),{once:true});
      if (how === 'never') return;
      const type = how === 'Escape' ? 'keydown' : how;
      const close = event=>{ if (type === 'keydown' ? event.key !== 'Escape' : menus.some(el=>el.contains(event.target))) return;
        menus.forEach(el=>el.remove()); document.removeEventListener(type,close,true); };
      document.addEventListener(type,close,true);
    };
  });
  await page.addStyleTag({path:dir+'dark.css'});
  await page.addScriptTag({path:dir+'accent.js'});
  await page.addScriptTag({path:dir+'spotify-labels.js'});
  await page.addScriptTag({path:dir+'mobile-layout.js'});
  await page.waitForFunction(()=>document.documentElement.classList.contains('onlyfy-mobile-layout') && window.phoneMessage);
  const shown = id=>page.waitForFunction(id=>document.getElementById(id)?.hasAttribute('data-onlyfy-menu-sheet') && !document.querySelector('[data-onlyfy-opening]'),id);
  const gone = ()=>page.waitForFunction(()=>['menu','sub'].every(id=>{ const el = document.getElementById(id); return !el || getComputedStyle(el).visibility === 'hidden'; }));
  const middle = async id=>{ const b = await page.locator('#' + id).boundingBox(); return [b.x+b.width/2,b.y+b.height/2]; };
  const did = ()=>page.evaluate(()=>window.did.splice(0));
  const clear = ()=>page.evaluate(()=>{ for (const id of ['menu','sub']) document.getElementById(id)?.remove(); });
  for (const how of ['pointerdown','mousedown','click','Escape','never']) for (const target of ['album','field','bar','more']) {
    await page.evaluate(how=>window.open_(how),how);
    await shown('menu');
    await page.touchscreen.tap(...await middle(target));
    await gone();
    assert.deepEqual(await did(),[],`A tap beside a menu that closes with ${how} reached ${target}`);
    assert.notEqual(await page.evaluate(()=>document.activeElement.id),'field','The keyboard opened');
    await clear();
    // The very next tap works again.
    await page.touchscreen.tap(...await middle(target));
    assert.ok((await did()).includes('click ' + target),'The page stayed blocked after a menu that closes with ' + how);
    await page.evaluate(()=>document.activeElement.blur());
  }
  // A link or an icon shortcut closes them too, and the page it opens stays usable.
  for (const how of ['pointerdown','mousedown','Escape','never','new']) for (const [name,message,path] of [
    ['link',{openPage:'/playlist/linked'},'/playlist/linked'],['link to the page that is open',{openPage:'/'},'/'],
    ['Search',{openSearch:true},'/search'],['Library',{openLibrary:true},'/']]) {
    await page.evaluate(()=>history.replaceState(null,'','/'));
    await page.evaluate(how=>window.open_(how === 'new' ? 'Escape' : how,true),how);
    if (how !== 'new') {
      await shown('menu');
      await page.locator('#menu button').first().tap();
      await shown('sub');
      await page.evaluate(()=>window.chosen.splice(0));
    }
    await page.evaluate(message=>window.phoneMessage(message),message);
    await gone();
    await page.waitForTimeout(100);
    await gone();
    assert.equal(await page.evaluate(()=>location.pathname),path,`The ${name} did not open over a menu that closes with ${how}`);
    assert.deepEqual(await page.evaluate(()=>window.chosen),[],'Closing the menu chose something in it');
    await page.waitForFunction(()=>!document.getElementById('onlyfy-menu-shield'));
    await clear();
  }
  // And a dialog.
  await page.evaluate(()=>{ history.replaceState(null,'','/'); document.body.insertAdjacentHTML('beforeend','<div role="dialog" aria-modal="true" id="details" style="position:fixed;inset:100px 20px;background:#333"><input><button aria-label="Close">x</button></div>');
    const el = document.getElementById('details'); el.addEventListener('keydown',event=>{ if (event.key === 'Escape') el.remove(); }); el.querySelector('button').onclick = ()=>el.remove(); });
  await page.waitForTimeout(300);
  await page.evaluate(()=>window.phoneMessage({openPage:'/playlist/linked'}));
  await page.locator('#details').waitFor({state:'detached'});
  await page.evaluate(()=>{ history.replaceState(null,'','/'); window.did.length = 0; });
  // Nothing behind the menu can be touched, also with a banner somewhere on the page; a dialog's own menu leaves the dialog in reach.
  const shield = there=>page.waitForFunction(there=>!!document.getElementById('onlyfy-menu-shield') === there,there);
  await shield(false);
  for (const [style,covered] of [['left:0;top:0;width:100%;height:60px',true],['inset:0',false]]) {
    await page.evaluate(style=>{ const el = document.createElement('div'); el.id = 'banner'; el.dataset.testid = 'some-dialog'; el.textContent = 'Banner'; el.style.cssText = 'position:fixed;' + style; document.body.append(el); window.open_('pointerdown'); },style);
    await shown('menu');
    await shield(covered);
    const [x,y] = await middle('album');
    if (covered) assert.equal(await page.evaluate(([x,y])=>document.elementFromPoint(x,y).id,[x,y]),'onlyfy-menu-shield');
    await page.evaluate(()=>{ document.getElementById('banner').remove(); document.getElementById('menu').remove(); });
    await shield(false);
  }
  // The menu itself works, and a submenu closes together with the menu it came from.
  for (const how of ['pointerdown','Escape','never']) {
    await page.evaluate(how=>window.open_(how,true),how);
    await shown('menu');
    await page.locator('#menu button').first().tap();
    await shown('sub');
    assert.deepEqual(await page.evaluate(()=>window.chosen.splice(0)),['Share']);
    await page.touchscreen.tap(...await middle('album'));
    await gone();
    await page.waitForTimeout(250);
    await gone();
    assert.deepEqual(await did(),[],'A tap beside a submenu reached the album');
    await clear();
  }
  console.log('PASS: a tap beside an open menu only closes it, however Spotify closes its menus; the next tap works.');
  // A finger that moves beside a menu ends without a click. The next tap may come right after, and the page must not stay blocked.
  const finger = await page.context().newCDPSession(page);
  const [px,py] = await middle('album');
  await page.evaluate(()=>window.open_('pointerdown'));
  await shown('menu');
  await finger.send('Input.dispatchTouchEvent',{type:'touchStart',touchPoints:[{x:px,y:py}]});
  for (const step of [20,40,60]) await finger.send('Input.dispatchTouchEvent',{type:'touchMove',touchPoints:[{x:px+step,y:py}]});
  await finger.send('Input.dispatchTouchEvent',{type:'touchEnd',touchPoints:[]});
  await page.waitForTimeout(100);
  await page.touchscreen.tap(px,py);
  await page.waitForFunction(()=>!document.getElementById('onlyfy-menu-shield'),null,{timeout:2500})
    .catch(()=>assert.fail('The page stayed blocked after a finger moved beside a menu'));
  await did();
  await page.touchscreen.tap(px,py);
  assert.ok((await did()).includes('click album'),'A tap after a finger moved beside a menu did nothing');
  // Also when the page draws nothing for a while.
  await page.evaluate(()=>{ window.open_('never'); });
  await shown('menu');
  await shield(true);
  await page.evaluate(()=>{ window.draw = window.requestAnimationFrame; window.requestAnimationFrame = ()=>0; document.getElementById('menu').remove(); });
  await page.waitForFunction(()=>!document.getElementById('onlyfy-menu-shield'),null,{timeout:2500,polling:100})
    .catch(()=>assert.fail('The page stayed blocked while it drew nothing'));
  await page.evaluate(()=>{ window.requestAnimationFrame = window.draw; });
  await page.close();
  console.log('PASS: the layer behind a menu always goes away.');
}

/** Back always shows the screen the user came from, also over an earlier page. */
async function testBack(browser) {
  const page = await browser.newPage({viewport:{width:390,height:844},hasTouch:true,isMobile:true});
  page.setDefaultTimeout(5000);
  await page.route('https://open.spotify.com/**',r=>r.fulfill({contentType:'text/html',body:`<!doctype html><meta name="viewport" content="width=device-width">
    <style>body{margin:0;background:#121212;color:white;font:16px system-ui}
    #shell{display:grid;height:100vh;grid-template:"global-nav global-nav global-nav" 56px "left-sidebar main-view right-sidebar" 1fr "now-playing-bar now-playing-bar now-playing-bar" 140px / 0 1fr 0}
    #global-nav-bar{grid-area:global-nav;display:flex}#global-nav-bar button{width:48px;height:48px}#Desktop_LeftSidebar_Id{grid-area:left-sidebar;overflow:hidden}
    #main-view{grid-area:main-view;overflow:auto}footer{grid-area:now-playing-bar;background:#000}#rail{grid-area:right-sidebar}a{display:block;height:48px}
    [data-testid="lyrics-button"],[data-testid="control-button-queue"]{position:fixed!important;bottom:4px;left:280px!important;width:44px;height:44px;z-index:9999}[data-testid="control-button-queue"]{left:335px!important}</style>
    <div data-testid="root"><div id="shell"><nav id="global-nav-bar"><div><button data-testid="home-button">H</button></div><div><button data-testid="search-icon">S</button></div></nav>
    <nav id="Desktop_LeftSidebar_Id"><h2>Your Library</h2><a id="mix" href="/playlist/mix">Mix</a></nav>
    <main id="main-view"><h1></h1><a id="album" href="/album/one">Album</a></main><div id="rail"></div>
    <footer class="Root__now-playing-bar"><div data-testid="now-playing-bar"><div data-testid="now-playing-widget"><div data-testid="cover-art-button"><img data-testid="cover-art-image" id="art" style="width:42px;height:42px" src="data:image/svg+xml,%3Csvg xmlns='http://www.w3.org/2000/svg' width='42' height='42'%3E%3C/svg%3E"></div>
    <div data-testid="context-item-info-title"><a data-testid="context-item-link" href="/track/one">Song</a></div><div data-testid="context-item-info-subtitles"><a data-testid="context-item-info-artist" id="artist" href="/artist/one">Artist</a></div></div>
    <div data-testid="player-controls"><button data-testid="control-button-playpause" aria-label="Play">P</button></div>
    <button data-testid="lyrics-button" aria-label="Lyrics" aria-pressed="false">L</button><button data-testid="control-button-queue" aria-label="Queue" aria-pressed="false">Q</button></div></footer></div></div>`}));
  await page.goto('https://open.spotify.com/');
  await page.evaluate(()=>{
    window.replies = {};
    window.browser = {storage:{local:{get:async()=>({onlyfyMobileLayout:true})}},
      runtime:{connectNative:()=>({onMessage:{addListener:callback=>window.phoneMessage=callback},onDisconnect:{addListener:()=>{}},
        postMessage:message=>{ if (message.back) window.replies[message.back] = message.handled; }})}};
    window.prompt = ()=>null;
    const show = ()=>document.querySelector('h1').textContent = 'Page ' + location.pathname;
    window.go = path=>{ if (path !== location.pathname) history.pushState({},'',path); show(); };
    addEventListener('popstate',show); show();
    // Spotify answers a link a moment later.
    document.addEventListener('click',event=>{
      const link = event.target.closest('a[href]');
      if (!link || event.defaultPrevented) return;
      event.preventDefault();
      setTimeout(()=>window.go(link.getAttribute('href')),150);
    });
    document.querySelector('[data-testid="home-button"]').onclick = ()=>window.go('/');
    const rail = document.getElementById('rail'), shell = document.getElementById('shell');
    const press = (id,open,close)=>{
      const button = document.querySelector(`[data-testid="${id}"]`);
      button.addEventListener('click',()=>{
        const on = button.getAttribute('aria-pressed') !== 'true';
        button.setAttribute('aria-pressed',String(on));
        on ? setTimeout(open,60) : close();
      });
    };
    press('lyrics-button',()=>shell.insertAdjacentHTML('beforeend','<div id="lyrics-cinema" style="grid-area:1/2/4/-1"><div data-testid="lyrics-page"><p>Line</p></div></div>'),()=>document.getElementById('lyrics-cinema').remove());
    // Once its queue is closed, Spotify shows its own view of the current song.
    press('control-button-queue',()=>{ rail.innerHTML = '<aside id="Desktop_PanelContainer_Id" aria-label="Queue"><header><h2>Queue</h2><button id="close-queue" aria-label="Close" style="width:48px;height:48px">x</button></header><ol><li data-testid="queue-track"><a id="queued" href="/album/queued">Next song</a></li></ol></aside>';
      document.getElementById('close-queue').onclick = ()=>document.querySelector('[data-testid="control-button-queue"]').click(); },
      ()=>setTimeout(()=>{ rail.innerHTML = '<aside data-testid="now-playing-view" aria-label="Now playing view"><p>Song</p></aside>'; },80));
    // A menu that closes with Escape.
    window.menu = role=>{
      const el = document.createElement('div');
      el.id = 'menu'; el.setAttribute('role',role); el.style.cssText = 'position:fixed;left:40px;top:200px;width:200px;background:#333';
      el.innerHTML = '<button role="menuitem">Add to queue</button>';
      el.addEventListener('keydown',event=>{ if (event.key === 'Escape') el.remove(); });
      document.body.append(el);
    };
    let id = 0;
    // As the app does it: with nothing open in the page, it goes back a page.
    window.back = ()=>{
      window.phoneMessage({type:'back',id:++id,expires:Date.now()+700});
      if (window.replies[id] === false) history.back();
      return window.replies[id];
    };
  });
  await page.addStyleTag({path:dir+'dark.css'});
  await page.addScriptTag({path:dir+'accent.js'});
  await page.addScriptTag({path:dir+'spotify-labels.js'});
  await page.addScriptTag({path:dir+'mobile-layout.js'});
  await page.waitForFunction(()=>document.getElementById('onlyfy-library') && document.querySelector('[data-onlyfy-cover-trigger],[aria-label="Open Now Playing"]') && window.phoneMessage);
  await page.evaluate(()=>window.phoneMessage({phoneSurface:true}));
  const screen = ()=>page.evaluate(()=>location.pathname + ' ' + (document.querySelector('[data-onlyfy-now-playing]:not([data-onlyfy-player-closing])') ? 'song' :
    document.documentElement.classList.contains('onlyfy-library-open') ? 'library' : document.querySelector('[data-onlyfy-player-pane]')?.getAttribute('data-onlyfy-player-pane') || 'page'));
  const now = async (expected,why)=>{
    for (let i = 0; i < 50 && await screen() !== expected; i++) await page.waitForTimeout(50);
    // And it stays there.
    await page.waitForTimeout(700);
    assert.equal(await screen(),expected,why);
  };
  const back = ()=>page.evaluate(()=>window.back());
  const library = ()=>page.locator('#onlyfy-library').tap();
  const queue = ()=>page.locator('[data-testid="control-button-queue"]').tap();
  const song = ()=>page.getByRole('button',{name:'Open Now Playing'}).tap();

  await library(); await now('/ library','The library did not open');
  await page.locator('#mix').tap(); await now('/playlist/mix page','The playlist did not open');
  await back(); await now('/ library','Back from a playlist should show the library it was opened from');
  await back(); await now('/ page','Back from the library');

  await queue(); await now('/ queue','The queue did not open');
  await back(); await now('/ page','Back from the queue opened the song page');

  await song(); await now('/ song','The song page did not open');
  await queue(); await now('/ queue','The queue did not open from the song page');
  await back(); await now('/ song','Back from the queue should show the song page it was opened from');
  await queue(); await now('/ queue','The queue did not open again');
  await page.locator('#close-queue').tap(); await now('/ song','The close button of the queue should also go back');
  await page.locator('#artist').tap(); await now('/artist/one page','The artist did not open');
  await back(); await now('/ song','Back from the artist should show the song page');
  await back(); await now('/ page','Back from the song page');

  await page.locator('#album').tap(); await now('/album/one page','The album did not open');
  await queue(); await now('/album/one queue','The queue did not open over the album');
  await page.locator('#queued').tap(); await now('/album/queued page','The queued song did not open');
  await library(); await now('/album/queued library','The library did not open over the album');
  await back(); await now('/album/queued page','Back from the library over an album');
  await back(); await now('/album/one queue','Back should show the queue again');
  await back(); await now('/album/one page','Back from the queue over an album');
  await back(); await now('/ page','Back to the first page');

  // The three dots of a playlist or artist in the library: however its menu closes, the library stays.
  await page.evaluate(()=>{
    document.getElementById('Desktop_LeftSidebar_Id').insertAdjacentHTML('beforeend','<div style="width:340px;flex:none">' + ['playlist/two','artist/two'].map(path=>
      `<a href="/${path}" class="row"><div data-encore-id="listRow" style="position:relative;height:48px;width:340px"><p>Row ${path}</p></div></a>`).join('') + '</div>');
    document.addEventListener('contextmenu',event=>{ if (event.target.closest('.row')) { event.preventDefault(); window.menu('menu'); } });
  });
  await library(); await now('/ library','The library did not open for its menus');
  const dots = page.locator('[data-onlyfy-library-menu]'), menu = page.locator('#menu');
  for (const row of [0,1]) for (const how of ['Back','Back at once','a tap beside it','Escape']) {
    await dots.nth(row).tap(); await menu.waitFor();
    if (how !== 'Back at once') await now('/ library','Opening a menu closed the library');
    if (how.startsWith('Back')) await back();
    else if (how === 'Escape') await page.keyboard.press('Escape');
    else await page.touchscreen.tap(195,560);
    // The keyboard is not in this page's menu, which only listens to its own keys.
    if (how === 'Escape') await page.evaluate(()=>document.getElementById('menu')?.remove());
    await menu.waitFor({state:'detached'});
    await now('/ library',`Closing the menu of row ${row} with ${how} closed the library`);
  }
  await dots.first().tap(); await menu.waitFor(); await now('/ library','menu');
  await page.evaluate(()=>{ document.getElementById('menu').remove(); window.menu('dialog'); }); await page.waitForTimeout(300);
  await back(); await menu.waitFor({state:'detached'}); await now('/ library','Closing a dialog closed the library');
  await page.locator('.row p').first().tap(); await now('/playlist/two page','The row no longer opens its playlist');
  await back(); await now('/ library','Back from a playlist opened from its row');
  await page.keyboard.press('Escape'); await now('/ page','Escape should still close the library itself');

  // Going back and forth between two screens does not make the way back longer.
  await queue(); await now('/ queue','queue'); await song(); await now('/ song','song'); await queue(); await now('/ queue','queue again');
  await back(); await now('/ page','Back went through the same screens again');

  // One page at a time, also through pages without a tap; the same page twice counts as one.
  await page.evaluate(()=>{ for (const path of ['/album/a','/album/b','/album/b']) { history.pushState({},'',path); } window.go('/album/b'); });
  await now('/album/b page','b'); await back(); await now('/album/a page','Back skipped a page or stayed'); await back(); await now('/ page','Back from a');

  // A menu is closed also when Back comes right after it opened, and a dialog that does not say it is one.
  await page.locator('#album').tap(); await now('/album/one page','album');
  for (const role of ['menu','dialog']) {
    assert.equal(await page.evaluate(role=>{ window.menu(role); return window.back(); },role),true,'Back did not see the new ' + role);
    assert.equal(await page.locator('#menu').count(),0,'Back left the ' + role + ' open');
    await now('/album/one page','Back in a ' + role + ' left the page');
    await page.evaluate(role=>window.menu(role),role);
    await page.waitForTimeout(400);
    await back(); await page.locator('#menu').waitFor({state:'detached'});
    await now('/album/one page','Back in an open ' + role + ' left the page');
  }
  // One that cannot be closed does not take Back away.
  await page.evaluate(()=>{ document.body.insertAdjacentHTML('beforeend','<div role="dialog" id="stuck" style="position:fixed;top:200px">Notice</div>'); });
  await page.waitForTimeout(300);
  await back(); await back(); await now('/ page','A notice kept Back from working');
  // Too late: the app has gone back by itself.
  await page.evaluate(()=>document.getElementById('stuck').remove());
  await library(); await now('/ library','library');
  await page.evaluate(()=>window.phoneMessage({type:'back',id:999,expires:Date.now()-1}));
  await now('/ library','A late Back was still carried out');
  assert.equal(await page.evaluate(()=>window.replies[999]),undefined);
  await page.close();
  console.log('PASS: Back returns to the library, song page, queue or page it came from, and only closes an open menu.');
}

/** Spotify's messages at the bottom are white cards of its light theme: here they look like OnlyFy, and say and do the same. */
async function testMessages(browser) {
  const page = await browser.newPage({viewport:{width:360,height:740},hasTouch:true,isMobile:true});
  page.setDefaultTimeout(4000);
  await page.route('https://open.spotify.com/**',r=>r.fulfill({contentType:'text/html',body:fixture}));
  await page.goto('https://open.spotify.com/');
  await page.evaluate(()=>{ window.browser = {storage:{local:{get:async()=>({onlyfyMobileLayout:true}),set:async()=>{}}}}; window.prompt = ()=>null; });
  await page.addStyleTag({content:`.encore-light-theme{--background-base:#fff;--background-elevated-base:#fff;--text-base:#000;--text-bright-accent:#107434;--essential-base:#000}
    .box{background:var(--background-elevated-base);color:var(--text-base);padding:12px;border-radius:8px;max-width:450px}.box button{color:var(--text-bright-accent)}
    .notistack-SnackbarContainer{position:absolute;bottom:14px;width:100%;display:flex;flex-direction:column;align-items:center}`});
  await page.addStyleTag({path:dir+'dark.css'});
  for (const file of ['accent.js','spotify-labels.js','mobile-layout.js']) await page.addScriptTag({path:dir+file});
  await page.waitForFunction(()=>document.documentElement.classList.contains('onlyfy-mobile-layout'));
  await page.evaluate(()=>{
    window.undone = 0;
    // Each in its own place, because only the newest message of a place shows.
    document.querySelector('main').insertAdjacentHTML('beforeend',
      ['Added to Liked Songs','Spotify can’t play this right now. If you have the file on your computer you can import it.'].map((text,at)=>
        `<div class="notistack-SnackbarContainer" style="bottom:${at ? 14 : 120}px"><div class="notistack-CollapseWrapper"><div class="notistack-Snackbar"><div role="alert" aria-live="polite"><div class="box encore-light-theme encore-layout-themes" data-encore-id="box"><div style="display:flex;gap:8px"><span data-encore-id="text">${text}</span>${at ? '' : '<button id="undo">Undo</button>'}</div></div></div></div></div></div>`).join(''));
    document.getElementById('undo').addEventListener('click',()=>window.undone++);
  });
  const look = ()=>page.evaluate(()=>[...document.querySelectorAll('.notistack-Snackbar .box')].map(card=>{
    const paint = document.createElement('canvas').getContext('2d',{willReadFrequently:true});
    const rgb = color=>{ paint.clearRect(0,0,1,1); paint.fillStyle = color; paint.fillRect(0,0,1,1); return [...paint.getImageData(0,0,1,1).data].slice(0,3); };
    const light = color=>{ const [r,g,b] = rgb(color).map(part=>(part/=255) <= .04045 ? part/12.92 : ((part+.055)/1.055)**2.4); return .2126*r+.7152*g+.0722*b; };
    const contrast = (a,b)=>{ const [low,high] = [light(a),light(b)].sort((x,y)=>x-y); return (high+.05)/(low+.05); };
    const style = getComputedStyle(card), button = card.querySelector('button'), box = card.getBoundingClientRect();
    return {back:rgb(style.backgroundColor),text:contrast(style.color,style.backgroundColor),border:rgb(style.borderTopColor),
      button:button && rgb(getComputedStyle(button).color),action:button ? contrast(getComputedStyle(button).color,style.backgroundColor) : 21,left:box.left,right:innerWidth-box.right,seen:box.height > 20};
  }));
  const plain = await look();
  for (const accent of ['','#a970ff','#ff3b30','#1ed760']) for (const black of [false,true]) {
    await page.evaluate(theme=>onlyfyTheme(theme),{black,accent});
    const cards = await look(), name = `${accent || 'no accent'}${black ? ', black' : ''}`;
    assert.equal(cards.length,2);
    for (const card of cards) {
      assert.ok(card.seen,'A message is not visible, ' + name);
      assert.ok(Math.max(...card.back) < 80,`A message is still light, ${name}: ${card.back}`);
      assert.ok(card.text > 7 && card.action > 4.5,`A message is hard to read, ${name}: ${JSON.stringify(card)}`);
      assert.ok(card.left >= 8 && card.right >= 8,`A message touches the edge, ${name}: ${JSON.stringify(card)}`);
    }
    if (accent === '#a970ff') {
      assert.notDeepEqual(cards[0].border,plain[0].border,'The border does not follow the accent color');
      assert.notDeepEqual(cards[0].button,plain[0].button,'The button does not follow the accent color');
    }
  }
  await page.locator('#undo').tap();
  assert.equal(await page.evaluate(()=>window.undone),1,'Undo in a message does nothing');
  // Like Spotify: a tap closes a message, it is gone 370 ms later, and a message that is still there is not added again.
  await page.evaluate(()=>{
    for (const old of document.querySelectorAll('.notistack-SnackbarContainer')) old.remove();
    const stack = document.createElement('div'); stack.className = 'notistack-SnackbarContainer';
    stack.style.flexDirection = 'column-reverse'; document.querySelector('main').append(stack);
    window.taps = 0;
    window.say = text=>{
      if ([...stack.children].some(item=>item.textContent === text)) return;
      const item = document.createElement('div');
      item.innerHTML = '<div class="notistack-CollapseWrapper"><div class="notistack-Snackbar"><div role="alert" aria-live="polite"><div class="box encore-light-theme"></div></div></div></div>';
      item.querySelector('.box').textContent = text;
      item.querySelector('[role="alert"]').addEventListener('click',()=>{ window.taps++; setTimeout(()=>item.remove(),370); });
      stack.append(item);
    };
    window.said = ()=>[...stack.querySelectorAll('.box')].filter(box=>box.getClientRects().length).map(box=>({text:box.textContent,bottom:box.getBoundingClientRect().bottom}));
    // What is on the screen in the first frame after a message arrives.
    window.next = text=>new Promise(done=>{ say(text); requestAnimationFrame(()=>done(said())); });
  });
  const spots = [];
  for (const text of ['One','Two','Three','Four','One']) {
    const seen = await page.evaluate(text=>next(text),text);
    assert.deepEqual(seen.map(item=>item.text),[text],'More than the newest message shows');
    spots.push(seen[0].bottom);
    if (text === 'Four') await page.waitForTimeout(500);
  }
  assert.equal(new Set(spots).size,1,'The messages do not show in the same place: ' + spots);
  await page.waitForTimeout(600);
  assert.deepEqual(await page.evaluate(()=>[said().map(item=>item.text),taps]),[['One'],4],'An old message came back or was not closed');
  // The newest one ends first: the old one must not return.
  assert.deepEqual(await page.evaluate(async()=>{
    document.body.insertAdjacentHTML('beforeend','<div role="menu" id="open-menu" style="position:fixed;top:0;left:0;width:200px;height:200px"><button role="menuitem">Item</button></div>');
    await new Promise(done=>setTimeout(done,500));
    const seen = await next('With a menu');
    document.querySelector('.notistack-SnackbarContainer').lastElementChild.remove();
    await new Promise(requestAnimationFrame);
    const after = said().length, tapped = taps;
    document.getElementById('open-menu').remove();
    return [seen.map(item=>item.text),after,tapped];
  }),[['With a menu'],0,4],'A message beside an open menu tapped the page, or an old one came back');
  await page.close();
  console.log('PASS: Spotify’s messages at the bottom match OnlyFy and its accent color, stay readable, and show one at a time in one place.');
}

// Spotify's menus and pop-ups move in when they open, once, and end exactly
// where they were placed before they were animated.
async function testSleepTimerAndSwipes(browser) {
  const page = await browser.newPage({viewport:{width:390,height:844},hasTouch:true,isMobile:true});
  page.setDefaultTimeout(4000);
  await page.route('https://open.spotify.com/**',r=>r.fulfill({contentType:'text/html',body:fixture}));
  await page.goto('https://open.spotify.com/');
  await page.evaluate(()=>{
    window.sent = []; window.clicks = [];
    window.browser = {storage:{local:{get:async()=>({onlyfyMobileLayout:true})}},
      runtime:{connectNative:()=>({onMessage:{addListener:callback=>window.phoneMessage=callback},onDisconnect:{addListener:()=>{}},
        postMessage:message=>{ if (message.sleepTimer) window.sent.push(message.sleepTimer); }})}};
    window.prompt = ()=>null;
    document.addEventListener('click',event=>{ const id = event.target.closest('button')?.dataset.testid; if (id) window.clicks.push(id); },true);
    const pane = document.getElementById('lyrics-cinema'), button = document.querySelector('[data-testid="lyrics-button"]');
    button.addEventListener('click',()=>{ pane.hidden = !pane.hidden; button.setAttribute('aria-pressed',String(!pane.hidden)); });
  });
  await page.addStyleTag({path:dir+'dark.css'});
  await page.addScriptTag({path:dir+'accent.js'});
  await page.addScriptTag({path:dir+'spotify-labels.js'});
  await page.addScriptTag({path:dir+'mobile-layout.js'});
  const cast = await page.context().newCDPSession(page);
  // A real finger: the page may scroll, and a click may follow.
  const drag = async (from,to,{steps=8,pause=40,fingers=1}={})=>{
    const points = (x,y)=>Array.from({length:fingers},(_,id)=>({x:x+id*40,y,id}));
    await cast.send('Input.dispatchTouchEvent',{type:'touchStart',touchPoints:points(...from)});
    for (let i=1;i<=steps;i++) {
      await page.waitForTimeout(pause);
      await cast.send('Input.dispatchTouchEvent',{type:'touchMove',touchPoints:points(from[0]+(to[0]-from[0])*i/steps,from[1]+(to[1]-from[1])*i/steps)});
    }
    await cast.send('Input.dispatchTouchEvent',{type:'touchEnd',touchPoints:[]});
    await page.waitForTimeout(80);
  };
  const clicks = ()=>page.evaluate(()=>window.clicks.splice(0));
  const open = page.getByRole('button',{name:'Open Now Playing'});
  const full = page.locator('[data-onlyfy-now-playing]');
  await open.waitFor();

  // The small player is not swiped: that changed songs by accident.
  const track = await page.locator('#track').boundingBox(), y = track.y+track.height/2;
  await drag([250,y],[100,y]);
  await drag([100,y],[250,y]);
  assert.ok((await clicks()).every(id=>!id.includes('skip')),'Swiping the small player changed the song');
  assert.equal(await full.count(),0,'A swipe opened the full player');

  // The big cover: it follows the finger, then the other song's cover comes in from the opposite side.
  await page.evaluate(()=>{
    const link = document.querySelector('[data-testid="context-item-link"]'), names = ['Song A','Song B','Song C'];
    window.song = 1; window.answer = 0;
    const show = ()=>{ link.textContent = names[window.song]; };
    const position = document.querySelector('[data-testid="playback-position"]') ||
      document.querySelector('[data-testid="now-playing-bar"]').appendChild(Object.assign(document.createElement('span'),{}));
    position.dataset.testid = 'playback-position'; position.textContent = '0:01'; window.position = position;
    show();
    document.querySelector('[data-testid="control-button-skip-forward"]').addEventListener('click',()=>setTimeout(()=>{ window.song = Math.min(2,window.song+1); show(); },window.answer));
    document.querySelector('[data-testid="control-button-skip-back"]').addEventListener('click',()=>setTimeout(()=>{
      if (position.textContent === '1:23') position.textContent = '0:00';
      else { window.song = Math.max(0,window.song-1); show(); }
    },window.answer));
  });
  await open.tap();
  await playerSettled(page);
  await clicks();
  const art = page.locator('[data-onlyfy-now-playing-art]'), title = page.locator('[data-onlyfy-now-playing-title]');
  const settled = ()=>page.waitForFunction(()=>{ const art = document.querySelector('[data-onlyfy-now-playing-art]'); return art && !art.style.translate && !art.getAnimations().length; });
  const place = await art.boundingBox(), middle = place.y+place.height/2;
  await cast.send('Input.dispatchTouchEvent',{type:'touchStart',touchPoints:[{x:200,y:middle}]});
  for (const x of [180,150,130]) await cast.send('Input.dispatchTouchEvent',{type:'touchMove',touchPoints:[{x,y:middle}]});
  await page.waitForFunction(()=>document.querySelector('[data-onlyfy-now-playing-art]').style.translate === '-70px');
  await cast.send('Input.dispatchTouchEvent',{type:'touchCancel',touchPoints:[]});
  await settled();
  assert.deepEqual(await clicks(),[],'An interrupted swipe changed the song');
  for (const [from,to,name,pressed] of [[300,140,'Song C','control-button-skip-forward'],[120,280,'Song B','control-button-skip-back']]) {
    await page.evaluate(()=>{ window.answer = 300; });
    await drag([from,middle],[to,middle+10]);
    await settled();
    assert.deepEqual(await clicks(),[pressed]);
    assert.equal(await title.textContent(),name);
    assert.ok(Math.abs((await art.boundingBox()).x-place.x)<1,'The cover did not come back to its place');
  }
  // Late in a song Spotify's Previous only restarts it, so it takes a second press.
  await page.evaluate(()=>{ window.position.textContent = '1:23'; });
  await drag([120,middle],[280,middle]);
  await settled();
  assert.deepEqual(await clicks(),['control-button-skip-back','control-button-skip-back']);
  assert.equal(await title.textContent(),'Song A');
  // Too short, slanted, two fingers, or beside the cover.
  await drag([200,middle],[150,middle]);
  await settled();
  await drag([200,middle],[150,middle-120]);
  await drag([200,middle],[90,middle],{fingers:2});
  const words = await title.boundingBox();
  await drag([300,words.y+words.height/2],[120,words.y+words.height/2]);
  await settled();
  assert.deepEqual(await clicks(),[],'A short, slanted or two-finger movement, or one beside the cover, changed the song');
  // Closing in the middle of a change leaves nothing behind.
  await drag([300,middle],[140,middle]);
  await page.getByRole('button',{name:'Close Now Playing'}).tap();
  await full.waitFor({state:'detached'});
  await open.waitFor();

  // The full player closes downwards only.
  await open.tap();
  await playerSettled(page);
  await clicks();
  await drag([200,300],[200,340]);
  await drag([200,500],[200,350]);
  assert.equal(await full.count(),1,'The full player closed without a swipe down');
  assert.deepEqual(await clicks(),[]);

  // The sleep timer sits right before the three dots.
  const sleep = page.locator('[data-onlyfy-sleep-timer]'), dots = page.locator('[data-onlyfy-player-song-menu]');
  const [a,b,close] = await Promise.all([sleep,dots,page.locator('[data-onlyfy-now-playing-header]>button').first()].map(part=>part.boundingBox()));
  assert.ok(Math.abs(a.y-b.y)<1 && a.x+a.width<=b.x && b.x-a.x-a.width<=20 && close.x+close.width<a.x && b.x+b.width<=390 && a.width>=44 && a.height>=44,
    'Sleep timer is not left of the three dots: ' + JSON.stringify([close,a,b]));
  const items = ()=>page.locator('[role=menu][aria-label="Sleep timer"] [role=menuitem]').evaluateAll(all=>all.map(el=>el.getAttribute('aria-label') || el.textContent));
  const status = ()=>page.locator('[data-onlyfy-sleep="status"]').textContent();
  const choose = async name=>{ await sleep.tap(); await page.getByRole('menuitem',{name}).tap(); };
  await sleep.tap();
  const choices = ['Start timer','Stop when this song ends'];
  assert.deepEqual(await items(),choices);
  assert.equal(await status(),'Choose when the music stops');
  const settledMenu = ()=>page.waitForFunction(()=>{ const menu = document.querySelector('[data-onlyfy-sleep-menu][data-onlyfy-menu-sheet]'); return menu && !menu.getAnimations().length; });
  await settledMenu();
  const look = await page.locator('[data-onlyfy-sleep-menu]').evaluate(menu=>{
    const box = el=>el.getBoundingClientRect(), sheet = box(menu), buttons = [...menu.querySelectorAll('button')].map(box), wheels = [...menu.querySelectorAll('[role=spinbutton]')].map(box);
    return {whole:sheet.left >= 0 && sheet.right <= innerWidth && sheet.top >= 0 && sheet.bottom <= innerHeight && menu.scrollHeight <= menu.clientHeight+1 && menu.scrollWidth <= menu.clientWidth+1,
      wheels:wheels.length === 2 && wheels[0].top === wheels[1].top && wheels[0].right <= wheels[1].left && Math.abs(wheels[0].width-wheels[1].width) < 1 && wheels[0].bottom <= buttons[0].top,
      big:buttons.every(b=>b.height >= 48 && b.width >= 200)};
  });
  assert.deepEqual(look,{whole:true,wheels:true,big:true});
  const wheel = name=>page.getByRole('spinbutton',{name});
  // What the wheels say, and the numbers that really stand in the middle.
  const time = ()=>page.locator('[data-onlyfy-sleep-menu] [role=spinbutton]').evaluateAll(wheels=>wheels.map(el=>{
    const b = el.getBoundingClientRect(), shown = [...el.children].find(row=>{ const r = row.getBoundingClientRect(); return Math.abs(r.top+r.height/2-b.top-b.height/2) < 2; });
    if (Number(shown?.textContent) !== Number(el.getAttribute('aria-valuenow')) || !shown.hasAttribute('data-onlyfy-chosen')) throw new Error(`Wheel shows ${shown?.textContent}, says ${el.getAttribute('aria-valuenow')}`);
    return Number(shown.textContent);
  }));
  const still = name=>wheel(name).evaluate(el=>new Promise(done=>{ let last = -1, same = 0; const look = ()=>{ same = el.scrollTop === last ? same+1 : 0; last = el.scrollTop; same > 12 ? done() : requestAnimationFrame(look); }; look(); }));
  const turn = async (name,rows)=>{
    const b = await wheel(name).boundingBox(), x = b.x+b.width/2, y = b.y+b.height/2;
    await cast.send('Input.dispatchTouchEvent',{type:'touchStart',touchPoints:[{x,y}]});
    const far = -rows*48, steps = 20;
    for (let i=1;i<=steps;i++) { await cast.send('Input.dispatchTouchEvent',{type:'touchMove',touchPoints:[{x,y:y+far*i/steps}]}); await page.waitForTimeout(16); }
    await page.waitForTimeout(120);
    await cast.send('Input.dispatchTouchEvent',{type:'touchEnd',touchPoints:[]});
    await still(name);
  };
  assert.deepEqual(await time(),[0,30]);
  if (process.env.SHOTS) { await page.waitForTimeout(400); await page.screenshot({path:'phone-screens/sleep-menu.png'}); }
  // A finger turns one wheel, which stops on a number and leaves the player and the other wheel alone.
  await turn('Hours',2);
  const [turned,rest] = await time();
  assert.ok(turned >= 1 && turned <= 3 && rest === 30,'The hour wheel did not follow the finger: ' + [turned,rest]);
  await turn('Minutes',-3);
  const [kept,fewer] = await time();
  assert.ok(kept === turned && fewer >= 26 && fewer <= 28,'The minute wheel did not follow the finger: ' + [kept,fewer]);
  assert.equal(await full.count(),1,'Turning a wheel closed the player');
  // The keys give any time; the minutes go round.
  const press = async (name,key,times)=>{ await wheel(name).focus(); for (let i=0;i<times;i++) await page.keyboard.press(key); };
  await press('Hours','ArrowDown',turned);
  await press('Minutes','ArrowDown',fewer);
  assert.deepEqual(await time(),[0,0]);
  const start = page.getByRole('menuitem',{name:'Start timer'});
  assert.ok(await start.isDisabled(),'A timer of no time can be started');
  await press('Minutes','ArrowDown',1);
  assert.deepEqual(await time(),[0,59]);
  await press('Minutes','ArrowUp',20);
  await press('Hours','ArrowUp',1);
  assert.deepEqual(await time(),[1,19]);
  // Round and round never comes to an end.
  await wheel('Minutes').evaluate(el=>el.scrollTo({top:0}));
  await still('Minutes');
  await page.waitForFunction(()=>document.querySelectorAll('[role=spinbutton]')[1].scrollTop > 48*60);
  assert.deepEqual(await time(),[1,0]);
  await press('Minutes','ArrowUp',19);
  await start.tap();
  assert.deepEqual(await page.evaluate(()=>window.sent.splice(0)),[{minutes:79}]);
  // It remembers, and 24 hours is the longest.
  await sleep.tap();
  await settledMenu();
  assert.deepEqual(await time(),[1,19]);
  await press('Hours','ArrowUp',30);
  assert.deepEqual(await time(),[24,0]);
  await press('Minutes','ArrowUp',3);
  assert.deepEqual(await time(),[24,0],'More than 24 hours');
  // Also when the minutes were still turning.
  await wheel('Minutes').evaluate(el=>{ el.scrollTop -= 48; });
  await still('Minutes');
  assert.deepEqual(await time(),[24,0],'The locked minutes moved');
  await start.tap();
  assert.deepEqual(await page.evaluate(()=>window.sent.splice(0)),[{minutes:1440}]);
  await sleep.tap();
  await settledMenu();
  await press('Hours','ArrowDown',24);
  await press('Minutes','ArrowUp',1);
  assert.deepEqual(await time(),[0,1],'The minutes stayed locked');
  await sleep.tap();
  assert.deepEqual(await items(),[],'A second tap should close the sleep menu');
  await sleep.tap();
  await page.touchscreen.tap(60,300);
  assert.deepEqual(await items(),[],'A tap elsewhere should close the sleep menu');
  assert.equal(await full.count(),1);
  await choose('Stop when this song ends');
  assert.deepEqual(await page.evaluate(()=>window.sent.splice(0)),[{song:true}]);
  const color = ()=>sleep.evaluate(el=>getComputedStyle(el).color);
  const off = await color();
  await page.evaluate(()=>window.phoneMessage({type:'sleepTimer',song:false,left:14.5*60000}));
  assert.notEqual(await color(),off,'A running timer should be visible');
  await sleep.tap();
  assert.equal(await status(),'Music stops in 15 min');
  for (const [left,words] of [[60,'1 h'],[78.5,'1 h 19 min'],[1440,'24 h']]) {
    await sleep.tap();
    await page.evaluate(left=>window.phoneMessage({type:'sleepTimer',song:false,left:left*60000}),left);
    await sleep.tap();
    assert.equal(await status(),'Music stops in ' + words);
  }
  if (process.env.SHOTS) { await page.waitForTimeout(400); await page.screenshot({path:'phone-screens/sleep-on.png'}); }
  await sleep.tap();
  await choose('Turn off timer');
  assert.deepEqual(await page.evaluate(()=>window.sent.splice(0)),[{}]);
  await page.evaluate(()=>window.phoneMessage({type:'sleepTimer',song:true,left:0}));
  await sleep.tap();
  assert.equal((await items()).at(-1),'Turn off timer');
  assert.equal(await status(),'Music stops when this song ends');
  await sleep.tap();
  await page.evaluate(()=>window.phoneMessage({type:'sleepTimer',song:false,left:0}));
  assert.equal(await color(),off);
  // After a restart the app tells which time was used last; nonsense changes nothing.
  for (const [last,shown] of [[95,[1,35]],[0,[1,35]],[1441,[1,35]],['45',[1,35]],[1440,[24,0]],[45,[0,45]]]) {
    await page.evaluate(last=>window.phoneMessage({type:'sleepTimer',song:false,left:0,last}),last);
    await sleep.tap();
    await settledMenu();
    assert.deepEqual(await time(),shown,'The menu did not open with the last time: ' + last);
    await sleep.tap();
  }

  await drag([200,300],[205,440]);
  await full.waitFor({state:'detached'});
  await open.waitFor();
  assert.equal(await sleep.count(),0,'The sleep button stayed behind');

  // Lyrics: scrolling back up is not closing; at the top, or from the upper edge, it is.
  const lyrics = page.locator('[data-testid="lyrics-button"]'), pane = page.locator('[data-onlyfy-player-pane="lyrics"]');
  const opened = async ()=>{ await lyrics.tap(); await pane.waitFor(); await page.waitForFunction(()=>!document.querySelector('[data-onlyfy-opening]')); return pane.boundingBox(); };
  let box = await opened();
  const scroll = top=>page.evaluate(top=>{
    const line = document.querySelector('[data-testid="lyrics-line"]');
    for (let el=line;el;el=el.parentElement) if (el.scrollHeight>el.clientHeight+100 && /auto|scroll/.test(getComputedStyle(el).overflowY)) { el.scrollTop = top; return el.scrollTop; }
    return -1;
  },top);
  assert.equal(await scroll(400),400);
  await drag([200,box.y+200],[200,box.y+340]);
  assert.equal(await pane.count(),1,'Scrolling the lyrics closed them');
  await scroll(400);
  await drag([200,box.y+30],[200,box.y+170]);
  await pane.waitFor({state:'detached'});
  box = await opened();
  await scroll(0);
  await drag([200,box.y+200],[200,box.y+340]);
  await pane.waitFor({state:'detached'});

  // The normal page is left alone.
  await clicks();
  await drag([200,300],[200,450]);
  await drag([300,300],[120,300]);
  assert.deepEqual(await clicks(),[]);
  await page.close();
  console.log('PASS: the sleep timer menu next to the three dots, and swipes that change the song on the big cover or close the player and lyrics.');
}

// The sleep timer's fade, and OnlyFy's own words in another language.
async function testFadeAndLanguage(browser) {
  const page = await browser.newPage({viewport:{width:360,height:640},hasTouch:true,isMobile:true});
  page.setDefaultTimeout(4000);
  await page.route('https://open.spotify.com/**',r=>r.fulfill({contentType:'text/html',body:fixture.replace('<!doctype html>','<!doctype html><html lang="pt-PT">')}));
  await page.goto('https://open.spotify.com/');
  await page.evaluate(()=>{
    window.languages = [];
    window.browser = {storage:{local:{get:async()=>({onlyfyMobileLayout:true})}},
      runtime:{connectNative:()=>({onMessage:{addListener:callback=>window.phoneMessage=callback},onDisconnect:{addListener:()=>{}},
        postMessage:message=>{ if (message.language) window.languages.push(message.language); if (message.searchFocused) window.searchFocused = (window.searchFocused || 0)+1; }})}};
    window.prompt = ()=>null;
  });
  await page.addStyleTag({path:dir+'dark.css'});
  await page.addScriptTag({path:dir+'accent.js'});
  await page.addScriptTag({path:dir+'spotify-labels.js'});
  await page.addScriptTag({path:dir+'mobile-layout.js'});
  await page.getByRole('button',{name:'Open Now Playing'}).waitFor();

  // The app icon's shortcuts open a page or the library without loading Spotify again.
  await page.evaluate(()=>{ window.stays = true; window.phoneMessage({openLibrary:true}); });
  await page.waitForFunction(()=>document.documentElement.classList.contains('onlyfy-library-open'));
  await page.evaluate(()=>{ window.addEventListener('popstate',()=>{ window.moved = location.pathname; }); window.phoneMessage({openPage:'/search'}); });
  await page.waitForFunction(()=>window.stays && window.moved === '/search' && !document.documentElement.classList.contains('onlyfy-library-open'));

  // The Search shortcut also puts the cursor in the field, once, and the app then opens the keyboard.
  const field = ()=>page.evaluate(()=>document.activeElement?.matches('[data-testid="search-input"]') === true);
  assert.equal(await field(),false,'A page that is opened must not take the cursor');
  await page.evaluate(()=>{
    window.phoneMessage({phoneSurface:true,openSearch:true});
    // Spotify shows the field a little later.
    setTimeout(()=>document.querySelector('#global-nav-bar').insertAdjacentHTML('beforeend','<form role="search"><input data-testid="search-input" placeholder="Search"></form>'),500);
  });
  await page.waitForFunction(()=>window.stays && window.searchFocused === 1);
  assert.equal(await field(),true,'Search is not ready to type');
  await page.waitForTimeout(2300);
  await page.evaluate(()=>{ document.activeElement.blur(); document.body.append(document.createElement('i')); });
  await page.waitForTimeout(400);
  assert.equal(await field(),false,'Search took the cursor back');
  assert.equal(await page.evaluate(()=>window.searchFocused),1);
  await page.evaluate(()=>document.querySelector('form[role="search"]:has([data-testid="search-input"])').remove());

  // The black theme and the accent color.
  const colors = theme=>page.evaluate(theme=>{
    document.documentElement.classList.add('encore-dark-theme');
    window.phoneMessage({type:'theme',...theme});
    const style = getComputedStyle(document.documentElement);
    return ['--background-base','--text-bright-accent','--of-accent'].map(name=>style.getPropertyValue(name).trim());
  },theme);
  assert.deepEqual(await colors({black:false,accent:''}),['','',''],'Spotify should keep its own colors');
  assert.deepEqual(await colors({black:true,accent:'#a970ff'}),['#000','#a970ff','#a970ff']);
  assert.deepEqual(await colors({black:false,accent:'red;}'}),['','',''],'The colors did not go back to normal');
  await page.evaluate(()=>document.documentElement.classList.remove('encore-dark-theme'));

  // Spotify's own player is not part of the page, so one of these is not either.
  const levels = await page.evaluate(async ()=>{
    const loud = document.createElement('audio'), own = new Audio(), late = new Audio(), result = [];
    document.body.append(loud);
    loud.play().catch(()=>{});
    own.volume = .8;
    own.play().catch(()=>{});
    const read = ()=>result.push([loud,own,late].map(media=>Math.round(media.volume*1000)/1000));
    const fade = async level=>{ window.phoneMessage({type:'volume',level}); await new Promise(done=>setTimeout(done,150)); read(); };
    await fade(.5);
    late.play().catch(()=>{});
    read();
    await fade(.25);
    await fade(0);
    await fade(1);
    return result;
  });
  assert.deepEqual(levels,[[.5,.4,1],[.5,.4,.5],[.25,.2,.25],[0,0,0],[1,.8,1]],'The fade is wrong or did not end');

  assert.deepEqual(await page.evaluate(()=>window.languages),['pt-PT'],'The language of Spotify was not reported once');
  await page.evaluate(()=>{ document.documentElement.lang = 'de'; });
  await page.waitForFunction(()=>window.languages.at(-1) === 'de');
  const folder = path.join(__dirname,'../app/src/main/assets/languages');
  for (const file of fs.readdirSync(folder)) {
    const language = file.replace('.json',''), words = JSON.parse(fs.readFileSync(path.join(folder,file),'utf8')).page;
    // The smallest phones too.
    await page.setViewportSize({width:320,height:568});
    await page.evaluate(texts=>window.phoneMessage({type:'texts',texts}),words);
    await page.getByRole('button',{name:words['Open Now Playing'],exact:true}).tap();
    await playerSettled(page);
    const sleep = page.getByRole('button',{name:words['Sleep timer'],exact:true});
    await page.evaluate(()=>window.phoneMessage({type:'sleepTimer',song:true,left:0}));
    await page.getByRole('button',{name:words['Sleep timer, on until this song ends'],exact:true}).tap();
    const menu = page.locator('[data-onlyfy-sleep-menu][data-onlyfy-menu-sheet]');
    await menu.waitFor();
    await page.waitForFunction(()=>!document.querySelector('[data-onlyfy-sleep-menu]').getAnimations().length);
    assert.equal(await menu.locator('[data-onlyfy-sleep="status"]').textContent(),words['Music stops when this song ends']);
    // Longer words must fit too.
    const cut = await menu.evaluate(menu=>[menu,...menu.querySelectorAll('*')].filter(el=>!el.closest('svg') && el.scrollWidth > el.clientWidth+1 && getComputedStyle(el).display !== 'inline').map(el=>el.textContent));
    assert.deepEqual(cut,[],'Words are cut off in ' + language);
    assert.equal(await menu.evaluate(menu=>getComputedStyle(menu).direction),/^(ar|he)$/.test(language) ? 'rtl' : 'ltr');
    const sheet = await menu.boundingBox();
    assert.ok(sheet.x >= 0 && sheet.x+sheet.width <= 320 && sheet.y >= 0 && sheet.y+sheet.height <= 568,'The sleep menu leaves the screen in ' + language);
    if (process.env.SHOTS) { await page.waitForTimeout(300); await page.screenshot({path:`phone-screens/sleep-${language}.png`}); }
    await page.getByRole('menuitem',{name:words['Turn off timer'],exact:true}).tap();
    await page.evaluate(()=>window.phoneMessage({type:'sleepTimer',song:false,left:0}));
    await sleep.waitFor();
    // A change while the player is open is seen at once.
    await page.evaluate(()=>window.phoneMessage({type:'texts',texts:{}}));
    await page.getByRole('button',{name:'Sleep timer',exact:true}).waitFor();
    await page.getByRole('button',{name:'Close Now Playing',exact:true}).tap();
    await page.locator('[data-onlyfy-now-playing]').waitFor({state:'detached'});
  }
  await page.close();
  console.log('PASS: the sleep timer fade and the return to each own volume, and OnlyFy in the language of Spotify.');
}

// Spotify colours the strip behind All, Music, Podcasts like a cover while the home page scrolls.
async function testHomeStrip(browser) {
  const page = await browser.newPage({viewport:{width:390,height:844},hasTouch:true,isMobile:true});
  const strip = `<div class="new-name" style="position:sticky;top:0;z-index:1;padding-top:8px"><div class="other-name tint" style="--background-base:rgb(72, 40, 88);opacity:.6;position:absolute;inset:0"></div><div class="contentSpacing"><button>All</button><button>Music</button></div></div>
    <div class="card"><div class="art" style="--background-base:rgb(1, 2, 3);height:20px"></div><span>Card</span></div>`;
  await page.route('https://open.spotify.com/**',r=>r.fulfill({contentType:'text/html',body:fixture.replace(/(<div data-testid="home-page"[^>]*>)/,'$1' + strip)}));
  await page.goto('https://open.spotify.com/');
  // As Spotify's own style sheet does it.
  await page.addStyleTag({content:'.tint,.art{background-color:var(--background-base)}.tint:after{content:"";position:absolute;inset:0;background:#0009}'});
  const look = ()=>page.locator('.tint').evaluate(el=>[getComputedStyle(el).backgroundColor,getComputedStyle(el,'::after').content]);
  assert.deepEqual(await look(),['rgb(72, 40, 88)','""']);
  await page.addStyleTag({content:'.tint{transition:background 1s}'});
  await page.addStyleTag({path:dir+'dark.css'});
  await page.evaluate(()=>{ window.browser = {storage:{local:{get:async()=>({onlyfyMobileLayout:true})}}}; });
  await page.addScriptTag({path:dir+'accent.js'});
  await page.addScriptTag({path:dir+'spotify-labels.js'});
  await page.addScriptTag({path:dir+'mobile-layout.js'});
  await page.waitForFunction(()=>document.documentElement.classList.contains('onlyfy-mobile-layout'));
  for (const color of ['rgb(72, 40, 88)','rgb(200, 30, 30)']) {
    await page.locator('.tint').evaluate((el,color)=>el.style.setProperty('--background-base',color),color);
    assert.deepEqual(await look(),['rgb(18, 18, 18)','none'],'The strip of the home page changed its colour');
  }
  assert.equal(await page.locator('.art').evaluate(el=>getComputedStyle(el).backgroundColor),'rgb(1, 2, 3)','A cover on the home page lost its colour');
  await page.close();
  console.log('PASS: the strip at the top of the home page keeps its colour.');
}

async function testMenuAnimation(browser) {
  const page = await browser.newPage({viewport:{width:390,height:844},hasTouch:true,isMobile:true});
  page.setDefaultTimeout(4000);
  await page.route('https://open.spotify.com/**',r=>r.fulfill({contentType:'text/html',body:
    '<!doctype html><meta name="viewport" content="width=device-width"><body style="margin:0;background:#121212;color:white;font:16px system-ui"><main id="main-view"><h1>Playlist</h1></main>'}));
  await page.goto('https://open.spotify.com/');
  await page.evaluate(()=>{
    window.browser = {storage:{local:{get:async()=>({onlyfyMobileLayout:true})}},
      runtime:{connectNative:()=>({onMessage:{addListener:callback=>window.phoneMessage=callback},onDisconnect:{addListener:()=>{}},postMessage:()=>{}})}};
    window.prompt = ()=>null;
    window.motions = [];
    window.hold = true;
    const animate = Element.prototype.animate;
    Element.prototype.animate = function(...args) {
      const motion = animate.apply(this,args);
      if (window.hold) motion.pause();
      window.motions.push(motion);
      return motion;
    };
    window.at = part=>window.motions.forEach(motion=>{ if (motion.playState !== 'idle') motion.currentTime = 220*part; });
    window.end = ()=>window.motions.forEach(motion=>{ if (motion.playState !== 'idle') motion.finish(); });
    window.items = names=>names.map(name=>`<button role="menuitem" style="display:block">${name}</button>`).join('');
    window.add = html=>{ window.motions = []; document.body.insertAdjacentHTML('beforeend',html); };
  });
  await page.addStyleTag({path:dir+'dark.css'});
  await page.addScriptTag({path:dir+'accent.js'});
  await page.addScriptTag({path:dir+'spotify-labels.js'});
  await page.addScriptTag({path:dir+'mobile-layout.js'});
  await page.waitForFunction(()=>document.documentElement.classList.contains('onlyfy-mobile-layout') && window.phoneMessage);
  const frames = ()=>page.evaluate(()=>new Promise(done=>requestAnimationFrame(()=>requestAnimationFrame(done))));
  const shot = async name=>{ if (process.env.SHOTS) await page.screenshot({path:'phone-screens/menu-' + name + '.png'}); };
  const count = ()=>page.evaluate(()=>window.motions.length);
  const box = id=>page.evaluate(id=>{ const {x,y,width,height} = document.getElementById(id).getBoundingClientRect(); return [x,y,width,height]; },id);
  const same = (a,b,message)=>a.forEach((value,i)=>assert.ok(Math.abs(value-b[i])<1.5,message + ': ' + a + ' instead of ' + b));
  const opens = async (id,html,kind,motions=1)=>{
    await page.evaluate(html=>window.add(html),html);
    await page.waitForFunction(([id,kind])=>document.getElementById(id).getAttribute('data-onlyfy-opening')===kind,[id,kind]);
    await page.evaluate(()=>window.at(0));
    const start = await box(id);
    await page.evaluate(()=>window.at(.3));
    await shot(id + '-0.3');
    await page.evaluate(()=>window.at(.999));
    const end = await box(id);
    await page.evaluate(()=>window.end());
    await page.waitForFunction(()=>!document.querySelector('[data-onlyfy-opening]'));
    await frames();
    same(await box(id),end,id + ' jumped when its movement ended');
    await shot(id);
    // Anything Spotify does to an open menu must not start it again.
    await page.evaluate(id=>document.getElementById(id).setAttribute('aria-label','Changed'),id);
    await page.waitForTimeout(200);
    assert.equal(await count(),motions,id + ' moved more than once');
    return {start,end};
  };
  const menu = (id,names)=>`<div id="${id}" role="menu" style="position:absolute;left:200px;top:300px;width:200px">` +
    names.map(name=>`<button role="menuitem" style="display:block">${name}</button>`).join('') + '</div>';

  const sheet = await opens('sheet',menu('sheet',['Add to playlist','Share','Go to artist']),'sheet');
  assert.ok(sheet.start[1]>=843,'The menu should rise from below the screen');
  assert.ok(Math.abs(sheet.end[1]+sheet.end[3]-836)<2,'The menu should end at the bottom');

  // A redrawn menu is already open.
  await page.evaluate(html=>{ window.motions = []; document.getElementById('sheet').outerHTML = html; },menu('sheet',['Share','Go to artist']));
  await page.waitForFunction(()=>document.getElementById('sheet').hasAttribute('data-onlyfy-menu-sheet'));
  assert.equal(await count(),0,'A redrawn menu opened again');

  // A submenu comes in from the side, over the menu it belongs to.
  await page.locator('#sheet button').first().tap();
  const sub = await opens('sub',menu('sub',['Copy link','Embed']),'submenu');
  assert.ok(Math.abs(sub.start[0]-sub.end[0]-24)<2 && Math.abs(sub.start[1]-sub.end[1])<2);
  await page.evaluate(()=>{ window.motions = []; });
  await page.getByRole('button',{name:'‹ Back'}).tap();
  await page.waitForFunction(()=>!document.getElementById('sheet').hasAttribute('data-onlyfy-menu-covered'));
  assert.equal(await count(),0,'Going back opened the menu again');
  await page.evaluate(()=>{ document.getElementById('sub').remove(); document.getElementById('sheet').remove(); });
  await frames();

  const centered = ({start,end},message)=>{
    assert.ok(start[2]<end[2],message + ' should grow');
    for (const i of [0,1]) assert.ok(Math.abs(start[i]+start[i+2]/2-end[i]-end[i+2]/2)<1.5,message + ' should grow around its middle');
  };
  centered(await opens('confirm','<div id="confirm"><h2>Clear queue?</h2><p>You cannot undo this.</p><div><button>Cancel</button><button>Clear</button></div></div>','card'),'The confirmation');
  await page.evaluate(()=>document.getElementById('confirm').remove());
  centered(await opens('panel','<div id="modal" role="dialog" aria-modal="true" style="position:fixed;inset:0;background:#0008"><section id="panel" style="position:absolute;left:50%;top:50%;transform:translate(-50%,-50%);width:320px;background:#333"><h2>Edit details</h2><input><button>Save</button></section></div>','card'),'The dialog');
  await page.evaluate(()=>document.getElementById('modal').remove());
  await frames();

  // Spotify draws the list of the playlist picker outside of its panel; they move as one.
  const picker = '<div id="picker"><h2>Add to playlist</h2><input placeholder="Find a playlist" aria-controls="lists"><div><button>Cancel</button></div></div>' +
    '<div id="lists" role="listbox">' + Array.from({length:8},(_,i)=>`<div role="option" style="height:48px">Playlist ${i}</div>`).join('') + '</div>';
  await page.evaluate(html=>window.add(html),picker);
  await page.waitForFunction(()=>document.getElementById('lists').hasAttribute('data-onlyfy-opening'));
  const distance = async()=>(await box('lists'))[1]-(await box('picker'))[1];
  await page.evaluate(()=>window.at(.2));
  const moving = await distance();
  await shot('picker-0.2');
  await page.evaluate(()=>window.end());
  await page.waitForFunction(()=>!document.querySelector('[data-onlyfy-opening]'));
  await frames();
  assert.ok(Math.abs(moving-await distance())<2,'The list of playlists left its panel');
  await shot('picker');
  await page.evaluate(()=>['picker','lists'].forEach(id=>document.getElementById(id).remove()));
  await frames();

  // By itself the movement ends; switched off or reduced, there is none.
  await page.evaluate(html=>{ window.hold = false; window.add(html); },menu('real',['Share']));
  await page.waitForFunction(()=>window.motions.length===1 && !document.querySelector('[data-onlyfy-opening]'));
  const instant = async message=>{
    await page.evaluate(html=>{ document.getElementById('real')?.remove(); window.add(html); },menu('real',['Share']));
    await page.waitForFunction(()=>document.getElementById('real').hasAttribute('data-onlyfy-menu-sheet'));
    await frames();
    assert.equal(await count(),0,message);
  };
  await page.evaluate(()=>{ document.getElementById('real').remove(); });
  await frames();
  await page.evaluate(()=>window.phoneMessage({type:'playerAnimation',enabled:false}));
  await instant('A menu moved with animations switched off');
  await page.evaluate(()=>{ document.getElementById('real').remove(); window.phoneMessage({type:'playerAnimation',enabled:true}); });
  await frames();
  await page.emulateMedia({reducedMotion:'reduce'});
  await instant('A menu moved although animations are reduced');
  await page.close();
  console.log('PASS: Spotify menus, submenus, pop-ups and the playlist picker move in once when they open, and can be switched off.');
}

async function testPaneAnimation(browser) {
  const page = await browser.newPage({viewport:{width:390,height:844},hasTouch:true,isMobile:true});
  page.setDefaultTimeout(4000);
  await page.route('https://open.spotify.com/**',r=>r.fulfill({contentType:'text/html',body:`<!doctype html><meta name="viewport" content="width=device-width">
    <style>body{margin:0;background:#121212;color:white;font:16px system-ui}
    #shell{display:grid;height:100vh;grid-template:"global-nav global-nav global-nav" 56px "left-sidebar main-view right-sidebar" 1fr "now-playing-bar now-playing-bar now-playing-bar" 140px / 0 1fr 0}
    #main-view{grid-area:main-view;overflow:auto}footer{grid-area:now-playing-bar;background:#000}#rail{grid-area:right-sidebar}
    #lyrics-cinema{grid-area:1/2/4/-1;background:#174d58}[hidden]{display:none!important}</style>
    <div data-testid="root"><div id="shell"><nav id="global-nav-bar">Nav</nav><main id="main-view"><h1>Playlist</h1></main><div id="rail"></div>
    <footer class="Root__now-playing-bar"><div data-testid="now-playing-bar"><button data-testid="lyrics-button" aria-label="Lyrics" aria-pressed="false">L</button><button data-testid="control-button-queue" aria-label="Queue" aria-pressed="false">Q</button></div></footer></div></div>`}));
  await page.goto('https://open.spotify.com/');
  await page.evaluate(()=>{
    window.browser = {storage:{local:{get:async()=>({onlyfyMobileLayout:true})}},
      runtime:{connectNative:()=>({onMessage:{addListener:callback=>window.phoneMessage=callback},onDisconnect:{addListener:()=>{}},postMessage:()=>{}})}};
    window.prompt = ()=>null;
    window.motions = [];
    window.hold = true;
    const animate = Element.prototype.animate;
    Element.prototype.animate = function(...args) {
      const motion = animate.apply(this,args);
      if (window.hold) motion.pause();
      window.motions.push(motion);
      return motion;
    };
    const shell = document.getElementById('shell'), rail = document.getElementById('rail');
    window.lyrics = text=>`<div id="lyrics-cinema"><div data-testid="lyrics-page">${Array.from({length:30},(_,i)=>`<p data-testid="lyrics-line">${text} ${i}</p>`).join('')}</div></div>`;
    const press = (id,open,close)=>{
      const button = document.querySelector(`[data-testid="${id}"]`);
      button.addEventListener('click',()=>{
        const on = button.getAttribute('aria-pressed')!=='true';
        button.setAttribute('aria-pressed',String(on));
        on ? setTimeout(open,60) : close();
      });
    };
    press('lyrics-button',()=>shell.insertAdjacentHTML('beforeend',window.lyrics('Line')),()=>document.getElementById('lyrics-cinema').remove());
    press('control-button-queue',()=>{
      rail.innerHTML = '<aside id="Desktop_PanelContainer_Id" aria-label="Queue"><h2>Queue</h2><ol>' +
        Array.from({length:20},(_,i)=>`<li data-testid="queue-track" style="height:48px">Song ${i}</li>`).join('') + '</ol></aside>';
    },()=>rail.replaceChildren());
    // What is on screen in each frame, to catch a pane that shows before it moves in.
    window.watch = kind=>{
      window.seen = [];
      // A resize observer runs after every animation frame callback, right before painting.
      const probe = document.body.appendChild(document.createElement('i'));
      probe.style.cssText = 'position:fixed;visibility:hidden;height:1px;width:1px';
      const observer = new ResizeObserver(()=>{
        const pane = document.querySelector(kind==='lyrics' ? '#lyrics-cinema' : '#Desktop_PanelContainer_Id');
        if (pane) window.seen.push(pane.hasAttribute('data-onlyfy-opening') && +getComputedStyle(pane).opacity<.1);
        if (window.seen.length>=3) { observer.disconnect(); probe.remove(); }
        else requestAnimationFrame(()=>{ probe.style.width = probe.offsetWidth%2+1 + 'px'; });
      });
      observer.observe(probe);
    };
  });
  await page.addStyleTag({path:dir+'dark.css'});
  await page.addScriptTag({path:dir+'accent.js'});
  await page.addScriptTag({path:dir+'spotify-labels.js'});
  await page.addScriptTag({path:dir+'mobile-layout.js'});
  await page.waitForFunction(()=>document.documentElement.classList.contains('onlyfy-mobile-layout') && window.phoneMessage);
  const pane = kind=>page.locator(`[data-onlyfy-player-pane="${kind}"]`);
  const button = {lyrics:page.locator('[data-testid="lyrics-button"]'),queue:page.locator('[data-testid="control-button-queue"]')};
  const look = kind=>pane(kind).evaluate(el=>{ const {x,y,width,height}=el.getBoundingClientRect(); return [x,y,width,height,+getComputedStyle(el).opacity]; });
  const at = part=>page.evaluate(part=>window.motions.forEach(motion=>{ if (motion.playState !== 'idle') motion.currentTime = 220*part; }),part);
  const count = ()=>page.evaluate(()=>window.motions.length);
  const opens = async kind=>{
    await page.evaluate(kind=>{ window.motions = []; window.watch(kind); },kind);
    await button[kind].tap();
    await page.waitForFunction(()=>window.seen.length>=3);
    assert.ok((await page.evaluate(()=>window.seen)).every(Boolean),kind + ' showed before it moved in');
    await at(0);
    const start = await look(kind);
    await at(.4);
    if (process.env.SHOTS) await page.screenshot({path:`phone-screens/pane-${kind}-0.4.png`});
    return start;
  };
  const settles = async (kind,start)=>{
    await page.evaluate(()=>window.motions.forEach(motion=>{ if (motion.playState !== 'idle') motion.finish(); }));
    await page.waitForFunction(()=>!document.querySelector('[data-onlyfy-opening]'));
    const end = await look(kind);
    assert.ok(Math.abs(start[1]-end[1]-72)<1.5 && start[4]<.1 && end[4]===1,kind + ' should slide up and fade in: ' + start + ' to ' + end);
    const bar = await page.locator('footer').boundingBox();
    assert.deepEqual(end.slice(0,4),[0,56,390,bar.y-56],kind + ' should fill the space above the player');
    if (process.env.SHOTS) await page.screenshot({path:`phone-screens/pane-${kind}.png`});
  };

  // Lyrics replaced while they load go on from the same point, and replaced later stay put.
  const lyrics = await opens('lyrics');
  await page.evaluate(()=>{ document.getElementById('lyrics-cinema').outerHTML = window.lyrics('Loaded'); });
  await page.waitForFunction(()=>window.motions.length===2);
  assert.ok(await page.evaluate(()=>Math.abs(window.motions[1].currentTime-88)<1),'Replaced lyrics started over');
  await settles('lyrics',lyrics);
  for (const pause of [0,300]) {
    await page.evaluate(pause=>{
      document.getElementById('lyrics-cinema').remove();
      setTimeout(()=>document.getElementById('shell').insertAdjacentHTML('beforeend',window.lyrics('Next song')),pause);
    },pause);
    await page.waitForFunction(()=>document.querySelector('#lyrics-cinema[data-onlyfy-player-pane]')?.textContent.includes('Next song'));
    assert.equal(await count(),2,'Lyrics of the next song moved in again');
  }
  // From lyrics straight to the queue, and back to the page.
  await settles('queue',await opens('queue'));
  await page.evaluate(()=>document.querySelector('ol').insertAdjacentHTML('beforeend','<li data-testid="queue-track">New song</li>'));
  await page.waitForTimeout(250);
  assert.equal(await count(),1,'A change in the queue moved it again');
  await button.queue.tap();
  await pane('queue').waitFor({state:'detached'});
  await button.lyrics.tap();
  await page.waitForFunction(()=>!document.querySelector('[data-onlyfy-player-pane]'));
  await settles('queue',await opens('queue'));
  await button.queue.tap();
  await pane('queue').waitFor({state:'detached'});

  // Switching between lyrics and queue goes straight from one to the other:
  // neither the page behind them nor an empty screen may show in any frame.
  await page.evaluate(()=>{ window.hold = false; });
  await page.addStyleTag({content:'#main-view{background:#c00000}html{--background-base:#2030a0}'});
  const colors = {lyrics:[23,77,88],queue:[32,48,160]};
  const cast = await page.context().newCDPSession(page);
  let frames = [];
  cast.on('Page.screencastFrame',({data,sessionId})=>{ frames.push(data); cast.send('Page.screencastFrameAck',{sessionId}).catch(()=>{}); });
  for (const stays of [false,true]) for (const [from,to] of [['lyrics','queue'],['queue','lyrics']]) {
    await button[from].tap();
    await page.waitForFunction(kind=>document.querySelector(`[data-onlyfy-player-pane="${kind}"]`) && !document.querySelector('[data-onlyfy-opening]'),from);
    await page.evaluate(([from,to,stays])=>{
      // Spotify drops the pane being left at once, in a page transition, or keeps it mounted.
      const leave = ()=>{
        if (stays) return;
        document.startViewTransition(()=>{
          document.querySelector(from==='lyrics' ? '[data-testid="lyrics-button"]' : '[data-testid="control-button-queue"]').setAttribute('aria-pressed','false');
          from==='lyrics' ? document.getElementById('lyrics-cinema').remove() : document.getElementById('rail').replaceChildren();
        });
      };
      document.querySelector(to==='queue' ? '[data-testid="control-button-queue"]' : '[data-testid="lyrics-button"]').addEventListener('click',leave,{once:true});
    },[from,to,stays]);
    frames = [];
    await cast.send('Page.startScreencast',{format:'png',everyNthFrame:1});
    await button[to].tap();
    await page.waitForFunction(kind=>document.querySelector(`[data-onlyfy-player-pane="${kind}"]:not([data-onlyfy-pane-cover] *)`) &&
      !document.querySelector('[data-onlyfy-opening],[data-onlyfy-pane-cover]'),to);
    await page.waitForTimeout(100);
    await cast.send('Page.stopScreencast');
    const seen = await page.evaluate(async frames=>{
      const colors = [];
      for (const data of frames) {
        const image = new Image(); image.src = 'data:image/png;base64,' + data; await image.decode();
        const context = document.createElement('canvas').getContext('2d');
        context.canvas.width = image.width; context.canvas.height = image.height;
        context.drawImage(image,0,0);
        colors.push([...context.getImageData(Math.round(image.width*.97),Math.round(image.height*.5),1,1).data].slice(0,3));
      }
      return colors;
    },frames);
    assert.ok(seen.length>4,'Too few frames: ' + seen.length);
    const a = colors[from], b = colors[to];
    for (const color of seen) {
      const part = Math.min(1,Math.max(0,(color[2]-a[2])/(b[2]-a[2])));
      assert.ok(color.every((value,i)=>Math.abs(value-(a[i]+(b[i]-a[i])*part))<8),
        `The screen flashed from ${from} to ${to}${stays ? ' while the old one stays' : ''}: ${seen.join(' | ')}`);
    }
    assert.deepEqual(seen.at(-1),b);
    // Closing the one in front shows the one before it again, whether Spotify kept it or not.
    await button[to].tap();
    await page.waitForFunction(kind=>document.querySelector(`[data-onlyfy-player-pane="${kind}"]`) && !document.querySelector('[data-onlyfy-opening],[data-onlyfy-pane-cover]'),from);
    await button[from].tap();
    await page.waitForFunction(()=>!document.querySelector('[data-onlyfy-player-pane],[data-onlyfy-pane-cover]'));
    await page.waitForTimeout(400);
    assert.equal(await page.locator('[data-onlyfy-player-pane]').count(),0,'A closed pane came back');
  }
  await cast.detach();

  // By itself the movement ends; switched off, there is none.
  await page.evaluate(()=>{ window.motions = []; });
  await button.queue.tap();
  await page.waitForFunction(()=>window.motions.length===1 && !document.querySelector('[data-onlyfy-opening]'));
  await button.queue.tap();
  await pane('queue').waitFor({state:'detached'});
  await page.evaluate(()=>{ window.motions = []; window.phoneMessage({type:'playerAnimation',enabled:false}); });
  await button.queue.tap();
  await pane('queue').waitFor();
  await page.waitForTimeout(200);
  assert.equal(await count(),0,'The queue moved with animations switched off');
  await page.close();
  console.log('PASS: Lyrics and the queue slide up once when they open, also when Spotify replaces them.');
}

async function testSearchVisibility(browser) {
  for(const mobile of [true,false]) {
    const page=await browser.newPage({viewport:mobile?{width:390,height:844}:{width:1280,height:800},hasTouch:mobile,isMobile:mobile});
    await page.route('https://open.spotify.com/**',r=>r.fulfill({contentType:'text/html',body:'<!doctype html><meta name="viewport" content="width=device-width"><nav><input data-testid="search-input" placeholder="Search" aria-expanded="true"><button id="clear" type="button">Clear</button></nav><main id="main-view"><div id="content">Home content</div><section data-testid="recent-searches">History</section></main><div id="search-dropdown"><div id="suggestion">Actual result</div><section data-testid="recent-searches">History</section></div>'}));
    await page.goto('https://open.spotify.com/');
    await page.evaluate(mobile=>{
      window.browser={storage:{local:{get:async()=>({onlyfyMobileLayout:mobile})}}};
      window.prompt=()=>null;
      document.querySelector('#clear').onclick=()=>{document.querySelector('input').value='';};
    },mobile);
    await page.addStyleTag({path:dir+'dark.css'});
    await page.addScriptTag({path:dir+'accent.js'});
  await page.addScriptTag({path:dir+'spotify-labels.js'});
    await page.addScriptTag({path:dir+'mobile-layout.js'});
    const input=page.locator('input'), dropdown=page.locator('#search-dropdown'), content=page.locator('#content');
    await input.focus();
    await dropdown.waitFor({state:'hidden'});
    assert.equal(await content.isVisible(),true,'Empty search on Home must not hide Home');
    await input.fill('   ');
    await dropdown.waitFor({state:'hidden'});
    await input.fill('song');
    await dropdown.waitFor();
    assert.equal(await dropdown.locator('[data-testid=recent-searches]').isVisible(),false);
    await page.evaluate(()=>{history.pushState({},'','/search/song');document.querySelector('#content').textContent='Search results';});
    await page.waitForFunction(()=>document.documentElement.hasAttribute('data-onlyfy-search-route'));
    await content.waitFor();
    assert.equal(await page.locator('#main-view [data-testid=recent-searches]').isVisible(),false);
    await input.fill('');
    await dropdown.waitFor({state:'hidden'});
    await content.waitFor({state:'hidden'});
    await input.fill('another song');
    await dropdown.waitFor();
    await content.waitFor();
    await page.locator('#clear').click();
    await dropdown.waitFor({state:'hidden'});
    await content.waitFor({state:'hidden'});
    // A portal remount must remain hidden without deleting native history.
    await page.evaluate(()=>{const old=document.querySelector('#search-dropdown');old.replaceWith(old.cloneNode(true));});
    await dropdown.waitFor({state:'hidden'});
    assert.equal(await dropdown.locator('[data-testid=recent-searches]').count(),1);
    await input.fill('third song');
    await dropdown.waitFor(); await content.waitFor();
    await page.evaluate(()=>{history.pushState({},'','/');document.querySelector('#content').textContent='Home again';});
    await input.fill('');
    await dropdown.waitFor({state:'hidden'});
    await content.waitFor();
    await page.close();
  }
  console.log('PASS: empty, whitespace, typed, cleared, remounted and routed search; mobile and desktop; recent searches hidden without deleting history.');
}


async function testArtistLayout(browser) {
  // Reproduce the actual artist overview structure with deliberately rigid
  // desktop grid spans, virtual row height, hidden controls and a sticky bar.
  const artistFixture=`<!doctype html><meta charset="utf-8"><meta name="viewport" content="width=device-width">
  <style>body{margin:0;background:#121212;color:white;font:16px system-ui}#main-view{position:relative;height:100vh;overflow:auto}
  #artist-hero{height:74px;background:linear-gradient(130deg,#28384a,#111);position:relative}
  #hero-text{position:absolute;top:0;height:30px;width:100%;display:flex;flex-direction:column}
  #hero-text>span{position:absolute;top:25px;height:20px}#hero-text h1{font-size:80px;margin:0}
  .contentSpacing{padding-inline:16px}button{background:#242424;color:white;border:0;border-radius:20px;min-height:44px;min-width:36px}
  #topbar{position:absolute;inset:0 0 auto;z-index:10;background:#222;height:64px}
  #artist-actions{display:flex;align-items:center;gap:14px;height:56px}#overview{display:grid;grid-template-columns:repeat(4,1fr);gap:24px}
  #popular{grid-area:span 3/span 2;min-width:0}#pick{grid-column:span 2;min-width:0}
  .track{display:grid;grid-template-columns:16px minmax(180px,4fr) minmax(120px,2fr) minmax(120px,1fr);height:56px;gap:8px;align-items:center}
  .track>[role=gridcell]{display:flex;align-items:center;min-width:0;height:54px}.title-cell{gap:12px}
  .track img{width:40px;height:40px;flex:none;border-radius:4px;background:#675a7a}.native-title{display:grid;grid-template-areas:'title title title' 'badges prefix subtitle';grid-template-columns:auto auto minmax(0,1fr);min-width:180px;white-space:nowrap}
  .track-title{grid-area:title;overflow:hidden;text-overflow:ellipsis;color:white;text-decoration:none}.badge{grid-area:badges}.subtitle{grid-area:subtitle;overflow:hidden;text-overflow:ellipsis}
  .actions{gap:8px}.save{position:absolute;left:40%;opacity:0}.more{opacity:0;visibility:hidden}
  #pick-body{display:flex;gap:12px;min-width:0}#pick-body img{background:#68546d}
  #discs{display:grid;grid-template-columns:repeat(4,minmax(180px,1fr))}.disc{grid-column:span 2;min-width:180px;height:120px;background:#282828}
  </style><div id="main-view"><header id="topbar" data-testid="topbar"><button>Play again</button> Duplicate artist name</header>
  <section data-testid="artist-page"><div><div id="artist-hero" data-testid="entity-header"><div class="contentSpacing"><div></div><div id="hero-text"><span id="verified">Verified artist</span><span><span data-testid="entityTitle"><h1 id="artist-title">Example Artist With A Long Name</h1></span></span><span id="listeners">29,000,000 monthly listeners</span></div></div></div>
  <div data-testid="action-bar" class="contentSpacing"><div id="artist-actions" data-testid="action-bar-row"><button data-testid="play-button">Play</button><button>Shuffle</button><button id="follow">Follow</button><button data-testid="more-button">···</button></div></div>
  <div class="contentSpacing"><div id="overview" data-testid="grid-container"><div id="popular"><h2>Popular</h2><div data-testid="track-list" role="grid" style="--row-height:56px">
  ${Array.from({length:5},(_,i)=>`<div role="row"><div data-testid="tracklist-row" class="track" role="presentation"><div role="gridcell"><div><button aria-label="Play song ${i}">▶</button></div></div><div role="gridcell" class="title-cell"><img alt=""><div class="native-title"><a class="track-title" data-testid="internal-track-link" href="/track/1234567890123456789012">Song title number ${i+1} with extra words</a><span class="badge">E</span><span class="subtitle">Example Artist</span></div></div><div role="gridcell">22,000,000</div><div role="gridcell" class="actions"><button aria-label="Save song ${i}" class="save">+</button><div>3:00</div><button class="more" data-testid="more-button" aria-label="More song ${i}">···</button></div></div></div>`).join('')}
  </div><button id="see-more">See more</button></div><div id="pick"><div><h2>Artist pick</h2><div id="pick-body"><div data-testid="artist-pick-image-container"><img width="88" height="88" alt=""></div><div><div>Posted by Example Artist</div><a href="/album/123">Artist's new release</a><div>Single</div></div></div></div></div></div>
  <section data-testid="component-shelf"><h2>Discography</h2><div id="discs" data-testid="grid-container">${Array.from({length:4},()=>'<div class="disc" data-encore-id="card">Album</div>').join('')}</div></section></div></div></section></div>`;
  const page=await browser.newPage({viewport:{width:390,height:844},hasTouch:true,isMobile:true});
  await page.route('https://open.spotify.com/**',r=>r.fulfill({contentType:'text/html',body:artistFixture}));
  await page.goto('https://open.spotify.com/artist/example');
  await page.evaluate(()=>{window.browser={storage:{local:{get:async()=>({onlyfyMobileLayout:true})}}};window.prompt=()=>null;window.artistActions=[];document.querySelector('#follow').onclick=()=>window.artistActions.push('follow');document.querySelector('#see-more').onclick=()=>window.artistActions.push('see-more');document.querySelector('.save').onclick=()=>window.artistActions.push('save');document.querySelector('.more').onclick=()=>window.artistActions.push('menu');document.querySelector('.track button').onclick=()=>window.artistActions.push('play');});
  await page.addStyleTag({path:dir+'dark.css'});
  await page.addScriptTag({path:dir+'accent.js'});
  await page.addScriptTag({path:dir+'spotify-labels.js'});
  await page.addScriptTag({path:dir+'mobile-layout.js'});
  await page.waitForFunction(()=>document.documentElement.classList.contains('onlyfy-mobile-layout'));
  for(const [width,height] of [[320,680],[360,780],[390,844],[430,932],[480,900]]) {
    await page.setViewportSize({width,height});
    await page.waitForFunction(w=>innerWidth===w,width);
    const g=await page.evaluate(()=>{
      const r=sel=>{const b=document.querySelector(sel).getBoundingClientRect();return {x:b.x,y:b.y,w:b.width,h:b.height,right:b.right,bottom:b.bottom}};
      return {hero:r('#artist-hero'),verified:r('#verified'),title:r('#artist-title'),listeners:r('#listeners'),bar:r('#artist-actions'),popular:r('#popular'),pick:r('#pick'),row:r('.track'),art:r('.track img'),song:r('.track-title'),save:r('.save'),more:r('.more'),discs:r('#discs'),topbar:getComputedStyle(document.querySelector('#topbar')).display,scroll:document.querySelector('#main-view').scrollWidth,client:document.querySelector('#main-view').clientWidth,tracks:[...document.querySelectorAll('.track')].map(e=>[e.getBoundingClientRect().height,e.scrollWidth,e.clientWidth])};
    });
    assert.equal(g.topbar,'none','Artist sticky title/play must not overlap hero');
    assert.ok(g.verified.bottom<=g.title.y+1&&g.title.bottom<=g.listeners.y+1&&g.listeners.bottom<=g.hero.bottom+1,JSON.stringify(g));
    assert.ok(g.bar.y>=g.hero.bottom-1&&g.popular.y>=g.bar.bottom-1,JSON.stringify(g));
    assert.ok(g.popular.w>=width-50&&g.pick.y>=g.popular.bottom&&g.pick.w>=width-50,JSON.stringify(g));
    assert.ok(g.song.w>=90&&g.art.right<=g.song.x+1&&g.song.right<=g.save.x+1&&g.save.right<=g.more.x+1&&g.more.right<=g.row.right+1,JSON.stringify(g));
    assert.ok(g.tracks.every(([h,sw,cw])=>h===56&&sw<=cw+1),JSON.stringify(g));
    assert.ok(g.scroll<=g.client+1&&g.discs.right<=width+1,JSON.stringify(g));
    if(process.env.SHOTS&&width===390) await page.screenshot({path:'phone-screens/artist390.jpg',quality:85});
  }
  await page.locator('#follow').tap(); await page.locator('.track button').first().tap(); await page.locator('.save').first().tap(); await page.locator('.more').first().tap();await page.locator('#see-more').tap();
  assert.deepEqual(await page.evaluate(()=>window.artistActions),['follow','play','save','menu','see-more']);
  // Desktop rules are unchanged when mobile layout is off.
  await page.evaluate(()=>{window.browser.storage.local.get=async()=>({onlyfyMobileLayout:false});window.dispatchEvent(new Event('pageshow'));});
  await page.waitForFunction(()=>!document.documentElement.classList.contains('onlyfy-mobile-layout'));
  assert.equal(await page.locator('#topbar').evaluate(el=>getComputedStyle(el).display),'block');
  assert.equal(await page.locator('#overview').evaluate(el=>getComputedStyle(el).display),'grid');
  await page.close();
  console.log('PASS: artist hero, single action bar, stacked overview, full song rows, discography and native song controls at five phone widths; desktop styling unchanged.');
}

async function testRecommendedSongs(browser) {
  // Spotify's own markup and sizes for the suggestions under a playlist: the
  // first cell holds the cover (pulled 8px left), title and artist, no number.
  const song=(i,end)=>`<div role="row"><div data-testid="tracklist-row" class="track"><div role="gridcell" aria-colindex="1" class="start"><div class="cover"><img alt=""><button class="play" aria-label="Play song ${i}">▶</button></div><div class="text"><a class="title" data-testid="internal-track-link" href="/track/123456789012345678901${i}"><div>${i?'Lean Wit Me':'A very long suggested song title that cannot fit on a phone'}</div></a><span class="badges"><span class="explicit">E</span></span><span class="artist"><span><a href="/artist/1">Juice WRLD</a></span></span></div></div>
    <div role="gridcell" class="album"><span><a href="/album/1">Goodbye &amp; Good Riddance</a></span></div><div role="gridcell" class="date"></div><div role="gridcell" class="end">${end}</div></div></div>`;
  const add='<button class="add" data-testid="add-to-playlist-button">Add</button>';
  const body=`<!doctype html><meta charset="utf-8"><meta name="viewport" content="width=device-width"><style>*{box-sizing:border-box}body{margin:0;background:#121212;color:white;font:16px system-ui}
  #main-view{height:100vh;overflow:auto}#recs{padding:0 16px}img{width:40px;height:40px;background:#a64;border-radius:4px;flex-shrink:0}button{border:0;color:white;background:#0008}a{color:inherit;text-decoration:none}
  .track{height:56px;border:1px solid #0000;position:relative;display:grid;grid-gap:16px;padding:0 16px;grid-template-columns:[index] 16px [first] 6fr [var1] 4fr [var2] 3fr [last] minmax(120px,1fr)}
  .start{display:flex;align-items:center;grid-column:first}.start>:not(:last-child){margin-inline-end:12px}.cover{display:flex;justify-content:center;align-items:center;position:relative;margin-inline-start:-8px}.cover .play{position:absolute;inset:0;border-radius:4px}
  .text{display:grid;grid-template:"title title title" "badges prefix subtitle" / auto auto 1fr;align-items:center;column-gap:4px;min-width:0;padding-inline-end:8px}.title{grid-area:title;justify-self:start}.title div{overflow:hidden;text-overflow:ellipsis;white-space:nowrap}.badges{grid-area:badges}.artist{grid-area:subtitle/badges/subtitle/subtitle}.badges:not(:empty)+.artist{grid-column-start:prefix}
  .end{display:flex;align-items:center;justify-content:flex-end;grid-column:last}.add{min-height:32px;padding:4px 16px;border:1px solid #777;border-radius:16px}</style>
  <div id="main-view"><section data-testid="playlist-page"><div data-testid="recommended-track" id="recs"><h2>Recommended</h2><div data-testid="track-list" role="grid">${song(0,add)}${song(1,add)}${song(2,'<div>2:55</div><button data-testid="more-button" aria-label="More options">···</button>')}</div></div></section></div>`;
  const page=await browser.newPage({viewport:{width:390,height:844},hasTouch:true,isMobile:true});
  await page.route('https://open.spotify.com/**',r=>r.fulfill({contentType:'text/html',body}));
  await page.goto('https://open.spotify.com/playlist/example');
  await page.evaluate(()=>{window.browser={storage:{local:{get:async()=>({onlyfyMobileLayout:true})}}};window.prompt=()=>null;window.taps=[];for(const name of ['play','add'])document.querySelector('.'+name).onclick=()=>window.taps.push(name);});
  await page.addStyleTag({path:dir+'dark.css'});
  await page.addScriptTag({path:dir+'accent.js'});
  await page.addScriptTag({path:dir+'spotify-labels.js'});
  await page.addScriptTag({path:dir+'mobile-layout.js'});
  await page.waitForFunction(()=>document.documentElement.classList.contains('onlyfy-mobile-layout')&&document.querySelectorAll('[data-onlyfy-song-fallback]').length===2);
  for(const width of [320,360,385,430]) {
    await page.setViewportSize({width,height:844});
    await page.waitForFunction(w=>innerWidth===w,width);
    const rows=await page.evaluate(()=>[...document.querySelectorAll('.track')].map(row=>{
      const r=sel=>{const b=row.querySelector(sel).getBoundingClientRect();return {x:b.x,y:b.y,w:b.width,h:b.height,right:b.right,bottom:b.bottom}};
      const b=row.getBoundingClientRect();
      return {row:{x:b.x,right:b.right,h:b.height},art:r('img'),play:r('.play'),title:r('.title'),artist:r('.artist a'),end:r('.end'),menu:r('[data-onlyfy-song-fallback],[data-testid="more-button"]'),add:!!row.querySelector('.add'),badge:r('.explicit'),album:r('.album').w,sw:row.scrollWidth,cw:row.clientWidth};
    }));
    for(const g of rows) {
      const info=width+' '+JSON.stringify(g);
      assert.ok(g.art.x>=g.row.x&&g.art.w===40&&g.art.h===40,'Suggested cover outside its row: '+info);
      assert.ok(Math.abs(g.play.x-g.art.x)<1&&Math.abs(g.play.y-g.art.y)<1&&g.play.w===40&&g.play.h===40,'Play must sit exactly on the cover: '+info);
      assert.ok(g.title.x>=g.art.right+4&&g.title.right<=g.end.x+1&&g.title.w>=80,'Suggested title is cut off: '+info);
      assert.ok(g.artist.w>=60&&g.artist.y>=g.title.bottom-2&&g.badge.w>0,'Suggested artist is hidden: '+info);
      assert.ok(g.album===0&&g.row.h===56&&g.end.right<=g.row.right+1&&g.sw<=g.cw+1,info);
    }
    for(const g of rows) assert.ok(g.menu.w>=36&&g.menu.right<=g.row.right+1&&(!g.add||g.end.w>=48&&g.end.right<=g.menu.x+1),'Add and the song menu overlap: '+width+' '+JSON.stringify(g));
    if(process.env.SHOTS&&width===385) await page.screenshot({path:'phone-screens/recommended390.jpg',quality:85});
  }
  await page.locator('.play').first().tap(); await page.locator('.add').first().tap();
  assert.deepEqual(await page.evaluate(()=>window.taps),['play','add']);
  await page.close();
  console.log('PASS: suggested songs under a playlist show their cover, title, artist and Add at four phone widths.');
}

async function testOnboardingClutter(browser) {
  const onboardingFixture=`<!doctype html><meta charset="utf-8"><meta name="viewport" content="width=device-width">
  <style>body{margin:0;background:#121212;color:white;font:16px system-ui}#global-nav-bar{display:flex;justify-content:space-between}
  button{height:44px;background:#282828;color:white;border:0;border-radius:26px;padding:8px}#avatar{width:44px;position:relative;background-image:conic-gradient(#1ed760 0 70%,#333 70%)}
  #avatar svg{position:absolute;inset:0;width:44px;height:44px}#main-view{padding:16px}section{margin:0 0 20px}#tips{height:340px;background:#18742c}#recommendations{min-height:180px;background:#242424}</style>
  <nav id="global-nav-bar"><button data-testid="home-button">Home</button><button id="avatar" data-testid="user-widget-link" aria-label="Profile"><span data-testid="user-widget-avatar">T</span><svg id="ring" aria-hidden="true"><circle cx="22" cy="22" r="20" stroke="#1ed760" stroke-dasharray="80 40" fill="none"/></svg></button></nav>
  <main id="main-view"><div data-testid="home-page"><section id="tips" data-testid="component-shelf"><h2>Getting started</h2><h3>Try the Miniplayer</h3><button>Try it</button><button>Show more tips</button></section>
  <section id="recommendations" data-testid="component-shelf"><h2>New music</h2><a href="/playlist/123">Getting started</a><button id="music">Play</button></section>
  <section id="music-shelf" data-testid="component-shelf"><h2><a href="/playlist/123">Getting started</a></h2><a href="/track/123">A song</a></section></div></main>
  <div id="coachmark" role="tooltip" data-testid="onboarding-coachmark"><button>Show more tips</button></div>
  <div id="security" role="dialog" aria-label="Account security"><p>Review your account security</p><button>Continue</button></div>`;
  for (const mobile of [true,false]) {
    const page=await browser.newPage({viewport:mobile?{width:390,height:844}:{width:1280,height:800},hasTouch:mobile,isMobile:mobile});
    await page.route('https://open.spotify.com/**',r=>r.fulfill({contentType:'text/html',body:onboardingFixture}));
    await page.goto('https://open.spotify.com/');
    await page.evaluate(m=>{window.browser={storage:{local:{get:async()=>({onlyfyMobileLayout:m})}}};window.prompt=()=>null;window.actions=[];document.querySelector('#avatar').onclick=()=>window.actions.push('profile');document.querySelector('#music').onclick=()=>window.actions.push('play');},mobile);
    await page.addStyleTag({path:dir+'dark.css'});
    await page.addScriptTag({path:dir+'accent.js'});
  await page.addScriptTag({path:dir+'spotify-labels.js'});
    await page.addScriptTag({path:dir+'mobile-layout.js'});
    await page.locator('#tips').waitFor({state:'hidden'});
    await page.locator('#ring').waitFor({state:'hidden'});
    await page.locator('#coachmark').waitFor({state:'hidden'});
    await page.waitForFunction(()=>getComputedStyle(document.querySelector('#avatar')).backgroundImage==='none');
    assert.equal(await page.locator('#tips').evaluate(e=>e.getBoundingClientRect().height),0);
    assert.ok(await page.locator('#recommendations').isVisible());
    assert.ok(await page.locator('#music-shelf').isVisible());
    assert.ok(await page.locator('#security').isVisible());
    await page.locator('#security').evaluate(e=>e.remove());
    await page.locator('#avatar').click(); await page.locator('#music').click();
    assert.deepEqual(await page.evaluate(()=>window.actions),['profile','play']);
    // The production widget may render unlabelled SVG arcs outside the
    // button, CSS rings on multiple ancestors and an unlabelled portal tip.
    await page.evaluate(()=>{
      const old=document.querySelector('#avatar');
      const outer=document.createElement('div');
      outer.id='profile-shell';
      outer.innerHTML='<div id="anonymous-frame" style="border:3px solid #1ed760;box-shadow:0 0 0 3px #1ed760;outline:2px solid #1ed760"><div id="nested-frame"><button id="real-profile" data-testid="user-widget-link" aria-label="Profile" aria-describedby="portal-tip"><span id="avatar-core" data-testid="user-widget-avatar">T</span><svg id="plain-arc" viewBox="0 0 48 48" style="width:48px;height:48px;position:absolute"><path d="M24 2A22 22 0 0 1 46 24L42 24A18 18 0 0 0 24 6Z" fill="#1ed760"/></svg></button><span id="extra-ring" style="position:absolute;width:44px;height:44px;border:3px solid lime"></span></div><svg id="outer-arc" viewBox="0 0 48 48"><title>Progress</title><path d="M24 0L48 24L24 48Z" fill="lime"/></svg></div>';
      old.replaceWith(outer);
      const style=document.createElement('style');style.textContent='#nested-frame::after{content:"";position:absolute;inset:0;border:4px solid lime;border-radius:50%}#profile-shell::before{content:"";position:absolute;width:48px;height:48px;background:conic-gradient(lime 60%,#222 0)}#real-profile{position:relative;background:#282828}#avatar-core{background:#ff713d;border-radius:50%;display:inline-flex;align-items:center;justify-content:center;width:30px;height:30px;color:#000}#outer-arc{width:44px;height:44px;position:absolute}';
      document.head.append(style);
      const bell=document.createElement('button');bell.id='notifications';bell.textContent='Bell';outer.before(bell);
      bell.onclick=()=>window.actions.push('bell');
      const popup=document.createElement('div');popup.id='portal-tip';popup.setAttribute('role','tooltip');popup.textContent='Getting started — show more tips';document.body.append(popup);
      const btn=document.querySelector('#real-profile');btn.onclick=()=>{window.actions.push('new-profile');};
    });
    for (const id of ['plain-arc','extra-ring','outer-arc','portal-tip']) await page.locator('#'+id).waitFor({state:'hidden'});
    await page.waitForFunction(()=>getComputedStyle(document.querySelector('#anonymous-frame')).boxShadow==='none' &&
      getComputedStyle(document.querySelector('#anonymous-frame')).borderTopColor==='rgba(0, 0, 0, 0)' &&
      getComputedStyle(document.querySelector('#nested-frame'),'::after').content==='none' &&
      getComputedStyle(document.querySelector('#profile-shell'),'::before').content==='none');
    assert.ok(await page.locator('#avatar-core').isVisible());
    assert.equal(await page.locator('#real-profile').evaluate(e=>getComputedStyle(e).backgroundColor),'rgba(0, 0, 0, 0)');
    assert.equal(await page.locator('#avatar-core').textContent(),'T');
    assert.equal(await page.locator('#avatar-core').evaluate(e=>getComputedStyle(e).backgroundColor),'rgb(255, 113, 61)');
    await page.locator('#real-profile').click();await page.locator('#notifications').click();
    assert.deepEqual(await page.evaluate(()=>window.actions),['profile','play','new-profile','bell']);
    // A real photo replaces the placeholder initial after the account loads.
    await page.evaluate(()=>{
      const core=document.querySelector('#avatar-core');
      const photo=document.createElement('img');photo.id='real-photo';photo.setAttribute('alt','Profile photo');photo.src='data:image/gif;base64,R0lGODlhAQABAIAAAAAAAP///yH5BAEAAAAALAAAAAABAAEAAAIBRAA7';photo.style.cssText='width:30px;height:30px;border-radius:50%';core.replaceChildren(photo);
      const lateRing=document.createElement('svg');lateRing.id='late-arc';lateRing.style.cssText='width:44px;height:44px';lateRing.innerHTML='<path fill="lime" d="M0 0h44v4H0z"/>';document.querySelector('#nested-frame').append(lateRing);
    });
    await page.locator('#late-arc').waitFor({state:'hidden'});
    assert.ok(await page.locator('#real-photo').isVisible());
    await page.keyboard.press('Tab');
    await page.locator('#real-profile').focus();
    assert.equal(await page.locator('#real-profile').evaluate(e=>getComputedStyle(e).outlineStyle),'solid');
    // Spotify's current checklist: a "3/5" gradient ring button behind the
    // avatar, in a pill that widens while the avatar is hovered or open.
    for (const variant of ['styled','renamed']) {
      await page.evaluate(variant=>{
        document.querySelector('#checklist-pill')?.remove();
        if(!document.querySelector('#checklist-css')){
          const style=document.createElement('style');style.id='checklist-css';
          style.textContent='.pill{background:#1f1f1f;border-radius:100px;width:48px;height:48px;position:relative}.pill:hover,.pill:focus-within,.pill.open{width:88px}.side{position:absolute;top:0;left:0}.side+.side{left:auto;right:0}.side::after{content:"";position:absolute;bottom:4px;width:12px;height:2px;background:#1ed760}#checklist-ring{background:conic-gradient(#1ed760 60%,transparent 0deg);width:40px;height:40px;border-radius:40px;margin:4px;padding:0}#checklist-avatar{width:48px;height:48px;background:none}';
          document.head.append(style);
        }
        const pill=document.createElement('div');pill.id='checklist-pill';pill.className='pill open';
        pill.innerHTML='<div class="side" id="checklist-side"><button id="checklist-ring" aria-label="Tarefas" aria-expanded="false"'+(variant==='styled'?' style="--onboarding-circle-percentage:60%"':'')+'><span id="checklist-count">3/5</span></button></div><div class="side"><button id="checklist-avatar" data-testid="user-widget-link" aria-label="T" aria-expanded="true"><span id="checklist-initial" data-testid="username-first-letter" style="background-color:#ff713d">T</span></button></div>';
        document.querySelector('#notifications').after(pill);
        document.querySelector('#checklist-avatar').onclick=()=>window.actions.push('checklist-avatar');
      },variant);
      await page.locator('#checklist-count').waitFor({state:'hidden'});
      await page.waitForFunction(()=>getComputedStyle(document.querySelector('#checklist-side')).display==='none'&&
        document.querySelector('#checklist-pill').getBoundingClientRect().width===48&&
        getComputedStyle(document.querySelector('#checklist-avatar').parentElement,'::after').content==='none');
      assert.ok(await page.locator('#checklist-initial').isVisible());
      assert.equal(await page.locator('#checklist-initial').evaluate(e=>getComputedStyle(e).backgroundColor),'rgb(255, 113, 61)');
      assert.ok(await page.locator('#notifications').isVisible());
      // No gray circle is left behind the avatar, at rest or while hovered.
      await page.waitForFunction(()=>['#checklist-pill','#checklist-avatar'].every(id=>getComputedStyle(document.querySelector(id)).backgroundColor==='rgba(0, 0, 0, 0)'));
      await page.locator('#checklist-avatar').hover();
      assert.equal(await page.locator('#checklist-pill').evaluate(e=>getComputedStyle(e).backgroundColor),'rgba(0, 0, 0, 0)');
      assert.notEqual(await page.locator('#notifications').evaluate(e=>getComputedStyle(e).backgroundColor),'rgba(0, 0, 0, 0)');
      assert.notEqual(await page.locator('[data-testid=home-button]').evaluate(e=>getComputedStyle(e).backgroundColor),'rgba(0, 0, 0, 0)');
      await page.locator('#checklist-avatar').click();
      assert.equal(await page.evaluate(()=>window.actions.at(-1)),'checklist-avatar');
    }
    await page.evaluate(()=>document.querySelector('#checklist-pill').remove());
    // New account tips may arrive late, change language or be remounted.
    await page.evaluate(()=>{const tips=document.querySelector('#tips');const late=tips.cloneNode(true);late.id='late-education';late.removeAttribute('data-onlyfy-onboarding-hidden');late.querySelector('h2').textContent='Primeiros passos';late.querySelector('h3').textContent='Experimenta o miniplayer';tips.replaceWith(late);});
    await page.locator('#late-education').waitFor({state:'hidden'});
    assert.ok(await page.locator('#recommendations').isVisible());
    if(process.env.SHOTS&&mobile) await page.screenshot({path:'phone-screens/onboarding390.jpg',quality:85});
    await page.close();
  }
  console.log('PASS: new-account education, nested anonymous profile rings, SVG arcs, borders, shadows, pseudo-elements, portal tips, avatar initial and late photo, notification and profile controls on mobile and desktop.');
}

/** Spotify's own language must not matter: many of its controls have only a translated name. */
async function testSpotifyLanguages(browser) {
  const languages = {
    Portuguese: ['Abre A tua Biblioteca','Fecha A tua Biblioteca','Ativar modo aleatório','Criar'],
    German: ['Bibliothek öffnen','Bibliothek ausblenden','Shuffle aktivieren','Erstellen'],
    unknown: ['Qwe rty uio','Asd fgh jkl','Zxc vbn','Poi uyt'],
  };
  for (const [language,[open,close,shuffle,create]] of Object.entries(languages)) for (const compact of [true,false]) {
    const page = await browser.newPage({hasTouch:true,isMobile:true,viewport:{width:390,height:844}});
    page.setDefaultTimeout(4000);
    await page.route('https://open.spotify.com/**',route=>route.fulfill({contentType:'text/html; charset=utf-8',body:fixture}));
    await page.goto('https://open.spotify.com/');
    await page.addStyleTag({path:dir+'dark.css'});
    await page.evaluate(([open,close,shuffle,create,compact])=>{
      window.browser={storage:{local:{get:async()=>({onlyfyMobileLayout:true}),set:async()=>{}}}};
      window.prompt=()=>null;
      const body=document.querySelector('#library-body'),toggle=document.querySelector('[data-testid=collapse-library-button]');
      document.querySelector('[data-testid=expand-button]').remove();
      document.querySelector('#native-resize-library').remove();
      toggle.removeAttribute('data-testid');
      document.querySelector('[aria-label=Create]').setAttribute('aria-label',create);
      const show=on=>{body.classList.toggle('compact',on);toggle.setAttribute('aria-label',on?open:close);};
      show(compact);
      window.toggles=0;
      toggle.onclick=()=>{window.toggles++;show(!body.classList.contains('compact'));};
      const mode=document.querySelector('[data-testid=control-button-shuffle]');
      mode.id='unnamed-shuffle';mode.removeAttribute('data-testid');mode.setAttribute('aria-label',shuffle);
      document.querySelector('main').insertAdjacentHTML('afterbegin','<div data-testid="carousel-scroller" style="overflow-x:auto"><div id="chips" role="listbox" data-orientation="horizontal" style="display:flex;gap:8px">'+
        ['Tudo','Artistas','Playlists','Músicas','Álbuns','Podcasts e programas','Perfis','Géneros e estados de espírito'].map(name=>'<button role="option" style="height:32px;min-width:0;padding:0 12px">'+name+'</button>').join('')+'</div></div>');
      document.querySelector('#global-nav-bar').insertAdjacentHTML('beforeend','<form role="search"><div id="search-row" style="display:flex"><input data-testid="search-input"><button type="button" data-testid="clear-button">x</button><div id="browse-divider" style="border-left:1px solid;padding-left:12px"><button type="button" data-testid="browse-button">b</button></div></div></form>');
    },[open,close,shuffle,create,compact]);
    await page.addScriptTag({path:dir+'accent.js'});
  await page.addScriptTag({path:dir+'spotify-labels.js'});
    await page.addScriptTag({path:dir+'mobile-layout.js'});
    const name=language+(compact?' narrow':' open');
    await page.waitForFunction(()=>document.querySelectorAll('footer [data-onlyfy-transport-slot]').length===5);
    const bar=await page.evaluate(()=>[...document.querySelectorAll('footer [data-onlyfy-transport-slot]')].map(el=>{const b=(el.matches('button')?el:el.querySelector('button')).getBoundingClientRect();return [Number(el.getAttribute('data-onlyfy-transport-slot')),b.x+b.width/2];}).sort((a,b)=>a[0]-b[0]));
    const gaps=bar.slice(1).map(([,x],i)=>x-bar[i][1]);
    assert.equal(await page.locator('#unnamed-shuffle').getAttribute('data-onlyfy-transport-slot'),'1',name);
    assert.ok(Math.min(...gaps)>40&&Math.max(...gaps)-Math.min(...gaps)<3,name+' player buttons are uneven: '+JSON.stringify(bar));
    const chips=await page.locator('#chips [role=option]').evaluateAll(all=>all.map(el=>[el.getBoundingClientRect().height,el.getBoundingClientRect().y,el.scrollWidth<=el.clientWidth+1]));
    assert.ok(chips.every(([h,y,fits])=>h<=48&&y===chips[0][1]&&fits),name+' filters are squashed: '+JSON.stringify(chips));
    assert.equal(await page.locator('#browse-divider').isVisible(),false,name);
    assert.ok(await page.locator('[data-testid=clear-button]').isVisible(),name);
    // Library steps aside while the search field is in use.
    await page.evaluate(()=>document.querySelector('#global-nav-bar form').remove());
    await page.locator('#onlyfy-library').tap();
    await page.locator('#library-title').waitFor();
    await page.waitForTimeout(400);
    assert.equal(await page.evaluate(()=>window.toggles),compact?1:0,name+' library was toggled wrongly');
    assert.ok(await page.locator('#library-body [data-encore-id=text]').first().isVisible(),name);
    await page.close();
  }
  console.log('PASS: player buttons, library and search filters with Spotify in Portuguese, German and an unknown language.');
}

/** The accent color: Spotify's written-out greens, and from the first moment of the next page. */
async function testAccent(browser) {
  const page = await browser.newPage({viewport:{width:360,height:640}});
  page.setDefaultTimeout(4000);
  const cdn = 'https://open.spotifycdn.com/cdn/build/web-player/', css = {
    'one.css':'/* } */.a,.b:is(.x,.y){color:#1ed760;margin:3px}.c{background:url("data:image/svg+xml;utf8,<svg fill=\'%231ed760\'>") #1db954}@media (min-width:1px){.d{border-color:#3be477;color:red}}@media (min-width:9999px){.e{color:#1ed760}}@keyframes glow{0%{color:#1ed760}to{color:red}}.f{background-color:rgba(30,215,96,.5)}.g{color:#1ed7604d}.g[data-off]{color:#777}.white{color:#fff}',
    'two.css':'.h{color:#1ed760}.encore-dark-theme .new-set{--text-bright-accent:#1ed760}'};
  let asked = 0;
  await page.route('https://open.spotifycdn.com/**',route=>{ asked++; return route.fulfill({contentType:'text/css',headers:{'access-control-allow-origin':'*'},body:css[route.request().url().split('/').at(-1)]}); });
  await page.route('https://open.spotify.com/**',route=>route.fulfill({contentType:'text/html',body:`<!doctype html><html class="encore-dark-theme"><head><link rel="stylesheet" href="${cdn}one.css"></head><body>${'abcdefgh'.split('').map(name=>`<p class="${name} x">${name}</p>`).join('')}<p class="white">w</p><svg><path id="drawn" fill="#1ED760" d="M0 0h9v9z"/></svg><p id="own" style="color:#1ed760">o</p><img id="bars" src="/equaliser-animated-green.f5eb96f2.gif"><img id="still" src="/equaliser-green.0a1b2c3d.svg"></body></html>`}));
  await page.addInitScript({path:dir+'accent.js'});
  await page.goto('https://open.spotify.com/');
  await page.addStyleTag({path:dir+'dark.css'});
  const color = (selector,name='color')=>page.evaluate(([selector,name])=>getComputedStyle(document.querySelector(selector))[name],[selector,name]);
  const GREEN = 'rgb(30, 215, 96)', PURPLE = 'rgb(169, 112, 255)', BLUE = 'rgb(56, 168, 255)';
  assert.equal(await color('.a'),GREEN,'Without a choice Spotify keeps its green');
  assert.equal(await page.locator('#onlyfy-accent-rules').count(),0);
  await page.evaluate(()=>window.onlyfyTheme({black:false,accent:'#a970ff'}));
  await page.waitForFunction(()=>getComputedStyle(document.querySelector('.a')).color === 'rgb(169, 112, 255)');
  assert.equal(await color('.b'),PURPLE);
  assert.equal(await color('.c','backgroundColor'),PURPLE);
  assert.match(await color('.c','backgroundImage'),/%23a970ff/);
  assert.notEqual(await color('.d','borderTopColor'),'rgb(59, 228, 119)');
  assert.equal(await color('.d'),'rgb(255, 0, 0)','Another color changed');
  assert.notEqual(await color('.e'),PURPLE,'A rule for wide screens applied');
  assert.match(await color('.f','backgroundColor'),/0\.5\)$/);
  assert.match(await color('.g'),/0\.3\d*\)$/);
  await page.evaluate(()=>document.querySelector('.g').setAttribute('data-off',''));
  assert.equal(await color('.g'),'rgb(119, 119, 119)','A stronger rule of Spotify lost');
  assert.equal(await color('.white'),'rgb(255, 255, 255)');
  assert.equal(await color('#drawn','fill'),PURPLE);
  assert.equal(await color('#own'),PURPLE);
  await page.evaluate(()=>{ document.documentElement.classList.add('onlyfy-mobile-layout'); document.body.insertAdjacentHTML('beforeend','<div id="twice" data-onlyfy-confirmation="duplicate"><button data-onlyfy-confirm-cancel>Don’t add</button></div>'); });
  assert.equal(await color('#twice button','backgroundColor'),PURPLE,"Don't add kept its green");
  await page.evaluate(()=>{ document.querySelector('#twice').remove(); document.documentElement.classList.remove('onlyfy-mobile-layout'); });
  assert.match(await color('#bars','filter'),/onlyfy-tint/);
  assert.match(await color('#still','filter'),/onlyfy-tint/);
  // A tap on + draws its animation in a shadow root, larger than its box, from white to green.
  await page.evaluate(()=>{
    const box = document.createElement('div'), host = document.createElement('div');
    box.id = 'plus'; Object.assign(box.style,{position:'relative',pointerEvents:'none',width:'16px',height:'16px'});
    box.append(host); document.body.append(box);
    host.attachShadow({mode:'open'}).innerHTML = '<div style="display:flex;position:absolute;transform:scale(2.5)"><svg width="16" height="16" shape-rendering="crispEdges">'+
      ['30,215,96','255,255,255','18,18,18','143,235,176'].map((fill,at)=>`<rect x="${at*4}" width="4" height="16" fill="rgb(${fill})"/>`).join('')+'</svg></div>';
    Object.assign(box.style,{margin:'40px'});
  });
  const drawn = async()=>{
    const box = await page.locator('#plus').boundingBox();
    const shot = (await page.screenshot({clip:{x:box.x-12,y:box.y-12,width:40,height:40}})).toString('base64');
    return page.evaluate(async shot=>{
      const image = new Image(); image.src = 'data:image/png;base64,'+shot; await image.decode();
      const canvas = document.createElement('canvas'); canvas.width = canvas.height = 40;
      const draw = canvas.getContext('2d'); draw.drawImage(image,0,0);
      return [5,15,25,35].map(x=>[...draw.getImageData(x,20,1,1).data].slice(0,3));
    },shot);
  };
  const near = (seen,wanted,message)=>assert.ok(seen.every((color,at)=>color.every((part,index)=>Math.abs(part-wanted[at][index]) <= 3)),message+': '+JSON.stringify(seen));
  near(await drawn(),[[169,112,255],[255,255,255],[18,18,18],[212,184,255]],'The + is not in the chosen color');
  // A sheet that comes later.
  await page.evaluate(url=>{ const link = document.createElement('link'); link.rel = 'stylesheet'; link.href = url; document.head.append(link); },cdn+'two.css');
  await page.waitForFunction(()=>getComputedStyle(document.querySelector('.h')).color === 'rgb(169, 112, 255)');
  await page.waitForFunction(()=>Object.keys(JSON.parse(localStorage.getItem('onlyfy-theme'))?.sheets || {}).length === 2);

  // The next page has the color before its first element, and without the app.
  asked = 0;
  await page.addInitScript(()=>{
    new MutationObserver((_,watch)=>{ const first = document.querySelector('.a'); if (first) { window.first = getComputedStyle(first).color; watch.disconnect(); } }).observe(document,{childList:true,subtree:true});
  });
  await page.reload();
  assert.equal(await page.evaluate(()=>window.first),PURPLE,'The page began green');
  assert.ok(asked <= 1,'The sheets were read again');
  // Another color, and back to Spotify's.
  await page.evaluate(()=>window.onlyfyTheme({black:true,accent:'#38a8ff'}));
  await page.waitForFunction(()=>getComputedStyle(document.querySelector('.c')).backgroundImage.includes('%2338a8ff'));
  assert.equal(await color('.a'),BLUE);
  await page.evaluate(()=>window.onlyfyTheme({black:false,accent:''}));
  assert.equal(await color('.a'),GREEN);
  assert.equal(await color('#still','filter'),'none','Spotify keeps its own pictures');
  await page.waitForFunction(()=>!JSON.parse(localStorage.getItem('onlyfy-theme')).accent);
  await page.reload();
  assert.ok(![PURPLE,BLUE].includes(await page.evaluate(()=>window.first)),'The old color came back');
  assert.equal(await color('.a'),GREEN);
  await page.close();
}

// Your Library in Spotify's own structure: a layer over each row opens the list, and only a right click opens the menu.
async function testLibraryMenus(browser) {
  for (const mobile of [true,false]) {
    const page = await browser.newPage({viewport:{width:360,height:640},hasTouch:true});
    page.setDefaultTimeout(4000);
    await page.route('https://open.spotify.com/**',route=>route.fulfill({contentType:'text/html',body:`<!doctype html><meta name="viewport" content="width=device-width"><style>
      body{margin:0;background:#121212;color:white;font:16px system-ui}button{border:0;min-width:44px;height:44px}#Desktop_LeftSidebar_Id{width:350px}
      [data-encore-id=listRow]{display:flex;gap:8px;height:64px;align-items:center;position:relative;padding:8px}[data-encore-id=listRow] img,[data-encore-id=card] img{width:48px;height:48px;flex:none;background:#357}
      .layer{position:absolute;inset:0;z-index:0;cursor:pointer}[data-encore-id=text]{overflow:hidden;white-space:nowrap}#cards{display:flex;gap:8px}[data-encore-id=card]{width:104px;height:130px}
      [role=menu]{position:fixed;top:200px;left:20px;width:200px;background:#282828}</style>
      <div id="global-nav-bar"><div><button data-testid="home-button">H</button><button data-testid="search-icon">S</button></div></div>
      <div id="Desktop_LeftSidebar_Id"><nav><div><header><button data-testid="collapse-library-button" aria-label="Collapse Your Library"><svg width="16" height="16"></svg>Your Library</button><button aria-label="Create">+</button></header>
      <div role="grid" id="list"></div><div id="cards"><div data-encore-id="card" id="card"><img><div class="layer"></div></div></div></div></nav></div>
      <div id="main-view"><main>Home</main></div>`}));
    await page.goto('https://open.spotify.com/');
    await page.evaluate(mobile=>{
      window.browser={storage:{local:{get:async()=>({onlyfyMobileLayout:mobile}),set:async()=>{}}}}; window.prompt=()=>null;
      const names=[['playlist:one','A playlist with a very long name that does not fit on the row'],['artist:two','An artist'],['folder:three','A folder']];
      document.querySelector('#list').innerHTML=names.map(([uri,name])=>`<div role="row"><div role="gridcell"><div role="group" data-encore-id="listRow" aria-labelledby="listrow-title-spotify:${uri}"><div class="layer"></div><img><div style="min-width:0"><p data-encore-id="text" id="listrow-title-spotify:${uri}">${name}</p></div></div></div></div>`).join('');
      window.menus=[]; window.opened=[];
      // As React does: every event is handled at the top of the page.
      const row=event=>event.target.closest('[data-encore-id=listRow],[data-encore-id=card]');
      const name=el=>el.querySelector('[id^=listrow-title]')?.id.split(':').slice(1).join(':')||el.id;
      for(const type of ['click','mousedown','dblclick','keydown','touchstart']) document.addEventListener(type,event=>{if(row(event)) window.opened.push(type);});
      document.addEventListener('contextmenu',event=>{
        if(!row(event)) return; event.preventDefault(); window.menus.push(name(row(event)));
        document.querySelector('[role=menu]')?.remove();
        document.body.insertAdjacentHTML('beforeend','<div role="menu"><button role="menuitem">Pin</button></div>');
      });
    },mobile);
    await page.addStyleTag({path:dir+'dark.css'});
    await page.addScriptTag({path:dir+'spotify-labels.js'});
    await page.addScriptTag({path:dir+'mobile-layout.js'});
    const dots=page.locator('[data-onlyfy-library-menu]');
    if (mobile) { await page.locator('#onlyfy-library').tap(); await page.waitForFunction(()=>document.documentElement.classList.contains('onlyfy-library-open')); }
    await page.waitForFunction(()=>document.querySelectorAll('[data-onlyfy-library-menu]').length===4);
    assert.equal(await dots.first().getAttribute('aria-label'),'More options');
    const boxes=await dots.evaluateAll(all=>all.map(el=>{
      const box=el.getBoundingClientRect(),text=el.parentElement.querySelector('[data-encore-id=text]')?.getBoundingClientRect();
      return {inside:box.right<=innerWidth&&box.left>=0,size:Math.min(box.width,box.height),clear:!text||text.right<=box.left,hit:document.elementFromPoint(box.x+box.width/2,box.y+box.height/2)?.closest('button')===el};
    }));
    assert.ok(boxes.every(box=>box.inside&&box.clear&&box.hit&&box.size>=36)&&boxes.slice(0,3).every(box=>box.size>=44),JSON.stringify(boxes));
    if (process.env.SHOTS && mobile) await page.screenshot({path:'phone-screens/library-menus390.jpg',quality:85});
    const close=()=>page.evaluate(()=>document.querySelector('[role=menu]')?.remove());
    for (const index of [0,1,3]) { await dots.nth(index).tap(); await page.locator('[role=menu]').waitFor(); await close(); await page.waitForTimeout(350); }
    assert.deepEqual(await page.evaluate(()=>window.menus),['playlist:one','artist:two','card']);
    assert.deepEqual(await page.evaluate(()=>window.opened),[],'The button also opened the list');
    // A scrolled list puts another playlist in the same row.
    await page.evaluate(()=>{document.querySelector('#list [id^=listrow-title]').id='listrow-title-spotify:playlist:later';});
    await dots.first().focus(); await page.keyboard.press('Enter');
    await page.waitForFunction(()=>window.menus.at(-1)==='playlist:later');
    assert.deepEqual(await page.evaluate(()=>window.opened),[],'A key on the button also opened the list');
    await close();
    // The rest of the row still opens the list, once.
    await page.waitForTimeout(350);
    await page.locator('#list .layer').nth(1).click({position:{x:120,y:20}});
    assert.equal(await page.evaluate(()=>window.opened.filter(type=>type==='click').length),1);
    assert.equal(await dots.count(),4,'A button was added twice');
    // The narrow strip shows covers only.
    if (!mobile) {
      await page.evaluate(()=>{document.querySelector('#Desktop_LeftSidebar_Id').style.width='72px';document.querySelector('#cards').remove();});
      await page.waitForFunction(()=>!document.querySelector('[data-onlyfy-library-menu],[data-onlyfy-library-item]'));
    }
    await page.close();
  }
}

// Spotify's servers can answer with a bare text, and Spotify can stop with only an error dialog. The app loads both again.
async function testFailedPages(browser) {
  const error='<div role="dialog" aria-modal="true"><div><h1>Algo correu mal</h1><p>Tenta recarregar a página.</p><div><button type="button">Recarregar</button></div></div></div>';
  const app='<div id="global-nav-bar"><button data-testid="home-button">H</button></div><div id="main-view"><main><h1>Home</h1><a href="/playlist/a">Mix</a></main></div>';
  const script='<script>window.spotify=1</script>';
  const cases=[
    ['the server\'s text',{status:504,contentType:'text/plain',body:'upstream request timeout'},'answer'],
    ['a server error page',{status:502,contentType:'text/html',body:'<html><body><h1>502 Bad Gateway</h1></body></html>'},'answer'],
    ['Spotify\'s error dialog',{contentType:'text/html',body:script+'<div id="main"></div>'+error},'dialog'],
    ['the player',{contentType:'text/html',body:script+app},null],
    ['a dialog over the player',{contentType:'text/html',body:script+app+error},null],
    ['a page that still loads',{contentType:'text/html',body:script+'<div id="main"></div>'},null],
    ['a cookie choice',{contentType:'text/html',body:script+'<div role="dialog"><h1>Cookies</h1><p>Choose</p><button>Yes</button><button>No</button></div>'},null]
  ];
  for (const port of [true,false]) for (const [name,answer,expected] of cases) {
    const page=await browser.newPage({viewport:{width:360,height:640}});
    await page.route('https://open.spotify.com/**',route=>route.fulfill(answer));
    await page.goto('https://open.spotify.com/');
    await page.evaluate(port=>{
      window.told=[];
      const none={addListener(){}};
      window.browser={storage:{local:{get:async()=>({onlyfyMobileLayout:true}),set:async()=>{}}},runtime:{
        connectNative:()=>{ if(!port) throw Error('none'); return {onMessage:none,onDisconnect:none,postMessage:m=>window.told.push(m)}; },
        sendMessage:async m=>{window.told.push(m);}}};
      window.prompt=()=>null;
    },port);
    await page.evaluate(require('node:fs').readFileSync(dir+'spotify-labels.js','utf8'));
    await page.evaluate(require('node:fs').readFileSync(dir+'mobile-layout.js','utf8'));
    await page.waitForTimeout(700);
    const told=await page.evaluate(()=>window.told);
    const failed=told.map(m=>m.pageFailed||m.onlyfyPhoneFailed).filter(Boolean);
    assert.deepEqual(failed,expected?[expected]:[],`${name}, port ${port}: ${JSON.stringify(told)}`);
    if (expected) assert.ok(!told.some(m=>m.pageReady||m.onlyfyPhoneReady),name+' counted as ready');
    if (name==='the player') {
      assert.ok(told.some(m=>m.pageReady||m.onlyfyPhoneReady),'The player did not report that it is ready');
      // It can also stop later.
      await page.evaluate(html=>{document.body.innerHTML=html;},error);
      await page.waitForFunction(()=>(window.told.at(-1).pageFailed||window.told.at(-1).onlyfyPhoneFailed)==='dialog');
    }
    await page.close();
  }
  console.log('PASS: error pages of Spotify are told to the app once; the player, its dialogs and a loading page are not.');
}

(async()=>{
  if(process.env.SHOTS) require('node:fs').mkdirSync('phone-screens',{recursive:true});
  const browser=await chromium.launch({executablePath:process.env.CHROME});
  try { await testNoZoom(browser); await testDevices(browser); await testSpotifyLanguages(browser); await testOnboardingClutter(browser); await testArtistLayout(browser); await testRecommendedSongs(browser); await testSearchVisibility(browser); await testNativeNowPlaying(browser); await testPlayerAnimation(browser); await testMenuAnimation(browser); await testTapBesideMenu(browser); await testBack(browser); await testMessages(browser); await testPaneAnimation(browser); await testSleepTimerAndSwipes(browser); await testFadeAndLanguage(browser); await testAccent(browser); await testLibraryMenus(browser); await testFailedPages(browser); await testHomeStrip(browser); await test(browser); } finally { await browser.close(); }
})();
