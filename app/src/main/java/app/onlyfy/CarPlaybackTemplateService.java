package app.onlyfy;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.util.Log;
import android.support.v4.media.MediaBrowserCompat;
import android.support.v4.media.session.MediaControllerCompat;
import androidx.annotation.NonNull;
import androidx.car.app.CarAppService;
import androidx.car.app.CarContext;
import androidx.car.app.Screen;
import androidx.car.app.Session;
import androidx.car.app.SessionInfo;
import androidx.car.app.validation.HostValidator;
import androidx.car.app.media.MediaPlaybackManager;
import androidx.car.app.media.model.MediaPlaybackTemplate;
import androidx.car.app.model.Action;
import androidx.car.app.model.CarIcon;
import androidx.car.app.model.Header;
import androidx.car.app.model.MessageTemplate;
import androidx.car.app.model.Pane;
import androidx.car.app.model.PaneTemplate;
import androidx.car.app.model.Template;
import androidx.core.graphics.drawable.IconCompat;
import androidx.lifecycle.Lifecycle;
import androidx.lifecycle.LifecycleEventObserver;
import java.util.HashSet;
import java.util.Set;

/** One Car App Library screen. The host renders all standard media transport
 * controls using the same session as the phone and legacy Android Auto. */
public final class CarPlaybackTemplateService extends CarAppService {
    private static final Set<PlaybackScreen> activeScreens=new HashSet<>();

    @Override @NonNull public HostValidator createHostValidator() {
        // Only debug builds may accept arbitrary test hosts.
        if((getApplicationInfo().flags & ApplicationInfo.FLAG_DEBUGGABLE)!=0)
            return HostValidator.ALLOW_ALL_HOSTS_VALIDATOR;
        return new HostValidator.Builder(this)
            .addAllowedHosts(androidx.car.app.R.array.hosts_allowlist_sample).build();
    }

    @Override @NonNull public Session onCreateSession(@NonNull SessionInfo sessionInfo) {
        return new Session() {
            private PlaybackScreen screen;
            @Override @NonNull public Screen onCreateScreen(@NonNull Intent intent) {
                screen=new PlaybackScreen(getCarContext());
                // Both the launcher and SHOW_MEDIA_PLAYBACK start here. No
                // browse screen, no extra navigation, no phone Activity.
                getLifecycle().addObserver((LifecycleEventObserver)(source,event)->{
                    if(event==Lifecycle.Event.ON_DESTROY && screen!=null)screen.close();
                });
                screen.connect();
                return screen;
            }
            @Override public void onNewIntent(@NonNull Intent intent) {
                super.onNewIntent(intent);
                if(screen!=null)screen.invalidate();
            }
        };
    }

    static boolean templateActive(){ return !activeScreens.isEmpty(); }
    static void refreshControls(){
        for(PlaybackScreen screen:new HashSet<>(activeScreens))screen.refreshModes();
    }

    static int shuffleIcon(int mode){
        return mode==1?R.drawable.ic_car_shuffle_on:R.drawable.ic_car_shuffle;
    }
    static int repeatIcon(int mode){
        return mode==2?R.drawable.ic_car_repeat_one:mode==1?R.drawable.ic_car_repeat_on:R.drawable.ic_car_repeat;
    }

    /** Dedicated icon actions, rather than relying on optional transport
     * custom-action slots. State is read from the real web player. */
    static MediaPlaybackTemplate playbackTemplate(Context context,int shuffle,int repeat,boolean shuffleEnabled,
            boolean repeatEnabled,Runnable onShuffle,Runnable onRepeat){
        Header header=new Header.Builder()
            .setStartHeaderAction(Action.APP_ICON)
            .addEndHeaderAction(new Action.Builder()
                .setIcon(new CarIcon.Builder(IconCompat.createWithResource(context,shuffleIcon(shuffle))).build())
                .setEnabled(shuffleEnabled).setOnClickListener(onShuffle::run).build())
            .addEndHeaderAction(new Action.Builder()
                .setIcon(new CarIcon.Builder(IconCompat.createWithResource(context,repeatIcon(repeat))).build())
                .setEnabled(repeatEnabled).setOnClickListener(onRepeat::run).build())
            .build();
        return new MediaPlaybackTemplate.Builder().setHeader(header).build();
    }

    private static final class PlaybackScreen extends Screen {
        private final FyApp app;
        private MediaBrowserCompat browser;
        private MediaControllerCompat controller;
        private boolean registered, closed, failed;
        private int lastShuffle=Integer.MIN_VALUE,lastRepeat=Integer.MIN_VALUE;
        private boolean lastShuffleEnabled,lastRepeatEnabled;

        PlaybackScreen(CarContext context){
            super(context);
            app=(FyApp)context.getApplicationContext();
        }
        void connect(){
            if(closed)return;
            failed=false;
            if(browser!=null)browser.disconnect();
            browser=new MediaBrowserCompat(app,new ComponentName(app,CarMediaService.class),
                new MediaBrowserCompat.ConnectionCallback(){
                    @Override public void onConnected(){
                        if(closed)return;
                        try{
                            controller=new MediaControllerCompat(app,browser.getSessionToken());
                            MediaPlaybackManager manager=(MediaPlaybackManager)getCarContext()
                                .getCarService(CarContext.MEDIA_PLAYBACK_SERVICE);
                            manager.registerMediaPlaybackToken(browser.getSessionToken());
                            registered=true;activeScreens.add(PlaybackScreen.this);
                            PlaybackService.refresh();
                            Log.i("OnlyFyCar","Dedicated Now Playing template connected");
                            invalidate();
                        }catch(Exception error){
                            Log.e("OnlyFyCar","Cannot register playback template",error);
                            unavailable();
                        }
                    }
                    @Override public void onConnectionFailed(){ unavailable(); }
                    @Override public void onConnectionSuspended(){ unavailable(); }
                },null);
            browser.connect();
        }
        private void unavailable(){
            if(closed)return;
            registered=false;failed=true;controller=null;
            activeScreens.remove(this);PlaybackService.refresh();
            invalidate();
        }
        void close(){
            if(closed)return;
            closed=true;registered=false;
            activeScreens.remove(this);
            if(browser!=null){browser.disconnect();browser=null;}
            controller=null;
            PlaybackService.refresh();
        }
        private boolean shuffleEnabled(){return PlaybackService.hasTrack() && app.carBrowse.shuffleAvailable();}
        private boolean repeatEnabled(){return PlaybackService.hasTrack() && app.carBrowse.repeatAvailable();}
        void refreshModes(){
            if(closed || !registered)return;
            int shuffle=app.carBrowse.shuffleMode(),repeat=app.carBrowse.repeatMode();
            boolean shuffleEnabled=shuffleEnabled(), repeatEnabled=repeatEnabled();
            if(lastShuffle!=shuffle || lastRepeat!=repeat || lastShuffleEnabled!=shuffleEnabled || lastRepeatEnabled!=repeatEnabled){
                lastShuffle=shuffle;lastRepeat=repeat;lastShuffleEnabled=shuffleEnabled;lastRepeatEnabled=repeatEnabled;
                invalidate();
            }
        }
        private void toggle(String action){
            if(!closed && registered && controller!=null)
                controller.getTransportControls().sendCustomAction(action,null);
        }
        @Override @NonNull public Template onGetTemplate(){
            if(registered){
                lastShuffle=app.carBrowse.shuffleMode();lastRepeat=app.carBrowse.repeatMode();
                lastShuffleEnabled=shuffleEnabled();lastRepeatEnabled=repeatEnabled();
                return playbackTemplate(app,lastShuffle,lastRepeat,lastShuffleEnabled,lastRepeatEnabled,
                    ()->toggle(PlaybackService.CAR_SHUFFLE),()->toggle(PlaybackService.CAR_REPEAT));
            }
            // Connection is asynchronous. A temporary loading state isn't a
            // browse menu. Never send MediaPlaybackTemplate before registering the token.
            if(failed)return new MessageTemplate.Builder("Could not connect to OnlyFy playback.")
                .setHeader(new Header.Builder().setTitle("OnlyFy").setStartHeaderAction(Action.APP_ICON).build())
                .addAction(new Action.Builder().setTitle("Retry").setOnClickListener(()->{connect();invalidate();}).build()).build();
            return new PaneTemplate.Builder(new Pane.Builder().setLoading(true).build())
                .setHeader(new Header.Builder().setTitle("OnlyFy").setStartHeaderAction(Action.APP_ICON).build()).build();
        }
    }
}
