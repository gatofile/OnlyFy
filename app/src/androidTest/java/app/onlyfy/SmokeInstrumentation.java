package app.onlyfy;

import android.app.Instrumentation;
import android.app.Activity;
import android.content.Intent;
import android.graphics.Bitmap;
import android.os.Bundle;
import android.os.SystemClock;
import android.util.Base64;
import android.view.View;
import android.widget.Button;
import android.widget.ProgressBar;
import android.widget.TextView;
import java.util.concurrent.atomic.AtomicBoolean;

/** Device integration check: real Gecko video playback and Android lock-screen media controls. */
public final class SmokeInstrumentation extends Instrumentation {
    private boolean updatePromptTest, spotifyLinkTest, dialogLayoutTest;

    @Override public void onCreate(Bundle arguments) {
        super.onCreate(arguments);
        updatePromptTest = arguments != null && "true".equals(arguments.getString("updatePrompt"));
        spotifyLinkTest = arguments != null && "true".equals(arguments.getString("spotifyLinks"));
        dialogLayoutTest = arguments != null && "true".equals(arguments.getString("dialogLayout"));
        start();
    }

    private void check(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }

    private void await(java.util.function.BooleanSupplier condition, String message) {
        long deadline = SystemClock.elapsedRealtime() + 60_000L;
        while (SystemClock.elapsedRealtime() < deadline) {
            AtomicBoolean value = new AtomicBoolean();
            runOnMainSync(() -> value.set(condition.getAsBoolean()));
            if (value.get()) return;
            SystemClock.sleep(200L);
        }
        throw new AssertionError(message);
    }

    private void checkLinkSetupPrompt(MainActivity activity) {
        android.content.SharedPreferences prefs = activity.getSharedPreferences("onlyfy", android.content.Context.MODE_PRIVATE);
        runOnMainSync(() -> {
            if (activity.linkSetupDialog != null) activity.linkSetupDialog.dismiss();
            prefs.edit().remove(MainActivity.LINK_SETUP_SHOWN).apply();
            activity.maybePromptSpotifyLinks();
        });
        waitForIdleSync();
        android.app.AlertDialog dialog = activity.linkSetupDialog;
        check(dialog != null && dialog.isShowing(), "First-launch link setup was not displayed");
        check("Activate links".contentEquals(dialog.getButton(android.content.DialogInterface.BUTTON_POSITIVE).getText()), "Activation button is missing");
        check(prefs.getBoolean(MainActivity.LINK_SETUP_SHOWN, false), "Link setup prompt was not recorded");

        android.content.IntentFilter filter = new android.content.IntentFilter(android.os.Build.VERSION.SDK_INT >= 31
            ? android.provider.Settings.ACTION_APP_OPEN_BY_DEFAULT_SETTINGS
            : android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS);
        filter.addDataScheme("package");
        ActivityMonitor monitor = addMonitor(filter, null, true);
        runOnMainSync(() -> dialog.getButton(android.content.DialogInterface.BUTTON_POSITIVE).performClick());
        waitForIdleSync();
        check(monitor.getHits() == 1, "Activation button did not launch Android settings");
        removeMonitor(monitor);
        runOnMainSync(activity::maybePromptSpotifyLinks);
        waitForIdleSync();
        check(!dialog.isShowing() && activity.linkSetupDialog == dialog, "Link setup prompt appeared twice");
    }

    private void checkUpdatePrompts(Activity activity) {
        for (UpdatePrompt.Stage stage : UpdatePrompt.Stage.values()) {
            AtomicBoolean actionCalled = new AtomicBoolean();
            UpdatePrompt[] shown = new UpdatePrompt[1];
            boolean downloading = stage == UpdatePrompt.Stage.DOWNLOADING;
            Runnable action = () -> actionCalled.set(true);
            runOnMainSync(() -> {
                UpdatePrompt prompt = new UpdatePrompt(activity, stage, "1.3.2",
                    downloading ? null : action, downloading ? action : null);
                prompt.show();
                if (downloading) prompt.setDownloadProgress(43);
                shown[0] = prompt;
            });
            waitForIdleSync();
            UpdatePrompt prompt = shown[0];
            TextView version = prompt.findViewById(R.id.update_version);
            check(version.isShown() && "OnlyFy 1.3.2".contentEquals(version.getText()), "Update version must be visible");
            Button button = prompt.findViewById(downloading ? R.id.update_secondary : R.id.update_primary);
            android.graphics.Rect visible = new android.graphics.Rect();
            int minimum = Math.round(48 * activity.getResources().getDisplayMetrics().density);
            check(button.getGlobalVisibleRect(visible) && visible.height() >= minimum, "Update action is clipped for " + stage);
            if (downloading) {
                ProgressBar progress = prompt.findViewById(R.id.update_progress);
                check(progress.getVisibility() == View.VISIBLE && !progress.isIndeterminate() && progress.getProgress() == 43,
                    "Download progress did not update");
                runOnMainSync(() -> prompt.setDownloadProgress(100));
                TextView label = prompt.findViewById(R.id.update_progress_label);
                check(progress.isIndeterminate() && activity.getText(R.string.update_verifying).equals(label.getText()),
                    "Verification status did not display");
            }
            runOnMainSync(button::performClick);
            check(actionCalled.get() && !prompt.isShowing(), "Update action did not dismiss " + stage);
        }
    }

    private void checkSpotifyLinks(MainActivity activity) {
        FyApp app = (FyApp)activity.getApplication();
        await(() -> app.ready && app.navigationStarted, "Cold-start link did not start navigation");
        check("https://open.spotify.com/track/4cOdK2wGLETKBW3PvgPWqT?si=onlyfy-test".equals(app.lastSpotifyNavigation),
            "Cold-start link was replaced by the home page");
        org.mozilla.geckoview.GeckoSession session = app.session;

        // A normally shared HTTPS URL must resolve to OnlyFy once the user selects its domains.
        for (String url : new String[] {
                "https://open.spotify.com/playlist/37i9dQZF1DXcBWIGoYBM5M",
                "https://spotify.link/example",
                "https://spotify.app.link/example",
                "spotify:album:6JWc4iAiJ9FjyK0g7aD6Hj" }) {
            Intent view = new Intent(Intent.ACTION_VIEW, android.net.Uri.parse(url)).addCategory(Intent.CATEGORY_BROWSABLE);
            java.util.List<android.content.pm.ResolveInfo> handlers = activity.getPackageManager().queryIntentActivities(view.setPackage(activity.getPackageName()), android.content.pm.PackageManager.MATCH_DEFAULT_ONLY);
            check(handlers.stream().anyMatch(info -> activity.getPackageName().equals(info.activityInfo.packageName)),
                "Missing registered intent handler: " + url);
        }
        String warm = "https://open.spotify.com/album/6JWc4iAiJ9FjyK0g7aD6Hj?si=warm";
        runOnMainSync(() -> activity.startActivity(new Intent(Intent.ACTION_VIEW, android.net.Uri.parse(warm))
            .addCategory(Intent.CATEGORY_BROWSABLE).setPackage(activity.getPackageName())));
        await(() -> warm.equals(app.lastSpotifyNavigation), "Warm link did not navigate");
        check(app.session == session && app.activity.get() == activity, "Warm link must reuse the persistent activity/session");

        runOnMainSync(() -> activity.startActivity(new Intent(Intent.ACTION_VIEW, android.net.Uri.parse("spotify:episode:123abc"))
            .addCategory(Intent.CATEGORY_BROWSABLE).setPackage(activity.getPackageName())));
        String episode = "https://open.spotify.com/episode/123abc";
        await(() -> episode.equals(app.lastSpotifyNavigation), "spotify: URI did not navigate as HTTPS");
        runOnMainSync(() -> activity.startActivity(new Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://open.spotify.com.evil.test/track/abc"))
            .setClass(activity, MainActivity.class)));
        waitForIdleSync();
        check(episode.equals(app.lastSpotifyNavigation), "An invalid explicit intent must not navigate");
    }

    private static String asset(android.content.Context context, String path) throws java.io.IOException {
        try (java.io.InputStream stream = context.getAssets().open(path)) {
            java.io.ByteArrayOutputStream bytes = new java.io.ByteArrayOutputStream();
            byte[] buffer = new byte[4096]; int n;
            while ((n = stream.read(buffer)) != -1) bytes.write(buffer, 0, n);
            return new String(bytes.toByteArray(), java.nio.charset.StandardCharsets.UTF_8);
        }
    }

    private void checkDialogLayout(MainActivity activity) throws java.io.IOException {
        FyApp app = (FyApp)activity.getApplication();
        await(() -> app.ready && app.navigationStarted, "Gecko did not initialize for dialog layout test");
        String html = asset(getContext(), "dialog-engine.html")
            .replace("/*ONLYFY_CSS*/", asset(getTargetContext(), "appearance/dark.css"))
            .replace("/*ONLYFY_JS*/", asset(getTargetContext(), "appearance/mobile-layout.js"));
        String uri = "data:text/html;base64," + Base64.encodeToString(html.getBytes(java.nio.charset.StandardCharsets.UTF_8), Base64.NO_WRAP);
        java.util.concurrent.atomic.AtomicReference<String> result = new java.util.concurrent.atomic.AtomicReference<>("");
        runOnMainSync(() -> {
            app.session.setContentDelegate(new org.mozilla.geckoview.GeckoSession.ContentDelegate() {
                @Override public void onTitleChange(org.mozilla.geckoview.GeckoSession s, String title) {
                    if (title != null && title.startsWith("OnlyFy dialog ")) result.set(title);
                }
                @Override public void onFirstContentfulPaint(org.mozilla.geckoview.GeckoSession s) {
                    app.pagePainted = true; activity.showStartupState();
                }
            });
            app.session.setNavigationDelegate(null);
            app.session.getSettings().setViewportMode(org.mozilla.geckoview.GeckoSessionSettings.VIEWPORT_MODE_MOBILE);
            app.session.loadUri(uri);
        });
        await(() -> !result.get().isEmpty(), "Gecko dialog test did not report a result");
        check("OnlyFy dialog PASS".equals(result.get()), result.get());
    }

    private void checkTrackShare(MainActivity activity) {
        String link = "https://open.spotify.com/track/4cOdK2wGLETKBW3PvgPWqT";
        Intent chooser = MainActivity.trackShareChooser(link);
        check(chooser != null && Intent.ACTION_CHOOSER.equals(chooser.getAction()), "Expected native chooser");
        Intent send = chooser.getParcelableExtra(Intent.EXTRA_INTENT);
        check(send != null && Intent.ACTION_SEND.equals(send.getAction()) && "text/plain".equals(send.getType()), "Expected text share");
        check(link.equals(send.getStringExtra(Intent.EXTRA_TEXT)), "Incorrect song link");
        check(MainActivity.trackShareChooser("https://example.com/track/4cOdK2wGLETKBW3PvgPWqT") == null, "External link accepted");
        check(MainActivity.trackShareChooser("https://open.spotify.com/album/4cOdK2wGLETKBW3PvgPWqT") == null, "Album link accepted");
        ActivityMonitor monitor = addMonitor(new android.content.IntentFilter(Intent.ACTION_CHOOSER), null, true);
        runOnMainSync(() -> activity.startActivity(chooser));
        waitForIdleSync();
        check(monitor.getHits() == 1, "Share chooser was not launched");
        removeMonitor(monitor);
    }

    @Override public void onStart() {
        Bundle result = new Bundle();
        try {
            Intent intent = new Intent(getTargetContext(), MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            if (spotifyLinkTest) intent.setAction(Intent.ACTION_VIEW).setData(android.net.Uri.parse("https://open.spotify.com/track/4cOdK2wGLETKBW3PvgPWqT?si=onlyfy-test"));
            MainActivity activity = (MainActivity)startActivitySync(intent);
            if (dialogLayoutTest) {
                checkDialogLayout(activity);
                checkTrackShare(activity);
                result.putString("stream", "PASS: GeckoView dialog layout and actions.\nPASS: Android song share chooser.\n");
                finish(Activity.RESULT_OK, result);
                return;
            }
            if (spotifyLinkTest) {
                checkSpotifyLinks(activity);
                result.putString("stream", "PASS: Spotify links on cold and warm starts.\n");
                finish(Activity.RESULT_OK, result);
                return;
            }
            if (updatePromptTest) {
                checkLinkSetupPrompt(activity);
                checkUpdatePrompts(activity);
                result.putString("stream", "PASS: update prompt layout and actions.\n");
                finish(Activity.RESULT_OK, result);
                return;
            }
            FyApp app = (FyApp)activity.getApplication();
            Bitmap launch = getUiAutomation().takeScreenshot();
            if (launch != null) {
                int pixel = launch.getPixel(Math.max(1, launch.getWidth()/16), launch.getHeight()/2);
                check(android.graphics.Color.red(pixel) < 100 && android.graphics.Color.green(pixel) < 100 && android.graphics.Color.blue(pixel) < 100, "Launch canvas must be dark");
                launch.recycle();
            }
            await(() -> app.ready, "Extensions did not become ready: " + app.error);
            check(app.extensions.size() == 2, "Both extensions must load");
            check(app.session.getSettings().getUserAgentMode() == org.mozilla.geckoview.GeckoSessionSettings.USER_AGENT_MODE_DESKTOP, "Desktop user agent is required");
            check(app.session.getSettings().getViewportMode() == org.mozilla.geckoview.GeckoSessionSettings.VIEWPORT_MODE_DESKTOP, "Desktop viewport is required");
            check(MainActivity.allowed("https://open.spotify.com/track/test"), "Spotify navigation must stay in app");
            check(!MainActivity.allowed("https://spotify.com.evil.test/"), "Lookalike domains must be rejected");
            byte[] clip;
            try (java.io.InputStream stream = getContext().getAssets().open("pip-test.webm")) {
                java.io.ByteArrayOutputStream bytes = new java.io.ByteArrayOutputStream();
                byte[] buffer = new byte[4096]; int n;
                while ((n = stream.read(buffer)) != -1) bytes.write(buffer, 0, n);
                clip = bytes.toByteArray();
            }
            String html = "<html style='background:#0f0f0f'><body style='margin:0;background:#0f0f0f'>" +
                "<video style='width:100%' autoplay loop playsinline controls src='data:video/webm;base64," +
                Base64.encodeToString(clip, Base64.NO_WRAP) + "'></video><script>" +
                "navigator.mediaSession.metadata=new MediaMetadata({title:'OnlyFy Test'});" +
                "navigator.mediaSession.setActionHandler('play',()=>document.querySelector('video').play());" +
                "navigator.mediaSession.setActionHandler('pause',()=>document.querySelector('video').pause());" +
                "document.querySelector('video').play();</script>" +
                "<button style='position:fixed;inset:0;font-size:40px' onclick=\"document.querySelector('video').play();this.remove()\">Play test clip</button></body></html>";
            String uri = "data:text/html;base64," + Base64.encodeToString(html.getBytes(java.nio.charset.StandardCharsets.UTF_8), Base64.NO_WRAP);
            AtomicBoolean loaded = new AtomicBoolean();
            runOnMainSync(() -> {
                app.session.setProgressDelegate(new org.mozilla.geckoview.GeckoSession.ProgressDelegate() {
                    @Override public void onPageStop(org.mozilla.geckoview.GeckoSession session, boolean success) { loaded.set(true); }
                });
                app.session.setNavigationDelegate(null);
                app.session.loadUri(uri);
            });
            await(loaded::get, "Local media test page did not load");
            SystemClock.sleep(1_000L);
            android.graphics.Point screen = new android.graphics.Point();
            activity.getWindowManager().getDefaultDisplay().getRealSize(screen);
            long tap = SystemClock.uptimeMillis();
            android.view.MotionEvent down = android.view.MotionEvent.obtain(tap, tap, android.view.MotionEvent.ACTION_DOWN, screen.x/2f, screen.y/2f, 0);
            android.view.MotionEvent up = android.view.MotionEvent.obtain(tap, tap+80, android.view.MotionEvent.ACTION_UP, screen.x/2f, screen.y/2f, 0);
            getUiAutomation().injectInputEvent(down, true); getUiAutomation().injectInputEvent(up, true);
            down.recycle(); up.recycle();
            await(() -> app.playing, "Local video did not play after a user tap");
            await(() -> PlaybackService.sessionToken() != null, "Android media session was not created");
            android.media.session.MediaController controller = new android.media.session.MediaController(activity, PlaybackService.sessionToken());
            await(() -> controller.getPlaybackState() != null && controller.getPlaybackState().getState() == android.media.session.PlaybackState.STATE_PLAYING,
                "Android player did not report playing");
            await(() -> controller.getMetadata() != null && "OnlyFy Test".equals(controller.getMetadata().getString(android.media.MediaMetadata.METADATA_KEY_TITLE)),
                "Lock-screen metadata did not contain the video title");
            check(activity.getSystemService(android.app.NotificationManager.class).getActiveNotifications().length == 1,
                "Playback must expose exactly one media notification");
            android.app.Notification posted = activity.getSystemService(android.app.NotificationManager.class).getActiveNotifications()[0].getNotification();
            android.media.session.MediaSession.Token postedToken = posted.extras.getParcelable(android.app.Notification.EXTRA_MEDIA_SESSION);
            check(controller.getSessionToken().equals(postedToken), "The notification must link to the active Android media session");
            android.app.NotificationChannel channel = activity.getSystemService(android.app.NotificationManager.class).getNotificationChannel("media_playback");
            check(channel != null && channel.getSound() == null && channel.getImportance() <= android.app.NotificationManager.IMPORTANCE_LOW,
                "The playback notification must be silent");
            AtomicBoolean movedBack = new AtomicBoolean();
            runOnMainSync(() -> movedBack.set(activity.moveTaskToBack(true)));
            check(movedBack.get(), "The activity could not move to the background");
            await(() -> activity.getWindow().getDecorView().getWindowVisibility() != android.view.View.VISIBLE,
                "The activity must be hidden before testing background audio");
            SystemClock.sleep(3_000L);
            AtomicBoolean stillPlaying = new AtomicBoolean();
            runOnMainSync(() -> stillPlaying.set(app.playing && !activity.isInPictureInPictureMode()));
            check(stillPlaying.get(), "Audio must continue in the background without PiP");
            controller.getTransportControls().pause();
            await(() -> !app.playing, "Lock-screen pause did not pause the browser video");
            await(() -> controller.getPlaybackState().getState() == android.media.session.PlaybackState.STATE_PAUSED,
                "Android player did not report paused");
            controller.getTransportControls().play();
            await(() -> app.playing, "Lock-screen play did not resume the browser video in the background");
            await(() -> controller.getPlaybackState().getState() == android.media.session.PlaybackState.STATE_PLAYING,
                "Android player did not report resumed playback");
            runOnMainSync(() -> activity.startActivity(intent));
            await(() -> app.playing, "Returning interrupted playback");
            controller.getTransportControls().stop();
            await(() -> PlaybackService.sessionToken() == null, "Stopping playback did not release the Android media session");
            check(activity.getSystemService(android.app.NotificationManager.class).getActiveNotifications().length == 0,
                "Stopping playback must remove the media notification");
            result.putString("stream", "PASS: dark launch, extensions, silent media notification, video title, background playback, Android player pause/resume, no PiP and notification cleanup.\n");
            activity.runOnUiThread(() -> new android.os.Handler(android.os.Looper.getMainLooper())
                .postDelayed(activity::finishAndRemoveTask, 2_000L));
            finish(Activity.RESULT_OK, result);
        } catch (Throwable error) {
            result.putString("stream", "FAIL: " + android.util.Log.getStackTraceString(error));
            finish(Activity.RESULT_CANCELED, result);
        }
    }
}
