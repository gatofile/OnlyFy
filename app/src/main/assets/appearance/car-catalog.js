// Explicit catalog requests; reads rendered page items only. No account tokens or private API calls.
(() => {
  "use strict";
  if(window!==window.top)return;
  let currentToken;
  const main = () => document.querySelector("#main-view") || document.querySelector("[data-testid=main-view],[data-testid=main-view-container],main,.Root__main-view");
  const library = () => document.querySelector("#Desktop_LeftSidebar_Id") || document.querySelector("[data-testid=your-library], [data-testid=left-sidebar], .Root__nav-bar");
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
      if (url.origin === location.origin && /^(?:\/(?:track|artist|album|playlist)\/[A-Za-z0-9]{1,64}|\/collection\/tracks|\/(?:genre|section)\/[A-Za-z0-9_-]{1,128})$/.test(p)) return p;
    } catch (_) {}
    return "";
  };
  const rowSelector = '[data-testid=tracklist-row],[data-testid=card],[role=row],[data-testid=your-library-item],[data-encore-id=listRow],[data-testid=library-item],[data-testid=your-library-item-container]';
  const trackRows='[data-testid=tracklist-row],[data-testid=queue-track],[data-testid=queue-track-row]';
  const libraryRows='[data-testid=your-library-item],[data-encore-id=listRow],[data-testid=library-item],[data-testid=your-library-item-container],[role=listitem]';
  const cards='[data-testid=card],[data-encore-id=card],[data-testid=entity-card]';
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
  function visual(row,link,p,source) {
    const img=row?.querySelector?.("img") || link?.querySelector?.("img");
    let artwork="";
    try {
      const url=new URL(img?.currentSrc||img?.getAttribute?.("src")||"",location.origin);
      if(url.protocol==="https:"&&/^(i|mosaic)\.scdn\.co$|^(image-cdn-ak|image-cdn-fa|wrapped-images)\.spotifycdn\.com$/.test(url.hostname))artwork=url.href;
    } catch(_) {}
    const section=(row||link)?.closest?.("section,[data-testid=home-shelf]");
    const heading=section?.querySelector?.("h2,h3,[data-testid=section-title]");
    const kind=p.includes("/onlyfy-local/")?p.split("/")[2]:p.split("/")[1];
    const group=source.startsWith("/search/")?({track:"Songs",album:"Albums",artist:"Artists",playlist:"Playlists"}[kind]||"Music"):
      (source==="/"||source==="/search")?label(heading):"";
    return {artwork,group};
  }
  function entries(root, kind, source="", filtered=false) {
    if (!root) return [];
    const out = new Map(), represented=new Set();
    for (const a of candidates(root)) {
      const p=itemPath(a);
      if (!p || (kind && !p.startsWith("/"+kind+"/"))) continue;
      const row=a.closest(rowSelector);
      const title=label(a.querySelector(titleSelector)) || label(a) || label(row?.querySelector?.(titleSelector)) || clean(a.querySelector("img")?.alt);
      if (!title || out.has(p)) continue;
      const subtitle=clean(p.startsWith("/track/")?[...(row?.querySelectorAll('a[href*="/artist/"]')||[])].map(x=>x.textContent).join(", "):"");
      out.set(p,{path:p,title,subtitle,...visual(row,a,p,source)});
      if(row && (!row.matches?.(trackRows) || p.startsWith("/track/"))) represented.add(row);
    }
    // Spotify's virtualized library and search may use divs/rows, not links.
    // These are user-visible real entries, not guessed Spotify IDs.
    for(const row of root.querySelectorAll(kind && kind!=="track" ? libraryRows : kind==="track" ? trackRows : trackRows+","+cards+","+libraryRows)) {
      if(represented.has(row)) continue;
      const realKind=kind==="track" || (!kind && row.matches(trackRows))?"track":localKind(row,filtered?kind:"");
      if(!realKind || (kind && kind!==realKind)) continue;
      const title=label(row.querySelector(titleSelector)) || clean(row.querySelector("img")?.alt) || label(row);
      if(!title) continue;
      const subtitle=clean([...row.querySelectorAll('a[href*="/artist/"]')].map(label).join(", "));
      const id=localId(realKind,title,subtitle,source);
      localRows.set(id,{row,source,kind:realKind,title,subtitle});
      if(localRows.size>500) localRows.delete(localRows.keys().next().value);
      out.set(id,{path:id,title,subtitle,source,...visual(row,null,id,source)});
    }
    return [...out.values()].slice(0,100);
  }
  async function waitFor(fn,max=6500) {
    const until=Date.now()+max;
    do {if(currentToken?.cancelled)return null;const value=fn(); if(value) return value; await sleep(100);}while(Date.now()<until);
    return null;
  }
  class NavigationNeeded extends Error { constructor(target){super(target);this.target=target;} }
  async function navigate(target) {
    if(route()===target) return true;
    const before=main()?.textContent;
    if(target.startsWith("/search/")){
      const searchBox=document.querySelector('[data-testid="search-input"],input[role="searchbox"],input[type="search"]');
      if(searchBox && typeof HTMLInputElement!=="undefined"){
        try{
          Object.getOwnPropertyDescriptor(HTMLInputElement.prototype,"value").set.call(searchBox,decodeURIComponent(target.slice(8)));
          searchBox.dispatchEvent(new Event("input",{bubbles:true}));
          if(await waitFor(()=>route()===target && main()?.textContent!==before,2500)) return true;
        }catch(_){}
      }
    }
    const link=[...document.querySelectorAll("a[href]")].find(a=>itemPath(a)===target);
    const home=document.querySelector('[data-testid=home-button]');
    if(currentToken?.cancelled) return false;
    if(target==="/" && home) home.click();
    else if(link) link.click();
    else throw new NavigationNeeded(target);
    if(await waitFor(()=>route()===target && main() && main().textContent!==before,4000)) return true;
    if(route()===target && main()) return true;
    throw new NavigationNeeded(target);
  }
  async function collect(root,kind,source,filtered=false,progress=null,allowScroll=true) {
    if(!root || currentToken?.cancelled) return [];
    const out=new Map();
    for(const entry of entries(root,kind,source,filtered))out.set(entry.path,entry);
    if(!allowScroll)return [...out.values()].slice(0,100);
    const scroll=[root,...root.querySelectorAll("div")].filter(el=>el.clientHeight>70 && el.scrollHeight>el.clientHeight+20 && /auto|scroll/.test(getComputedStyle(el).overflowY))
      .sort((a,b)=>(b.scrollHeight-b.clientHeight)-(a.scrollHeight-a.clientHeight))[0];
    const old=scroll?.scrollTop;
    try {
      if(scroll && out.size && progress)progress([...out.values()].slice(0,100));
      if(scroll) scroll.scrollTop=0;
      for(let i=0;i<8 && !currentToken?.cancelled;i++) {
        if(scroll) await sleep(125);
        for(const entry of entries(root,kind,source,filtered)) out.set(entry.path,entry);
        if(!scroll || out.size>=100 || scroll.scrollTop+scroll.clientHeight>=scroll.scrollHeight-4) break;
        scroll.scrollTop+=Math.max(100,scroll.clientHeight-50);
      }
    } finally {if(scroll) scroll.scrollTop=old;}
    return [...out.values()].slice(0,100);
  }
  async function libraryBrowse(target,progress=null,allowScroll=true) {
    if(!await waitFor(library)) return [];
    if(currentToken?.cancelled)return [];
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
        element.click(); await sleep(120);
      }
    }
    const findFilter=()=>filters[target]&&[...(library()?.querySelectorAll(filterSelector)||[])].find(el=>filters[target].test(label(el)));
    const filter=findFilter() || (!entries(library(),kind,target).length?await waitFor(findFilter,1000):null);
    if(filter&&!active(filter)) {filter.click();await sleep(120);}
    const filtered=!!filter;
    await waitFor(()=>entries(library(),kind,target,filtered).length,6500);
    return collect(library(),kind,target,filtered,progress,allowScroll);
  }
  async function getLocal(id) {
    const saved=localRows.get(id);
    if (!saved) return null;
    const matches=row=>row?.isConnected &&
      (label(row.querySelector(titleSelector)) || clean(row.querySelector("img")?.alt) || label(row))===saved.title;
    if(matches(saved.row)) return saved.row;
    const librarySource=["library","playlists","artists","albums"].includes(saved.source);
    if(saved.source==="queue")return null;
    if(librarySource) await libraryBrowse(saved.source);
    else if(saved.source && !saved.source.startsWith("/onlyfy-local/")) await navigate(saved.source);
    const root=librarySource?library():main();
    if(!root) return null;
    const scroll=[root,...root.querySelectorAll("div")].filter(el=>el.clientHeight>70 && el.scrollHeight>el.clientHeight+20 && /auto|scroll/.test(getComputedStyle(el).overflowY))
      .sort((a,b)=>(b.scrollHeight-b.clientHeight)-(a.scrollHeight-a.clientHeight))[0];
    if(scroll) scroll.scrollTop=0;
    for(let i=0;i<8 && !currentToken?.cancelled;i++) {
      if(scroll) await sleep(220);
      entries(root,saved.kind,saved.source,librarySource);
      const row=localRows.get(id)?.row;
      if(matches(row)) return row;
      if(!scroll||scroll.scrollTop+scroll.clientHeight>=scroll.scrollHeight-4) break;
      scroll.scrollTop+=Math.max(100,scroll.clientHeight-50);
    }
    return null;
  }
  async function browse(target,progress=null,allowScroll=true) {
    if(["library","playlists","artists","albums"].includes(target)) return libraryBrowse(target,progress,allowScroll);
    if(target==="queue"){
      const panel=()=>document.querySelector('[data-testid="queue-panel"],[data-testid="queue-container"],#queue-panel,[data-testid="queue-page"],[data-testid="queue-tracklist"],.main-queue-queue');
      if(!panel()){
        const button=document.querySelector('[data-testid="control-button-queue"],[data-testid="queue-button"]');
        if(button&&!currentToken?.cancelled)button.click();
      }
      // A mounted queue shell is not the same as a loaded list. Wait for
      // existing rendered rows, including when the panel opens asynchronously.
      const items=await waitFor(()=>{
        const root=panel();
        const rows=root?entries(root,"track","queue"):[];
        return rows.length?rows:null;
      },5000);
      return items||[];
    }
    let p=target==="home"?"/":target==="search"?"/search":target==="songs"?"/collection/tracks":path(target);
    if(target.startsWith("/onlyfy-local/") && !target.startsWith("/onlyfy-local/track/")) {
      const row=await getLocal(target);
      if(!row?.isConnected) return [];
      const before=route();
      (row.querySelector('a[href],[role=button]:not([aria-label^="Play" i]):not([aria-label^="Reproduzir" i])')||row).click();
      if(!await waitFor(()=>route()!==before && path(route()),5000)) return [];
      p=path(route());
    } else if(!p||!await navigate(p)) return [];
    await waitFor(()=>entries(main(),null,p).length||main()?.querySelector(actionPlay),5000);
    const decorate=items=>{
      if(/^\/(album|artist|playlist)\//.test(p) || p==="/collection/tracks") {
        if(main()?.querySelector(actionPlay))
          return [{path:p,title:"Play all",subtitle:"",playAll:true},...items.filter(x=>x.path!==p)];
      }
      return items.filter(x=>x.path!==p||x.playAll);
    };
    const items=await collect(main(),null,p,false,progress?items=>progress(decorate(items)):null,allowScroll);
    return decorate(items);
  }
  function clickPlay(button) {
    if(!button||button.disabled||button.getAttribute("aria-disabled")==="true"||currentToken?.cancelled) return false;
    if(!/^(pause|pausar)/i.test(button.getAttribute("aria-label")||"")) { if(currentToken)currentToken.clicked=true;button.click(); }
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
    if(!p || /^\/(genre|section)\//.test(p)) return false;
    if(p.startsWith("/track/")) {
      if(clickPlay(trackButton(p))) return true;
      const link=main() && candidates(main()).find(a=>itemPath(a)===p);
      const row=link?.closest("[data-testid=tracklist-row],[role=row]");
      if(row) {
        row.dispatchEvent(new MouseEvent("mouseover",{bubbles:true}));
        if(clickPlay(await waitFor(()=>row.querySelector(playSelector),1000)))return true;
      }
    }
    if(!await navigate(p)) return false;
    return clickPlay(await waitFor(()=>main()?.querySelector(actionPlay)||(p.startsWith("/track/")&&trackButton(p)),5000));
  }
  async function searchBrowse(query,allowScroll=true) {
    const wanted=clean(query);
    if(!wanted)return [];
    const target="/search/"+encodeURIComponent(wanted);
    if(!await navigate(target))return [];
    await waitFor(()=>entries(main(),null,target).length,5500);
    const results=await collect(main(),null,target,false,null,allowScroll);
    const ranks={Songs:0,Albums:1,Artists:2,Playlists:3};
    return results.sort((a,b)=>(ranks[a.group]??4)-(ranks[b.group]??4));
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

  globalThis.onlyfyCatalog = async (request, token) => {
    currentToken=token;
    try{
      const target=request.target;
      if(typeof target!=="string"||target.length>1800)return {ok:false};
      const local=/^\/onlyfy-local\/(track|artist|album|playlist)\/[a-z0-9]+$/.exec(target);
      if(local&&!localRows.has(target)&&request.entry){
        const {source,title,subtitle}=request.entry;
        if(typeof source==="string"&&typeof title==="string"&&typeof subtitle==="string"&&
          (["library","playlists","artists","albums","/","/search","queue"].includes(source)||path(source)||/^\/search\/[^/?#]{1,600}$/.test(source))&&
          localId(local[1],clean(title),clean(subtitle),source)===target)
          localRows.set(target,{row:null,source,kind:local[1],title:clean(title),subtitle:clean(subtitle)});
      }
      if(request.action==="browse"){
        const items=await browse(target,null,request.allowScroll===true);
        return {ok:items.length>0,items};
      }
      if(request.action==="searchBrowse"){
        const items=await searchBrowse(target,request.allowScroll===true);
        return {ok:items.length>0,items};
      }
      if(request.action==="play"){
        const ok=await play(target);
        return {ok};
      }
      if(request.action==="search")return {ok:await search(target)};
      return {ok:false};
    }catch(error){return error instanceof NavigationNeeded?{ok:false,redirect:error.target}:{ok:false};}
    finally{currentToken=null;}
  };
})();