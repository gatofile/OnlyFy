// Only runs playback selection on explicit Android Auto Play commands.
(() => {
  if (window !== window.top) return;
  const route = () => location.pathname.replace(/^\/intl-[a-zA-Z-]+(?=\/)/, "");
  const musicPath = p => /^\/(?:track|album|playlist)\/[a-zA-Z0-9]{1,64}$/.test(p);
  const target = a => {
    try {
      // The hidden list of languages has links to the page that was loaded first.
      if (a.closest?.('[data-testid="language-selection-modal"],[data-testid^="language-option"]')) return "";
      const u = new URL(a.getAttribute("href"), location.origin);
      const p = u.pathname.replace(/^\/intl-[a-zA-Z-]+(?=\/)/, "");
      return u.origin === location.origin && musicPath(p) ? p : "";
    } catch (_) { return ""; }
  };
  const enabled = b => b && !b.disabled && b.getAttribute("aria-disabled") !== "true" && b.getClientRects().length;
  // Spotify's names for its buttons, in every language we know them in.
  const says = (name,text) => !!globalThis.onlyfySpotify?.says(name,text);
  // A selector for a control by the name Spotify gives it, in every language.
  const named = (element,...names) => globalThis.onlyfySpotify?.named?.(element,...names) || ":not(*)";
  const pauseLabel = b => /^(pause|pausar|pausa|mettre en pause|anhalten|pausieren)\b/i.test(b?.getAttribute("aria-label") || "") ||
    says("pause",b?.getAttribute("aria-label"));
  const globalButton = () => document.querySelector('[data-testid="control-button-playpause"], [data-testid="play-pause-button"]');
  const playing = () => {
    try { if (navigator.mediaSession?.playbackState === "playing") return true; } catch (_) {}
    return pauseLabel(globalButton()) || [...document.querySelectorAll("audio")].some(a => !a.paused && !a.ended);
  };
  const sleep = ms => new Promise(resolve => setTimeout(resolve, ms));
  const documentId=Date.now().toString(36)+":"+Math.random().toString(36).slice(2);
  let port, active, lastResult;
  // A Gecko background message can stall indefinitely during startup.
  // Time-limit it and retry through the other existing native transport.
  const bounded=async promise=>{
    let timer;
    try{return await Promise.race([promise,new Promise((_,reject)=>{timer=setTimeout(()=>reject(new Error("car relay timeout")),3000);})]);}
    finally{if(timer!==undefined&&typeof clearTimeout==="function")clearTimeout(timer);}
  };
  const rpc = async data => {
    try { if (typeof browser.runtime.sendMessage === "function") return await bounded(browser.runtime.sendMessage({onlyfyCar:true,data})); } catch (_) {}
    return bounded(browser.runtime.sendNativeMessage("onlyfy_car",data));
  };
  const send = result => {
    try { if (port) port.postMessage(result); } catch (_) { port = null; }
    rpc({type:"result", ...result}).catch(()=>{});
  };
  async function waitPlaying(token, ms) {
    const until = Date.now()+ms;
    while (!token.cancelled && Date.now()<until) {
      if (playing()) return true;
      await sleep(200);
    }
    return !token.cancelled && playing();
  }
  async function clickPlay(button, token) {
    if (!enabled(button) || token.cancelled || pauseLabel(button)) return false;
    token.clicked = true;
    button.click();
    return waitPlaying(token, 4000);
  }
  // Restart: Play turned into Pause before Spotify's player was ready, so nothing is heard.
  async function unstick(token) {
    if (!pauseLabel(globalButton())) return;
    token.clicked = true;
    globalButton().click();
    await sleep(600);
  }
  async function resume(token, restart) {
    const deadline = Date.now()+10000;
    let triedGlobal = false;
    if (restart) await unstick(token);
    while (!token.cancelled && Date.now()<deadline) {
      if (playing()) return {ok:true};
      const current = globalButton();
      if (!triedGlobal && enabled(current)) {
        triedGlobal = true;
        if (await clickPlay(current,token)) return {ok:true};
        if (token.cancelled) break;
      }
      // The song in the player is wanted again, not another list.
      if (restart) { triedGlobal = false; await sleep(250); continue; }
      const main = document.querySelector('main, [data-testid="main-view-container"], #main-view');
      if (main) {
        const path = route();
        if (musicPath(path) || path === "/collection/tracks") {
          const button = main.querySelector('[data-testid="action-bar"] [data-testid="play-button"], [data-testid="tracklist-row"] [data-testid="play-track-button"]');
          if (enabled(button)) {
            const ok = await clickPlay(button,token);
            return {ok};
          }
        }
        // Select an actual visible music item, not an arbitrary or synthetic ID.
        const links = [...main.querySelectorAll('a[href]')].filter(a => enabled(a) && target(a) && target(a)!==path);
        if (links.length && !musicPath(path)) return {ok:false,redirect:target(links[0])};
      }
      await sleep(250);
    }
    if (restart) return {ok:false};
    if (!token.cancelled && route()!=="/" && route()!=="/collection/tracks" && !musicPath(route())) return {ok:false,redirect:"/"};
    if (!token.cancelled && route()==="/") return {ok:false,redirect:"/collection/tracks"};
    return {ok:false};
  }
  // A widget starts a closed app: the page, its Play button and its player are ready one after
  // the other, and a press before the last one does nothing. So keep the page and press again.
  async function patientResume(token, restart) {
    const deadline = Date.now()+40000;
    let shownSince = 0, signedOutSince = 0;
    if (restart) await unstick(token);
    while (!token.cancelled && Date.now()<deadline) {
      if (playing()) return {ok:true};
      const current = globalButton();
      if (enabled(current)) { if (await clickPlay(current,token)) return {ok:true}; continue; }
      if (document.querySelector('[data-testid="login-button"]')) {
        signedOutSince = signedOutSince || Date.now();
        if (Date.now()-signedOutSince>4000) return {ok:false,signedOut:true};
      } else signedOutSince = 0;
      const main = document.querySelector('main, [data-testid="main-view-container"], #main-view');
      const links = main ? [...main.querySelectorAll('a[href]')].filter(a => enabled(a) && target(a)) : [];
      const listed = main?.querySelector('[data-testid="action-bar"] [data-testid="play-button"], [data-testid="tracklist-row"] [data-testid="play-track-button"]');
      if (links.length || listed) shownSince = shownSince || Date.now();
      // Nothing was played before: take what the page shows.
      if (!signedOutSince && shownSince && Date.now()-shownSince>8000) {
        if ((musicPath(route()) || route()==="/collection/tracks") && enabled(listed)) {
          if (await clickPlay(listed,token)) return {ok:true};
          continue;
        }
        const next = links.find(a => target(a)!==route());
        if (next) {
          const wanted = target(next);
          next.click();
          for (let i=0;i<20 && !token.cancelled && route()!==wanted;i++) await sleep(200);
          if (!token.cancelled && route()!==wanted) return {ok:false,redirect:wanted};
          await sleep(500);
          continue;
        }
      }
      await sleep(250);
    }
    return {ok:false};
  }
  // Read only two existing playback buttons. No catalog, observer or
  // optimistic state: the native icon follows the actual Spotify setting.
  // Resolve the real Web Player transport buttons, including localized labels
  // and controls whose test id is on a wrapper rather than the button.
  function modeButton(name) {
    const specific=name==="shuffle" ?
      '[data-testid="control-button-shuffle"], [data-testid="shuffle-button"], [data-testid="shuffle-control"]' :
      '[data-testid="control-button-repeat"], [data-testid="repeat-button"], [data-testid="repeat-control"]';
    const fallback=name==="shuffle" ?
      'button[aria-label*="shuffle" i],button[title*="shuffle" i],button[aria-label*="aleat" i],button[title*="aleat" i],button[aria-label*="baralh" i],'+named("button","shuffle") :
      'button[aria-label*="repeat" i],button[title*="repeat" i],button[aria-label*="repet" i],button[title*="repet" i],'+named("button","repeat");
    const playerSelector='[data-testid="now-playing-bar"],[data-testid="player-controls"],.Root__now-playing-bar';
    const player=document.querySelector?.(playerSelector);
    const primary=name==="shuffle"?'[data-testid="control-button-shuffle"]':'[data-testid="control-button-repeat"]';
    const choices=new Set([
      ...(document.querySelectorAll?.(primary)||[]),document.querySelector(primary),
      ...(player?.querySelectorAll?.(specific+","+fallback)||[]),player?.querySelector?.(specific),player?.querySelector?.(fallback)
    ]);
    // Shuffle often has only a translated name: it is the button right before Previous.
    if(name==="shuffle"){
      const row=[...(player?.querySelectorAll?.('[data-testid="general-controls"] button')||[])];
      const back=row.findIndex(b=>b.getAttribute?.("data-testid")==="control-button-skip-back");
      if(back>0)choices.add(row[back-1]);
    }
    let unpainted=null;
    for(let b of choices){
      if(!b)continue;
      if(b.matches && !b.matches('button,[role="button"]'))b=b.querySelector?.('button,[role="button"]')||b.closest?.('button,[role="button"]');
      if(b && !b.closest?.('[data-testid="action-bar"],[data-testid="album-header"],[data-testid="playlist-header"]') && typeof b.click==="function" && !b.disabled && b.getAttribute?.("aria-disabled")!=="true"){
        const title=(b.getAttribute("aria-label")||b.getAttribute("title")||"");
        if(name==="shuffle" && /shuffle play|play shuffled|reproduzir.*aleat/i.test(title))continue;
        if(b.closest?.('[hidden],[aria-hidden="true"]'))continue;
        if(!b.getClientRects||b.getClientRects().length)return b;
        unpainted ||= b;
      }
    }
    return unpainted;
  }
  function mode(name,b=modeButton(name)) {
    if(!b)return -1;
    const label=(b.getAttribute("aria-label")||b.getAttribute("title")||"").toLowerCase();
    const pressed=b.getAttribute("aria-checked")??b.getAttribute("aria-pressed")??b.getAttribute("data-active")??b.getAttribute("data-state");
    if(name==="repeat"){
      if(says("repeatOne",label)||pressed==="mixed")return 2;
      if(says("repeatAll",label))return 1;
      if(says("repeatOff",label))return 0;
      if(b.querySelector?.('[data-testid="repeat-one"], [data-testid="repeat-one-icon"]') ||
         /disable repeat|desativar repeti|turn off repeat/.test(label))return 2;
      if(/enable repeat one|ativar repeti.*uma|repeat one song/.test(label))return 1;
    }
    if(name==="shuffle"){
      if(says("shuffleSmart",label))return 2;
      if(says("shuffleOn",label))return 1;
      if(says("shuffleOff",label))return 0;
      if(/disable smart shuffle|turn off smart shuffle|desativar.*aleat.ria inteligente/.test(label)||pressed==="mixed")return 2;
      if(/enable smart shuffle|turn on smart shuffle|ativar.*aleat.ria inteligente/.test(label))return 1;
    }
    if(["true","on","checked","active","pressed"].includes(pressed))return 1;
    if(["false","off","unchecked","inactive","unpressed"].includes(pressed))return 0;
    if(/^(enable|ativar|turn on|ligar|activate)/.test(label))return 0;
    if(/^(disable|desativar|turn off|desligar|deactivate)/.test(label))return 1;
    return -1;
  }
  const modes=()=>({shuffle:mode("shuffle"),repeat:mode("repeat")});
  async function toggleMode(name,token){
    // Spotify can replace its transport when the phone view is handed to
    // Android Auto. Wait for the real, enabled control before spending the tap.
    const mountedBy=Date.now()+4200;
    let button=modeButton(name);
    while(!button&&!token.cancelled&&Date.now()<mountedBy){
      await sleep(150);
      button=modeButton(name);
    }
    if(!button||token.cancelled)return {ok:false};
    const before=mode(name,button);
    const signature=b=>[b?.getAttribute("aria-label"),b?.getAttribute("title"),b?.getAttribute("aria-pressed"),b?.getAttribute("aria-checked"),b?.getAttribute("data-active"),b?.getAttribute("data-state")].join("|");
    const prior=signature(button);
    button.click();
    const until=Date.now()+2400;
    while(!token.cancelled && Date.now()<until){
      const after=mode(name);
      if(after>=0 && after!==before)return {ok:true};
      if(signature(modeButton(name))!==prior && after>=0)return {ok:true};
      await sleep(65);
    }
    return {ok:false};
  }
  // Only the player's own switch at the bottom counts. The one at the top of a list does not work
  // without Premium, so it is never pressed. The switch can show the old state for a moment: a
  // state only counts once it stays the same, and the switch is pressed only when it is really wrong.
  async function confirmShuffle(wanted,token,started){
    // Without a song the player has no switch yet; with one it can just come late.
    const patience=started?24:mediaSignature()?30:8;
    let steady=0,wrong=0,seen=-1,unknown=0,spent=0,known=false,corrected=false;
    for(let n=0;n<120&&!token.cancelled&&spent<6;n++){
      const button=modeButton("shuffle"),is=mode("shuffle",button);
      if(is<0){
        steady=wrong=0;
        if(++unknown>=patience)break;
        await sleep(150);continue;
      }
      known=true;
      if(is===wanted){
        wrong=0;seen=is;
        if(++steady>=(started?14:corrected?6:3))return {ok:true,known,corrected};
        await sleep(150);continue;
      }
      steady=0;
      if(is!==seen){seen=is;wrong=0;}
      if(++wrong<(started?6:corrected?12:4)){await sleep(150);continue;}
      wrong=0;corrected=true;
      button.click();
      let changed=false;
      for(let i=0;i<14&&!changed&&!token.cancelled;i++){
        await sleep(150);
        const now=mode("shuffle");
        changed=now>=0&&now!==is;
      }
      spent+=changed?1:2;
    }
    return {ok:false,known,corrected};
  }
  function mediaSignature(){
    const metadata=navigator.mediaSession?.metadata;
    if(metadata?.title)return [metadata.title,metadata.artist,metadata.album].join("|");
    const widget=document.querySelector?.('[data-testid="now-playing-widget"],[data-testid="now-playing-bar"]');
    const track=widget?.querySelector?.('a[href*="/track/"],[data-testid="now-playing-track-link"]');
    return track?.getAttribute?.("href")||track?.textContent||"";
  }
  async function confirmList(first,token){
    const until=Date.now()+6500;
    const normalize=s=>String(s||"").trim().toLowerCase();
    while(!token.cancelled&&Date.now()<until){
      if(playing()){
        const metadata=navigator.mediaSession?.metadata;
        const widget=document.querySelector?.('[data-testid="now-playing-widget"],[data-testid="now-playing-bar"]');
        const link=widget?.querySelector?.('a[href*="/track/"],[data-testid="now-playing-track-link"]');
        // A current track is sufficient only if it is the requested first
        // song, not simply any song from the same playlist.
        if(first.firstPath&&link&&target(link)===first.firstPath)return true;
        if(first.firstTitle&&normalize(metadata?.title)===normalize(first.firstTitle))return true;
        if(!first.firstTitle&&!first.firstPath)return true;
      }
      await sleep(250);
    }
    return false;
  }
  async function confirmShuffledList(target,before,token){
    const until=Date.now()+6500;
    while(!token.cancelled && Date.now()<until){
      if(playing()){
        const state=await globalThis.onlyfyCatalog({action:"listState",target},token);
        const current=mediaSignature();
        if(state.ok&&(state.active||(current&&current!==before)))return true;
      }
      await sleep(250);
    }
    return false;
  }
  async function playList(data,token){
    const prepared=await globalThis.onlyfyCatalog({...data,action:"prepareList"},token);
    if(!prepared.ok||token.cancelled)return prepared;
    const shuffled=data.shuffle===true,wanted=shuffled?1:0;
    await confirmShuffle(wanted,token,false);
    if(token.cancelled)return {ok:false};
    const before=shuffled?mediaSignature():"";
    const result=await globalThis.onlyfyCatalog({...data,action:"playList",target:prepared.listPath,firstPath:prepared.firstPath},token);
    if(!result.ok||token.cancelled)return result;
    const confirmed=result.started ? true : result.listButton
      ? await confirmShuffledList(prepared.listPath,before,token)
      : await confirmList({...prepared,...result},token);
    if(!confirmed)return {ok:false,requested:true,reason:"playback_not_confirmed"};
    const state=await confirmShuffle(wanted,token,true);
    // It began in the order of the list and was shuffled after that: not with the first song then.
    if(shuffled&&state.ok&&state.corrected&&prepared.firstTitle&&navigator.mediaSession?.metadata?.title===prepared.firstTitle){
      const next=document.querySelector('[data-testid="control-button-skip-forward"]');
      if(enabled(next)&&!token.cancelled)next.click();
    }
    return {...result,modeApplied:state.ok||!state.known&&!shuffled};
  }
  // Right after the page loads, its player can ignore the first press.
  async function playSong(data,token){
    let result=await globalThis.onlyfyCatalog(data,token);
    for(let n=0;n<2&&result.ok&&!token.started&&!token.cancelled;n++){
      if(await waitPlaying(token,6000))break;
      result=await globalThis.onlyfyCatalog(data,token);
    }
    return result;
  }
  function decodeMessage(raw) {
    try {
      if(typeof raw==="string")raw=JSON.parse(raw);
      if(typeof raw?.payload==="string")raw=JSON.parse(raw.payload);
      return raw && typeof raw==="object" ? raw : null;
    } catch (_) { return null; }
  }
  async function command(data) {
    data=decodeMessage(data);
    if (!data || !Number.isInteger(data.id)) return;
    if (data.action==="cancel") {
      if (active?.id===data.id) {
        active.cancelled=true;
        if (active.clicked && !active.preservePlayback && playing()) {
          const b=globalButton(); if (enabled(b) && pauseLabel(b)) b.click();
          else document.querySelectorAll("audio").forEach(a=>a.pause());
        }
      }
      return;
    }
    if (!["resume","shuffle","repeat","browse","searchBrowse","browsePage","play","playList","search"].includes(data.action) || active) return;
    if (lastResult?.id===data.id) { send(lastResult); return; }
    if (lastResult && data.id<lastResult.id) return;
    const token=active={id:data.id,cancelled:false,clicked:false,preservePlayback:playing(),stillPlaying:playing};
    let result={ok:false};
    try { result=await (data.action==="resume" ? (data.patient===true?patientResume(token,data.restart===true):resume(token,data.restart===true)):["shuffle","repeat"].includes(data.action)?toggleMode(data.action,token):data.action==="playList"?playList(data,token):data.action==="play"?playSong(data,token):globalThis.onlyfyCatalog(data,token)); } catch (_) {}
    if (token.cancelled) {
      if (token.clicked && !token.preservePlayback && playing()) {
        const b=globalButton(); if (enabled(b) && pauseLabel(b)) b.click();
        else document.querySelectorAll("audio").forEach(a=>a.pause());
      }
      active=null;
    } else {
      active=null;
      lastResult={id:token.id,...result,documentId,modes:modes()};
      send(lastResult);
    }
  }
  let started=false;
  let nextConnect=0;
  function connectPort(){
    if(port || Date.now()<nextConnect)return;
    nextConnect=Date.now()+4000;
    try {
      port=browser.runtime.connectNative("onlyfy_car");
      port.onMessage.addListener(command);
      port.onDisconnect.addListener(()=>{port=null;});
      port.postMessage({ready:true,documentId,route:route(),modes:modes()});
    } catch (_) { port=null; }
  }
  function startBridge(){
    if(started)return;started=true;
    poll();
  }
  // GeckoView versions without a content native port use the background relay.
  let phoneLayoutRevision=0;
  // Home was opened, on the phone or in the car: its lists are kept for "For you" in Android Auto.
  let home={open:false,next:0,looks:0,sent:0};
  function offerForYou() {
    const now=Date.now(),open=route()==="/";
    if(open!==home.open)home={open,next:now+2500,looks:0,sent:0};
    if(!open||active||now<home.next||home.looks>=6||home.sent>=10||typeof globalThis.onlyfyForYou!=="function")return;
    home.next=now+3000;
    const lists=globalThis.onlyfyForYou();
    // The car is reading a page right now.
    if(!lists)return;
    home.looks++;
    // Covers come in later. Every look that found more counts.
    const count=Math.min(10,lists.home.length)+(lists.home.length<10?Math.min(10,lists.library.length):0);
    if(count<=home.sent||count<6&&home.looks<4)return;
    home.sent=count;
    rpc({type:"forYou",...lists}).catch(()=>{});
  }
  async function poll() {
    connectPort();
    try { offerForYou(); } catch (_) {}
    let delay=port?1000:350;
    try {
      {
        const message=decodeMessage(await rpc({type:"poll",documentId,phoneLayoutRevision,route:route(),busy:!!active,busyId:active?.id,modes:modes()}));
        if(message?.phoneLayoutRevision>phoneLayoutRevision&&typeof globalThis.onlyfyRestorePhoneLayout==="function"){
          globalThis.onlyfyRestorePhoneLayout(message.mobileLayout===true);
          phoneLayoutRevision=message.phoneLayoutRevision;
        }
        if(message?.pollDelay)delay=message.pollDelay;
        else if(message) command(message);
      }
    } catch (_) {}
    setTimeout(poll,delay);
  }
  // Start the transport during parsing. Catalog operations wait for the
  // requested surface themselves, and a stalled document can still reply.
  startBridge();
})();


