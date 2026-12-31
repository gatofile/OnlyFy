package app.onlyfy;

import android.app.ActivityManager;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;

/** Writes into the log how Android Auto's start went, also when nothing happened at all. Changes nothing itself. Main thread only. */
final class CarWatch {
    private static final long[] CHECKS_MS = {15_000L, 60_000L};
    private final FyApp app;
    private final Handler ui = new Handler(Looper.getMainLooper());
    final CarStart start = new CarStart();

    CarWatch(FyApp app) { this.app = app; }

    void bluetooth(String device) {
        EventLog.i("OnlyFyCar", "A Bluetooth device connected" + device);
        EventLog.add("Car", "at that moment: " + state());
        // During a drive, another device says nothing about the start.
        if (!start.inCar()) check("Bluetooth");
    }

    void connection(boolean now) {
        boolean before = start.inCar();
        if (start.connection(now)) {
            ui.removeCallbacksAndMessages(null);
            if (!start.opened()) EventLog.add("Car", "Android Auto ended. " + start.result());
            start.left();
        } else if (now && !before) {
            if (!start.opened()) EventLog.add("Car", "at that moment: " + state());
            check("Android Auto");
        }
    }

    private void check(String since) {
        ui.removeCallbacksAndMessages(null);
        long began = SystemClock.elapsedRealtime(), awake = SystemClock.uptimeMillis();
        for (long wait : CHECKS_MS) ui.postDelayed(() -> {
            long passed = SystemClock.elapsedRealtime() - began;
            EventLog.add("Car", passed / 1000 + " s after " + since + ": " + start.result() +
                CarStart.late(passed - wait, passed - (SystemClock.uptimeMillis() - awake)));
            if (start.opened()) ui.removeCallbacksAndMessages(null);
        }, wait);
    }

    /** What the phone allows OnlyFy right now. */
    private String state() {
        try {
            ActivityManager.RunningAppProcessInfo process = new ActivityManager.RunningAppProcessInfo();
            ActivityManager.getMyMemoryState(process);
            PowerManager power = app.getSystemService(PowerManager.class);
            return "OnlyFy runs for " + (SystemClock.elapsedRealtime() - android.os.Process.getStartElapsedRealtime()) / 1000 +
                " s, importance " + process.importance + ", car service " + (CarMediaService.connected() ? "running" : "not running") +
                (app.closing ? ", OnlyFy is closing" : "") + ", screen " + (power.isInteractive() ? "on" : "off") +
                (power.isDeviceIdleMode() ? ", phone in deep sleep mode" : "") + ", " + ProblemReport.battery(app);
        } catch (RuntimeException unavailable) { return "unknown"; }
    }
}
