package app.nya.mobile.offline;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** AlarmManager fallback for vendors that postpone periodic JobScheduler work. */
public final class OfflineSyncWakeReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        OfflineSyncScheduler.refresh(context, true);
    }
}
