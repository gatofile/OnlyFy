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
import androidx.media.utils.MediaConstants;

import java.util.Collections;
import java.util.List;
import org.json.JSONObject;

/** Android Auto's native discovery/browse endpoint. Never launches a phone Activity. */
public final class CarMediaService extends MediaBrowserServiceCompat {
    static final String ROOT = "onlyfy:root";
    static final String CURRENT = "onlyfy:current";
    private static CarMediaService instance;
    private FyApp app;
    private boolean bound;
    private static final String RETRY="onlyfy:retry:";
    private static final long RESPONSE_BUDGET_MS=7_000L, LIST_AGE_MS=120_000L;
    static final String LIST="onlyfy:list:", LETTERS="onlyfy:letters:", LETTER="onlyfy:letter:", SHUFFLE="onlyfy:shuffle:";
    // Some rows of the 320 that a list may have are left for its buttons.
    private static final int MAX_ROWS=300, MAX_LISTS=6, READ_AT_ONCE=100;
    // Two rows of tiles, so that no letter has to be scrolled to. A place with more
    // songs than this asks for the letter first.
    private static final int LETTER_TILES=6, LETTER_SONGS=20;
    private final java.util.Map<String,SongList> songLists=new java.util.LinkedHashMap<>();
    /** Rows whose list was just read again for them. */
    private final java.util.Set<String> reread=new java.util.HashSet<>();
    private String openList="";
    private final android.os.Handler handler=new android.os.Handler(android.os.Looper.getMainLooper());
    private final java.util.Map<String,java.util.List<BrowseReply>> waitingReplies=new java.util.HashMap<>();
    private final class BrowseReply {
        final String parent;
        final Result<List<MediaBrowserCompat.MediaItem>> result;
        boolean sent;
        final Runnable timeout=()->timeoutReply(this);
        BrowseReply(String parent,Result<List<MediaBrowserCompat.MediaItem>> result){
            this.parent=parent;this.result=result;
        }
    }
    private final java.util.Set<String> loading=new java.util.HashSet<>();
    private final java.util.Set<String> requested=new java.util.HashSet<>();
    private final java.util.Set<String> failed=new java.util.HashSet<>();
    private final java.util.Set<String> coldRetried=new java.util.HashSet<>();
    private final java.util.Set<String> awaitingLateReply=new java.util.HashSet<>();
    private final java.util.Map<String,java.util.List<MediaBrowser.MediaItem>> lateReplies=new java.util.HashMap<>();
    private final ServiceConnection connection = new ServiceConnection() {
        @Override public void onServiceConnected(ComponentName name, IBinder binder) {
            if (getSessionToken() == null && binder instanceof PlaybackService.LocalBinder) {
                setSessionToken(((PlaybackService.LocalBinder) binder).token());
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
            // Android Auto shows four tabs. A fifth item, whatever it is, turns the
            // last tab into "More" and hides the queue in there.
            List<MediaBrowser.MediaItem> items = new java.util.ArrayList<>();
            items.add(tab("home", "Home", R.drawable.ic_car_home));
            items.add(tab("library", "Library", R.drawable.ic_car_library));
            items.add(tab("search", "Search", R.drawable.ic_car_search));
            items.add(tab("queue", "Queue", R.drawable.ic_car_queue));
            result.sendResult(compat(items)); return;
        }
        String actual=parentId.startsWith(RETRY)?parentId.substring(RETRY.length()):parentId;
        String target = browseTarget(actual);
        if (!CarBrowseBridge.isSection(target) && !CarBrowseBridge.path(target)) {
            result.sendResult(null); return;
        }
        if(CarBrowseBridge.isSongList(target))openList=actual;
        requested.add(actual);
        if(parentId.startsWith(RETRY))requested.add(parentId);
        List<MediaBrowser.MediaItem> late=lateReplies.remove(parentId);
        if(late!=null){
            result.sendResult(compat(late));
            return;
        }
        result.detach();
        BrowseReply reply=new BrowseReply(parentId,result);
        waitingReplies.computeIfAbsent(actual,key->new java.util.ArrayList<>()).add(reply);
        handler.postDelayed(reply.timeout,RESPONSE_BUDGET_MS);
        fetch(actual,target);
    }

    private List<MediaBrowser.MediaItem> displayRows(String parent,List<MediaBrowser.MediaItem> items) {
        if(!items.isEmpty())return items.subList(0,Math.min(items.size(),320));
        String title=Texts.t(loading.contains(parent)?"Still loading — refresh":
            failed.contains(parent)?"Tap to retry":"No music found — refresh");
        return Collections.singletonList(CarBrowseBridge.item(RETRY+parent,title,
            failed.contains(parent)?Texts.t("Check connection or sign in on phone"):"",false));
    }

    static String browseTarget(String parent) {
        if(parent.startsWith(LIST)||parent.startsWith(LETTERS)||parent.startsWith(LETTER))
            return parent.substring(parent.indexOf('/'));
        if(parent.startsWith(CarBrowseBridge.SECTION)){
            String section=parent.substring(CarBrowseBridge.SECTION.length());
            if(section.matches("(library|playlists|artists):[0-9]{1,8}:[0-9]{1,5}"))return section.substring(0,section.indexOf(':'));
            return section;
        }
        return parent.startsWith(CarBrowseBridge.PREFIX)?parent.substring(CarBrowseBridge.PREFIX.length()):"";
    }

    private static JSONObject libraryCursor(String parent,String target) {
        if(!CarBrowseBridge.isLibraryList(target))return null;
        String suffix=parent.substring((CarBrowseBridge.SECTION+target).length());
        if(suffix.isEmpty())return null;
        String[] parts=suffix.substring(1).split(":");
        try{return new JSONObject().put("scroll",Integer.parseInt(parts[0])).put("skip",Integer.parseInt(parts[1]));}
        catch(org.json.JSONException|IllegalArgumentException|IndexOutOfBoundsException error){return null;}
    }

    private static String actualParent(String parent) {
        return parent.startsWith(RETRY)?parent.substring(RETRY.length()):parent;
    }

    private void timeoutReply(BrowseReply reply) {
        if(reply.sent)return;
        String actual=actualParent(reply.parent);
        awaitingLateReply.add(reply.parent);
        finishReply(reply,displayRows(actual,Collections.emptyList()));
    }

    private void finishReply(BrowseReply reply,List<MediaBrowser.MediaItem> items) {
        if(reply.sent)return;
        reply.sent=true;
        handler.removeCallbacks(reply.timeout);
        String actual=actualParent(reply.parent);
        java.util.List<BrowseReply> pending=waitingReplies.get(actual);
        if(pending!=null) {
            pending.remove(reply);
            if(pending.isEmpty())waitingReplies.remove(actual);
        }
        reply.result.sendResult(compat(items));
    }

    private void finishReplies(String parent,List<MediaBrowser.MediaItem> items) {
        java.util.List<BrowseReply> pending=waitingReplies.get(parent);
        if(pending!=null)for(BrowseReply reply:new java.util.ArrayList<>(pending))finishReply(reply,items);
    }

    private void fetch(String parent,String target) {
        if (!loading.add(parent)) return;
        if(CarBrowseBridge.isSongList(target)){
            readSongs(parent,target,0);
            return;
        }
        JSONObject cursor=libraryCursor(parent,target);
        java.util.function.Consumer<JSONObject> receive=response -> {
            boolean partial=response!=null && response.optBoolean("partial");
            if(partial || instance!=this)return;
            boolean ok=response!=null && response.optBoolean("ok");
            List<MediaBrowser.MediaItem> entries=ok?CarBrowseBridge.items(response):Collections.emptyList();
            JSONObject next=ok?response.optJSONObject("nextCursor"):null;
            if(next!=null&&CarBrowseBridge.isLibraryList(target)&&!next.toString().equals(String.valueOf(cursor))){
                String id=CarBrowseBridge.SECTION+target+":"+next.optInt("scroll")+":"+next.optInt("skip");
                entries.add(CarBrowseBridge.item(id,Texts.t("More library items"),"",false));
            }
            deliver(parent,target,ok,entries);
        };
        if(cursor==null)app.carBrowse.request("browse",target,receive);
        else app.carBrowse.requestLibraryPage(target,cursor,receive);
    }

    private void deliver(String parent,String target,boolean ok,List<MediaBrowser.MediaItem> entries) {
        loading.remove(parent);
        if(ok) {
            failed.remove(parent);
            coldRetried.remove(parent);
        } else {
            failed.add(parent);
            if(coldRetried.add(parent)){
                handler.postDelayed(()->{if(instance==this && failed.contains(parent))fetch(parent,target);},1200L);
            }
        }
        List<MediaBrowser.MediaItem> items=displayRows(parent,entries);
        finishReplies(parent,items);
        if(!ok){
            awaitingLateReply.add(parent);
            return;
        }
        for(String listener:new String[]{parent,RETRY+parent}){
            if(!awaitingLateReply.remove(listener))continue;
            // Deliver a delayed response to the host once. Normal visits always fetch again.
            lateReplies.put(listener,items);
            handler.postDelayed(()->lateReplies.remove(listener,items),2500L);
            notifyChildrenChanged(listener);
        }
    }

    /** What was read so far of a playlist, an album or an artist's songs. */
    private static final class SongList {
        final java.util.LinkedHashMap<String,MediaBrowser.MediaItem> songs=new java.util.LinkedHashMap<>();
        final long read=android.os.SystemClock.elapsedRealtime();
        boolean playable;
        JSONObject cursor;
        void add(JSONObject response) {
            for(MediaBrowser.MediaItem item:CarBrowseBridge.items(response)){
                if(item.getMediaId().startsWith(CarBrowseBridge.PLAY))playable=true;
                else songs.putIfAbsent(item.getMediaId(),item);
            }
            JSONObject next=response.optBoolean("complete")?null:response.optJSONObject("nextCursor");
            // The same place again means that nothing more is coming.
            cursor=next!=null&&!next.toString().equals(String.valueOf(cursor))?next:null;
        }
    }

    private boolean usable(SongList list,boolean first) {
        if(list.songs.isEmpty()||first&&android.os.SystemClock.elapsedRealtime()-list.read>LIST_AGE_MS)return false;
        java.util.List<String> ids=new java.util.ArrayList<>(list.songs.keySet());
        return app.carBrowse.knownItem(ids.get(0))!=null&&app.carBrowse.knownItem(ids.get(ids.size()-1))!=null;
    }

    private int listSize() { return Math.min(app.carListSize(),MAX_ROWS); }

    /** Children of a list: a page of songs, its letters, or the songs of one letter. */
    private void readSongs(String parent,String target,int failures) {
        SongList known=songLists.get(target);
        boolean first=parent.startsWith(CarBrowseBridge.PREFIX);
        // Opening a list reads it again after a while, so a changed playlist shows. Songs
        // the bridge no longer knows could be seen but not played.
        if(known==null||!reread.contains(parent)&&!usable(known,first)){
            app.carBrowse.request("browse",target,response->{
                if(response!=null&&response.optBoolean("partial")||instance!=this)return;
                if(response==null||!response.optBoolean("ok")){
                    deliver(parent,target,false,Collections.emptyList());
                    return;
                }
                SongList fresh=new SongList();
                fresh.add(response);
                songLists.remove(target);
                songLists.put(target,fresh);
                while(songLists.size()>MAX_LISTS)songLists.remove(songLists.keySet().iterator().next());
                reread.add(parent);
                readSongs(parent,target,0);
            });
            return;
        }
        int wanted=parent.startsWith(LIST)?number(parent,LIST)+listSize():first?listSize():Integer.MAX_VALUE;
        if(known.cursor==null||known.songs.size()>=wanted){
            reread.remove(parent);
            deliver(parent,target,true,songRows(parent,target,known));
            return;
        }
        if(!parent.equals(openList)){
            // Another list was opened meanwhile. Coming back goes on from here.
            reread.remove(parent);
            loading.remove(parent);
            awaitingLateReply.add(parent);
            finishReplies(parent,displayRows(parent,Collections.emptyList()));
            return;
        }
        JSONObject from=known.cursor;
        int before=known.songs.size();
        app.carBrowse.requestNextPage(target,from,Math.min(READ_AT_ONCE,wanted-before),response->{
            if(instance!=this)return;
            boolean ok=response!=null&&response.optBoolean("ok");
            if(ok&&known.cursor==from)known.add(response);
            if(ok&&(known.cursor==null||known.songs.size()>before))readSongs(parent,target,0);
            else if(failures<2)handler.postDelayed(()->{if(instance==this)readSongs(parent,target,failures+1);},1000L);
            else {
                reread.remove(parent);
                // A page can show the songs it has. Letters would hide the missing ones.
                List<MediaBrowser.MediaItem> rows=wanted==Integer.MAX_VALUE?Collections.emptyList():songRows(parent,target,known);
                deliver(parent,target,!rows.isEmpty(),rows);
            }
        });
    }

    private static int number(String parent,String prefix) {
        String rest=parent.substring(prefix.length());
        return Integer.parseInt(rest.substring(0,rest.indexOf(':')));
    }

    private List<MediaBrowser.MediaItem> songRows(String parent,String target,SongList list) {
        List<MediaBrowser.MediaItem> rows=new java.util.ArrayList<>();
        List<MediaBrowser.MediaItem> songs=new java.util.ArrayList<>(list.songs.values());
        if(parent.startsWith(LETTERS)||parent.startsWith(LETTER)){
            java.util.function.Function<MediaBrowser.MediaItem,String> title=song->String.valueOf(song.getDescription().getTitle());
            boolean all=parent.startsWith(LETTERS);
            int start=all?0:number(parent,LETTER);
            String name=all?"":parent.substring((LETTER+start+":").length(),parent.indexOf(":/")),place=android.net.Uri.decode(name);
            if(!all)songs=SongLetters.within(songs,title,place);
            var letters=SongLetters.groups(songs,title,LETTER_TILES);
            if(all||letters.size()>1&&songs.size()>LETTER_SONGS){
                letters.forEach((letter,found)->rows.add(nav(LETTER+"0:"+android.net.Uri.encode(letter)+":"+target,letter,
                    String.valueOf(found.size()),letterIcon(letter,96),false,true)));
                return grouped(rows,all?Texts.t("Jump to letter"):place);
            }
            List<MediaBrowser.MediaItem> sorted=new java.util.ArrayList<>();
            letters.values().forEach(sorted::addAll);
            addPage(rows,sorted,start,MAX_ROWS,false,from->LETTER+from+":"+name+":"+target);
            return grouped(rows,place);
        }
        int start=parent.startsWith(LIST)?number(parent,LIST):0,size=listSize();
        if(start>0&&start>=songs.size())return rows;
        if(list.playable){
            rows.add(nav(CarBrowseBridge.PLAY+target,Texts.t("Play"),"",icon(R.drawable.ic_play),true,false));
            rows.add(nav(SHUFFLE+target,Texts.t("Shuffle"),"",icon(R.drawable.ic_car_shuffle),true,false));
        }
        if(list.cursor!=null||songs.size()>=SongLetters.FROM)
            rows.add(nav(LETTERS+target,Texts.t("Jump to letter"),"",icon(R.drawable.ic_car_letters),false,false));
        addPage(rows,songs,start,size,list.cursor!=null,from->LIST+from+":"+target);
        return grouped(rows,Texts.t("Songs"));
    }

    /** Rows under a heading, like Home, where Android Auto shows no A to Z strip of its
     * own. That strip only knows the songs of the open page. Not documented, so a try. */
    private static List<MediaBrowser.MediaItem> grouped(List<MediaBrowser.MediaItem> rows,String heading) {
        List<MediaBrowser.MediaItem> out=new java.util.ArrayList<>();
        for(MediaBrowser.MediaItem row:rows){
            MediaDescription from=row.getDescription();
            Bundle extras=from.getExtras()==null?new Bundle():new Bundle(from.getExtras());
            if(!extras.containsKey(MediaConstants.DESCRIPTION_EXTRAS_KEY_CONTENT_STYLE_GROUP_TITLE))
                extras.putString(MediaConstants.DESCRIPTION_EXTRAS_KEY_CONTENT_STYLE_GROUP_TITLE,heading);
            out.add(new MediaBrowser.MediaItem(new MediaDescription.Builder().setMediaId(from.getMediaId()).setTitle(from.getTitle())
                .setSubtitle(from.getSubtitle()).setDescription(from.getDescription()).setIconBitmap(from.getIconBitmap())
                .setIconUri(from.getIconUri()).setMediaUri(from.getMediaUri()).setExtras(extras).build(),row.getFlags()));
        }
        return out;
    }

    private void addPage(List<MediaBrowser.MediaItem> rows,List<MediaBrowser.MediaItem> songs,int start,int size,boolean more,
                         java.util.function.IntFunction<String> page) {
        int end=Math.min(songs.size(),start+size);
        if(start>0)rows.add(nav(page.apply(Math.max(0,start-size)),Texts.t("Previous songs"),"",icon(R.drawable.ic_car_previous_page),false,false));
        rows.addAll(songs.subList(Math.min(start,end),end));
        if(more||end<songs.size())rows.add(nav(page.apply(end),Texts.t("Next songs"),"",icon(R.drawable.ic_car_next_page),false,false));
    }

    private static MediaBrowser.MediaItem nav(String id,String title,String subtitle,android.graphics.Bitmap icon,boolean playable,boolean tile) {
        Bundle extras=new Bundle();
        extras.putInt(MediaConstants.DESCRIPTION_EXTRAS_KEY_CONTENT_STYLE_SINGLE_ITEM,tile?
            MediaConstants.DESCRIPTION_EXTRAS_VALUE_CONTENT_STYLE_GRID_ITEM:MediaConstants.DESCRIPTION_EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM);
        return new MediaBrowser.MediaItem(new MediaDescription.Builder().setMediaId(id).setTitle(title).setSubtitle(subtitle)
            .setIconBitmap(icon).setExtras(extras).build(),playable?MediaBrowser.MediaItem.FLAG_PLAYABLE:MediaBrowser.MediaItem.FLAG_BROWSABLE);
    }

    static android.graphics.Bitmap letterIcon(String letter,int size) {
        android.graphics.Bitmap bitmap=android.graphics.Bitmap.createBitmap(size,size,android.graphics.Bitmap.Config.ARGB_8888);
        android.graphics.Paint paint=new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        paint.setColor(android.graphics.Color.WHITE);
        paint.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        paint.setTextAlign(android.graphics.Paint.Align.CENTER);
        paint.setTextSize(size*.7f);
        float width=paint.measureText(letter);
        if(width>size*.9f)paint.setTextSize(size*.7f*size*.9f/width);
        new android.graphics.Canvas(bitmap).drawText(letter,size/2f,(size-paint.ascent()-paint.descent())/2f,paint);
        return bitmap;
    }

    /** Shuffle in a list: its Play button with shuffle on. */
    static String shuffledList(String mediaId) {
        String path=mediaId!=null&&mediaId.startsWith(SHUFFLE)?mediaId.substring(SHUFFLE.length()):"";
        return CarBrowseBridge.isSongList(path)?path:null;
    }

    static void bridgeReady() {
        if(instance==null) return;
        CarMediaService service=instance;
        for(String parent:new java.util.ArrayList<>(service.requested)) {
            if(parent.startsWith(RETRY) || !service.failed.contains(parent)) continue;
            if(!service.coldRetried.add(parent))continue;
            String target=browseTarget(parent);
            service.fetch(parent,target);
        }
    }

    @Override public void onLoadItem(String itemId, Result<MediaBrowserCompat.MediaItem> result) {
        if (!CURRENT.equals(itemId)) {
            result.sendResult(compat(app.carBrowse.knownItem(itemId))); return;
        }
        MediaDescription.Builder item = new MediaDescription.Builder()
            .setMediaId(CURRENT).setTitle(PlaybackService.hasTrack()?app.title:Texts.t("Play music")).setSubtitle(PlaybackService.hasTrack()?app.artist:Texts.t("Start OnlyFy"));
        if (app.artwork != null) item.setIconBitmap(app.artwork);
        result.sendResult(compat(new MediaBrowser.MediaItem(item.build(), MediaBrowser.MediaItem.FLAG_PLAYABLE)));
    }

    private android.graphics.Bitmap icon(int icon) {
        android.graphics.drawable.Drawable drawable=getDrawable(icon);
        android.graphics.Bitmap bitmap=android.graphics.Bitmap.createBitmap(96,96,android.graphics.Bitmap.Config.ARGB_8888);
        if(drawable!=null) {
            drawable.setBounds(0,0,96,96);
            drawable.draw(new android.graphics.Canvas(bitmap));
        }
        return bitmap;
    }

    private MediaBrowser.MediaItem tab(String id,String title,int icon) {
        title=Texts.t(title);
        MediaDescription description=new MediaDescription.Builder()
            .setMediaId(CarBrowseBridge.SECTION+id).setTitle(title).setIconBitmap(icon(icon))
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
        for(String parent:new java.util.ArrayList<>(waitingReplies.keySet()))finishReplies(parent,Collections.emptyList());
        handler.removeCallbacksAndMessages(null);
        if (bound) unbindService(connection);
        super.onDestroy();
    }
}

