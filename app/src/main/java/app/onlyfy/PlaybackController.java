package app.onlyfy;

import android.content.*;
import android.media.*;
import android.os.*;

/** Audio focus and a bounded playback wake lock, for the media playback service. */
final class PlaybackController {
    private final FyApp app;
    private final AudioManager audio;
    private final AudioFocusRequest focus;
    private final PowerManager.WakeLock wakeLock;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private boolean focusHeld, focusRequested, resumeOnFocus, delayed;
    private long lostAt;
    private final Runnable renew = new Runnable() {
        @Override public void run() {
            if (app.playing && !app.closing) {
                wakeLock.acquire(120_000L);
                ui.postDelayed(this, 60_000L);
            }
        }
    };
    private final BroadcastReceiver noisy = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            EventLog.add("Music", "headphones or speaker disconnected");
            app.cancelFocusResume();
            if (app.media != null) app.media.pause();
            PlaybackService.refresh();
        }
    };

    PlaybackController(FyApp application) {
        app = application;
        audio = app.getSystemService(AudioManager.class);
        wakeLock = app.getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "OnlyFy:Playback");
        wakeLock.setReferenceCounted(false);
        focus = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
            .setAcceptsDelayedFocusGain(true)
            .setOnAudioFocusChangeListener(change -> {
                if (app.closing) return;
                EventLog.add("Music", change == AudioManager.AUDIOFOCUS_GAIN ? "sound is OnlyFy's again" + (resumeOnFocus ? ", going on" : "") :
                    change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK ? "another app makes a short sound" :
                    change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT ? "paused by another app for a moment" : "another app took over the sound");
                if (change == AudioManager.AUDIOFOCUS_GAIN) {
                    focusHeld = true; delayed = false;
                    if (resumeOnFocus) { resumeOnFocus = false; if (!app.playing) PlaybackService.resumeAfterInterruption(app); }
                } else {
                    // A new song during a short sound, such as a direction, does not take the sound back.
                    if (change != AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK) focusHeld = delayed = false;
                    if (change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK) {
                        // Do not turn a temporary duck request into a hard stop.
                        // Android handles ducking; there is no paused track to resume.
                    } else {
                        // Between the ringing and the call itself the sound can come back for a moment,
                        // too short for the music to have started again.
                        resumeOnFocus = change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT &&
                            (app.playing || resumeOnFocus || PlaybackService.startingAgain());
                        lostAt = SystemClock.elapsedRealtime();
                        if (change == AudioManager.AUDIOFOCUS_LOSS) focusRequested = false;
                        if (app.playing) app.silentAfterCall = true;
                        PlaybackService.interrupted();
                        if (app.media != null) app.media.pause();
                    }
                }
                PlaybackService.refresh();
            }).build();
        IntentFilter filter = new IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY);
        if (Build.VERSION.SDK_INT >= 33) app.registerReceiver(noisy, filter, Context.RECEIVER_NOT_EXPORTED);
        else app.registerReceiver(noisy, filter);
    }

    void play() {
        // A late report of music that was just paused for a call must not ask for the sound again.
        boolean justLost = resumeOnFocus && !delayed && SystemClock.elapsedRealtime() - lostAt < 3_000L;
        if (!focusHeld && !justLost) {
            int result = audio.requestAudioFocus(focus);
            focusHeld = result == AudioManager.AUDIOFOCUS_REQUEST_GRANTED;
            focusRequested = result != AudioManager.AUDIOFOCUS_REQUEST_FAILED;
            resumeOnFocus = delayed = result == AudioManager.AUDIOFOCUS_REQUEST_DELAYED;
            if (result == AudioManager.AUDIOFOCUS_REQUEST_FAILED) {
                // GeckoView has already started the user-requested media. A denied or
                // temporarily unavailable focus request must not immediately pause it.
                EventLog.w("OnlyFy", "Audio focus request was denied; keeping playback active");
            }
        }
        // Keep the browser alive independently of whether Android grants focus.
        wakeLock.acquire(120_000L);
        ui.removeCallbacks(renew);
        ui.postDelayed(renew, 60_000L);
    }

    void pause() {
        ui.removeCallbacks(renew);
        if (wakeLock.isHeld()) wakeLock.release();
        // Played during a call, and then paused by the user: that is not undone when the call ends.
        if (delayed) resumeOnFocus = delayed = false;
        if (!resumeOnFocus && focusRequested) { audio.abandonAudioFocusRequest(focus); focusRequested = false; focusHeld = false; }
    }

    /** The music waits for a call or another short sound to end. */
    boolean interrupted() { return resumeOnFocus && !app.playing; }
    void cancelResume() { resumeOnFocus = false; if (!app.playing) pause(); }
    void stop() { resumeOnFocus = false; pause(); }

    void dispose() { stop(); app.unregisterReceiver(noisy); }
}
