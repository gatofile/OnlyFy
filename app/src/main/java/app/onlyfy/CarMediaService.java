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
    static final String FOR_YOU = "onlyfy:suggested";
    /** Its pages in versions 003b and 004b. The Google app can still ask for them. */
    private static final String OLD_FOR_YOU = "onlyfy:foryou";
    private static final long FILL_FOR_YOU_MS=20_000L;
    private static CarMediaService instance;
    private FyApp app;
    private boolean bound;
    private static final String RETRY="onlyfy:retry:";
    private static final long LIST_AGE_MS=120_000L;
    /** Android Auto shows its loading circle until a page is answered. Without internet that must end. */
    private static final long RESPONSE_BUDGET_MS=75_000L;
    private static final int MAX_TRIES=3;
    /** How long the first page may show only the circle while an earlier Home is known. */
    private static final long LAST_HOME_MS=8_000L;
    private static final String HOME=CarBrowseBridge.SECTION+"home";
    private static final String QUEUE=CarBrowseBridge.SECTION+"queue";
    static final String SHUFFLE="onlyfy:shuffle:";
    // Android Auto's letters only know the open page, so a page holds nearly every list whole.
    private static final int MAX_ROWS=10_000, BUTTON_ROWS=3, MAX_LISTS=6, READ_AT_ONCE=100;
    private final java.util.Map<String,SongList> songLists=new java.util.LinkedHashMap<>();
    /** Rows whose list was just read again for them. */
    private final java.util.Set<String> reread=new java.util.HashSet<>();
    private String openList="", openPage="";
    /** Lists left before all their songs were read. */
    private final java.util.Set<String> paused=new java.util.LinkedHashSet<>();
    /** The queue as it was shown last, and the song that played then. */
    private List<MediaBrowser.MediaItem> queueRows=Collections.emptyList();
    private String queueTitle="";
    private boolean queueRefresh, queueChecked;
    private String queueReadFor="";
    private final Runnable queueChanged=this::refreshQueue, fillForYou=this::fillForYou;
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
    private final java.util.Map<String,Integer> tries=new java.util.HashMap<>();
    private final java.util.Set<String> awaitingLateReply=new java.util.HashSet<>();
    private final java.util.Map<String,java.util.List<MediaBrowser.MediaItem>> lateReplies=new java.util.HashMap<>();
    private final ServiceConnection connection = new ServiceConnection() {
        @Override public void onServiceConnected(ComponentName name, IBinder binder) {
            if (getSessionToken() == null && binder instanceof PlaybackService.LocalBinder) {
                setSessionToken(((PlaybackService.LocalBinder) binder).token());
                app.carWatch.start.playerReady();
                EventLog.add("Car", "player ready for the car");
                PlaybackService.refresh();
                if(startBrowser){handler.removeCallbacks(prewarm);handler.post(prewarm);}
            }
        }
        @Override public void onServiceDisconnected(ComponentName name) {}
    };

    @Override public void onCreate() {
        super.onCreate();
        app = (FyApp)getApplication();
        instance = this;
        app.carWatch.start.serviceMade();
        EventLog.add("Car", "car service started");
        // A bound-only playback service exposes a session without initiating
        // network activity, playback, audio focus, or a foreground notification.
        bound = bindService(new Intent(this, PlaybackService.class), connection, Context.BIND_AUTO_CREATE);
        if (!bound) EventLog.w("OnlyFyCar", "The player service did not start for the car");
    }

    // Only for the log: an app reached the car service, which comes before onGetRoot names it.
    @Override public IBinder onBind(Intent intent) { EventLog.add("Car", "an app reaches the car service"); return super.onBind(intent); }
    @Override public boolean onUnbind(Intent intent) { EventLog.add("Car", "every app left the car service"); return super.onUnbind(intent); }

    @Override public BrowserRoot onGetRoot(String clientPackageName, int clientUid, Bundle rootHints) {
        if(!trustedCaller(this,clientPackageName,clientUid)){app.noteCar(clientPackageName,"refused");app.carWatch.start.refused();return null;}
        app.noteCarRequest(clientPackageName,rootHints);
        String root=rootFor(clientPackageName);
        // Prewarm on Android Auto connection, even if the phone UI is closed.
        // Do not start playback or acquire audio focus; only load the browser.
        if("com.google.android.projection.gearhead".equals(clientPackageName)){
            startBrowser=true;
            app.carWatch.start.asked();
            handler.removeCallbacks(prewarm);
            // Starting the browser keeps this thread busy, and Android Auto shows only
            // its circle until it has the session. So the session goes first.
            if(getSessionToken()!=null)handler.post(prewarm);else handler.postDelayed(prewarm,3000L);
        }
        Bundle hints=new Bundle();
        hints.putBoolean("android.media.browse.CONTENT_STYLE_SUPPORTED",true);
        // The search icon with Android Auto's own keyboard. It is on every page or on none.
        hints.putBoolean(MediaConstants.BROWSER_SERVICE_EXTRAS_KEY_SEARCH_SUPPORTED,true);
        hints.putInt(MediaConstants.DESCRIPTION_EXTRAS_KEY_CONTENT_STYLE_BROWSABLE,MediaConstants.DESCRIPTION_EXTRAS_VALUE_CONTENT_STYLE_GRID_ITEM);
        hints.putInt(MediaConstants.DESCRIPTION_EXTRAS_KEY_CONTENT_STYLE_PLAYABLE,MediaConstants.DESCRIPTION_EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM);
        if(FOR_YOU.equals(root))hints.putBoolean(BrowserRoot.EXTRA_SUGGESTED,true);
        return new BrowserRoot(root,hints);
    }

    private boolean startBrowser;
    private final Runnable prewarm=this::prewarm;
    private void prewarm() {
        startBrowser=false;
        if(instance!=this)return;
        if(app.closing)EventLog.w("OnlyFyCar", "OnlyFy is still closing, so the browser does not start");
        else try{app.ensureCarDisplay();}catch(RuntimeException error){EventLog.w("OnlyFyCar", "Browser prewarm",error);}
        handler.removeCallbacks(fillForYou);handler.postDelayed(fillForYou,FILL_FOR_YOU_MS);
    }

    /**
     * "For you" beside the small player is read by the Google app, over its own connection. Android Auto
     * itself always gets the tabs: newer versions can ask for suggestions there as well.
     */
    static String rootFor(String client) {
        return FyApp.GOOGLE_APP.equals(client)?FOR_YOU:ROOT;
    }

    /** Who asks for a page right now. */
    private String caller() {
        try{return getCurrentBrowserInfo().getPackageName();}catch(IllegalStateException|NullPointerException unknown){return null;}
    }
    private void noteGoogle(String what) {
        String caller=caller();
        if(FyApp.GOOGLE_APP.equals(caller))app.noteCar(caller,what);
    }

    static void forYouChanged() {
        if(instance==null)return;
        instance.notifyChildrenChanged(FOR_YOU);
        instance.notifyChildrenChanged(OLD_FOR_YOU);
        instance.notifyChildrenChanged(OLD_FOR_YOU+":list");
    }
    private void remember(String target,JSONObject response) {
        if(CarForYou.save(this,target,response.optJSONArray("items")))forYouChanged();
    }
    private boolean fillingForYou;
    /** Android Auto may show "For you" before anyone opened Home in the car. */
    private void fillForYou() {
        if(instance!=this||app.closing||fillingForYou||CarForYou.saved(this))return;
        // Do not turn the page of someone who uses the phone. Home reports its lists by itself there.
        MainActivity phone=app.activity.get();
        if(phone!=null&&phone.isPhoneVisible())return;
        fillingForYou=true;
        app.carBrowse.request("browse","home",response->{
            fillingForYou=false;
            if(instance==this&&response!=null&&response.optBoolean("ok"))remember("home",response);
        });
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
            // Android Auto shows up to four tabs. A fifth item, whatever it is, would
            // turn the last one into "More".
            List<MediaBrowser.MediaItem> items = new java.util.ArrayList<>();
            items.add(tab("home", "Home", R.drawable.ic_car_home));
            items.add(tab("library", "Library", R.drawable.ic_car_library));
            items.add(tab("queue", "Queue", R.drawable.ic_car_queue));
            String caller=caller();
            if("com.google.android.projection.gearhead".equals(caller))app.carWatch.start.tabs();
            app.noteCar(caller,"asked for the tabs");
            result.sendResult(compat(items)); return;
        }
        if (FOR_YOU.equals(parentId) || parentId.startsWith(OLD_FOR_YOU)) {
            // At once and never empty: the Google app may read this only once and keep what it got.
            List<MediaBrowser.MediaItem> rows=CarForYou.rows(this);
            app.noteCar(caller(),"asked for For you: got "+rows.size()+" lists, "+CarForYou.count(this)+" of the user");
            result.sendResult(compat(rows));
            handler.post(this::fillForYou);
            return;
        }
        noteGoogle("asked for another page");
        String actual=parentId.startsWith(RETRY)?parentId.substring(RETRY.length()):parentId;
        String target = browseTarget(actual);
        if (!CarBrowseBridge.isSection(target) && !CarBrowseBridge.path(target)) {
            result.sendResult(null); return;
        }
        if(CarBrowseBridge.isSongList(target))openList=actual;
        // Android Auto can keep the queue open behind another tab. Reading it again there
        // must not push the page on the screen aside.
        boolean behind=QUEUE.equals(actual)&&queueRefresh&&!QUEUE.equals(openPage);
        if(!behind)openPage=actual;
        // A visit reads the queue anyway.
        if(QUEUE.equals(actual)&&!queueRefresh)handler.removeCallbacks(queueChanged);
        // Every visit gets all its tries again.
        if(!loading.contains(actual)){tries.remove(actual);coldRetried.remove(actual);}
        requested.add(actual);
        if(parentId.startsWith(RETRY))requested.add(parentId);
        List<MediaBrowser.MediaItem> late=lateReplies.remove(parentId);
        if(late!=null){
            result.sendResult(compat(late));
            return;
        }
        awaitingLateReply.remove(parentId);
        result.detach();
        BrowseReply reply=new BrowseReply(parentId,result);
        waitingReplies.computeIfAbsent(actual,key->new java.util.ArrayList<>()).add(reply);
        handler.postDelayed(reply.timeout,RESPONSE_BUDGET_MS);
        if(HOME.equals(parentId))handler.postDelayed(()->showLastHome(reply),LAST_HOME_MS);
        fetch(actual,target);
        // The page on the screen goes before the ones that were left.
        if(!behind)app.carBrowse.prefer(target);
    }

    private List<MediaBrowser.MediaItem> displayRows(String parent,List<MediaBrowser.MediaItem> items) {
        if(!items.isEmpty())return items.subList(0,Math.min(items.size(),MAX_ROWS+BUTTON_ROWS));
        boolean retry=failed.contains(parent)||loading.contains(parent);
        // Playable, because Android Auto opens a new page for every other row.
        return Collections.singletonList(CarBrowseBridge.item(RETRY+parent,Texts.t(retry?"Tap to retry":"No music found — refresh"),
            retry?Texts.t("Check connection or sign in on phone"):"",true));
    }

    /** The row of a page that could not be read: reads that same page again. */
    static boolean retry(String mediaId) {
        if(mediaId==null||!mediaId.startsWith(RETRY))return false;
        CarMediaService service=instance;
        if(service!=null)service.handler.post(()->{
            if(instance!=service)return;
            String parent=actualParent(mediaId);
            service.lateReplies.remove(parent);
            service.notifyChildrenChanged(parent);
        });
        return true;
    }

    static String browseTarget(String parent) {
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
        EventLog.w("OnlyFyCar", "A page of the car got no answer in "+RESPONSE_BUDGET_MS/1000+" s");
        awaitingLateReply.add(reply.parent);
        // A very long list shows what it has, and all of it once that is read.
        String target=browseTarget(actual);
        SongList list=CarBrowseBridge.isSongList(target)?songLists.get(target):null;
        finishReply(reply,displayRows(actual,list!=null?songRows(target,list,MAX_ROWS):
            QUEUE.equals(actual)&&queueRefresh?queueRows:Collections.emptyList()));
    }

    /** The browser is still starting: Home as it was last time, and the new one as soon as it is read. */
    private void showLastHome(BrowseReply reply) {
        if(instance!=this||reply.sent)return;
        List<MediaBrowser.MediaItem> rows=CarForYou.lastHome(this);
        if(rows.isEmpty())return;
        EventLog.i("OnlyFyCar", "Home is not read yet, showing the last one");
        awaitingLateReply.add(reply.parent);
        finishReply(reply,rows);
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
        if(QUEUE.equals(parent))queueReadFor=app.title;
        java.util.function.Consumer<JSONObject> receive=response -> {
            boolean partial=response!=null && response.optBoolean("partial");
            if(partial || instance!=this)return;
            boolean ok=response!=null && response.optBoolean("ok");
            if(ok&&cursor==null)remember(target,response);
            List<MediaBrowser.MediaItem> entries=ok?CarBrowseBridge.items(response):Collections.emptyList();
            JSONObject next=ok?response.optJSONObject("nextCursor"):null;
            if(next!=null&&CarBrowseBridge.isLibraryList(target)&&!next.toString().equals(String.valueOf(cursor))){
                String id=CarBrowseBridge.SECTION+target+":"+next.optInt("scroll")+":"+next.optInt("skip");
                entries.add(CarBrowseBridge.item(id,Texts.t("More library items"),"",false));
            }
            if(QUEUE.equals(parent)&&ok){
                // Spotify can still show the old queue just after a song changed: one more look then.
                boolean same=queueRefresh&&!queueChecked&&ids(queueRows).equals(ids(entries));
                queueRows=entries;
                queueTitle=queueReadFor;
                if(same){queueChecked=true;queueTitle=null;readQueueSoon(5000L);}
                else if(!java.util.Objects.equals(queueTitle,app.title))readQueueSoon(1500L);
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
            tries.remove(parent);
        } else {
            failed.add(parent);
            // The loading circle stays until the last try.
            if(tries.merge(parent,1,Integer::sum)<MAX_TRIES){
                handler.postDelayed(()->{if(instance==this && failed.contains(parent))fetch(parent,target);},1000L);
                return;
            }
        }
        boolean keepQueue=!ok&&QUEUE.equals(parent)&&queueRefresh&&!queueRows.isEmpty();
        if(keepQueue&&!queueChecked){queueChecked=true;queueTitle=null;readQueueSoon(10_000L);}
        if(QUEUE.equals(parent))queueRefresh=false;
        List<MediaBrowser.MediaItem> items=displayRows(parent,keepQueue?queueRows:entries);
        finishReplies(parent,items);
        if(parent.equals(openList))resumePaused();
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

    /** Goes on with a list that was left while it was read, if Android Auto still waits for it. */
    private void resumePaused() {
        for(String parent:new java.util.ArrayList<>(paused)){
            paused.remove(parent);
            if(!waitingReplies.containsKey(parent))continue;
            openList=parent;
            fetch(parent,browseTarget(parent));
            return;
        }
    }

    /** What was read so far of a playlist, an album or an artist's songs. */
    private static final class SongList {
        final java.util.LinkedHashMap<String,MediaBrowser.MediaItem> songs=new java.util.LinkedHashMap<>();
        final long read=android.os.SystemClock.elapsedRealtime();
        boolean playable;
        /** Probably all of it: the page only waits whether more songs come. */
        boolean tail;
        /** Who was shown the list at its tail, and with how many songs. */
        List<String> shownTo=Collections.emptyList();
        int shownSongs;
        JSONObject cursor;
        void add(JSONObject response) {
            for(MediaBrowser.MediaItem item:CarBrowseBridge.items(response)){
                if(item.getMediaId().startsWith(CarBrowseBridge.PLAY))playable=true;
                else songs.putIfAbsent(item.getMediaId(),item);
            }
            tail=response.optBoolean("tail");
            JSONObject next=response.optBoolean("complete")?null:response.optJSONObject("nextCursor");
            // The same place again means that nothing more is coming.
            cursor=next!=null&&!next.toString().equals(String.valueOf(cursor))?next:null;
        }
    }

    private boolean usable(SongList list) {
        if(list.songs.isEmpty()||android.os.SystemClock.elapsedRealtime()-list.read>LIST_AGE_MS)return false;
        java.util.List<String> ids=new java.util.ArrayList<>(list.songs.keySet());
        return app.carBrowse.knownItem(ids.get(0))!=null&&app.carBrowse.knownItem(ids.get(ids.size()-1))!=null;
    }

    private int listSize() { return Math.min(app.carListSize(),MAX_ROWS); }

    /** Children of a list: all of its songs, on one page. */
    private void readSongs(String parent,String target,int failures) {
        SongList known=songLists.get(target);
        // Opening a list reads it again after a while, so a changed playlist shows. Songs
        // the bridge no longer knows could be seen but not played.
        if(known==null||!reread.contains(parent)&&!usable(known)){
            app.carBrowse.requestList(target,Math.min(listSize(),CatalogPagination.DEFAULT_BATCH),response->{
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
        if(known.cursor==null||known.songs.size()>=MAX_ROWS){
            reread.remove(parent);
            // Nothing more came: the page on the screen is complete and stays as it is.
            if(known.shownSongs==known.songs.size())awaitingLateReply.removeAll(known.shownTo);
            known.shownTo=Collections.emptyList();
            deliver(parent,target,true,songRows(target,known,MAX_ROWS));
            return;
        }
        // A smaller list size opens the page early. The other songs then join that same page.
        if(known.tail){
            List<String> shown=showFirst(parent,songRows(target,known,MAX_ROWS));
            if(!shown.isEmpty()){known.shownTo=shown;known.shownSongs=known.songs.size();}
        }
        else if(known.songs.size()>=listSize())showFirst(parent,songRows(target,known,listSize()));
        if(!parent.equals(openList)){
            // Another list was opened meanwhile. Goes on from here once that one is read.
            reread.remove(parent);
            loading.remove(parent);
            paused.add(parent);
            return;
        }
        JSONObject from=known.cursor;
        int before=known.songs.size();
        app.carBrowse.requestNextPage(target,from,Math.min(READ_AT_ONCE,MAX_ROWS-before),response->{
            if(instance!=this)return;
            boolean ok=response!=null&&response.optBoolean("ok");
            if(ok&&known.cursor==from)known.add(response);
            if(ok&&(known.cursor==null||known.songs.size()>before))readSongs(parent,target,0);
            else if(failures<2)handler.postDelayed(()->{if(instance==this)readSongs(parent,target,failures+1);},1000L);
            else {
                reread.remove(parent);
                // The page shows the songs it has.
                List<MediaBrowser.MediaItem> rows=songRows(target,known,MAX_ROWS);
                deliver(parent,target,!rows.isEmpty(),rows);
            }
        });
    }

    /** Shows these rows now, and all of them once the list is read. Returns the pages that got them. */
    private List<String> showFirst(String parent,List<MediaBrowser.MediaItem> rows) {
        java.util.List<BrowseReply> open=waitingReplies.get(parent);
        if(open==null)return Collections.emptyList();
        List<String> shown=new java.util.ArrayList<>();
        for(BrowseReply reply:open)shown.add(reply.parent);
        awaitingLateReply.addAll(shown);
        finishReplies(parent,rows);
        return shown;
    }

    private List<MediaBrowser.MediaItem> songRows(String target,SongList list,int size) {
        List<MediaBrowser.MediaItem> rows=new java.util.ArrayList<>();
        List<MediaBrowser.MediaItem> songs=new java.util.ArrayList<>(list.songs.values());
        if(songs.isEmpty())return rows;
        if(list.playable){
            rows.add(nav(CarBrowseBridge.PLAY+target,Texts.t("Play"),"",icon(R.drawable.ic_play),true));
            rows.add(nav(SHUFFLE+target,Texts.t("Shuffle"),"",icon(R.drawable.ic_car_shuffle),true));
        }
        rows.addAll(songs.subList(0,Math.min(songs.size(),size)));
        // Without a heading: next to such a list Android Auto shows its own letters.
        return rows;
    }

    private static MediaBrowser.MediaItem nav(String id,String title,String subtitle,android.graphics.Bitmap icon,boolean playable) {
        Bundle extras=new Bundle();
        extras.putInt(MediaConstants.DESCRIPTION_EXTRAS_KEY_CONTENT_STYLE_SINGLE_ITEM,
            MediaConstants.DESCRIPTION_EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM);
        return new MediaBrowser.MediaItem(new MediaDescription.Builder().setMediaId(id).setTitle(title).setSubtitle(subtitle)
            .setIconBitmap(icon).setExtras(extras).build(),playable?MediaBrowser.MediaItem.FLAG_PLAYABLE:MediaBrowser.MediaItem.FLAG_BROWSABLE);
    }

    /** The list of a Play or Shuffle row. Library lists can have an address only this app knows. */
    static String playedList(String mediaId) {
        if(mediaId==null)return null;
        String path=mediaId.startsWith(SHUFFLE)?mediaId.substring(SHUFFLE.length()):
            mediaId.startsWith(CarBrowseBridge.PLAY)?mediaId.substring(CarBrowseBridge.PLAY.length()):"";
        return CarBrowseBridge.isSongList(path)?path:null;
    }

    static void bridgeReady() {
        if(instance==null) return;
        CarMediaService service=instance;
        for(String parent:new java.util.ArrayList<>(service.requested)) {
            if(parent.startsWith(RETRY) || !service.failed.contains(parent) || service.loading.contains(parent)) continue;
            if(!service.coldRetried.add(parent))continue;
            String target=browseTarget(parent);
            service.fetch(parent,target);
        }
    }

    @Override public void onLoadItem(String itemId, Result<MediaBrowserCompat.MediaItem> result) {
        noteGoogle(CURRENT.equals(itemId)?"asked for the current song":"asked for one row");
        if (!CURRENT.equals(itemId)) {
            result.sendResult(compat(app.carBrowse.knownItem(itemId))); return;
        }
        result.sendResult(compat(current()));
    }

    private MediaBrowser.MediaItem current() {
        if(!PlaybackService.hasTrack())return null;
        MediaDescription.Builder item = new MediaDescription.Builder()
            .setMediaId(CURRENT).setTitle(app.title).setSubtitle(app.artist);
        if (app.artwork != null) item.setIconBitmap(app.artwork);
        return new MediaBrowser.MediaItem(item.build(), MediaBrowser.MediaItem.FLAG_PLAYABLE);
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
        noteGoogle(wanted.isEmpty()?"searched without text":"searched");
        if(wanted.isEmpty()){result.sendResult(Collections.emptyList());return;}
        wanted=wanted.substring(0,Math.min(160,wanted.length()));
        result.detach();
        searchReplies.add(result);
        if(wanted.equals(foundQuery)&&android.os.SystemClock.elapsedRealtime()-foundAt<LIST_AGE_MS&&
            !found.isEmpty()&&app.carBrowse.knownItem(found.get(0).getMediaId())!=null){
            searchTurn++;searchQuery=null;
            app.carBrowse.cancelSearch();
            answerSearch(found);
            return;
        }
        long now=android.os.SystemClock.elapsedRealtime();
        if(wanted.equals(searchQuery)){
            // The same text once more, without a new letter: Enter.
            if(!searchStarted&&now-searchTyped>=250L)search(wanted,++searchTurn,1);
            return;
        }
        // Android Auto asks again with every letter and does not say whether Enter was pressed.
        // Nothing is looked up while letters still come; the last text answers the earlier ones too.
        searchQuery=wanted;
        searchTyped=now;
        searchStarted=false;
        int turn=++searchTurn;
        app.carBrowse.cancelSearch();
        String text=wanted;
        handler.postDelayed(()->search(text,turn,1),SEARCH_PAUSE_MS);
    }

    private static final long SEARCH_PAUSE_MS=2000L;
    private long searchTyped;
    private boolean searchStarted;
    private final List<Result<List<MediaBrowserCompat.MediaItem>>> searchReplies=new java.util.ArrayList<>();
    private int searchTurn;
    private String searchQuery, foundQuery;
    private long foundAt;
    private List<MediaBrowser.MediaItem> found=Collections.emptyList();

    private void search(String wanted,int turn,int attempt) {
        if(instance!=this||turn!=searchTurn)return;
        searchStarted=true;
        app.carBrowse.request("searchBrowse",wanted,response->{
            if(response!=null&&response.optBoolean("partial")||instance!=this||turn!=searchTurn)return;
            if((response==null||!response.optBoolean("ok"))&&attempt<MAX_TRIES){
                handler.postDelayed(()->search(wanted,turn,attempt+1),1000L);
                return;
            }
            searchQuery=null;
            found=CarBrowseBridge.items(response);
            foundQuery=wanted;
            foundAt=android.os.SystemClock.elapsedRealtime();
            answerSearch(found);
        });
        app.carBrowse.prefer(wanted);
    }

    private void answerSearch(List<MediaBrowser.MediaItem> items) {
        List<Result<List<MediaBrowserCompat.MediaItem>>> replies=new java.util.ArrayList<>(searchReplies);
        searchReplies.clear();
        for(Result<List<MediaBrowserCompat.MediaItem>> reply:replies)reply.sendResult(compat(items));
    }

    /** The song changed: the queue is read again if the car has it open. Other pages stay as they are. */
    static void invalidate() {
        CarMediaService service=instance;
        if(service==null||java.util.Objects.equals(service.queueTitle,service.app.title))return;
        service.queueChecked=false;
        service.readQueueSoon(1500L);
    }
    /** Shuffle was turned on or off: the same song plays, but other songs follow. */
    static void orderChanged() {
        CarMediaService service=instance;
        if(service==null)return;
        service.queueTitle=null;
        service.queueChecked=false;
        service.readQueueSoon(1500L);
    }
    private void readQueueSoon(long delay) {
        handler.removeCallbacks(queueChanged);
        handler.postDelayed(queueChanged,delay);
    }
    private static List<String> ids(List<MediaBrowser.MediaItem> rows) {
        List<String> ids=new java.util.ArrayList<>();
        for(MediaBrowser.MediaItem row:rows)ids.add(row.getMediaId());
        return ids;
    }
    private void refreshQueue() {
        if(instance!=this||java.util.Objects.equals(queueTitle,app.title))return;
        // The read that goes on now may be of the old queue.
        if(loading.contains(QUEUE)){readQueueSoon(1500L);return;}
        queueTitle=app.title;
        queueRefresh=true;
        // Does nothing while the car does not have the queue open.
        notifyChildrenChanged(QUEUE);
        // Nobody asked: the next failure is one of a normal visit.
        handler.postDelayed(()->{if(!loading.contains(QUEUE))queueRefresh=false;},3000L);
    }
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
        if (instance == this) app.carWatch.start.serviceEnded();
        EventLog.add("Car", "car service ended");
        if (instance == this) { instance = null; app.carBrowse.clearCatalog(); PlaybackService.carDisconnected(); app.carDisconnected(); PlaybackService.refresh(); }
        for(String parent:new java.util.ArrayList<>(waitingReplies.keySet()))finishReplies(parent,Collections.emptyList());
        answerSearch(Collections.emptyList());
        handler.removeCallbacksAndMessages(null);
        if (bound) unbindService(connection);
        super.onDestroy();
    }
}

