package app.onlyfy;

import android.content.Context;
import android.content.Intent;
import android.os.Build;

/**
 * Xiaomi's own switch for apps that start in the background. With it off, the phone can stop Android Auto and the car's
 * Bluetooth from starting OnlyFy. Only the person can switch it on, and Android has no official way to read it.
 */
final class Autostart {
    /** Xiaomi's number for it among Android's permissions. */
    private static final int XIAOMI_AUTOSTART = 10008;

    static boolean exists() { return "xiaomi".equalsIgnoreCase(Build.MANUFACTURER); }

    /** Certainly off. When the phone does not tell, nobody should be sent to its settings. */
    static boolean off(Context context) {
        Integer mode = exists() ? mode(context) : null;
        return mode != null && mode != android.app.AppOpsManager.MODE_ALLOWED;
    }

    /** For the problem report. */
    static String state(Context context) {
        Integer mode = mode(context);
        return mode == null ? "unknown" : mode == android.app.AppOpsManager.MODE_ALLOWED ? "on" : "off (" + mode + ")";
    }

    private static Integer mode(Context context) {
        try {
            return (Integer)android.app.AppOpsManager.class.getMethod("checkOpNoThrow", int.class, int.class, String.class)
                .invoke(context.getSystemService(android.app.AppOpsManager.class), XIAOMI_AUTOSTART, android.os.Process.myUid(), context.getPackageName());
        } catch (ReflectiveOperationException | RuntimeException unavailable) { return null; }
    }

    /** Xiaomi's list of apps with this switch, by name and by what it answers to. */
    static Intent[] pages() {
        return new Intent[]{
            new Intent().setClassName("com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity"),
            new Intent("miui.intent.action.OP_AUTO_START").addCategory(Intent.CATEGORY_DEFAULT)
        };
    }

    private Autostart() {}
}
