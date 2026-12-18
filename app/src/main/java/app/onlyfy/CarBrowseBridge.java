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
    private boolean ready;
    private final Map<String,JSONObject> browseCache=new LinkedHashMap<>();
    private boolean waitingForPage;
    private int sequence;
    private final Map<Integer,Pending> pending = new LinkedHashMap<>();
    private static class Pending {
        final JSONObject message;
        final Consumer<JSONObject> callback;
        boolean sent;
        int redirects;
        int reconnects;
        Pending(JSONObject message, Consumer<JSONObject> callback) { this.message=message; this.callback=callback; }
    }
    CarBrowseBridge(FyApp app) { this.app=app; }
    static boolean path(String value) {
        return value != null && value.matches("/(?:track|artist|album|playlist)/[A-Za-z0-9]{1,64}|/collection/tracks|/onlyfy-local/(?:track|artist|album|playlist)/[a-z0-9]{1,32}");
    }
    static boolean isTrack(String value) { return value.startsWith("/track/") || value.startsWith("/onlyfy-local/track/"); }
    static boolean realPath(String value) {
        return value != null && (value.equals("/") || value.matches("/(?:track|artist|album|playlist)/[A-Za-z0-9]{1,64}|/collection/tracks|/search/[^/?#]{1,600}"));
    }
    boolean isReady() { return ready; }
    JSONObject cached(String target) { return browseCache.get(target); }
    MediaBrowser.MediaItem cachedItem(String mediaId) {
        for (JSONObject response:browseCache.values())
            for (MediaBrowser.MediaItem item:items(response))
                if (mediaId.equals(item.getMediaId())) return item;
        return null;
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
            boolean playAll=row.optBoolean("playAll") && !isTrack(href);
            String id=(playAll ? PLAY : PREFIX)+href;
            if (!seen.add(id)) continue;
            result.add(item(id, title.substring(0,Math.min(title.length(),200)),
                subtitle.substring(0,Math.min(subtitle.length(),200)), playAll || isTrack(href)));
        }
        return result;
    }
    void request(String action, String target, Consumer<JSONObject> callback) {
        if (app.closing || pending.size() >= 12) { callback.accept(null); return; }
        final int id=++sequence;
        try {
            JSONObject message = new JSONObject().put("id",id).put("action",action).put("target",target);
            // A DOM-only row may have been collected in a previous document.
            // Send its real label and originating page back to the content bridge.
            if (target.startsWith("/onlyfy-local/")) {
                for (Map.Entry<String,JSONObject> entry:browseCache.entrySet()) {
                    JSONArray rows=entry.getValue().optJSONArray("items");
                    if (rows==null) continue;
                    for (int i=0;i<rows.length();i++) {
                        JSONObject row=rows.optJSONObject(i);
                        if (row!=null && target.equals(row.optString("path"))) {
                            message.put("entry",new JSONObject().put("source",row.optString("source",entry.getKey()))
                                .put("title",row.optString("title")).put("subtitle",row.optString("subtitle")));
                            break;
                        }
                    }
                    if(message.has("entry")) break;
                }
            }
            pending.put(id,new Pending(message,callback));
            ui.postDelayed(() -> {
                Pending p=pending.remove(id);
                if (p!=null) {
                    android.util.Log.w("OnlyFyCar","Request timed out: "+action);
                    p.callback.accept("browse".equals(action)?cached(target):null);
                    waitingForPage=false; flush();
                }
            }, 45_000L);
            app.ensureCarDisplay();
            flush();
        } catch (Exception e) {
            pending.remove(id);
            android.util.Log.w("OnlyFyCar","Cannot start browser request",e);
            callback.accept(null);
        }
    }
    @Override public void onConnect(WebExtension.Port incoming) {
        Uri uri=Uri.parse(incoming.sender.url == null ? "" : incoming.sender.url);
        if (incoming.sender.session != app.session || !incoming.sender.isTopLevel() ||
                !"https".equals(uri.getScheme()) || !"open.spotify.com".equals(uri.getHost())) {
            incoming.disconnect(); return;
        }
        if (port!=null && port!=incoming) {
            for (Pending p:pending.values()) p.sent=false;
        }
        port=incoming; ready=false; waitingForPage=false; port.setDelegate(this);
        android.util.Log.i("OnlyFyCar","Content port connected");
    }
    private void flush() {
        if (port == null || !ready || waitingForPage) return;
        // Only one operation in flight. Navigation may replace the document.
        for (Pending p:pending.values()) if (p.sent) return;
        for (Pending p:new ArrayList<>(pending.values())) if (!p.sent) {
            try { p.sent=true; port.postMessage(p.message); }
            catch (RuntimeException error) { p.sent=false; android.util.Log.w("OnlyFyCar","Port send failed",error); }
            break;
        }
    }
    @Override public void onPortMessage(Object msg, WebExtension.Port from) {
        if (from != port || !(msg instanceof JSONObject)) return;
        JSONObject data=(JSONObject)msg;
        if (data.optBoolean("ready")) {
            ready=true; waitingForPage=false;
            android.util.Log.i("OnlyFyCar","Content bridge ready");
            flush();
            if (pending.isEmpty()) CarMediaService.refreshSections();
            return;
        }
        int id=data.optInt("id",-1);
        Pending p=pending.get(id);
        if (p==null) return;
        String redirect=data.optString("redirect");
        if (realPath(redirect) && p.redirects++ < 1) {
            p.sent=false; waitingForPage=true; ready=false;
            app.openSpotifyLink("https://open.spotify.com"+redirect);
            return;
        }
        pending.remove(id);
        if ("browse".equals(p.message.optString("action")) && data.optBoolean("ok")) {
            // Never retain an old result after the page explicitly reports an empty library.
            browseCache.put(p.message.optString("target"),data);
            if (browseCache.size()>35) browseCache.remove(browseCache.keySet().iterator().next());
        }
        p.callback.accept(data);
        flush();
    }
    @Override public void onDisconnect(WebExtension.Port from) {
        if (from != port) return;
        port=null; ready=false; waitingForPage=false;
        // Keep the request alive across document navigation. A playback command
        // is not replayed more than once; JS checks whether it is already playing.
        for (Map.Entry<Integer,Pending> entry:new ArrayList<>(pending.entrySet())) {
            Pending p=entry.getValue();
            if (!p.sent) continue;
            if (p.reconnects++ < 1) p.sent=false;
            else { pending.remove(entry.getKey()); p.callback.accept(null); }
        }
        android.util.Log.i("OnlyFyCar","Content port disconnected");
    }

}
