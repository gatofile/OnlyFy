// Connects no-ads.js, which runs in Spotify's page, with the app.
(() => {
  if (window !== window.top) return;
  const send = async data => {
    try { return await browser.runtime.sendNativeMessage("onlyfy_phone", {player:data}); }
    catch (_) { return browser.runtime.sendMessage({onlyfyPlayer:data}); }
  };
  document.addEventListener("onlyfy-player", event => {
    let data;
    try { data = JSON.parse(event.detail); } catch (_) { return; }
    if (["state","ad","stuck"].includes(data?.type)) send(data).catch(()=>{});
  });
  // The ad blocker's switch is for these ads too. The page loads again when it changes.
  send({type:"start"}).then(reply => { if (reply?.ads === true) document.dispatchEvent(new CustomEvent("onlyfy-ads-off")); }).catch(()=>{});
})();
