package app.onlyfy;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Shader;
import android.view.View;
import android.widget.RemoteViews;

/** Home screen player: cover, song, play or pause, and next. The classes below show the same in other forms. */
public class PlayerWidget extends AppWidgetProvider {
    /** Bigger cover, and previous. */
    public static final class Large extends PlayerWidget {
        @Override int layout() { return R.layout.player_widget_large; }
    }
    /** The cover fills the widget. */
    public static final class Cover extends PlayerWidget {
        @Override int layout() { return R.layout.player_widget_cover; }
    }
    /** Previous, play and next only. */
    public static final class Buttons extends PlayerWidget {
        @Override int layout() { return R.layout.player_widget_buttons; }
    }
    /** One round button on top of the cover. */
    public static final class Button extends PlayerWidget {
        @Override int layout() { return R.layout.player_widget_button; }
    }
    static final PlayerWidget[] KINDS = {new PlayerWidget(), new Large(), new Cover(), new Buttons(), new Button()};

    private static java.util.List<Object> shown;

    int layout() { return R.layout.player_widget; }

    @Override public void onUpdate(Context context, AppWidgetManager manager, int[] ids) {
        manager.updateAppWidget(ids, views((FyApp)context.getApplicationContext(), layout()));
    }

    /** Cheap to call on every playback report: only a visible change reaches the home screen. */
    static void refresh(FyApp app) {
        java.util.List<Object> state = java.util.Arrays.asList(hasSong(app), app.playing, app.title, app.artist, app.artwork);
        if (state.equals(shown)) return;
        shown = state;
        try {
            AppWidgetManager manager = AppWidgetManager.getInstance(app);
            if (manager == null) return; // Not every device has a home screen with widgets.
            for (PlayerWidget kind : KINDS) {
                ComponentName widget = new ComponentName(app, kind.getClass());
                if (manager.getAppWidgetIds(widget).length > 0) manager.updateAppWidget(widget, views(app, kind.layout()));
            }
        } catch (RuntimeException error) {
            android.util.Log.w("OnlyFy", "Cannot update the home screen widget", error);
        }
    }

    private static boolean hasSong(FyApp app) {
        return !app.closing && app.media != null && app.title != null && !app.title.isEmpty() && !"Spotify".equals(app.title);
    }

    /** Android skips the parts that a layout does not have. */
    static RemoteViews views(FyApp app, int layout) {
        RemoteViews views = new RemoteViews(app.getPackageName(), layout);
        boolean song = hasSong(app);
        PendingIntent open = PlaybackService.openApp(app);
        views.setOnClickPendingIntent(R.id.widget_card, open);
        views.setTextViewText(R.id.widget_title, song ? app.title : "OnlyFy");
        views.setTextViewText(R.id.widget_artist, song ? app.artist : "Tap to play music");
        boolean fills = layout == R.layout.player_widget_cover, round = layout == R.layout.player_widget_button;
        if (layout == R.layout.player_widget_buttons) { /* no cover */ }
        else if (song && app.artwork != null) views.setImageViewBitmap(R.id.widget_cover,
            // Android 12 and later cut the whole widget to its rounded shape.
            fills ? rounded(app.artwork, 480, android.os.Build.VERSION.SDK_INT < 31 ? 64 : 0) : round ? rounded(app.artwork, 192, 96) :
            layout == R.layout.player_widget_large ? rounded(app.artwork, 320, 40) : rounded(app.artwork, 192, 28));
        else if (round) views.setImageViewResource(R.id.widget_cover, android.R.color.transparent);
        else views.setImageViewResource(R.id.widget_cover, R.drawable.loading_logo);
        views.setImageViewResource(R.id.widget_play, app.playing && song ? R.drawable.ic_pause : R.drawable.ic_play);
        views.setContentDescription(R.id.widget_play, app.playing && song ? "Pause" : "Play");
        // Only the web player can start music, so without one the button opens the app.
        views.setOnClickPendingIntent(R.id.widget_play,
            song ? PlaybackService.action(app, app.playing ? "pause" : "play") : open);
        // The widget with only buttons keeps its shape; there they open the app too.
        int without = layout == R.layout.player_widget_buttons ? View.VISIBLE : View.GONE;
        views.setViewVisibility(R.id.widget_next, song ? View.VISIBLE : without);
        views.setViewVisibility(R.id.widget_previous, song ? View.VISIBLE : without);
        views.setOnClickPendingIntent(R.id.widget_next, song ? PlaybackService.action(app, "next") : open);
        views.setOnClickPendingIntent(R.id.widget_previous, song ? PlaybackService.action(app, "previous") : open);
        return views;
    }

    private static Bitmap rounded(Bitmap cover, int size, int corner) {
        int side = Math.min(cover.getWidth(), cover.getHeight());
        Bitmap result = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        BitmapShader shader = new BitmapShader(cover, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
        Matrix fit = new Matrix();
        fit.setTranslate(-(cover.getWidth() - side) / 2f, -(cover.getHeight() - side) / 2f);
        fit.postScale(size / (float)side, size / (float)side);
        shader.setLocalMatrix(fit);
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        paint.setShader(shader);
        new Canvas(result).drawRoundRect(0, 0, size, size, corner, corner, paint);
        return result;
    }
}
