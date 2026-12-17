// Public, signed-out desktop site with phone dimensions. Never starts playback.
const { chromium } = require('playwright-core');
const fs = require('node:fs');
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
    const shot = await page.screenshot({path:'phone-screens/'+name+'.jpg',quality:55});
    if (name.endsWith('390')) {
      // Small preview in the CI log for clients without artifact downloads.
      for (const part of shot.toString('base64').match(/.{1,6000}/g)) console.log('preview-'+name+' '+part);
    }
  }
  await page.goto('https://open.spotify.com/', {waitUntil:'domcontentloaded'});
  await page.addStyleTag({path:assets+'dark.css'});
  await page.locator('#main-view').waitFor({timeout:20000}).catch(()=>{});
  await capture('home390');
  await page.locator('#onlyfy-library').tap({timeout:4000});
  await capture('library390');
  await page.locator('#onlyfy-library').tap();
  const album = page.locator('main a[href*="/album/"]').first();
  if (!await album.count()) throw Error('Public album link unavailable');
  await page.goto(new URL(await album.getAttribute('href'), page.url()).href, {waitUntil:'domcontentloaded'});
  await page.addStyleTag({path:assets+'dark.css'});
  await page.locator('[data-testid=tracklist-row]').first().waitFor({timeout:15000});
  for (const [width,height] of [[390,844],[320,640],[430,932],[844,390]]) {
    await page.setViewportSize({width,height});
    await capture('album'+width);
  }
}
(async () => {
  const browser = await chromium.launch({executablePath:process.env.CHROME});
  try { await run(browser); } finally { await browser.close(); }
})();
