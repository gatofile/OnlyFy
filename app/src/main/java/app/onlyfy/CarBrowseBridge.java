package app.onlyfy;

import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import org.mozilla.geckoview.WebExtension;
import org.mozilla.geckoview.GeckoResult;
import org.json.JSONObject;
import java.util.function.Consumer;

/** A single explicit Play command. No catalog requests, scans or caches. */
final class CarBrowseBridge implements WebExtension.MessageDelegate, WebExtension.PortDelegate {
    private final FyApp app;
    private final Handler ui=new Handler(Looper.getMainLooper());
    private WebExtension.Port port;
    private boolean ready;
    private int sequence, cancelled;
    private Pending pending;
    private static final class Pending {
        final JSONObject message;
        final Consumer<JSONObject> callback;
        long sentAt;
        int redirects;
        String expectedRoute="";
        Pending(JSONObject message,Consumer<JSONObject> callback){this.message=message;this.callback=callback;}
    }
    CarBrowseBridge(FyApp app){this.app=app;}

    void resume(Consumer<JSONObject> callback) {
        if(app.closing || pending!=null){callback.accept(null);return;}
        try {
            JSONObject message=new JSONObject().put("id",++sequence).put("action","resume");
            Pending request=new Pending(message,callback);pending=request;
            ui.postDelayed(()->{if(pending==request){cancel();callback.accept(null);}},45_000L);
            app.ensureCarDisplay();flush();
        } catch(Exception error){pending=null;callback.accept(null);}
    }
    private JSONObject cancellation() {
        try{return new JSONObject().put("action","cancel").put("id",cancelled);}
        catch(Exception impossible){return null;}
    }
    void cancel() {
        if(pending==null)return;
        cancelled=pending.message.optInt("id");pending=null;
        if(port!=null)try{port.postMessage(cancellation());}catch(RuntimeException ignored){}
    }
    private boolean trusted(WebExtension.MessageSender sender) {
        Uri uri=Uri.parse(sender.url==null?"":sender.url);
        return sender.session==app.session && sender.isTopLevel() &&
            (("https".equals(uri.getScheme())&&"open.spotify.com".equals(uri.getHost()))||app.isCarFixture(uri));
    }
    private static boolean allowedRoute(String route) {
        return "/".equals(route)||"/collection/tracks".equals(route)||
            route.matches("/(?:track|album|playlist)/[A-Za-z0-9]{1,64}");
    }
    private String route(WebExtension.Port from) {
        String path=Uri.parse(from.sender.url==null?"":from.sender.url).getPath();
        return path==null?"":path.replaceFirst("^/intl-[a-zA-Z-]+(?=/)","");
    }
    @Override public void onConnect(WebExtension.Port incoming) {
        if(!trusted(incoming.sender)){incoming.disconnect();return;}
        port=incoming;ready=false;incoming.setDelegate(this);
        if(pending!=null)pending.sentAt=0;
    }
    private void flush() {
        if(!ready||port==null||pending==null||pending.sentAt!=0)return;
        if(!pending.expectedRoute.isEmpty()&&!pending.expectedRoute.equals(route(port)))return;
        try{pending.sentAt=SystemClock.elapsedRealtime();port.postMessage(pending.message);}
        catch(RuntimeException ignored){pending.sentAt=0;}
    }
    @Override public void onPortMessage(Object msg,WebExtension.Port from) {
        if(from!=port||!(msg instanceof JSONObject))return;
        JSONObject data=(JSONObject)msg;
        if(data.optBoolean("ready")){ready=true;flush();return;}
        response(data);
    }
    private void response(JSONObject data) {
        Pending request=pending;
        if(request==null||data.optInt("id",-1)!=request.message.optInt("id"))return;
        String redirect=data.optString("redirect");
        if(!redirect.isEmpty() && allowedRoute(redirect)&&request.redirects++<3){
            request.expectedRoute=redirect;request.sentAt=0;ready=false;
            try{request.message.put("id",++sequence);}catch(Exception impossible){}
            app.openSpotifyLink("https://open.spotify.com"+redirect);return;
        }
        pending=null;request.callback.accept(data);
    }
    @Override public GeckoResult<Object> onMessage(String nativeApp,Object message,WebExtension.MessageSender sender) {
        if(!(message instanceof JSONObject))return GeckoResult.fromValue(null);
        JSONObject data=(JSONObject)message;
        boolean background="onlyfy_car_bg".equals(nativeApp)&&sender.session==null;
        if(background){
            Uri uri=Uri.parse(data.optString("source"));
            if(!("https".equals(uri.getScheme())&&"open.spotify.com".equals(uri.getHost()))&&!app.isCarFixture(uri))
                return GeckoResult.fromValue(null);
        } else if(!trusted(sender))return GeckoResult.fromValue(null);
        if("result".equals(data.optString("type"))){response(data);return GeckoResult.fromValue(null);}
        if(!"poll".equals(data.optString("type")))return GeckoResult.fromValue(null);
        if(cancelled!=0 && data.optInt("busyId",-1)==cancelled)return GeckoResult.fromValue(cancellation());
        Pending request=pending;
        if(request==null)return GeckoResult.fromValue(null);
        if(!request.expectedRoute.isEmpty()&&!request.expectedRoute.equals(data.optString("route")))return GeckoResult.fromValue(null);
        long now=SystemClock.elapsedRealtime();
        if(request.sentAt==0||(!data.optBoolean("busy")&&now-request.sentAt>4500)){
            request.sentAt=now;return GeckoResult.fromValue(request.message);
        }
        return GeckoResult.fromValue(null);
    }
    @Override public void onDisconnect(WebExtension.Port from) {
        if(from!=port)return;
        port=null;ready=false;
        if(pending!=null)pending.sentAt=0;
    }
}
