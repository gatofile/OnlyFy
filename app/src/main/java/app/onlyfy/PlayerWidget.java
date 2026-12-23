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

/** Home screen player: cover, song, play or pause, and next. */
public final class PlayerWidget extends AppWidgetProvider {
    private static java.util.List<Object> shown;

    @Override public void onUpdate(Context context, AppWidgetManager manager, int[] ids) {
        manager.updateAppWidget(ids, views((FyApp)context.getApplicationContext()));
    }

    /** Cheap to call on every playback report: only a visible change reaches the home screen. */
    static void refresh(FyApp app) {
        java.util.List<Object> state = java.util.Arrays.asList(hasSong(app), app.playing, app.title, app.artist, app.artwork);
        if (state.equals(shown)) return;
        shown = state;
        try {
            AppWidgetManager manager = AppWidgetManager.getInstance(app);
            if (manager == null) return; // Not every device has a home screen with widgets.
            ComponentName widget = new ComponentName(app, PlayerWidget.class);
            if (manager.getAppWidgetIds(widget).length > 0) manager.updateAppWidget(widget, views(app));
        } catch (RuntimeException error) {
            android.util.Log.w("OnlyFy", "Cannot update the home screen widget", error);
        }
    }

    private static boolean hasSong(FyApp app) {
        return !app.closing && app.media != null && app.title != null && !app.title.isEmpty() && !"Spotify".equals(app.title);
    }

    static RemoteViews views(FyApp app) {
        RemoteViews views = new RemoteViews(app.getPackageName(), R.layout.player_widget);
        boolean song = hasSong(app);
        PendingIntent open = PlaybackService.openApp(app);
        views.setOnClickPendingIntent(R.id.widget_card, open);
        views.setTextViewText(R.id.widget_title, song ? app.title : "OnlyFy");
        views.setTextViewText(R.id.widget_artist, song ? app.artist : "Tap to play music");
        if (song && app.artwork != null) views.setImageViewBitmap(R.id.widget_cover, rounded(app.artwork));
        else views.setImageViewResource(R.id.widget_cover, R.drawable.loading_logo);
        views.setImageViewResource(R.id.widget_play, app.playing && song ? R.drawable.ic_pause : R.drawable.ic_play);
        views.setContentDescription(R.id.widget_play, app.playing && song ? "Pause" : "Play");
        // Only the web player can start music, so without one the button opens the app.
        views.setOnClickPendingIntent(R.id.widget_play,
            song ? PlaybackService.action(app, app.playing ? "pause" : "play") : open);
        views.setViewVisibility(R.id.widget_next, song ? View.VISIBLE : View.GONE);
        if (song) views.setOnClickPendingIntent(R.id.widget_next, PlaybackService.action(app, "next"));
        return views;
    }

    private static Bitmap rounded(Bitmap cover) {
        int size = 192, side = Math.min(cover.getWidth(), cover.getHeight());
        Bitmap result = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        BitmapShader shader = new BitmapShader(cover, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
        Matrix fit = new Matrix();
        fit.setTranslate(-(cover.getWidth() - side) / 2f, -(cover.getHeight() - side) / 2f);
        fit.postScale(size / (float)side, size / (float)side);
        shader.setLocalMatrix(fit);
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        paint.setShader(shader);
        new Canvas(result).drawRoundRect(0, 0, size, size, 28, 28, paint);
        return result;
    }
}
