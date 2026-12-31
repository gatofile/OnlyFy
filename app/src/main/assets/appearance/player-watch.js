// Connects no-ads.js, which runs in Spotify's page, with the app.
(() => {
  if (window !== window.top) return;
  // Through car-background.js: a message straight from the page does not always reach the app.
  const send = data => browser.runtime.sendMessage({onlyfyPlayer:data});
  let again;
  document.addEventListener("onlyfy-player", event => {
    let data;
    try { data = JSON.parse(event.detail); } catch (_) { return; }
    if (!["state","ad","stuck"].includes(data?.type)) return;
    const sent = send(data).catch(()=>{});
    if (data.type !== "state") return;
    // While the browser starts, a message can get lost. The song that plays now is told again then.
    clearTimeout(again);
    const retry = again = setTimeout(()=>send(data).catch(()=>{}), 3000);
    sent.then(()=>clearTimeout(retry));
  });
  // The ad blocker's switch is for these ads too. The page loads again when it changes.
  send({type:"start"}).then(reply => { if (reply?.ads === true) document.dispatchEvent(new CustomEvent("onlyfy-ads-off")); }).catch(()=>{});
})();
