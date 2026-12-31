package app.onlyfy;

import android.app.*;
import android.content.*;
import android.support.v4.media.MediaMetadataCompat;
import android.media.session.MediaSession;
import android.support.v4.media.session.PlaybackStateCompat;
import android.support.v4.media.session.MediaSessionCompat;
import android.os.*;
import org.mozilla.geckoview.MediaSession.Feature;

/** One silent media notification and Android media session for active Spotify playback. */
public final class PlaybackService extends Service {
    private static final int NOTIFICATION_ID = 1;
    static final String CAR_SHUFFLE="app.onlyfy.SHUFFLE", CAR_REPEAT="app.onlyfy.REPEAT";
    private static final String CHANNEL = "media_playback";
    private static PlaybackService current;
    private FyApp app;
    private MediaSessionCompat session;
    private boolean foreground, started, stopped, stateKnown, lastPlaying, lastAvailable;
    private String lastTitle, lastArtist;
    private long lastDuration = -1;
    // What the car and the system were last told, to avoid repeating it.
    private java.util.List<Object> publishedState;
    private long publishedPosition, publishedAt;
    private android.graphics.Bitmap lastArtwork;
    private boolean waitingForNext, starting, resuming, skipAfterStart;
    private final Runnable resumeFallback = () -> { resuming = false; if (!app.playing && (CarMediaService.connected() || !app.phoneVisible())) startMusic(); else update(false); };
    // A closed app has to load everything first, and Spotify's player is the last to be ready.
    private static final long START_MS = 90_000L;
    /** In the car the circle must end: a press that Spotify's player missed is repeated only a few times. */
    private static final long CAR_START_MS = 40_000L;
    private static final int CAR_TRIES = 3;
    private long startUntil;
    private int startTries, startTurn;
    private PowerManager.WakeLock startLock;
    private final Runnable askPage = this::askPage;
    private final Runnable startTimeout = () -> {
        if (!starting || app.playing) return;
        if (canAskAgain()) askPage(); else startFailed();
    };
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final Runnable endSession = () -> { if (!app.playing && !starting && !resuming && !app.interrupted()) finishPlayback(); waitingForNext = false; };

    static void playing(FyApp app) {
        app.equalizer.update();
        if (current != null) {
            current.starting = current.resuming = false; current.ui.removeCallbacks(current.resumeFallback); current.stopWaiting();
            // A press that still waits its turn would stop the song that plays now.
            app.carBrowse.dropWaitingResume();
            current.waitingForNext = false; current.ui.removeCallbacks(current.endSession);
            current.stopped = false;
            if (current.skipAfterStart) {
                current.skipAfterStart = false;
                // The player takes a moment to know its list.
                PlaybackService service = current;
                service.ui.postDelayed(() -> { if (service.supports(Feature.NEXT_TRACK)) app.media.nextTrack(); }, 800L);
            }
            if (current.started) { current.update(true); return; }
        }
        try { app.startForegroundService(new Intent(app, PlaybackService.class)); }
        catch (RuntimeException error) {
            EventLog.w("OnlyFy", "Playback service start restricted", error);
            app.holdPlaybackFocus();
            if (current != null) current.update(false);
        }
    }
    static void refresh() {
        if (current != null) { current.update(false); PlayerWidget.refresh(current.app); current.app.watchIdle(); }
    }
    static void ended() {
        if (current == null) return;
        current.waitingForNext = true;
        current.ui.removeCallbacks(current.endSession);
        current.ui.postDelayed(current.endSession, 15_000L);
    }
    static MediaSession.Token sessionToken() { return current == null ? null : (MediaSession.Token) current.session.getSessionToken().getToken(); }
    /** A call or another short sound ended. When the page does not play by itself, Play is pressed in it. */
    static void resumeAfterInterruption(FyApp app) {
        app.keepPlaying();
        if (app.media != null) app.media.play();
        PlaybackService service = current;
        if (service == null) return;
        service.resuming = true;
        service.ui.removeCallbacks(service.resumeFallback);
        service.ui.postDelayed(service.resumeFallback, 4_000L);
    }
    /** The page is loaded again to go on with the music. Until then nothing that keeps OnlyFy alive is given back. */
    static void recovering() {
        PlaybackService service = current;
        if (service == null) return;
        service.cancelCarStart();
        service.resuming = true;
        service.ui.removeCallbacks(service.endSession);
        service.ui.postDelayed(service.endSession, 30_000L);
    }
    /** Presses Play in the new page, as a widget does after Android ended OnlyFy's page. */
    static void startAgain() {
        PlaybackService service = current;
        if (service == null || service.app.playing) return;
        service.startMusic();
        service.resuming = false;
    }
    static boolean startingAgain() { return current != null && (current.resuming || current.starting); }
    /** Nothing may press Play during a call. */
    static void interrupted() { if (startingAgain()) current.cancelCarStart(); }
    /** Music was asked for, and the web player is still loading. */
    static boolean starting() { return current != null && current.starting; }
    static boolean canResume() {
        return current != null && !current.stopped && !current.app.closing && current.app.media != null;
    }
    static boolean hasTrack() {
        return canResume() && (current.app.playing || current.app.duration > 0 ||
            (current.app.title != null && !current.app.title.isEmpty() && !"Spotify".equals(current.app.title)));
    }
    /** Remove the player before the process ends; a paused notification would outlive it. */
    static void close() { if (current != null) current.finishPlayback(); }
    static void carDisconnected() {
        if (current == null) return;
        // Android itself connects for a moment when a player starts; a widget's start goes on.
        if (!current.app.backgroundRequested) current.cancelCarStart();
        current.update(false);
    }
    final class LocalBinder extends Binder {
        MediaSessionCompat.Token token() { return session.getSessionToken(); }
    }
    private final LocalBinder browserBinder = new LocalBinder();

    /** Android keeps the channel and only takes over its new name. */
    private void nameChannel() {
        NotificationChannel channel = new NotificationChannel(CHANNEL, Texts.t("Media playback"), NotificationManager.IMPORTANCE_LOW);
        channel.setDescription(Texts.t("Silent playback controls for the lock screen and notification shade"));
        channel.setSound(null, null); channel.enableVibration(false); channel.setShowBadge(false);
        channel.setLockscreenVisibility(Notification.VISIBILITY_PUBLIC);
        getSystemService(NotificationManager.class).createNotificationChannel(channel);
    }
    /** What was pressed, and by which app: Android Auto, Google, Bluetooth or the phone's own player. */
    private void note(String what) {
        String caller;
        try { caller = session.getCurrentControllerInfo().getPackageName(); } catch (RuntimeException unknown) { return; }
        EventLog.add("Player", caller.substring(caller.lastIndexOf('.') + 1) + " " + what);
    }
    static void languageChanged() {
        if (current == null) return;
        current.nameChannel();
        current.update(false);
    }

    @Override public void onCreate() {
        super.onCreate();
        app = (FyApp)getApplication();
        nameChannel();
        session = new MediaSessionCompat(this, "OnlyFy");
        session.setSessionActivity(openApp());
        session.setCallback(new MediaSessionCompat.Callback() {
            @Override public void onPlay() { note("pressed play"); requestResume(); }
            @Override public void onPrepare() { update(false); }
            @Override public void onPrepareFromMediaId(String mediaId, Bundle extras) { update(false); }
            @Override public void onPlayFromMediaId(String mediaId, Bundle extras) {
                String list = CarMediaService.playedList(mediaId);
                note(CarMediaService.CURRENT.equals(mediaId) ? "played the current song" : list != null ? "played a list" : "played a row");
                if (CarMediaService.retry(mediaId)) update(false);
                else if (CarMediaService.CURRENT.equals(mediaId)) requestResume();
                else if (list != null) {
                    if (CarMediaService.connected())
                        startFromCar("playList", app.carBrowse.realList(list), null, mediaId.startsWith(CarMediaService.SHUFFLE));
                }
                else if(CarMediaService.connected() && mediaId!=null && app.carBrowse.knownItem(mediaId)!=null && app.carBrowse.knownItem(mediaId).isPlayable()){
                    if(mediaId.startsWith(CarBrowseBridge.PREFIX))
                        startFromCar("play",mediaId.substring(CarBrowseBridge.PREFIX.length()),null,false);
                }
            }
            @Override public void onPlayFromSearch(String query, Bundle extras) {
                String wanted = query == null ? "" : query.trim();
                note(wanted.isEmpty() ? "asked for any music" : "asked for music by name");
                if (wanted.isEmpty() || (hasTrack() && wanted.equalsIgnoreCase(app.title))) requestResume();
                else if(CarMediaService.connected()){carStart++;app.carBrowse.request("search",wanted.substring(0,Math.min(200,wanted.length())),response->update(false));}
            }
            @Override public void onPause() { note("pressed pause"); carStart++; cancelCarStart(); app.cancelFocusResume(); if (app.media != null) app.media.pause(); update(false); }
            @Override public void onStop() { note("pressed stop"); stopPlayback(); }
            @Override public void onSeekTo(long milliseconds) {
                if (supports(Feature.SEEK_TO)) app.media.seekTo(Math.max(0, milliseconds)/1000.0, false);
            }
            @Override public void onCustomAction(String action,Bundle extras) {
                if(!CarMediaService.connected())return;
                String mode=CAR_SHUFFLE.equals(action) ? "shuffle" :
                    CAR_REPEAT.equals(action) ? "repeat" : null;
                note("pressed "+mode);
                if(mode!=null)app.carBrowse.toggleMode(mode,response->update(false));
            }
            @Override public void onSkipToNext() { note("pressed next" + (supports(Feature.NEXT_TRACK) ? "" : ", not possible now")); if (supports(Feature.NEXT_TRACK)) { app.keepPlaying(); app.media.nextTrack(); } }
            @Override public void onSkipToPrevious() { note("pressed previous" + (supports(Feature.PREVIOUS_TRACK) ? "" : ", not possible now")); if (supports(Feature.PREVIOUS_TRACK)) { app.keepPlaying(); app.media.previousTrack(); } }
        });
        session.setFlags(MediaSessionCompat.FLAG_HANDLES_MEDIA_BUTTONS | MediaSessionCompat.FLAG_HANDLES_TRANSPORT_CONTROLS);
        // Android remembers this after OnlyFy has ended, so that Play on a car or headphones starts it again. Android fills in the button.
        session.setMediaButtonReceiver(PendingIntent.getBroadcast(this, 0, new Intent(Intent.ACTION_MEDIA_BUTTON).setClass(this, MediaButtons.class),
            android.os.Build.VERSION.SDK_INT >= 31 ? PendingIntent.FLAG_MUTABLE : 0));
        // Leave unoccupied transport slots available for the host to display shuffle and repeat.
        current = this;
        update(false);
    }

    private int carStart;
    /** A song or list tapped in the car. A tap that started nothing is tried once more. */
    private void startFromCar(String action, String target, String source, boolean shuffle) {
        startFromCar(action, target, source, shuffle, ++carStart, true);
    }
    private void startFromCar(String action, String target, String source, boolean shuffle, int turn, boolean again) {
        app.carBrowse.requestFromList(action, target, source, shuffle, response -> {
            boolean ok = response != null && response.optBoolean("ok");
            if (!ok && turn == carStart) {
                EventLog.w("OnlyFy", "The car's tap started nothing: " + (response == null ? "no answer" : response.optString("reason")));
                if (again) ui.postDelayed(() -> {
                    if (turn == carStart && CarMediaService.connected()) startFromCar(action, target, source, shuffle, turn, false);
                }, 500L);
            }
            update(false);
        });
    }

    private boolean supports(long feature) {
        return canResume() && (app.mediaFeatures & feature) != 0;
    }

    private void cancelCarStart() {
        starting=false; resuming=false; skipAfterStart=false; ui.removeCallbacks(resumeFallback); stopWaiting();
        app.carBrowse.cancelResume();
    }
    /** For the car and the widgets: loads the web player without a phone screen, and presses Play in it. */
    private void startMusic() {
        if (starting || app.closing || app.playing) return;
        if (!app.carRequested) app.backgroundRequested=true;
        EventLog.add("Player", "starting music without a song loaded");
        starting=true; startTries=0; startTurn=carStart;
        startUntil=SystemClock.elapsedRealtime()+(CarMediaService.connected()?CAR_START_MS:START_MS);
        update(false); PlayerWidget.refresh(app);
        if (app.backgroundRequested) {
            // The phone may be locked again before the song begins.
            if (startLock == null) {
                startLock = getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "OnlyFy:start");
                startLock.setReferenceCounted(false);
            }
            startLock.acquire(START_MS + 10_000L);
        }
        askPage();
    }
    private boolean canAskAgain() {
        if (SystemClock.elapsedRealtime() >= startUntil) return false;
        // Something else tapped in the car since then goes first.
        if (CarMediaService.connected()) return startTries < CAR_TRIES && startTurn == carStart;
        return app.backgroundRequested;
    }
    private void askPage() {
        if (!starting || app.playing || app.closing) return;
        boolean patient = !app.carRequested && !CarMediaService.connected();
        int attempt = ++startTries;
        // The car's page answers as soon as Play turned into Pause, also when the player was not ready to play.
        app.carBrowse.resume(patient, attempt > (patient ? 2 : 1), response -> {
            if (!starting || app.playing || attempt != startTries) return;
            boolean ok = response != null && response.optBoolean("ok");
            EventLog.i("OnlyFy", "Start " + attempt + ": pressed=" + ok);
            if (ok) ui.postDelayed(startTimeout, patient || attempt > 1 ? 10_000L : 6_000L);
            else if (patient && canAskAgain() && (response == null || !response.optBoolean("signedOut"))) ui.postDelayed(askPage, 1_000L);
            else startFailed();
        });
    }
    private void stopWaiting() {
        ui.removeCallbacks(startTimeout); ui.removeCallbacks(askPage);
        if (startLock != null && startLock.isHeld()) startLock.release();
    }
    private void startFailed() {
        EventLog.w("OnlyFy", "Music could not be started");
        starting=false; skipAfterStart=false; stopWaiting();
        if (CarMediaService.connected()) update(false);
        else { app.startFailed=true; finishPlayback(); }
        PlayerWidget.refresh(app);
    }
    private void requestResume() {
        if (starting || app.playing) return;
        if (CarMediaService.connected()) {
            app.ensureCarDisplay();
            if (!hasTrack()) { startMusic(); return; }
            app.media.play();
            ui.removeCallbacks(resumeFallback);
            ui.postDelayed(resumeFallback, 2500L);
            return;
        }
        // Without a page, the start below loads it again.
        if (stopped || app.closing) { unavailable(); return; }
        try {
            startForegroundService(new Intent(this, PlaybackService.class).setAction("play"));
        } catch (RuntimeException error) {
            EventLog.w("OnlyFy", "Media resume service start restricted", error);
            unavailable();
        }
    }

    private void unavailable() {
        publishedState=null;
        boolean car=CarMediaService.connected();
        if(car || starting) session.setMetadata(new MediaMetadataCompat.Builder()
            .putString(MediaMetadataCompat.METADATA_KEY_MEDIA_ID,CarMediaService.CURRENT)
            .putString(MediaMetadataCompat.METADATA_KEY_TITLE,"OnlyFy")
            .putString(MediaMetadataCompat.METADATA_KEY_ARTIST,Texts.t(car ? "Press Play to start music" : "Starting music…")).build());
        else session.setMetadata(null);
        session.setPlaybackState(new PlaybackStateCompat.Builder()
            .setActions(PlaybackStateCompat.ACTION_PLAY | PlaybackStateCompat.ACTION_PAUSE | PlaybackStateCompat.ACTION_PLAY_PAUSE |
                PlaybackStateCompat.ACTION_STOP | PlaybackStateCompat.ACTION_PREPARE | PlaybackStateCompat.ACTION_PLAY_FROM_MEDIA_ID |
                PlaybackStateCompat.ACTION_PREPARE_FROM_MEDIA_ID | PlaybackStateCompat.ACTION_PLAY_FROM_SEARCH)
            .setState(starting ? PlaybackStateCompat.STATE_BUFFERING : car ? PlaybackStateCompat.STATE_PAUSED : PlaybackStateCompat.STATE_NONE, 0, 0f).build());
    }

    @Override public int onStartCommand(Intent intent, int flags, int id) {
        // Publish immediately; foreground status must precede audio focus and background resume.
        goForeground();
        started = true;
        String action = intent == null ? null : intent.getAction();
        if (action != null) EventLog.add("Player", "widget or notification: " + action);
        boolean wanted = "play".equals(action) || "next".equals(action) || "previous".equals(action);
        if (wanted) app.keepPlaying();
        if (app.closing || app.media == null && !wanted) { finishPlayback(); PlayerWidget.refresh(app); return START_NOT_STICKY; }
        stopped = false;
        if (wanted && !hasTrack()) {
            // A widget can outlive the process: start the web player again, without opening the app.
            if ("next".equals(action)) skipAfterStart = true;
            startMusic();
            if (starting) goForeground();
            return START_NOT_STICKY;
        }
        if ("stop".equals(action)) { stopPlayback(); return START_NOT_STICKY; }
        if ("play".equals(action) && !app.playing) {
            resuming = true;
            app.media.play();
            // The page may have been put aside by Android since it was last used.
            ui.removeCallbacks(resumeFallback);
            ui.postDelayed(resumeFallback, 4_000L);
        }
        else if ("pause".equals(action)) { cancelCarStart(); app.cancelFocusResume(); app.media.pause(); }
        else if ("next".equals(action)) app.media.nextTrack();
        else if ("previous".equals(action)) app.media.previousTrack();
        update(app.playing && !"pause".equals(action));
        return START_NOT_STICKY;
    }

    // Media-session notifications are exempt from POST_NOTIFICATIONS on Android 13+.
    @android.annotation.SuppressLint({"MissingPermission", "NotificationPermission"})
    private void update(boolean acquireFocus) {
        app.equalizer.update();
        if (app.closing) return;
        final boolean available = canResume() && (!CarMediaService.connected() || hasTrack());
        if (!available) {
            // Keep the media session addressable by a connected car even
            // before the web player has started its first song.
            session.setActive(CarMediaService.connected() || starting);
            unavailable();
            if(lastAvailable) CarMediaService.invalidate();
            lastAvailable = false;
            return;
        }
        if (!session.isActive()) session.setActive(true);
        boolean metadataChanged = !lastAvailable || !java.util.Objects.equals(lastTitle, app.title) ||
            !java.util.Objects.equals(lastArtist, app.artist) || durationChanged() || lastArtwork != app.artwork;
        if (metadataChanged) {
            MediaMetadataCompat.Builder metadata = new MediaMetadataCompat.Builder()
                .putString(MediaMetadataCompat.METADATA_KEY_MEDIA_ID, CarMediaService.CURRENT)
                .putString(MediaMetadataCompat.METADATA_KEY_TITLE, app.title)
                .putString(MediaMetadataCompat.METADATA_KEY_ARTIST, app.artist)
                .putLong(MediaMetadataCompat.METADATA_KEY_DURATION, durationMs());
            if (app.artwork != null) metadata.putBitmap(MediaMetadataCompat.METADATA_KEY_ALBUM_ART, app.artwork);
            session.setMetadata(metadata.build());
            lastTitle = app.title; lastArtist = app.artist; lastDuration = durationMs(); lastArtwork = app.artwork;
            CarMediaService.invalidate();
        }
        lastAvailable = true;
        long actions = PlaybackStateCompat.ACTION_PLAY | PlaybackStateCompat.ACTION_PAUSE |
            PlaybackStateCompat.ACTION_PLAY_PAUSE | PlaybackStateCompat.ACTION_STOP |
            PlaybackStateCompat.ACTION_PLAY_FROM_MEDIA_ID | PlaybackStateCompat.ACTION_PREPARE |
            PlaybackStateCompat.ACTION_PREPARE_FROM_MEDIA_ID | PlaybackStateCompat.ACTION_PLAY_FROM_SEARCH;
        if ((app.mediaFeatures & Feature.SEEK_TO) != 0) actions |= PlaybackStateCompat.ACTION_SEEK_TO;
        if ((app.mediaFeatures & Feature.NEXT_TRACK) != 0) actions |= PlaybackStateCompat.ACTION_SKIP_TO_NEXT;
        if ((app.mediaFeatures & Feature.PREVIOUS_TRACK) != 0) actions |= PlaybackStateCompat.ACTION_SKIP_TO_PREVIOUS;
        PlaybackStateCompat.Builder state = new PlaybackStateCompat.Builder().setActions(actions);
        boolean car=CarMediaService.connected();
        if(car){
            int shuffle=app.carBrowse.shuffleMode(), repeat=app.carBrowse.repeatMode();
            // The host lays out native previous/play/next and inserts these
            // additional actions in this order, if it has enough space.
            state.addCustomAction(CAR_SHUFFLE,Texts.t(shuffle<0?"Shuffle":shuffle==0?"Shuffle off":shuffle==1?"Shuffle on":"Smart Shuffle"),
                shuffle<=0?R.drawable.ic_car_shuffle:shuffle==1?R.drawable.ic_car_shuffle_on:R.drawable.ic_car_shuffle_smart);
            state.addCustomAction(CAR_REPEAT,Texts.t(repeat<0?"Loop":repeat==0?"Loop off":repeat==1?"Loop all":"Loop one"),
                repeat<=0?R.drawable.ic_car_repeat:repeat==1?R.drawable.ic_car_repeat_on:R.drawable.ic_car_repeat_one);
        }
        int playbackState=app.playing ? PlaybackStateCompat.STATE_PLAYING : starting ? PlaybackStateCompat.STATE_BUFFERING : PlaybackStateCompat.STATE_PAUSED;
        long position=Math.max(0, (long)(app.position*1000));
        float speed=app.playing ? (float)app.playbackRate : 0f;
        // Listeners advance the position themselves. Repeating an unchanged state
        // wakes the car screen, and this app's main thread, for nothing.
        java.util.List<Object> next=java.util.Arrays.asList(playbackState,actions,speed,car,
            car?app.carBrowse.shuffleMode():-1,car?app.carBrowse.repeatMode():-1);
        long expected=publishedPosition+(long)((app.positionUpdatedAt-publishedAt)*speed);
        if(metadataChanged || !next.equals(publishedState) || Math.abs(position-expected)>=750) {
            session.setPlaybackState(state.setState(playbackState,position,speed,app.positionUpdatedAt).build());
            publishedState=next; publishedPosition=position; publishedAt=app.positionUpdatedAt;
        }
        boolean changed = metadataChanged || !stateKnown || lastPlaying != app.playing;
        // A browser connection without playback must not post a notification
        // or promote the bound-only private service to foreground.
        if (!started) return;
        // Android does not give this back to an app in the background, and may then freeze or end the page.
        // So it is kept from one song to the next, and during a call.
        if (app.playing || waitingForNext || (starting || resuming || app.betweenSongs || app.interrupted()) && foreground) {
            if (foreground ? changed : changed || android.os.SystemClock.elapsedRealtime() >= foregroundAgainAt) goForeground();
            if (acquireFocus && app.playing) app.holdPlaybackFocus();
        } else {
            // Keep pause/resume controls available, without an idle foreground service.
            if (foreground) stopForeground(STOP_FOREGROUND_DETACH);
            foreground = false;
            if (changed) getSystemService(NotificationManager.class).notify(NOTIFICATION_ID, notification());
        }
        stateKnown = true; lastPlaying = app.playing;
    }

    /** Only for a test: Android refuses this by itself while OnlyFy is in the background. */
    static boolean refuseForeground;
    static boolean inForeground() { return current != null && current.foreground; }
    private static final long FOREGROUND_AGAIN_MS = 10_000L;
    private long foregroundAgainAt;
    private final Runnable foregroundAgain = () -> { if (app.playing && !foreground) update(false); };
    /** Android can refuse this when music starts in the background. The music goes on, and it is tried again. */
    @android.annotation.SuppressLint({"MissingPermission", "NotificationPermission"})
    private void goForeground() {
        ui.removeCallbacks(foregroundAgain);
        try {
            if (refuseForeground) throw new IllegalStateException("Refused by a test");
            startForeground(NOTIFICATION_ID, notification());
            foreground = true;
        } catch (IllegalStateException refused) {
            foreground = false;
            EventLog.w("OnlyFy", "Player notification refused in the background: " + refused.getClass().getSimpleName());
            getSystemService(NotificationManager.class).notify(NOTIFICATION_ID, notification());
            foregroundAgainAt = android.os.SystemClock.elapsedRealtime() + FOREGROUND_AGAIN_MS;
            ui.postDelayed(foregroundAgain, FOREGROUND_AGAIN_MS);
        }
    }

    /** The page rounds the length differently from one report to the next. */
    private boolean durationChanged() {
        long now=durationMs();
        return (now==0)!=(lastDuration<=0) || Math.abs(now-lastDuration)>=1000;
    }
    private long durationMs() { return Double.isFinite(app.duration) && app.duration > 0 ? (long)(app.duration*1000) : 0; }
    private PendingIntent openApp() {
        return openApp(this);
    }
    private PendingIntent action(String action) { return action(this, action); }
    static PendingIntent openApp(android.content.Context context) {
        return PendingIntent.getActivity(context, 0, new Intent(context, MainActivity.class)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }
    static PendingIntent action(android.content.Context context, String action) {
        return PendingIntent.getForegroundService(context, action.hashCode(), new Intent(context, PlaybackService.class)
            .setAction(action), PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }
    private Notification notification() {
        boolean loading = starting && !hasTrack();
        Notification.Builder builder = new Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_play).setContentTitle(loading ? app.shownName() : app.title).setContentText(loading ? Texts.t("Starting music…") : app.artist)
            .setCategory(Notification.CATEGORY_TRANSPORT).setVisibility(Notification.VISIBILITY_PUBLIC)
            .setContentIntent(openApp()).setOnlyAlertOnce(true).setShowWhen(false)
            .setOngoing(app.playing || waitingForNext || starting).setColor(Theme.ONLYFY_BLUE);
        // Android 13 and later draws its own buttons for the media session.
        boolean skip = android.os.Build.VERSION.SDK_INT < 33;
        if (skip) builder.addAction(new Notification.Action.Builder(R.drawable.ic_previous, Texts.t("Previous song"), action("previous")).build());
        builder.addAction(new Notification.Action.Builder(app.playing ? R.drawable.ic_pause : R.drawable.ic_play,
                Texts.t(app.playing ? "Pause" : "Play"), action(app.playing ? "pause" : "play")).build());
        if (skip) builder.addAction(new Notification.Action.Builder(R.drawable.ic_next, Texts.t("Next song"), action("next")).build());
        builder.addAction(new Notification.Action.Builder(R.drawable.ic_close, Texts.t("Stop"), action("stop")).build())
            .setStyle(new Notification.MediaStyle().setMediaSession((MediaSession.Token) session.getSessionToken().getToken()).setShowActionsInCompactView(skip ? new int[]{0, 1, 2} : new int[]{0, 1}));
        if (app.artwork != null) builder.setLargeIcon(app.artwork);
        return builder.build();
    }
    private void stopPlayback() {
        app.cancelFocusResume();
        if (app.media != null) app.media.pause();
        app.playing = false;
        finishPlayback();
    }

    private void finishPlayback() {
        cancelCarStart();
        waitingForNext = false;
        stopped = true;
        started = false;
        stateKnown = false;
        ui.removeCallbacks(endSession);
        if (foreground) stopForeground(STOP_FOREGROUND_REMOVE);
        foreground = false;
        getSystemService(NotificationManager.class).cancel(NOTIFICATION_ID);
        update(false);
        app.releaseBackground();
        app.watchIdle();
        stopSelf(); // A car browser can keep the session bound, but not foreground.
    }

    @Override public void onTaskRemoved(Intent rootIntent) { if(!app.carRequested){stopPlayback();app.dismissPhoneTask();} }
    @Override public void onDestroy() {
        boolean ownsNotification = current == this;
        if (ownsNotification) current = null;
        if (ownsNotification) { cancelCarStart(); app.releaseBackground(); }
        ui.removeCallbacksAndMessages(null);
        session.setActive(false); session.release();
        app.equalizer.update();
        if (ownsNotification) {
            stopForeground(STOP_FOREGROUND_REMOVE);
            getSystemService(NotificationManager.class).cancel(NOTIFICATION_ID);
        }
        // A delayed destruction of an old service must not pause a newly started track.
        super.onDestroy();
    }
    @Override public IBinder onBind(Intent intent) { return browserBinder; }
}

