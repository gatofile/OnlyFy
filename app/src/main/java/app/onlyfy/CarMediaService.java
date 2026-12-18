package app.onlyfy;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.media.MediaDescription;
import android.media.session.MediaSessionManager;
import android.os.Build;
import android.os.Bundle;
import android.os.IBinder;
import android.os.Process;
import androidx.media.MediaBrowserServiceCompat;
import android.support.v4.media.MediaBrowserCompat;
import android.support.v4.media.MediaDescriptionCompat;
import android.support.v4.media.session.MediaSessionCompat;
import java.util.Collections;
import java.util.List;

/** Only the host's native player. One fallback Play item, no browse catalog. */
public final class CarMediaService extends MediaBrowserServiceCompat {
    static final String ROOT="onlyfy:root", PLAYER="onlyfy:player", CURRENT="onlyfy:current";
    private static CarMediaService instance;
    private FyApp app;
    private boolean bound;
    private final ServiceConnection connection=new ServiceConnection() {
        @Override public void onServiceConnected(ComponentName name,IBinder binder) {
            if(getSessionToken()==null && binder instanceof PlaybackService.LocalBinder) {
                setSessionToken(MediaSessionCompat.Token.fromToken(((PlaybackService.LocalBinder)binder).token()));
                PlaybackService.refresh();
            }
        }
        @Override public void onServiceDisconnected(ComponentName name) {}
    };
    @Override public void onCreate() {
        super.onCreate();
        app=(FyApp)getApplication(); instance=this;
        // Discoverable without waking the browser or starting playback.
        bound=bindService(new Intent(this,PlaybackService.class),connection,Context.BIND_AUTO_CREATE);
    }
    @Override public BrowserRoot onGetRoot(String name,int uid,Bundle hints) {
        return trustedCaller(this,name,uid)?new BrowserRoot(ROOT,null):null;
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


    private MediaBrowserCompat.MediaItem currentItem() {
        boolean hasTrack=PlaybackService.hasTrack();
        MediaDescriptionCompat.Builder description=new MediaDescriptionCompat.Builder().setMediaId(CURRENT)
            .setTitle(hasTrack?app.title:"Play music").setSubtitle(hasTrack?app.artist:"Start OnlyFy");
        if(hasTrack && app.artwork!=null)description.setIconBitmap(app.artwork);
        return new MediaBrowserCompat.MediaItem(description.build(),MediaBrowserCompat.MediaItem.FLAG_PLAYABLE);
    }
    @Override public void onLoadChildren(String parent,Result<List<MediaBrowserCompat.MediaItem>> result) {
        if(ROOT.equals(parent)) {
            // Some hosts require a browsable root. There is only one entry;
            // it is a fallback for opening the native player, not a catalog.
            MediaDescriptionCompat desc=new MediaDescriptionCompat.Builder().setMediaId(PLAYER).setTitle("Player")
                .setIconUri(android.net.Uri.parse("android.resource://"+getPackageName()+"/"+R.drawable.ic_play)).build();
            result.sendResult(Collections.singletonList(new MediaBrowserCompat.MediaItem(desc,MediaBrowserCompat.MediaItem.FLAG_BROWSABLE)));
        } else if(PLAYER.equals(parent)) result.sendResult(Collections.singletonList(currentItem()));
        else result.sendResult(Collections.emptyList());
    }
    @Override public void onLoadItem(String id,Result<MediaBrowserCompat.MediaItem> result) {
        result.sendResult(CURRENT.equals(id)?currentItem():null);
    }
    static void invalidate() { if(instance!=null)instance.notifyChildrenChanged(PLAYER); }
    static boolean connected() {return instance!=null;}
    @Override public void onDestroy() {
        if(instance==this){ instance=null;PlaybackService.carDisconnected();app.carDisconnected(); }
        if(bound)unbindService(connection);
        super.onDestroy();
    }
}
