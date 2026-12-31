// Some GeckoView content processes do not expose native messaging reliably.
// Forward only messages from a top-level allowed web page in this extension.
browser.runtime.onMessage.addListener((message,sender)=>{
  if((message?.onlyfyCar!==true && message?.onlyfyPhoneReady!==true && message?.onlyfyPhonePlaybackStalled!==true && !message?.onlyfyPhoneFailed && !message?.onlyfyPlayer) || sender.frameId!==0 || !sender.url) return undefined;
  let url;
  try {url=new URL(sender.url);}catch(_){return undefined;}
  // Local fixture is authorized independently by the debuggable native app.
  if(url.origin!=="https://open.spotify.com" && !(url.protocol==="http:"&&url.hostname==="127.0.0.1"))return undefined;
  if(message.onlyfyPlayer)
    return browser.runtime.sendNativeMessage("onlyfy_phone_bg",{source:url.origin,player:message.onlyfyPlayer});
  if(message.onlyfyPhoneFailed)
    return browser.runtime.sendNativeMessage("onlyfy_phone_bg",{source:url.origin,pageFailed:String(message.onlyfyPhoneFailed)});
  if(message.onlyfyPhoneReady===true||message.onlyfyPhonePlaybackStalled===true)
    return browser.runtime.sendNativeMessage("onlyfy_phone_bg",{source:url.origin,playbackStalled:message.onlyfyPhonePlaybackStalled===true});
  const data=message.data;
  if(!data || !["poll","result","forYou"].includes(data.type))return undefined;
  return browser.runtime.sendNativeMessage("onlyfy_car_bg",{...data,source:url.origin});
});
