// Public, signed-out desktop site with phone dimensions. Never starts playback.
const { chromium } = require('playwright-core');
const fs = require('node:fs');
const assert = require('node:assert/strict');
const assets = 'app/src/main/assets/appearance/';
async function run(browser) {
  fs.mkdirSync('phone-screens', {recursive:true});
  const page = await browser.newPage({ viewport:{width:390,height:844}, hasTouch:true, isMobile:true });
  await page.addInitScript(() => {
    window.browser = {storage:{local:{get:async () => ({onlyfyMobileLayout:true})}}};
    window.prompt = () => null;
  });
  await page.addInitScript({path:assets+'mobile-layout.js'});
  async function capture(name) {
    await page.waitForTimeout(1400);
    const metrics = await page.evaluate(() => {
      const result = {width:innerWidth,height:innerHeight};
      for (const selector of ['#global-nav-bar','[data-testid=login-button]','#main-view',
        '#Desktop_LeftSidebar_Id','[data-testid=now-playing-bar]','[data-testid=component-shelf]',
        '[data-testid=tracklist-row]','[data-testid=more-button]','[data-testid=card-image]']) {
        const el = document.querySelector(selector);
        if (!el) continue;
        const {x,y,width,height} = el.getBoundingClientRect();
        result[selector] = [x,y,width,height,el.scrollWidth].map(Math.round);
      }
      return result;
    });
    console.log(name, JSON.stringify(metrics));
    await page.screenshot({path:'phone-screens/'+name+'.jpg',quality:80});
    if (name.startsWith('home')) {
      const overflow = await page.evaluate(()=>[...document.querySelectorAll(
        '#main-view, main, [data-testid=home-page], [data-testid=home-page] [data-testid=carousel-scroller]'
      )].filter(el=>el.scrollWidth>el.clientWidth+1).map(el=>el.dataset.testid||el.tagName));
      assert.deepEqual(overflow, [], 'Lateral overflow on Home');
      const scroll = await page.locator('#main-view').evaluate(pane=>{
        const nodes=[pane,...pane.querySelectorAll('div,main,section,nav')].filter(el=>
          el.clientHeight>0 && el.scrollHeight>el.clientHeight+2 &&
          /^(auto|scroll|overlay)$/.test(getComputedStyle(el).overflowY));
        const owners=nodes.filter(el=>el.hasAttribute('data-onlyfy-scroll-owner'));
        return {nodes:nodes.map(el=>[el.id||el.className.toString().slice(0,90),el.clientHeight,el.scrollHeight,getComputedStyle(el).scrollbarWidth]),
          bars:nodes.filter(el=>getComputedStyle(el).scrollbarWidth!=='none').length,
          owners:owners.length,scrolled:owners.some(el=>{const before=el.scrollTop;el.scrollTop=before+200;const moved=el.scrollTop>before;el.scrollTop=before;return moved;})};
      });
      console.log(name,'scroll',JSON.stringify(scroll));
      assert.equal(scroll.bars,1);
      assert.equal(scroll.owners,1);
      assert.ok(scroll.scrolled,'Home must remain scrollable');
    }
    for (const selector of ['#main-view','#global-nav-bar','[data-testid=now-playing-bar]']) {
      const [x,y,w,h] = metrics[selector];
      assert.ok(x>=-1 && y>=-1 && w>=metrics.width-2 && x+w<=metrics.width+1 &&
        h>0 && y+h<=metrics.height+1, name+' viewport: '+selector);
    }
    if (name.startsWith('home')) assert.ok(metrics['[data-testid=card-image]'][2]>=100);
    if (name.startsWith('library')) assert.equal(metrics['#Desktop_LeftSidebar_Id'][2],metrics.width);
    if (name.startsWith('album')) {
      const [x,,w] = metrics['[data-testid=tracklist-row]'];
      assert.ok(x>=0 && w>0 && x+w<=metrics.width);
    }
  }
  await page.goto('https://open.spotify.com/', {waitUntil:'domcontentloaded'});
  await page.addStyleTag({path:assets+'dark.css'});
  await page.locator('[data-testid=card-image]').first().waitFor({timeout:25000});
  await capture('home390');
  await page.locator('[data-onlyfy-library-control]').tap({timeout:4000});
  await capture('library390');
  await page.locator('[data-onlyfy-library-control]').tap();
  await page.setViewportSize({width:320,height:640});
  await page.waitForTimeout(500);
  await capture('home320');
  const album = page.locator('main a[href*="/album/"]').first();
  if (!await album.count()) throw Error('Public album link unavailable');
  await album.tap({trial:true, timeout:5000});
  const url = new URL(await album.getAttribute('href'), page.url()).href;
  const search = page.locator('#global-nav-bar [data-testid=search-icon]').first();
  await search.tap({timeout:3000});
  const field = page.locator('#global-nav-bar [data-testid=search-input]');
  await field.fill('Piano',{timeout:3000});
  await page.locator('[data-testid=tracklist-row]').first().waitFor({timeout:15000});
  await capture('search320');
  await field.blur();
  await capture('results320');
  const title = page.locator('[data-testid=tracklist-row] > [role=gridcell]:first-child:nth-last-child(2)').first();
  if (await title.count()) assert.ok((await title.boundingBox()).width > 100);
  await page.locator('[data-testid=home-button]').tap();
  await capture('return320');
  await page.locator('[data-onlyfy-library-control]').tap({timeout:3000});
  await page.locator('html.onlyfy-library-open [data-onlyfy-library-control]').tap({timeout:3000});
  await page.setViewportSize({width:390,height:844});
  await page.goto(url,{waitUntil:'domcontentloaded'});
  await page.addStyleTag({path:assets+'dark.css'});
  await page.locator('[data-testid=tracklist-row]').first().waitFor({timeout:15000});
  for (const [width,height] of [[390,844],[320,640],[430,932],[844,390]]) {
    await page.setViewportSize({width,height});
    await capture('album'+width);
    if(width===320) {
      await page.locator('[data-testid=action-bar-row] [data-testid=more-button]').first().tap({timeout:4000});
      await capture('menu320');
      assert.equal(await page.locator('#onlyfy-mobile-layout-toggle').count(),0);
      const popup = page.locator('[role=menu]:visible').first();
      await popup.waitFor({timeout:3000});
      assert.ok(await popup.evaluate(el=>el.scrollWidth<=el.clientWidth+1));
      await page.keyboard.press('Escape');
    }
  }
}
(async () => {
  const browser = await chromium.launch({executablePath:process.env.CHROME});
  try { await run(browser); } finally { await browser.close(); }
})();
