// Only runs playback selection on explicit Android Auto Play commands.
(() => {
  if (window !== window.top) return;
  const route = () => location.pathname.replace(/^\/intl-[a-zA-Z-]+(?=\/)/, "");
  const musicPath = p => /^\/(?:track|album|playlist)\/[a-zA-Z0-9]{1,64}$/.test(p);
  const target = a => {
    try {
      const u = new URL(a.getAttribute("href"), location.origin);
      const p = u.pathname.replace(/^\/intl-[a-zA-Z-]+(?=\/)/, "");
      return u.origin === location.origin && musicPath(p) ? p : "";
    } catch (_) { return ""; }
  };
  const enabled = b => b && !b.disabled && b.getAttribute("aria-disabled") !== "true" && b.getClientRects().length;
  const pauseLabel = b => /^(pause|pausar|pausa|mettre en pause|anhalten|pausieren)\b/i.test(b?.getAttribute("aria-label") || "");
  const globalButton = () => document.querySelector('[data-testid="control-button-playpause"], [data-testid="play-pause-button"]');
  const playing = () => {
    try { if (navigator.mediaSession?.playbackState === "playing") return true; } catch (_) {}
    return pauseLabel(globalButton()) || [...document.querySelectorAll("audio")].some(a => !a.paused && !a.ended);
  };
  const sleep = ms => new Promise(resolve => setTimeout(resolve, ms));
  let port, active, lastResult;
  const rpc = async data => {
    try { if (typeof browser.runtime.sendMessage === "function") return await browser.runtime.sendMessage({onlyfyCar:true,data}); } catch (_) {}
    return browser.runtime.sendNativeMessage("onlyfy_car",data);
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
  async function resume(token) {
    const deadline = Date.now()+10000;
    let triedGlobal = false;
    while (!token.cancelled && Date.now()<deadline) {
      if (playing()) return {ok:true};
      const current = globalButton();
      if (!triedGlobal && enabled(current)) {
        triedGlobal = true;
        if (await clickPlay(current,token)) return {ok:true};
        if (token.cancelled) break;
      }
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
    if (!token.cancelled && route()!=="/" && route()!=="/collection/tracks" && !musicPath(route())) return {ok:false,redirect:"/"};
    if (!token.cancelled && route()==="/") return {ok:false,redirect:"/collection/tracks"};
    return {ok:false};
  }
  // Read only two existing playback buttons. No catalog, observer or
  // optimistic state: the native icon follows the actual Spotify setting.
  function modeButton(name) {
    const selector=name==="shuffle" ?
      '[data-testid="control-button-shuffle"], [data-testid="shuffle-button"]' :
      '[data-testid="control-button-repeat"], [data-testid="repeat-button"]';
    const b=document.querySelector(selector);
    return b && !b.disabled && b.getAttribute("aria-disabled")!=="true" ? b : null;
  }
  function mode(name) {
    const b=modeButton(name);
    if(!b)return -1;
    const label=(b.getAttribute("aria-label")||b.getAttribute("title")||"").toLowerCase();
    const pressed=b.getAttribute("aria-checked")??b.getAttribute("aria-pressed")??b.getAttribute("data-active");
    if(name==="repeat"){
      if(b.querySelector?.('[data-testid="repeat-one"], [data-testid="repeat-one-icon"]') ||
         /disable repeat|desativar repeti|turn off repeat/.test(label))return 2;
      if(/enable repeat one|ativar repeti.*uma|repeat one song/.test(label))return 1;
    }
    if(name==="shuffle" && /enable smart shuffle|disable smart shuffle|ativar.*aleat.ria inteligente|desativar.*aleat.ria inteligente/.test(label))return 1;
    if(pressed==="true")return 1;
    if(pressed==="false")return 0;
    if(/^(enable|ativar|turn on)/.test(label))return 0;
    if(/^(disable|desativar|turn off)/.test(label))return 1;
    return -1;
  }
  const modes=()=>({shuffle:mode("shuffle"),repeat:mode("repeat")});
  async function toggleMode(name,token){
    const button=modeButton(name), before=mode(name);
    if(!button || token.cancelled)return {ok:false};
    button.click();
    const until=Date.now()+2000;
    while(!token.cancelled && Date.now()<until){
      const after=mode(name);
      if(after>=0 && after!==before)return {ok:true};
      await sleep(100);
    }
    return {ok:false};
  }
  async function playList(data,token){
    const prepared=await globalThis.onlyfyCatalog({...data,action:"prepareList"},token);
    if(!prepared.ok||token.cancelled)return prepared;
    const wanted=data.action==="playListShuffle"?1:0;
    for(let i=0;i<3 && mode("shuffle")!==wanted && !token.cancelled;i++){
      if(!modeButton("shuffle"))return {ok:false};
      await toggleMode("shuffle",token);
    }
    if(token.cancelled||mode("shuffle")!==wanted)return {ok:false};
    return globalThis.onlyfyCatalog({...data,action:"playList",target:prepared.listPath},token);
  }
  async function command(data) {
    if (!data || !Number.isInteger(data.id)) return;
    if (data.action==="cancel") {
      if (active?.id===data.id) {
        active.cancelled=true;
        if (active.clicked && playing()) {
          const b=globalButton(); if (enabled(b) && pauseLabel(b)) b.click();
          else document.querySelectorAll("audio").forEach(a=>a.pause());
        }
      }
      return;
    }
    if (!["resume","shuffle","repeat","browse","searchBrowse","queueSnapshot","play","playList","playListShuffle","search"].includes(data.action) || active) return;
    if (lastResult?.id===data.id) { send(lastResult); return; }
    if (lastResult && data.id<lastResult.id) return;
    const token=active={id:data.id,cancelled:false,clicked:false};
    let result={ok:false};
    try { result=await (data.action==="resume" ? resume(token):["shuffle","repeat"].includes(data.action)?toggleMode(data.action,token):["playList","playListShuffle"].includes(data.action)?playList(data,token):globalThis.onlyfyCatalog(data,token)); } catch (_) {}
    if (token.cancelled) {
      if (token.clicked && playing()) {
        const b=globalButton(); if (enabled(b) && pauseLabel(b)) b.click();
        else document.querySelectorAll("audio").forEach(a=>a.pause());
      }
    } else { lastResult={id:token.id,...result,modes:modes()}; send(lastResult); }
    active=null;
  }
  try {
    port=browser.runtime.connectNative("onlyfy_car");
    port.onMessage.addListener(command);
    port.onDisconnect.addListener(()=>{port=null;});
    port.postMessage({ready:true,modes:modes()});
  } catch (_) { port=null; }
  // GeckoView versions without a content native port use the background relay.
  async function poll() {
    try {
      {
        const message=await rpc({type:"poll",route:route(),busy:!!active,busyId:active?.id,modes:modes()});
        if(message) command(message);
      }
    } catch (_) {}
    setTimeout(poll,port?3000:1000);
  }
  poll();
})();
