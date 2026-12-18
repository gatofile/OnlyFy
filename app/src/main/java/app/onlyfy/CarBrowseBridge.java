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
    private int shuffle=-1, repeat=-1;
    private boolean shuffleAvailable,repeatAvailable;
    boolean shuffleAvailable(){return shuffleAvailable;}
    boolean repeatAvailable(){return repeatAvailable;}
    int shuffleMode(){return shuffle;}
    int repeatMode(){return repeat;}
    private void updateModes(JSONObject data){
        JSONObject modes=data.optJSONObject("modes");
        if(modes==null)return;
        int nextShuffle=modes.optInt("shuffle",-1), nextRepeat=modes.optInt("repeat",-1);
        if(nextShuffle<0||nextShuffle>1)nextShuffle=-1;
        if(nextRepeat<0||nextRepeat>2)nextRepeat=-1;
        boolean nextShuffleAvailable=modes.optBoolean("shuffleAvailable",nextShuffle>=0);
        boolean nextRepeatAvailable=modes.optBoolean("repeatAvailable",nextRepeat>=0);
        if(nextShuffle!=shuffle||nextRepeat!=repeat||nextShuffleAvailable!=shuffleAvailable||nextRepeatAvailable!=repeatAvailable){
            shuffle=nextShuffle;repeat=nextRepeat;shuffleAvailable=nextShuffleAvailable;repeatAvailable=nextRepeatAvailable;
            if(CarMediaService.connected())PlaybackService.refresh();
        }
    }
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
    // A real native playback event confirms a resume even if the web
    // acknowledgement is still in flight. Late responses are ignored by ID.
    void confirmPlaying() {
        Pending request=pending;
        if(request==null || !"resume".equals(request.message.optString("action")))return;
        pending=null;
        try{request.callback.accept(new JSONObject().put("ok",true));}
        catch(org.json.JSONException impossible){request.callback.accept(null);}
        drainModes();
    }
    private static final class ModeRequest {
        final String mode; final Consumer<JSONObject> callback;
        ModeRequest(String mode,Consumer<JSONObject> callback){this.mode=mode;this.callback=callback;}
    }
    private final java.util.ArrayDeque<ModeRequest> modeQueue=new java.util.ArrayDeque<>();
    void toggleMode(String mode,Consumer<JSONObject> callback) {
        if(app.closing || !("shuffle".equals(mode)||"repeat".equals(mode)) || modeQueue.size()>=4){
            callback.accept(null);return;
        }
        modeQueue.addLast(new ModeRequest(mode,callback));
        drainModes();
    }
    private void drainModes() {
        if(app.closing || pending!=null || modeQueue.isEmpty())return;
        ModeRequest next=modeQueue.removeFirst();
        try {
            JSONObject message=new JSONObject().put("id",++sequence).put("action",next.mode);
            Pending request=new Pending(message,next.callback);pending=request;
            ui.postDelayed(()->{
                if(pending==request){
                    cancelPending();
                    android.util.Log.w("OnlyFyCar","Playback mode timed out: "+next.mode);
                    next.callback.accept(null); drainModes();
                }
            },12_000L);
            flush();
        } catch(Exception error){pending=null;next.callback.accept(null);drainModes();}
    }
    private JSONObject cancellation() {
        try{return new JSONObject().put("action","cancel").put("id",cancelled);}
        catch(Exception impossible){return null;}
    }
    void cancel() {
        modeQueue.clear();
        cancelPending();
    }
    private void cancelPending(){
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
        if(data.optBoolean("ready")){updateModes(data);ready=true;flush();return;}
        response(data);
    }
    private void response(JSONObject data) {
        Pending request=pending;
        if(request==null||data.optInt("id",-1)!=request.message.optInt("id"))return;
        String redirect=data.optString("redirect");
        if("resume".equals(request.message.optString("action")) && !redirect.isEmpty() && allowedRoute(redirect)&&request.redirects++<3){
            request.expectedRoute=redirect;request.sentAt=0;ready=false;
            try{request.message.put("id",++sequence);}catch(Exception impossible){}
            app.openSpotifyLink("https://open.spotify.com"+redirect);return;
        }
        pending=null;updateModes(data);request.callback.accept(data);drainModes();
        if(!"resume".equals(request.message.optString("action")))
            android.util.Log.i("OnlyFyCar","Playback mode result "+request.message.optString("action")+" ok="+data.optBoolean("ok")+" shuffle="+shuffle+" repeat="+repeat);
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
        // Keep a pending toggle atomic. The actual result updates the icon;
        // unsolicited poll snapshots cannot publish a halfway-complete toggle.
        if(pending==null || "resume".equals(pending.message.optString("action")))updateModes(data);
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
