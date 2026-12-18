// Expose only real rendered Spotify items and their native controls to Android Auto.
(() => {
  "use strict";
  if (window !== window.top) return;
  const main = () => document.querySelector("#main-view") || document.querySelector("[data-testid=main-view],main,.Root__main-view");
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
      if (url.origin === location.origin && /^\/(?:track|artist|album|playlist)\/[A-Za-z0-9]{1,64}$|^\/collection\/tracks$|^\/(?:genre|section)\/[A-Za-z0-9_-]{1,128}$/.test(p)) return p;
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
    do {const value=fn(); if(value) return value; await sleep(100);}while(Date.now()<until);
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
  async function collect(root,kind,source,filtered=false,progress=null,allowScroll=true) {
    if(!root) return [];
    const out=new Map();
    for(const entry of entries(root,kind,source,filtered))out.set(entry.path,entry);
    if(!allowScroll)return [...out.values()].slice(0,100);
    const scroll=[root,...root.querySelectorAll("div")].filter(el=>el.clientHeight>70 && el.scrollHeight>el.clientHeight+20 && /auto|scroll/.test(getComputedStyle(el).overflowY))
      .sort((a,b)=>(b.scrollHeight-b.clientHeight)-(a.scrollHeight-a.clientHeight))[0];
    const old=scroll?.scrollTop;
    try {
      if(scroll && out.size && progress)progress([...out.values()].slice(0,100));
      if(scroll) scroll.scrollTop=0;
      for(let i=0;i<8;i++) {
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
  async function browse(target,progress=null,allowScroll=true) {
    if(["library","playlists","artists","albums"].includes(target)) return libraryBrowse(target,progress,allowScroll);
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
  async function resume() {
    return clickPlay(await waitFor(()=>document.querySelector('[data-testid=control-button-playpause],[data-testid=play-pause-button]'),2500));
  }
  // Read actual web-player toggle state; never invent or optimistically flip it.
  function controlButton(name) {
    const selector=name==="shuffle"?'[data-testid=control-button-shuffle],[data-testid=shuffle-button]':
      '[data-testid=control-button-repeat],[data-testid=repeat-button]';
    const button=document.querySelector(selector);
    return button && !button.disabled && button.getAttribute("aria-disabled")!=="true"?button:null;
  }
  function controlMode(name) {
    const button=controlButton(name);
    if(!button)return -1;
    const state=button.getAttribute("aria-checked")??button.getAttribute("aria-pressed");
    const text=clean(button.getAttribute("aria-label")||button.getAttribute("title")).toLowerCase();
    if(name==="repeat") {
      if(button.querySelector('[data-testid=repeat-one], [data-testid=repeat-one-icon]') ||
          /disable repeat|desativar repeti|turn off repeat/.test(text)) return 2;
      if(/enable repeat one|ativar repeti.*uma|repeat one song/.test(text))return 1;
    }
    if(state==="true")return 1;
    if(state==="false")return 0;
    if(/^(enable|ativar|turn on)/.test(text))return 0;
    if(/^(disable|desativar|turn off)/.test(text))return 1;
    return -1;
  }
  const controls=()=>({shuffle:controlMode("shuffle"),repeat:controlMode("repeat")});
  async function toggleControl(name) {
    if(name!=="shuffle"&&name!=="repeat")return false;
    const button=controlButton(name), before=controlMode(name);
    if(!button||before<0)return false;
    button.click();
    return !!await waitFor(()=>controlMode(name)!==before && controlMode(name)>=0,1800);
  }
  let serial=Promise.resolve(), port=null;
  const completed=new Map(), running=new Set();
  function respond(request,send) {
    if(!Number.isInteger(request?.id)||typeof request.target!=="string") return;
    if(completed.has(request.id)){send(completed.get(request.id));return;}
    if(running.has(request.id))return;
    running.add(request.id);
    serial=serial.then(async()=>{
        const result={id:request.id,ok:false,items:[]};
        const local=/^\/onlyfy-local\/(track|artist|album|playlist)\/[a-z0-9]+$/.exec(request.target);
        if(local && !localRows.has(request.target) && request.entry && typeof request.entry.source==="string") {
          const source=request.entry.source, title=clean(request.entry.title), subtitle=clean(request.entry.subtitle);
          if(title && (["library","playlists","artists","albums","/","/search"].includes(source)||path(source)||/^\/search\/[^/?#]{1,600}$/.test(source)) &&
              localId(local[1],title,subtitle,source)===request.target)
            localRows.set(request.target,{row:null,source,kind:local[1],title,subtitle});
        }
        try {
          if(request.action==="browse") {result.items=await browse(request.target,items=>{if(items.length)send({id:request.id,ok:true,partial:true,items});},request.allowScroll!==false);result.ok=result.items.length>0 || !!document.querySelector('[data-testid="empty-state"],[data-testid="empty-library"],[data-testid="empty-playlist"]');}
          else if(request.action==="play") result.ok=await play(request.target);
          else if(request.action==="searchBrowse") {result.items=await searchBrowse(request.target,request.allowScroll!==false);result.ok=true;result.source="/search/"+encodeURIComponent(clean(request.target));}
          else if(request.action==="search") result.ok=await search(request.target);
          else if(request.action==="resume") result.ok=await resume();
          else if(request.action==="control") result.ok=await toggleControl(request.target);
        } catch(error) {
          if(error instanceof NavigationNeeded) result.redirect=error.target;
        }
        result.controls=controls();
        running.delete(request.id);
        // Redirect responses are not cached: a new page must execute the
        // original command after navigation.
        if(!result.redirect){completed.set(request.id,result);if(completed.size>100)completed.delete(completed.keys().next().value);}
        try {send(result);}catch(_){}
    });
  }
  function connect() {
    let current;
    try {current=browser.runtime.connectNative("onlyfy_car");}
    catch (_) {setTimeout(connect,2000);return;}
    port=current;
    current.onMessage.addListener(request=>respond(request,result=>current.postMessage(result)));
    current.onDisconnect?.addListener(()=>{
      if(port!==current) return;
      port=null;setTimeout(connect,1000);
    });
    try {current.postMessage({ready:true});current.postMessage({type:"controls",controls:controls()});}catch(_){}
  }
  connect();
  // Warm the catalog using only the page the user is already viewing.
  // Never scroll, navigate or open the library on the phone for prefetching.
  if(typeof MutationObserver!=="undefined"&&document.addEventListener){
    let timer,lastSnapshot=new Map(),cleared=false;
    const snapshot=()=>{
      if(!port||running.size)return;
      if(document.querySelector('[data-testid=unauth-user-widget-link]')){
        if(!cleared){cleared=true;lastSnapshot.clear();port.postMessage({type:"clear"});}return;
      }
      cleared=false;
      const r=route(),targets=[];
      if(r==="/"||r==="/search"||path(r))targets.push([r==="/"?"home":r==="/search"?"search":r,entries(main(),null,r)]);
      const lib=library();
      if(lib && ![...lib.querySelectorAll("button,[role=tab],[role=button]")].some(el=> (el.getAttribute("aria-pressed")==="true"||el.getAttribute("aria-selected")==="true") && /^(playlists|artists|albums|listas de reprodução|artistas|álbuns)$/i.test(label(el))))targets.push(["library",entries(lib,null,"library")]);
      if(lib)for(const [target,kind] of [["playlists","playlist"],["artists","artist"],["albums","album"]])
        targets.push([target,entries(lib,kind,target)]);
      for(const [target,items] of targets)if(items.length){
        const signature=JSON.stringify(items.map(x=>[x.path,x.title,x.artwork]));
        if(lastSnapshot.get(target)===signature)continue;
        lastSnapshot.set(target,signature);
        if(lastSnapshot.size>35)lastSnapshot.delete(lastSnapshot.keys().next().value);
        try{port.postMessage({type:"snapshot",target,ok:true,items});}catch(_){}
      }
    };
    const schedule=()=>{if(timer)return;timer=setTimeout(()=>{timer=null;snapshot();},800);};
    const observe=()=>{if(document.body){new MutationObserver(schedule).observe(document.body,{childList:true,subtree:true});schedule();}};
    if(document.body)observe();else document.addEventListener("DOMContentLoaded",observe,{once:true});
  }
  // Native port messaging is fast; one-shot messaging is a separate recovery
  // path for web processes whose port has been disconnected or suspended.
  if(typeof browser.runtime.sendMessage==="function" || typeof browser.runtime.sendNativeMessage==="function") {
    const rpc=async data=>{
      try {
        if(typeof browser.runtime.sendMessage==="function")return await browser.runtime.sendMessage({onlyfyCar:true,data});
      }catch(_){}
      return browser.runtime.sendNativeMessage("onlyfy_car",data);
    };
    const poll=async()=>{
      try {
        const request=await rpc({type:"poll",route:route(),busy:running.size>0,controls:controls()});
        if(request) respond(request,result=>rpc({...result,type:"result"}).catch(()=>{}));
      } catch(_) {}
      setTimeout(poll,port?2000:700);
    };
    poll();
  }
})();
