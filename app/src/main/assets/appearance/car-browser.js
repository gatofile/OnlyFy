// Expose real, rendered library entries to Android Auto. Never read credentials or call private APIs.
(() => {
  "use strict";
  if (window !== window.top) return;
  let port;
  try { port = browser.runtime.connectNative("onlyfy-car"); } catch (_) { return; }
  const main = () => document.querySelector("#main-view,[data-testid=main-view],main");
  const library = () => document.querySelector("#Desktop_LeftSidebar_Id,.Root__nav-bar,[data-testid=left-sidebar]");
  const sleep = ms => new Promise(resolve => setTimeout(resolve, ms));
  const path = value => {
    try {
      if (!value) return "";
      const uri = /^spotify:(track|artist|album|playlist):([A-Za-z0-9]{1,64})$/.exec(value);
      if (uri) return "/"+uri[1]+"/"+uri[2];
      const url = new URL(value,location.origin);
      if (url.origin === location.origin && /^\/(?:track|artist|album|playlist)\/[A-Za-z0-9]{1,64}$|^\/collection\/tracks$/.test(url.pathname)) return url.pathname;
    } catch (_) {}
    return "";
  };
  const clean = value => (value || "").trim().replace(/\s+/g," ").slice(0,200);
  const rowSelector = '[data-testid=tracklist-row],[data-testid=card],[role=row],[data-testid=your-library-item],[data-encore-id=listRow]';
  const itemPath = el => path(el.getAttribute("href") || el.getAttribute("data-uri") || el.getAttribute("data-context-uri"));
  const label = el => clean(el?.textContent || el?.getAttribute("aria-label") || el?.getAttribute("title"));
  function candidates(root) {
    return [...new Set([...root.querySelectorAll("a[href]"),...root.querySelectorAll("[data-uri],[data-context-uri]")])];
  }
  function entries(root, kind) {
    if (!root) return [];
    const out = new Map();
    for (const a of candidates(root)) {
      const p = itemPath(a);
      if (!p || (kind && !p.startsWith("/"+kind+"/"))) continue;
      const row = a.closest(rowSelector);
      const titleNode = a.querySelector('[data-testid=internal-track-link],[data-testid=tracklist-row-title],[data-encore-id=text]') ||
        row?.querySelector?.('[data-testid=internal-track-link],[data-testid=tracklist-row-title],[data-encore-id=text]');
      const title = (a.getAttribute("href") ? label(a) : label(titleNode)) || label(a) || clean(a.querySelector("img")?.alt);
      if (!title || out.has(p)) continue;
      const subtitle = clean(p.startsWith("/track/") ? [...(row?.querySelectorAll('a[href*="/artist/"]') || [])].map(x=>x.textContent).join(", ") : "");
      out.set(p,{path:p,title,subtitle});
    }
    return [...out.values()].slice(0,100);
  }
  async function waitFor(fn, max = 7000) {
    const until = Date.now()+max;
    do { const value=fn(); if(value) return value; await sleep(200); } while(Date.now()<until);
    return null;
  }
  async function navigate(target) {
    if (location.pathname === target) { await sleep(300); return true; }
    const before = main()?.textContent;
    const link = [...document.querySelectorAll("a[href]")].find(a => itemPath(a) === target);
    if (target === "/" && document.querySelector('[data-testid=home-button]')) document.querySelector('[data-testid=home-button]').click();
    else if (link) link.click();
    else {
      history.pushState({}, "", target);
      window.dispatchEvent(new PopStateEvent("popstate",{state:history.state}));
    }
    return !!(await waitFor(() => location.pathname === target && main() && main().textContent !== before));
  }
  async function collect(root, kind) {
    if (!root) return [];
    const out = new Map();
    const scroll = [root,...root.querySelectorAll("div")].find(el => el.clientHeight > 90 && el.scrollHeight > el.clientHeight + 20 && /auto|scroll/.test(getComputedStyle(el).overflowY));
    const old = scroll?.scrollTop;
    try {
      if(scroll) scroll.scrollTop=0;
      for(let i=0;i<5;i++) {
        if(scroll) await sleep(250);
        for(const entry of entries(root,kind)) out.set(entry.path,entry);
        if(!scroll || out.size>=100 || scroll.scrollTop+scroll.clientHeight>=scroll.scrollHeight-4) break;
        scroll.scrollTop+=Math.max(100,scroll.clientHeight-50);
      }
    } finally { if(scroll) scroll.scrollTop=old; }
    return [...out.values()].slice(0,100);
  }
  async function browse(target) {
    if (["playlists","artists","albums"].includes(target)) {
      if (!await waitFor(library)) return [];
      // Some layouts collapse the library; use the existing native toggle if needed.
      const root = library();
      const shortcut = document.querySelector("#onlyfy-library");
      const toggle = root.querySelector?.('[data-testid=collapse-library-button],[data-testid=expand-library-button],button[aria-label*="Expand Your Library" i]');
      if (shortcut?.getAttribute("aria-expanded") === "false") shortcut.click();
      else if (toggle && /expand|open|expandir/i.test(toggle.getAttribute("aria-label") || "")) toggle.click();
      const kind = {playlists:"playlist",artists:"artist",albums:"album"}[target];
      const filters = {playlists:/^(playlists|listas de reprodução)$/i,artists:/^(artists|artistas)$/i,albums:/^(albums|álbuns|albuns)$/i};
      const filterSelector = 'button,[role=tab],[role=button]';
      const active = el => el.getAttribute("aria-pressed") === "true" || el.getAttribute("aria-selected") === "true";
      // Spotify's library filters can remain selected across requests.
      // Clear a different selected category first, via its own control.
      for (const element of root.querySelectorAll(filterSelector)) {
        if (active(element) && Object.entries(filters).some(([key,re]) => key !== target && re.test(label(element)))) {
          element.click(); await sleep(250); break;
        }
      }
      const filter = await waitFor(() => [...library().querySelectorAll(filterSelector)].find(el => filters[target].test(label(el))), 1000);
      if (filter && !active(filter)) {
        filter.click();
        await sleep(350);
      }
      await waitFor(() => entries(library(),kind).length, 3500);
      return collect(library(),kind);
    }
    const p = target === "home" ? "/" : target === "songs" ? "/collection/tracks" : path(target);
    if (!p || !await navigate(p)) return [];
    await waitFor(() => entries(main()).length, 3500);
    const items = await collect(main());
    if(p!=="/" && !p.startsWith("/track/")) {
      const play=main()?.querySelector('[data-testid=action-bar] [data-testid=play-button], [data-testid=action-bar] button[aria-label^="Play" i]');
      if(play) items.unshift({path:p,title:"Play all",subtitle:"",playAll:true});
    }
    return items.filter(x=>x.path!==p || x.playAll);
  }
  const playSelector = '[data-testid=play-button],[data-testid=play-track-button],button[aria-label^="Play " i],button[aria-label^="Reproduzir " i]';
  function clickPlay(button) {
    if(!button || button.disabled) return false;
    if(!/^(pause|pausar)/i.test(button.getAttribute("aria-label")||"")) button.click();
    return true;
  }
  function trackButton(target) {
    for(const a of main() ? candidates(main()) : []) {
      if(itemPath(a)!==target) continue;
      const row=a.closest("[data-testid=tracklist-row],[role=row]");
      const b=row?.querySelector(playSelector);
      if(b) return b;
    }
    return null;
  }
  async function play(target) {
    const p=path(target);
    if(!p) return false;
    if (p.startsWith("/track/") && clickPlay(trackButton(p))) return true;
    if (!await navigate(p)) return false;
    return clickPlay(await waitFor(() => main()?.querySelector('[data-testid=action-bar] [data-testid=play-button],[data-testid=action-bar] button[aria-label^="Play" i],[data-testid=action-bar] button[aria-label^="Reproduzir" i]') || (p.startsWith("/track/") && trackButton(p)), 5000));
  }
  async function search(query) {
    document.querySelector('[data-testid=search-icon]')?.click();
    const input=await waitFor(()=>document.querySelector('[data-testid=search-input],input[role=searchbox],input[type=search]'));
    if(!input || !clean(query)) return false;
    Object.getOwnPropertyDescriptor(HTMLInputElement.prototype,"value").set.call(input,query);
    input.dispatchEvent(new Event("input",{bubbles:true}));
    input.dispatchEvent(new KeyboardEvent("keydown",{key:"Enter",code:"Enter",bubbles:true}));
    const matches=await waitFor(()=> location.pathname.startsWith("/search/") && entries(main(),"track").length && entries(main(),"track"),7000);
    if (!matches) return false;
    // Prefer exact names, and never autoplay an unrelated result.
    const normalized=clean(query).toLowerCase();
    const match=matches.find(x=>clean(x.title+" "+x.subtitle).toLowerCase()===normalized || x.title.toLowerCase()===normalized)
      || matches.find(x=>normalized.includes(x.title.toLowerCase()) && x.subtitle && normalized.includes(x.subtitle.toLowerCase()));
    return match ? play(match.path) : false;
  }
  let serial=Promise.resolve();
  port.onMessage.addListener(request => {
    if (!Number.isInteger(request?.id) || typeof request.target!=="string") return;
    serial=serial.then(async()=>{
      let result={id:request.id,ok:false,items:[]};
      try {
        if(request.action==="browse") {result.items=await browse(request.target);result.ok=true;}
        else if(request.action==="play") result.ok=await play(request.target);
        else if(request.action==="search") result.ok=await search(request.target);
      } catch (_) {}
      try {port.postMessage(result);} catch (_) {}
    });
  });
})();
