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
        String target = parentId.startsWith(CarBrowseBridge.SECTION) ? parentId.substring(CarBrowseBridge.SECTION.length()) :
            parentId.startsWith(CarBrowseBridge.PREFIX) ? parentId.substring(CarBrowseBridge.PREFIX.length()) : "";
        if (!CarBrowseBridge.SECTIONS.containsKey(target) && !CarBrowseBridge.path(target)) {
            result.sendResult(Collections.emptyList()); return;
        }
        result.detach();
        app.carBrowse.request("browse",target,response -> {
            List<MediaBrowser.MediaItem> items=CarBrowseBridge.items(response);
            result.sendResult(response==null ? CarBrowseBridge.items(app.carBrowse.cached(target)) : items);
        });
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
