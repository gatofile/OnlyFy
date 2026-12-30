package app.onlyfy;

import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import org.mozilla.geckoview.WebExtension;
import org.mozilla.geckoview.GeckoResult;
import org.json.JSONObject;
import org.json.JSONArray;
import android.os.Bundle;
import android.media.MediaDescription;
import android.media.browse.MediaBrowser;
import androidx.media.utils.MediaConstants;
import java.util.*;
import java.util.function.Consumer;

/** Single serialized web request stream, plus bounded in-memory catalog results. */
final class CarBrowseBridge implements WebExtension.MessageDelegate, WebExtension.PortDelegate {
    static final String PREFIX = "onlyfy:item:";
    static final String SECTION = "onlyfy:section:";
    static final String PLAY = "onlyfy:play:";
    static final Map<String,String> SECTIONS = new LinkedHashMap<>();
    static final Map<String,String> LIBRARY_FILTERS = new LinkedHashMap<>();
    static {
        SECTIONS.put("home", "Home");
        SECTIONS.put("library", "Library");
        SECTIONS.put("queue", "Queue");
        LIBRARY_FILTERS.put("playlists", "Playlists");
        LIBRARY_FILTERS.put("artists", "Artists");
        LIBRARY_FILTERS.put("albums", "Albums");
        LIBRARY_FILTERS.put("songs", "Liked Songs");
    }
    static boolean isLibraryList(String target) {
        return "library".equals(target)||"playlists".equals(target)||"artists".equals(target);
    }
    static boolean isSection(String target) {
        return SECTIONS.containsKey(target) || LIBRARY_FILTERS.containsKey(target);
    }
    // Keep references for track actions and the active pagination cursor only.
    private final Map<String,Map<String,JSONObject>> actionResults=new LinkedHashMap<>();
    private final Map<String,String> resolvedPaths=new LinkedHashMap<>();
    private final ArrayDeque<Pending> waiting=new ArrayDeque<>();
    private int phoneLayoutRevision, pendingPhoneLayout;

    void restorePhoneLayout(){pendingPhoneLayout=++phoneLayoutRevision;}
    static boolean path(String value) {
        return value != null && value.matches("/(?:track|artist|album|playlist)/[A-Za-z0-9]{1,64}|/collection/tracks|/(?:genre|section)/[A-Za-z0-9_-]{1,128}|/onlyfy-local/(?:track|artist|album|playlist)/[a-z0-9]{1,32}");
    }
    /** A page with songs: a playlist, an album, an artist or Liked Songs. */
    static boolean isSongList(String value) {
        return path(value) && (value.equals("/collection/tracks") || value.matches("(?:/onlyfy-local)?/(?:artist|album|playlist)/.+"));
    }
    static boolean isTrack(String value) { return value.startsWith("/track/") || value.startsWith("/onlyfy-local/track/"); }
    static boolean realPath(String value) {
        return value != null && (value.equals("/") || value.equals("/search") || value.matches("/(?:track|artist|album|playlist)/[A-Za-z0-9]{1,64}|/collection/tracks|/(?:genre|section)/[A-Za-z0-9_-]{1,128}|/search/[^/?#]{1,1800}"));
    }
    /** Spotify's own address of a list without a link, once it was opened. */
    String realList(String target) {
        return resolvedPaths.getOrDefault(target,target);
    }
    MediaBrowser.MediaItem knownItem(String mediaId) {
        for(Map<String,JSONObject> rows:actionResults.values()){
            JSONObject row=rows.get(mediaId);
            if(row==null)continue;
            try{return items(new JSONObject().put("items",new JSONArray().put(row))).stream().findFirst().orElse(null);}catch(org.json.JSONException ignored){}
        }
        return null;
    }
    static MediaBrowser.MediaItem item(String id, String title, String subtitle, boolean playable) {
        return styledItem(id,title,subtitle,playable,"","",null);
    }
    /** A playlist, album or artist as a tile that starts it. */
    static MediaBrowser.MediaItem playableList(JSONObject row) {
        String title=row.optString("title"), subtitle=row.optString("subtitle");
        MediaDescription.Builder b=new MediaDescription.Builder().setMediaId(PLAY+row.optString("path"))
            .setTitle(title.substring(0,Math.min(title.length(),200))).setSubtitle(subtitle.substring(0,Math.min(subtitle.length(),200)));
        Uri image=CarArtworkProvider.register(row.optString("artwork"),true);
        if(image!=null)b.setIconUri(image);
        Bundle extras=new Bundle();
        extras.putInt(MediaConstants.DESCRIPTION_EXTRAS_KEY_CONTENT_STYLE_SINGLE_ITEM,MediaConstants.DESCRIPTION_EXTRAS_VALUE_CONTENT_STYLE_GRID_ITEM);
        return new MediaBrowser.MediaItem(b.setExtras(extras).build(),MediaBrowser.MediaItem.FLAG_PLAYABLE);
    }
    private static MediaBrowser.MediaItem styledItem(String id,String title,String subtitle,boolean playable,String artwork,String group,JSONObject row){
        group=Texts.t(group);
        MediaDescription.Builder b=new MediaDescription.Builder().setMediaId(id).setTitle(title).setSubtitle(subtitle);
        Uri image=CarArtworkProvider.register(artwork,!playable);
        if(image!=null)b.setIconUri(image);
        Bundle extras=new Bundle();
        if(group!=null && !group.isEmpty())extras.putString(MediaConstants.DESCRIPTION_EXTRAS_KEY_CONTENT_STYLE_GROUP_TITLE,group.substring(0,Math.min(120,group.length())));
        extras.putInt(MediaConstants.DESCRIPTION_EXTRAS_KEY_CONTENT_STYLE_SINGLE_ITEM,
            !playable && image!=null?MediaConstants.DESCRIPTION_EXTRAS_VALUE_CONTENT_STYLE_GRID_ITEM:MediaConstants.DESCRIPTION_EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM);
        // How the rows inside look. A song has none, and long lists have to stay small enough to send.
        if(!playable){
            extras.putInt(MediaConstants.DESCRIPTION_EXTRAS_KEY_CONTENT_STYLE_BROWSABLE,MediaConstants.DESCRIPTION_EXTRAS_VALUE_CONTENT_STYLE_GRID_ITEM);
            extras.putInt(MediaConstants.DESCRIPTION_EXTRAS_KEY_CONTENT_STYLE_PLAYABLE,MediaConstants.DESCRIPTION_EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM);
        }
        b.setExtras(extras);
        return new MediaBrowser.MediaItem(b.build(),playable?MediaBrowser.MediaItem.FLAG_PLAYABLE:MediaBrowser.MediaItem.FLAG_BROWSABLE);
    }
    static List<MediaBrowser.MediaItem> items(JSONObject response) {
        List<MediaBrowser.MediaItem> result = new ArrayList<>();
        if (response == null) return result;
        JSONArray array = response.optJSONArray("items");
        if (array == null) return result;
        Set<String> seen = new HashSet<>();
        for (int i=0; i<Math.min(10001,array.length()); i++) {
            JSONObject row = array.optJSONObject(i);
            if (row == null) continue;
            String href=row.optString("path"), title=row.optString("title"), subtitle=row.optString("subtitle");
            if (row.optBoolean("playAll")) title=Texts.t(title);
            if (!path(href) || title.trim().isEmpty()) continue;
            boolean playAll=row.optBoolean("playAll") && !isTrack(href);
            String id=(playAll ? PLAY : PREFIX)+href;
            if (!seen.add(id)) continue;
            result.add(styledItem(id, title.substring(0,Math.min(title.length(),200)),
                subtitle.substring(0,Math.min(subtitle.length(),200)), playAll || isTrack(href),row.optString("artwork"),row.optString("group"),row));
        }
        return result;
    }

    private final FyApp app;
    private final Handler ui=new Handler(Looper.getMainLooper());
    private WebExtension.Port port;
    private boolean ready, pollSeen;
    private String portDocument="",portRoute="";
    private int sequence, cancelled;
    private int shuffle=-1, repeat=-1;
    int shuffleMode(){return shuffle;}
    int repeatMode(){return repeat;}
    private void updateModes(JSONObject data){
        JSONObject modes=data.optJSONObject("modes");
        if(modes==null)return;
        int nextShuffle=modes.optInt("shuffle",-1), nextRepeat=modes.optInt("repeat",-1);
        if(nextShuffle<0||nextShuffle>2)nextShuffle=-1;
        if(nextRepeat<0||nextRepeat>2)nextRepeat=-1;
        if(nextShuffle<0)nextShuffle=shuffle;
        if(nextRepeat<0)nextRepeat=repeat;
        if(nextShuffle!=shuffle||nextRepeat!=repeat){
            if(shuffle>=0&&nextShuffle!=shuffle)CarMediaService.orderChanged();
            shuffle=nextShuffle;repeat=nextRepeat;
            if(CarMediaService.connected())PlaybackService.refresh();
        }
    }
    private static final int MAX_WAITING=10;
    private Pending pending;
    private static final class Pending {
        final JSONObject message;
        final Consumer<JSONObject> callback;
        long startedAt, sentAt, firstSentAt;
        int redirects;
        boolean interactiveBrowse, recovered;
        String document="";
        String expectedRoute="";
        String previousDocument="";
        Pending(JSONObject message,Consumer<JSONObject> callback){this.message=message;this.callback=callback;}
    }
    CarBrowseBridge(FyApp app){this.app=app;}

    private void runNext() {
        if(pending!=null||waiting.isEmpty()||app.closing||
            // Without a car, only a widget asks: to start the music.
            !CarMediaService.connected()&&!"resume".equals(waiting.peekFirst().message.optString("action")))return;
        Pending request=waiting.removeFirst();
        pending=request;
        request.startedAt=SystemClock.elapsedRealtime();
        try{request.message.put("id",++sequence);}catch(Exception impossible){}
        // Allow the cold browser and extension handshake its own budget. The
        // actual catalog execution deadline starts only when a request is sent.
        boolean mode=isMode(request);
        ui.postDelayed(()->{if(pending==request && request.firstSentAt==0)cancel("WARNING no answer: the page never took it");},mode?12_000L:50_000L);
        try{app.ensureBrowser("resume".equals(request.message.optString("action")));flush();}catch(RuntimeException error){cancel("ERROR "+error);}
        if(mode) {
            ui.postDelayed(()->{
                if(pending==request&&!request.recovered){
                    request.recovered=true;
                    try{app.refreshCarSurface();flush();}
                    catch(RuntimeException error){cancel("ERROR "+error);}
                }
            },7_000L);
        } else if(isBrowse(request)||"resume".equals(request.message.optString("action"))) {
            watchForStalledLoad(request,12_000L);
        }
    }
    /** What was asked of the page, without saying which list, song or search. */
    private static String kind(Pending request){
        String action=request.message.optString("action"),target=request.message.optString("target");
        if(action.startsWith("search")||target.isEmpty())return action;
        String[] parts=target.split("/");
        String first=target.startsWith("/")?parts.length>1?parts[1]:"home":isSection(target)?target:"";
        return action+" "+(first.matches("[a-zA-Z:-]{1,30}")?first:"other");
    }
    private boolean isMode(Pending request) {
        String action=request.message.optString("action");
        return "shuffle".equals(action)||"repeat".equals(action);
    }
    private boolean startsMusic(Pending request){
        String action=request.message.optString("action");
        return "play".equals(action)||"playList".equals(action)||"search".equals(action);
    }
    private boolean isCatalogRead(Pending request){
        String action=request.message.optString("action");
        return isBrowse(request)||"browsePage".equals(action);
    }
    private boolean isBrowse(Pending request) {
        String action=request.message.optString("action");
        return "browse".equals(action)||"searchBrowse".equals(action);
    }
    private void watchForStalledLoad(Pending request,long delay) {
        String expected=request.expectedRoute;
        ui.postDelayed(()->{
            if(pending!=request||request.sentAt!=0||request.recovered||
                !expected.equals(request.expectedRoute)||app.playing)return;
            request.recovered=true;
            EventLog.w("OnlyFyCar", "The page did not take "+kind(request)+", loading it again");
            ready=false;
            request.previousDocument=request.document.isEmpty()?portDocument:request.document;
            try{
                // The browser itself is still starting: look again, or nothing would help this request later.
                if(!app.recoverCarBrowser(expected)&&!app.navigationStarted&&!app.closing){
                    request.recovered=false;
                    watchForStalledLoad(request,8_000L);
                }
            }catch(RuntimeException error){cancel("ERROR "+error);}
        },delay);
    }
    private void markSent(Pending request,String document) {
        request.document=document;
        request.sentAt=SystemClock.elapsedRealtime();
        if(request.firstSentAt==0){
            request.firstSentAt=request.sentAt;
            long budget=isMode(request)?12_000L:"resume".equals(request.message.optString("action"))&&!request.message.optBoolean("patient")?45_000L:65_000L;
            ui.postDelayed(()->{if(pending==request)cancel("WARNING no answer in time");},budget);
        }
    }
    void request(String action,String target,Consumer<JSONObject> callback){requestInternal(action,target,callback,false);}
    /** The first songs of a list: no more than it opens with. */
    void requestList(String target,int tracks,Consumer<JSONObject> callback){
        requestInternal("browse",target,callback,false,null,null,false,tracks);
    }
    void requestFromList(String action,String target,String source,boolean shuffle,Consumer<JSONObject> callback){
        requestInternal(action,target,callback,false,source,null,shuffle);
    }
    void requestNextPage(String target,JSONObject cursor,Consumer<JSONObject> callback){
        requestNextPage(target,cursor,CatalogPagination.DEFAULT_BATCH,callback);
    }
    void requestNextPage(String target,JSONObject cursor,int tracks,Consumer<JSONObject> callback){
        requestInternal("browsePage",target,callback,true,target,cursor,false,tracks);
    }
    void requestLibraryPage(String target,JSONObject cursor,Consumer<JSONObject> callback){
        requestInternal("browsePage",target,callback,false,target,cursor);
    }
    private void requestInternal(String action,String target,Consumer<JSONObject> callback,boolean interactiveBrowse){
        requestInternal(action,target,callback,interactiveBrowse,null,null);
    }
    private void requestInternal(String action,String target,Consumer<JSONObject> callback,boolean interactiveBrowse,String preferredSource,JSONObject cursor){
        requestInternal(action,target,callback,interactiveBrowse,preferredSource,cursor,false);
    }
    private void requestInternal(String action,String target,Consumer<JSONObject> callback,boolean interactiveBrowse,String preferredSource,JSONObject cursor,boolean shuffle){
        requestInternal(action,target,callback,interactiveBrowse,preferredSource,cursor,shuffle,CatalogPagination.DEFAULT_BATCH);
    }
    private void requestInternal(String action,String target,Consumer<JSONObject> callback,boolean interactiveBrowse,String preferredSource,JSONObject cursor,boolean shuffle,int tracks){
        if(app.closing||waiting.size()>=MAX_WAITING||target==null||
            !((("browse".equals(action)||"browsePage".equals(action))&&(isSection(target)||path(target)))||
              (("searchBrowse".equals(action)||"search".equals(action))&&target.length()<=200)||
              (("play".equals(action)||"playList".equals(action))&&path(target))||"shuffle".equals(action)||"repeat".equals(action))){callback.accept(null);return;}
        try{
            JSONObject message=new JSONObject().put("id",++sequence).put("action",action).put("target",target);
            if("playList".equals(action))message.put("shuffle",shuffle);
            if(cursor!=null){
                message.put("cursorScroll",cursor.optInt("scroll"));
                message.put("cursorSkip",cursor.optInt("skip"));
            }
            if(target.startsWith("/onlyfy-local/")||"play".equals(action)||("browse".equals(action)&&path(target))){
                String resolved=resolvedPaths.get(target);
                if(resolved!=null)message.put("resolvedRoute",resolved);
                List<Map<String,JSONObject>> sources=new ArrayList<>();
                if(preferredSource!=null&&actionResults.containsKey(preferredSource))sources.add(actionResults.get(preferredSource));
                sources.addAll(actionResults.values());
                for(Map<String,JSONObject> cached:sources){
                    JSONObject row=cached.get(PREFIX+target);
                    if(row==null)row=cached.get(PLAY+target);
                    if(row!=null){message.put("entry",row);break;}
                }
            }
            MainActivity phone=app.activity.get();
            message.put("allowScroll",phone==null || !phone.isPhoneVisible());
            if(interactiveBrowse)message.put("refresh",true);
            if("browse".equals(action)||"browsePage".equals(action))
                message.put("trackBatchSize",Math.max(1,Math.min(tracks,CatalogPagination.MAX_BATCH)));
            Pending request=new Pending(message,callback);request.interactiveBrowse=interactiveBrowse;
            if("play".equals(action)||"playList".equals(action)||"search".equals(action)||"shuffle".equals(action)||"repeat".equals(action)){
                if(startsMusic(request)){
                    // The last tap wins, also over a song that is still being started.
                    for(Pending old:new ArrayList<>(waiting))
                        if(startsMusic(old)&&waiting.remove(old))old.callback.accept(null);
                }
                if(pending!=null&&(pending.interactiveBrowse||startsMusic(request)&&startsMusic(pending)))cancel();
                // While music plays the queue or another page may be read for a long time.
                else if(pending!=null&&startsMusic(request)&&isCatalogRead(pending))yieldRead();
                waiting.addFirst(request);
            }else waiting.addLast(request);
            runNext();
        }catch(Exception e){callback.accept(null);}
    }
    void clearCatalog(){
        actionResults.clear();resolvedPaths.clear();
        // What a widget asked for has nothing to do with the car.
        List<Pending> dropped=new ArrayList<>();
        for(Pending request:waiting)if(!app.backgroundRequested||!"resume".equals(request.message.optString("action")))dropped.add(request);
        waiting.removeAll(dropped);
        for(Pending request:dropped)request.callback.accept(null);
        if(pending!=null&&pending.interactiveBrowse)cancel();
    }
    /** Patient: the app was closed, and nobody waits for lists. Restart: the page says it plays, but nothing is heard. */
    void resume(boolean patient,boolean restart,Consumer<JSONObject> callback) {
        if(app.closing || waiting.size()>=MAX_WAITING || (pending!=null&&"resume".equals(pending.message.optString("action"))) ||
            waiting.stream().anyMatch(request->"resume".equals(request.message.optString("action")))){
            callback.accept(null);return;
        }
        try {
            JSONObject message=new JSONObject().put("action","resume").put("patient",patient).put("restart",restart);
            waiting.addFirst(new Pending(message,callback));
            if(pending!=null&&pending.interactiveBrowse)cancel();
            runNext();
        } catch(org.json.JSONException error){callback.accept(null);}
    }
    void toggleMode(String mode,Consumer<JSONObject> callback) {
        if(app.closing||!CarMediaService.connected()||waiting.size()>=MAX_WAITING+2||
            (!"shuffle".equals(mode)&&!"repeat".equals(mode))){callback.accept(null);return;}
        try{
            Pending toggle=new Pending(new JSONObject().put("action",mode).put("target",""),callback);
            if(pending!=null&&isCatalogRead(pending)&&pending.expectedRoute.isEmpty()){
                // A background catalog read may be waiting for rows. Yield to
                // the transport control, then restart that read with a fresh ID.
                yieldRead();
            }
            ArrayDeque<Pending> modes=new ArrayDeque<>();
            while(!waiting.isEmpty()&&isMode(waiting.peekFirst()))modes.addLast(waiting.removeFirst());
            waiting.addFirst(toggle);
            while(!modes.isEmpty())waiting.addFirst(modes.removeLast());
            runNext();
        }catch(org.json.JSONException error){callback.accept(null);}
    }
    private void yieldRead() throws org.json.JSONException {
        Pending read=pending;
        Pending restarted=new Pending(new JSONObject(read.message.toString()),read.callback);
        restarted.interactiveBrowse=read.interactiveBrowse;
        pending=null;
        cancelled=read.message.optInt("id");
        if(port!=null)try{port.postMessage(wireMessage(cancellation()));}catch(RuntimeException ignored){}
        waiting.addFirst(restarted);
    }
    /** The page the car shows now is read before the ones that were left. Playing a song still comes first. */
    void prefer(String target) {
        if(pending!=null&&isCatalogRead(pending)&&target.equals(pending.message.optString("target")))return;
        Pending wanted=null;
        for(Pending request:waiting)if(isCatalogRead(request)&&target.equals(request.message.optString("target"))){wanted=request;break;}
        if(wanted==null)return;
        try{
            // A car that asks for all tabs at once gets them in its own order.
            if(pending!=null&&isCatalogRead(pending)&&pending.expectedRoute.isEmpty()&&
                SystemClock.elapsedRealtime()-pending.startedAt>=1000L)yieldRead();
        }catch(org.json.JSONException error){return;}
        waiting.remove(wanted);
        ArrayDeque<Pending> controls=new ArrayDeque<>();
        while(!waiting.isEmpty()&&!isCatalogRead(waiting.peekFirst()))controls.addLast(waiting.removeFirst());
        waiting.addFirst(wanted);
        while(!controls.isEmpty())waiting.addFirst(controls.removeLast());
        runNext();
    }
    /** Drops a car search whose text has changed since. */
    void cancelSearch() {
        for(Pending request:new ArrayList<>(waiting))
            if("searchBrowse".equals(request.message.optString("action"))&&waiting.remove(request))request.callback.accept(null);
        if(pending!=null&&"searchBrowse".equals(pending.message.optString("action")))cancel();
    }
    // Gecko native callbacks accept a flat JSON object reliably. Nested context
    // and pagination objects must cross the callback as a serialized payload.
    private JSONObject wireMessage(JSONObject message) {
        if(message==null)return null;
        try{return new JSONObject().put("payload",message.toString());}
        catch(org.json.JSONException impossible){return null;}
    }
    private JSONObject cancellation() {
        try{return new JSONObject().put("action","cancel").put("id",cancelled);}
        catch(Exception impossible){return null;}
    }
    void cancelResume() {
        dropWaitingResume();
        if(pending!=null&&"resume".equals(pending.message.optString("action")))cancel();
    }
    void dropWaitingResume() {
        for(Pending request:new ArrayList<>(waiting)){
            if("resume".equals(request.message.optString("action"))&&waiting.remove(request))
                ui.post(()->request.callback.accept(null));
        }
    }

    void cancel() { cancel("stopped for something newer"); }
    private void cancel(String why) {
        if(pending==null)return;
        EventLog.add("Page",kind(pending)+" "+why+", after "+(SystemClock.elapsedRealtime()-pending.startedAt)/100/10.0+" s");
        Pending old=pending;cancelled=old.message.optInt("id");pending=null;
        if(port!=null)try{port.postMessage(wireMessage(cancellation()));}catch(RuntimeException ignored){}
        old.callback.accept(null);ui.post(this::runNext);
    }
    private boolean trusted(WebExtension.MessageSender sender) {
        Uri uri=Uri.parse(sender.url==null?"":sender.url);
        return sender.session==app.session && sender.isTopLevel() &&
            (("https".equals(uri.getScheme())&&"open.spotify.com".equals(uri.getHost()))||app.isCarFixture(uri));
    }
    private static boolean allowedRoute(String route) {
        return realPath(route);
    }
    private static boolean sameRoute(String first,String second){return Uri.decode(first).equals(Uri.decode(second));}
    private String route(WebExtension.Port from) {
        String path=Uri.parse(from.sender.url==null?"":from.sender.url).getPath();
        return path==null?"":path.replaceFirst("^/intl-[a-zA-Z-]+(?=/)","");
    }
    @Override public void onConnect(WebExtension.Port incoming) {
        if(!trusted(incoming.sender)){incoming.disconnect();return;}
        port=incoming;ready=false;incoming.setDelegate(this);
        portDocument="";portRoute=route(incoming);
        if(pending!=null)pending.sentAt=0;
    }
    private void flush() {
        if(!ready||port==null||pending==null||pending.sentAt!=0)return;
        if(!pending.previousDocument.isEmpty()&&pending.previousDocument.equals(portDocument))return;
        if(!pending.expectedRoute.isEmpty()&&!sameRoute(pending.expectedRoute,portRoute))return;
        if(isMode(pending)&&!pending.document.isEmpty()&&!pending.document.equals(portDocument))return;
        try{
            port.postMessage(wireMessage(pending.message));markSent(pending,portDocument);
            if(app.carFixtureOrigin!=null)android.util.Log.i("OnlyFyCarTest","Sending "+pending.message.optString("action")+" on port");
        }
        catch(RuntimeException ignored){pending.sentAt=0;}
    }
    @Override public void onPortMessage(Object msg,WebExtension.Port from) {
        if(from!=port||!(msg instanceof JSONObject))return;
        JSONObject data=(JSONObject)msg;
        if(data.optBoolean("ready")){
            portDocument=data.optString("documentId");
            portRoute=data.optString("route",route(from));
            if(pending==null||!isMode(pending))updateModes(data);
            ready=true;flush();CarMediaService.bridgeReady();return;
        }
        response(data);
    }
    private void response(JSONObject data) {
        Pending request=pending;
        if(request==null||data.optInt("id",-1)!=request.message.optInt("id")||
            !request.document.isEmpty()&&!request.document.equals(data.optString("documentId")))return;
        if (app.isCarFixture(Uri.parse(app.carFixtureOrigin==null?"":app.carFixtureOrigin))) {
            JSONArray rows=data.optJSONArray("items");
            android.util.Log.i("OnlyFyCarTest","Catalog "+request.message.optString("action")+" "+request.message.optString("target")+" ok="+data.optBoolean("ok")+" redirect="+data.optString("redirect")+" rows="+(rows==null?"none":rows.toString()));
        }
        String redirect=data.optString("redirect");
        String action=request.message.optString("action");
        String target=request.message.optString("target");
        // Loading the page again to show a list would stop the music.
        if(app.playing&&isCatalogRead(request))redirect="";
        if(!redirect.isEmpty() && allowedRoute(redirect)&&request.redirects++<2){
            request.expectedRoute=redirect;request.sentAt=0;ready=false;
            request.previousDocument=data.optString("documentId");
            if(request.message.optString("target").startsWith("/onlyfy-local/")&&path(redirect)){
                try{request.message.put("resolvedRoute",redirect);
                    resolvedPaths.put(request.message.optString("target"),redirect);
                    if(resolvedPaths.size()>300)resolvedPaths.remove(resolvedPaths.keySet().iterator().next());
                }catch(org.json.JSONException ignored){}
            }
            try{request.message.put("id",++sequence);}catch(Exception impossible){}
            app.openSpotifyLink("https://open.spotify.com"+redirect);
            if(isBrowse(request))watchForStalledLoad(request,16_000L);
            return;
        }
        pending=null;updateModes(data);
        JSONArray found=data.optJSONArray("items");
        EventLog.add("Page",kind(request)+(data.optBoolean("ok")?" ok":" FAILED")+(found==null?"":", "+found.length()+" rows")+
            (data.optString("reason").isEmpty()?"":", "+data.optString("reason"))+", "+(SystemClock.elapsedRealtime()-request.startedAt)/100/10.0+" s");
        if(("browse".equals(action)||"browsePage".equals(action)||"searchBrowse".equals(action)) && data.optBoolean("ok")){
            boolean append="browsePage".equals(action)&&request.interactiveBrowse;
            if(!append)actionResults.remove(target);
            Map<String,JSONObject> cached=actionResults.computeIfAbsent(target,key->new LinkedHashMap<>());
            JSONArray rows=data.optJSONArray("items");
            if(rows!=null)for(int i=0;i<rows.length()&&cached.size()<10001;i++){
                JSONObject row=rows.optJSONObject(i);
                if(row!=null)cached.putIfAbsent((row.optBoolean("playAll")?PLAY:PREFIX)+row.optString("path"),row);
            }
            if(target.startsWith("/onlyfy-local/")){
                JSONObject first=rows==null?null:rows.optJSONObject(0);
                if(first!=null&&first.optBoolean("playAll")&&realPath(first.optString("path"))){
                    resolvedPaths.put(target,first.optString("path"));
                    if(resolvedPaths.size()>300)resolvedPaths.remove(resolvedPaths.keySet().iterator().next());
                }
            }
            while(actionResults.size()>35)actionResults.remove(actionResults.keySet().iterator().next());
        }
        request.callback.accept(data);ui.post(this::runNext);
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
        if("forYou".equals(data.optString("type"))){
            boolean home=CarForYou.save(app,"home",data.optJSONArray("home")), library=CarForYou.save(app,"library",data.optJSONArray("library"));
            if(home||library)CarMediaService.forYouChanged();
            return GeckoResult.fromValue(null);
        }
        if(!"poll".equals(data.optString("type")))return GeckoResult.fromValue(null);
        if(cancelled!=0 && data.optInt("busyId",-1)==cancelled)return pollReply(cancellation());
        MainActivity phone=app.activity.get();
        if(pendingPhoneLayout!=0&&phone!=null&&phone.isPhoneVisible()){
            if(data.optInt("phoneLayoutRevision")==pendingPhoneLayout)pendingPhoneLayout=0;
            else try{
                return pollReply(new JSONObject().put("phoneLayoutRevision",pendingPhoneLayout)
                    .put("mobileLayout",app.savedMobileLayout()).put("pollDelay",450));
            }catch(org.json.JSONException ignored){}
        }
        if(!pollSeen){pollSeen=true;
            if(app.carFixtureOrigin!=null)android.util.Log.i("OnlyFyCarTest","Received first browser poll");
            CarMediaService.bridgeReady();
        }
        // Keep a pending toggle atomic. The actual result updates the icon;
        // unsolicited poll snapshots cannot publish a halfway-complete toggle.
        if(pending==null||!isMode(pending))updateModes(data);
        Pending request=pending;
        if(request==null || !request.previousDocument.isEmpty()&&request.previousDocument.equals(data.optString("documentId")) ||
            !request.expectedRoute.isEmpty()&&!sameRoute(request.expectedRoute,data.optString("route")))return idlePoll();
        if(isMode(request)&&!request.document.isEmpty()&&!request.document.equals(data.optString("documentId")))return idlePoll();
        long now=SystemClock.elapsedRealtime();
        if(request.sentAt==0||(!data.optBoolean("busy")&&now-request.sentAt>1200)){
            markSent(request,data.optString("documentId"));
            if(app.carFixtureOrigin!=null)android.util.Log.i("OnlyFyCarTest","Sending "+request.message.optString("action")+" id="+request.message.optInt("id"));
            return pollReply(request.message);
        }
        return idlePoll();
    }
    private GeckoResult<Object> idlePoll(){
        try{return pollReply(new JSONObject().put("pollDelay",app.carRequested||pending!=null?(pending!=null?250:ready&&port!=null?1000:550):2500));}
        catch(org.json.JSONException ignored){return GeckoResult.fromValue(null);}
    }
    private GeckoResult<Object> pollReply(JSONObject reply) {
        return GeckoResult.fromValue(reply == null ? null : reply.toString());
    }
    void browserClosed() {
        port=null;ready=false;pollSeen=false;
        if(pending!=null){
            pending.previousDocument=pending.document;
            pending.sentAt=0;
        }
    }

    @Override public void onDisconnect(WebExtension.Port from) {
        if(from!=port)return;
        port=null;ready=false;pollSeen=false;
        if(pending!=null){
            pending.sentAt=0;
            if(isBrowse(pending))watchForStalledLoad(pending,10_000L);
        }
    }
}


