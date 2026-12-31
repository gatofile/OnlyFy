package app.onlyfy;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.view.KeyEvent;

/**
 * Play on a car, headphones or a watch while OnlyFy is closed: Android hands it to the player that was used last.
 * With OnlyFy open, its media session gets the buttons and this is not called.
 */
public final class MediaButtons extends BroadcastReceiver {
    @SuppressWarnings("deprecation")
    @Override public void onReceive(Context context, Intent intent) {
        if (!Intent.ACTION_MEDIA_BUTTON.equals(intent.getAction())) return;
        KeyEvent key = intent.getParcelableExtra(Intent.EXTRA_KEY_EVENT);
        if (key == null || key.getAction() != KeyEvent.ACTION_DOWN || key.getRepeatCount() > 0) return;
        FyApp app = (FyApp)context.getApplicationContext();
        String action = switch (key.getKeyCode()) {
            case KeyEvent.KEYCODE_MEDIA_PLAY -> "play";
            // One button for both.
            case KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_HEADSETHOOK -> app.playing ? "pause" : "play";
            default -> null;
        };
        // The other buttons have nothing to do without music.
        if (action == null) return;
        EventLog.i("OnlyFy", "A media button woke OnlyFy: " + action);
        try {
            context.startForegroundService(new Intent(context, PlaybackService.class).setAction(action));
        } catch (RuntimeException notAllowed) { EventLog.w("OnlyFy", "Android did not allow the media button to start the player", notAllowed); }
    }
}
