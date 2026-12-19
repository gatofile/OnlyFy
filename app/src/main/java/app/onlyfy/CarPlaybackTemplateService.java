package app.onlyfy;

import android.content.ComponentName;
import android.content.Intent;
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
    private static final String SHOW_PLAYBACK = "androidx.car.app.media.action.SHOW_MEDIA_PLAYBACK";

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
        CatalogScreen root;
        boolean failed, closed;
        @Override @NonNull public Screen onCreateScreen(@NonNull Intent intent) {
            app = (FyApp)getCarContext().getApplicationContext();
            getLifecycle().addObserver((LifecycleEventObserver)(source,event)->{
                if(event==Lifecycle.Event.ON_DESTROY) {
                    closed=true;
                    if(browser!=null)browser.disconnect();
                    controller=null;
                }
            });
            root = new CatalogScreen(this, "home", "Home", 0);
            connect();
            if(SHOW_PLAYBACK.equals(intent.getAction())) {
                getCarContext().getCarService(ScreenManager.class).push(root);
                return new PlayerScreen(this);
            }
            return root;
        }
        void connect() {
            if(closed)return;
            failed=false;
            if(browser!=null)browser.disconnect();
            controller=null;
            browser = new MediaBrowserCompat(app,new ComponentName(app,CarMediaService.class),
                new MediaBrowserCompat.ConnectionCallback() {
                    @Override public void onConnected() {
                        if(closed)return;
                        try {
                            ((MediaPlaybackManager)getCarContext().getCarService(CarContext.MEDIA_PLAYBACK_SERVICE))
                                .registerMediaPlaybackToken(browser.getSessionToken());
                            controller=new MediaControllerCompat(app,browser.getSessionToken());
                            PlaybackService.refresh();
                            changed();
                        } catch(Exception error) { unavailable(); }
                    }
                    @Override public void onConnectionFailed(){unavailable();}
                    @Override public void onConnectionSuspended(){unavailable();}
                },null);
            browser.connect();
        }
        void unavailable(){ if(!closed){controller=null;failed=true;changed();} }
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
        void queue() {
            getCarContext().getCarService(ScreenManager.class).popToRoot();
            root.select("queue");
        }
        @Override public void onNewIntent(@NonNull Intent intent) {
            super.onNewIntent(intent);
            if(SHOW_PLAYBACK.equals(intent.getAction()))player();
        }
    }

    private static CarIcon icon(CarContext c,int res) {
        return new CarIcon.Builder(IconCompat.createWithResource(c,res)).build();
    }
    private static CarIcon artwork(CarContext c,MediaDescription d) {
        if(d.getIconBitmap()!=null)return new CarIcon.Builder(IconCompat.createWithBitmap(d.getIconBitmap())).build();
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
        String target,title,query="";
        boolean loading, loaded, failed, destroyed;
        int generation=0;
        List<MediaBrowser.MediaItem> items=Collections.emptyList();
        CatalogScreen(CarSession session,String target,String title,int depth) {
            super(session.getCarContext());
            this.session=session;this.target=target;this.title=title;this.depth=depth;tabs=depth==0;
            getLifecycle().addObserver((LifecycleEventObserver)(source,event)->{
                if(event==Lifecycle.Event.ON_START) {
                    if(session.controller!=null && (!loaded || "queue".equals(target)))load();
                } else if(event==Lifecycle.Event.ON_DESTROY) {destroyed=true;generation++;}
            });
        }
        void connectionChanged(){
            if(session.controller==null){generation++;loading=false;loaded=false;failed=true;}
            else if(!loaded && !loading)load();
            invalidate();
        }
        void select(String id) {
            if(!CarBrowseBridge.SECTIONS.containsKey(id) || id.equals(target))return;
            generation++;target=id;title=CarBrowseBridge.SECTIONS.get(id);
            query="";items=Collections.emptyList();loading=false;loaded=false;failed=false;
            load();invalidate();
        }
        void load() {
            if(destroyed||session.closed||session.controller==null||loading)return;
            final boolean search="search".equals(target);
            final String wanted=search?query:target;
            if(search&&wanted.isEmpty()){loaded=true;items=Collections.emptyList();invalidate();return;}
            int token=++generation;
            JSONObject cache=session.app.carBrowse.cached(wanted);
            if(cache!=null)items=CarBrowseBridge.items(cache);
            loading=true;failed=false;loaded=true;
            session.app.carBrowse.request(search?"searchBrowse":"browse",wanted,response->{
                session.ui.post(()->{
                    if(destroyed||session.closed||token!=generation)return;
                    boolean ok=response!=null&&response.optBoolean("ok");
                    if(ok)items=CarBrowseBridge.items(response);
                    loading=false;failed=!ok;
                    invalidate();
                });
            });
        }
        void submit(String value) {
            String trimmed=value==null?"":value.trim();
            if(trimmed.length()>160)trimmed=trimmed.substring(0,160);
            generation++;query=trimmed;items=Collections.emptyList();loading=false;loaded=false;failed=false;
            load();invalidate();
        }
        void choose(MediaBrowser.MediaItem item) {
            if(session.controller==null)return;
            if(item.isPlayable()){
                session.controller.getTransportControls().playFromMediaId(item.getMediaId(),null);
                session.player();
            } else if(depth<3 && item.getMediaId().startsWith(CarBrowseBridge.PREFIX)) {
                getScreenManager().push(new CatalogScreen(session,item.getMediaId().substring(CarBrowseBridge.PREFIX.length()),
                    text(item.getDescription().getTitle()),depth+1));
            }
        }
        Row row(MediaBrowser.MediaItem item) {
            MediaDescription d=item.getDescription();
            Row.Builder row=new Row.Builder().setTitle(text(d.getTitle()))
                .setImage(artwork(getCarContext(),d),Row.IMAGE_TYPE_SMALL);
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
            catch(RuntimeException ignored){return cap;}
        }
        SectionedItemTemplate sections() {
            SectionedItemTemplate.Builder b=new SectionedItemTemplate.Builder();
            if(!tabs)b.setHeader(new Header.Builder().setTitle(title).setStartHeaderAction(Action.BACK).build());
            if(session.controller!=null && getCarContext().getCarAppApiLevel()==8)
                b.addAction(Action.MEDIA_PLAYBACK);
            if(session.controller==null) {
                if(session.failed)b.addSection(new RowSection.Builder().addItem(button("Reconnect",R.drawable.ic_car_home,session::connect)).build());
                else b.setLoading(true);
                return b.build();
            }
            if(items.isEmpty() && loading && !"library".equals(target))return b.setLoading(true).build();
            if("library".equals(target) && depth<3) {
                GridSection.Builder categories=new GridSection.Builder().setTitle("Your library");
                int count=0;
                for(Map.Entry<String,String> filter:CarBrowseBridge.LIBRARY_FILTERS.entrySet()) {
                    if(count++>=limit(ConstraintManager.CONTENT_LIMIT_TYPE_GRID,4))break;
                    categories.addItem(new GridItem.Builder().setTitle(filter.getValue())
                        .setImage(icon(getCarContext(),R.drawable.ic_car_library),GridItem.IMAGE_TYPE_LARGE)
                        .setOnClickListener(()->getScreenManager().push(new CatalogScreen(session,filter.getKey(),filter.getValue(),depth+1))).build());
                }
                b.addSection(categories.build());
            }
            Map<String,List<MediaBrowser.MediaItem>> grids=new LinkedHashMap<>();
            Map<String,List<MediaBrowser.MediaItem>> rows=new LinkedHashMap<>();
            int gridRemaining=limit(ConstraintManager.CONTENT_LIMIT_TYPE_GRID,18)-("library".equals(target)?4:0);
            int rowRemaining=limit(ConstraintManager.CONTENT_LIMIT_TYPE_LIST,24);
            for(MediaBrowser.MediaItem item:items) {
                MediaDescription d=item.getDescription();
                if(!"queue".equals(target)&&item.isBrowsable()&&depth<3&&gridRemaining>0){
                    grids.computeIfAbsent(group(d,"Albums and playlists"),key->new ArrayList<>()).add(item);gridRemaining--;
                } else if(rowRemaining>0 && (item.isPlayable()||depth<3)) {
                    rows.computeIfAbsent(group(d,"queue".equals(target)?"Up next":"Songs"),key->new ArrayList<>()).add(item);rowRemaining--;
                }
            }
            for(Map.Entry<String,List<MediaBrowser.MediaItem>> g:grids.entrySet()){
                GridSection.Builder section=new GridSection.Builder().setTitle(g.getKey());
                for(MediaBrowser.MediaItem item:g.getValue()){
                    MediaDescription d=item.getDescription();
                    GridItem.Builder tile=new GridItem.Builder().setTitle(text(d.getTitle()))
                        .setImage(artwork(getCarContext(),d),GridItem.IMAGE_TYPE_LARGE)
                        .setOnClickListener(()->choose(item));
                    if(!text(d.getSubtitle()).isEmpty())tile.setText(text(d.getSubtitle()));
                    section.addItem(tile.build());
                }
                b.addSection(section.build());
            }
            for(Map.Entry<String,List<MediaBrowser.MediaItem>> g:rows.entrySet()){
                RowSection.Builder section=new RowSection.Builder().setTitle(g.getKey());
                for(MediaBrowser.MediaItem item:g.getValue())section.addItem(row(item));
                b.addSection(section.build());
            }
            if(grids.isEmpty()&&rows.isEmpty()) {
                Row.Builder status=new Row.Builder().setTitle(loading?"Loading music…":failed?"Could not load music":"No music found");
                if(failed)status.addText("Check your connection and sign in on your phone");
                if(!loading)status.setOnClickListener(()->{loaded=false;load();invalidate();});
                b.addSection(new RowSection.Builder().addItem(status.build()).build());
            }
            return b.build();
        }
        SearchTemplate search() {
            SearchTemplate.Builder b=new SearchTemplate.Builder(new SearchTemplate.SearchCallback(){
                @Override public void onSearchSubmitted(@NonNull String value){submit(value);}
                @Override public void onSearchTextChanged(@NonNull String value){}
            }).setSearchHint("Songs, artists, albums").setInitialSearchText(query).setShowKeyboardByDefault(false);
            if(loading && items.isEmpty())return b.setLoading(true).build();
            ItemList.Builder list=new ItemList.Builder();
            if(session.controller!=null)list.addItem(button("Now playing",R.drawable.ic_play,session::player));
            else if(session.failed)list.addItem(button("Reconnect",R.drawable.ic_car_home,session::connect));
            for(int i=0;i<Math.min(items.size(),limit(ConstraintManager.CONTENT_LIMIT_TYPE_LIST,25)-1);i++)list.addItem(row(items.get(i)));
            if(!query.isEmpty()&&items.isEmpty()&&session.controller!=null)
                list.addItem(new Row.Builder().setTitle(failed?"Search failed — submit again":"No results").build());
            return b.setItemList(list.build()).build();
        }
        Tab tab(String id,String label,int res){return new Tab.Builder().setContentId(id).setTitle(label).setIcon(icon(getCarContext(),res)).build();}
        @Override @NonNull public Template onGetTemplate() {
            if(session.controller!=null&&!loaded&&!loading)session.ui.post(()->{if(!loaded&&!loading)load();});
            Template content="search".equals(target)?search():sections();
            if(!tabs)return content;
            return new TabTemplate.Builder(new TabTemplate.TabCallback(){
                @Override public void onTabSelected(@NonNull String id){select(id);}
            }).setHeaderAction(Action.APP_ICON)
                .addTab(tab("home","Home",R.drawable.ic_car_home))
                .addTab(tab("search","Search",R.drawable.ic_car_search))
                .addTab(tab("library","Library",R.drawable.ic_car_library))
                .addTab(tab("queue","Queue",R.drawable.ic_car_queue))
                .setActiveTabContentId(target).setTabContents(new TabContents.Builder(content).build()).build();
        }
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
            return new MediaPlaybackTemplate.Builder().setHeader(new Header.Builder()
                .setTitle("Now playing").setStartHeaderAction(Action.BACK)
                .addEndHeaderAction(new Action.Builder().setIcon(icon(getCarContext(),R.drawable.ic_car_queue))
                    .setOnClickListener(session::queue).build()).build()).build();
        }
    }
}
