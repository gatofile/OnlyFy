// Synthetic signed-in controls. Run with playwright-core and CHROME=/path/to/chrome.
const { chromium } = require('playwright-core');
const assert = require('node:assert/strict');
const dir = 'app/src/main/assets/appearance/';
const fixture = `<!doctype html><meta name="viewport" content="width=1000">
<style>
body{margin:0;color:white;background:#121212;font:15px system-ui}
#main{min-width:800px} #shell{display:grid;grid-template-areas:"top-banner top-banner top-banner" "global-nav global-nav global-nav" "left-sidebar main-view right-sidebar" "now-playing-bar now-playing-bar now-playing-bar";grid-template-columns:280px 1fr 40px;height:100vh}
#global-nav-bar{grid-area:global-nav;display:flex;background:black}#main-view{grid-area:main-view;overflow:auto}
#Desktop_LeftSidebar_Id{grid-area:left-sidebar}footer{grid-area:now-playing-bar;margin:-8px;min-width:620px}
#row,#general,#controls,#track,#utils,#left{display:flex;align-items:center}#row{height:72px}#row>div{width:30%;min-width:180px}
#controls{flex-direction:column}#general{justify-content:center;gap:12px}
#track{gap:10px}#art{width:42px;height:42px;flex-shrink:0;background:#278085;border-radius:4px}
button{color:white;background:#292929;border-radius:30px;border:0;height:44px;min-width:44px;font:inherit}
#play{background:white;color:black}#left{gap:4px}small{color:#bbb}input{width:90%}
[role=menu]{position:fixed;top:56px;right:4px;background:#282828;width:200px}
</style>
<div id="main"><div data-testid="root"><div id="shell">
<div id="global-nav-bar"><div id="left"><button data-testid="home-button">⌂</button><button>⌕</button></div><div><div style="display:flex"><button title="Notifications" id="bell"></button><button aria-label="Friends">F</button><button data-testid="user-widget-link">C</button></div></div></div>
<div id="Desktop_LeftSidebar_Id"><nav style="width:72px"><div style="width:72px;overflow:auto;height:100%">
<h2>Your Library</h2><div role="tablist"><button>Playlists</button><button>Artists</button></div>
<div role="grid" style="min-width:500px"><div role="row"><div role="gridcell">
<a href="#mix" data-encore-id="listRow" style="display:flex"><i style="width:48px;flex:none"></i>
<div><div data-encore-id="text">A really long playlist name that should fit on a single line without pushing anything away</div></div></a></div></div></div>
<div style="height:1300px"></div></div></nav></div>
<div id="main-view"><div style="height:1400px">Playlist</div></div>
<footer class="Root__now-playing-bar"><aside data-testid="now-playing-bar"><div id="row">
<div><div id="track" data-testid="now-playing-widget"><div id="art"></div><div style="min-width:0"><div data-testid="context-item-info-title">A track with a very long title that cannot fit on a single line</div><small>Artist name</small></div></div></div>
<div><div id="controls" data-testid="player-controls"><div id="general" data-testid="general-controls"><button>⤨</button><button>◀</button><button id="play">▶</button><button>▶</button><button>↻</button></div><input type="range" data-testid="playback-progressbar"></div></div>
<div><div id="utils"><button>≡</button><button>▣</button><button data-testid="fullscreen-mode-button">Fullscreen</button><div data-testid="volume-bar">Volume</div></div></div>
</div></aside></footer></div></div></div>`;
async function test(browser) {
  const page = await browser.newPage({hasTouch:true, isMobile:true,viewport:{width:390,height:844}});
  page.setDefaultTimeout(2500);
  await page.setContent(fixture);
  await page.addStyleTag({path:dir+'dark.css'});
  await page.evaluate(()=>{
    window.prompt=(_,mode)=>{window.mode=mode};
    window.browser={storage:{local:{get:async()=>({onlyfyMobileLayout:true}),set:async obj=>{await new Promise(r=>setTimeout(r,25));window.setting=obj.onlyfyMobileLayout}}}};
  });
  await page.addScriptTag({path:dir+'mobile-layout.js'});
  await page.evaluate(()=>{
    document.querySelector('#bell').addEventListener('click',()=>{
      document.body.insertAdjacentHTML('beforeend','<div role="tooltip">Notifications</div>');
    },{once:true});
    document.querySelector('#main-view').addEventListener('dblclick',()=>document.body.requestFullscreen());
  });
  await page.locator('#bell').tap();
  assert.equal(await page.locator('[role=tooltip]').isVisible(),false);
  assert.equal(await page.locator('#bell').getAttribute('title'),null);
  assert.equal(await page.locator('#bell').getAttribute('aria-label'),'Notifications');
  assert.equal(await page.locator('[data-testid=fullscreen-mode-button]').isVisible(),false);
  await page.locator('#main-view').dblclick();
  await page.waitForTimeout(150);
  assert.equal(await page.evaluate(()=>!!document.fullscreenElement), false);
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
    await page.locator('#onlyfy-library').tap();
    assert.equal(await page.locator('#main-view').isVisible(),false);
    const library=page.locator('#Desktop_LeftSidebar_Id');
    const info=await library.evaluate(el=>{
      const rect=el.getBoundingClientRect();
      const scroller=el.querySelector('nav > div');
      scroller.scrollTop=120;
      return [rect.width,rect.y,rect.bottom,el.scrollWidth,scroller.scrollWidth,scroller.scrollTop];
    });
    assert.equal(info[0],width);
    assert.ok(info[1]>0 && info[2]<height && info[3]<=width && info[4]<=width && info[5]>0,JSON.stringify(info));
    await page.locator('[data-testid=user-widget-link]').tap();
    assert.ok(await library.isVisible());
    await page.keyboard.press('Escape');
    assert.equal(await page.locator('#main-view').isVisible(),true);
    if(process.env.SHOTS) await page.screenshot({path:'/tmp/controls'+width+'.png'});
  }
  await page.locator('[data-testid=user-widget-link]').tap();
  await page.evaluate(()=>document.body.insertAdjacentHTML('beforeend','<div role="menu" style="width:540px;right:-60px;top:-20px"><button role="menuitem" style="min-width:600px">Account</button></div>'));
  const toggle=page.locator('#onlyfy-mobile-layout-toggle');
  await toggle.waitFor();
  await page.evaluate(()=>{window.edits=0;new MutationObserver(()=>window.edits++).observe(document.querySelector('[role=menu]'),{childList:true,subtree:true})});
  await page.waitForTimeout(150);
  assert.equal(await page.evaluate(()=>window.edits),0);
  assert.ok(await page.locator('[role=menu]').evaluate(el=>{
    const rect=el.getBoundingClientRect();
    return rect.left>=7 && rect.right<=innerWidth-7 && rect.top>=7 && el.scrollWidth<=el.clientWidth;
  }));
  await toggle.tap();
  await page.waitForFunction(()=>window.mode==="desktop");
  assert.deepEqual(await page.evaluate(()=>[window.setting,window.mode,document.querySelector('meta').content,document.documentElement.className]),[false,'desktop','width=1000','']);
  assert.equal(await page.locator('#onlyfy-library').count(),0);
  assert.equal(await page.locator('#bell').getAttribute('title'),'Notifications');
  assert.equal(await page.locator('#bell').getAttribute('aria-label'),null);
  assert.ok(await page.locator('[data-testid=fullscreen-mode-button]').isVisible());
  console.log('PASS: player hit targets, navigation, viewport restoration, menu stability');
}
(async()=>{
  const browser=await chromium.launch({executablePath:process.env.CHROME});
  try { await test(browser); } finally { await browser.close(); }
})();
