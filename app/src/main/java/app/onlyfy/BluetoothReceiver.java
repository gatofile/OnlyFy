package app.onlyfy;

import android.bluetooth.BluetoothClass;
import android.bluetooth.BluetoothDevice;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/**
 * The car's Bluetooth connects shortly before Android Auto starts. Receiving that is enough to start OnlyFy's process,
 * so that Android Auto finds it. The browser and the music stay off until Android Auto asks for them.
 */
public final class BluetoothReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context context, Intent intent) {
        // Which device it is stays out of the log.
        if (BluetoothDevice.ACTION_ACL_CONNECTED.equals(intent.getAction()))
            ((FyApp)context.getApplicationContext()).carWatch.bluetooth(kind(intent));
    }
    /** Only the kind, to tell a car from headphones. */
    @SuppressWarnings("deprecation")
    private static String kind(Intent intent) {
        try {
            BluetoothDevice device = intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE);
            BluetoothClass kind = device == null ? null : device.getBluetoothClass();
            if (kind == null) return "";
            return switch (kind.getDeviceClass()) {
                case BluetoothClass.Device.AUDIO_VIDEO_CAR_AUDIO -> ", a car";
                case BluetoothClass.Device.AUDIO_VIDEO_HANDSFREE -> ", hands-free as many cars";
                default -> ", kind " + kind.getDeviceClass();
            };
        } catch (RuntimeException notAllowed) { return ""; }
    }
}
