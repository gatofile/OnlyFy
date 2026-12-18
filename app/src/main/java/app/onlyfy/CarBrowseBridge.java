package app.onlyfy;

import android.net.Uri;
import android.os.Handler;
import android.os.Bundle;
import androidx.media.utils.MediaConstants;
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
    static final Map<String,String> LIBRARY_FILTERS = new LinkedHashMap<>();
    static {
        SECTIONS.put("home", "Home");
        SECTIONS.put("library", "Library");
        SECTIONS.put("search", "Search");
        LIBRARY_FILTERS.put("playlists", "Playlists");
        LIBRARY_FILTERS.put("artists", "Artists");
        LIBRARY_FILTERS.put("albums", "Albums");
        LIBRARY_FILTERS.put("songs", "Liked Songs");
    }
    static boolean isSection(String target) {
        return SECTIONS.containsKey(target) || LIBRARY_FILTERS.containsKey(target);
    }
    // -1 means the corresponding web control is not available.
    private int shuffleMode = -1, repeatMode = -1;
    int shuffleMode() { return shuffleMode; }
    int repeatMode() { return repeatMode; }
    private void updateControls(JSONObject data) {
        JSONObject controls = data.optJSONObject("controls");
        if (controls == null) return;
        int shuffle = controls.optInt("shuffle", -1), repeat = controls.optInt("repeat", -1);
        if (shuffle < 0 || shuffle > 1) shuffle = -1;
        if (repeat < 0 || repeat > 2) repeat = -1;
        if (shuffle == shuffleMode && repeat == repeatMode) return;
        shuffleMode = shuffle; repeatMode = repeat;
        PlaybackService.refresh();
    }
    private final FyApp app;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private WebExtension.Port port;
    private boolean ready;
    private final Map<String,JSONObject> browseCache=new LinkedHashMap<>();
    private boolean waitingForPage;
    private long lastPoll;
    private String pendingRedirect="";
    private int sequence;
    private final Map<Integer,Pending> pending = new LinkedHashMap<>();
    private static class Pending {
        final JSONObject message;
        final Consumer<JSONObject> callback;
        boolean sent;
        long sentAt;
        int redirects;
        int reconnects;
        Pending(JSONObject message, Consumer<JSONObject> callback) { this.message=message; this.callback=callback; }
    }
    CarBrowseBridge(FyApp app) { this.app=app; }
    static boolean path(String value) {
        return value != null && value.matches("/(?:track|artist|album|playlist)/[A-Za-z0-9]{1,64}|/collection/tracks|/(?:genre|section)/[A-Za-z0-9_-]{1,128}|/onlyfy-local/(?:track|artist|album|playlist)/[a-z0-9]{1,32}");
    }
    static boolean isTrack(String value) { return value.startsWith("/track/") || value.startsWith("/onlyfy-local/track/"); }
    static boolean realPath(String value) {
        return value != null && (value.equals("/") || value.equals("/search") || value.matches("/(?:track|artist|album|playlist)/[A-Za-z0-9]{1,64}|/collection/tracks|/(?:genre|section)/[A-Za-z0-9_-]{1,128}|/search/[^/?#]{1,1800}"));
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
        return styledItem(id,title,subtitle,playable,"","");
    }
    private static MediaBrowser.MediaItem styledItem(String id,String title,String subtitle,boolean playable,String artwork,String group){
        MediaDescription.Builder b=new MediaDescription.Builder().setMediaId(id).setTitle(title).setSubtitle(subtitle);
        Uri image=CarArtworkProvider.register(artwork);
        if(image!=null)b.setIconUri(image);
        Bundle extras=new Bundle();
        if(group!=null && !group.isEmpty())extras.putString(MediaConstants.DESCRIPTION_EXTRAS_KEY_CONTENT_STYLE_GROUP_TITLE,group.substring(0,Math.min(120,group.length())));
        extras.putInt(MediaConstants.DESCRIPTION_EXTRAS_KEY_CONTENT_STYLE_SINGLE_ITEM,
            !playable && image!=null?MediaConstants.DESCRIPTION_EXTRAS_VALUE_CONTENT_STYLE_GRID_ITEM:MediaConstants.DESCRIPTION_EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM);
        extras.putInt(MediaConstants.DESCRIPTION_EXTRAS_KEY_CONTENT_STYLE_BROWSABLE,MediaConstants.DESCRIPTION_EXTRAS_VALUE_CONTENT_STYLE_GRID_ITEM);
        extras.putInt(MediaConstants.DESCRIPTION_EXTRAS_KEY_CONTENT_STYLE_PLAYABLE,MediaConstants.DESCRIPTION_EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM);
        b.setExtras(extras);
        return new MediaBrowser.MediaItem(b.build(),playable?MediaBrowser.MediaItem.FLAG_PLAYABLE:MediaBrowser.MediaItem.FLAG_BROWSABLE);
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
            result.add(styledItem(id, title.substring(0,Math.min(title.length(),200)),
                subtitle.substring(0,Math.min(subtitle.length(),200)), playAll || isTrack(href),row.optString("artwork"),row.optString("group")));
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
            Pending next=new Pending(message,callback);
            if ("browse".equals(action)) pending.put(id,next);
            else {
                Map<Integer,Pending> existing=new LinkedHashMap<>(pending);
                pending.clear();
                existing.forEach((key,value)->{if(value.sent)pending.put(key,value);});
                pending.put(id,next);
                existing.forEach((key,value)->{if(!value.sent)pending.put(key,value);});
            }
            ui.postDelayed(() -> {
                Pending p=pending.remove(id);
                if (p!=null) {
                    android.util.Log.w("OnlyFyCar","Request timed out: "+action);
                    p.callback.accept("browse".equals(action)?cached(target):null);
                    waitingForPage=false; flush();
                }
            }, "searchBrowse".equals(action)?24_000L:40_000L);
            app.ensureCarDisplay();
            message.put("allowScroll",app.hasCarDisplay());
            flush();
        } catch (Exception e) {
            pending.remove(id);
            android.util.Log.w("OnlyFyCar","Cannot start browser request",e);
            callback.accept(null);
        }
    }
    private boolean trusted(WebExtension.MessageSender sender) {
        Uri uri=Uri.parse(sender.url == null ? "" : sender.url);
        return sender.session == app.session && sender.isTopLevel() &&
            (("https".equals(uri.getScheme()) && "open.spotify.com".equals(uri.getHost())) ||
             app.isCarFixture(uri));
    }
    @Override public void onConnect(WebExtension.Port incoming) {
        if (!trusted(incoming.sender)) {
            android.util.Log.w("OnlyFyCar","Rejected content connection"); incoming.disconnect(); return;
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
            try { p.sent=true; p.sentAt=android.os.SystemClock.elapsedRealtime(); port.postMessage(p.message); }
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
            CarMediaService.bridgeReady();
            return;
        }
        if("clear".equals(data.optString("type"))){browseCache.clear();CarMediaService.clearSnapshots();return;}
        if("controls".equals(data.optString("type"))){updateControls(data);return;}
        if("snapshot".equals(data.optString("type"))){handleSnapshot(data);return;}
        handleResponse(data);
    }
    private void handleResponse(JSONObject data) {
        updateControls(data);
        int id=data.optInt("id",-1);
        Pending p=pending.get(id);
        if (p==null) return;
        String redirect=data.optString("redirect");
        if (realPath(redirect) && p.redirects++ < 1) {
            p.sent=false; waitingForPage=true; ready=false; pendingRedirect=redirect;
            app.openSpotifyLink("https://open.spotify.com"+redirect);
            return;
        }
        boolean partial=data.optBoolean("partial");
        if(!partial)pending.remove(id);
        String action=p.message.optString("action");
        if (("browse".equals(action)||"searchBrowse".equals(action)) && data.optBoolean("ok")) {
            // Never retain an old result after the page explicitly reports an empty library.
            browseCache.put("searchBrowse".equals(action)?data.optString("source","/search/"+p.message.optString("target")):p.message.optString("target"),data);
            if (browseCache.size()>35) browseCache.remove(browseCache.keySet().iterator().next());
        }
        p.callback.accept(data);
        if(!partial)flush();
    }
    private void handleSnapshot(JSONObject data) {
        String target=data.optString("target");
        if(!isSection(target) && !path(target))return;
        JSONArray incoming=data.optJSONArray("items");
        if(!data.optBoolean("ok")||incoming==null||incoming.length()==0)return;
        JSONObject previous=browseCache.get(target);
        JSONArray old=previous==null?null:previous.optJSONArray("items");
        if(old!=null && (old.length()>incoming.length() || old.toString().equals(incoming.toString())))return;
        browseCache.put(target,data);
        if(browseCache.size()>35)browseCache.remove(browseCache.keySet().iterator().next());
        CarMediaService.snapshot(target,data);
    }
    // A one-shot content message also works if a persistent native port is
    // lost while Android freezes or resumes the browser process.
    @Override public org.mozilla.geckoview.GeckoResult<Object> onMessage(String nativeApp, Object message, WebExtension.MessageSender sender) {
        if (!(message instanceof JSONObject)) return org.mozilla.geckoview.GeckoResult.fromValue(null);
        JSONObject data=(JSONObject)message;
        // The separate extension-level delegate is only reachable by the
        // installed built-in appearance extension. Its background page checks
        // top-level origin before forwarding a content message.
        boolean background="onlyfy_car_bg".equals(nativeApp) && sender.session==null;
        if (background) {
            Uri origin=Uri.parse(data.optString("source"));
            if (!(("https".equals(origin.getScheme()) && "open.spotify.com".equals(origin.getHost())) || app.isCarFixture(origin)))
                return org.mozilla.geckoview.GeckoResult.fromValue(null);
        } else if(!trusted(sender)) {
            android.util.Log.w("OnlyFyCar","Rejected direct content message");
            return org.mozilla.geckoview.GeckoResult.fromValue(null);
        }
        if ("result".equals(data.optString("type"))) handleResponse(data);
        if ("snapshot".equals(data.optString("type"))) handleSnapshot(data);
        if (!"poll".equals(data.optString("type"))) return org.mozilla.geckoview.GeckoResult.fromValue(null);
        updateControls(data);
        long now=android.os.SystemClock.elapsedRealtime();
        boolean fresh=now-lastPoll>5000;
        lastPoll=now;
        if (fresh) { android.util.Log.i("OnlyFyCar","Content polling available"); CarMediaService.bridgeReady(); }
        if (waitingForPage && !data.optString("route").equals(pendingRedirect)) return org.mozilla.geckoview.GeckoResult.fromValue(null);
        if (waitingForPage) { waitingForPage=false; ready=false; }
        for (Pending p:pending.values()) if (p.sent) {
            // Recover a request whose port response disappeared. The content
            // bridge deduplicates IDs and returns the completed result.
            if (!data.optBoolean("busy") && now-p.sentAt>4500) {
                p.sentAt=now; return org.mozilla.geckoview.GeckoResult.fromValue(p.message);
            }
            return org.mozilla.geckoview.GeckoResult.fromValue(null);
        }
        for (Pending p:pending.values()) { p.sent=true; p.sentAt=now; return org.mozilla.geckoview.GeckoResult.fromValue(p.message); }
        return org.mozilla.geckoview.GeckoResult.fromValue(null);
    }
    @Override public void onDisconnect(WebExtension.Port from) {
        if (from != port) return;
        port=null; ready=false; waitingForPage=false;
        // Keep the request alive across document navigation. A playback command
        // is not replayed more than once; JS checks whether it is already playing.
        for (Map.Entry<Integer,Pending> entry:new ArrayList<>(pending.entrySet())) {
            Pending p=entry.getValue();
            if (!p.sent) continue;
            if (!"control".equals(p.message.optString("action")) && p.reconnects++ < 1) p.sent=false;
            else { pending.remove(entry.getKey()); p.callback.accept(null); }
        }
        android.util.Log.i("OnlyFyCar","Content port disconnected");
    }

}
