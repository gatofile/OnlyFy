// Expose only real rendered Spotify items and their native controls to Android Auto.
(() => {
  "use strict";
  if (window !== window.top) return;
  const main = () => document.querySelector("#main-view,[data-testid=main-view],main");
  const library = () => document.querySelector("#Desktop_LeftSidebar_Id,.Root__nav-bar,[data-testid=left-sidebar]");
  const sleep = ms => new Promise(resolve => setTimeout(resolve, ms));
  const route = () => location.pathname.replace(/^\/intl-[a-z-]+(?=\/)/i,"");
  const clean = value => String(value || "").trim().replace(/\s+/g," ").slice(0,200);
  const label = el => clean(el?.getAttribute("aria-label") || el?.textContent || el?.getAttribute("title"));
  const path = value => {
    try {
      if (!value) return "";
      const uri = /^spotify:(track|artist|album|playlist):([A-Za-z0-9]{1,64})$/.exec(value);
      if (uri) return "/"+uri[1]+"/"+uri[2];
      const url = new URL(value,location.origin);
      const p=url.pathname.replace(/^\/intl-[a-z-]+(?=\/)/i,"");
      if (url.origin === location.origin && /^\/(?:track|artist|album|playlist)\/[A-Za-z0-9]{1,64}$|^\/collection\/tracks$/.test(p)) return p;
    } catch (_) {}
    return "";
  };
  const rowSelector = '[data-testid=tracklist-row],[data-testid=card],[role=row],[data-testid=your-library-item],[data-encore-id=listRow]';
  const trackRows='[data-testid=tracklist-row],[data-testid=queue-track],[data-testid=queue-track-row]';
  const libraryRows='[data-testid=your-library-item],[data-encore-id=listRow]';
  const titleSelector='[data-testid=internal-track-link],[data-testid=tracklist-row-title],[data-testid=card-title],[data-testid=your-library-item-title],[data-encore-id=text]';
  const playSelector='[data-testid=play-button],[data-testid=play-track-button],button[aria-label^="Play " i],button[aria-label^="Reproduzir " i],button[aria-label^="Pause " i],button[aria-label^="Pausar " i]';
  const actionPlay='[data-testid=action-bar] [data-testid=play-button],[data-testid=action-bar] button[aria-label^="Play" i],[data-testid=action-bar] button[aria-label^="Reproduzir" i],[data-testid=action-bar] button[aria-label^="Pause" i],[data-testid=action-bar] button[aria-label^="Pausar" i]';
  const itemPath = el => path(el?.getAttribute("href") || el?.getAttribute("data-uri") || el?.getAttribute("data-context-uri"));
  const candidates = root => [...new Set([...root.querySelectorAll("a[href]"),...root.querySelectorAll("[data-uri],[data-context-uri]")])];
  const localRows = new Map();
  function localId(kind,title,subtitle,source) {
    // A non-Spotify opaque identifier for a rendered row with no exposed URL.
    let hash=2166136261;
    for(const c of kind+"|"+title+"|"+subtitle+"|"+source) hash=Math.imul(hash^c.charCodeAt(0),16777619);
    return "/onlyfy-local/"+kind+"/"+(hash>>>0).toString(36);
  }
  function localKind(row, fallback) {
    const value=clean([row.getAttribute("aria-label"),row.getAttribute("data-testid"),
      ...[...row.querySelectorAll("[data-encore-id=text],small")].slice(0,3).map(label)].join(" "));
    if (/\b(?:playlist|lista de reprodução)\b/i.test(value)) return "playlist";
    if (/\b(?:album|álbum)\b/i.test(value)) return "album";
    if (/\b(?:artist|artista)\b/i.test(value)) return "artist";
    return fallback;
  }
  function entries(root, kind, source="", filtered=false) {
    if (!root) return [];
    const out = new Map(), represented=new Set();
    for (const a of candidates(root)) {
      const p=itemPath(a);
      if (!p || (kind && !p.startsWith("/"+kind+"/"))) continue;
      const row=a.closest(rowSelector);
      const title=label(a) || label(a.querySelector(titleSelector)) || label(row?.querySelector?.(titleSelector)) || clean(a.querySelector("img")?.alt);
      if (!title || out.has(p)) continue;
      const subtitle=clean(p.startsWith("/track/")?[...(row?.querySelectorAll('a[href*="/artist/"]')||[])].map(x=>x.textContent).join(", "):"");
      out.set(p,{path:p,title,subtitle});
      if(row) represented.add(row);
    }
    // Spotify's virtualized library and search may use divs/rows, not links.
    // These are user-visible real entries, not guessed Spotify IDs.
    for(const row of root.querySelectorAll(kind && kind!=="track" ? libraryRows : trackRows)) {
      if(represented.has(row)) continue;
      const realKind=kind==="track" || (!kind && row.matches(trackRows))?"track":localKind(row,filtered?kind:"");
      if(!realKind || (kind && kind!==realKind)) continue;
      const title=label(row.querySelector(titleSelector)) || clean(row.querySelector("img")?.alt) || label(row);
      if(!title) continue;
      const subtitle=clean([...row.querySelectorAll('a[href*="/artist/"]')].map(label).join(", "));
      const id=localId(realKind,title,subtitle,source);
      localRows.set(id,{row,source,kind:realKind,title,subtitle});
      if(localRows.size>500) localRows.delete(localRows.keys().next().value);
      out.set(id,{path:id,title,subtitle,source});
    }
    return [...out.values()].slice(0,100);
  }
  async function waitFor(fn,max=6500) {
    const until=Date.now()+max;
    do {const value=fn(); if(value) return value; await sleep(180);}while(Date.now()<until);
    return null;
  }
  class NavigationNeeded extends Error { constructor(target){super(target);this.target=target;} }
  async function navigate(target) {
    if(route()===target) return true;
    const before=main()?.textContent;
    const link=[...document.querySelectorAll("a[href]")].find(a=>itemPath(a)===target);
    const home=document.querySelector('[data-testid=home-button]');
    if(target==="/" && home) home.click();
    else if(link) link.click();
    else throw new NavigationNeeded(target);
    if(await waitFor(()=>route()===target && main() && main().textContent!==before,4000)) return true;
    if(route()===target && main()) return true;
    throw new NavigationNeeded(target);
  }
  async function collect(root,kind,source,filtered=false) {
    if(!root) return [];
    const out=new Map();
    const scroll=[root,...root.querySelectorAll("div")].filter(el=>el.clientHeight>70 && el.scrollHeight>el.clientHeight+20 && /auto|scroll/.test(getComputedStyle(el).overflowY))
      .sort((a,b)=>(b.scrollHeight-b.clientHeight)-(a.scrollHeight-a.clientHeight))[0];
    const old=scroll?.scrollTop;
    try {
      if(scroll) scroll.scrollTop=0;
      for(let i=0;i<8;i++) {
        if(scroll) await sleep(220);
        for(const entry of entries(root,kind,source,filtered)) out.set(entry.path,entry);
        if(!scroll || out.size>=100 || scroll.scrollTop+scroll.clientHeight>=scroll.scrollHeight-4) break;
        scroll.scrollTop+=Math.max(100,scroll.clientHeight-50);
      }
    } finally {if(scroll) scroll.scrollTop=old;}
    return [...out.values()].slice(0,100);
  }
  async function libraryBrowse(target) {
    if(!await waitFor(library)) return [];
    const root=library(), shortcut=document.querySelector("#onlyfy-library");
    const toggle=root.querySelector?.('[data-testid=collapse-library-button],[data-testid=expand-library-button],button[aria-label*="Expand Your Library" i]');
    if(shortcut?.getAttribute("aria-expanded")==="false") shortcut.click();
    else if(toggle && /expand|open|expandir/i.test(toggle.getAttribute("aria-label")||"")) toggle.click();
    const kind={playlists:"playlist",artists:"artist",albums:"album"}[target];
    const filters={playlists:/^(playlists|listas de reprodução)$/i,artists:/^(artists|artistas)$/i,albums:/^(albums|álbuns|albuns)$/i};
    const filterSelector='button,[role=tab],[role=button]';
    const active=el=>el.getAttribute("aria-pressed")==="true"||el.getAttribute("aria-selected")==="true";
    for(const element of root.querySelectorAll(filterSelector)) {
      if(active(element) && Object.entries(filters).some(([key,re])=>key!==target&&re.test(label(element)))) {
        element.click(); await sleep(250); break;
      }
    }
    const filter=await waitFor(()=>[...library().querySelectorAll(filterSelector)].find(el=>filters[target].test(label(el))),1500);
    if(filter&&!active(filter)) {filter.click();await sleep(350);}
    const filtered=!!filter;
    await waitFor(()=>entries(library(),kind,target,filtered).length,4000);
    return collect(library(),kind,target,filtered);
  }
  async function getLocal(id) {
    const saved=localRows.get(id);
    if (!saved) return null;
    const matches=row=>row?.isConnected &&
      (label(row.querySelector(titleSelector)) || clean(row.querySelector("img")?.alt) || label(row))===saved.title;
    if(matches(saved.row)) return saved.row;
    const librarySource=["playlists","artists","albums"].includes(saved.source);
    if(librarySource) await libraryBrowse(saved.source);
    else if(saved.source && !saved.source.startsWith("/onlyfy-local/")) await navigate(saved.source);
    const root=librarySource?library():main();
    if(!root) return null;
    const scroll=[root,...root.querySelectorAll("div")].filter(el=>el.clientHeight>70 && el.scrollHeight>el.clientHeight+20 && /auto|scroll/.test(getComputedStyle(el).overflowY))
      .sort((a,b)=>(b.scrollHeight-b.clientHeight)-(a.scrollHeight-a.clientHeight))[0];
    if(scroll) scroll.scrollTop=0;
    for(let i=0;i<8;i++) {
      if(scroll) await sleep(220);
      entries(root,saved.kind,saved.source,librarySource);
      const row=localRows.get(id)?.row;
      if(matches(row)) return row;
      if(!scroll||scroll.scrollTop+scroll.clientHeight>=scroll.scrollHeight-4) break;
      scroll.scrollTop+=Math.max(100,scroll.clientHeight-50);
    }
    return null;
  }
  async function browse(target) {
    if(["playlists","artists","albums"].includes(target)) return libraryBrowse(target);
    let p=target==="home"?"/":target==="songs"?"/collection/tracks":path(target);
    if(target.startsWith("/onlyfy-local/") && !target.startsWith("/onlyfy-local/track/")) {
      const row=await getLocal(target);
      if(!row?.isConnected) return [];
      const before=route();
      (row.querySelector('a[href],[role=button]:not([aria-label^="Play" i]):not([aria-label^="Reproduzir" i])')||row).click();
      if(!await waitFor(()=>route()!==before && path(route()),5000)) return [];
      p=path(route());
    } else if(!p||!await navigate(p)) return [];
    await waitFor(()=>entries(main(),null,p).length||main()?.querySelector(actionPlay),5000);
    const items=await collect(main(),null,p);
    if(p!=="/" && !p.startsWith("/track/") && main()?.querySelector(actionPlay))
      items.unshift({path:p,title:"Play all",subtitle:"",playAll:true});
    return items.filter(x=>x.path!==p||x.playAll);
  }
  function clickPlay(button) {
    if(!button||button.disabled) return false;
    if(!/^(pause|pausar)/i.test(button.getAttribute("aria-label")||"")) button.click();
    return true;
  }
  function trackButton(target) {
    for(const a of main()?candidates(main()):[]) {
      if(itemPath(a)!==target) continue;
      const b=a.closest("[data-testid=tracklist-row],[role=row]")?.querySelector(playSelector);
      if(b) return b;
    }
    return null;
  }
  async function play(target) {
    if(target.startsWith("/onlyfy-local/track/")) {
      const row=await getLocal(target);
      if(!row?.isConnected) return false;
      if(clickPlay(row.querySelector(playSelector))) return true;
      // Track rows normally expose a play button on hover; ask the row to reveal it.
      row.dispatchEvent(new MouseEvent("mouseover",{bubbles:true}));
      return clickPlay(await waitFor(()=>row.querySelector(playSelector),2000));
    }
    const p=path(target);
    if(!p) return false;
    if(p.startsWith("/track/")&&clickPlay(trackButton(p))) return true;
    if(!await navigate(p)) return false;
    return clickPlay(await waitFor(()=>main()?.querySelector(actionPlay)||(p.startsWith("/track/")&&trackButton(p)),5000));
  }
  async function search(query) {
    const wanted=clean(query);
    if(!wanted) return false;
    const target="/search/"+encodeURIComponent(wanted);
    if(route()!==target) {
      document.querySelector('[data-testid=search-icon]')?.click();
      const input=await waitFor(()=>document.querySelector('[data-testid=search-input],input[role=searchbox],input[type=search]'),1500);
      if(input) {
        Object.getOwnPropertyDescriptor(HTMLInputElement.prototype,"value").set.call(input,wanted);
        input.dispatchEvent(new Event("input",{bubbles:true}));
        input.dispatchEvent(new KeyboardEvent("keydown",{key:"Enter",code:"Enter",bubbles:true}));
      }
      if(!await waitFor(()=>route()===target,3000)) throw new NavigationNeeded(target);
    }
    const matches=await waitFor(()=>{const items=entries(main(),"track",target);return items.length&&items;},6000);
    if(!matches) return false;
    const normalized=wanted.toLowerCase();
    const match=matches.find(x=>clean(x.title+" "+x.subtitle).toLowerCase()===normalized||x.title.toLowerCase()===normalized)
      ||matches.find(x=>normalized.includes(x.title.toLowerCase())&&x.subtitle&&normalized.includes(x.subtitle.toLowerCase()));
    return match?play(match.path):false;
  }
  async function resume() {
    return clickPlay(await waitFor(()=>document.querySelector('[data-testid=control-button-playpause],[data-testid=play-pause-button]'),2500));
  }
  let serial=Promise.resolve(), port=null;
  function connect() {
    let current;
    try {current=browser.runtime.connectNative("onlyfy-car");}
    catch (_) {setTimeout(connect,2000);return;}
    port=current;
    current.onMessage.addListener(request=>{
      if(!Number.isInteger(request?.id)||typeof request.target!=="string") return;
      serial=serial.then(async()=>{
        const result={id:request.id,ok:false,items:[]};
        const local=/^\/onlyfy-local\/(track|artist|album|playlist)\/[a-z0-9]+$/.exec(request.target);
        if(local && !localRows.has(request.target) && request.entry && typeof request.entry.source==="string") {
          const source=request.entry.source, title=clean(request.entry.title), subtitle=clean(request.entry.subtitle);
          if(title && (["playlists","artists","albums","/"].includes(source)||path(source)||/^\/search\/[^/?#]{1,600}$/.test(source)) &&
              localId(local[1],title,subtitle,source)===request.target)
            localRows.set(request.target,{row:null,source,kind:local[1],title,subtitle});
        }
        try {
          if(request.action==="browse") {result.items=await browse(request.target);result.ok=true;}
          else if(request.action==="play") result.ok=await play(request.target);
          else if(request.action==="search") result.ok=await search(request.target);
          else if(request.action==="resume") result.ok=await resume();
        } catch(error) {
          if(error instanceof NavigationNeeded) result.redirect=error.target;
        }
        try {current.postMessage(result);}catch(_){}
      });
    });
    current.onDisconnect?.addListener(()=>{
      if(port!==current) return;
      port=null;setTimeout(connect,1000);
    });
    try {current.postMessage({ready:true});}catch(_){}
  }
  connect();
})();
