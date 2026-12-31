package app.onlyfy;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Shader;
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
    /** The song above previous, play and next, on its blurred cover. */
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

    @Override public void onReceive(Context context, Intent intent) {
        // This also starts OnlyFy when it was closed.
        String action = String.valueOf(intent.getAction());
        EventLog.add("App", "home screen widget: " + action.substring(action.lastIndexOf('.') + 1));
        super.onReceive(context, intent);
    }

    @Override public void onUpdate(Context context, AppWidgetManager manager, int[] ids) {
        manager.updateAppWidget(ids, views((FyApp)context.getApplicationContext(), layout()));
    }

    /** Cheap to call on every playback report: only a visible change reaches the home screen. */
    static void refresh(FyApp app) {
        java.util.List<Object> state = java.util.Arrays.asList(Texts.code(), hasSong(app), app.playing, PlaybackService.starting(), app.startFailed, app.title, app.artist, app.artwork, app.yeatFy());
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
            EventLog.w("OnlyFy", "Cannot update the home screen widget", error);
        }
    }

    private static boolean hasSong(FyApp app) {
        return !app.closing && app.media != null && app.title != null && !app.title.isEmpty() && !"Spotify".equals(app.title);
    }

    /** Android skips the parts that a layout does not have. */
    static RemoteViews views(FyApp app, int layout) {
        RemoteViews views = new RemoteViews(app.getPackageName(), layout);
        boolean song = hasSong(app);
        boolean starting = PlaybackService.starting() && !app.playing;
        PendingIntent open = PlaybackService.openApp(app);
        // Without a song, a tap anywhere starts the music and leaves the app closed. Where that did not
        // work, for example without a sign-in, the app itself has to open.
        PendingIntent begin = app.startFailed ? open : PlaybackService.action(app, "play");
        views.setOnClickPendingIntent(R.id.widget_card, song || starting ? open : begin);
        String hint = starting ? Texts.t("Starting music…") : app.startFailed ? Texts.t("Tap to open OnlyFy").replace("OnlyFy", app.shownName()) : Texts.t("Tap to play music");
        boolean buttons = layout == R.layout.player_widget_buttons;
        views.setTextViewText(R.id.widget_title, starting && buttons ? hint :
            !song ? buttons ? hint : app.shownName() : buttons && !app.artist.isEmpty() ? app.title + " · " + app.artist : app.title);
        views.setTextViewText(R.id.widget_artist, song && !starting ? app.artist : hint);
        boolean fills = layout == R.layout.player_widget_cover, round = layout == R.layout.player_widget_button;
        Bitmap art = song ? app.artwork : null;
        if (art != null) views.setImageViewBitmap(R.id.widget_cover,
            // Android 12 and later cut the whole widget to its rounded shape.
            fills ? rounded(art, 480, android.os.Build.VERSION.SDK_INT < 31 ? 64 : 0, 0) :
            buttons ? blurred(art) :
            // Darker, so that the white symbol on it stays readable.
            round ? rounded(art, 240, 120, 0x73000000) :
            layout == R.layout.player_widget_large ? rounded(art, 360, 48, 0) : rounded(art, 200, 40, 0));
        else views.setImageViewResource(R.id.widget_cover, fills && android.os.Build.VERSION.SDK_INT >= 31 ? R.drawable.widget_art_full : buttons ? R.drawable.widget_glow : round ? R.drawable.widget_round : R.drawable.widget_art);
        if (!fills && !round && !buttons) views.setInt(R.id.widget_back, "setColorFilter", art == null ? 0xff17303c : cardColor(art));
        views.setViewVisibility(R.id.widget_wait, starting ? android.view.View.VISIBLE : android.view.View.GONE);
        views.setImageViewResource(R.id.widget_play, starting ? android.R.color.transparent : app.playing && song ? R.drawable.ic_pause : R.drawable.ic_play);
        views.setContentDescription(R.id.widget_play, Texts.t(starting ? "Stop" : app.playing && song ? "Pause" : "Play"));
        views.setContentDescription(R.id.widget_next, Texts.t("Next song"));
        views.setContentDescription(R.id.widget_previous, Texts.t("Previous song"));
        views.setOnClickPendingIntent(R.id.widget_play, starting ? PlaybackService.action(app, "stop") :
            song && app.playing ? PlaybackService.action(app, "pause") : begin);
        views.setOnClickPendingIntent(R.id.widget_next, song || !app.startFailed ? PlaybackService.action(app, "next") : open);
        views.setOnClickPendingIntent(R.id.widget_previous, song || !app.startFailed ? PlaybackService.action(app, "previous") : open);
        return views;
    }

    /** The middle of the cover, out of focus and dark enough for white text. */
    private static Bitmap blurred(Bitmap cover) {
        int side = Math.min(cover.getWidth(), cover.getHeight());
        Bitmap band = Bitmap.createBitmap(cover, (cover.getWidth() - side) / 2, (cover.getHeight() - side / 3) / 2, side, Math.max(1, side / 3));
        for (int width : new int[]{96, 24, 9, 24, 96, 480}) band = Bitmap.createScaledBitmap(band, width, width / 3, true);
        Bitmap result = Bitmap.createBitmap(480, 160, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(result);
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        paint.setShader(new BitmapShader(band, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP));
        // Android 12 and later cut the whole widget to its rounded shape.
        int corner = android.os.Build.VERSION.SDK_INT < 31 ? 48 : 0;
        canvas.drawRoundRect(0, 0, 480, 160, corner, corner, paint);
        Paint shade = new Paint(Paint.ANTI_ALIAS_FLAG);
        shade.setColor(0x80000000);
        canvas.drawRoundRect(0, 0, 480, 160, corner, corner, shade);
        return result;
    }

    private static Bitmap rounded(Bitmap cover, int size, int corner, int shade) {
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
        if (shade != 0) {
            Paint over = new Paint(Paint.ANTI_ALIAS_FLAG);
            over.setColor(shade);
            new Canvas(result).drawRoundRect(0, 0, size, size, corner, corner, over);
        }
        return result;
    }

    /** The strongest color of the cover, dark enough for white text. */
    static int cardColor(Bitmap cover) {
        Bitmap small = Bitmap.createScaledBitmap(cover, 16, 16, true);
        double red = 0, green = 0, blue = 0, all = 0;
        float[] hsv = new float[3];
        for (int i = 0; i < 256; i++) {
            int color = small.getPixel(i % 16, i / 16);
            Color.colorToHSV(color, hsv);
            double weight = .02 + hsv[1] * hsv[2];
            red += Color.red(color) * weight; green += Color.green(color) * weight; blue += Color.blue(color) * weight; all += weight;
        }
        Color.RGBToHSV((int)(red / all), (int)(green / all), (int)(blue / all), hsv);
        hsv[1] = Math.min(hsv[1], .75f);
        hsv[2] = Math.max(.2f, Math.min(hsv[2], .4f));
        return Color.HSVToColor(hsv);
    }
}
