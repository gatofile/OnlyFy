package app.onlyfy;

import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.media.MediaDescription;
import android.media.browse.MediaBrowser;
import org.mozilla.geckoview.WebExtension;
import org.json.*;
import java.util.*;
import java.util.function.Consumer;

/** Requests go only to the built-in extension in the signed-in Spotify top-level page. */
final class CarBrowseBridge implements WebExtension.MessageDelegate, WebExtension.PortDelegate {
    static final String PREFIX = "onlyfy:item:";
    static final String SECTION = "onlyfy:section:";
    static final String PLAY = "onlyfy:play:";
    static final Map<String,String> SECTIONS = new LinkedHashMap<>();
    static {
        SECTIONS.put("home", "Home");
        SECTIONS.put("playlists", "Playlists");
        SECTIONS.put("artists", "Artists");
        SECTIONS.put("albums", "Albums");
        SECTIONS.put("songs", "Liked Songs");
    }
    private final FyApp app;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private WebExtension.Port port;
    private int sequence;
    private final Map<Integer,Pending> pending = new LinkedHashMap<>();
    private static class Pending {
        final JSONObject message;
        final Consumer<JSONObject> callback;
        boolean sent;
        Pending(JSONObject message, Consumer<JSONObject> callback) { this.message=message; this.callback=callback; }
    }
    CarBrowseBridge(FyApp app) { this.app=app; }
    static boolean path(String value) {
        return value != null && value.matches("/(?:track|artist|album|playlist)/[A-Za-z0-9]{1,64}|/collection/tracks");
    }
    static MediaBrowser.MediaItem item(String id, String title, String subtitle, boolean playable) {
        return new MediaBrowser.MediaItem(new MediaDescription.Builder().setMediaId(id).setTitle(title)
            .setSubtitle(subtitle).build(), playable ? MediaBrowser.MediaItem.FLAG_PLAYABLE : MediaBrowser.MediaItem.FLAG_BROWSABLE);
    }
    static List<MediaBrowser.MediaItem> items(JSONObject response) {
        List<MediaBrowser.MediaItem> result = new ArrayList<>();
        if (response == null) return result;
        JSONArray array = response.optJSONArray("items");
        if (array == null) return result;
        Set<String> seen = new HashSet<>();
        for (int i=0; i<Math.min(100,array.length()); i++) {
            JSONObject row = array.optJSONObject(i);
            if (row == null) continue;
            String href=row.optString("path"), title=row.optString("title"), subtitle=row.optString("subtitle");
            if (!path(href) || title.trim().isEmpty()) continue;
            boolean playAll=row.optBoolean("playAll") && !href.startsWith("/track/");
            String id=(playAll ? PLAY : PREFIX)+href;
            if (!seen.add(id)) continue;
            result.add(item(id, title.substring(0,Math.min(title.length(),200)),
                subtitle.substring(0,Math.min(subtitle.length(),200)), playAll || href.startsWith("/track/")));
        }
        return result;
    }
    void request(String action, String target, Consumer<JSONObject> callback) {
        if (app.closing || pending.size() >= 4) { callback.accept(null); return; }
        try {
            int id=++sequence;
            JSONObject message = new JSONObject().put("id",id).put("action",action).put("target",target);
            pending.put(id,new Pending(message,callback));
            ui.postDelayed(() -> { Pending p=pending.remove(id); if (p!=null) p.callback.accept(null); }, 20_000L);
            app.initialize();
            app.session.setActive(true);
            flush();
        } catch (Exception e) { callback.accept(null); }
    }
    @Override public void onConnect(WebExtension.Port incoming) {
        Uri uri=Uri.parse(incoming.sender.url == null ? "" : incoming.sender.url);
        if (incoming.sender.session != app.session || !incoming.sender.isTopLevel() ||
                !"https".equals(uri.getScheme()) || !"open.spotify.com".equals(uri.getHost())) {
            incoming.disconnect(); return;
        }
        port=incoming; port.setDelegate(this); flush();
        CarMediaService.invalidate();
    }
    private void flush() {
        if (port == null) return;
        // A port can disappear while Gecko changes documents; leave requests
        // unsent if posting fails instead of losing them until timeout.
        for (Pending p:new ArrayList<>(pending.values())) if (!p.sent) {
            try { port.postMessage(p.message); p.sent=true; }
            catch (RuntimeException error) { break; }
        }
    }
    @Override public void onPortMessage(Object msg, WebExtension.Port from) {
        if (from != port || !(msg instanceof JSONObject)) return;
        JSONObject data=(JSONObject)msg;
        Pending p=pending.remove(data.optInt("id",-1));
        if (p!=null) p.callback.accept(data);
    }
    @Override public void onDisconnect(WebExtension.Port from) {
        if (from != port) return;
        port=null;
        List<Integer> sent=new ArrayList<>();
        for (Map.Entry<Integer,Pending> p:pending.entrySet()) if(p.getValue().sent) sent.add(p.getKey());
        for(int id:sent) { Pending p=pending.remove(id); if(p!=null) p.callback.accept(null); }
    }
}
