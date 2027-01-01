package app.onlyfy;

import android.net.Uri;
import android.os.Build;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.util.ArrayDeque;
import java.util.concurrent.TimeUnit;

/** The text of a problem report. The user sees all of it before it goes anywhere. */
final class ProblemReport {
    private static final int MAX_ERRORS = 25, MAX_LOG = 500, MAX_URL = 7000;
    private static final String LOG = "\n\nLog, newest last:\n";

    /** What the menu shows, and what is shared. */
    static String details(FyApp app, String version, boolean betas, String errors) {
        return about(app, version, betas, errors) + LOG + EventLog.recent(MAX_LOG);
    }

    /** A file has no limit, so it gets the whole log. */
    static String wholeText(String description, String about) {
        return text(description, about) + LOG + EventLog.recent(Integer.MAX_VALUE) + "\n";
    }

    static String fileName(String version) {
        return "OnlyFy-report-" + version + "-" + new java.text.SimpleDateFormat("yyyyMMdd-HHmmss", java.util.Locale.ROOT).format(new java.util.Date()) + ".txt";
    }

    /** Puts the text in the phone's Downloads folder, which needs no permission from Android 10 on. */
    @android.annotation.TargetApi(29)
    static void saveToDownloads(android.content.Context context, String name, String text) throws java.io.IOException {
        android.content.ContentResolver files = context.getContentResolver();
        android.content.ContentValues values = new android.content.ContentValues();
        values.put(android.provider.MediaStore.MediaColumns.DISPLAY_NAME, name);
        values.put(android.provider.MediaStore.MediaColumns.MIME_TYPE, "text/plain");
        values.put(android.provider.MediaStore.MediaColumns.RELATIVE_PATH, android.os.Environment.DIRECTORY_DOWNLOADS);
        values.put(android.provider.MediaStore.MediaColumns.IS_PENDING, 1);
        Uri file = files.insert(android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI, values);
        if (file == null) throw new java.io.IOException("No place in Downloads");
        try {
            write(context, file, text);
            values.clear();
            values.put(android.provider.MediaStore.MediaColumns.IS_PENDING, 0);
            files.update(file, values, null, null);
        } catch (java.io.IOException | RuntimeException failed) {
            files.delete(file, null, null);
            throw failed;
        }
    }

    static void write(android.content.Context context, Uri file, String text) throws java.io.IOException {
        try (java.io.OutputStream out = context.getContentResolver().openOutputStream(file)) {
            if (out == null) throw new java.io.IOException("The file cannot be written");
            out.write(text.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        }
    }

    static String about(FyApp app, String version, boolean betas, String errors) {
        return "OnlyFy " + version +
            "\nPhone: " + Build.MANUFACTURER + " " + Build.MODEL +
            "\nAndroid " + Build.VERSION.RELEASE + " (" + Build.SUPPORTED_ABIS[0] + ")" +
            "\nBrowser engine: " + org.mozilla.geckoview.BuildConfig.MOZ_APP_VERSION +
            "\nAndroid Auto: " + installed(app, "com.google.android.projection.gearhead") + updated(app, "com.google.android.projection.gearhead") + ", connected: " + (CarMediaService.connected() ? "yes" : "no") +
            "\nGoogle app: " + installed(app, FyApp.GOOGLE_APP) +
            "\nNetwork: " + app.network() +
            "\nMemory: " + memory(app) +
            "\nBattery: " + battery(app) +
            "\nLanguage: " + Texts.code() +
            "\nMobile layout: " + onOff(app.savedMobileLayout()) + ", animations: " + onOff(app.animations()) +
            "\nAd blocker: " + onOff(app.adBlocker()) + ", equalizer: " + onOff(app.equalizer.on()) + (app.equalizer.active() ? " and working" : "") +
            "\nAfter car: " + (app.closeAfterCar() ? "close" : app.sleepAfterCar() ? "sleep" : "stay open") + ", Bluetooth wake: " + onOff(app.wantsBluetoothWake()) + ", Nearby devices: " + (app.nearbyAllowed() ? "allowed" : "not allowed") + ", car list size: " + (app.carListSize() == CatalogPagination.WHOLE_LIST ? "whole list" : app.carListSize()) +
            "\nBeta updates: " + onOff(betas) +
            "\nNow: " + (app.playing ? "music playing" : app.media != null ? "music paused" : "no music") + ", page " + (app.phonePageReady ? "ready" : "not ready") + (app.pageFailed ? ", Spotify error page" : "") +
            (errors.isEmpty() ? "" : "\n\nCrashes Android still remembers, also old ones:\n" + errors);
    }

    private static String installed(FyApp app, String name) {
        try { return app.getPackageManager().getPackageInfo(name, 0).versionName; }
        catch (android.content.pm.PackageManager.NameNotFoundException missing) { return "not installed"; }
    }
    /** A problem that begins with an update of Android Auto shows here. */
    private static String updated(FyApp app, String name) {
        try {
            return " (updated " + new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.ROOT)
                .format(new java.util.Date(app.getPackageManager().getPackageInfo(name, 0).lastUpdateTime)) + ")";
        } catch (android.content.pm.PackageManager.NameNotFoundException missing) { return ""; }
    }
    private static String memory(FyApp app) {
        android.app.ActivityManager.MemoryInfo info = new android.app.ActivityManager.MemoryInfo();
        app.getSystemService(android.app.ActivityManager.class).getMemoryInfo(info);
        return (info.availMem >> 20) + " MB free of " + (info.totalMem >> 20) + " MB" + (info.lowMemory ? ", low" : "");
    }
    static String battery(FyApp app) {
        android.os.PowerManager power = app.getSystemService(android.os.PowerManager.class);
        return (power.isIgnoringBatteryOptimizations(app.getPackageName()) ? "no limits for OnlyFy" : "Android may limit OnlyFy") +
            (power.isPowerSaveMode() ? ", battery saver on" : "") + background(app);
    }
    /** How freely the phone lets OnlyFy run while it is not on screen. */
    private static String background(FyApp app) {
        if (Build.VERSION.SDK_INT < 28) return "";
        int group = app.getSystemService(android.app.usage.UsageStatsManager.class).getAppStandbyBucket();
        return (app.getSystemService(android.app.ActivityManager.class).isBackgroundRestricted() ? ", not allowed in the background" : "") +
            ", standby group " + group + autostart(app);
    }
    private static String autostart(FyApp app) { return Autostart.exists() ? ", Xiaomi autostart: " + Autostart.state(app) : ""; }

    private static String onOff(boolean on) { return on ? "on" : "off"; }

    /** Crashes from before OnlyFy kept a log, and those of the browser engine. Android only lets an app read its own. Call away from the main thread. */
    static String recentErrors() {
        ArrayDeque<String> lines = new ArrayDeque<>();
        Process process = null;
        try {
            process = new ProcessBuilder("logcat", "-d", "-v", "time", "-b", "main,crash", "-t", "2000",
                "AndroidRuntime:E", "libc:F", "DEBUG:F", "*:S").redirectErrorStream(true).start();
            Process running = process;
            Thread guard = new Thread(() -> {
                try { if (!running.waitFor(3, TimeUnit.SECONDS)) running.destroy(); }
                catch (InterruptedException ignored) {}
            });
            guard.start();
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(process.getInputStream()))) {
                for (String line; (line = reader.readLine()) != null;) {
                    if (line.startsWith("---------") || line.isBlank()) continue;
                    lines.add(clean(line));
                    if (lines.size() > MAX_ERRORS) lines.remove();
                }
            }
        } catch (java.io.IOException | RuntimeException unavailable) {
            // The rest of the report is still useful.
        } finally { if (process != null) process.destroy(); }
        return String.join("\n", lines);
    }

    /** No addresses, song links or e-mail addresses, and no endless lines. */
    static String clean(String line) {
        String text = line.replaceAll("(?i)\\b[a-z][a-z0-9+.-]*://\\S+", "[link]")
            .replaceAll("(?i)\\bspotify:\\S+", "[link]")
            .replaceAll("[\\w.+-]+@[\\w-]+\\.[\\w.-]+", "[e-mail]");
        return text.length() > 220 ? text.substring(0, 220) + "…" : text;
    }

    static String text(String description, String details) {
        String problem = description.trim();
        return (problem.isEmpty() ? "" : problem + "\n\n") + details;
    }

    /** A new issue, already filled in. GitHub refuses very long addresses, so the oldest part of the log goes first. */
    static String issueUrl(String description, String version, String details) {
        String problem = description.trim();
        if (problem.length() > 1500) problem = problem.substring(0, 1500) + "…";
        String first = problem.split("\n", 2)[0];
        String title = first.isEmpty() ? "Problem in OnlyFy " + version : first.length() > 80 ? first.substring(0, 80) + "…" : first;
        int log = details.indexOf(LOG);
        String head = log < 0 ? details : details.substring(0, log), tail = log < 0 ? "" : details.substring(log + LOG.length());
        // Every letter takes at least one in the address.
        if (tail.length() > MAX_URL) tail = tail.substring(tail.length() - MAX_URL);
        if (head.length() > MAX_URL / 3) head = head.substring(0, MAX_URL / 3) + "…";
        while (true) {
            String url = "https://github.com/gatofile/OnlyFy/issues/new?title=" + Uri.encode(title) +
                "&body=" + Uri.encode(problem + "\n\n```\n" + head + (tail.isEmpty() ? "" : LOG + tail) + "\n```");
            if (url.length() <= MAX_URL || tail.isEmpty()) return url;
            int next = tail.indexOf('\n');
            tail = next < 0 ? "" : tail.substring(next + 1);
        }
    }

    private ProblemReport() {}
}
