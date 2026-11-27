package app.nya.mobile.util;

import android.content.Context;
import android.content.Intent;
import android.util.Log;

public final class ServiceCommands {
    private static final String TAG = "NyaServiceCommands";

    private ServiceCommands() {
    }

    public static boolean start(Context context, Intent intent) {
        try {
            context.startService(intent);
            return true;
        } catch (RuntimeException exception) {
            Log.e(TAG, "Unable to send command to connection service", exception);
            return false;
        }
    }

    public static boolean startForeground(Context context, Intent intent) {
        try {
            context.startForegroundService(intent);
            return true;
        } catch (RuntimeException exception) {
            Log.e(TAG, "Unable to start connection service", exception);
            return false;
        }
    }
}
