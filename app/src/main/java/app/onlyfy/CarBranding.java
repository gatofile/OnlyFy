package app.onlyfy;

import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Build;

import java.util.ArrayList;
import java.util.List;

public final class CarBranding {
    private static final String YEAT_FY = "yeat_fy";

    private static SharedPreferences preferences(Context context) {
        return context.getSharedPreferences("onlyfy", Context.MODE_PRIVATE);
    }

    static boolean isYeatiFy(Context context) {
        return preferences(context).getBoolean(YEAT_FY, false);
    }

    static void setYeatiFy(Context context, boolean enabled) {
        preferences(context).edit().putBoolean(YEAT_FY, enabled).apply();
        syncCarServices(context);
    }

    static ComponentName mediaBrowser(Context context) {
        ComponentName branded = new ComponentName(context, CarMediaService.YeatiFy.class);
        return context.getPackageManager().getComponentEnabledSetting(branded)
            == PackageManager.COMPONENT_ENABLED_STATE_ENABLED
            ? branded : new ComponentName(context, CarMediaService.class);
    }

    private static void syncCarServices(Context context) {
        boolean yeatiFy = isYeatiFy(context);
        PackageManager manager = context.getPackageManager();
        List<ComponentName> enable = List.of(
            new ComponentName(context, yeatiFy ? CarMediaService.YeatiFy.class : CarMediaService.class),
            new ComponentName(context, yeatiFy ? CarPlaybackTemplateService.YeatiFy.class : CarPlaybackTemplateService.class));
        List<ComponentName> disable = List.of(
            new ComponentName(context, yeatiFy ? CarMediaService.class : CarMediaService.YeatiFy.class),
            new ComponentName(context, yeatiFy ? CarPlaybackTemplateService.class : CarPlaybackTemplateService.YeatiFy.class));
        int on = PackageManager.COMPONENT_ENABLED_STATE_ENABLED;
        int off = PackageManager.COMPONENT_ENABLED_STATE_DISABLED;
        int keepProcess = PackageManager.DONT_KILL_APP;
        if (Build.VERSION.SDK_INT >= 33) {
            var changes = new ArrayList<PackageManager.ComponentEnabledSetting>(4);
            for (ComponentName component : enable)
                changes.add(new PackageManager.ComponentEnabledSetting(component, on, keepProcess));
            for (ComponentName component : disable)
                changes.add(new PackageManager.ComponentEnabledSetting(component, off, keepProcess));
            manager.setComponentEnabledSettings(changes);
        } else {
            for (ComponentName component : enable) manager.setComponentEnabledSetting(component, on, keepProcess);
            for (ComponentName component : disable) manager.setComponentEnabledSetting(component, off, keepProcess);
        }
    }

    public static final class OnUpgrade extends BroadcastReceiver {
        @Override public void onReceive(Context context, Intent intent) {
            if (Intent.ACTION_MY_PACKAGE_REPLACED.equals(intent.getAction())) syncCarServices(context);
        }
    }
}
