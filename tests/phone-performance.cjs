// Exercise the real appearance script under a busy playback clock and a
// large remounting queue. Count full-page song discovery passes, not FPS:
 // this test is deterministic and independent of the runner's display speed.
const { chromium } = require('playwright-core');
const assert = require('node:assert/strict');
const dir = 'app/src/main/assets/appearance/';
const rows = count => Array.from({length:count}, (_,i) =>
  '<div data-testid="queue-track" style="height:56px;display:flex"><img width="40" height="40"><span>Track '+i+'</span><div style="display:none"><button data-testid="more-button">More</button></div></div>').join('');
const fixture = '<!doctype html><meta name="viewport" content="width=device-width"><style>body{margin:0;color:white;background:#121212}#shell{display:grid;height:100vh;grid-template-areas:"global-nav" "main-view" "right-sidebar" "now-playing-bar"}#queue-panel{height:320px;overflow:auto}#main-view{height:240px}button{height:44px}</style><div class="Root__top-container" id="shell"><nav id="global-nav-bar"><button data-testid="home-button">Home</button></nav><main id="main-view"><div data-testid="tracklist-row">Song <button data-testid="more-button">More</button></div></main><section id="queue-panel" hidden></section><footer data-testid="now-playing-bar"><button data-testid="queue-button" aria-pressed="false" aria-controls="queue-panel">Queue</button><div data-testid="playback-progressbar"><span data-testid="playback-position">0:00</span><div id="fill"></div></div></footer></div>';
(async()=>{
  const browser=await chromium.launch({executablePath:process.env.CHROME});
  try {
    for(const mobile of [false,true]) {
      const page=await browser.newPage({viewport:{width:390,height:844},hasTouch:mobile,isMobile:mobile});
      await page.route('https://open.spotify.com/**',r=>r.fulfill({contentType:'text/html',body:fixture}));
      await page.goto('https://open.spotify.com/');
      await page.evaluate(({mobile,html})=>{
        window.browser={storage:{local:{get:async()=>({onlyfyMobileLayout:mobile})}}};
        window.prompt=()=>null;
        window.scans=0;
        const native=document.querySelectorAll.bind(document);
        document.querySelectorAll=selector=>{
          if(selector.startsWith('[data-testid="tracklist-row"],[data-testid="queue-track"]')) window.scans++;
          return native(selector);
        };
        document.querySelector('[data-testid="queue-button"]').onclick=e=>{
          const open=e.currentTarget.getAttribute('aria-pressed')!=='true';
          e.currentTarget.setAttribute('aria-pressed',String(open));
          const panel=document.querySelector('#queue-panel');
          panel.hidden=!open;
          panel.innerHTML=open?html:'';
        };
      },{mobile,html:rows(120)});
      await page.addStyleTag({path:dir+'dark.css'});
      await page.addScriptTag({path:dir+'spotify-labels.js'});
      await page.addScriptTag({path:dir+'mobile-layout.js'});
      await page.waitForFunction(()=>document.querySelector('#main-view [data-onlyfy-song-menu]'));
      await page.waitForTimeout(300);
      const clock=await page.evaluate(async()=>{
        const before=window.scans, pos=document.querySelector('[data-testid="playback-position"]'),fill=document.querySelector('#fill');
        for(let i=0;i<60;i++){
          pos.firstChild.data='0:'+i; fill.style.transform='scaleX('+i/60+')';
          await new Promise(requestAnimationFrame);
        }
        return window.scans-before;
      });
      assert.ok(clock<=1,'Playback-only updates caused '+clock+' full song scans in '+(mobile?'mobile':'desktop')+' mode');
      // Opening the queue is a user action, not a delayed background refresh.
      await page.evaluate(()=>document.querySelector('[data-testid="queue-button"]').click());
      await page.waitForFunction(()=>document.querySelectorAll('#queue-panel [data-onlyfy-song-menu]').length===120);
      await page.waitForTimeout(300);
      const busy=await page.evaluate(async()=>{
        const start=performance.now(), before=window.scans, panel=document.querySelector('#queue-panel');
        for(let i=0;i<60;i++){
          panel.firstElementChild.classList.toggle('animation-probe');
          panel.scrollTop=i*25;
          await new Promise(requestAnimationFrame);
        }
        return {scans:window.scans-before,ms:performance.now()-start};
      });
      assert.ok(busy.scans<=Math.ceil(busy.ms/120)+2,JSON.stringify(busy));
      // A late virtualized/replaced row must still acquire its native action.
      await page.locator('#queue-panel').evaluate((p,html)=>{p.lastElementChild.outerHTML=html;},rows(1));
      await page.waitForFunction(()=>document.querySelector('#queue-panel').lastElementChild.querySelector('[data-onlyfy-song-menu]'));
      assert.equal(await page.locator('#queue-panel [data-onlyfy-song-menu]').count(),120);
      await page.evaluate(()=>document.querySelector('[data-testid="queue-button"]').click());
      await page.waitForFunction(()=>document.querySelector('#queue-panel').hidden);
      console.log('PASS: '+(mobile?'mobile':'desktop')+' playback clock scans='+clock+'; busy queue scans='+busy.scans+' over '+Math.round(busy.ms)+'ms; 120 native song menus and recycled row.');
      await page.close();
    }
  } finally {await browser.close();}
})();
