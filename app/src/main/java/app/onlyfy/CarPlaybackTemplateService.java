package app.onlyfy;

import android.content.ComponentName;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.media.ThumbnailUtils;
import android.net.Uri;
import android.os.Build;
import android.util.LruCache;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.media.MediaDescription;
import android.media.browse.MediaBrowser;
import android.support.v4.media.MediaBrowserCompat;
import android.support.v4.media.session.MediaControllerCompat;
import androidx.activity.OnBackPressedCallback;
import androidx.annotation.NonNull;
import androidx.car.app.CarAppService;
import androidx.car.app.CarContext;
import androidx.car.app.Screen;
import androidx.car.app.ScreenManager;
import androidx.car.app.Session;
import androidx.car.app.SessionInfo;
import androidx.car.app.constraints.ConstraintManager;
import androidx.car.app.media.MediaPlaybackManager;
import androidx.car.app.media.model.MediaPlaybackTemplate;
import androidx.car.app.model.*;
import androidx.car.app.validation.HostValidator;
import androidx.core.graphics.drawable.IconCompat;
import androidx.lifecycle.Lifecycle;
import androidx.lifecycle.LifecycleEventObserver;
import androidx.media.utils.MediaConstants;
import org.json.JSONObject;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Car API 8 frontend. The legacy media browser and existing playback session
 * remain available; the host applies its own driving and keyboard restrictions. */
public final class CarPlaybackTemplateService extends CarAppService {
    private static final String SHOW_PLAYBACK = androidx.car.app.media.MediaConstants.ACTION_SHOW_MEDIA_PLAYBACK;

    @Override @NonNull public HostValidator createHostValidator() {
        return new HostValidator.Builder(this)
            .addAllowedHosts(androidx.car.app.R.array.hosts_allowlist_sample).build();
    }

    @Override @NonNull public Session onCreateSession(@NonNull SessionInfo info) {
        return new CarSession();
    }

    private static final class CarSession extends Session {
        final Handler ui = new Handler(Looper.getMainLooper());
        MediaBrowserCompat browser;
        MediaControllerCompat controller;
        FyApp app;
        final LruCache<Uri,Bitmap> art = new LruCache<>(96);
        final Set<Uri> artPending = new HashSet<>();
        final ExecutorService artWorkers = Executors.newFixedThreadPool(3);
        boolean artRefreshQueued;
        final Runnable refreshArt = () -> {
            artRefreshQueued = false;
            if (this.closed || controller == null) return;
            Screen top = getCarContext().getCarService(ScreenManager.class).getTop();
            if (top instanceof CatalogScreen catalog && catalog.tabs) catalog.refreshCatalog();
        };
        int lastShuffle=-2,lastRepeat=-2;
        Bitmap artworkSource, artworkIcon;
        Bitmap currentArtwork(){
            if(controller==null)return null;
            android.support.v4.media.MediaMetadataCompat metadata=controller.getMetadata();
            Bitmap bitmap=metadata==null?null:metadata.getBitmap(android.support.v4.media.MediaMetadataCompat.METADATA_KEY_ALBUM_ART);
            if(bitmap!=artworkSource){
                artworkSource=bitmap;
                Bitmap cover=bitmap;
                if(Build.VERSION.SDK_INT>=26&&bitmap!=null&&bitmap.getConfig()==Bitmap.Config.HARDWARE)
                    cover=bitmap.copy(Bitmap.Config.ARGB_8888,false);
                artworkIcon=cover==null?null:ThumbnailUtils.extractThumbnail(cover,352,352);
            }
            return artworkIcon;
        }
        CarIcon playingIcon(CarContext context){
            Bitmap bitmap=currentArtwork();
            return bitmap==null?icon(context,R.drawable.ic_car_now_playing):new CarIcon.Builder(IconCompat.createWithBitmap(bitmap)).build();
        }
        final MediaControllerCompat.Callback playerChanges=new MediaControllerCompat.Callback(){
            @Override public void onPlaybackStateChanged(android.support.v4.media.session.PlaybackStateCompat state){
                if (closed || controller==null) return;
                Screen top=getCarContext().getCarService(ScreenManager.class).getTop();
                int shuffle=app.carBrowse.shuffleMode(),repeat=app.carBrowse.repeatMode();
                if (top instanceof PlayerScreen && (shuffle!=lastShuffle || repeat!=lastRepeat))
                    top.invalidate();
                lastShuffle=shuffle;lastRepeat=repeat;
            }
            @Override public void onMetadataChanged(android.support.v4.media.MediaMetadataCompat metadata){
                if(!closed&&controller!=null){
                    Screen top=getCarContext().getCarService(ScreenManager.class).getTop();
                    if(top instanceof CatalogScreen catalog)catalog.refreshCatalog();
                }
            }
        };
        CatalogScreen root;
        boolean failed, closed, openPlayerWhenConnected;
        @Override @NonNull public Screen onCreateScreen(@NonNull Intent intent) {
            app = (FyApp)getCarContext().getApplicationContext();
            getLifecycle().addObserver((LifecycleEventObserver)(source,event)->{
                if(event==Lifecycle.Event.ON_DESTROY) {
                    closed=true;
                    if(browser!=null)browser.disconnect();
                    if(controller!=null)controller.unregisterCallback(playerChanges);
                    controller=null;
                    artWorkers.shutdownNow();ui.removeCallbacks(refreshArt);art.evictAll();
                }
            });
            root = new CatalogScreen(this, "home", "Home", 0);
            openPlayerWhenConnected=SHOW_PLAYBACK.equals(intent.getAction());
            connect();
            // Start the web session as soon as the car actually selects OnlyFy,
            // overlapping renderer startup with the native media connection.
            ui.post(()->{if(!closed)try{app.ensureCarDisplay();}catch(RuntimeException error){android.util.Log.w("OnlyFyCar","Browser prewarm",error);}});
            return root;
        }
        void connect() {
            if(closed)return;
            failed=false;
            if(browser!=null)browser.disconnect();
            if(controller!=null)controller.unregisterCallback(playerChanges);
            controller=null;
            browser = new MediaBrowserCompat(app,new ComponentName(app,CarMediaService.class),
                new MediaBrowserCompat.ConnectionCallback() {
                    @Override public void onConnected() {
                        if(closed)return;
                        try {
                            controller=new MediaControllerCompat(app,browser.getSessionToken());
                            controller.registerCallback(playerChanges,ui);
                            PlaybackService.refresh();
                            registerNativePlayback();
                            changed();
                            if (openPlayerWhenConnected) ui.post(() -> {
                                if (openPlayerWhenConnected && !closed) player();
                            });
                        } catch(Exception error) { unavailable(); }
                    }
                    @Override public void onConnectionFailed(){unavailable();}
                    @Override public void onConnectionSuspended(){unavailable();}
                },null);
            browser.connect();
        }
        void unavailable(){ if(!closed){if(controller!=null)controller.unregisterCallback(playerChanges);controller=null;failed=true;changed();} }
        void changed() {
            if(closed)return;
            Screen top=getCarContext().getCarService(ScreenManager.class).getTop();
            if(top instanceof CatalogScreen)((CatalogScreen)top).connectionChanged();
            else top.invalidate();
        }
        boolean registerNativePlayback() {
            if (browser==null || !browser.isConnected()) return false;
            try {
                ((MediaPlaybackManager)getCarContext().getCarService(CarContext.MEDIA_PLAYBACK_SERVICE))
                    .registerMediaPlaybackToken(browser.getSessionToken());
                return true;
            } catch (RuntimeException error) {
                android.util.Log.w("OnlyFyCar","Host playback registration failed",error);
                return false;
            }
        }
        void player() {
            if (closed) return;
            if (controller==null) {
                openPlayerWhenConnected=true;
                if (failed) connect();
                return;
            }
            openPlayerWhenConnected=false;
            ScreenManager manager=getCarContext().getCarService(ScreenManager.class);
            if (manager.getTop() instanceof PlayerScreen) return;
            // Publish the current state and bind the token to this host before it requests the template.
            PlaybackService.refresh();
            if (registerNativePlayback()) manager.push(new PlayerScreen(this));
            else androidx.car.app.CarToast.makeText(getCarContext(),"Playback screen unavailable. Try again.",androidx.car.app.CarToast.LENGTH_SHORT).show();
        }
        void loadArtwork(List<MediaBrowser.MediaItem> items) {
            if(closed)return;
            int count=0;
            for(MediaBrowser.MediaItem item:items){
                Uri uri=item.getDescription().getIconUri();
                if(uri==null||!"content".equals(uri.getScheme())||!"app.onlyfi.carart".equals(uri.getAuthority()))continue;
                if(++count>24)break;
                if(art.get(uri)!=null||!artPending.add(uri))continue;
                artWorkers.execute(()->{
                    Bitmap bitmap=CarArtworkProvider.thumbnail(app,uri);
                    ui.post(() -> {
                        if (closed) return;
                        artPending.remove(uri);
                        if (bitmap == null) return;
                        art.put(uri, bitmap);
                        if (!artRefreshQueued) {
                            artRefreshQueued = true;
                            ui.postDelayed(refreshArt, 90);
                        }
                    });
                });
            }
        }
        void queue() {
            getCarContext().getCarService(ScreenManager.class).popToRoot();
            root.select("queue");
        }
        @Override public void onNewIntent(@NonNull Intent intent) {
            super.onNewIntent(intent);
            if(SHOW_PLAYBACK.equals(intent.getAction()) || "androidx.car.app.media.action.SHOW_MEDIA_PLAYBACK".equals(intent.getAction()))player();
        }
    }

    static Action playbackAction(Runnable callback,Bitmap cover,CarIcon fallback) {
        if(cover==null)return new Action.Builder().setIcon(fallback)
            .setBackgroundColor(CarColor.createCustom(0xff303030,0xff303030))
            .setOnClickListener(callback::run).build();
        int red=0,green=0,blue=0;
        int edge=cover.getWidth()-1;
        for(int i=0;i<8;i++){
            int offset=i*edge/7;
            for(int pixel:new int[]{cover.getPixel(offset,0),cover.getPixel(offset,edge),
                cover.getPixel(0,offset),cover.getPixel(edge,offset)}){
                red+=Color.red(pixel);green+=Color.green(pixel);blue+=Color.blue(pixel);
            }
        }
        int border=Color.rgb(red/32,green/32,blue/32);
        return new Action.Builder().setIcon(new CarIcon.Builder(IconCompat.createWithBitmap(cover)).build())
            .setBackgroundColor(CarColor.createCustom(border,border)).setOnClickListener(callback::run).build();
    }

    private static CarIcon icon(CarContext c,int res) {
        return new CarIcon.Builder(IconCompat.createWithResource(c,res)).build();
    }
    private static CarIcon artwork(CarSession session,CarContext c,MediaDescription d) {
        if(d.getIconBitmap()!=null)return new CarIcon.Builder(IconCompat.createWithBitmap(d.getIconBitmap())).build();
        Bitmap bitmap=d.getIconUri()==null?null:session.art.get(d.getIconUri());
        if(bitmap!=null)return new CarIcon.Builder(IconCompat.createWithBitmap(bitmap)).build();
        if(d.getIconUri()!=null && "content".equals(d.getIconUri().getScheme()))
            return new CarIcon.Builder(IconCompat.createWithContentUri(d.getIconUri())).build();
        return icon(c,R.drawable.ic_car_library);
    }
    private static String text(CharSequence text) {return text==null?"":text.toString();}
    private static String group(MediaDescription d,String fallback) {
        Bundle e=d.getExtras();
        String g=e==null?"":e.getString(MediaConstants.DESCRIPTION_EXTRAS_KEY_CONTENT_STYLE_GROUP_TITLE,"");
        return g.isEmpty()?fallback:g;
    }

    private static final class CatalogScreen extends Screen {
        final CarSession session;
        final boolean tabs;
        final int depth;
        String target,title,query="",browseSource;
        boolean loading, loaded, failed, destroyed, visible, queueRefreshing, playPending, loadingMore;
        JSONObject nextCursor;
        int listStart, requestedPage=-1;
        int requestedTracks;
        boolean resetScroll, loadMoreFailed, artistReady;
        boolean reopenSearchKeyboard, resetSearchTemplate;
        boolean restoringPage;
        // The first page stays on the loading screen until its tracks and covers are ready.
        boolean preparingPage;
        static final long PAGE_WAIT_MS=8_000L, COVER_WAIT_MS=3_000L;
        int pageRevision;
        record EarlierDetailPage(JSONObject cursor, int tracks) {}
        final java.util.ArrayDeque<EarlierDetailPage> earlierDetailPages=new java.util.ArrayDeque<>();
        final CatalogPagination.ScrollActivity scrollActivity = new CatalogPagination.ScrollActivity();
        boolean refreshPending;
        int renderedDetailBudget;
        CatalogPagination.Window renderedDetailWindow;
        final Runnable refreshAfterScroll = this::applyScrollRefresh;
        final java.util.ArrayDeque<Integer> earlierPages=new java.util.ArrayDeque<>();
        final OnBackPressedCallback pageBack=new OnBackPressedCallback(false) {
            @Override public void handleOnBackPressed(){
                previousPage();
            }
        };
        String listSignature="";
        final Runnable refreshQueue=new Runnable(){@Override public void run(){
            if(!visible||destroyed||!tabs||"search".equals(target))return;
            refreshQueueSnapshot();
            session.ui.postDelayed(this,"queue".equals(target)?3000:6000);
        }};
        int generation=0, lateRefreshes=0;
        List<MediaBrowser.MediaItem> items=Collections.emptyList();
        List<MediaBrowser.MediaItem> catalogSource, catalogTracks;
        CatalogScreen(CarSession session,String target,String title,int depth) {
            super(session.getCarContext());
            this.session=session;this.target=target;this.title=title;this.depth=depth;tabs=depth==0;
            getCarContext().getOnBackPressedDispatcher().addCallback(this,pageBack);
            getLifecycle().addObserver((LifecycleEventObserver)(source,event)->{
                if(event==Lifecycle.Event.ON_START) {
                    visible=true;
                    if(session.controller!=null&&(tabs||!loaded||failed))load();
                    else if(!tabs)session.ui.post(this::prefetchNextPage);
                    scheduleQueue();
                } else if(event==Lifecycle.Event.ON_STOP || event==Lifecycle.Event.ON_DESTROY) {
                    visible=false;
                    session.ui.removeCallbacks(refreshQueue);
                    resetScrollRefresh();
                    if(event==Lifecycle.Event.ON_DESTROY){destroyed=true;generation++;}
                }
            });
        }

        void refreshCatalog() {
            if (!visible || destroyed || session.closed) return;
            if (tabs) {
                invalidate();
                return;
            }
            refreshPending = true;
            scheduleScrollRefresh();
        }

        private void scheduleScrollRefresh() {
            session.ui.removeCallbacks(refreshAfterScroll);
            session.ui.postDelayed(refreshAfterScroll, scrollActivity.remaining(android.os.SystemClock.uptimeMillis()));
        }

        private void applyScrollRefresh() {
            if (!visible || destroyed || session.closed) return;
            if (scrollActivity.remaining(android.os.SystemClock.uptimeMillis()) > 0) {
                scheduleScrollRefresh();
                return;
            }
            if (refreshPending) {
                refreshPending = false;
                invalidate();
            }
        }

        private void resetScrollRefresh() {
            session.ui.removeCallbacks(refreshAfterScroll);
            scrollActivity.reset();
            refreshPending = false;
            renderedDetailWindow = null;
        }

        private boolean isArtistPage() {
            return target.startsWith("/artist/") || target.startsWith("/onlyfy-local/artist/");
        }
        void connectionChanged(){
            if(session.controller==null){generation++;loading=false;loadingMore=false;restoringPage=false;preparingPage=false;loaded=false;failed=true;artistReady=false;}
            else if(!loaded && !loading)load();
            invalidate();
        }
        void select(String id) {
            if(!CarBrowseBridge.SECTIONS.containsKey(id))return;
            if("search".equals(id)&&"search".equals(target)){
                clearSearch();
                return;
            }

            generation++;lateRefreshes=0;nextCursor=null;loadingMore=false;playPending=false;target=id;title=CarBrowseBridge.SECTIONS.get(id);
            reopenSearchKeyboard=false;
            resetSearchTemplate="search".equals(id);
            resetPages();
            query="";items=Collections.emptyList();
            loading=false;loaded=false;failed=false;listSignature="";queueRefreshing=false;
            if("search".equals(id))session.app.carBrowse.cancelInteractiveBrowse();
            load();invalidate();scheduleQueue();
        }
        void scheduleQueue(){
            session.ui.removeCallbacks(refreshQueue);
            if(visible&&tabs&&("queue".equals(target)||"home".equals(target)||"library".equals(target)))
                session.ui.postDelayed(refreshQueue,"queue".equals(target)?3000:6000);
        }
        void refreshQueueSnapshot(){
            if(!visible||!tabs||loading||playPending||queueRefreshing||session.controller==null||session.closed)return;
            if(failed && items.isEmpty()){load();return;}
            final int token=generation;
            final String section=target;
            if("library".equals(section)&&(nextCursor!=null||listStart!=0||items.size()>=80))return;
            queueRefreshing=true;
            session.app.carBrowse.requestVisibleSnapshot("queue".equals(section)?"queueSnapshot":"tabSnapshot",section,response->session.ui.post(()->{
                if(token!=generation||destroyed||session.closed)return;
                queueRefreshing=false;
                if(!visible||!section.equals(target)||response==null||!response.optBoolean("ok"))return;
                String signature=String.valueOf(response.optJSONArray("items"));
                List<MediaBrowser.MediaItem> refreshed=CarBrowseBridge.items(response);
                if("library".equals(section)){
                    if(refreshed.size()<=items.size())return;
                    Set<String> ids=new HashSet<>();
                    for(MediaBrowser.MediaItem item:refreshed)ids.add(item.getMediaId());
                    for(MediaBrowser.MediaItem item:items)if(!ids.contains(item.getMediaId()))return;
                }
                if("home".equals(section)){
                    if(refreshed.size()<items.size())return;
                    Map<String,MediaBrowser.MediaItem> originals=new LinkedHashMap<>();
                    for(MediaBrowser.MediaItem item:items)originals.put(item.getMediaId(),item);
                    for(int i=0;i<refreshed.size();i++){
                        MediaBrowser.MediaItem item=refreshed.get(i);
                        MediaBrowser.MediaItem previous=originals.get(item.getMediaId());
                        if(previous!=null&&previous.getDescription().getIconUri()!=null&&item.getDescription().getIconUri()==null)
                            refreshed.set(i,previous);
                    }
                }
                if(!signature.equals(listSignature)||failed){
                    listSignature=signature;items=refreshed;failed=false;
                    session.loadArtwork(items);invalidate();
                }
            }));
        }
        void playList(String list){playList(list,false);}
        void playList(String list,boolean shuffled){
            if(loading||failed||playPending||restoringPage||!loaded||(isArtistPage()&&!artistReady))return;
            playPending=true;invalidate();
            final int token=generation;
            session.app.carBrowse.requestFromList("playList",list,target,shuffled,response->session.ui.post(()->{
                if(destroyed||session.closed||token!=generation)return;
                playPending=false;invalidate();
                if(response!=null&&(response.optBoolean("ok") || (shuffled && response.optBoolean("requested")))){
                    session.player();
                } else {
                    String message = "Could not start list";
                    if (response != null) {
                        message = switch (response.optString("reason")) {
                            case "shuffle_needs_track" -> "Start a song, then try Shuffle Play again";
                            case "shuffle_not_ready" -> null;
                            case "playback_not_confirmed" -> "Playback requested; waiting for music";
                            default -> message;
                        };
                    }
                    if (message != null)
                        androidx.car.app.CarToast.makeText(getCarContext(),message,androidx.car.app.CarToast.LENGTH_SHORT).show();
                }
            }));
        }
        private void loadMoreSongs(){
            if(loading||loadingMore||restoringPage||playPending||nextCursor==null||session.controller==null||(isArtistPage()&&!artistReady))return;
            JSONObject cursor=nextCursor;
            int token=generation;
            int tracks=!tabs&&requestedPage>=0?requestedTracks-(catalogRows().size()-requestedPage):
                preparingPage?firstPageTracks()-catalogRows().size():
                tabs?CatalogPagination.DETAIL_TRACK_LIMIT:firstPageTracks()-bufferedTracks();
            loadingMore=true;
            session.app.carBrowse.requestNextPage(target,cursor,tracks,response->session.ui.post(()->{
                if(destroyed||session.closed||generation!=token)return;
                loadingMore=false;
                boolean ok=response!=null&&response.optBoolean("ok");
                loadMoreFailed=!ok;
                int before=items.size();
                if(ok){
                    List<MediaBrowser.MediaItem> merged=new ArrayList<>(items);
                    Set<String> seen=new HashSet<>();
                    for(MediaBrowser.MediaItem item:items)seen.add(item.getMediaId());
                    for(MediaBrowser.MediaItem item:CarBrowseBridge.items(response))
                        if(seen.add(item.getMediaId()))merged.add(item);
                    items=merged;
                    JSONObject continuation=response.optJSONObject("nextCursor");
                    nextCursor=continuation!=null&&!cursor.toString().equals(continuation.toString())?continuation:null;
                }
                if(preparingPage){
                    prepareFirstPage(token,ok);
                    return;
                }
                if(visible&&!playPending&&ok&&requestedPage>=0){
                    int buffered=catalogRows().size()-requestedPage;
                    if(CatalogPagination.canOpenPage(buffered,requestedTracks,nextCursor!=null)){
                        openPage(requestedPage,requestedTracks);
                        return;
                    }
                    if(nextCursor!=null){
                        loadMoreSongs();
                        return;
                    }
                }
                if(visible&&requestedPage>=0&&!ok)androidx.car.app.CarToast.makeText(getCarContext(),"Could not load more tracks",androidx.car.app.CarToast.LENGTH_SHORT).show();
                requestedPage=-1;
                if(tabs || renderedDetailWindow==null || !renderedDetailWindow.equals(
                    CatalogPagination.window(catalogRows().size()-listStart,renderedDetailBudget,nextCursor!=null,loadMoreFailed,true)))
                    refreshCatalog();
                if(!tabs&&items.size()>before){
                    if(visible)loadCovers(pageEnd(),firstPageTracks(),()->{});
                    prefetchNextPage();
                }
            }));
        }
        private int firstPageTracks(){
            return CatalogPagination.nextDetailTracks(
                limit(ConstraintManager.CONTENT_LIMIT_TYPE_LIST,CatalogPagination.DETAIL_ROW_LIMIT),true);
        }
        private int pageEnd(){
            return Math.min(catalogRows().size(),listStart+firstPageTracks());
        }
        private int bufferedTracks(){
            return catalogRows().size()-pageEnd();
        }
        /** Read one page ahead while the current one is on screen, so Next songs
         * opens at once. Never scroll the web page while the phone is showing it. */
        private void prefetchNextPage(){
            if(tabs||!visible||destroyed||session.closed||!loaded||loading||failed||preparingPage||
                requestedPage>=0||loadMoreFailed||catalogRows().isEmpty())return;
            MainActivity phone=session.app.activity.get();
            if(phone!=null&&phone.isPhoneVisible())return;
            if(CatalogPagination.needsMoreTracks(bufferedTracks(),firstPageTracks(),nextCursor!=null))loadMoreSongs();
        }
        /** Fill the first page, then its covers, before replacing the loading screen. */
        private void prepareFirstPage(int token,boolean canContinue){
            if(!preparingPage)return;
            if(canContinue&&CatalogPagination.needsMoreTracks(catalogRows().size(),firstPageTracks(),nextCursor!=null)){
                loadMoreSongs();
                if(loadingMore)return;
            }
            loadCovers(0,firstPageTracks(),()->{if(token==generation)showFirstPage();});
        }
        private void showFirstPage(){
            if(!preparingPage||destroyed||session.closed)return;
            preparingPage=false;
            invalidate();
            prefetchNextPage();
        }
        private void loadCovers(int start,int tracks,Runnable ready){
            List<MediaBrowser.MediaItem> rows=catalogRows();
            List<Uri> covers=new ArrayList<>();
            for(MediaBrowser.MediaItem item:rows.subList(Math.min(start,rows.size()),Math.min(rows.size(),start+tracks)))
                if(item.getDescription().getIconUri()!=null)covers.add(item.getDescription().getIconUri());
            CarArtworkProvider.prefetch(session.app,covers,COVER_WAIT_MS,session.ui,ready);
        }
        /** Keep the current page on screen until the next one has its covers. */
        private void openPage(int start,int tracks){
            if(tabs){
                goToPage(start);
                invalidate();
                return;
            }
            requestedPage=start;
            int token=generation,revision=pageRevision;
            loadCovers(start,tracks,()->{
                if(destroyed||session.closed||token!=generation||revision!=pageRevision||requestedPage!=start)return;
                if(!visible||playPending){requestedPage=-1;return;}
                goToPage(start);
                invalidate();
                prefetchNextPage();
            });
        }
        private void resetPages(){
            resetScrollRefresh();
            pageRevision++;
            earlierDetailPages.clear();
            restoringPage=false;
            listStart=0;requestedPage=-1;earlierPages.clear();pageBack.setEnabled(false);resetScroll=true;loadMoreFailed=false;
        }
        private void goToPage(int start){
            resetScrollRefresh();
            pageRevision++;
            List<MediaBrowser.MediaItem> tracks=catalogRows();
            JSONObject anchor=!tabs&&listStart==0&&!tracks.isEmpty()?CarBrowseBridge.pageCursor(tracks.get(0)):null;
            if(anchor!=null){
                earlierDetailPages.addLast(new EarlierDetailPage(anchor,start));
                replaceDetailItems(CarBrowseBridge.pageItems(items,tracks,start));
            }else{
                earlierPages.addLast(listStart);
                listStart=start;
            }
            requestedPage=-1;
            pageBack.setEnabled(true);resetScroll=true;loadMoreFailed=false;
        }
        private boolean hasPreviousPage(){
            return !earlierDetailPages.isEmpty()||!earlierPages.isEmpty();
        }
        private void replaceDetailItems(List<MediaBrowser.MediaItem> page){
            items=page;
            catalogSource=null;
            catalogTracks=null;
            session.app.carBrowse.retainPageItems(target,page);
        }
        private void previousPage(){
            if(restoringPage||playPending)return;
            if(!earlierDetailPages.isEmpty()&&earlierPages.isEmpty()){
                if(session.controller==null)return;
                requestedPage=-1;
                loadingMore=false;
                restoringPage=true;
                int token=++generation;
                session.app.carBrowse.cancelInteractiveBrowse();
                EarlierDetailPage page=earlierDetailPages.getLast();
                restoreDetailPage(page,page.cursor(),new LinkedHashMap<>(),token);
                return;
            }
            if(earlierPages.isEmpty())return;
            resetScrollRefresh();
            pageRevision++;
            listStart=earlierPages.removeLast();
            requestedPage=-1;
            pageBack.setEnabled(hasPreviousPage());
            resetScroll=true;
            loadMoreFailed=false;
            invalidate();
        }
        private void restoreDetailPage(EarlierDetailPage page,JSONObject cursor,Map<String,MediaBrowser.MediaItem> rows,int token){
            int remaining=page.tracks()-(int)rows.keySet().stream().filter(id->!id.startsWith(CarBrowseBridge.PLAY)).count();
            session.app.carBrowse.requestNextPage(target,cursor,remaining,response->session.ui.post(()->{
                if(destroyed||session.closed||generation!=token)return;
                boolean ok=response!=null&&response.optBoolean("ok");
                if(ok)for(MediaBrowser.MediaItem item:CarBrowseBridge.items(response))
                    rows.putIfAbsent(item.getMediaId(),item);
                JSONObject continuation=ok?response.optJSONObject("nextCursor"):null;
                if(continuation!=null&&cursor.toString().equals(continuation.toString()))continuation=null;
                long tracks=rows.keySet().stream().filter(id->!id.startsWith(CarBrowseBridge.PLAY)).count();
                if(ok&&tracks<page.tracks()&&continuation!=null){
                    restoreDetailPage(page,continuation,rows,token);
                    return;
                }
                restoringPage=false;
                if(ok&&tracks>0){
                    earlierDetailPages.removeLast();
                    replaceDetailItems(new ArrayList<>(rows.values()));
                    nextCursor=continuation;
                    pageRevision++;
                    resetScrollRefresh();
                    pageBack.setEnabled(hasPreviousPage());
                    resetScroll=true;
                    loadMoreFailed=false;
                }else{
                    session.app.carBrowse.retainPageItems(target,items);
                    if(visible)androidx.car.app.CarToast.makeText(getCarContext(),"Could not load previous songs",androidx.car.app.CarToast.LENGTH_SHORT).show();
                }
                invalidate();
                prefetchNextPage();
            }));
        }
        private void nextPage(int end,int tracks){
            if(requestedPage>=0||restoringPage)return;
            if(CatalogPagination.canOpenPage(catalogRows().size()-end,tracks,nextCursor!=null)){
                openPage(end,tracks);
            }else if(nextCursor!=null){
                requestedPage=end;
                requestedTracks=tracks;
                if(!tabs)androidx.car.app.CarToast.makeText(getCarContext(),"Loading more songs…",androidx.car.app.CarToast.LENGTH_SHORT).show();
                loadMoreSongs();
            }
        }
        void load() {
            if(destroyed||session.closed||session.controller==null||loading)return;
            final boolean search="search".equals(target);
            final String wanted=search?query:target;
            if(search&&wanted.isEmpty()){session.app.carBrowse.cancelInteractiveBrowse();loaded=true;items=Collections.emptyList();invalidate();return;}
            int token=++generation;queueRefreshing=false;
            nextCursor=null;loadingMore=false;preparingPage=false;resetPages();
            items=Collections.emptyList();
            loading=true;failed=false;loaded=true;artistReady=false;
            session.app.carBrowse.requestLatestBrowse(search?"searchBrowse":"browse",wanted,browseSource,response->{
                session.ui.post(()->{
                    if(destroyed||session.closed||token!=generation)return;
                    boolean ok=response!=null&&response.optBoolean("ok");
                    if(ok){
                        items=CarBrowseBridge.items(response);
                        nextCursor=response.optJSONObject("nextCursor");
                        listSignature=String.valueOf(response.optJSONArray("items"));
                        if(tabs)session.loadArtwork(items);
                    }
                    artistReady=ok&&isArtistPage();
                    loading=false;failed=!ok&&(items.isEmpty()||isArtistPage());
                    if(ok&&!tabs&&!catalogRows().isEmpty()){
                        preparingPage=true;
                        session.ui.postDelayed(()->{if(token==generation)showFirstPage();},PAGE_WAIT_MS);
                        prepareFirstPage(token,!response.optBoolean("complete"));
                    }else invalidate();
                    // A header can mount before the song rows; keep Play available
                    // and refresh the details once more without another tap.
                    if(response!=null&&(!ok&&(tabs&&!search||isArtistPage()) || ok&&((depth>0 && items.size()==1 && items.get(0).getMediaId().startsWith(CarBrowseBridge.PLAY)) || (search && items.isEmpty() && response.optBoolean("needsRefresh")))) && lateRefreshes++<2)
                        session.ui.postDelayed(()->{if(visible&&!destroyed&&token==generation&&!loading)load();},1200L);
                });
            });
        }
        void submit(String value) {
            submit(value,false);
        }
        private void submit(String value,boolean openKeyboard) {
            reopenSearchKeyboard=openKeyboard;
            String trimmed=value==null?"":value.trim();
            if(trimmed.length()>160)trimmed=trimmed.substring(0,160);
            generation++;lateRefreshes=0;nextCursor=null;playPending=false;query=trimmed;items=Collections.emptyList();loading=false;loaded=false;failed=false;
            load();invalidate();
        }
        void clearSearch(){
            resetSearchTemplate=true;
            submit("",true);
        }
        void choose(MediaBrowser.MediaItem item) {
            if(session.controller==null||failed||playPending||restoringPage||!loaded||(isArtistPage()&&!artistReady)||!items.contains(item))return;
            if(item.isPlayable()){
                if(item.getMediaId().startsWith(CarBrowseBridge.PLAY)){playList(item.getMediaId().substring(CarBrowseBridge.PLAY.length()));return;}
                if(!item.getMediaId().startsWith(CarBrowseBridge.PREFIX))return;
                playPending=true;invalidate();
                int token=generation;
                session.app.carBrowse.requestFromList("play",item.getMediaId().substring(CarBrowseBridge.PREFIX.length()),"search".equals(target)?query:target,response->session.ui.post(()->{
                    if(destroyed||session.closed||generation!=token)return;
                    playPending=false;invalidate();
                    if(response!=null&&response.optBoolean("ok"))session.player();
                    else androidx.car.app.CarToast.makeText(getCarContext(),"Could not play song",androidx.car.app.CarToast.LENGTH_SHORT).show();
                }));
            } else if(depth<3 && item.getMediaId().startsWith(CarBrowseBridge.PREFIX)) {
                CatalogScreen detail=new CatalogScreen(session,item.getMediaId().substring(CarBrowseBridge.PREFIX.length()),
                    text(item.getDescription().getTitle()),depth+1);
                detail.browseSource="search".equals(target)?query:target;
                getScreenManager().push(detail);
            }
        }
        private boolean isHomeSection(MediaBrowser.MediaItem item) {
            String id=item.getMediaId();
            return "home".equals(target)&&(id.startsWith(CarBrowseBridge.PREFIX+"/section/")||
                id.startsWith(CarBrowseBridge.PREFIX+"/genre/"))&&item.getDescription().getIconUri()==null;
        }
        Row row(MediaBrowser.MediaItem item) {
            MediaDescription d=item.getDescription();
            Row.Builder row=new Row.Builder().setTitle(text(d.getTitle()));
            if(!tabs){
                Uri uri=d.getIconUri();
                CarIcon image=uri!=null&&"content".equals(uri.getScheme())
                    ?new CarIcon.Builder(IconCompat.createWithContentUri(uri)).build():icon(getCarContext(),R.drawable.ic_car_library);
                row.setImage(image,Row.IMAGE_TYPE_SMALL);
            }else if(!isHomeSection(item))row.setImage(artwork(session,getCarContext(),d),Row.IMAGE_TYPE_SMALL);
            if("search".equals(target)){
                String href=item.getMediaId().startsWith(CarBrowseBridge.PREFIX)
                    ?item.getMediaId().substring(CarBrowseBridge.PREFIX.length()):"";
                String kind=href.startsWith("/album/")||href.startsWith("/onlyfy-local/album/")?"Album":
                    href.startsWith("/artist/")||href.startsWith("/onlyfy-local/artist/")?"Artist":
                    href.startsWith("/playlist/")||href.startsWith("/onlyfy-local/playlist/")?"Playlist":"Song";
                row.addText(kind);
            }
            if(!text(d.getSubtitle()).isEmpty())row.addText(text(d.getSubtitle()));
            if((!isArtistPage()||artistReady) && (item.isPlayable() || depth<3))row.setOnClickListener(()->choose(item));
            return row.build();
        }
        Row button(String name,int res,Runnable callback) {
            return new Row.Builder().setTitle(name).setImage(icon(getCarContext(),res))
                .setOnClickListener(callback::run).build();
        }
        int limit(int type,int cap) {
            try{return Math.max(1,Math.min(cap,getCarContext().getCarService(ConstraintManager.class).getContentLimit(type)));}
            catch(RuntimeException ignored){return Math.min(cap,30);}
        }
        private SectionedItemTemplate.Builder sectionTemplate() {
            SectionedItemTemplate.Builder b=new SectionedItemTemplate.Builder();
            Bitmap cover=session.currentArtwork();
            // API 9 supplies its own playback entry when we have no cover.
            if (session.controller!=null)
                b.addAction(playbackAction(session::player,cover,icon(getCarContext(),R.drawable.ic_car_now_playing)));
            return b;
        }
        private List<MediaBrowser.MediaItem> catalogRows(){
            if(catalogSource==items)return catalogTracks;
            List<MediaBrowser.MediaItem> rows=new ArrayList<>();
            for(MediaBrowser.MediaItem item:items)
                if(!item.getMediaId().startsWith(CarBrowseBridge.PLAY))rows.add(item);
            catalogSource=items;
            catalogTracks=rows;
            return rows;
        }
        SectionedItemTemplate sections() {
            SectionedItemTemplate.Builder b=sectionTemplate();
            if(session.controller==null) {
                if(session.failed)b.addSection(new RowSection.Builder().addItem(button("Reconnect",R.drawable.ic_car_home,session::connect)).build());
                else b.setLoading(true);
                return b.build();
            }
            if((loading&&items.isEmpty())||playPending||preparingPage)return b.setLoading(true).build();
            // The library, queue and entity detail screens are plain lists.
            // Home alone uses the original shelf order with image tiles.
            final boolean home="home".equals(target);
            int budget=limit(ConstraintManager.CONTENT_LIMIT_TYPE_LIST,
                home?24:tabs?Integer.MAX_VALUE:CatalogPagination.DETAIL_ROW_LIMIT);
            int gridBudget=limit(ConstraintManager.CONTENT_LIMIT_TYPE_GRID,18);
            String list=null;
            for(MediaBrowser.MediaItem item:items)if(item.getMediaId().startsWith(CarBrowseBridge.PLAY)){list=item.getMediaId().substring(CarBrowseBridge.PLAY.length());break;}
            final String playableList=list;
            final boolean artistPending=isArtistPage()&&!artistReady;
            List<MediaBrowser.MediaItem> display=catalogRows();
            boolean listControls=false;
            if(!home){
                RowSection.Builder section=new RowSection.Builder();
                if(listStart>0&&listStart>=display.size())resetPages();
                int nextPageTracks=tabs?1:CatalogPagination.nextDetailTracks(budget,playableList!=null);
                boolean previousSongs=!tabs&&!artistPending&&hasPreviousPage()&&budget>=2;
                listControls=!tabs && !artistPending && playableList!=null && budget>=(previousSongs?4:3);
                int controls=(listControls?2:0)+(previousSongs?1:0);
                budget-=controls;
                if(artistPending)budget=Math.max(0,budget-1);
                b.setScrollStatePersistenceStrategy(resetScroll?SectionedItemTemplate.SCROLL_STATE_RESET_TO_TOP:
                    SectionedItemTemplate.SCROLL_STATE_PRESERVE_INDEX);
                resetScroll=false;
                int start=listStart;
                int available=display.size()-start;
                boolean hasCursor=nextCursor!=null;
                CatalogPagination.Window window=CatalogPagination.window(available,budget,hasCursor,loadMoreFailed,!tabs);
                if(!tabs){
                    renderedDetailBudget=budget;
                    renderedDetailWindow=window;
                }
                int count=window.tracks();
                int end=start+count;
                boolean hasNextPage=window.hasNextPage();
                boolean canRetry=window.canRetry();
                List<MediaBrowser.MediaItem> rendered=items;
                int token=generation;
                int revision=pageRevision;
                if(!tabs)section.setTitle(title);
                if(artistPending){
                    if (loading) section.addItem(new Row.Builder().setTitle("Opening artist…").build());
                    else section.addItem(button("Retry artist",R.drawable.ic_car_library,()->{lateRefreshes=0;load();invalidate();}));
                }
                if(listControls){
                    section.addItem(button("Play",R.drawable.ic_play,()->playList(playableList,false)));
                    section.addItem(button("Shuffle",R.drawable.ic_car_shuffle,()->playList(playableList,true)));
                }
                if(previousSongs)section.addItem(button("Previous songs",R.drawable.ic_car_previous_page,()->{
                    if(visible&&!destroyed&&token==generation&&revision==pageRevision&&start==listStart&&!playPending)previousPage();
                }));
                for(int i=start;i<end;i++)section.addItem(row(display.get(i)));
                if(!artistPending&&hasNextPage){
                    String label=CarBrowseBridge.isLibraryList(target)?"Next items":"Next songs";
                    Runnable advance=()->{
                        if(visible&&!destroyed&&token==generation&&revision==pageRevision&&start==listStart&&!playPending)nextPage(end,nextPageTracks);
                    };
                    if(budget>1)section.addItem(button(label,R.drawable.ic_car_next_page,advance));
                    else b.clearActions().addAction(new Action.Builder().setIcon(icon(getCarContext(),R.drawable.ic_car_next_page))
                        .setOnClickListener(advance::run).build());
                }else if(!artistPending&&canRetry){
                    section.addItem(button("Retry loading",R.drawable.ic_car_library,this::loadMoreSongs));
                }
                if(count>0||controls>0||canRetry||artistPending){
                    section.setOnItemVisibilityChangedListener((first,last)->{
                        if(!visible||destroyed||token!=generation||revision!=pageRevision||start!=listStart||artistPending||restoringPage)return;
                        if(tabs){
                            if(items!=rendered)return;
                            int from=start+Math.max(0,first-controls),to=Math.min(end,start+last-controls+4);
                            if(from<to)session.loadArtwork(display.subList(from,to));
                        }else{
                            scrollActivity.observe(first,last,android.os.SystemClock.uptimeMillis());
                            if(refreshPending)scheduleScrollRefresh();
                            return;
                        }
                        int buffered=catalogRows().size()-end;
                        boolean nearEnd=CatalogPagination.shouldPrefetch(last,controls,count,buffered,nextCursor!=null);
                        if(!nearEnd)loadMoreFailed=false;
                        if(nearEnd&&!loadMoreFailed&&!loadingMore&&requestedPage<0)
                            session.ui.post(()->{
                                if(visible&&!destroyed&&token==generation&&revision==pageRevision&&start==listStart&&items==rendered&&
                                    !loadingMore&&!playPending&&requestedPage<0)loadMoreSongs();
                            });
                    });
                    b.addSection(section.build());
                }
            } else {
                // Consecutive groups preserve the page's actual section order.
                int remaining=24;
                for(int offset=0;offset<display.size()&&remaining>0;){
                    MediaBrowser.MediaItem first=display.get(offset);
                    String heading=group(first.getDescription(),"");
                    boolean tiles=first.isBrowsable()&&!isHomeSection(first)&&depth<3&&gridBudget>0;
                    int end=offset+1;
                    while(end<display.size()&&end-offset<remaining&&
                          group(display.get(end).getDescription(),"").equals(heading)&&
                          (display.get(end).isBrowsable()&&!isHomeSection(display.get(end))&&depth<3&&gridBudget>0)==tiles)end++;
                    int count=Math.min(end-offset,remaining);
                    if(tiles) {
                        if(count>gridBudget){end=offset+gridBudget;count=gridBudget;}
                        GridSection.Builder section=new GridSection.Builder();
                        if(!heading.isEmpty())section.setTitle(heading);
                        for(int i=offset;i<offset+count;i++){
                            MediaBrowser.MediaItem item=display.get(i);
                            MediaDescription d=item.getDescription();
                            GridItem.Builder tile=new GridItem.Builder().setTitle(text(d.getTitle()))
                                .setImage(artwork(session,getCarContext(),d),GridItem.IMAGE_TYPE_LARGE)
                                .setOnClickListener(()->choose(item));
                            if(!text(d.getSubtitle()).isEmpty())tile.setText(text(d.getSubtitle()));
                            section.addItem(tile.build());
                        }
                        b.addSection(section.build());gridBudget-=count;
                    } else {
                        count=Math.min(count,budget);
                        if(count==0){offset=end;continue;}
                        RowSection.Builder section=new RowSection.Builder();
                        if(!heading.isEmpty())section.setTitle(heading);
                        for(int i=offset;i<offset+count;i++)section.addItem(row(display.get(i)));
                        b.addSection(section.build());budget-=count;
                    }
                    remaining-=count;offset+=count;
                }
            }
            if(display.isEmpty() && !listControls && nextCursor==null) {
                Row.Builder status=new Row.Builder().setTitle(failed?"Could not load music":"No music found");
                if(failed)status.addText(!tabs?"Page or song list did not finish loading. Tap to retry.":"library".equals(target)?"Could not read the library. Tap to retry.":"Check your connection and sign in on your phone");
                status.setOnClickListener(()->{loaded=false;load();invalidate();});
                b.addSection(new RowSection.Builder().addItem(status.build()).build());
            }
            return b.build();
        }
        SearchTemplate search() {
            SearchTemplate.Builder b=new SearchTemplate.Builder(new SearchTemplate.SearchCallback(){
                @Override public void onSearchSubmitted(@NonNull String value){submit(value);}
                @Override public void onSearchTextChanged(@NonNull String value){
                    if(value.isEmpty()&&!query.isEmpty())submit("");
                }
            }).setSearchHint("Songs, artists, albums").setInitialSearchText(query).setShowKeyboardByDefault(reopenSearchKeyboard);
            ActionStrip.Builder actions=new ActionStrip.Builder();
            if(!query.isEmpty())
                actions.addAction(new Action.Builder().setTitle("Clear").setOnClickListener(this::clearSearch).build());
            if(session.controller!=null)
                actions.addAction(new Action.Builder().setIcon(icon(getCarContext(),R.drawable.ic_car_now_playing))
                    .setOnClickListener(session::player).build());
            if(!query.isEmpty()||session.controller!=null)b.setActionStrip(actions.build());
            if(loading||playPending)return b.setLoading(true).build();
            ItemList.Builder list=new ItemList.Builder();
            int budget=limit(ConstraintManager.CONTENT_LIMIT_TYPE_LIST,Integer.MAX_VALUE);
            List<MediaBrowser.MediaItem> results=items;
            int count=Math.min(results.size(),budget);
            for(int i=0;i<count;i++)list.addItem(row(results.get(i)));
            if(session.failed&&count<budget)list.addItem(button("Reconnect",R.drawable.ic_car_home,session::connect));
            list.setOnItemsVisibilityChangedListener((first,last)->{
                int start=Math.max(0,first),end=Math.min(count,last+4);
                if(start<end&&visible&&items==results)session.loadArtwork(results.subList(start,end));
            });
            if(!query.isEmpty()&&items.isEmpty()&&session.controller!=null)
                list.addItem(new Row.Builder().setTitle(failed?"Search failed — submit again":"No results").build());
            return b.setItemList(list.build()).build();
        }
        Tab tab(String id,String label,int res){return new Tab.Builder().setContentId(id).setTitle(label).setIcon(icon(getCarContext(),res)).build();}
        Template withTabs(Template content) {
            return new TabTemplate.Builder(new TabTemplate.TabCallback(){
                @Override public void onTabSelected(@NonNull String id){
                    if(tabs) select(id);
                    else { getScreenManager().popToRoot(); session.root.select(id); }
                }
            }).setHeaderAction(Action.APP_ICON)
                .addTab(tab("home","Home",R.drawable.ic_car_home))
                .addTab(tab("search","Search",R.drawable.ic_car_search))
                .addTab(tab("library","Library",R.drawable.ic_car_library))
                .addTab(tab("queue","Queue",R.drawable.ic_car_queue))
                .setActiveTabContentId(tabs?target:session.root.target).setTabContents(new TabContents.Builder(content).build()).build();
        }
        @Override @NonNull public Template onGetTemplate() {
            if(session.controller!=null&&!loaded&&!loading)session.ui.post(()->{if(!loaded&&!loading)load();});
            try {
                if("search".equals(target)&&resetSearchTemplate){
                    resetSearchTemplate=false;
                    int token=generation;
                    session.ui.post(()->{if(!destroyed&&generation==token)invalidate();});
                    return withTabs(new SectionedItemTemplate.Builder().setLoading(true).build());
                }
                return withTabs("search".equals(target)?search():sections());
            } catch(RuntimeException invalidModel) {
                android.util.Log.e("OnlyFyCar","Catalog template rejected; using recovery screen",invalidModel);
                // Keep navigation and playback accessible even when one host
                // rejects a model (for example an unsupported artwork/action).
                SectionedItemTemplate.Builder recovery=new SectionedItemTemplate.Builder();
                RowSection.Builder rows=new RowSection.Builder()
                    .addItem(button("Reload music",R.drawable.ic_car_home,()->{loaded=false;loading=false;load();invalidate();}));
                if(session.controller!=null)rows.addItem(button("Now playing",R.drawable.ic_car_now_playing,session::player));
                recovery.addSection(rows.build());
                return withTabs(recovery.build());
            }
        }
    }

    // The host chooses the actual transport layout. Use MediaSession custom
    // actions for the lower playback controls, not duplicate header toggles.
    static MediaPlaybackTemplate playbackTemplate(){
        return new MediaPlaybackTemplate.Builder().setHeader(new Header.Builder()
            .setTitle("Now playing").setStartHeaderAction(Action.BACK).build()).build();
    }
    private static final class PlayerScreen extends Screen {
        final CarSession session;
        PlayerScreen(CarSession session){super(session.getCarContext());this.session=session;}
        @Override @NonNull public Template onGetTemplate() {
            if(session.controller==null){
                if(session.failed)return new MessageTemplate.Builder("Could not connect to playback")
                    .setHeader(new Header.Builder().setTitle("OnlyFy").setStartHeaderAction(Action.BACK).build())
                    .addAction(new Action.Builder().setTitle("Retry").setOnClickListener(()->{session.connect();invalidate();}).build()).build();
                return new PaneTemplate.Builder(new Pane.Builder().setLoading(true).build())
                    .setHeader(new Header.Builder().setTitle("OnlyFy").setStartHeaderAction(Action.BACK).build()).build();
            }
            return playbackTemplate();
        }
    }
}


