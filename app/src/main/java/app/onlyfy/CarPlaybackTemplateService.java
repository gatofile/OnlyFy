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
        CarSession started = new CarSession();
        latest = new java.lang.ref.WeakReference<>(started);
        return started;
    }

    private static java.lang.ref.WeakReference<CarSession> latest = new java.lang.ref.WeakReference<>(null);
    static void languageChanged() {
        CarSession session = latest.get();
        if (session != null && !session.closed && session.app != null) session.changed();
    }

    static final class CarSession extends Session {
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
            // Asking the controller would copy the whole cover from the system on every
            // call, always as a new bitmap. This is the same cover, already in memory.
            Bitmap bitmap=PlaybackService.hasTrack()?app.artwork:null;
            // Keep the last cover while the next song has none yet, to recognise it again.
            if(bitmap==null)return null;
            if(bitmap!=artworkSource){
                boolean same=artworkSource!=null&&bitmap.sameAs(artworkSource);
                artworkSource=bitmap;
                // Songs of one album share a cover; keep the icon already on screen.
                if(same)return artworkIcon;
                Bitmap cover=bitmap;
                if(Build.VERSION.SDK_INT>=26&&bitmap.getConfig()==Bitmap.Config.HARDWARE)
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
                    if(top instanceof CatalogScreen catalog)catalog.refreshHeader();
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
            else androidx.car.app.CarToast.makeText(getCarContext(),Texts.t("Playback screen unavailable. Try again."),androidx.car.app.CarToast.LENGTH_SHORT).show();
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

    static final class CatalogScreen extends Screen {
        final CarSession session;
        final boolean tabs;
        final int depth;
        String target,title,query="",browseSource;
        boolean loading, loaded, failed, destroyed, visible, queueRefreshing, playPending, loadingMore;
        JSONObject nextCursor;
        int listStart, requestedPage=-1;
        boolean resetScroll, loadMoreFailed, artistReady;
        boolean reopenSearchKeyboard, resetSearchTemplate;
        // A playlist or album page stays on the loading screen until its tracks and covers are ready.
        boolean preparingList;
        static final long COVER_WAIT_MS=8_000L, LOAD_RETRY_MS=1_000L;
        static final int LOAD_ATTEMPTS=3;
        int failedLoads, preparedPage;
        // Read when a list opens, so changing the setting never moves a list already on screen.
        int pageSize=CatalogPagination.DEFAULT_PAGE;
        int pageRevision;
        Bitmap shownCover;
        // A finished playlist is built once. Asking for it again reuses it, so
        // hundreds of rows are not rebuilt on the thread that serves them.
        RowSection builtSection;
        List<Object> builtFrom;
        List<MediaBrowser.MediaItem> builtItems;
        final java.util.ArrayDeque<Integer> earlierPages=new java.util.ArrayDeque<>();
        final OnBackPressedCallback pageBack=new OnBackPressedCallback(false) {
            @Override public void handleOnBackPressed(){
                if(leaveLetter())return;
                // While a page is loading, Back returns to the page that was open.
                if(preparingList)showList(false);
                else previousPage();
            }
        };
        String listSignature="";
        // Jump to letter: first the letters of the whole list, then the songs of the chosen one.
        boolean choosingLetter, lettersFailed;
        String letter;
        List<MediaBrowser.MediaItem> letterSongs=Collections.emptyList();
        int listStartBeforeLetters;
        List<Integer> pagesBeforeLetters=Collections.emptyList();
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
                    scheduleQueue();
                } else if(event==Lifecycle.Event.ON_STOP || event==Lifecycle.Event.ON_DESTROY) {
                    visible=false;
                    session.ui.removeCallbacks(refreshQueue);
                    if(event==Lifecycle.Event.ON_DESTROY){destroyed=true;generation++;}
                }
            });
        }

        /** Only the tabs are refreshed. An open playlist or album is left alone, because
         * any new template can stop the car's list while it is still gliding. */
        void refreshCatalog() {
            if (tabs && visible && !destroyed && !session.closed) invalidate();
        }

        /** The header of the tabs shows the playing cover. */
        void refreshHeader() {
            if (session.currentArtwork() != shownCover) refreshCatalog();
        }

        private boolean isArtistPage() {
            return target.startsWith("/artist/") || target.startsWith("/onlyfy-local/artist/");
        }
        void connectionChanged(){
            if(session.controller==null){generation++;loading=false;loadingMore=false;preparingList=false;loaded=false;failed=true;artistReady=false;}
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
            if(loading||failed||playPending||!loaded||(isArtistPage()&&!artistReady))return;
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
                        androidx.car.app.CarToast.makeText(getCarContext(),Texts.t(message),androidx.car.app.CarToast.LENGTH_SHORT).show();
                }
            }));
        }
        private void loadMoreSongs(){
            if(loading||loadingMore||playPending||nextCursor==null||session.controller==null||(isArtistPage()&&!artistReady))return;
            JSONObject cursor=nextCursor;
            int token=generation;
            // A page can arrive in parts; ask only for the songs it still misses.
            int tracks=tabs?CatalogPagination.DEFAULT_BATCH:choosingLetter?LETTERS_BATCH:
                Math.max(1,preparedPage+pageSize-catalogRows().size());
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
                    nextCursor=continuation!=null&&!response.optBoolean("complete")&&!cursor.toString().equals(continuation.toString())?continuation:null;
                }
                if(preparingList){
                    boolean progress=ok&&(nextCursor==null||items.size()>before);
                    if(progress)failedLoads=0;
                    prepareList(token,progress);
                    return;
                }
                if(choosingLetter){
                    readLetters(token,ok&&(nextCursor==null||items.size()>before));
                    return;
                }
                if(visible&&!playPending&&ok&&requestedPage>=0){
                    int buffered=catalogRows().size()-requestedPage;
                    if(buffered>0){
                        openPage(requestedPage);
                        return;
                    }
                    if(nextCursor!=null){
                        loadMoreSongs();
                        return;
                    }
                }
                if(visible&&requestedPage>=0&&!ok)androidx.car.app.CarToast.makeText(getCarContext(),Texts.t("Could not load more tracks"),androidx.car.app.CarToast.LENGTH_SHORT).show();
                requestedPage=-1;
                refreshCatalog();
            }));
        }
        static final int LETTERS_BATCH=100, LETTERS_SHOWN=40;
        private void openLetters(){
            if(tabs||choosingLetter||letter!=null||loading||loadingMore||preparingList||playPending)return;
            listStartBeforeLetters=listStart;
            pagesBeforeLetters=new ArrayList<>(earlierPages);
            showLetters();
        }
        private void showLetters(){
            pageRevision++;
            preparingList=false;
            preparedPage=0;choosingLetter=true;letter=null;letterSongs=Collections.emptyList();catalogSource=null;
            lettersFailed=false;failedLoads=0;
            pageBack.setEnabled(true);
            readLetters(generation,true);
        }
        /** A letter can stand anywhere in the list, so the whole list is read first. */
        private void readLetters(int token,boolean progress){
            if(!choosingLetter)return;
            if(progress)failedLoads=0;
            if(nextCursor!=null){
                if(progress){
                    if(!loadingMore)loadMoreSongs();
                }else if(++failedLoads<LOAD_ATTEMPTS){
                    session.ui.postDelayed(()->{
                        if(token==generation&&!destroyed&&!session.closed&&choosingLetter&&!loadingMore)loadMoreSongs();
                    },LOAD_RETRY_MS);
                }else lettersFailed=true;
            }
            invalidate();
        }
        private void chooseLetter(String name,List<MediaBrowser.MediaItem> songs){
            if(!visible||destroyed||!choosingLetter||playPending)return;
            choosingLetter=false;letter=name;letterSongs=songs;catalogSource=null;
            earlierPages.clear();listStart=0;
            preparePage(0);
        }
        /** Back: from the songs of a letter to the letters, and from there to the list as it was. */
        private boolean leaveLetter(){
            if(choosingLetter){
                choosingLetter=false;
                earlierPages.clear();earlierPages.addAll(pagesBeforeLetters);
                listStart=listStartBeforeLetters;
                preparePage(listStart);
                return true;
            }
            if(letter==null||hasPreviousPage()||preparingList&&preparedPage>listStart)return false;
            showLetters();
            return true;
        }
        private SectionedItemTemplate letters(SectionedItemTemplate.Builder b){
            if(lettersFailed)return b.addSection(new RowSection.Builder().setTitle(title)
                .addItem(new Row.Builder().setTitle(Texts.t("Could not load more songs")).build())
                .addItem(button("Retry loading",R.drawable.ic_car_library,this::showLetters)).build()).build();
            if(nextCursor!=null)return b.setLoading(true).build();
            b.setScrollStatePersistenceStrategy(SectionedItemTemplate.SCROLL_STATE_RESET_TO_TOP);
            int tiles=limit(ConstraintManager.CONTENT_LIMIT_TYPE_GRID,LETTERS_SHOWN),rows=limit(ConstraintManager.CONTENT_LIMIT_TYPE_LIST,LETTERS_SHOWN);
            Map<String,List<MediaBrowser.MediaItem>> letters=SongLetters.groups(catalogRows(),
                item->text(item.getDescription().getTitle()),Math.max(tiles,rows));
            // A car that allows only a few tiles gets rows, so letters need not share a place.
            if(letters.size()>tiles){
                RowSection.Builder section=new RowSection.Builder().setTitle(Texts.t("Jump to letter"));
                letters.forEach((name,songs)->section.addItem(new Row.Builder().setTitle(name).addText(String.valueOf(songs.size()))
                    .setOnClickListener(()->chooseLetter(name,songs)).build()));
                return b.addSection(section.build()).build();
            }
            GridSection.Builder section=new GridSection.Builder().setTitle(Texts.t("Jump to letter"));
            letters.forEach((name,songs)->section.addItem(new GridItem.Builder().setTitle(String.valueOf(songs.size()))
                .setImage(new CarIcon.Builder(IconCompat.createWithBitmap(CarMediaService.letterIcon(name,128)))
                    .setTint(CarColor.DEFAULT).build(),GridItem.IMAGE_TYPE_ICON)
                .setOnClickListener(()->chooseLetter(name,songs)).build()));
            return b.addSection(section.build()).build();
        }
        /** Read one page of songs, then its covers, before replacing the loading screen.
         * Nothing else is read until Next songs is tapped, so the car is left alone while scrolling. */
        private void prepareList(int token,boolean progress){
            if(!preparingList)return;
            if(nextCursor!=null&&catalogRows().size()<preparedPage+pageSize){
                if(progress){
                    loadMoreSongs();
                    if(loadingMore)return;
                }else if(++failedLoads<LOAD_ATTEMPTS){
                    session.ui.postDelayed(()->{
                        if(token==generation&&!destroyed&&!session.closed)prepareList(token,true);
                    },LOAD_RETRY_MS);
                    return;
                }
                // Offer the songs already read, with Retry loading below them.
                loadMoreFailed=true;
            }
            int revision=pageRevision;
            loadCovers(preparedPage,()->{if(token==generation&&revision==pageRevision)showList(true);});
        }
        private void showList(boolean ready){
            if(!preparingList||destroyed||session.closed)return;
            preparingList=false;
            pageRevision++;
            if(ready&&preparedPage>listStart){
                if(catalogRows().size()>preparedPage){
                    boolean stopped=loadMoreFailed;
                    goToPage(preparedPage);
                    loadMoreFailed=stopped;
                }else if(loadMoreFailed)
                    androidx.car.app.CarToast.makeText(getCarContext(),Texts.t("Could not load more songs"),androidx.car.app.CarToast.LENGTH_SHORT).show();
            }
            pageBack.setEnabled(letter!=null||hasPreviousPage());
            // The loading screen already returned the list to its top.
            resetScroll=false;
            invalidate();
        }
        /** Show the loading screen, then the page that starts at this song. */
        private void preparePage(int start){
            pageRevision++;
            preparedPage=start;
            pageBack.setEnabled(letter!=null||start>listStart||hasPreviousPage());
            loadMoreFailed=false;
            failedLoads=0;
            preparingList=true;
            invalidate();
            prepareList(generation,true);
        }
        private void retryLoading(){
            if(tabs){loadMoreSongs();return;}
            if(preparingList||loading||loadingMore||playPending||nextCursor==null)return;
            preparePage(listStart);
        }
        private void loadCovers(int start,Runnable ready){
            List<Uri> covers=new ArrayList<>();
            List<MediaBrowser.MediaItem> rows=catalogRows();
            for(MediaBrowser.MediaItem item:rows.subList(Math.min(start,rows.size()),
                Math.min(start+pageSize,rows.size())))
                if(item.getDescription().getIconUri()!=null)covers.add(item.getDescription().getIconUri());
            CarArtworkProvider.prefetch(session.app,covers,COVER_WAIT_MS,session.ui,ready);
        }
        private void openPage(int start){
            goToPage(start);
            invalidate();
        }
        private void resetPages(){
            pageRevision++;
            listStart=0;requestedPage=-1;earlierPages.clear();pageBack.setEnabled(false);resetScroll=true;loadMoreFailed=false;
        }
        private void goToPage(int start){
            pageRevision++;
            earlierPages.addLast(listStart);
            listStart=start;
            requestedPage=-1;
            pageBack.setEnabled(true);resetScroll=true;loadMoreFailed=false;
        }
        private boolean hasPreviousPage(){
            return !earlierPages.isEmpty();
        }
        private void previousPage(){
            if(playPending||preparingList)return;
            if(earlierPages.isEmpty())return;
            pageRevision++;
            listStart=earlierPages.removeLast();
            requestedPage=-1;
            // Its songs and covers are still in memory, so this opens at once.
            if(!tabs){preparePage(listStart);return;}
            pageBack.setEnabled(hasPreviousPage());
            resetScroll=true;
            loadMoreFailed=false;
            invalidate();
        }
        private void nextPage(int end){
            if(requestedPage>=0||preparingList)return;
            if(!tabs){
                if(catalogRows().size()>end||nextCursor!=null)preparePage(end);
                // Spotify turned out to have no more songs: remove the button.
                else invalidate();
            }else if(catalogRows().size()>end){
                openPage(end);
            }else if(nextCursor!=null){
                requestedPage=end;
                loadMoreSongs();
            }
        }
        void load() {
            if(destroyed||session.closed||session.controller==null||loading)return;
            final boolean search="search".equals(target);
            final String wanted=search?query:target;
            if(search&&wanted.isEmpty()){session.app.carBrowse.cancelInteractiveBrowse();loaded=true;items=Collections.emptyList();invalidate();return;}
            int token=++generation;queueRefreshing=false;
            nextCursor=null;loadingMore=false;preparingList=false;failedLoads=0;preparedPage=0;resetPages();
            choosingLetter=false;letter=null;letterSongs=Collections.emptyList();catalogSource=null;
            items=Collections.emptyList();
            loading=true;failed=false;loaded=true;artistReady=false;
            pageSize=session.app.carListSize();
            session.app.carBrowse.requestLatestBrowse(search?"searchBrowse":"browse",wanted,browseSource,
                tabs?CatalogPagination.DEFAULT_BATCH:pageSize,response->{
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
                        preparingList=true;
                        // Spotify's own row count confirms that nothing is left to read.
                        if(response.optBoolean("complete"))nextCursor=null;
                        prepareList(token,true);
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
            if(session.controller==null||failed||playPending||!loaded||(isArtistPage()&&!artistReady)||!items.contains(item))return;
            if(item.isPlayable()){
                if(item.getMediaId().startsWith(CarBrowseBridge.PLAY)){playList(item.getMediaId().substring(CarBrowseBridge.PLAY.length()));return;}
                if(!item.getMediaId().startsWith(CarBrowseBridge.PREFIX))return;
                playPending=true;invalidate();
                int token=generation;
                session.app.carBrowse.requestFromList("play",item.getMediaId().substring(CarBrowseBridge.PREFIX.length()),"search".equals(target)?query:target,response->session.ui.post(()->{
                    if(destroyed||session.closed||generation!=token)return;
                    playPending=false;invalidate();
                    if(response!=null&&response.optBoolean("ok"))session.player();
                    else androidx.car.app.CarToast.makeText(getCarContext(),Texts.t("Could not play song"),androidx.car.app.CarToast.LENGTH_SHORT).show();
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
                row.addText(Texts.t(kind));
            }
            if(!text(d.getSubtitle()).isEmpty())row.addText(text(d.getSubtitle()));
            if((!isArtistPage()||artistReady) && (item.isPlayable() || depth<3))row.setOnClickListener(()->choose(item));
            return row.build();
        }
        Row button(String name,int res,Runnable callback) {
            return new Row.Builder().setTitle(Texts.t(name)).setImage(icon(getCarContext(),res))
                .setOnClickListener(callback::run).build();
        }
        int limit(int type,int cap) {
            try{return Math.max(1,Math.min(cap,getCarContext().getCarService(ConstraintManager.class).getContentLimit(type)));}
            catch(RuntimeException ignored){return Math.min(cap,30);}
        }
        private SectionedItemTemplate.Builder sectionTemplate() {
            SectionedItemTemplate.Builder b=new SectionedItemTemplate.Builder();
            // An open playlist is never refreshed for a new song, so its button has no cover to go stale.
            Bitmap cover=tabs?session.currentArtwork():null;
            shownCover=cover;
            // API 9 supplies its own playback entry when we have no cover.
            if (session.controller!=null)
                b.addAction(playbackAction(session::player,cover,icon(getCarContext(),R.drawable.ic_car_now_playing)));
            return b;
        }
        private List<MediaBrowser.MediaItem> catalogRows(){
            if(catalogSource==items)return catalogTracks;
            List<MediaBrowser.MediaItem> rows=new ArrayList<>();
            for(MediaBrowser.MediaItem item:letter==null?items:letterSongs)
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
            if((loading&&items.isEmpty())||playPending||preparingList){
                // Start a new list at the top from here. A list that itself asks to
                // reset can be pulled back up by the host while it is being scrolled.
                // Starting a song also shows this screen and must keep the position.
                if(!tabs&&!playPending)b.setScrollStatePersistenceStrategy(SectionedItemTemplate.SCROLL_STATE_RESET_TO_TOP);
                return b.setLoading(true).build();
            }
            if(choosingLetter)return letters(b);
            // The library, queue and entity detail screens are plain lists.
            // Home alone uses the original shelf order with image tiles.
            final boolean home="home".equals(target);
            int budget=limit(ConstraintManager.CONTENT_LIMIT_TYPE_LIST,
                home?24:Integer.MAX_VALUE);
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
                // Playlists and albums show a short page of songs. A car whose own
                // row limit is lower still gets shorter pages, so no song is lost.
                boolean previousSongs=!tabs&&!artistPending&&hasPreviousPage()&&budget>=2;
                listControls=!tabs && !artistPending && playableList!=null && letter==null && budget>=(previousSongs?4:3);
                boolean jump=!tabs&&!artistPending&&letter==null&&(nextCursor!=null||display.size()>=SongLetters.FROM)&&
                    budget>=(listControls?2:0)+(previousSongs?1:0)+2;
                int controls=(listControls?2:0)+(jump?1:0)+(previousSongs?1:0);
                budget-=controls;
                if(artistPending)budget=Math.max(0,budget-1);
                b.setScrollStatePersistenceStrategy(resetScroll?SectionedItemTemplate.SCROLL_STATE_RESET_TO_TOP:
                    SectionedItemTemplate.SCROLL_STATE_PRESERVE_INDEX);
                resetScroll=false;
                int start=listStart;
                int available=display.size()-start;
                boolean hasCursor=nextCursor!=null;
                CatalogPagination.Window window=tabs?CatalogPagination.window(available,budget,hasCursor,loadMoreFailed):
                    CatalogPagination.page(available,budget,hasCursor,loadMoreFailed,pageSize);
                int count=window.tracks();
                int end=start+count;
                boolean hasNextPage=window.hasNextPage();
                boolean canRetry=window.canRetry();
                List<MediaBrowser.MediaItem> rendered=items;
                int token=generation;
                int revision=pageRevision;
                List<Object> source=java.util.Arrays.asList(token,revision,start,end,controls,hasNextPage,canRetry);
                // Identity of the list itself matters: a new list always means new rows.
                boolean reusable=!tabs&&!artistPending&&budget>1;
                if(reusable&&builtSection!=null&&builtItems==rendered&&source.equals(builtFrom)){
                    b.addSection(builtSection);
                    return b.build();
                }
                if(!tabs)section.setTitle(letter==null?title:title+" · "+letter);
                if(artistPending){
                    if (loading) section.addItem(new Row.Builder().setTitle(Texts.t("Opening artist…")).build());
                    else section.addItem(button("Retry artist",R.drawable.ic_car_library,()->{lateRefreshes=0;load();invalidate();}));
                }
                if(listControls){
                    section.addItem(button("Play",R.drawable.ic_play,()->playList(playableList,false)));
                    section.addItem(button("Shuffle",R.drawable.ic_car_shuffle,()->playList(playableList,true)));
                }
                if(jump)section.addItem(button("Jump to letter",R.drawable.ic_car_letters,()->{
                    if(visible&&!destroyed&&token==generation&&revision==pageRevision)openLetters();
                }));
                if(previousSongs)section.addItem(button("Previous songs",R.drawable.ic_car_previous_page,()->{
                    if(visible&&!destroyed&&token==generation&&revision==pageRevision&&start==listStart&&!playPending)previousPage();
                }));
                for(int i=start;i<end;i++)section.addItem(row(display.get(i)));
                if(!artistPending&&hasNextPage){
                    String label=CarBrowseBridge.isLibraryList(target)?"Next items":"Next songs";
                    Runnable advance=()->{
                        if(visible&&!destroyed&&token==generation&&revision==pageRevision&&start==listStart&&!playPending)nextPage(end);
                    };
                    if(budget>1)section.addItem(button(label,R.drawable.ic_car_next_page,advance));
                    else b.clearActions().addAction(new Action.Builder().setIcon(icon(getCarContext(),R.drawable.ic_car_next_page))
                        .setOnClickListener(advance::run).build());
                }else if(!artistPending&&canRetry){
                    section.addItem(button("Retry loading",R.drawable.ic_car_library,this::retryLoading));
                }
                if(count>0||controls>0||canRetry||artistPending){
                    // The car reports every scroll of a list that has this listener. Playlists and
                    // albums have nothing to load while scrolling, so they do without it.
                    if(tabs)section.setOnItemVisibilityChangedListener((first,last)->{
                        if(!visible||destroyed||token!=generation||revision!=pageRevision||start!=listStart||artistPending)return;
                        if(items!=rendered)return;
                        int from=start+Math.max(0,first-controls),to=Math.min(end,start+last-controls+4);
                        if(from<to)session.loadArtwork(display.subList(from,to));
                        int buffered=catalogRows().size()-end;
                        boolean nearEnd=CatalogPagination.shouldPrefetch(last,controls,count,buffered,nextCursor!=null);
                        if(!nearEnd)loadMoreFailed=false;
                        if(nearEnd&&!loadMoreFailed&&!loadingMore&&requestedPage<0)
                            session.ui.post(()->{
                                if(visible&&!destroyed&&token==generation&&revision==pageRevision&&start==listStart&&items==rendered&&
                                    !loadingMore&&!playPending&&requestedPage<0)loadMoreSongs();
                            });
                    });
                    RowSection built=section.build();
                    boolean keep=reusable&&count>0;
                    builtSection=keep?built:null;
                    builtFrom=keep?source:null;
                    builtItems=keep?rendered:null;
                    b.addSection(built);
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
                Row.Builder status=new Row.Builder().setTitle(Texts.t(failed?"Could not load music":"No music found"));
                if(failed)status.addText(Texts.t(!tabs?"Page or song list did not finish loading. Tap to retry.":"library".equals(target)?"Could not read the library. Tap to retry.":"Check your connection and sign in on your phone"));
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
            }).setSearchHint(Texts.t("Songs, artists, albums")).setInitialSearchText(query).setShowKeyboardByDefault(reopenSearchKeyboard);
            ActionStrip.Builder actions=new ActionStrip.Builder();
            if(!query.isEmpty())
                actions.addAction(new Action.Builder().setTitle(Texts.t("Clear")).setOnClickListener(this::clearSearch).build());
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
                list.addItem(new Row.Builder().setTitle(Texts.t(failed?"Search failed — submit again":"No results")).build());
            return b.setItemList(list.build()).build();
        }
        Tab tab(String id,String label,int res){return new Tab.Builder().setContentId(id).setTitle(Texts.t(label)).setIcon(icon(getCarContext(),res)).build();}
        Template withTabs(Template content) {
            return new TabTemplate.Builder(new TabTemplate.TabCallback(){
                @Override public void onTabSelected(@NonNull String id){
                    if(tabs) select(id);
                    else { getScreenManager().popToRoot(); session.root.select(id); }
                }
            }).setHeaderAction(Action.APP_ICON)
                .addTab(tab("home","Home",R.drawable.ic_car_home))
                .addTab(tab("library","Library",R.drawable.ic_car_library))
                .addTab(tab("search","Search",R.drawable.ic_car_search))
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
            .setTitle(Texts.t("Now playing")).setStartHeaderAction(Action.BACK).build()).build();
    }
    private static final class PlayerScreen extends Screen {
        final CarSession session;
        PlayerScreen(CarSession session){super(session.getCarContext());this.session=session;}
        @Override @NonNull public Template onGetTemplate() {
            if(session.controller==null){
                if(session.failed)return new MessageTemplate.Builder(Texts.t("Could not connect to playback"))
                    .setHeader(new Header.Builder().setTitle("OnlyFy").setStartHeaderAction(Action.BACK).build())
                    .addAction(new Action.Builder().setTitle(Texts.t("Retry")).setOnClickListener(()->{session.connect();invalidate();}).build()).build();
                return new PaneTemplate.Builder(new Pane.Builder().setLoading(true).build())
                    .setHeader(new Header.Builder().setTitle("OnlyFy").setStartHeaderAction(Action.BACK).build()).build();
            }
            return playbackTemplate();
        }
    }
}


