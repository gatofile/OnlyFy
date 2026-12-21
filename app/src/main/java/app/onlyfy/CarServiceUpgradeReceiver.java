package app.onlyfy;

import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;

public final class CarServiceUpgradeReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context context, Intent intent) {
        if (!Intent.ACTION_MY_PACKAGE_REPLACED.equals(intent.getAction())) return;
        context.getSharedPreferences("onlyfy", Context.MODE_PRIVATE).edit().remove("yeat_fy").apply();
        PackageManager manager = context.getPackageManager();
        // Earlier branding settings could explicitly disable the original OnlyFy services.
        for (Class<?> service : new Class<?>[]{CarMediaService.class, CarPlaybackTemplateService.class}) {
            ComponentName component = new ComponentName(context, service);
            if (manager.getComponentEnabledSetting(component) == PackageManager.COMPONENT_ENABLED_STATE_DISABLED) {
                manager.setComponentEnabledSetting(component, PackageManager.COMPONENT_ENABLED_STATE_DEFAULT,
                    PackageManager.DONT_KILL_APP);
            }
        }
    }
}
