package app.onlyfy;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.media.MediaDescription;
import android.media.browse.MediaBrowser;
import android.media.session.MediaSessionManager;
import android.os.Build;
import android.os.Bundle;
import android.os.IBinder;
import android.os.Process;
import androidx.media.MediaBrowserServiceCompat;
import android.support.v4.media.MediaBrowserCompat;
import android.support.v4.media.MediaDescriptionCompat;
import android.support.v4.media.session.MediaSessionCompat;
import androidx.media.utils.MediaConstants;

import java.util.Collections;
import java.util.List;
import org.json.JSONObject;

/** Android Auto's native discovery/browse endpoint. Never launches a phone Activity. */
public class CarMediaService extends MediaBrowserServiceCompat {
    public static final class YeatiFy extends CarMediaService {}
    static final String ROOT = "onlyfy:root";
    static final String CURRENT = "onlyfy:current";
    private static CarMediaService instance;
    private FyApp app;
    private boolean bound;
    private static final String RETRY="onlyfy:retry:";
    private static final long RESPONSE_BUDGET_MS=7_000L;
    private final android.os.Handler handler=new android.os.Handler(android.os.Looper.getMainLooper());
    private final java.util.Map<String,java.util.List<BrowseReply>> waitingReplies=new java.util.HashMap<>();
    private final class BrowseReply {
        final String parent,target;
        final Result<List<MediaBrowserCompat.MediaItem>> result;
        boolean sent;
        final Runnable timeout=()->finishReply(this);
        BrowseReply(String parent,String target,Result<List<MediaBrowserCompat.MediaItem>> result){
            this.parent=parent;this.target=target;this.result=result;
        }
    }
    private final java.util.Set<String> loading=new java.util.HashSet<>();
    private final java.util.Set<String> requested=new java.util.HashSet<>();
    private final java.util.Map<String,Long> fetched=new java.util.HashMap<>();
    private final java.util.Set<String> failed=new java.util.HashSet<>();
    private final java.util.Set<String> coldRetried=new java.util.HashSet<>();
    private final java.util.Map<String,java.util.List<MediaBrowser.MediaItem>> rows=new java.util.HashMap<>();
    private final ServiceConnection connection = new ServiceConnection() {
        @Override public void onServiceConnected(ComponentName name, IBinder binder) {
            if (getSessionToken() == null && binder instanceof PlaybackService.LocalBinder) {
                setSessionToken(MediaSessionCompat.Token.fromToken(((PlaybackService.LocalBinder) binder).token()));
                PlaybackService.refresh();
            }
        }
        @Override public void onServiceDisconnected(ComponentName name) {}
    };

    @Override public void onCreate() {
        super.onCreate();
        app = (FyApp)getApplication();
        instance = this;
        // A bound-only playback service exposes a session without initiating
        // network activity, playback, audio focus, or a foreground notification.
        bound = bindService(new Intent(this, PlaybackService.class), connection, Context.BIND_AUTO_CREATE);
    }

    @Override public BrowserRoot onGetRoot(String clientPackageName, int clientUid, Bundle rootHints) {
        if(!trustedCaller(this,clientPackageName,clientUid))return null;
        // Prewarm on Android Auto connection, even if the phone UI is closed.
        // Do not start playback or acquire audio focus; only load the browser.
        if("com.google.android.projection.gearhead".equals(clientPackageName))handler.post(()->{if(instance==this&&!app.closing)try{app.ensureCarDisplay();}catch(RuntimeException error){android.util.Log.w("OnlyFyCar","Browser prewarm",error);}});
        Bundle hints=new Bundle();
        hints.putBoolean("android.media.browse.CONTENT_STYLE_SUPPORTED",true);
        hints.putBoolean(MediaConstants.BROWSER_SERVICE_EXTRAS_KEY_SEARCH_SUPPORTED,true);
        hints.putInt(MediaConstants.DESCRIPTION_EXTRAS_KEY_CONTENT_STYLE_BROWSABLE,MediaConstants.DESCRIPTION_EXTRAS_VALUE_CONTENT_STYLE_GRID_ITEM);
        hints.putInt(MediaConstants.DESCRIPTION_EXTRAS_KEY_CONTENT_STYLE_PLAYABLE,MediaConstants.DESCRIPTION_EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM);
        return new BrowserRoot(ROOT,hints);
    }

    static boolean trustedCaller(Context context,String name, int uid) {
        if (name == null) return false;
        PackageManager pm = context.getPackageManager();
        try {
            ApplicationInfo info = pm.getApplicationInfo(name, 0);
            if (info.uid != uid) return false;
            if (uid == Process.myUid() || uid == Process.SYSTEM_UID) return true;
            if ((info.flags & (ApplicationInfo.FLAG_SYSTEM | ApplicationInfo.FLAG_UPDATED_SYSTEM_APP)) != 0) return true;
            if (Build.VERSION.SDK_INT >= 28) {
                MediaSessionManager manager = context.getSystemService(MediaSessionManager.class);
                if (manager != null && manager.isTrustedForMediaControl(
                        new MediaSessionManager.RemoteUserInfo(name, -1, uid))) return true;
            }
            // On older phones Android Auto can be a regular Google-signed app.
            return ("com.google.android.projection.gearhead".equals(name) ||
                    "com.google.android.googlequicksearchbox".equals(name))
                    && pm.checkSignatures(name, "com.google.android.gms") == PackageManager.SIGNATURE_MATCH;
        } catch (PackageManager.NameNotFoundException | SecurityException error) {
            return false;
        }
    }

    @Override public void onLoadChildren(String parentId, Result<List<MediaBrowserCompat.MediaItem>> result) {
        if (ROOT.equals(parentId)) {
            // The host provides its own Now Playing screen and search affordance.
            // Keep the browse tabs stable (playable root items are dropped by Auto).
            List<MediaBrowser.MediaItem> items = new java.util.ArrayList<>();
            items.add(tab("home", "Home", R.drawable.ic_car_home));
            items.add(tab("library", "Library", R.drawable.ic_car_library));
            items.add(tab("search", "Search", R.drawable.ic_car_search));
            items.add(CarBrowseBridge.item(CarBrowseBridge.SECTION+"queue","Queue","",false));
            if(!PlaybackService.hasTrack())items.add(new MediaBrowser.MediaItem(new MediaDescription.Builder().setMediaId(CURRENT).setTitle("Play music").build(),MediaBrowser.MediaItem.FLAG_PLAYABLE));
            result.sendResult(compat(items)); return;
        }
        String actual=parentId.startsWith(RETRY)?parentId.substring(RETRY.length()):parentId;
        String target = actual.startsWith(CarBrowseBridge.SECTION) ? actual.substring(CarBrowseBridge.SECTION.length()) :
            actual.startsWith(CarBrowseBridge.PREFIX) ? actual.substring(CarBrowseBridge.PREFIX.length()) : "";
        if (!CarBrowseBridge.isSection(target) && !CarBrowseBridge.path(target)) {
            result.sendResult(null); return;
        }
        requested.add(actual);
        boolean retry=parentId.startsWith(RETRY);
        boolean newRetry=retry && requested.add(parentId);
        long age=android.os.SystemClock.elapsedRealtime()-fetched.getOrDefault(actual,-60_000L);
        if(!rows.containsKey(actual)) {
            JSONObject cached=app.carBrowse.cached(target);
            if(cached!=null)rows.put(actual,CarBrowseBridge.items(cached));
        }
        // Return a cached list immediately, but allow a cold subscription to
        // receive the actual result directly rather than relying on host refresh.
        boolean refresh=newRetry || !fetched.containsKey(actual) ||
            age>("queue".equals(target)?5_000L:30_000L);
        if(rows.containsKey(actual) && !newRetry) {
            result.sendResult(compat(displayRows(actual,target)));
            if(refresh)fetch(actual,target);
            return;
        }
        if(!refresh && !loading.contains(actual)) {
            result.sendResult(compat(displayRows(actual,target)));
            return;
        }
        result.detach();
        BrowseReply reply=new BrowseReply(actual,target,result);
        waitingReplies.computeIfAbsent(actual,key->new java.util.ArrayList<>()).add(reply);
        handler.postDelayed(reply.timeout,RESPONSE_BUDGET_MS);
        if(refresh)fetch(actual,target);
    }

    private List<MediaBrowser.MediaItem> displayRows(String parent,String target) {
        List<MediaBrowser.MediaItem> items=rows.get(parent);
        List<MediaBrowser.MediaItem> display=new java.util.ArrayList<>();
        if(items!=null)display.addAll(items.subList(0,Math.min(items.size(),320)));
        if(items==null || items.isEmpty()) {
            String title=loading.contains(parent)?"Still loading — refresh":
                failed.contains(parent)?"Tap to retry":"No music found — refresh";
            display.add(CarBrowseBridge.item(RETRY+parent,title,
                failed.contains(parent)?"Check connection or sign in on phone":"",false));
        }
        return display;
    }

    private void finishReply(BrowseReply reply) {
        if(reply.sent)return;
        reply.sent=true;
        handler.removeCallbacks(reply.timeout);
        java.util.List<BrowseReply> pending=waitingReplies.get(reply.parent);
        if(pending!=null) {
            pending.remove(reply);
            if(pending.isEmpty())waitingReplies.remove(reply.parent);
        }
        reply.result.sendResult(compat(displayRows(reply.parent,reply.target)));
    }

    private void finishReplies(String parent) {
        java.util.List<BrowseReply> pending=waitingReplies.get(parent);
        if(pending!=null)for(BrowseReply reply:new java.util.ArrayList<>(pending))finishReply(reply);
    }

    private void fetch(String parent,String target) {
        if (!loading.add(parent)) return;
        fetched.put(parent,android.os.SystemClock.elapsedRealtime());
        app.carBrowse.request("browse",target,response -> {
            boolean partial=response!=null && response.optBoolean("partial");
            if(!partial)loading.remove(parent);
            if (instance!=this) return;
            boolean ok=response!=null && response.optBoolean("ok");
            if (ok) { rows.put(parent,CarBrowseBridge.items(response)); failed.remove(parent);coldRetried.remove(parent); }
            else {
                failed.add(parent);
                // Cold startup may outlast the first catalog response. Retry once
                // automatically when no cached rows exist; never spin on an empty library.
                if(!partial && !rows.containsKey(parent) && coldRetried.add(parent))
                    handler.postDelayed(()->{if(instance==this && failed.contains(parent))fetch(parent,target);},1200L);
            }
            if(!partial)fetched.put(parent,android.os.SystemClock.elapsedRealtime());
            if(ok || !partial)finishReplies(parent);
            notifyChildrenChanged(parent);
            if (requested.contains(RETRY+parent)) notifyChildrenChanged(RETRY+parent);
        });
    }

    static void bridgeReady() {
        if(instance==null) return;
        CarMediaService service=instance;
        for(String parent:new java.util.ArrayList<>(service.requested)) {
            if(parent.startsWith(RETRY) || !service.failed.contains(parent)) continue;
            if(!service.coldRetried.add(parent))continue;
            String target=parent.startsWith(CarBrowseBridge.SECTION)?parent.substring(CarBrowseBridge.SECTION.length()):parent.substring(CarBrowseBridge.PREFIX.length());
            service.fetch(parent,target);
        }
    }

    @Override public void onLoadItem(String itemId, Result<MediaBrowserCompat.MediaItem> result) {
        if (!CURRENT.equals(itemId)) {
            result.sendResult(compat(app.carBrowse.cachedItem(itemId))); return;
        }
        MediaDescription.Builder item = new MediaDescription.Builder()
            .setMediaId(CURRENT).setTitle(PlaybackService.hasTrack()?app.title:"Play music").setSubtitle(PlaybackService.hasTrack()?app.artist:"Start OnlyFy");
        if (app.artwork != null) item.setIconBitmap(app.artwork);
        result.sendResult(compat(new MediaBrowser.MediaItem(item.build(), MediaBrowser.MediaItem.FLAG_PLAYABLE)));
    }

    private MediaBrowser.MediaItem tab(String id,String title,int icon) {
        android.graphics.drawable.Drawable drawable=getDrawable(icon);
        android.graphics.Bitmap bitmap=android.graphics.Bitmap.createBitmap(96,96,android.graphics.Bitmap.Config.ARGB_8888);
        if(drawable!=null) {
            drawable.setBounds(0,0,96,96);
            drawable.draw(new android.graphics.Canvas(bitmap));
        }
        MediaDescription description=new MediaDescription.Builder()
            .setMediaId(CarBrowseBridge.SECTION+id).setTitle(title).setIconBitmap(bitmap)
            .setIconUri(android.net.Uri.parse("android.resource://"+getPackageName()+"/"+icon)).build();
        return new MediaBrowser.MediaItem(description,MediaBrowser.MediaItem.FLAG_BROWSABLE);
    }

    private static MediaBrowserCompat.MediaItem compat(MediaBrowser.MediaItem item){
        return item==null?null:new MediaBrowserCompat.MediaItem(MediaDescriptionCompat.fromMediaDescription(item.getDescription()),item.getFlags());
    }
    private static List<MediaBrowserCompat.MediaItem> compat(List<MediaBrowser.MediaItem> items){
        List<MediaBrowserCompat.MediaItem> out=new java.util.ArrayList<>();
        for(MediaBrowser.MediaItem item:items)out.add(compat(item));
        return out;
    }
    @Override public void onSearch(String query,Bundle extras,Result<List<MediaBrowserCompat.MediaItem>> result){
        String wanted=query==null?"":query.trim();
        if(wanted.isEmpty()){result.sendResult(Collections.emptyList());return;}
        wanted=wanted.substring(0,Math.min(160,wanted.length()));
        result.detach();
        app.carBrowse.request("searchBrowse",wanted,response->{
            if(response!=null && response.optBoolean("partial"))return;
            result.sendResult(compat(CarBrowseBridge.items(response)));
        });
    }
    static void snapshot(String target,JSONObject data) {
        CarMediaService service=instance;
        if(service==null)return;
        String parent=CarBrowseBridge.isSection(target)?CarBrowseBridge.SECTION+target:CarBrowseBridge.PREFIX+target;
        if(service.loading.contains(parent))return;
        if(!service.requested.contains(parent))return;
        service.rows.put(parent,CarBrowseBridge.items(data));
        service.notifyChildrenChanged(parent);
    }

    static void clearSnapshots() {
        if(instance==null)return;
        instance.rows.clear();instance.fetched.clear();
        for(String parent:new java.util.ArrayList<>(instance.requested))instance.notifyChildrenChanged(parent);
    }
    static void invalidate() { /* Keep browse tabs stable across playback changes. */ }
    static boolean connected() { return instance != null; }
    static void refreshSections() {
        if (instance != null) {
            instance.notifyChildrenChanged(ROOT);
            CarBrowseBridge.SECTIONS.keySet().forEach(section ->
                instance.notifyChildrenChanged(CarBrowseBridge.SECTION+section));
            CarBrowseBridge.LIBRARY_FILTERS.keySet().forEach(section ->
                instance.notifyChildrenChanged(CarBrowseBridge.SECTION+section));
        }
    }

    @Override public void onDestroy() {
        if (instance == this) { instance = null; app.carBrowse.clearCatalog(); PlaybackService.carDisconnected(); app.carDisconnected(); PlaybackService.refresh(); }
        for(String parent:new java.util.ArrayList<>(waitingReplies.keySet()))finishReplies(parent);
        handler.removeCallbacksAndMessages(null);
        if (bound) unbindService(connection);
        super.onDestroy();
    }
}

