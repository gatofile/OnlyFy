package app.onlyfy;

import android.net.Uri;
import android.os.Build;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.util.ArrayDeque;
import java.util.concurrent.TimeUnit;

/** The text of a problem report. The user sees all of it before it goes anywhere. */
final class ProblemReport {
    private static final int MAX_ERRORS = 25, MAX_URL = 7000;

    static String details(FyApp app, String version, boolean betas, String errors) {
        return "OnlyFy " + version +
            "\nPhone: " + Build.MANUFACTURER + " " + Build.MODEL +
            "\nAndroid " + Build.VERSION.RELEASE + " (" + Build.SUPPORTED_ABIS[0] + ")" +
            "\nMobile layout: " + onOff(app.savedMobileLayout()) +
            "\nAnimations: " + onOff(app.animations()) +
            "\nBeta updates: " + onOff(betas) +
            "\nAndroid Auto connected: " + (CarMediaService.connected() ? "yes" : "no") +
            "\nHide For you: " + onOff(app.hideForYou()) +
            (app.carRequests().isEmpty() ? "" : "\nAndroid Auto asked:\n" + app.carRequests()) +
            "\nRecent errors:" + (errors.isEmpty() ? " none" : "\n" + errors);
    }

    private static String onOff(boolean on) { return on ? "on" : "off"; }

    /** Android only lets an app read its own messages. Call away from the main thread. */
    static String recentErrors() {
        ArrayDeque<String> lines = new ArrayDeque<>();
        Process process = null;
        try {
            process = new ProcessBuilder("logcat", "-d", "-v", "time", "-b", "main,crash", "-t", "2000",
                "OnlyFy:W", "OnlyFyCar:W", "AndroidRuntime:E", "*:S").redirectErrorStream(true).start();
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

    /** A new issue, already filled in. GitHub refuses very long addresses, so the oldest errors go first. */
    static String issueUrl(String description, String version, String details) {
        String problem = description.trim();
        if (problem.length() > 1500) problem = problem.substring(0, 1500) + "…";
        String first = problem.split("\n", 2)[0];
        String title = first.isEmpty() ? "Problem in OnlyFy " + version : first.length() > 80 ? first.substring(0, 80) + "…" : first;
        String shortened = details;
        while (true) {
            String url = "https://github.com/gatofile/OnlyFy/issues/new?title=" + Uri.encode(title) +
                "&body=" + Uri.encode(problem + "\n\n```\n" + shortened + "\n```");
            int errors = shortened.indexOf("Recent errors:\n");
            if (url.length() <= MAX_URL || errors < 0) return url;
            int start = errors + "Recent errors:\n".length(), next = shortened.indexOf('\n', start);
            shortened = next < 0 ? shortened.substring(0, start - 1) + " too long to include"
                : shortened.substring(0, start) + shortened.substring(next + 1);
        }
    }

    private ProblemReport() {}
}
