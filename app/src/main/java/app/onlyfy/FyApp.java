package app.onlyfy;

import android.app.Application;
import android.content.Intent;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.graphics.Bitmap;
import java.lang.ref.WeakReference;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.List;
import org.mozilla.geckoview.*;

public final class FyApp extends Application {
    GeckoRuntime runtime;
    GeckoSession session;
    org.mozilla.geckoview.MediaSession media;
    private PlaybackController playback;
    private CarBrowserDisplay carDisplay;
    boolean carRequested, restorePhoneLayout;
    // A widget started the music while no screen shows the app. This is not a car session.
    boolean backgroundRequested, startFailed;
    Equalizer equalizer;
    private final Runnable backgroundDone = () -> { if (this.playing) releaseBackground(); };
    final CarBrowseBridge carBrowse = new CarBrowseBridge(this);
    final PhoneUiBridge phoneUi = new PhoneUiBridge(this);
    final SleepTimer sleepTimer = new SleepTimer(this);
    private final Runnable transitionEnd = () -> { this.betweenSongs = false; if (!this.playing && !interrupted() && !PlaybackService.startingAgain()) { if (playback != null) playback.stop(); if (session != null) session.setPriorityHint(carRequested?GeckoSession.PRIORITY_HIGH:GeckoSession.PRIORITY_DEFAULT); PlaybackService.refresh(); } watchIdle(); };
    /** A song ended by itself and the next one has not started yet. */
    boolean betweenSongs;
    /** The music was paused for a call or another app, and has not played since. */
    boolean silentAfterCall;
    private long pauseAskedAt;
    boolean playing, ready, loading, pagePainted, closing, navigationStarted;
    boolean phonePageReady;
    // A page kept after the app was swiped away opens at once, unless it is old.
    private static final long KEEP_PAGE_MS = 2 * 60 * 60_000L;
    private long dismissedAt;
    static final String YEAT_FY = "yeat_fy";
    boolean yeatFy(){return getSharedPreferences("onlyfy",MODE_PRIVATE).getBoolean(YEAT_FY,false);}
    /** The name the owner of the phone chose for the app. */
    String shownName(){return yeatFy()?getString(R.string.yeatify_name):"OnlyFy";}
    /** Not on screen and without music for this long, Spotify's page goes to sleep. */
    private static final long SLEEP_AFTER_MS = 30_000L;
    private final Runnable idleCheck = this::checkIdle, sleep = this::sleepPage;
    boolean asleep;
    private boolean sleepPlanned;
    private final Runnable phoneClosed = () -> { if (this.activity.get() == null) dismissPhoneTask(); };
    /** When the music last began to sound, or 0. */
    long playedAt;
    boolean canKeepPage() {
        return session.isOpen() && phonePageReady && pagePainted && error == null &&
            (dismissedAt == 0 || SystemClock.elapsedRealtime() - dismissedAt < KEEP_PAGE_MS);
    }
    String title = "Spotify", artist = "", album = "", error;
    double position, duration, playbackRate = 1;
    long positionUpdatedAt = SystemClock.elapsedRealtime(), mediaFeatures, artworkGeneration;
    Bitmap artwork;
    boolean canGoBack;
    WeakReference<MainActivity> activity = new WeakReference<>(null);
    final Map<String, WebExtension> extensions = new LinkedHashMap<>();
    int pending;
    private int extensionAttempt;
    private boolean startupRetried;
    private long lastHeadlessRecovery;
    boolean savedMobileLayout(){return getSharedPreferences("onlyfy",MODE_PRIVATE).getBoolean("mobile_viewport",true);}
    void saveMobileLayout(boolean mobile){getSharedPreferences("onlyfy",MODE_PRIVATE).edit().putBoolean("mobile_viewport",mobile).apply();}
    /** After a drive OnlyFy sleeps, unless it was chosen to end completely or to stay open. The older "close_after_car"
        is not read, because it was off without anyone choosing that. */
    boolean sleepAfterCar(){
        android.content.SharedPreferences prefs = getSharedPreferences("onlyfy",MODE_PRIVATE);
        // Whoever chose something about closing before sleeping was the default keeps that.
        return prefs.getBoolean("sleep_after_car",!prefs.contains("end_after_car"));
    }
    void saveSleepAfterCar(boolean sleep){getSharedPreferences("onlyfy",MODE_PRIVATE).edit().putBoolean("sleep_after_car",sleep).apply();}
    boolean closeAfterCar(){return !sleepAfterCar() && getSharedPreferences("onlyfy",MODE_PRIVATE).getBoolean("end_after_car",false);}
    void saveCloseAfterCar(boolean close){getSharedPreferences("onlyfy",MODE_PRIVATE).edit().putBoolean("end_after_car",close).apply();}
    private boolean afterCarChosen() {
        android.content.SharedPreferences prefs = getSharedPreferences("onlyfy",MODE_PRIVATE);
        return prefs.contains("end_after_car") || prefs.contains("sleep_after_car");
    }
    /** The phone keeps OnlyFy from starting by itself. A test can say so on a phone without that switch. */
    java.util.function.BooleanSupplier autostartOff = () -> Autostart.off(this);
    /** Wanted, and also allowed by Android. */
    boolean bluetoothWake(){return wantsBluetoothWake() && nearbyAllowed();}
    boolean wantsBluetoothWake(){return getSharedPreferences("onlyfy",MODE_PRIVATE).getBoolean("bluetooth_wake",true);}
    /** Switched off, Android does not start OnlyFy for Bluetooth at all. */
    void saveBluetoothWake(boolean wake) {
        getSharedPreferences("onlyfy",MODE_PRIVATE).edit().putBoolean("bluetooth_wake",wake).apply();
        getPackageManager().setComponentEnabledSetting(new android.content.ComponentName(this, BluetoothReceiver.class),
            wake ? android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_DEFAULT : android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
            android.content.pm.PackageManager.DONT_KILL_APP);
    }
    static final String GOOGLE_APP="com.google.android.googlequicksearchbox";
    /** What a car or the Google app just did with OnlyFy. No titles, names or texts. */
    void noteCar(String client,String what){
        EventLog.add("Car",(client==null?"unknown":client.substring(client.lastIndexOf('.')+1))+" "+what);
    }
    void noteCarRequest(String client,android.os.Bundle hints){
        StringBuilder asked=new StringBuilder("connected");
        if(hints!=null)for(String key:new java.util.TreeSet<>(hints.keySet())){
            Object value=hints.get(key);
            if(value instanceof Boolean||value instanceof Integer)asked.append(' ').append(key.substring(key.lastIndexOf('.')+1)).append('=').append(value);
        }
        noteCar(client,asked.toString());
    }
    /** Songs per page in Android Auto lists, or CatalogPagination.WHOLE_LIST. */
    int carListSize(){return CatalogPagination.pageSize(getSharedPreferences("onlyfy",MODE_PRIVATE).getInt("car_list_size",CatalogPagination.DEFAULT_PAGE));}
    void saveCarListSize(int songs){getSharedPreferences("onlyfy",MODE_PRIVATE).edit().putInt("car_list_size",CatalogPagination.pageSize(songs)).apply();}
    /** The time the sleep timer was last set to, which its menu opens with. */
    int sleepMinutes(){int minutes=getSharedPreferences("onlyfy",MODE_PRIVATE).getInt("sleep_minutes",30);return SleepTimer.offered(minutes)?minutes:30;}
    void saveSleepMinutes(int minutes){getSharedPreferences("onlyfy",MODE_PRIVATE).edit().putInt("sleep_minutes",minutes).apply();}
    boolean animations(){return getSharedPreferences("onlyfy",MODE_PRIVATE).getBoolean("player_animation",true);}
    void saveAnimations(boolean animate){getSharedPreferences("onlyfy",MODE_PRIVATE).edit().putBoolean("player_animation",animate).apply();}
    boolean adBlocker(){return getSharedPreferences("onlyfy",MODE_PRIVATE).getBoolean("ad_blocker",true);}
    /** The page loads again, since what it already loaded or left out does not change. */
    void saveAdBlocker(boolean on) {
        if (on == adBlocker()) return;
        getSharedPreferences("onlyfy",MODE_PRIVATE).edit().putBoolean("ad_blocker",on).apply();
        WebExtension blocker = extensions.get("ublock");
        // Still starting: it follows the choice when it registers.
        if (blocker != null) followAdBlocker(blocker, changed -> {
            if (!closing && navigationStarted && session.isOpen()) { EventLog.i("OnlyFy", "Reload: the ad blocker was switched"); session.reload(); }
        });
    }
    private static boolean disabled(WebExtension extension) {
        return extension.metaData != null && extension.metaData.disabledFlags != 0;
    }
    /** Turns the blocker on or off as chosen, and again if the choice changed meanwhile. */
    private void followAdBlocker(WebExtension blocker, java.util.function.Consumer<WebExtension> done) {
        boolean on = adBlocker();
        if (on != disabled(blocker)) { done.accept(blocker); return; }
        var extensionController = runtime.getWebExtensionController();
        (on ? extensionController.enable(blocker, org.mozilla.geckoview.WebExtensionController.EnableSource.APP)
            : extensionController.disable(blocker, org.mozilla.geckoview.WebExtensionController.EnableSource.APP)).accept(changed -> ui.post(() -> {
                if (closing) return;
                EventLog.i("OnlyFy", "Ad blocker " + (on ? "on" : "off"));
                extensions.replace("ublock", changed);
                if (adBlocker() == on) done.accept(changed); else followAdBlocker(changed, done);
            }), exception -> ui.post(() -> {
                EventLog.e("OnlyFy", "Could not turn the ad blocker " + (on ? "on" : "off"), exception);
                if (!closing) done.accept(blocker);
            }));
    }
    // Long enough for a wireless connection that drops and returns at once.
    private static final long CAR_END_GRACE_MS=5_000L;
    private final CarSessionEnd carSession=new CarSessionEnd();
    final CarWatch carWatch=new CarWatch(this);
    private androidx.lifecycle.LiveData<Integer> carConnection;
    private android.os.PowerManager.WakeLock carEndLock;
    private final Runnable carEnded=this::finishAfterCar;
    private String pendingSpotifyLink;
    // Accessible only to instrumentation of a debuggable APK; a release can
    // never accept a local origin as Spotify or change its startup address.
    String carFixtureOrigin;
    boolean isCarFixture(android.net.Uri uri) {
        return (getApplicationInfo().flags & android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE)!=0 &&
            carFixtureOrigin!=null && uri!=null && carFixtureOrigin.equals(uri.getScheme()+"://"+uri.getAuthority());
    }
    String lastSpotifyNavigation;
    private final Handler ui = new Handler(Looper.getMainLooper());

    @Override public void onCreate() {
        super.onCreate();
        boolean main = getPackageName().equals(getProcessNameOrNull());
        if (main) {
            EventLog.start(this); logNetwork();
            // From the start, so the log also shows a drive on which Android Auto never opened OnlyFy.
            ui.post(this::watchCarConnection);
        }
        Texts.load(this);
        Theme.load(this);
        equalizer = new Equalizer(this);
        // A widget left over from a process that ended must not look like it still plays.
        if (main) PlayerWidget.refresh(this);
    }

    private String network = "";
    private void logNetwork() {
        try {
            getSystemService(android.net.ConnectivityManager.class).registerDefaultNetworkCallback(new android.net.ConnectivityManager.NetworkCallback() {
                @Override public void onCapabilitiesChanged(android.net.Network which, android.net.NetworkCapabilities can) {
                    now((can.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI) ? "Wi-Fi" :
                        can.hasTransport(android.net.NetworkCapabilities.TRANSPORT_CELLULAR) ? "mobile data" : "other network") +
                        (can.hasTransport(android.net.NetworkCapabilities.TRANSPORT_VPN) ? " with VPN" : "") +
                        (can.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_VALIDATED) ? "" : ", no internet yet"));
                }
                @Override public void onLost(android.net.Network which) { now("no connection"); }
                private void now(String state) {
                    if (state.equals(network)) return;
                    network = state;
                    EventLog.add("Network", state);
                    if (!state.contains("no ")) ui.post(FyApp.this::connectionBack);
                }
            });
        } catch (RuntimeException error) { EventLog.w("OnlyFy", "Cannot follow the connection", error); }
    }
    String network() { return network.isEmpty() ? "unknown" : network; }
    private static String minutes(double seconds) {
        return Double.isFinite(seconds) && seconds >= 0 ? String.format(java.util.Locale.ROOT, "%d:%02d", (int)seconds / 60, (int)seconds % 60) : "?";
    }

    /** Everything that is on screen now; the rest asks for its text when it shows. */
    void languageChanged() {
        phoneUi.sendTexts();
        PlaybackService.languageChanged();
        PlayerWidget.refresh(this);
        CarMediaService.refreshSections();
        MainActivity phone = activity.get();
        if (phone != null) phone.languageChanged();
    }

    private static String getProcessNameOrNull() {
        if (android.os.Build.VERSION.SDK_INT >= 28) return getProcessName();
        try (java.io.BufferedReader reader = new java.io.BufferedReader(new java.io.FileReader("/proc/self/cmdline"))) {
            return reader.readLine().split("\0")[0];
        } catch (java.io.IOException | RuntimeException error) { return null; }
    }

    void initialize() {
        if (runtime != null) return;
        runtime = GeckoRuntime.create(this, new GeckoRuntimeSettings.Builder()
            .preferredColorScheme(GeckoRuntimeSettings.COLOR_SCHEME_DARK)
            .webManifest(false).remoteDebuggingEnabled(false).consoleOutput((getApplicationInfo().flags & android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE)!=0).build());
        runtime.warmUp();
        GeckoWebExecutor network = new GeckoWebExecutor(runtime);
        network.speculativeConnect("https://open.spotify.com/");
        network.speculativeConnect("https://accounts.spotify.com/");
        network.speculativeConnect("https://i.scdn.co/");
        // Keep the desktop site and choose its viewport from the phone layout preference.
        session = new GeckoSession(new GeckoSessionSettings.Builder()
            .usePrivateMode(false).suspendMediaWhenInactive(false)
            .userAgentMode(GeckoSessionSettings.USER_AGENT_MODE_DESKTOP)
            .viewportMode(savedMobileLayout()?GeckoSessionSettings.VIEWPORT_MODE_MOBILE:GeckoSessionSettings.VIEWPORT_MODE_DESKTOP).build());
        session.setPromptDelegate(LEAVE_PAGE);
        session.setMediaSessionDelegate(new org.mozilla.geckoview.MediaSession.Delegate() {
            @Override public void onActivated(GeckoSession s, org.mozilla.geckoview.MediaSession m) { media = m; PlaybackService.refresh(); }
            @Override public void onDeactivated(GeckoSession s, org.mozilla.geckoview.MediaSession m) {
                if (media != m) return;
                EventLog.add("Music", "Spotify's player closed");
                if (playing || betweenSongs) expectNextSong();
                playing = false; media = null; mediaFeatures = 0; artworkGeneration++;
                ui.removeCallbacks(transitionEnd); ui.postDelayed(transitionEnd, 15_000L);
                PlaybackService.refresh(); PlaybackService.ended();
                watchIdle();
                MainActivity current = activity.get(); if (current != null) ui.post(current::updateMiniPlayer);
            }
            @Override public void onPlay(GeckoSession s, org.mozilla.geckoview.MediaSession m) {
                if (closing) return;
                ui.removeCallbacks(transitionEnd);
                betweenSongs = silentAfterCall = false; pauseAskedAt = 0;
                stopRecovery();
                songState.sounds();
                if (SystemClock.elapsedRealtime() - recoveredAt > 2 * 60_000L) recoveries = 0;
                playedAt = SystemClock.elapsedRealtime();
                media = m; playing = true; positionUpdatedAt = SystemClock.elapsedRealtime();
                startFailed = false;
                EventLog.add("Music", "playing" + (phoneVisible() ? "" : ", OnlyFy not on screen"));
                if (backgroundRequested) { ui.removeCallbacks(backgroundDone); ui.postDelayed(backgroundDone, 10_000L); }
                PlaybackService.playing(FyApp.this);
                watchIdle();
                sleepTimer.playbackChanged();
                PlayerWidget.refresh(FyApp.this);
                session.setPriorityHint(GeckoSession.PRIORITY_HIGH);
                MainActivity current = activity.get();
                if (current != null) { ui.post(current::updateMiniPlayer); ui.post(current::showSpotifyConflictWarning); }
            }
            @Override public void onPause(GeckoSession s, org.mozilla.geckoview.MediaSession m) {
                if (media != m) return;
                position = currentPosition(); positionUpdatedAt = SystemClock.elapsedRealtime();
                playing = false;
                // Spotify's player also reports a pause at the end of every song.
                betweenSongs = Double.isFinite(duration) && duration > 0 && duration - position < 2 && !interrupted() &&
                    (pauseAskedAt == 0 || SystemClock.elapsedRealtime() - pauseAskedAt > 2_000L);
                ui.removeCallbacks(transitionEnd);
                if (betweenSongs) { ui.postDelayed(transitionEnd, 30_000L); expectNextSong(); }
                else if (playback != null) playback.pause();
                EventLog.add("Music", "paused at " + minutes(position) + " of " + minutes(duration));
                PlaybackService.refresh();
                watchIdle();
                sleepTimer.playbackChanged();
                MainActivity current = activity.get(); if (current != null) ui.post(current::updateMiniPlayer);
                session.setPriorityHint(carRequested||betweenSongs||interrupted()?GeckoSession.PRIORITY_HIGH:GeckoSession.PRIORITY_DEFAULT);
            }
            @Override public void onStop(GeckoSession s, org.mozilla.geckoview.MediaSession m) {
                if (media != m) return;
                if (playing || betweenSongs) expectNextSong();
                playing = false;
                EventLog.add("Music", "stopped at " + minutes(currentPosition()) + " of " + minutes(duration));
                ui.removeCallbacks(transitionEnd); ui.postDelayed(transitionEnd, 15_000L);
                PlaybackService.ended();
                PlaybackService.refresh();
                watchIdle();
                MainActivity current = activity.get(); if (current != null) ui.post(current::updateMiniPlayer);
                // Keep priority through an album/track transition.
            }
            @Override public void onMetadata(GeckoSession s, org.mozilla.geckoview.MediaSession m, org.mozilla.geckoview.MediaSession.Metadata data) {
                String nextTitle = data.title == null ? "Spotify" : data.title;
                String nextArtist = data.artist == null ? "" : data.artist, nextAlbum = data.album == null ? "" : data.album;
                // Two songs in a row can have the same name.
                if (!title.equals(nextTitle) || !artist.equals(nextArtist) || !album.equals(nextAlbum)) { artwork = null; if (data.title != null && !data.title.isEmpty()) EventLog.add("Music", "another song"); }
                title = nextTitle;
                artist = nextArtist;
                album = nextAlbum;
                sleepTimer.playbackChanged();
                PlaybackService.refresh();
                MainActivity current = activity.get(); if (current != null) ui.post(current::updateMiniPlayer);
                long request = ++artworkGeneration;
                if (data.artwork != null) data.artwork.getBitmap(384).accept(bitmap -> ui.post(() -> {
                    if (!closing && request == artworkGeneration) { artwork = bitmap; PlaybackService.refresh(); }
                }), error -> { /* Metadata and controls still work without artwork. */ });
            }
            @Override public void onPositionState(GeckoSession s, org.mozilla.geckoview.MediaSession m, org.mozilla.geckoview.MediaSession.PositionState state) {
                position = Double.isFinite(state.position) ? Math.max(0, state.position) : 0;
                duration = state.duration;
                playbackRate = Double.isFinite(state.playbackRate) && state.playbackRate > 0 ? state.playbackRate : 1;
                positionUpdatedAt = SystemClock.elapsedRealtime();
                sleepTimer.playbackChanged();
                PlaybackService.refresh();
            }
            @Override public void onFeatures(GeckoSession s, org.mozilla.geckoview.MediaSession m, long features) {
                mediaFeatures = features; PlaybackService.refresh();
            }
        });
        session.setPermissionDelegate(new GeckoSession.PermissionDelegate() {
            @Override public GeckoResult<Integer> onContentPermissionRequest(GeckoSession s, ContentPermission p) {
                android.net.Uri uri = android.net.Uri.parse(p.uri == null ? "" : p.uri);
                boolean spotify = "https".equals(uri.getScheme()) && ("open.spotify.com".equals(uri.getHost()) || "accounts.spotify.com".equals(uri.getHost()));
                boolean allowed = p.permission == PERMISSION_AUTOPLAY_AUDIBLE || p.permission == PERMISSION_AUTOPLAY_INAUDIBLE || (spotify && (p.permission == PERMISSION_MEDIA_KEY_SYSTEM_ACCESS || p.permission == PERMISSION_PERSISTENT_STORAGE));
                return GeckoResult.fromValue(allowed ? ContentPermission.VALUE_ALLOW : ContentPermission.VALUE_DENY);
            }
        });
        StorageMaintenance.start(this);
        session.open(runtime);
        session.setPriorityHint(GeckoSession.PRIORITY_HIGH);
        installExtensions();
    }

    /** Android Auto has no phone window. Use an ordinary GeckoView on a
     * private virtual Android display, not a raw Gecko compositor surface. */
    void ensureCarDisplay() {
        carRequested = true;
        carSession.used();
        watchCarConnection();
        showHeadless();
    }

    /** For a request to the page: the car keeps its own rules, and a widget is no car. */
    void ensureBrowser(boolean start) {
        if (carRequested || !(start && backgroundRequested)) ensureCarDisplay(); else showHeadless();
    }

    boolean phoneVisible() {
        MainActivity phone = activity.get();
        return phone != null && phone.isPhoneVisible();
    }

    /** Music goes on without a display, as it does with the phone's screen off. */
    void releaseBackground() {
        ui.removeCallbacks(backgroundDone);
        if (!backgroundRequested) return;
        backgroundRequested = false;
        watchIdle();
        if (carRequested || carDisplay == null) return;
        releaseCarDisplay();
        if (session != null && session.isOpen()) session.setActive(true);
    }

    private void showHeadless() {
        dismissedAt = 0;
        keepPlaying();
        initialize();
        if(!session.isOpen())recoverCarBrowser(null);
        MainActivity phone = activity.get();
        if (phone != null && !phone.detachForCar()) {
            activateCarBrowser();
            return;
        }
        if (carDisplay == null) {
            try {
                carDisplay = new CarBrowserDisplay(this,session);
                phoneUi.updateSurface();
                restorePhoneLayout=true;
                EventLog.i("OnlyFyCar", "Private browser display attached");
            } catch (RuntimeException error) {
                EventLog.e("OnlyFyCar", "Cannot attach car display",error);
            }
        }
        activateCarBrowser();
        CarBrowserDisplay attached = carDisplay;
        if (attached != null) ui.post(() -> {
            if (carDisplay == attached && (carRequested || backgroundRequested) && !closing) activateCarBrowser();
        });
        if (phone!=null) return;
        watchPageWithoutPhone();
        session.setNavigationDelegate(new GeckoSession.NavigationDelegate() {
            @Override public GeckoResult<String> onLoadError(GeckoSession session,String uri,org.mozilla.geckoview.WebRequestError error) {
                pageNotLoaded(uri,error);
                return null;
            }
        });
        session.setProgressDelegate(new GeckoSession.ProgressDelegate() {
            @Override public void onPageStart(GeckoSession session,String url) {
                pageStarted();
                EventLog.i("OnlyFyCar", "Car page start host="+android.net.Uri.parse(url).getHost());
            }
            @Override public void onPageStop(GeckoSession session,boolean success) {
                EventLog.i("OnlyFyCar", "Car page loaded="+success);
                pagePainted=success;
                session.setActive(true);
            }
        });
    }

    /** Android may end the page's process and keep this one. Unnoticed, a widget would press Play on a page that is gone. */
    void watchPageWithoutPhone() {
        session.setContentDelegate(new GeckoSession.ContentDelegate() {
            @Override public void onCrash(GeckoSession session) { EventLog.e("OnlyFy", "The web page crashed in the background"); recoverHeadlessBrowser(); }
            @Override public void onKill(GeckoSession session) { EventLog.w("OnlyFy", "Android ended the web page in the background"); recoverHeadlessBrowser(); }
        });
    }

    /** Spotify answered with an error instead of its page. It stays hidden and is loaded again, less often each time. */
    /** A page that asks before it is left would keep a list or song from opening, unanswered. */
    static final GeckoSession.PromptDelegate LEAVE_PAGE = new GeckoSession.PromptDelegate() {
        @Override public GeckoResult<PromptResponse> onBeforeUnloadPrompt(GeckoSession s, BeforeUnloadPrompt p) {
            return GeckoResult.fromValue(p.confirm(org.mozilla.geckoview.AllowOrDeny.ALLOW));
        }
    };
    boolean pageFailed;
    /** Nothing came at all, so there is no page that could be reloaded. */
    private boolean notLoaded;
    private int failedLoads;
    private long lastFailedLoad;
    private final Runnable failedPageRetry = this::retryFailedPage;
    private static final long[] FAILED_PAGE_WAITS = {1_500L, 4_000L, 8_000L, 15_000L, 30_000L};

    void pageFailed(boolean dialog) {
        // Music that still plays is worth more than the page. Spotify's own message has a reload button.
        if (closing || playing) return;
        long now = SystemClock.elapsedRealtime();
        if (now - lastFailedLoad > 5 * 60_000L) failedLoads = 0;
        lastFailedLoad = now;
        // Spotify may have something to say that a reload cannot solve.
        if (dialog && failedLoads >= FAILED_PAGE_WAITS.length) return;
        pageFailed = true;
        phonePageReady = false;
        EventLog.w("OnlyFy", "Spotify answered with an error, attempt " + (failedLoads + 1));
        long wait = FAILED_PAGE_WAITS[Math.min(failedLoads++, FAILED_PAGE_WAITS.length - 1)];
        ui.removeCallbacks(failedPageRetry);
        ui.postDelayed(failedPageRetry, wait);
        MainActivity phone = activity.get();
        if (phone != null) phone.showStartupState();
    }

    /** No connection, as while the phone changes to the car's Wi-Fi. A phone screen has its own way to try again. */
    void pageNotLoaded(String uri, org.mozilla.geckoview.WebRequestError why) {
        // Only the page itself, not something inside it.
        if (uri == null || !uri.equals(lastSpotifyNavigation)) return;
        ui.post(() -> {
            if (closing || playing || pageFailed || phoneVisible() || !carRequested && !backgroundRequested) return;
            EventLog.w("OnlyFy", "The page did not load, error " + (why == null ? "unknown" : why.code));
            pageFailed(false);
            notLoaded = true;
        });
    }

    private void connectionBack() {
        String why = waitingRecovery;
        if (why != null) { stopRecovery(); recoverPlayback(why); return; }
        if (!pageFailed || !notLoaded || phoneVisible()) return;
        ui.removeCallbacks(failedPageRetry);
        retryFailedPage();
    }

    void pageStarted() {
        pageFailed = notLoaded = false;
        ui.removeCallbacks(failedPageRetry);
    }

    private void retryFailedPage() {
        if (closing || !pageFailed || playing || !session.isOpen()) return;
        MainActivity phone = activity.get();
        // A phone screen that is not in front loads the page again when it comes back.
        if (phone != null && phone.retryFailedPage()) return;
        if (!carRequested && !backgroundRequested) return;
        EventLog.i("OnlyFy", "Reload: the page failed to load");
        if (notLoaded && lastSpotifyNavigation != null) {
            pageFailed = notLoaded = false;
            navigateSpotify(lastSpotifyNavigation);
        } else session.reload();
    }

    private void recoverHeadlessBrowser() {
        browserProcessStopped();
        carBrowse.browserClosed();
        ui.post(()->{
            long now=SystemClock.elapsedRealtime();
            if(!closing&&(carRequested||backgroundRequested)&&activity.get()==null&&!session.isOpen()&&
                (lastHeadlessRecovery==0||now-lastHeadlessRecovery>=15_000L)){
                lastHeadlessRecovery=now;
                releaseCarDisplay();
                if (carRequested) ensureCarDisplay(); else showHeadless();
            }
        });
    }

    boolean recoverCarBrowser(String route) {
        if(closing||playing||!carRequested&&(!backgroundRequested||phoneVisible()&&session.isOpen()))return false;
        if(!session.isOpen())session.open(runtime);
        if(!navigationStarted){
            if(!loading)installExtensions();
            return false;
        }
        pagePainted=false;
        phonePageReady=false;
        pageStarted();
        activateCarBrowser();
        String url=route==null||route.isEmpty()?lastSpotifyNavigation:"https://open.spotify.com"+route;
        openSpotifyLink(url==null?"https://open.spotify.com/":url);
        return true;
    }

    void refreshCarSurface(){
        if(closing||!carRequested)return;
        MainActivity phone=activity.get();
        if(phone==null||!phone.isPhoneVisible())releaseCarDisplay();
        ensureCarDisplay();
    }

    private void activateCarBrowser() {
        session.setPriorityHint(GeckoSession.PRIORITY_HIGH);
        session.setActive(true);
        session.setFocused(true);
        if (navigationStarted) runtime.getWebExtensionController().setTabActive(session, true);
    }

    /** Android reports the car connection itself, whichever app is on the car screen. */
    private void watchCarConnection() {
        if (carConnection != null) return;
        try {
            carConnection = new androidx.car.app.connection.CarConnection(this).getType();
            carConnection.observeForever(type -> {
                EventLog.add("Car", "connection " + (type == null || type == 0 ? "none" : type == 1 ? "car with Android built in" : type == 2 ? "Android Auto" : "type " + type));
                boolean connected = type != null && type != androidx.car.app.connection.CarConnection.CONNECTION_TYPE_NOT_CONNECTED;
                carWatch.connection(connected);
                carConnection(connected);
            });
        } catch (RuntimeException error) {
            EventLog.w("OnlyFyCar", "Car connection state unavailable", error);
        }
    }

    void carConnection(boolean connected) {
        if (carSession.connection(connected)) scheduleCarEnd();
    }

    private void scheduleCarEnd() {
        if (closing || !closeAfterCar() && !sleepAfterCar()) return;
        // The phone may be asleep in a pocket: stay awake just long enough to close.
        if (carEndLock == null) {
            carEndLock = getSystemService(android.os.PowerManager.class)
                .newWakeLock(android.os.PowerManager.PARTIAL_WAKE_LOCK, "OnlyFy:carEnded");
            carEndLock.setReferenceCounted(false);
        }
        carEndLock.acquire(CAR_END_GRACE_MS + 10_000L);
        ui.removeCallbacks(carEnded);
        ui.postDelayed(carEnded, CAR_END_GRACE_MS);
    }

    private void finishAfterCar() {
        MainActivity phone = activity.get();
        // The system can look at the car service while a widget starts the music.
        if (closing || backgroundRequested || !carSession.shouldClose(closeAfterCar() || sleepAfterCar(), afterCarChosen(), CarMediaService.connected(),
                phone != null && phone.isPhoneVisible(), playing)) {
            if (carEndLock != null && carEndLock.isHeld()) carEndLock.release();
            return;
        }
        closeAfterDrive(); // The lock ends by itself, a few seconds after this.
    }

    /** Called on everything that can begin or end a time in which nobody uses the app. */
    void watchIdle() {
        ui.removeCallbacks(idleCheck);
        ui.post(idleCheck);
    }

    private boolean inUse() {
        return phoneVisible() || playing || betweenSongs || interrupted() || carRequested || backgroundRequested ||
            CarMediaService.connected() || PlaybackService.startingAgain();
    }

    private void checkIdle() {
        if (session == null || closing) return;
        if (inUse()) wakePage();
        else if (!asleep && !sleepPlanned) { sleepPlanned = true; ui.postDelayed(sleep, SLEEP_AFTER_MS); }
    }

    /** The page stays as it is, but the browser no longer treats it as one that somebody looks at:
        it draws nothing and its timers slow down. Android can then put the whole app on hold. */
    private void sleepPage() {
        sleepPlanned = false;
        if (closing || inUse() || !session.isOpen()) return;
        asleep = true;
        EventLog.i("OnlyFy", "Not in use: the page sleeps");
        session.setFocused(false);
        session.setActive(false);
        session.setPriorityHint(GeckoSession.PRIORITY_DEFAULT);
    }

    private void wakePage() {
        ui.removeCallbacks(sleep);
        sleepPlanned = false;
        if (!asleep) return;
        asleep = false;
        EventLog.i("OnlyFy", "The page is awake again");
        if (session.isOpen()) session.setActive(true);
    }

    boolean hasCarDisplay() { return carDisplay != null; }

    void releaseCarDisplay() {
        CarBrowserDisplay old=carDisplay; carDisplay=null;
        if (old!=null) {
            EventLog.i("OnlyFyCar", "Releasing private browser display");
            old.close();
        }
    }

    void carDisconnected() {
        if(carRequested)restorePhoneLayout=true;
        carRequested=false;
        if(!backgroundRequested)releaseCarDisplay();
        MainActivity phone=activity.get();
        if(phone!=null)phone.restorePhoneViewport();
        if (!playing && session != null) session.setPriorityHint(GeckoSession.PRIORITY_DEFAULT);
        scheduleCarEnd();
        watchIdle();
    }

    void installExtensions() {
        if (loading) return;
        error = null; loading = true; pending = 2;
        final int attempt=++extensionAttempt;
        ui.postDelayed(()->{
            if(closing || !loading || extensionAttempt!=attempt)return;
            loading=false;extensionAttempt++;
            EventLog.w("OnlyFy", "The extensions did not start in time");
            if(!startupRetried){startupRetried=true;installExtensions();return;}
            error="Startup is taking longer than expected.";
            MainActivity a=activity.get();if(a!=null)a.showStartupState();
            startAgainWithoutPhone();
        },18_000L);
        runtime.getWebExtensionController().list().accept(installed -> ui.post(() -> {if(extensionAttempt==attempt)useInstalled(installed);}),
            exception -> ui.post(() -> {if(extensionAttempt==attempt)useInstalled(java.util.Collections.emptyList());}));
    }

    /** The phone has a button for this. In the car nobody can press it. */
    private int startsAgain;
    private void startAgainWithoutPhone() {
        ui.postDelayed(() -> {
            if (closing || loading || navigationStarted || error == null || phoneVisible() || !carRequested && !backgroundRequested) return;
            EventLog.i("OnlyFy", "Starting the extensions again");
            installExtensions();
        }, Math.min(60_000L, 3_000L << Math.min(startsAgain++, 5)));
    }

    private void useInstalled(List<WebExtension> installed) {
        reuseOrInstall(installed, "ublock", "uBlock0@raymondhill.net", bundledExtensionVersion("ublock"));
        reuseOrInstall(installed, "appearance", "appearance@onlyfy.app", bundledExtensionVersion("appearance"));
    }

    // The packaged manifest is the source of truth. Never reuse an older
    // installed extension just because a previous app version expected it.
    private String bundledExtensionVersion(String folder) {
        try (java.io.InputStream input = getAssets().open(folder + "/manifest.json");
             java.io.ByteArrayOutputStream buffer = new java.io.ByteArrayOutputStream()) {
            byte[] chunk = new byte[4096];
            for (int count; (count = input.read(chunk)) != -1;) buffer.write(chunk, 0, count);
            return new org.json.JSONObject(buffer.toString("UTF-8")).getString("version");
        } catch (Exception exception) {
            EventLog.e("OnlyFy", "Cannot read bundled extension manifest: " + folder, exception);
            // Do not reuse any installed version if the packaged version cannot be read.
            return null;
        }
    }

    private void reuseOrInstall(List<WebExtension> installed, String folder, String id, String version) {
        for (WebExtension extension : installed) {
            if (id.equals(extension.id) && extension.metaData != null &&
                version != null && version.equals(extension.metaData.version) &&
                (extension.metaData.disabledFlags == 0 || "ublock".equals(folder) && !adBlocker())) {
                register(folder, extension);
                return;
            }
        }
        install(folder, id, version);
    }

    private void register(String folder, WebExtension extension) {
        if (closing) return;
        if ("ublock".equals(folder)) {
            final int attempt=extensionAttempt;
            followAdBlocker(extension, blocker -> {if(extensionAttempt==attempt)registered(folder, blocker);});
        } else registered(folder, extension);
    }

    private void registered(String folder, WebExtension extension) {
        extensions.put(folder, extension);
        EventLog.i("OnlyFy", "Started extension: " + folder +
                (extension.metaData == null ? "" : " " + extension.metaData.version));
        if ("appearance".equals(folder)) {
            // Before the first sound.
            equalizer.update();
            session.getWebExtensionController().setMessageDelegate(extension, carBrowse, "onlyfy_car");
            session.getWebExtensionController().setMessageDelegate(extension, phoneUi, "onlyfy_phone");
            extension.setMessageDelegate(carBrowse,"onlyfy_car_bg");
            extension.setMessageDelegate(phoneUi,"onlyfy_phone_bg");
        }
        extension.setTabDelegate(new WebExtension.TabDelegate() {});
        startPageWhenProtected();
        completeInstall();
    }

    private void startPageWhenProtected() {
        if (!navigationStarted && error == null && extensions.containsKey("ublock") && extensions.containsKey("appearance")) {
            navigationStarted = true;
            runtime.getWebExtensionController().setTabActive(session, true);
            String target = pendingSpotifyLink == null ? "https://open.spotify.com/" : pendingSpotifyLink;
            pendingSpotifyLink = null;
            navigateSpotify(target);
        }
    }

    void openSpotifyLink(String target) {
        if (target == null || closing) return;
        if (!navigationStarted) {
            pendingSpotifyLink = target;
            return;
        }
        navigateSpotify(target);
    }

    private int linkTurn;
    /** A link that was tapped. It opens inside the page where that is possible, so that the music goes on. */
    void followLink(String target) {
        int turn = ++linkTurn;
        if (openInPage(target)) return;
        String host = android.net.Uri.parse(target).getHost();
        if (!phonePageReady || !SpotifyLink.isShortHost(host)) { openSpotifyLink(target); return; }
        new Thread(() -> {
            String full = ShortLink.resolve(target);
            ui.post(() -> {
                // A link tapped since then goes first.
                if (closing || turn != linkTurn || full != null && openInPage(full)) return;
                openSpotifyLink(target);
            });
        }, "OnlyFy short link").start();
    }

    private boolean openInPage(String target) {
        String path = SpotifyLink.pagePath(target);
        if (path == null || closing || !phonePageReady || !phoneUi.openPage(path)) return false;
        lastSpotifyNavigation = pageAddress(target);
        return true;
    }

    /** A test has its own page in place of Spotify's. */
    private String pageAddress(String target) {
        return carFixtureOrigin!=null && isCarFixture(android.net.Uri.parse(carFixtureOrigin)) &&
            target.startsWith("https://open.spotify.com/") ?
            carFixtureOrigin+target.substring("https://open.spotify.com".length()) : target;
    }

    private void navigateSpotify(String target) {
        target=pageAddress(target);
        if(carRequested) EventLog.i("OnlyFyCar", "Navigation requested host="+android.net.Uri.parse(target).getHost());
        session.loadUri(target);
        lastSpotifyNavigation = target;
    }

    private void install(String folder, String id, String expectedVersion) {
        final int attempt=extensionAttempt;
        runtime.getWebExtensionController().ensureBuiltIn("resource://android/assets/" + folder + "/", id).accept(extension -> ui.post(() -> {
            if(extensionAttempt!=attempt || closing)return;
            if(expectedVersion != null && (extension.metaData == null || !expectedVersion.equals(extension.metaData.version))) {
                EventLog.e("OnlyFy", "Bundled extension version mismatch: " + folder + " expected=" + expectedVersion +
                    " actual=" + (extension.metaData == null ? "unknown" : extension.metaData.version));
                error = Texts.t("Could not update %s.", folder);
                completeInstall();
                return;
            }
            register(folder, extension);
        }), exception -> ui.post(() -> {
            if(extensionAttempt!=attempt)return;
            EventLog.e("OnlyFy", "Extension installation failed: " + folder, exception);
            error = Texts.t("Could not start %s.", folder);
            completeInstall();
        }));
    }

    private void completeInstall() {
        if (closing) return;
        if (--pending > 0) return;
        loading = false;
        if (error == null) {
            ready = true;
            startPageWhenProtected();
        } else startAgainWithoutPhone();
        MainActivity a = activity.get(); if (a != null) a.showStartupState();
    }

    void browserProcessStopped() {
        boolean wanted=playing||betweenSongs&&songState.expectsMusic();
        playing=betweenSongs=false;
        songState.clear();
        media=null;
        mediaFeatures=0;
        artworkGeneration++;
        // After a call the page is loaded again.
        if (playback!=null && !interrupted() && !wanted) playback.stop();
        if (wanted) recoverPlayback("Android ended the page while music played");
        PlaybackService.refresh();
        if (!PlaybackService.startingAgain()) PlaybackService.ended();
        watchIdle();
    }

    final SongState songState = new SongState();
    private static final long NEXT_SONG_MS = 3_000L, NEXT_SONG_RELOAD_MS = 6_000L, RECOVER_GAP_MS = 30_000L;
    private static final int RECOVERIES = 3;
    private long recoveredAt;
    private int recoveries;
    /** The page loads again for the music, and Play comes next. */
    private boolean recovering;
    private String waitingRecovery;
    // Music that comes back long after it stopped would only surprise.
    private static final long WAIT_CONNECTION_MS = 5 * 60_000L;
    private final Runnable waitedLongEnough = () -> { cancelRecovery(); PlaybackService.ended(); };
    private final Runnable nextSong = this::checkNextSong, nextSongAgain = this::checkNextSongAgain, startAgain = this::startAgain;

    /** A song ended by itself. The next one normally sounds within a second. */
    private void expectNextSong() {
        ui.removeCallbacks(nextSong); ui.removeCallbacks(nextSongAgain);
        ui.postDelayed(nextSong, NEXT_SONG_MS);
    }
    /** Music sounds, or a pause was asked for. */
    private void stopRecovery() {
        ui.removeCallbacks(nextSong); ui.removeCallbacks(nextSongAgain); ui.removeCallbacks(startAgain);
        ui.removeCallbacks(waitedLongEnough);
        waitingRecovery = null;
        recovering = false;
    }
    private void cancelRecovery() {
        boolean preparing = recovering || waitingRecovery != null;
        stopRecovery();
        if (preparing) PlaybackService.interrupted();
    }
    private boolean nextSongMissing() {
        return !closing && !playing && !interrupted() && pauseAskedAt == 0 && songState.expectsMusic();
    }
    private void checkNextSong() {
        if (!nextSongMissing()) return;
        EventLog.w("OnlyFy", "The next song did not start, connection: " + network());
        keepPlaying();
        if (media != null) media.play();
        ui.postDelayed(nextSongAgain, NEXT_SONG_RELOAD_MS);
    }
    private void checkNextSongAgain() { if (nextSongMissing()) recoverPlayback("the next song did not start"); }

    /** Music stopped that nobody stopped: the page is loaded again and goes on with the music, also in the background. */
    void recoverPlayback(String why) {
        if (closing || session == null || interrupted() || pauseAskedAt != 0) return;
        long now = SystemClock.elapsedRealtime();
        // A test page is on the phone itself.
        if (network.contains("no ") && carFixtureOrigin == null) {
            if (waitingRecovery != null) return;
            EventLog.w("OnlyFy", "Waiting for a connection: " + why);
            stopRecovery();
            waitingRecovery = why;
            PlaybackService.recovering();
            ui.postDelayed(waitedLongEnough, WAIT_CONNECTION_MS);
            return;
        }
        if (recoveredAt != 0 && now - recoveredAt < RECOVER_GAP_MS || recoveries >= RECOVERIES) {
            EventLog.w("OnlyFy", "Not loaded again: " + why + ", tries " + recoveries);
            if (!playing) PlaybackService.ended();
            return;
        }
        stopRecovery();
        recovering = true;
        recoveredAt = now; recoveries++;
        EventLog.w("OnlyFy", "The music goes on in a new page: " + why + ", connection: " + network());
        PlaybackService.recovering();
        keepPlaying();
        playing = betweenSongs = false; media = null; mediaFeatures = 0; artworkGeneration++;
        songState.clear();
        MainActivity phone = activity.get();
        if (phone == null || !phone.reloadForMusic()) {
            // Without an open page, asking for music opens one.
            if (session.isOpen()) { pageStarted(); session.reload(); }
        }
        PlaybackService.refresh();
        // By then the old page no longer answers.
        ui.postDelayed(startAgain, 1_500L);
    }
    private void startAgain() {
        recovering = false;
        if (!closing && !playing && !interrupted() && pauseAskedAt == 0) PlaybackService.startAgain();
    }

    boolean interrupted() { return playback != null && playback.interrupted(); }
    /** Every pause that was asked for comes here first. */
    void cancelFocusResume() {
        pauseAskedAt = SystemClock.elapsedRealtime();
        betweenSongs = false;
        cancelRecovery();
        if (playback != null) playback.cancelResume();
    }
    void holdPlaybackFocus() {
        if (closing || !playing) return;
        if (playback == null) playback = new PlaybackController(this);
        playback.play();
    }

    double currentPosition() {
        double value = position + (playing ? (SystemClock.elapsedRealtime() - positionUpdatedAt) * playbackRate / 1000.0 : 0);
        return Double.isFinite(duration) && duration > 0 ? Math.min(duration, value) : value;
    }

    /** The phone's screen is gone. Android's own shortcuts replace it with a new one, and the music goes on then. */
    void phoneScreenClosed() {
        ui.removeCallbacks(phoneClosed);
        if (!closing && activity.get() == null) ui.postDelayed(phoneClosed, 2_000L);
    }
    /** Something wants music, also after the screen was closed or while the page sleeps. */
    void keepPlaying() {
        ui.removeCallbacks(phoneClosed);
        if (session == null || closing) return;
        wakePage();
        // Back to sleep when no music came of it.
        watchIdle();
    }

    /** Swiping away the phone activity need not destroy a connected car's browser.
     * With no car, stop audio and services and let Android reclaim the idle process. */
    void dismissPhoneTask() {
        ui.removeCallbacks(phoneClosed);
        if (closing) return;
        if (carRequested) { sleepTimer.cancel(); return; }
        dismissedAt = SystemClock.elapsedRealtime();
        cancelFocusResume();
        if (media != null) media.pause();
        playing=false;
        // Paused first, so that a fading song is not heard at full volume.
        sleepTimer.cancel();
        if(playback!=null)playback.stop();
        if(session!=null)session.setPriorityHint(GeckoSession.PRIORITY_DEFAULT);
        stopService(new Intent(this,PlaybackService.class));
        watchIdle();
    }

    /** Android tells OnlyFy when the car's Bluetooth connects. Before Android 12 it needs no permission for that. */
    boolean nearbyAllowed() {
        return android.os.Build.VERSION.SDK_INT < 31 ||
            checkSelfPermission(android.Manifest.permission.BLUETOOTH_CONNECT) == android.content.pm.PackageManager.PERMISSION_GRANTED;
    }

    /**
     * After a drive. Normally OnlyFy sleeps, the same as swiping it away: the process and the page stay, so the next drive starts fast.
     * Ending completely is a choice: it uses no battery, but the phone has to let the car start OnlyFy again.
     */
    private void closeAfterDrive() {
        boolean completely = closeAfterCar();
        EventLog.i("OnlyFyCar", completely ? "Closing completely after Android Auto" : "Sleeping after Android Auto");
        if (completely) {
            cancelFocusResume();
            if (media != null) media.pause();
            playing = false;
            PlaybackService.close();
            closeApp();
        } else {
            if (carRequested) restorePhoneLayout = true;
            carRequested = false;
            releaseCarDisplay();
            dismissPhoneTask();
        }
        for (android.app.ActivityManager.AppTask task : getSystemService(android.app.ActivityManager.class).getAppTasks())
            task.finishAndRemoveTask();
        PlayerWidget.refresh(this);
    }

    private void closeApp() {
        closing = true;
        PlayerWidget.refresh(this);
        if (media != null) media.stop();
        if (playback != null) { playback.dispose(); playback = null; }
        stopService(new Intent(this, TaskLifecycleService.class));
        stopService(new Intent(this, PlaybackService.class));
        if (runtime == null) { android.os.Process.killProcess(android.os.Process.myPid()); return; }
        runtime.setDelegate(new GeckoRuntime.Delegate() {
            @Override public void onShutdown() {
                android.os.Process.killProcess(android.os.Process.myPid());
            }
        });
        releaseCarDisplay();
        session.close();
        runtime.shutdown();
        ui.postDelayed(() -> android.os.Process.killProcess(android.os.Process.myPid()), 5_000L);
    }
}
