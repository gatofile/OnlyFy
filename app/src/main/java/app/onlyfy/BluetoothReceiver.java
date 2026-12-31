package app.onlyfy;

import android.bluetooth.BluetoothA2dp;
import android.bluetooth.BluetoothClass;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothProfile;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/**
 * The car's Bluetooth connects shortly before Android Auto starts. Receiving that is enough to start OnlyFy's process,
 * so that Android Auto finds it. The browser and the music stay off until Android Auto asks for them.
 */
public final class BluetoothReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context context, Intent intent) {
        String action = String.valueOf(intent.getAction());
        // The sound connects a little after the device, and also when a device that stayed connected gets its sound back.
        boolean sound = switch (action) {
            case BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED, LE_AUDIO ->
                intent.getIntExtra(BluetoothProfile.EXTRA_STATE, BluetoothProfile.STATE_DISCONNECTED) == BluetoothProfile.STATE_CONNECTED;
            default -> false;
        };
        // Which device it is stays out of the log.
        if (sound || BluetoothDevice.ACTION_ACL_CONNECTED.equals(action))
            ((FyApp)context.getApplicationContext()).carWatch.bluetooth(kind(intent) + (sound ? ", for its sound" : ""));
    }
    /** BluetoothLeAudio has this name only from Android 13. */
    private static final String LE_AUDIO = "android.bluetooth.action.LE_AUDIO_CONNECTION_STATE_CHANGED";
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
