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
        final Runnable refreshArt=()->{if(!this.closed&&controller!=null){Screen top=getCarContext().getCarService(ScreenManager.class).getTop();if(top instanceof CatalogScreen||top instanceof CatalogScreen.TrackRangesScreen)top.invalidate();}};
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
                if(!closed && controller!=null){
                    Screen top=getCarContext().getCarService(ScreenManager.class).getTop();
                    int shuffle=app.carBrowse.shuffleMode(),repeat=app.carBrowse.repeatMode();

                    if(shuffle!=lastShuffle||repeat!=lastRepeat){lastShuffle=shuffle;lastRepeat=repeat;if(top instanceof PlayerScreen)top.invalidate();}
                }
            }
            @Override public void onMetadataChanged(android.support.v4.media.MediaMetadataCompat metadata){
                if(!closed&&controller!=null){
                    Screen top=getCarContext().getCarService(ScreenManager.class).getTop();
                    if(top instanceof CatalogScreen)top.invalidate();
                }
            }
        };
        CatalogScreen root;
        boolean failed, closed;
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
            connect();
            // Start the web session as soon as the car actually selects OnlyFy,
            // overlapping renderer startup with the native media connection.
            ui.post(()->{if(!closed)try{app.ensureCarDisplay();}catch(RuntimeException error){android.util.Log.w("OnlyFyCar","Browser prewarm",error);}});
            if(SHOW_PLAYBACK.equals(intent.getAction()) || "androidx.car.app.media.action.SHOW_MEDIA_PLAYBACK".equals(intent.getAction())) {
                getCarContext().getCarService(ScreenManager.class).push(root);
                return new PlayerScreen(this);
            }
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
                            ((MediaPlaybackManager)getCarContext().getCarService(CarContext.MEDIA_PLAYBACK_SERVICE))
                                .registerMediaPlaybackToken(browser.getSessionToken());
                            controller=new MediaControllerCompat(app,browser.getSessionToken());
                            controller.registerCallback(playerChanges,ui);
                            PlaybackService.refresh();
                            changed();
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
        void player() {
            ScreenManager manager=getCarContext().getCarService(ScreenManager.class);
            if(!(manager.getTop() instanceof PlayerScreen))manager.push(new PlayerScreen(this));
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
                    ui.post(()->{if(closed)return;artPending.remove(uri);if(bitmap!=null){art.put(uri,bitmap);ui.removeCallbacks(refreshArt);ui.postDelayed(refreshArt,180);}});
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

    // A custom floating action requires both an icon and a non-default background.
    // Shared with the emulator model-construction test so validation cannot be skipped.
    static Action playbackAction(android.content.Context context,Runnable callback) {return playbackAction(context,callback,(Bitmap)null);}
    static Action playbackAction(android.content.Context context,Runnable callback,Bitmap artwork) {
        CarIcon image=new CarIcon.Builder(artwork==null?IconCompat.createWithResource(context,R.drawable.ic_car_now_playing):IconCompat.createWithBitmap(artwork)).build();
        CarColor background=CarColor.BLUE;
        if(artwork!=null){
            // Blend the host's surrounding button surface into the cover's edge.
            int edge=artwork.getPixel(artwork.getWidth()/2,0);
            int opaque=Color.rgb(Color.red(edge),Color.green(edge),Color.blue(edge));
            background=CarColor.createCustom(opaque,opaque);
        }
        return new Action.Builder()
            .setIcon(image)
            .setBackgroundColor(background)
            .setOnClickListener(callback::run).build();
    }

    static GridSection nowPlayingTile(CarIcon image,Runnable callback) {
        return new GridSection.Builder().setItemSize(GridSection.ITEM_SIZE_LARGE)
            .addItem(new GridItem.Builder().setTitle("Now playing").setImage(image,GridItem.IMAGE_TYPE_LARGE)
                .setOnClickListener(callback::run).build()).build();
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
        boolean continuationFailed;
        String listSignature="";
        final Runnable refreshQueue=new Runnable(){@Override public void run(){
            if(!visible||destroyed||!tabs||"search".equals(target))return;
            refreshQueueSnapshot();
            session.ui.postDelayed(this,"queue".equals(target)?3000:6000);
        }};
        int generation=0, lateRefreshes=0;
        List<MediaBrowser.MediaItem> items=Collections.emptyList();
        CatalogScreen(CarSession session,String target,String title,int depth) {
            super(session.getCarContext());
            this.session=session;this.target=target;this.title=title;this.depth=depth;tabs=depth==0;
            getLifecycle().addObserver((LifecycleEventObserver)(source,event)->{
                if(event==Lifecycle.Event.ON_START) {
                    visible=true;
                    if(session.controller!=null && (!loaded || "queue".equals(target) || "library".equals(target)))load();
                    scheduleQueue();
                } else if(event==Lifecycle.Event.ON_STOP) {visible=false;session.ui.removeCallbacks(refreshQueue);}
                else if(event==Lifecycle.Event.ON_DESTROY) {visible=false;destroyed=true;generation++;session.ui.removeCallbacks(refreshQueue);}
            });
        }
        void connectionChanged(){
            if(session.controller==null){generation++;loading=false;loadingMore=false;loaded=false;failed=true;}
            else if(!loaded && !loading)load();
            invalidate();
        }
        void select(String id) {
            if(!CarBrowseBridge.SECTIONS.containsKey(id))return;

            generation++;lateRefreshes=0;nextCursor=null;loadingMore=false;playPending=false;target=id;title=CarBrowseBridge.SECTIONS.get(id);
            query="";items=Collections.emptyList();loading=false;loaded=false;failed=false;listSignature="";queueRefreshing=false;
            // Switch the selected tab on the first tap, before its catalog request.
            invalidate();scheduleQueue();
            final int selectedGeneration=generation;
            session.app.carBrowse.cancelInteractiveBrowse();
            session.ui.post(()->{if(!destroyed&&id.equals(target)&&selectedGeneration==generation)load();});
        }
        void scheduleQueue(){
            session.ui.removeCallbacks(refreshQueue);
            if(visible&&tabs&&!"search".equals(target))session.ui.postDelayed(refreshQueue,"queue".equals(target)?3000:6000);
        }
        void refreshQueueSnapshot(){
            if(!visible||!tabs||loading||playPending||queueRefreshing||session.controller==null||session.closed)return;
            if(failed && items.isEmpty()){load();return;}
            final int token=generation;
            final String section=target;
            queueRefreshing=true;
            session.app.carBrowse.requestVisibleSnapshot("queue".equals(section)?"queueSnapshot":"tabSnapshot",section,response->session.ui.post(()->{
                if(token!=generation||destroyed||session.closed)return;
                queueRefreshing=false;
                if(!visible||!section.equals(target)||response==null||!response.optBoolean("ok"))return;
                String signature=String.valueOf(response.optJSONArray("items"));
                List<MediaBrowser.MediaItem> refreshed=CarBrowseBridge.items(response);
                // A passive home/library snapshot may contain only mounted rows.
                if(!"queue".equals(section)&&!refreshed.isEmpty()&&refreshed.size()<items.size())return;
                if(!signature.equals(listSignature)||failed){
                    listSignature=signature;items=refreshed;failed=false;
                    session.loadArtwork(items);invalidate();
                }
            }));
        }
        void playList(String list){playList(list,false);}
        void playList(String list,boolean shuffled){
            if(loading||failed||playPending||!loaded)return;
            playPending=true;invalidate();
            final int token=generation;
            session.app.carBrowse.requestFromList("playList",list,target,shuffled,response->session.ui.post(()->{
                if(destroyed||session.closed||token!=generation)return;
                playPending=false;invalidate();
                if(response!=null&&response.optBoolean("ok")){
                    session.player();
                    if(!response.optBoolean("modeApplied",true))androidx.car.app.CarToast.makeText(getCarContext(),"Playback started; shuffle could not be changed",androidx.car.app.CarToast.LENGTH_SHORT).show();
                } else androidx.car.app.CarToast.makeText(getCarContext(),response!=null&&"shuffle_not_ready".equals(response.optString("reason"))?"Shuffle is not ready. Tap Shuffle again.":response!=null&&response.optBoolean("requested")?"Playback requested; waiting for music":"Could not start list",androidx.car.app.CarToast.LENGTH_SHORT).show();
            }));
        }
        void loadMoreSongs(){
            if(loading||loadingMore||playPending||nextCursor==null||session.controller==null)return;
            JSONObject cursor=nextCursor;
            int token=generation;
            loadingMore=true;
            continuationFailed=false;
            session.app.carBrowse.requestNextPage(target,cursor,response->session.ui.post(()->{
                if(destroyed||session.closed||generation!=token)return;
                loadingMore=false;
                continuationFailed=response==null||!response.optBoolean("ok");
                if(!continuationFailed){
                    items=CarBrowseBridge.items(response);
                    JSONObject continuation=response.optJSONObject("nextCursor");
                    nextCursor=continuation!=null&&!cursor.toString().equals(continuation.toString())?continuation:null;
                    prefetchTracks();
                }
                invalidate();
                Screen top=getScreenManager().getTop();
                if(top instanceof TrackRangesScreen)top.invalidate();
            }));
        }
        private void prefetchTracks(){
            if(nextCursor==null||destroyed||session.closed)return;
            int token=generation;
            session.ui.post(()->{
                if(destroyed||session.closed||token!=generation)return;
                Screen top=getScreenManager().getTop();
                if(top==this||top instanceof TrackRangesScreen)loadMoreSongs();
            });
        }
        void load() {
            if(destroyed||session.closed||session.controller==null||loading)return;
            final boolean search="search".equals(target);
            final String wanted=search?query:target;
            if(search&&wanted.isEmpty()){session.app.carBrowse.cancelInteractiveBrowse();loaded=true;items=Collections.emptyList();invalidate();return;}
            int token=++generation;queueRefreshing=false;
            nextCursor=null;loadingMore=false;continuationFailed=false;
            loading=true;failed=false;loaded=true;
            session.app.carBrowse.requestLatestBrowse(search?"searchBrowse":"browse",wanted,browseSource,response->{
                session.ui.post(()->{
                    if(destroyed||session.closed||token!=generation)return;
                    boolean ok=response!=null&&response.optBoolean("ok");
                    if(ok){items=CarBrowseBridge.items(response);nextCursor=response.optJSONObject("nextCursor");listSignature=String.valueOf(response.optJSONArray("items"));session.loadArtwork(items);}
                    else {items=Collections.emptyList();nextCursor=null;}
                    loading=false;failed=!ok;
                    if(ok)prefetchTracks();
                    invalidate();
                    // A header can mount before the song rows; keep Play available
                    // and refresh the details once more without another tap.
                    if(ok && ((depth>0 && items.size()==1 && items.get(0).getMediaId().startsWith(CarBrowseBridge.PLAY)) || (search && items.isEmpty() && response.optBoolean("needsRefresh"))) && lateRefreshes++<2)
                        session.ui.postDelayed(()->{if(visible&&!destroyed&&token==generation&&!loading)load();},1200L);
                });
            });
        }
        void submit(String value) {
            String trimmed=value==null?"":value.trim();
            if(trimmed.length()>160)trimmed=trimmed.substring(0,160);
            generation++;lateRefreshes=0;nextCursor=null;playPending=false;query=trimmed;items=Collections.emptyList();loading=false;loaded=false;failed=false;
            load();invalidate();
        }
        void choose(MediaBrowser.MediaItem item) {
            if(session.controller==null||loading||failed||playPending||!loaded)return;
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
        Row row(MediaBrowser.MediaItem item) {
            MediaDescription d=item.getDescription();
            Row.Builder row=new Row.Builder().setTitle(text(d.getTitle()))
                .setImage(artwork(session,getCarContext(),d),Row.IMAGE_TYPE_SMALL);
            if("search".equals(target)){
                String href=item.getMediaId().startsWith(CarBrowseBridge.PREFIX)
                    ?item.getMediaId().substring(CarBrowseBridge.PREFIX.length()):"";
                String kind=href.startsWith("/album/")||href.startsWith("/onlyfy-local/album/")?"Album":
                    href.startsWith("/artist/")||href.startsWith("/onlyfy-local/artist/")?"Artist":
                    href.startsWith("/playlist/")||href.startsWith("/onlyfy-local/playlist/")?"Playlist":"Song";
                row.addText(kind);
            }
            if(!text(d.getSubtitle()).isEmpty())row.addText(text(d.getSubtitle()));
            if(item.isPlayable() || depth<3)row.setOnClickListener(()->choose(item));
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
            // API 9 hosts supply the playback surface alongside the catalog.
            if(session.controller!=null&&getCarContext().getCarAppApiLevel()<9)
                b.addAction(playbackAction(getCarContext(),session::player,session.currentArtwork()));
            return b;
        }
        private List<MediaBrowser.MediaItem> catalogRows(){
            List<MediaBrowser.MediaItem> rows=new ArrayList<>();
            for(MediaBrowser.MediaItem item:items)
                if(!item.getMediaId().startsWith(CarBrowseBridge.PLAY))rows.add(item);
            return rows;
        }
        SectionedItemTemplate sections() {
            SectionedItemTemplate.Builder b=sectionTemplate();
            if(session.controller==null) {
                if(session.failed)b.addSection(new RowSection.Builder().addItem(button("Reconnect",R.drawable.ic_car_home,session::connect)).build());
                else b.setLoading(true);
                return b.build();
            }
            if(loading||playPending)return b.setLoading(true).build();
            // The library, queue and entity detail screens are plain lists.
            // Home alone uses the original shelf order with image tiles.
            final boolean home="home".equals(target);
            int budget=limit(ConstraintManager.CONTENT_LIMIT_TYPE_LIST,home?24:Integer.MAX_VALUE);
            int gridBudget=limit(ConstraintManager.CONTENT_LIMIT_TYPE_GRID,18);
            String list=null;
            for(MediaBrowser.MediaItem item:items)if(item.getMediaId().startsWith(CarBrowseBridge.PLAY)){list=item.getMediaId().substring(CarBrowseBridge.PLAY.length());break;}
            final String playableList=list;
            final boolean listControls=!tabs && playableList!=null && budget>=2;
            if(listControls)budget=Math.max(1,budget-2);
            List<MediaBrowser.MediaItem> display=catalogRows();
            if(!home){
                RowSection.Builder section=new RowSection.Builder();
                boolean overflow=display.size()>budget||nextCursor!=null;
                int count=Math.min(display.size(),budget-(overflow?1:0));
                int controls=(listControls?2:0)+(overflow?1:0);
                int token=generation;
                if(!tabs)section.setTitle(title);
                if(listControls){
                    section.addItem(button("Play",R.drawable.ic_play,()->playList(playableList,false)));
                    section.addItem(button("Shuffle",R.drawable.ic_car_shuffle,()->playList(playableList,true)));
                }
                if(overflow)section.addItem(button("Browse all tracks",R.drawable.ic_car_queue,()->
                    getScreenManager().push(new TrackRangesScreen(0,-1))));
                for(int i=0;i<count;i++)section.addItem(row(display.get(i)));
                if(count>0||controls>0){
                    section.setOnItemVisibilityChangedListener((first,last)->{
                        if(!visible||destroyed||token!=generation)return;
                        int from=Math.max(0,first-controls),to=Math.min(count,last-controls+4);
                        if(from<to)session.loadArtwork(display.subList(from,to));
                    });
                    b.addSection(section.build());
                }
            } else {
                b.addSection(nowPlayingTile(session.playingIcon(getCarContext()),session::player));
                gridBudget--;
                // Consecutive groups preserve the page's actual section order.
                int remaining=23;
                for(int offset=0;offset<display.size()&&remaining>0;){
                    MediaBrowser.MediaItem first=display.get(offset);
                    String heading=group(first.getDescription(),"");
                    boolean tiles=first.isBrowsable()&&depth<3&&gridBudget>0;
                    int end=offset+1;
                    while(end<display.size()&&end-offset<remaining&&
                          group(display.get(end).getDescription(),"").equals(heading)&&
                          (display.get(end).isBrowsable()&&depth<3&&gridBudget>0)==tiles)end++;
                    int count=Math.min(end-offset,remaining);
                    if(tiles) {
                        count=Math.min(count,gridBudget);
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
        private final class TrackRangesScreen extends Screen {
            final int from, to;

            TrackRangesScreen(int from,int to){
                super(CatalogScreen.this.getCarContext());
                this.from=from;this.to=to;
            }

            @Override @NonNull public Template onGetTemplate() {
                List<MediaBrowser.MediaItem> tracks=catalogRows();
                int end=to<0?tracks.size():Math.min(to,tracks.size());
                int limit=limit(ConstraintManager.CONTENT_LIMIT_TYPE_LIST,Integer.MAX_VALUE);
                boolean fetchMore=to<0&&nextCursor!=null;
                int rowsAvailable=limit-(fetchMore?1:0);
                RowSection.Builder section=new RowSection.Builder().setTitle(title);
                if(end-from<=rowsAvailable){
                    for(int i=from;i<end;i++)section.addItem(row(tracks.get(i)));
                    section.setOnItemVisibilityChangedListener((first,last)->{
                        int start=from+Math.max(0,first),stop=Math.min(end,from+last+4);
                        if(start<stop)session.loadArtwork(tracks.subList(start,stop));
                    });
                    if(from<end)session.loadArtwork(tracks.subList(from,Math.min(end,from+8)));
                }else if(rowsAvailable>0){
                    int rangeSize=Math.max(limit,(end-from+rowsAvailable-1)/rowsAvailable);
                    for(int i=from;i<end;i+=rangeSize){
                        int first=i,last=Math.min(i+rangeSize,end);
                        section.addItem(button("Tracks "+(first+1)+"–"+last,R.drawable.ic_car_queue,()->
                            getScreenManager().push(new TrackRangesScreen(first,last))));
                    }
                }
                if(fetchMore){
                    if(continuationFailed)section.addItem(button("Retry loading tracks",R.drawable.ic_car_queue,()->{
                        loadMoreSongs();invalidate();
                    }));
                    else{
                        section.addItem(new Row.Builder().setTitle("Loading more tracks…").build());
                        if(!loadingMore)session.ui.post(()->{
                            if(getScreenManager().getTop()==this)loadMoreSongs();
                        });
                    }
                }
                return withTabs(sectionTemplate().addSection(section.build()).build());
            }
        }
        SearchTemplate search() {
            SearchTemplate.Builder b=new SearchTemplate.Builder(new SearchTemplate.SearchCallback(){
                @Override public void onSearchSubmitted(@NonNull String value){submit(value);}
                @Override public void onSearchTextChanged(@NonNull String value){
                    if(value.isEmpty()&&!query.isEmpty())submit("");
                }
            }).setSearchHint("Songs, artists, albums").setInitialSearchText(query).setShowKeyboardByDefault(false);
            if(loading||playPending)return b.setLoading(true).build();
            ItemList.Builder list=new ItemList.Builder();
            int budget=limit(ConstraintManager.CONTENT_LIMIT_TYPE_LIST,Integer.MAX_VALUE);
            List<MediaBrowser.MediaItem> results=items;
            int count=Math.min(results.size(),budget);
            for(int i=0;i<count;i++)list.addItem(row(results.get(i)));
            if(count<budget&&session.controller!=null&&(query.isEmpty()||count>0))
                list.addItem(new Row.Builder().setTitle("Now playing").setImage(session.playingIcon(getCarContext()),Row.IMAGE_TYPE_LARGE).setOnClickListener(session::player).build());
            else if(session.failed&&count<budget)list.addItem(button("Reconnect",R.drawable.ic_car_home,session::connect));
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


