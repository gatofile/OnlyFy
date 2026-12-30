package app.onlyfy;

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
        if (BluetoothDevice.ACTION_ACL_CONNECTED.equals(intent.getAction())) EventLog.i("OnlyFyCar", "A Bluetooth device connected");
    }
}
