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
import android.service.media.MediaBrowserService;

import java.util.Collections;
import java.util.List;

/** Android Auto's native discovery/browse endpoint. Never launches a phone Activity. */
public final class CarMediaService extends MediaBrowserService {
    static final String ROOT = "onlyfy:root";
    static final String CURRENT = "onlyfy:current";
    private static CarMediaService instance;
    private FyApp app;
    private boolean bound;
    private static final String RETRY="onlyfy:retry:";
    private final java.util.Set<String> loading=new java.util.HashSet<>();
    private final java.util.Set<String> requested=new java.util.HashSet<>();
    private final java.util.Map<String,Long> fetched=new java.util.HashMap<>();
    private final java.util.Set<String> failed=new java.util.HashSet<>();
    private final java.util.Map<String,java.util.List<MediaBrowser.MediaItem>> rows=new java.util.HashMap<>();
    private final ServiceConnection connection = new ServiceConnection() {
        @Override public void onServiceConnected(ComponentName name, IBinder binder) {
            if (getSessionToken() == null && binder instanceof PlaybackService.LocalBinder) {
                setSessionToken(((PlaybackService.LocalBinder) binder).token());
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
        return trustedCaller(clientPackageName, clientUid) ? new BrowserRoot(ROOT, null) : null;
    }

    boolean trustedCaller(String name, int uid) {
        if (name == null) return false;
        PackageManager pm = getPackageManager();
        try {
            ApplicationInfo info = pm.getApplicationInfo(name, 0);
            if (info.uid != uid) return false;
            if (uid == Process.myUid() || uid == Process.SYSTEM_UID) return true;
            if ((info.flags & (ApplicationInfo.FLAG_SYSTEM | ApplicationInfo.FLAG_UPDATED_SYSTEM_APP)) != 0) return true;
            if (Build.VERSION.SDK_INT >= 28) {
                MediaSessionManager manager = getSystemService(MediaSessionManager.class);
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

    @Override public void onLoadChildren(String parentId, Result<List<MediaBrowser.MediaItem>> result) {
        if (ROOT.equals(parentId)) {
            List<MediaBrowser.MediaItem> items = new java.util.ArrayList<>();
            if (PlaybackService.canResume()) {
                MediaDescription.Builder current = new MediaDescription.Builder().setMediaId(CURRENT).setTitle(app.title).setSubtitle(app.artist);
                if (app.artwork != null) current.setIconBitmap(app.artwork);
                items.add(new MediaBrowser.MediaItem(current.build(), MediaBrowser.MediaItem.FLAG_PLAYABLE));
            }
            CarBrowseBridge.SECTIONS.forEach((id,title) -> items.add(CarBrowseBridge.item(CarBrowseBridge.SECTION+id,title,"",false)));
            result.sendResult(items); return;
        }
        String actual=parentId.startsWith(RETRY)?parentId.substring(RETRY.length()):parentId;
        String target = actual.startsWith(CarBrowseBridge.SECTION) ? actual.substring(CarBrowseBridge.SECTION.length()) :
            actual.startsWith(CarBrowseBridge.PREFIX) ? actual.substring(CarBrowseBridge.PREFIX.length()) : "";
        if (!CarBrowseBridge.SECTIONS.containsKey(target) && !CarBrowseBridge.path(target)) {
            result.sendResult(null); return;
        }
        requested.add(actual);
        boolean newRetry=parentId.startsWith(RETRY) && requested.add(parentId);
        long age=android.os.SystemClock.elapsedRealtime()-fetched.getOrDefault(actual,-60_000L);
        if (newRetry || age>30_000L) fetch(actual,target);
        List<MediaBrowser.MediaItem> items=rows.get(actual);
        if (items!=null && !items.isEmpty()) { result.sendResult(items); return; }
        // Return immediately: several Auto hosts stop waiting for a detached
        // result while a cold web browser is still starting. Refresh on arrival.
        String title=loading.contains(actual)?"Loading music…":failed.contains(actual)?"Tap to retry":"No music found — refresh";
        result.sendResult(Collections.singletonList(CarBrowseBridge.item(RETRY+actual,title,
            loading.contains(actual)?"Library is opening":failed.contains(actual)?"Check connection or sign in once on phone":"",false)));
    }

    private void fetch(String parent,String target) {
        if (!loading.add(parent)) return;
        fetched.put(parent,android.os.SystemClock.elapsedRealtime());
        app.carBrowse.request("browse",target,response -> {
            loading.remove(parent);
            if (instance!=this) return;
            boolean ok=response!=null && response.optBoolean("ok");
            if (ok) { rows.put(parent,CarBrowseBridge.items(response)); failed.remove(parent); }
            else failed.add(parent);
            fetched.put(parent,android.os.SystemClock.elapsedRealtime());
            notifyChildrenChanged(parent);
            if (requested.contains(RETRY+parent)) notifyChildrenChanged(RETRY+parent);
        });
    }

    static void bridgeReady() {
        if(instance==null) return;
        CarMediaService service=instance;
        for(String parent:new java.util.ArrayList<>(service.requested)) {
            if(parent.startsWith(RETRY) || !service.failed.contains(parent)) continue;
            String target=parent.startsWith(CarBrowseBridge.SECTION)?parent.substring(CarBrowseBridge.SECTION.length()):parent.substring(CarBrowseBridge.PREFIX.length());
            service.fetch(parent,target);
        }
    }

    @Override public void onLoadItem(String itemId, Result<MediaBrowser.MediaItem> result) {
        if (!CURRENT.equals(itemId) || !PlaybackService.canResume()) {
            result.sendResult(app.carBrowse.cachedItem(itemId)); return;
        }
        MediaDescription.Builder item = new MediaDescription.Builder()
            .setMediaId(CURRENT).setTitle(app.title).setSubtitle(app.artist);
        if (app.artwork != null) item.setIconBitmap(app.artwork);
        result.sendResult(new MediaBrowser.MediaItem(item.build(), MediaBrowser.MediaItem.FLAG_PLAYABLE));
    }

    static boolean connected() { return instance != null; }
    static void invalidate() {
        if (instance != null) instance.notifyChildrenChanged(ROOT);
    }
    static void refreshSections() {
        if (instance != null) {
            instance.notifyChildrenChanged(ROOT);
            CarBrowseBridge.SECTIONS.keySet().forEach(section ->
                instance.notifyChildrenChanged(CarBrowseBridge.SECTION+section));
        }
    }

    @Override public void onDestroy() {
        if (instance == this) { instance = null; app.carDisconnected(); }
        if (bound) unbindService(connection);
        super.onDestroy();
    }
}
