// Explicit catalog requests; reads rendered page items only. No account tokens or private API calls.
(() => {
  "use strict";
  if(window!==window.top)return;
  let currentToken, previousSurface=null, nextCursor=null, listComplete=false, listTail=false;
  // Spotify's names for its buttons, in every language we know them in.
  const says = (name,text) => !!globalThis.onlyfySpotify?.says(name,text);
  // A selector for a control by the name Spotify gives it, in every language.
  const named = (element,...names) => globalThis.onlyfySpotify?.named?.(element,...names) || ":not(*)";
  const main = () => document.querySelector("#main-view") || document.querySelector("[data-testid=main-view],[data-testid=main-view-container],main,.Root__main-view");
  const libraryRoots = () => {
    const control=document.querySelector("#onlyfy-library")?.getAttribute?.("aria-controls");
    const selectors=['#Desktop_LeftSidebar_Id','[data-testid="your-library"]','[data-testid="left-sidebar"]','[data-testid="library-sidebar"]','.Root__nav-bar','#Desktop_Sidebar_Id','[data-testid="library"]',
      '[data-testid="your-library-items"]','[data-testid="library-item-list"]','[data-testid="library-list"]','[role="grid"][aria-label*="library" i]','[role="grid"][aria-label*="biblioteca" i]','[role="list"][aria-label*="library" i]','[data-testid="library-content"]','[data-testid="library-items"]','[data-testid="your-library-content"]','[aria-label="Your Library" i]:not(button)',named(":not(button)","yourLibrary")];
    const mounted=[...document.querySelectorAll(selectors.join(","))];
    return [...new Set([control && document.getElementById?.(control),...mounted].filter(Boolean))];
  };
  const library = () => {
    const roots=libraryRoots();
    // The sidebar may contain only filter controls while the real list is
    // rendered in another container. Choose by actual music entries.
    let best=roots[0]||null, count=0;
    for(const root of roots){
      const size=entries(root,null,"library").length;
      const score=size>0?size+((!root.getClientRects||root.getClientRects().length)?100000:0):0;
      if(score>count){best=root;count=score;}
    }
    return best;
  };
  const sleep = ms => new Promise(resolve => setTimeout(resolve, ms));
  const route = () => location.pathname.replace(/^\/intl-[a-z-]+(?=\/)/i,"");
  const clean = value => String(value || "").trim().replace(/\s+/g," ").slice(0,200);
  const label = el => clean(el?.getAttribute("aria-label") || el?.textContent || el?.getAttribute("title"));
  // "Playlist", "Artist" or "Album" in any language, alone or before a dot and the owner's name.
  const TYPES=[["playlist",/^(?:playlist|lista de reprodu[çc][ãa]o)$/i],["album",/^(?:album|álbum)$/i],["artist",/^(?:artist|artista)$/i]];
  const typeName=text=>TYPES.find(([kind,name])=>name.test(text)||says(kind,text))?.[0]||"";
  const typeOf=text=>typeName(clean(String(text||"").split(/[·•・–—:-]/)[0].replace(/[\u200e\u200f\u202a-\u202e\u2066-\u2069]/g,"")));
  const libraryFilters={playlists:/^(?:playlists|listas de reprodu[çc][ãa]o)$/i,artists:/^(?:artists|artistas)$/i,albums:/^(?:albums|álbuns|albuns)$/i,
    podcasts:/^(?:podcasts(?: & shows)?|podcasts e programas)$/i,audiobooks:/^(?:audiobooks|audiolivros)$/i};
  const rendered = el => !el.closest?.('[hidden],[aria-hidden="true"]') &&
    (!el.getClientRects || el.getClientRects().length);
  const libraryFilterControls=()=>[...new Set(libraryRoots().flatMap(root=>[...root.querySelectorAll('button,[role=tab],[role=button],[data-encore-id=chip]')]))].filter(rendered);
  const filterKind=el=>Object.keys(libraryFilters).find(kind=>{
    const names=[clean(el.textContent),label(el).replace(/^(?:(?:filter|show)\s+(?:by\s+)?|(?:clear|remove)\s+(?:the\s+)?)/i,"").replace(/\s+filter$/i,"")];
    return names.some(name=>libraryFilters[kind].test(name)||says(kind,name));
  });
  const clearLibraryFilter=()=>libraryFilterControls().find(el=>
    /^(?:(?:clear|remove|reset|dismiss) (?:all )?filters?|(?:limpar|remover) (?:os )?filtros?)$/i.test(label(el)) || says("clearFilters",label(el)) ||
    /(?:clear|reset).*(?:filter|chip)|(?:filter|chip).*clear/i.test(el.getAttribute("data-testid")||""));
  const activeLibraryFilter=el=>["aria-pressed","aria-selected","aria-current","data-selected","data-active"].some(name=>
    ["true","page"].includes(el.getAttribute(name))) || ["on","active","selected","checked"].includes(el.getAttribute("data-state")) ||
    el.getAttribute("data-selected")==="";
  function selectedLibraryFilters(){
    const choices=libraryFilterControls().filter(filterKind);
    const active=choices.filter(activeLibraryFilter);
    if(active.length||!clearLibraryFilter())return active;
    const kinds=new Set(choices.map(filterKind));
    return kinds.size===1?choices:[];
  }
  const path = value => {
    try {
      if (!value) return "";
      if(value==="spotify:collection:tracks"||/^spotify:user:[^:]+:collection$/.test(value))return "/collection/tracks";
      const uri = /^spotify:(track|artist|album|playlist):([A-Za-z0-9]{1,64})$/.exec(value);
      if (uri) return "/"+uri[1]+"/"+uri[2];
      const url = new URL(value,location.origin);
      const p=url.pathname.replace(/^\/intl-[a-z-]+(?=\/)/i,"");
      if (url.origin === location.origin && /^(?:\/(?:track|artist|album|playlist)\/[A-Za-z0-9]{1,64}|\/collection\/tracks|\/(?:genre|section)\/[A-Za-z0-9_-]{1,128})$/.test(p)) return p;
    } catch (_) {}
    return "";
  };
  const rowSelector = '[data-testid=tracklist-row],[data-testid=card],[data-encore-id=card],[data-testid=entity-card],[data-testid=top-result-card],[data-testid=your-library-item],[data-encore-id=listRow],[data-testid=library-item],[data-testid=your-library-item-container],[data-testid=shortcuts-item],[role=row],[role=listitem]';
  const trackRows='[data-testid=tracklist-row],[data-testid^="tracklist-row-"][role="row"],[data-testid=queue-track],[data-testid=queue-track-row],[data-testid=queue-item],[data-testid=track-row],.main-trackList-trackListRow,[data-testid=search-track-row]';
  const libraryRows='[data-testid=entity-row],[data-encore-id=entityRow],[data-encore-id=card],[role=treeitem],[role=gridcell],[data-testid=your-library-item],[data-encore-id=listRow],[data-testid=library-item],[data-testid=your-library-item-container],[data-testid=library-item-row],[data-testid=library-item-list-row],[data-testid=library-row],[data-testid=your-library-item-row],[role=listitem],[role=row],[role=button][tabindex],li[tabindex],[data-testid="library-list-item"],[data-testid="your-library-list-item"],[data-testid="list-row"],[role="button"][aria-label],button[aria-label]';
  const topResultCards='[data-testid=top-result-card],[data-testid=top-result],[data-testid=search-category-top-result]';
  const cards='[data-testid=card],[data-encore-id=card],[data-testid=entity-card],'+topResultCards;
  const titleSelector='[data-testid=primary-text],[data-testid=internal-track-link],[data-testid=tracklist-row-title],[data-testid=card-title],[data-testid=your-library-item-title],[data-testid=list-row-title],[data-testid=library-item-title],[data-testid=queue-track-title],[data-testid=track-title],[data-encore-id=text]';
  const playSelector='[data-testid=play-button],[data-testid=play-track-button],button[aria-label^="Play " i],button[aria-label^="Reproduzir " i],button[aria-label^="Pause " i],button[aria-label^="Pausar " i]';
  const actionPlay='[data-testid=action-bar] [data-testid=play-button],[data-testid=action-bar] button[aria-label^="Play" i],[data-testid=action-bar] button[aria-label^="Reproduzir" i],[data-testid=action-bar] button[aria-label^="Pause" i],[data-testid=action-bar] button[aria-label^="Pausar" i],[data-testid=action-bar] '+named("button","play","pause");
  const listPlaying = b => !!b && (/^(pause|pausar|pausa|mettre en pause|anhalten|pausieren)\b/i.test(b.getAttribute("aria-label")||"") || says("pause",b.getAttribute("aria-label")));
  // Song rows give their play button only a name, in Spotify's own language.
  const playNamed=b=>{const name=b?.getAttribute?.("aria-label");return !!name&&(says("play",name)||says("pause",name));};
  const isPlay=el=>!!el?.matches&&(el.matches(playSelector)||el.matches("button")&&playNamed(el));
  function playButtons(root){
    const found=[...(root?.querySelectorAll?.(playSelector)||[])];
    return found.length||!globalThis.onlyfySpotify?found:[...(root?.querySelectorAll?.("button[aria-label]")||[])].filter(playNamed);
  }
  function playButton(row){
    const found=row?.querySelector?.(playSelector)||playButtons(row)[0];
    if(found||!row?.matches?.(trackRows))return found||null;
    // A language we have no names for: Play comes before the title of the song.
    const first=row.querySelector("button"),title=row.querySelector('a[href*="/track/"]');
    return first&&title&&first.compareDocumentPosition(title)&4&&!first.matches('[data-testid="more-button"],[aria-haspopup]')?first:null;
  }
  function listPlayButton(root){
    if(!root)return null;
    const asButton=el=>!el||!el.matches?el:el.matches('button,[role="button"]')?el:el.querySelector?.('button,[role="button"]')||el.closest?.('button,[role="button"]');
    const explicit=asButton(root.querySelector(actionPlay));
    if(explicit&&!explicit.disabled&&explicit.getAttribute("aria-disabled")!=="true")return explicit;
    // Some artist/album/playlist pages no longer use an action-bar wrapper.
    return [...root.querySelectorAll('[data-testid="play-button"],[data-testid="play-pause-button"],button[aria-label^="Play" i],button[aria-label^="Reproduzir" i],button[aria-label^="Pause" i],button[aria-label^="Pausar" i],'+named("button","play","pause"))].map(asButton).filter(Boolean).find(b=>
      !b.closest?.(trackRows+","+cards+",[role=row],[role=listitem]")&&!/shuffle|aleat/i.test(b.getAttribute("aria-label")||"")&&
      !["shuffleOff","shuffleOn","shuffleSmart"].some(name=>says(name,b.getAttribute("aria-label")))&&!b.disabled&&b.getAttribute("aria-disabled")!=="true")||null;
  }
  // Every page has a hidden list of languages. Its links lead to the page that was loaded first, so
  // they look like links to that playlist or album, and pressing one changes the whole account's language.
  const LANGUAGES='[data-testid="language-selection-modal"],[data-testid^="language-option"]';
  const languageLink = el => {
    if(el?.closest?.(LANGUAGES))return true;
    const other=/^(?:https:\/\/open\.spotify\.com)?\/intl-([a-z]+)/i.exec(el?.getAttribute?.("href")||"")?.[1];
    const own=/^\/intl-([a-z]+)/i.exec(location.pathname)?.[1]||String(document.documentElement?.lang||"").split("-")[0];
    return !!other&&!!own&&other.toLowerCase()!==own.toLowerCase();
  };
  // Only a real tap may choose a language.
  window.addEventListener?.("click",event=>{
    if(event.isTrusted||!event.target?.closest?.(LANGUAGES))return;
    event.preventDefault();
    event.stopImmediatePropagation();
  },true);
  const itemPath = el => languageLink(el) ? "" : path(el?.getAttribute("href")) || path(el?.getAttribute("data-uri")) || path(el?.getAttribute("data-context-uri")) || path(el?.getAttribute("data-spotify-uri")) || path(el?.getAttribute("data-entity-uri"));
  const candidates = root => root ? [...root.querySelectorAll("a[href],[data-uri],[data-context-uri],[data-spotify-uri],[data-entity-uri]")] : [];
  // Library rows have no link, but the id of the title holds Spotify's address of the list.
  const titleAddress = row => path((row?.id?.startsWith?.("listrow-title-spotify:")?row:row?.querySelector?.('[id^="listrow-title-spotify:"]'))?.id.slice(14));
  const localRows = new Map();
  const queueRowIds = new WeakMap();
  const queueIdPrefix = Date.now().toString(36)+Math.random().toString(36).slice(2,10);
  let queueRowSequence = 0;
  function queueRowId(row,title,subtitle,resolved) {
    const key=resolved||JSON.stringify([title,subtitle]);
    let entry=queueRowIds.get(row);
    if(entry?.key!==key){
      entry={key,id:"/onlyfy-local/track/q"+queueIdPrefix+(++queueRowSequence).toString(36)};
      queueRowIds.set(row,entry);
    }
    localRows.set(entry.id,{row,source:"queue",kind:"track",title,subtitle,resolved});
    if(localRows.size>500)localRows.delete(localRows.keys().next().value);
    return entry.id;
  }
  // A playlist can hold the same song twice. Its place in the list tells a second
  // copy from the same row read again while scrolling.
  let listOrder={source:"",first:new Map(),at:new Map(),moved:false};
  const placeOf=row=>Number(row?.closest?.("[aria-rowindex]")?.getAttribute("aria-rowindex"))||0;
  function copyId(p,row,source) {
    const place=placeOf(row);
    if(!place||!p.startsWith("/track/")||!detailPath(source))return "";
    if(listOrder.source!==source)listOrder={source,first:new Map(),at:new Map(),moved:false};
    const known=listOrder.at.get(place);
    // Songs moved since the last look, so the places no longer say anything.
    if(known&&known!==p)listOrder.moved=true;
    if(listOrder.moved)return "";
    listOrder.at.set(place,p);
    if(!listOrder.first.has(p))listOrder.first.set(p,place);
    return listOrder.first.get(p)===place?"":localId("track",p,String(place),source);
  }
  function localId(kind,title,subtitle,source) {
    // A non-Spotify opaque identifier for a rendered row with no exposed URL.
    let hash=2166136261;
    for(const c of kind+"|"+title+"|"+subtitle+"|"+source) hash=Math.imul(hash^c.charCodeAt(0),16777619);
    return "/onlyfy-local/"+kind+"/"+(hash>>>0).toString(36);
  }
  function metadataKind(row) {
    return typeOf(libraryMetadata(row));
  }
  function searchEntityKind(row) {
    if(!row)return "";
    const explicit=row.getAttribute?.("data-entity-type");
    if(/^(album|artist|playlist)$/.test(explicit||""))return explicit;
    const fields='[data-testid="card-subtitle"],[data-testid="entity-type"],span,small,p';
    for(const field of row.querySelectorAll?.(fields)||[]){
      if(field.getAttribute?.("href")||field.closest?.('button,a[href],h1,h2,h3,[role="heading"],[data-testid="card-title"]'))continue;
      const text=label(field);
      // Spotify can put the type, dot and artist into separate spans.
      const kind=typeOf(text);
      if(kind)return kind;
    }
    return "";
  }
  function localKind(row, fallback) {
    const declared=row.getAttribute?.("data-entity-type")||metadataKind(row);
    if(/^(artist|playlist|album)$/.test(declared))return declared;
    const value=clean([row.getAttribute("aria-label"),row.getAttribute("data-testid"),row.textContent,
      ...[...row.querySelectorAll("[data-encore-id=text],small")].slice(0,3).map(label)].join(" "));
    if (/\b(?:playlist|lista de reprodu[çc][ãa]o|lista de reproducci[oó]n)\b/i.test(value)) return "playlist";
    if (/\b(?:album|álbum)\b/i.test(value)) return "album";
    if (/\b(?:artist|artista)\b/i.test(value)) return "artist";
    return fallback;
  }
  // Resolve a card's actual artwork, including sibling images, lazy srcsets,
  // and public CDN backgrounds. Never read credentials or private APIs.
  function artworkUrl(value) {
    try {
      const url=new URL(value,location.origin);
      if(url.protocol!=="https:"||url.username||url.password||url.port)return "";
      if(/^(i|mosaic|newjams-images|dailymix-images|daily-mix|charts-images)\.scdn\.co$|^(image-cdn-ak|image-cdn-fa|wrapped-images|seed-mix-image|daylist|thisis-images|blend-playlist-covers|mixed-media-images|pickasso)\.spotifycdn\.com$/.test(url.hostname)||
         url.hostname==="misc.scdn.co"&&/^\/liked-songs\/liked-songs-\d+\.png$/.test(url.pathname))return url.href;
    } catch(_) {}
    return "";
  }
  function backgroundArtwork(value) {
    for(const match of value.matchAll(/url\(\s*["']?([^)"']+)["']?\s*\)/gi)){
      const url=artworkUrl(match[1]);
      if(url)return url;
    }
    return "";
  }
  function imageFrom(el) {
    if(!el)return "";
    const images=[...(el.matches?.("img,image,video[poster]")?[el]:[]),...(el.querySelectorAll?.("img,source,image,video[poster]")||[])];
    for(const img of images) {
      const sources=["srcset","data-srcset","data-lazy-srcset","data-image-srcset"].flatMap(name=>
        (img.getAttribute?.(name)||"").split(",").map(x=>x.trim().split(/\s+/)[0]));
      const graphic=img.localName==="image"&&(img.getAttribute("href")||img.getAttribute("xlink:href"));
      for(const src of [img.currentSrc,img.getAttribute?.("src"),img.getAttribute?.("data-src"),
          img.getAttribute?.("data-lazy-src"),img.getAttribute?.("data-image-src"),img.getAttribute?.("poster"),graphic,...sources]) {
        const url=artworkUrl(src);if(url)return url;
      }
    }
    for(const node of [el,...(el.querySelectorAll?.('[style*="url("],[role="img"],[data-testid*="artwork"],[data-testid*="cover-art"],[data-testid="card-image"],[data-image-url]')||[])]) {
      const style=node.nodeType===1?getComputedStyle(node):null;
      const url=artworkUrl(node.getAttribute?.("data-image-url")) || backgroundArtwork(node.getAttribute?.("style")||"") ||
        backgroundArtwork(style?.backgroundImage||"") || backgroundArtwork(style?.content||"");
      if(url)return url;
    }
    return "";
  }
  function enclosingCard(link,p,root) {
    const known=link.closest?.(rowSelector);
    if(known&&imageFrom(known))return known;
    // The title and cover sometimes live in adjacent branches of the tile.
    if(!/^\/(?:genre|section)\//.test(p)){
      for(let node=(known||link).parentElement,depth=0;node&&node!==root&&depth<6;node=node.parentElement,depth++){
        const ids=new Set(candidates(node).map(itemPath).filter(Boolean));
        if(ids.size!==1||!ids.has(p)||node.matches?.("section,[data-testid=home-shelf]"))break;
        if(imageFrom(node))return node;
      }
    }
    return known||link;
  }
  function visual(row,link,p,source) {
    let artwork=imageFrom(row)||imageFrom(link);
    if(!artwork&&p==="/collection/tracks"){
      for(const node of [row,...(row?.querySelectorAll?.('div,span,figure')||[])]){
        const background=node?.nodeType===1?getComputedStyle(node).backgroundImage:"";
        const match=/url\(\s*["']?([^)"']+)["']?\s*\)/i.exec(background||"");
        artwork=artworkUrl(match?.[1]);
        if(artwork)break;
      }
      artwork ||= "https://misc.scdn.co/liked-songs/liked-songs-640.png";
    }
    const kind=p.includes("/onlyfy-local/")?p.split("/")[2]:p.split("/")[1];
    let section=(row||link)?.closest?.("section,[data-testid=home-shelf],[data-testid=content-section]");
    let heading=section?.querySelector?.("h2,h3,[data-testid=section-title]");
    if(!heading && source==="/"){
      for(let n=(row||link)?.parentElement,depth=0;n&&n!==main()&&depth<6;n=n.parentElement,depth++){
        const h=n.querySelector?.("h2,h3,[data-testid=section-title]");
        if(h){heading=h;break;}
      }
    }
    const group=source.startsWith("/search/")?({track:"Songs",album:"Albums",artist:"Artists",playlist:"Playlists"}[kind]||"Music"):
      (source==="/"||source==="/search")?label(heading):"";
    return {artwork,group};
  }
  const trackTitleFields=['[data-testid="queue-track-title"]','[data-testid="tracklist-row-title"]','[data-testid="track-title"]','[data-testid="internal-track-link"]','a[href*="/track/"]','[data-testid="entity-title"]','[data-encore-id="text"][data-text-variant*="body" i]'];
  const artistFields='[data-testid="queue-track-artist"],[data-testid="track-artist"],[data-testid="tracklist-row-subtitle"],[data-testid="artist-name"],a[href*="/artist/"]';
  function firstField(row,selectors,skipArtist=false){
    for(const selector of selectors){
      const el=row.querySelector?.(selector);
      if(el && (!skipArtist || !el.closest?.(artistFields))) {
        const name=label(el);if(name)return name;
      }
    }
    return "";
  }
  function leafTexts(row){
    const fields='span,p,strong,small,h1,h2,h3,[data-encore-id="text"],[role="heading"]';
    return [...(row.querySelectorAll?.(fields)||[])].filter(el=>!el.querySelector?.(fields)).map(el=>({el,text:label(el)})).filter(x=>x.text);
  }
  function libraryMetadata(row){
    const fields=leafTexts(row);
    return fields.find(x=>typeOf(x.text) && !typeName(x.text))?.text ||
      (fields.length>1?fields.find(x=>typeName(x.text))?.text:"") || "";
  }
  function rowTitle(row,kind="") {
    if(!row)return "";
    if(kind==="track"){
      const explicit=firstField(row,trackTitleFields,true);
      if(explicit)return explicit;
      const artists=new Set([...(row.querySelectorAll?.(artistFields)||[])].map(label));
      const title=leafTexts(row).find(x=>!x.el.closest?.(artistFields)&&!artists.has(x.text)&&!/^\d+$/.test(x.text)&&!/^\d+:\d+$/.test(x.text));
      if(title)return title.text;
      const fallback=label(row.querySelector?.(titleSelector));
      return !artists.has(fallback)?fallback:"";
    }
    const explicit=firstField(row,['[data-testid="your-library-item-title"]','[data-testid="list-row-title"]','[data-testid="library-item-title"]','[data-testid="entity-title"]','[data-testid="card-title"]']);
    if(explicit)return explicit;
    const heading=kind&&label(row.querySelector?.('h1,h2,h3,[role="heading"]'));
    if(heading)return heading;
    const metadata=libraryMetadata(row);
    if(metadata){
      const title=leafTexts(row).find(x=>x.text!==metadata&&!x.el.closest?.('button[aria-label*="more" i],'+named("button","moreOptions","moreFor")));
      if(title)return title.text;
    }
    return label(row.querySelector?.(titleSelector)) || label(row.querySelector?.('p,[role="heading"]')) || clean(row.querySelector?.("img")?.alt) ||
      clean(row.getAttribute?.("aria-label")) || label(row);
  }
  function subtitleFor(row,p,title) {
    if(p.startsWith("/track/") || p.startsWith("/onlyfy-local/track/")){
      const links=[...(row?.querySelectorAll?.('a[href*="/artist/"]')||[])].map(label).filter(x=>x&&x!==title);
      if(links.length)return clean([...new Set(links)].join(", "));
      const direct=firstField(row||{},artistFields.split(","));
      if(direct&&direct!==title)return direct;
      return leafTexts(row||{}).find(x=>x.text!==title&&!/^\d+(?::\d+)?$/.test(x.text)&&!x.el.closest?.("button"))?.text||"";
    }
    const metadata=row&&libraryMetadata(row);
    if(metadata&&metadata!==title)return metadata;
    const parts=[...(row?.querySelectorAll?.('[data-testid=card-subtitle],[data-encore-id=text],small')||[])].map(label)
      .filter(x=>x&&x!==title&&x.length<160);
    return clean(parts[0]||"");
  }
  // Recover rendered saved music cards even when the site uses plain divs.
  // A type/owner line plus cover and title identifies a real library entry,
  // without relying on a site-specific classname or account API.
  function metadataRows(root){
    const rows=[];
    for(const {el,text} of leafTexts(root)){
      if(!typeOf(text))continue;
      for(let node=el.parentElement,depth=0;node&&node!==root&&depth<7;node=node.parentElement,depth++){
        if(!node.querySelector?.('img,[role="img"],[style*="background-image"]'))continue;
        if(leafTexts(node).filter(x=>typeOf(x.text)).length!==1)break;
        if(node.querySelectorAll?.('img,[role="img"]').length>1)break;
        if(!libraryMetadata(node))continue;
        const title=rowTitle(node);
        if(title&&title!==text){rows.push(node);break;}
      }
    }
    return rows;
  }
  function filteredLibraryRows(root){
    const rows=[];
    for(const image of root.querySelectorAll('img,[role="img"]')){
      if(!rendered(image))continue;
      for(let node=image.parentElement,depth=0;node&&node!==root&&depth<6;node=node.parentElement,depth++){
        if(node.querySelectorAll('img,[role="img"]').length>1)break;
        if(!rowTitle(node)||!leafTexts(node).length)continue;
        rows.push(node.closest(libraryRows)||node);
        break;
      }
    }
    return rows;
  }
  // Recover plain track rows with an actual play control and title.
  function plainTrackRows(root) {
    const found=[];
    for(const button of playButtons(root)){
      let node=button.parentElement;
      for(let depth=0;node&&node!==root&&depth<6;node=node.parentElement,depth++){
        if(node.matches?.(trackRows+","+looseTrackRows))break;
        const title=firstField(node,trackTitleFields,true);
        const artist=firstField(node,artistFields.split(","));
        if((title||artist)&&playButtons(node).length===1&&rowTitle(node,"track")&&subtitleFor(node,"/track/",rowTitle(node,"track"))){
          if(!node.closest?.('[data-testid="action-bar"],[data-testid="playlist-header"],[data-testid="album-header"]'))found.push(node);
          break;
        }
      }
    }
    return found;
  }
  const looseTrackRows='[role=row],[role=listitem],[data-encore-id=listRow],[data-testid="list-row"],li';
  function isTrackRow(row){
    if(row?.matches?.(trackRows))return true;
    if(!row?.matches?.(looseTrackRows))return false;
    const title=firstField(row,trackTitleFields,true);
    const artist=firstField(row,artistFields.split(","));
    const play=playButton(row);
    return !!(title && (artist||play) || artist&&play&&rowTitle(row,"track"));
  }
  // Buttons and headings of the library itself are not music.
  const controlTitle=title=>["playlists","artists","albums","podcasts","audiobooks","likedSongs","create","libraryOpen","libraryClose","yourLibrary","search","recents"].some(name=>says(name,title));
  function searchSectionKind(row) {
    const section=row?.closest?.('section,[data-testid="search-results"],[role="region"]');
    const heading=label(section?.querySelector?.('h2,h3,[data-testid="section-title"],[role="heading"]')).toLowerCase();
    if(/^(albums|álbuns|albuns)$/.test(heading)||says("albums",heading))return "album";
    if(/^(artists|artistas)$/.test(heading)||says("artists",heading))return "artist";
    if(/^(playlists|listas de reprodução)$/.test(heading)||says("playlists",heading))return "playlist";
    if(/^(songs|músicas|musicas|faixas|tracks)$/.test(heading)||says("songs",heading))return "track";
    return "";
  }
  function entries(root, kind, source="", filtered=false) {
    if (!root) return [];
    const search=source.startsWith("/search/");
    const librarySource=["library","playlists","artists","albums"].includes(source);
    // Scan the full native rail; its first grid may be a filter/header, not the list.
    const libraryFilter=librarySource&&(!kind||filtered)&&selectedLibraryFilters().map(filterKind)
      .find(key=>["playlists","artists","albums"].includes(key));
    const visibleKind={playlists:"playlist",artists:"artist",albums:"album"}[libraryFilter]||"";
    const out = new Map(), represented=new Set(), positions=new Map(), copies=new Set();
    const typedSearchRows=search?metadataRows(root).filter(row=>!row.closest?.(trackRows)):[];
    const searchType=row=>search?searchEntityKind(row):"";
    const hasEntityType=row=>search&&(searchType(row)||typedSearchRows.some(entity=>entity.contains?.(row)));
    const plain=(!librarySource&&(kind==="track"||search))?plainTrackRows(root).filter(row=>!hasEntityType(row)):[];
    for (const a of candidates(root)) {
      const p=itemPath(a);
      if (!p || (kind && !p.startsWith("/"+kind+"/") && !(kind==="playlist"&&p==="/collection/tracks"))) continue;
      if (source==="/"&&p.startsWith("/section/"))continue;
      if (librarySource&&!rendered(a)) continue;
      if(librarySource && !/^\/(artist|album|playlist)\//.test(p) && p!=="/collection/tracks")continue;
      const searchCard=search&&(a.closest?.(cards)||typedSearchRows.find(entity=>entity.contains?.(a)));
      const queueRow=source==="queue"?a.closest?.(trackRows+",[role=row],[role=listitem],li"):null;
      const row=queueRow||searchCard||(librarySource?(a.closest?.(libraryRows)||enclosingCard(a,p,root)):enclosingCard(a,p,root));
      const declared=searchType(row);
      const trackRow=!declared&&(a.closest?.(trackRows)||(!hasEntityType(row)&&(isTrackRow(row)||plain.some(el=>el.contains?.(a)))));
      const sectionKind=search?(declared||(filtered?kind:searchSectionKind(row))):"";
      if(sectionKind&& !p.startsWith("/"+sectionKind+"/"))continue;
      // A linked music entity carries its own type; do not reject it based on a title containing "playlist" or "artist".
      // Artist/album links inside a song row are metadata, not extra cards.
      if(trackRow&&!p.startsWith("/track/"))continue;
      if(row&&represented.has(row)&&!out.has(p)&&!copies.has(p))continue;
      const title=p.startsWith("/track/")?((a.getAttribute("href")&&label(a))||rowTitle(row||a,"track")||label(a)):(librarySource?rowTitle(row||a):"") || label(a.querySelector?.(titleSelector)) || (a===row?label(row?.querySelector?.(titleSelector)):"") || label(a) || label(row?.querySelector?.(titleSelector)) || clean(a.querySelector?.("img")?.alt) || rowTitle(row||a);
      if (!title) continue;
      const subtitle=subtitleFor(row,p,title);
      const copy=source==="queue"?"":copyId(p,row||a,source);
      const id=source==="queue"?queueRowId(row||a,title,subtitle,p):copy||p;
      if(copy)copies.add(p);
      const prior=out.get(id);
      const entry={path:id,title,subtitle,source,...(copy?{copyOf:p,place:placeOf(row||a)}:{}),...visual(row,a,p,source),topResult:!!(search&&row.closest?.(topResultCards))};
      if(!prior){out.set(id,entry);positions.set(id,row||a);}
      else if(!prior.artwork&&entry.artwork)prior.artwork=entry.artwork;
      if(row)represented.add(row);
    }
    // Virtualized pages may use clickable rows rather than links.
    const filteredRows=librarySource&&filtered?filteredLibraryRows(root):[];
    const rowCandidates=[...new Set([...root.querySelectorAll(kind && kind!=="track" ? libraryRows : kind==="track" ? trackRows+","+looseTrackRows : trackRows+","+cards+","+libraryRows),...(librarySource?metadataRows(root):typedSearchRows),...filteredRows,...plain])];
    // Nested Spotify rows often put title, type and artwork on different elements.
    // Prefer outer rows with actual metadata; keep one logical entity per row.
    for(const row of rowCandidates) {
      if(librarySource&&!rendered(row))continue;
      if(search&&isPlay(row))continue;
      const declared=searchType(row);
      if(search&&!declared&&row.matches?.('button,[role="button"]')&&
         !row.querySelector?.(titleSelector+',h1,h2,h3,img'))continue;
      const track=!declared&&(row.matches?.(trackRows)||(!hasEntityType(row)&&(isTrackRow(row)||plain.includes(row))));
      if(represented.has(row)||candidates(row).some(a=>{const p=itemPath(a);return (out.has(p)||copies.has(p))&&(track?p.startsWith("/track/"):!declared||p.startsWith("/"+declared+"/"));})) continue;
      if(declared&&[...represented].some(el=>el.contains?.(row)&&searchType(el)===declared))continue;
      if(librarySource && [...represented].some(el=>el.contains?.(row)||row.contains?.(el)))continue;
      if(librarySource && rowCandidates.filter(other=>other!==row&&row.contains?.(other)&&other.matches?.("[role=row],[role=listitem]")&&!other.querySelector?.("[role=row],[role=listitem]")).length>1)continue;
      const actualRow=librarySource && (row.querySelector?.("img,[role=img]")||row.querySelector?.(titleSelector)||row.matches?.('[data-testid="your-library-item"],[data-testid="library-item"],[data-encore-id="listRow"]'));
      const linked=librarySource&&kind?[itemPath(row),...candidates(row).map(itemPath)].find(Boolean):"";
      if(linked&&!linked.startsWith("/"+kind+"/")&&!(kind==="playlist"&&linked==="/collection/tracks"))continue;
      const fallback=actualRow?visibleKind:"";
      if(kind==="track" && !track && source!=="queue")continue;
      if(!librarySource && track && [...represented].some(el=>el.contains?.(row)||row.contains?.(el)))continue;
      const searchKind=search?(filtered?kind:searchSectionKind(row)):"";
      const realKind=kind==="track"||(!kind&&track)?"track":declared||searchKind||
        (librarySource&&filtered?metadataKind(row)||fallback:localKind(row,filtered?kind:fallback));
      if(!realKind || (kind && kind!==realKind)) continue;
      if(source==="queue" && row.querySelector?.(trackRows+",[role=listitem],[role=row]"))continue;
      if(source==="queue" && !row.matches?.(trackRows) && !row.querySelector?.(titleSelector) && !playButton(row))continue;
      const title=rowTitle(row,realKind);
      if(search&&filtered&&!declared&&!row.matches?.(cards)&&!imageFrom(row))continue;
      if(!title || (librarySource && (controlTitle(title)||/^(?:playlists|artists|albums|liked songs|your library|create|search|recently played|recents|preferences|expand|collapse)$/i.test(title)) && !row.querySelector?.("img"))) continue;
      const idPath="/onlyfy-local/"+realKind+"/";
      const subtitle=subtitleFor(row,idPath,title);
      const ancestor=[row,...candidates(row),row.closest?.("a[href],[data-uri],[data-context-uri],[data-spotify-uri],[data-entity-uri]")].map(itemPath).concat(librarySource?titleAddress(row):"").find(p=>p.startsWith("/"+realKind+"/"));
      const id=source==="queue"?queueRowId(row,title,subtitle,ancestor):localId(realKind,title,subtitle,source);
      if(out.has(id))continue;
      const resolved=ancestor||localRows.get(id)?.resolved;
      localRows.set(id,{row,source,kind:realKind,title,subtitle,resolved});
      if(localRows.size>500) localRows.delete(localRows.keys().next().value);
      out.set(id,{path:id,title,subtitle,source,...(resolved?{resolvedRoute:resolved}:{}),...visual(row,null,id,source),topResult:!!(search&&row.closest?.(topResultCards))});positions.set(id,row);if(librarySource||track||declared)represented.add(row);
    }
    // Linked and linkless rows should share their original document order.
    const ordered=[...out.values()].sort((a,b)=>{const x=positions.get(a.path),y=positions.get(b.path);if(x===y||!x?.compareDocumentPosition)return 0;const pos=x.compareDocumentPosition(y);return pos&4?-1:pos&2?1:0;});
    return librarySource||kind==="track"&&/^\/(album|artist|playlist|collection)\//.test(source)?ordered:ordered.slice(0,100);
  }
  // The search page as it is on the phone: every section with its own heading, in the page's order.
  function searchRows(source) {
    const root=main();
    if(!root)return [];
    const heads=[...root.querySelectorAll('h2,h3,[role="heading"]')].filter(h=>!h.closest?.(trackRows+","+cards+',[role="row"],[role="listitem"]'));
    const after=(first,second)=>!!(first.compareDocumentPosition(second)&4);
    const names={track:"Songs",album:"Albums",artist:"Artists",playlist:"Playlists"};
    // The last heading before a row, unless that one belongs to a section of its own.
    const groupOf=(node,kind)=>{
      let found=null;
      for(const h of heads){
        if(!after(h,node))break;
        const section=h.closest?.('section,[data-testid="component-shelf"],[role="region"]');
        if(!section||!root.contains(section)||section.contains(node))found=h;
      }
      return label(found)||names[kind]||"Music";
    };
    const kindOf=p=>p==="/collection/tracks"?"playlist":p.split("/")[1];
    const links=candidates(root).map(node=>[node,itemPath(node)]).filter(([node,p])=>p&&!p.startsWith("/section/")&&!node.closest?.('footer,[role="contentinfo"],nav'));
    const rows=[],taken=[];
    const songParts='[data-testid="play-track-button"],[data-testid="track-title"],[data-testid="tracklist-row-title"],[data-testid="internal-track-link"]';
    for(const [node,p] of links){
      if(taken.some(row=>row.contains(node)))continue;
      let row=node.closest(trackRows);
      if(!row&&p.startsWith("/track/"))row=node.closest('[role="row"],[role="listitem"],li');
      if(!row)row=node.closest(cards)||enclosingCard(node,p,root)||node;
      // The artists of a song or an album stand in its row; they are not results of their own.
      const inside=links.filter(([other])=>row===other||row.contains(other));
      const main=inside.find(([,q])=>q.startsWith("/track/"))||(row.matches?.(trackRows)?null:inside.find(([,q])=>!q.startsWith("/artist/"))||inside[0]);
      if(!main)continue;
      // A song whose title is not a link; the artist's link would open something else.
      if(main[1].startsWith("/artist/")&&(row.closest('[role="row"],[role="listitem"]')||row).querySelector?.(songParts))continue;
      // A card that is named after something else than its links is read below.
      const [link,path]=main,kind=kindOf(path);
      if(kind==="artist"&&row.matches?.(topResultCards)){
        const named=label(row.querySelector?.('h1,h2,h3,[role="heading"],[data-encore-id="cardTitle"]'));
        if(!["","artist"].includes(searchEntityKind(row))||named&&named!==(label(link)||clean(link.getAttribute("title"))))continue;
      }
      const title=label(link.querySelector?.('[data-encore-id="cardTitle"],'+titleSelector))||(link.getAttribute("href")?clean(link.textContent):"")||rowTitle(row,kind)||label(link)||clean(link.getAttribute("title"));
      if(!title)continue;
      taken.push(row);
      const detail=row.querySelector?.('[data-encore-id="cardSubtitle"]');
      rows.push({node:row,kind,path,title,subtitle:label(detail)||subtitleFor(row,path,title),artwork:visual(row,link,path,source).artwork});
    }
    // Rows and cards without a link of their own.
    for(const item of entries(root,null,source)){
      if(!item.path.startsWith("/onlyfy-local/"))continue;
      const node=localRows.get(item.path)?.row;
      if(!node||taken.some(row=>row.contains(node)||node.contains(row))||heads.some(h=>h.contains(node)||node.contains(h)&&!node.matches?.(cards)))continue;
      if(node.closest('[role="listbox"],[role="tablist"],[role="option"],[role="tab"]'))continue;
      // Podcasts, episodes, audiobooks and profiles are left out: the car cannot open them.
      const other='a[href*="/show/"],a[href*="/episode/"],a[href*="/audiobook/"],a[href*="/user/"]',shelf=node.closest('section');
      if((node.closest(cards)||node).querySelector?.(other)||shelf&&root.contains(shelf)&&shelf.querySelector(other)&&!links.some(([link])=>shelf.contains(link)))continue;
      if(!node.matches?.(trackRows+","+cards)&&!playButton(node)&&!imageFrom(node))continue;
      taken.push(node);
      rows.push({node,kind:item.path.split("/")[2],path:item.path,title:item.title,subtitle:item.subtitle,artwork:item.artwork,resolvedRoute:item.resolvedRoute});
    }
    rows.sort((a,b)=>after(a.node,b.node)?-1:1);
    const seen=new Set();
    return rows.map(({node,kind,path:p,title,subtitle,artwork,resolvedRoute})=>{
      let id=p;
      // The page can show one result in two sections, and so does the car.
      if(seen.has(id)&&names[kind]){
        id=localId(kind,title,subtitle,source);
        localRows.set(id,{row:node,source,kind,title,subtitle,resolved:p});
        resolvedRoute=p;
      }
      if(seen.has(id))return null;
      seen.add(id);
      return {path:id,title,subtitle,source,...(resolvedRoute?{resolvedRoute}:{}),artwork,group:groupOf(node,kind),topResult:!!node.closest?.(topResultCards)};
    }).filter(Boolean).slice(0,100);
  }
  async function waitFor(fn,max=6500) {
    const until=Date.now()+max;
    do {if(currentToken?.cancelled)return null;const value=fn(); if(value) return value; await sleep(180);}while(Date.now()<until);
    return null;
  }
  class NavigationNeeded extends Error { constructor(target){super(target);this.target=target;} }
  const sameRoute=(a,b)=>{try{return decodeURIComponent(a)===decodeURIComponent(b);}catch(_){return a===b;}};
  const searchFingerprint=rows=>rows.map(row=>[row.title,row.group,row.subtitle].join("|")).join("\n");
  const searchInput='[data-testid="search-input"],input[role="searchbox"],input[type="search"]';
  // Opens a page inside Spotify, also one without a link on this page. Loading the document
  // again instead would end Spotify's player, and the music with it.
  async function routeTo(target) {
    if(currentToken?.cancelled||sameRoute(route(),target))return false;
    const old=location.pathname,root=main(),text=root?.textContent;
    try{
      history.pushState(null,"",target);
      window.dispatchEvent(new PopStateEvent("popstate",{state:null}));
    }catch(_){return false;}
    if(await waitFor(()=>sameRoute(route(),target)&&main()&&(main()!==root||main().textContent!==text),4000))return true;
    if(sameRoute(route(),target))try{history.replaceState(null,"",old);}catch(_){}
    return false;
  }
  async function navigate(target,refresh=false) {
    if(sameRoute(route(),target)) {
      if(refresh&&target==="/"&&!entries(main(),null,"/").length)document.querySelector('[data-testid=home-button]')?.click();
      return true;
    }
    const before=main()?.textContent;
    previousSurface={target,root:main(),text:before};
    
    if(target.startsWith("/search/")){
      // The URL must match the query and the SPA must finish rendering a fresh
      // surface. A route change alone can still show the previous results.
      const oldRoute=route();
      const stale=oldRoute.startsWith("/search/")?searchFingerprint(searchRows(oldRoute)):"";
      const fresh=()=>{
        if(!surfaceReady(target))return false;
        const rows=searchRows(target);
        return rows.length?searchFingerprint(rows)!==stale:explicitNoResults();
      };
      let searchBox=document.querySelector(searchInput);
      if(!searchBox){
        document.querySelector('[data-testid="search-icon"],[data-testid="search-button"],button[aria-label="Search" i],a[href="/search"],'+named("button","search"))?.click();
        searchBox=await waitFor(()=>document.querySelector(searchInput),1200);
      }
      if(searchBox && typeof HTMLInputElement!=="undefined"){
        try{
          const wanted=decodeURIComponent(target.slice(8));
          const setter=Object.getOwnPropertyDescriptor(HTMLInputElement.prototype,"value")?.set;
          searchBox.focus();
          if(setter)setter.call(searchBox,wanted);else searchBox.value=wanted;
          searchBox.dispatchEvent(new Event("input",{bubbles:true}));
          searchBox.dispatchEvent(new Event("change",{bubbles:true}));
          if(!await waitFor(()=>sameRoute(route(),target),650)&&!currentToken?.cancelled)
            searchBox.dispatchEvent(new KeyboardEvent("keydown",{key:"Enter",code:"Enter",bubbles:true}));
          if(await waitFor(fresh,3000))return true;
        }catch(_){}
      }
      if(await routeTo(target)&&await waitFor(fresh,3000))return true;
      if(currentToken?.cancelled)return false;
      throw new NavigationNeeded(target);
    }
    const link=[...document.querySelectorAll("a[href]")].find(a=>itemPath(a)===target && !a.closest(trackRows)) || [...document.querySelectorAll("a[href]")].find(a=>itemPath(a)===target);
    const home=document.querySelector('[data-testid=home-button]');
    if(currentToken?.cancelled) return false;
    if(target==="/" && home) home.click();
    else if(currentToken?.preservePlayback && target.startsWith("/artist/")){
      const node=link||[...document.querySelectorAll('[data-uri],[data-context-uri],[data-spotify-uri],[data-entity-uri]')]
        .find(node=>itemPath(node)===target && !node.closest(trackRows+","+playSelector));
      if(!node){
        if(await routeTo(target))return true;
        throw new NavigationNeeded(target);
      }
      clickArtist(node);
    }
    else if(link) link.click();
    if((link||target==="/")&&await waitFor(()=>sameRoute(route(),target),3200)) return true;
    if(sameRoute(route(),target)||await routeTo(target)) return true;
    throw new NavigationNeeded(target);
  }
  function clickArtist(node) {
    // Let Spotify handle its client-side link but block a bare anchor reload.
    const preventReload=event=>{if(node.contains(event.target))event.preventDefault();};
    window.addEventListener("click",preventReload);
    try { node.click(); }
    finally { window.removeEventListener("click",preventReload); }
  }
  function surfaceReady(target){
    if(!sameRoute(route(),target)||!main()||document.readyState==="loading")return false;
    if(main().getAttribute?.("aria-busy")==="true")return false;
    if(previousSurface&&sameRoute(previousSurface.target,target)){
      if(main()===previousSurface.root&&main().textContent===previousSurface.text)return false;
      previousSurface=null;
    }
    return true;
  }
  const detailPath=p=>/^\/(album|artist|playlist)\//.test(p)||p==="/collection/tracks";
  function scrollOwner(root){
    if(!root)return null;
    const rows=[...root.querySelectorAll(trackRows)];
    if(!rows.length){
      const candidates=[root,...root.querySelectorAll('div,[data-overlayscrollbars-viewport],[data-onlyfy-scroll-owner]')];
      for(let el=root.parentElement;el;el=el.parentElement)candidates.push(el);
      const owners=candidates.filter(el=>el.clientHeight>70&&el.scrollHeight>el.clientHeight+20&&/auto|scroll|overlay|hidden/.test(getComputedStyle(el).overflowY));
      return owners.find(el=>el.matches?.('[data-overlayscrollbars-viewport],[data-onlyfy-scroll-owner]'))||owners[0]||null;
    }
    const first=rows[0],last=rows.at(-1),owners=[];
    // Walk outward from the tracks. A page-level scrollbar can move without
    // scrolling the nested playlist that actually renders the next tracks.
    for(let el=first?.parentElement||root;el;el=el.parentElement){
      if(!(el.clientHeight>70&&el.scrollHeight>el.clientHeight+20)||last&&!el.contains?.(last))continue;
      const overflow=getComputedStyle(el).overflowY;
      if(/auto|scroll|overlay/.test(overflow)||el===document.scrollingElement)return el;
      if(overflow==="hidden")owners.push(el);
    }
    return owners.find(el=>el.matches?.('[data-overlayscrollbars-viewport],[data-onlyfy-scroll-owner]'))||owners[0]||null;
  }
  function detailRoot(p){
    const root=main();
    if(!root?.querySelectorAll)return root;
    // Keep recommendation and merch shelves out of an album or playlist's
    // own track list when the page exposes a dedicated list container.
    const type=p.split("/")[1];
    const preferred={playlist:'[data-testid="playlist-tracklist"],[data-testid="playlist-track-list"]',album:'[data-testid="album-tracklist"]',artist:'[data-testid="artist-popular-tracks"]'}[type];
    const withTracks=selector=>[...root.querySelectorAll(selector)].find(list=>list.querySelector?.(trackRows));
    const dedicated=(preferred&&withTracks(preferred))||withTracks('[data-testid="tracklist"],[data-testid="track-list"],[role="grid"][aria-rowcount]');
    if(dedicated)return dedicated;
    const grids=[...root.querySelectorAll('[role="grid"]')].filter(list=>list.querySelector?.(trackRows));
    if(grids.length===1)return grids[0];
    return root;
  }
  async function settledRows(p,timeout=14000,steady=300){
    let sig="", since=0;
    return waitFor(()=>{
      if(!surfaceReady(p))return null;
      const root=detailRoot(p), rows=entries(root,"track",p);
      // Loading overlays must not be mistaken for a playable page.
      if(!rows.length||root.querySelector?.('[data-testid="tracklist-skeleton"]')){sig="";return null;}
      if(!steady)return rows;
      const next=rows.length+"|"+rows[0].path+"|"+rows.at(-1).path;
      if(next!==sig){sig=next;since=Date.now();return null;}
      return Date.now()-since>=steady?rows:null;
    },timeout);
  }
  // How far down linked rows with covers follow each other without a gap, from the top of the viewport.
  // Spotify also draws rows below the viewport.
  function readyEdge(root,scroll){
    const box=scroll.getBoundingClientRect();
    let edge=null,height=0;
    for(const row of root?.querySelectorAll?.(trackRows)||[]){
      const rect=row.getBoundingClientRect();
      if(rect.bottom<=box.top)continue;
      if(rect.top>(edge??box.top)+4||!row.querySelector('a[href*="/track/"]')||!row.querySelector("img[src]"))break;
      edge=rect.bottom;height=rect.height;
    }
    return edge===null?null:{bottom:edge-box.top,height};
  }
  // True once linked rows with covers fill the viewport, so nothing is skipped.
  function rowsCover(root,scroll){
    const box=scroll.getBoundingClientRect();
    let edge=null;
    for(const row of root?.querySelectorAll?.(trackRows)||[]){
      const rect=row.getBoundingClientRect();
      if(rect.bottom<=box.top||rect.top>=box.bottom)continue;
      if(rect.top>(edge??box.top)+4)return false;
      if(!row.querySelector('a[href*="/track/"]')||!row.querySelector("img[src]"))return false;
      edge=rect.bottom;
    }
    return edge!==null&&edge>=box.bottom-4;
  }
  async function scrollSettled(p,scroll){
    const until=Date.now()+260;
    while(Date.now()<until&&!currentToken?.cancelled){
      await sleep(40);
      if(rowsCover(detailRoot(p),scroll))return;
    }
  }
  function indexedTrackWindow(root){
    const grid=root?.closest?.("[aria-rowcount]")||root?.querySelector?.("[aria-rowcount]");
    if(!grid)return null;
    const expected=Number(grid.getAttribute("aria-rowcount"));
    const rows=[...grid.querySelectorAll("[aria-rowindex]")];
    if(rows.length===0||rows.length>=expected-1)return null;
    const last=Number(rows.at(-1).getAttribute("aria-rowindex"));
    return last>0?{last,expected,row:rows.at(-1)}:null;
  }
  // Read virtualised lists in bounded batches. The next cursor is an actual
  // scroll position, not a guessed song ID; static lists use the skip index.
  // A long list is read in parts. The page stays where a part ended, so the next one goes on from there.
  // It returns to where it was once the list is read, or when no next part is asked for.
  let kept=null;
  function restoreKept(){
    if(!kept)return;
    const {p,scroll,left,position}=kept;
    if(currentToken){kept.timer=setTimeout(restoreKept,1500);return;}
    kept=null;
    // Another page can use the same scroller, and a song that was played can have moved it.
    if(scroll.isConnected!==false&&sameRoute(route(),p)&&Math.abs(scroll.scrollTop-left)<=4)scroll.scrollTop=position;
  }
  async function collectDetail(p,cursor,batchSize){
    const before=kept;
    if(before)clearTimeout(before.timer);
    kept=null;
    const root=detailRoot(p);
    if(!cursor)listOrder={source:p,first:new Map(),at:new Map(),moved:false};
    const grid=root?.closest?.("[aria-rowcount]")||root?.querySelector?.("[aria-rowcount]");
    const declared=Number(grid?.getAttribute("aria-rowcount"));
    if(declared>0&&!cursor?.scroll){
      const rows=entries(root,"track",p);
      if(rows.length>=declared){
        const start=Math.max(0,Number(cursor?.skip)||0),end=start+batchSize;
        nextCursor=end<rows.length?{scroll:0,skip:end}:null;
        return rows.slice(start,end).map((row,index)=>({...row,source:p,scrollTop:0,pageSkip:start+index}));
      }
    }
    let scroll;
    const restore=new Map();
    const findScroll=root=>{
      scroll=scrollOwner(root);
      if(scroll&&!restore.has(scroll))restore.set(scroll,before&&before.p===p&&before.scroll===scroll&&Math.abs(scroll.scrollTop-before.left)<=4?before.position:scroll.scrollTop);
      return scroll;
    };
    const playlist=p.startsWith("/playlist/");
    const start=Math.max(0,Math.min(10000000,Number(cursor?.scroll)||0));
    let skip=Math.max(0,Math.min(100000,Number(cursor?.skip)||0));
    const out=new Map(),beforeCursor=new Set(),deadline=Date.now()+16000;
    let tailSince=0,stalled=0,lastSince=0,lastPosition=start;
    nextCursor=null;
    try{
      if(findScroll(detailRoot(p))){
        scroll.scrollTop=start;
        if(Math.abs(scroll.scrollTop-start)>4)skip=0;
        await scrollSettled(p,scroll);
      }
      // Virtualized Spotify rows only exist after scrolling them into view.
      // Keep a continuation at the last real scroll position when needed.
      for(let i=0;i<80&&!currentToken?.cancelled;i++){
        if(!surfaceReady(p))break;
        const root=detailRoot(p),first=root.querySelector?.(trackRows);
        if(!scroll||scroll.isConnected===false||first&&!scroll.contains?.(first)){
          if(findScroll(root)){
            scroll.scrollTop=lastPosition;
            if(Math.abs(scroll.scrollTop-lastPosition)>4)skip=0;
            await sleep(260);
          }
        }
        const top=scroll?.scrollTop||0;
        lastPosition=top;
        const rows=entries(root,"track",p),oldSize=out.size;
        const indexed=playlist?indexedTrackWindow(root):null;
        if(skip&&beforeCursor.size===0)for(const entry of rows.slice(0,skip))beforeCursor.add(entry.path);
        for(let j=skip;j<rows.length;j++){
          const entry=rows[j];
          if(beforeCursor.has(entry.path)||out.has(entry.path))continue;
          if(out.size>=batchSize){nextCursor={scroll:top,skip:j};return [...out.values()];}
          out.set(entry.path,{...entry,source:p,scrollTop:top,pageSkip:j});
        }
        const end=scroll?Math.max(0,scroll.scrollHeight-scroll.clientHeight):0;
        // The grid counts its header: every declared track is mounted and was read above.
        if(declared>1&&rows.length>=declared-1){
          listComplete=true;
          if(!cursor&&scroll&&rows.length)nextCursor={scroll:top,skip:rows.length};
          break;
        }
        // The last song is here. Below it are only suggestions, so there is nothing left to scroll to.
        if(cursor&&scroll&&indexed&&indexed.last>=indexed.expected){
          const ready=readyEdge(root,scroll);
          lastSince=lastSince||Date.now();
          if(ready&&ready.bottom>=indexed.row.getBoundingClientRect().bottom-scroll.getBoundingClientRect().top-4||Date.now()-lastSince>=700){
            listComplete=true;break;
          }
          await sleep(100);
          continue;
        }
        if(out.size===batchSize&&scroll&&(top<end-4||!cursor)){
          nextCursor={scroll:top,skip:rows.length};
          break;
        }
        if(!scroll||top>=end-4){
          if(!cursor){
            // Return the mounted start immediately. Only check for late
            // playlist rows when the car has reached this batch.
            if(scroll&&(playlist||indexed)&&rows.length)nextCursor={scroll:top,skip:rows.length};
            // The grid counts its header, so every declared track is mounted.
            listComplete=declared>1&&rows.length>=declared-1;
            break;
          }
          const waitingForRows=indexed&&indexed.expected>indexed.last;
          // More rows may still come, or not: the car shows these songs while the next request waits for that.
          if(!tailSince&&scroll&&out.size&&(waitingForRows||playlist&&!indexed)){
            nextCursor={scroll:top,skip:rows.length};listTail=true;
            break;
          }
          if(!tailSince||out.size>oldSize)tailSince=Date.now();
          if(!scroll&&out.size&&!waitingForRows)break;
          if(Date.now()-tailSince>=(waitingForRows?6500:indexed?700:playlist?3500:1750))break;
          if(Date.now()>deadline){if(scroll)nextCursor={scroll:top,skip};break;}
          await sleep(350);
          continue;
        }
        tailSince=0;
        // On to the last row that was read, and never less than most of the viewport.
        const ready=readyEdge(root,scroll);
        const next=Math.min(end,Math.floor(Math.max(top+scroll.clientHeight*0.8,ready?top+ready.bottom-ready.height:0)));
        if(next<=top+1)break;
        if(Date.now()>deadline){nextCursor={scroll:next,skip:0};break;}
        scroll.scrollTop=next;await scrollSettled(p,scroll);
        if(indexed&&scroll.scrollTop>top+1){
          await waitFor(()=>indexedTrackWindow(detailRoot(p))?.last!==indexed.last,850);
        }
        if(scroll.scrollTop<=top+1){if(++stalled>=3)break;}else{stalled=0;skip=0;}
      }
    }finally{
      for(const [owner,position] of restore){
        if(owner.isConnected===false)continue;
        if(nextCursor&&owner===scroll&&scroll.scrollTop!==position&&!currentToken?.cancelled)
          kept={p,scroll,left:scroll.scrollTop,position,timer:setTimeout(restoreKept,1500)};
        else owner.scrollTop=position;
      }
    }
    return [...out.values()];
  }
  async function collect(root,kind,source,filtered=false,progress=null,allowScroll=true) {
    if(!root || currentToken?.cancelled) return [];
    const out=new Map();
    for(const entry of entries(root,kind,source,filtered))out.set(entry.path,entry);
    if(!allowScroll||out.size>=100)return [...out.values()].slice(0,100);
    const scroll=[root,...root.querySelectorAll("div")].filter(el=>el.clientHeight>70 && el.scrollHeight>el.clientHeight+20 && /auto|scroll/.test(getComputedStyle(el).overflowY))
      .sort((a,b)=>(b.scrollHeight-b.clientHeight)-(a.scrollHeight-a.clientHeight))[0];
    const old=scroll?.scrollTop;
    if(!scroll)return [...out.values()].slice(0,100);
    try {
      if(scroll && out.size && progress)progress([...out.values()].slice(0,100));
      if(scroll && old>0) scroll.scrollTop=0;
      for(let i=0;i<8 && !currentToken?.cancelled;i++) {
        if(scroll && (i>0||old>0)) await sleep(125);
        for(const entry of entries(root,kind,source,filtered)) out.set(entry.path,entry);
        if(!scroll || out.size>=100 || scroll.scrollTop+scroll.clientHeight>=scroll.scrollHeight-4) break;
        scroll.scrollTop+=Math.max(100,scroll.clientHeight-50);
      }
    } finally {if(scroll) scroll.scrollTop=old;}
    return [...out.values()].slice(0,100);
  }
  async function libraryBrowse(target,progress=null,allowScroll=true,cursor=null) {
    const shortcut=document.querySelector("#onlyfy-library");
    if(shortcut?.getAttribute("aria-expanded")==="false")shortcut.click();
    else if(typeof Event!=="undefined"){
      // The responsive layout can keep the virtualized library hidden until
      // its own navigation state is open, even when the shortcut is absent.
      window.dispatchEvent(new Event("onlyfy:car-library-open"));
    }
    if(!await waitFor(library,4500)) return [];
    if(currentToken?.cancelled)return [];
    const root=library();
    const toggle=()=>libraryRoots().map(root=>root.querySelector?.('[data-testid=expand-library-button],[data-testid=expand-your-library],[data-testid=expand-library],[data-testid=collapse-library-button],[data-testid=collapse-your-library],button[aria-label*="Your Library" i],button[title*="Your Library" i],button[aria-label*="biblioteca" i]')).find(Boolean);
    if(!entries(root,null,target).length){
      const button=toggle()||libraryRoots().flatMap(root=>[...(root.querySelectorAll?.("button[aria-label]")||[])]).find(b=>says("libraryOpen",b.getAttribute("aria-label")));
      const description=(button?.getAttribute("aria-label")||button?.getAttribute("title")||"");
      if(button && (button.getAttribute("aria-expanded")==="false" || /expand|open|expandir|abrir/i.test(description) || says("libraryOpen",description) ||
          (!description && button.getAttribute("aria-expanded")!=="true")))button.click();
    }
    const kind={playlists:"playlist",artists:"artist",albums:"album"}[target];
    const roots=()=>libraryRoots().filter(rendered);
    if(target==="library"){
      const selected=selectedLibraryFilters();
      if(selected.length){
        (clearLibraryFilter()||selected[0]).click();
        await waitFor(()=>!selectedLibraryFilters().length,2200);
      }
      const read=()=>roots().map(rail=>({rail,rows:entries(rail,null,target)}));
      let signature="",since=0;
      await waitFor(()=>{
        if(emptyLibrary()&&!selectedLibraryFilters().length)return true;
        const lists=read();
        const rows=lists.flatMap(list=>list.rows);
        if(!rows.length||lists.some(({rail})=>rail.getAttribute?.("aria-busy")==="true"))return false;
        const current=rows.map(row=>row.path).join("|");
        if(signature!==current){signature=current;since=Date.now();return false;}
        return Date.now()-since>=650;
      },5500);
      if(currentToken?.cancelled)return [];
      return readLibraryPage(read,allowScroll,cursor);
    }
    const selected=()=>selectedLibraryFilters().some(el=>filterKind(el)===target);
    const findFilter=()=>libraryFilterControls().find(el=>filterKind(el)===target);
    const before=()=>roots().flatMap(rail=>entries(rail,kind,target,false).map(row=>row.path)).join("|");
    if(!selected()){
      const other=selectedLibraryFilters();
      if(other.length){
        const clear=clearLibraryFilter()||other[0];
        clear.click();
        await waitFor(()=>findFilter()&&(!selectedLibraryFilters().length||selected()),1600);
      }
      const filter=await waitFor(findFilter,1800);
      if(filter&&!selected())filter.click();
    }
    const original=before();
    const read=()=>roots().map(rail=>({rail,rows:entries(rail,kind,target,selected())}));
    await waitFor(()=>{
      const rows=read().flatMap(list=>list.rows);
      return (selected()||!findFilter())&&(rows.length||emptyLibrary()) || !!before()&&before()!==original;
    },4800);
    if(currentToken?.cancelled)return [];
    return readLibraryPage(read,allowScroll,cursor);
  }
  async function readLibraryPage(read,allowScroll,cursor){
    const batchSize=80;
    const initial=read();
    const primary=initial.reduce((best,list)=>!best||list.rows.length>best.rows.length?list:best,null);
    const scroll=allowScroll&&scrollOwner(primary?.rail);
    const old=scroll?.scrollTop||0;
    let skip=Math.max(0,Number(cursor?.skip)||0);
    const out=new Map(), prefix=new Set(), deadline=Date.now()+8500;
    try{
      if(scroll){
        scroll.scrollTop=Math.max(0,Number(cursor?.scroll)||0);
        if(Math.abs(scroll.scrollTop-old)>4)await sleep(210);
      }
      for(let step=0;step<48&&!currentToken?.cancelled;step++){
        const rows=uniqueLibraryItems(read().flatMap(list=>list.rows));
        const top=scroll?.scrollTop||0;
        if(step===0)for(const item of rows.slice(0,skip))prefix.add(item.resolvedRoute||item.path);
        for(let index=skip;index<rows.length;index++){
          const item=rows[index], key=item.resolvedRoute||item.path;
          if(prefix.has(key)||out.has(key))continue;
          if(out.size===batchSize){nextCursor={scroll:top,skip:index};return uniqueLibraryItems([...out.values()]);}
          out.set(key,{...item,scrollTop:top});
        }
        const end=scroll?scroll.scrollHeight-scroll.clientHeight:0;
        if(!scroll||top>=end-4)break;
        const next=Math.min(end,top+Math.max(1,Math.floor(scroll.clientHeight*0.75)));
        if(step===47||Date.now()>deadline){nextCursor={scroll:next,skip:0};break;}
        scroll.scrollTop=next;
        if(scroll.scrollTop<=top)break;
        skip=0;
        await sleep(180);
      }
      return uniqueLibraryItems([...out.values()]);
    }finally{if(scroll)scroll.scrollTop=old;}
  }
  function emptyLibrary(){
    return libraryRoots().filter(rendered).some(rail=>[...rail.querySelectorAll('[data-testid="empty-library"],[data-testid="empty-state"]')].some(rendered));
  }
  function uniqueLibraryItems(items) {
    const byPath=new Map();
    for(const item of items){
      const key=item.resolvedRoute||item.path;
      const previous=byPath.get(key);
      if(!previous||item.path===key&&previous.path!==key||!previous.artwork&&item.artwork)
        byPath.set(key,item);
    }
    const entries=[...byPath.values()];
    return entries.filter(item=>!item.path.startsWith("/onlyfy-local/") ||
      !entries.some(other=>!other.path.startsWith("/onlyfy-local/") &&
        clean(other.title).toLowerCase()===clean(item.title).toLowerCase() &&
        (item.artwork&&item.artwork===other.artwork ||
          (!item.artwork||!other.artwork)&&other.subtitle===item.subtitle)));
  }
  const queueButton=()=>document.querySelector('[data-testid="control-button-queue"],[data-testid="queue-button"],button[aria-label="Queue" i],button[aria-label="Fila" i],button[aria-label="Fila de reprodução" i]')||
    (globalThis.onlyfySpotify&&[...(document.querySelectorAll?.("button[aria-label]")||[])].find(b=>says("queue",b.getAttribute("aria-label"))))||null;
  const queueName=text=>/^(queue|play queue|fila|fila de reprodução)$/i.test(text||"")||says("queue",text);
  const queueSelector='[data-testid="queue-panel"],[data-testid="queue-container"],#queue-panel,[data-testid="queue-page"],[data-testid="queue-tracklist"],.main-queue-queue,[data-onlyfy-player-pane="queue"]';
  function queuePanel(){
    const direct=document.querySelector(queueSelector);
    if(direct && !direct.closest?.('[hidden],[aria-hidden="true"]'))return direct;
    const id=queueButton()?.getAttribute?.("aria-controls");
    const controlled=id&&document.getElementById?.(id);
    const rails=[controlled,...(document.querySelectorAll?.('#Desktop_PanelContainer_Id[aria-label],[data-testid="right-sidebar"],.Root__right-sidebar,#expanded-panel-portal')||[])];
    for(const rail of rails){
      if(!rail?.querySelector || rail.closest?.('[hidden],[aria-hidden="true"]'))continue;
      if(rail===controlled || queueName(rail.getAttribute?.("aria-label")) ||
          [...(rail.querySelectorAll?.('h1,h2,h3,[role="heading"]')||[])].some(h=>queueName(label(h))))return rail;
    }
    return null;
  }
  const queueEmpty=panel=>!!panel?.querySelector?.('[data-testid="empty-state"],[data-testid="empty-queue"],[data-testid="queue-empty"]')||/^(?:your queue is empty|queue is empty|a tua fila está vazia|a fila está vazia)[.!]?$/im.test(panel?.innerText||"")||
    (panel?.innerText||"").split("\n").some(line=>says("queueEmpty",line));
  async function queueBrowse(allowScroll=true){
    // The button can appear later than the page, miss a click while the player still
    // starts, or say that the queue is open when it is not.
    let clicked=0;
    const open=()=>{
      const button=queueButton(),now=Date.now();
      if(!button||currentToken?.cancelled)return;
      const pressed=button.getAttribute?.("aria-pressed")==="true"||button.getAttribute?.("aria-expanded")==="true";
      if(pressed&&!clicked){clicked=now;return;}
      if(clicked&&now-clicked<3500)return;
      button.click();
      // Closed now, so the next look opens it again.
      clicked=pressed?now-3200:now;
    };
    let signature,since=0;
    const root=await waitFor(()=>{
      const panel=queuePanel();
      if(!panel)open();
      if(!panel||panel.getAttribute?.("aria-busy")==="true"||panel.querySelector?.('[data-testid="queue-skeleton"],[data-testid="tracklist-skeleton"]'))return null;
      const rows=entries(panel,"track","queue"),empty=queueEmpty(panel);
      if(!rows.length&&!empty)return null;
      const next=empty?"empty":rows.map(row=>row.path).join("|");
      if(next!==signature){signature=next;since=Date.now();return null;}
      return Date.now()-since>=650?panel:null;
    },9000);
    return root?collect(root,"track","queue",false,null,allowScroll):[];
  }
  async function getLocal(id) {
    const saved=localRows.get(id);
    if (!saved) return null;
    if(saved.source==="queue"){
      if(!queuePanel())await queueBrowse(true);
      const panel=queuePanel();
      if(!panel||!entries(panel,"track","queue").some(item=>item.path===id))return null;
      return localRows.get(id)?.row||null;
    }
    const matches=row=>row?.isConnected &&
      rowTitle(row,saved.kind)===saved.title;
    const librarySource=["library","playlists","artists","albums"].includes(saved.source);
    if(!librarySource&&matches(saved.row)&&(!detailPath(saved.source||"")||sameRoute(route(),saved.source)))return saved.row;
    if(librarySource) {
      await libraryBrowse(saved.source,null,false); const row=localRows.get(id)?.row; if(matches(row))return row;
      const found=[...localRows.values()].filter(x=>x.source===saved.source&&x.kind===saved.kind&&x.title===saved.title&&matches(x.row));
      if(found.length===1){localRows.set(id,{...found[0],resolved:saved.resolved||found[0].resolved});return found[0].row;}
    }
    else if(/^\/search\/[^/]+\/albums$/.test(saved.source||"")&&!sameRoute(route(),saved.source)){
      const base=saved.source.slice(0,-7);
      await navigate(base);
      await searchAlbums(base,false);
    }
    else if(saved.source && !saved.source.startsWith("/onlyfy-local/")) {await navigate(saved.source);if(detailPath(saved.source))await settledRows(saved.source,10000);}
    const root=librarySource?library():main();
    if(!root) return null;
    const scroll=scrollOwner(root);
    if(scroll) scroll.scrollTop=Number(saved.scrollTop)||0;
    for(let i=0;i<24 && !currentToken?.cancelled;i++) {
      if(scroll) await sleep(220);
      entries(root,saved.kind,saved.source,librarySource||/^\/search\/[^/]+\/albums$/.test(saved.source||""));
      const row=localRows.get(id)?.row;
      if(matches(row)) return row;
      if(!scroll||scroll.scrollTop+scroll.clientHeight>=scroll.scrollHeight-4) break;
      scroll.scrollTop+=Math.max(100,scroll.clientHeight-50);
    }
    return null;
  }
  async function openRenderedEntity(target){
    const saved=localRows.get(target);
    if(!saved)return "";
    const kind=target.split("/")[2];
    const resolved=saved.resolved;
    let failed=null;
    if(resolved&&path(resolved)){
      if(sameRoute(route(),resolved))return resolved;
      // When the address alone does not open the list, its row is clicked below.
      try{if(await navigate(resolved))return resolved;}
      catch(error){if(!(error instanceof NavigationNeeded))throw error;failed=error;}
    }
    const row=await getLocal(target);
    if(!row?.isConnected){if(failed)throw failed;return "";}
    const heading=main()?.querySelector?.('h1,[data-testid="entity-title"]');
    if(route().startsWith("/"+kind+"/")&&label(heading)===saved.title){saved.resolved=path(route());return saved.resolved;}
    // A row can expose a destination on its parent, an image wrapper, or
    // a child title rather than on the metadata container we extracted.
    const parents=[];for(let n=row;n&&parents.length<6;n=n.parentElement)parents.push(n);
    const links=[...parents,...candidates(row)].filter(Boolean);
    const direct=links.map(itemPath).find(p=>p.startsWith("/"+kind+"/"));
    if(direct&&!(failed&&direct===resolved)){
      saved.resolved=direct;
      if(sameRoute(route(),direct))return direct;
      if(!currentToken?.preservePlayback||kind!=="artist")if(await navigate(direct))return direct;
    }
    const before=route(),oldRoot=main(),oldText=oldRoot?.textContent;
    const titleNode=leafTexts(row).find(x=>x.text===saved.title)?.el;
    const clickable=el=>{
      if(!el||isPlay(el)||/^(?:play|pause|more options|menu|reproduzir|pausar)\b/i.test(el.getAttribute?.("aria-label")||"")||
          ["moreOptions","moreFor"].some(name=>says(name,el.getAttribute?.("aria-label")))||el.matches?.('[data-testid="more-button"]'))return false;
      const link=itemPath(el);
      return !link||link.startsWith("/"+kind+"/");
    };
    const targets=[...new Set([titleNode?.closest?.('button,[role=button],a[href]'),...parents.filter(el=>el.matches?.('[role=row],[role=button],[role=listitem],[tabindex="0"]')),titleNode,row,...(row.querySelectorAll?.('a[href],[role=button],[tabindex="0"],img')||[])].filter(clickable))];
    for(const node of targets.slice(0,5)){
      if(currentToken?.cancelled)return "";
      node.scrollIntoView?.({block:"nearest"});
      if(currentToken?.preservePlayback&&kind==="artist")clickArtist(node);
      else node.click();
      // Route confirmation and loading track rows are deliberately separate.
      const opened=await waitFor(()=>{const p=path(route());return p.startsWith("/"+kind+"/")&&p!==before?p:null;},2300);
      if(opened){previousSurface={target:opened,root:oldRoot,text:oldText};saved.resolved=opened;const current=localRows.get(target);if(current)current.resolved=opened;return opened;}
    }
    if(failed&&!currentToken?.cancelled)throw failed;
    return "";
  }
  async function browse(target,progress=null,allowScroll=true,refresh=false,cursor=null,batchSize=50) {
    if(["library","playlists","artists","albums"].includes(target))
      return libraryBrowse(target,progress,allowScroll||target==="library"||target==="playlists"||target==="artists",cursor);
    if(target==="queue")return queueBrowse(allowScroll);
    let p=target==="home"?"/":target==="search"?"/search":target==="songs"?"/collection/tracks":path(target);
    const oldHomeLinks=target==="home"&&!sameRoute(route(),"/")
      ?new Map(candidates(main()).map(node=>[node,itemPath(node)])):null;
    if(target.startsWith("/onlyfy-local/") && !target.startsWith("/onlyfy-local/track/")) {
      p=await openRenderedEntity(target);
      if(!p)return [];
    } else if(!p||!await navigate(p,refresh)) return [];
    const detail=detailPath(p);
    const kind=detail?"track":null;
    if(detail){
      // A spinner or header alone is not a successful detail load.
      // The next part of a list is scrolled to anyway, which waits for its rows.
      if(!await settledRows(p,14000,cursor?0:300))throw new NavigationNeeded(p);
      const items=await collectDetail(p,cursor,batchSize);
      if(!items.length&&!cursor)throw new NavigationNeeded(p);
      return [{path:p,title:"Play all",subtitle:"",playAll:true},...items];
    }
    const ready=await waitFor(()=>{
      if(!surfaceReady(p))return false;
      if(oldHomeLinks?.size&&!candidates(main()).some(node=>{
        const href=itemPath(node);
        return href&&href!==oldHomeLinks.get(node);
      }))return false;
      const rows=entries(main(),kind,p);
      return rows.length?rows:null;
    },8500);
    if(currentToken?.cancelled)return [];
    if(!ready)throw new NavigationNeeded(p);
    if(target==="home")return hydrateHomeArtwork(ready);
    return (await collect(main(),kind,p,false,progress,allowScroll)).filter(x=>x.path!==p||x.playAll);
  }
  /** For "For you" in Android Auto: the lists on Home and in the Library, as far as the page shows them. Changes nothing. */
  globalThis.onlyfyForYou = () => {
    if(currentToken||route()!=="/"||!main())return null;
    const list=item=>/^\/(?:playlist|album|artist)\/|^\/collection\/tracks$/.test(item.path)&&item.title&&item.artwork;
    const short=({path,title,subtitle,artwork})=>({path,title,subtitle,artwork});
    const home=entries(main(),null,"/").map(item=>item.path.startsWith("/onlyfy-local/")?{...item,path:item.resolvedRoute||""}:item);
    // Library rows have no link. Spotify's address of the list is in the id of the title.
    const saved=[...document.querySelectorAll('[id^="listrow-title-spotify:"]')].map(title=>{
      const row=title.closest(libraryRows)||title.parentElement,p=path(title.id.slice(14));
      return {path:p,title:clean(title.textContent),subtitle:clean(document.getElementById("listrow-subtitle-"+title.id.slice(14))?.textContent),
        artwork:p?visual(row,null,p,"library").artwork:""};
    });
    return {home:home.filter(list).slice(0,20).map(short),library:saved.filter(list).slice(0,20).map(short)};
  };
  async function hydrateHomeArtwork(initial){
    const cards=rows=>rows.slice(0,24).some(item=>!item.artwork&&!/^\/(?:genre|section)\//.test(item.path));
    if(!cards(initial))return initial;
    const owner=scrollOwner(main());
    const old=owner?.scrollTop||0;
    const entriesByPath=new Map(initial.map(item=>[item.path,item]));
    const merge=()=>{
      for(const row of entries(main(),null,"/")){
        const previous=entriesByPath.get(row.path);
        if(!previous||row.artwork&&!previous.artwork)entriesByPath.set(row.path,row);
      }
    };
    try{
      // Advance the actual shelf viewport so Spotify attaches lazy artwork.
      // Keep the original Home order and put the phone back at its prior offset.
      if(owner)owner.scrollTop=0;
      for(let step=0;step<6&&!currentToken?.cancelled&&surfaceReady("/");step++){
        await sleep(220);
        merge();
        if(!cards([...entriesByPath.values()]))break;
        if(!owner)continue;
        const next=Math.min(owner.scrollHeight-owner.clientHeight,owner.scrollTop+Math.floor(owner.clientHeight*.8));
        if(next<=owner.scrollTop)break;
        owner.scrollTop=next;
      }
      return [...entriesByPath.values()];
    }finally{if(owner)owner.scrollTop=old;}
  }
  const playerButton=()=>document.querySelector('[data-testid="control-button-playpause"],[data-testid="play-pause-button"]');
  const musicPlays=()=>{
    if(globalThis.navigator?.mediaSession?.playbackState==="playing")return true;
    return listPlaying(playerButton())||[...document.querySelectorAll("audio")].some(a=>a.paused===false&&!a.ended);
  };
  function currentSong(){
    const data=globalThis.navigator?.mediaSession?.metadata;
    const link=document.querySelector('[data-testid="now-playing-widget"],[data-testid="now-playing-bar"]')?.querySelector?.('a[href*="/track/"],[data-testid="now-playing-track-link"]');
    return [data?.title,data?.artist,data?.album,link?.getAttribute?.("href")||link?.textContent].join("|");
  }
  const usablePlay=button=>!!button&&!button.disabled&&button.getAttribute("aria-disabled")!=="true"&&!currentToken?.cancelled;
  // Presses a Play button. While another song plays, that press can go unnoticed, so look whether
  // the music really changed. If not, do what works from silence: pause first, then press again.
  async function clickPlay(button,find=()=>button) {
    if(!usablePlay(button))return false;
    const token=currentToken;
    if(listPlaying(button))return true;
    const playing=musicPlays(),before=currentSong();
    if(token)token.clicked=true;
    button.click();
    if(!playing)return true;
    const changed=()=>musicPlays()&&(currentSong()!==before||listPlaying(find()));
    if(await waitFor(changed,4000)){token.started=true;return true;}
    if(token?.cancelled)return false;
    const pause=playerButton();
    if(listPlaying(pause))pause.click();
    else document.querySelectorAll("audio").forEach(a=>a.pause());
    await waitFor(()=>!musicPlays(),2500);
    for(const type of ["click","dblclick"]){
      const next=find()||button;
      if(token?.cancelled)break;
      if(type==="click"){if(!listPlaying(next))next.click();}
      else next.closest?.(trackRows)?.dispatchEvent(new MouseEvent("dblclick",{bubbles:true,cancelable:true,detail:2}));
      if(await waitFor(()=>musicPlays(),4000)){token.started=true;return true;}
    }
    // Nothing worked: at least the music from before goes on.
    if(!musicPlays()&&usablePlay(playerButton()||button))(playerButton()||button).click();
    return false;
  }
  function trackButton(target,listOnly=false) {
    for(const a of [...(!listOnly&&queuePanel()?candidates(queuePanel()):[]),...(main()?candidates(main()):[])]) {
      if(itemPath(a)!==target) continue;
      const row=a.closest(trackRows+",[role=row],[role=listitem],li")|| (main()?plainTrackRows(main()).find(el=>el.contains?.(a)):null);
      const b=playButton(row);
      if(b) return b;
    }
    return null;
  }
  async function playRow(row,wait) {
    const find=()=>playButton(row);
    // Track rows can expose their play button on hover only.
    if(!usablePlay(find()))row.dispatchEvent(new MouseEvent("mouseover",{bubbles:true}));
    return clickPlay(await waitFor(find,wait),find);
  }
  async function playCopy(entry) {
    const p=path(entry.copyOf);
    if(!await navigate(entry.source)||!await settledRows(entry.source,10000))return false;
    const scroll=scrollOwner(detailRoot(entry.source));
    if(scroll&&Number.isFinite(entry.scrollTop)&&Math.abs(scroll.scrollTop-entry.scrollTop)>20){scroll.scrollTop=entry.scrollTop;await sleep(350);}
    const row=await waitFor(()=>candidates(detailRoot(entry.source)).filter(a=>itemPath(a)===p&&placeOf(a)===entry.place)
      .map(a=>a.closest(trackRows+",[role=row]")).find(Boolean),1500);
    if(!row)return play(p,entry);
    return playRow(row,1000);
  }
  async function play(target,entry=null) {
    if(entry?.copyOf&&entry.path===target&&path(entry.copyOf).startsWith("/track/")&&detailPath(entry.source||""))return playCopy(entry);
    if(target.startsWith("/onlyfy-local/track/")) {
      const row=await getLocal(target);
      if(!row?.isConnected) return false;
      return playRow(row,2000);
    }
    const p=path(target);
    if(!p || /^\/(genre|section)\//.test(p)) return false;
    if(p.startsWith("/track/")) {
      if(entry&&detailPath(entry.source||"")){
        if(!await navigate(entry.source)||!await settledRows(entry.source,10000))return false;
        const scroll=scrollOwner(detailRoot(entry.source));
        if(scroll&&Number.isFinite(entry.scrollTop)&&Math.abs(scroll.scrollTop-entry.scrollTop)>20){scroll.scrollTop=entry.scrollTop;await sleep(350);}
      }
      const find=()=>trackButton(p,!!entry&&detailPath(entry.source||""));
      const button=find();
      if(usablePlay(button))return clickPlay(button,find);
      const link=main() && candidates(main()).find(a=>itemPath(a)===p);
      const row=link?.closest(trackRows+",[role=row]")||plainTrackRows(main()).find(el=>el.contains?.(link));
      if(row&&await playRow(row,1000))return true;
    }
    if(entry&&detailPath(entry.source||""))return false;
    if(!await navigate(p)) return false;
    const find=()=>listPlayButton(main())||(p.startsWith("/track/")&&trackButton(p));
    return clickPlay(await waitFor(find,5000),find);
  }
  function explicitNoResults(){
    const root=main();
    return !!root?.querySelector?.('[data-testid="search-no-results"],[data-testid="no-results"],[data-testid="empty-search"]') || /(?:no results found|no results for|no matching results|nenhum resultado|sem resultados)/i.test(root?.innerText||"") ||
      (root?.innerText||"").split("\n").some(line=>says("noResults",line));
  }
    let renderedSearch;
  async function searchBrowse(query) {
    const wanted=clean(query);
    if(!wanted)return [];
    const target="/search/"+encodeURIComponent(wanted);
    if(!await navigate(target))return [];
    // The top-result card often loads before songs. Give the song section
    // a chance to mount and avoid returning the previous search's content.
    const initial=await waitFor(()=>{
      if(!surfaceReady(target))return false;
      const rows=searchRows(target);
      if(rows.length&&renderedSearch&&!sameRoute(renderedSearch.target,target)&&
         searchFingerprint(rows)===renderedSearch.fingerprint)return false;
      return rows.length||explicitNoResults();
    },6500);
    if(currentToken?.cancelled)return [];
    if(!initial)throw new NavigationNeeded(target);
    const started=Date.now();let signature="", changed=started;
    // Search sections arrive independently. Wait for a quiet interval, not
    // merely the first song.
    await waitFor(()=>{
      if(!surfaceReady(target))return null;
      const next=searchRows(target).map(x=>x.path+"|"+x.title).join("\n");
      if(next!==signature){signature=next;changed=Date.now();}
      return Date.now()-started>=2600&&Date.now()-changed>=1000;
    },6500);
    if(currentToken?.cancelled)return [];
    if(!surfaceReady(target))throw new NavigationNeeded(target);
    // The car shows what the page shows: the same items in the same sections and order.
    const results=searchRows(target);
    const fingerprint=searchFingerprint(results);
    if(results.length&&renderedSearch&&!sameRoute(renderedSearch.target,target)&&fingerprint===renderedSearch.fingerprint)
      throw new NavigationNeeded(target);
    if(results.length)renderedSearch={target,fingerprint};
    else if(!explicitNoResults())throw new NavigationNeeded(target);
    return results;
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
      // A native retry may have reloaded the document and erased opaque row
      // references. Use the already observed, type-checked destination.
      const resolved=path(request.resolvedRoute);
      if(local&&local[1]!=="track"&&resolved.startsWith("/"+local[1]+"/")&&!localRows.has(target))
        localRows.set(target,{resolved,kind:local[1]});
      if(local&&!localRows.has(target)&&request.entry){
        const {source,title,subtitle}=request.entry;
        if(typeof source==="string"&&typeof title==="string"&&typeof subtitle==="string"&&
          (["library","playlists","artists","albums","/","/search","queue"].includes(source)||path(source)||/^\/search\/[^/?#]{1,600}(?:\/albums)?$/.test(source))&&
          localId(local[1],clean(title),clean(subtitle),source)===target)
          localRows.set(target,{row:null,source,kind:local[1],title:clean(title),subtitle:clean(subtitle),resolved:path(request.resolvedRoute)||path(request.entry.resolvedRoute),scrollTop:request.entry.scrollTop});
      }
      if(local&&localRows.has(target)&&request.entry?.scrollTop!=null)localRows.get(target).scrollTop=request.entry.scrollTop;
      if(local&&request.resolvedRoute&&localRows.has(target)) localRows.get(target).resolved=path(request.resolvedRoute)||localRows.get(target).resolved;
      if(request.action==="listState"){
        const p=path(target),button=listPlayButton(main());
        return {ok:!!p&&sameRoute(route(),p),active:listPlaying(button)};
      }
      if(request.action==="prepareList"){
        let p=path(target);
        if(target.startsWith("/onlyfy-local/"))p=await openRenderedEntity(target);
        else if(p&&!await navigate(p))p="";
        if(!p||!detailPath(p))return {ok:false};
        let rows=await settledRows(p);
        if(!rows)throw new NavigationNeeded(p);
        const scroll=scrollOwner(detailRoot(p));
        if(scroll&&scroll.scrollTop>0){
          scroll.scrollTop=0;
          await sleep(350);
          rows=await settledRows(p,6000);
        }
        const selected=rows?.[0];
        return {ok:!!selected,listPath:p,firstPath:selected?.path,firstTitle:selected?.title,firstArtist:selected?.subtitle,selected};
      }
      if(request.action==="playList"){
        const p=path(target);
        if(!p||!detailPath(p)||!surfaceReady(p))return {ok:false};
        if(request.shuffle===true){
          const button=listPlayButton(main());
          if(button){
            if(listPlaying(button)){
              // This list plays already, now shuffled: go to another of its songs.
              const before=currentSong(),next=document.querySelector('[data-testid="control-button-skip-forward"]');
              if(usablePlay(next)){next.click();await waitFor(()=>currentSong()!==before,3000);}
              return {ok:true,requested:false,listButton:true,started:true};
            }
            const ok=await clickPlay(button,()=>listPlayButton(main()));
            return {ok,requested:ok,listButton:true,...(token.started?{started:true}:{})};
          }
        }
        const scroll=scrollOwner(detailRoot(p));if(scroll&&scroll.scrollTop>0){scroll.scrollTop=0;await sleep(350);}
        const rows=await settledRows(p,6000);
        const first=rows?.[0];
        if(!first || (request.firstPath&&request.firstPath!==first.path))return {ok:false};
        const selected=request.shuffle===true?rows[Math.floor(Math.random()*rows.length)]:first;
        const ok=await play(selected.path,{...selected,source:p,scrollTop:0});
        return {ok,requested:ok,firstPath:selected.path,firstTitle:selected.title,firstArtist:selected.subtitle,...(token.started?{started:true}:{})};
      }
      if(request.action==="browse"||request.action==="browsePage"){
        const listed=path(target);
        const source=request.entry?.source;
        const librarySource=["library","playlists","albums","artists"].includes(source);
        if(listed&&detailPath(listed)&&!sameRoute(route(),listed)){
          if(token.preservePlayback&&listed.startsWith("/artist/")){
            const artistIsRendered=()=>candidates(document).some(node=>itemPath(node)===listed);
            if(librarySource&&!artistIsRendered())await libraryBrowse("artists",null,request.allowScroll===true);
            if(!artistIsRendered()&&request.entry?.title){
              const query="/search/"+encodeURIComponent(request.entry.title);
              if(await navigate(query))await waitFor(artistIsRendered,3000);
            }
          }else if(librarySource&&!candidates(document).some(node=>itemPath(node)===listed)) {
            await libraryBrowse(source,null,false);
          }
        }
        nextCursor=null;listComplete=false;listTail=false;
        const cursor=request.action==="browsePage"&&Number.isInteger(request.cursorSkip)
          ?{scroll:request.cursorScroll,skip:request.cursorSkip}:request.cursor;
        const batchSize=Number.isInteger(request.trackBatchSize)?Math.max(1,Math.min(200,request.trackBatchSize)):50;
        const items=await browse(target,null,request.allowScroll===true,request.refresh===true,cursor,batchSize);
        return {ok:items.length>0 || (["library","playlists","artists","albums"].includes(target) && emptyLibrary()) || (target==="queue" && queueEmpty(queuePanel())),items,...(nextCursor?{nextCursor}:{}),...(listComplete?{complete:true}:{}),...(listTail?{tail:true}:{})};
      }
      if(request.action==="searchBrowse"){
        const items=await searchBrowse(target);
        return {ok:items.length>0||explicitNoResults(),items,needsRefresh:items.length===0||!items.some(x=>x.path.includes("/track/"))};
      }
      if(request.action==="play"){
        const ok=await play(target,request.entry);
        return {ok};
      }
      if(request.action==="search")return {ok:await search(target)};
      return {ok:false};
    }catch(error){
      if(!(error instanceof NavigationNeeded))return {ok:false};
      const browsingSearch=request.action==="searchBrowse";
      const browsingHome=request.action==="browse"&&request.target==="home";
      // Reloading the document also tears down Spotify's active player.
      const browsingArtist=(request.action==="browse"||request.action==="browsePage") &&
        /^\/(?:onlyfy-local\/)?artist\//.test(request.target);
      // The music may have been stopped while this was read: then there is nothing left to keep.
      if(token.preservePlayback&&token.stillPlaying?.()!==false&&(browsingSearch||browsingHome||browsingArtist))return {ok:false,preservePlayback:true};
      return {ok:false,redirect:error.target};
    }
    finally{currentToken=null;}
  };
})();

