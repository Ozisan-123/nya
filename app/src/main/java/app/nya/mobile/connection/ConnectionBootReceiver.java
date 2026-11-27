package app.nya.mobile.connection;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

import app.nya.mobile.config.AppPreferences;
import app.nya.mobile.offline.OfflineSyncScheduler;
import app.nya.mobile.reminder.ReminderScheduler;
import app.nya.mobile.util.ServiceCommands;

public final class ConnectionBootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        String action = intent.getAction();
        if (!Intent.ACTION_BOOT_COMPLETED.equals(action) && !Intent.ACTION_MY_PACKAGE_REPLACED.equals(action)) {
            return;
        }
        boolean hasEnabledBot = new AppPreferences(context).profiles().stream().anyMatch(profile -> profile.enabled());
        if (hasEnabledBot) {
            ServiceCommands.startForeground(context, new Intent(context, OneBotConnectionService.class));
        }
        OfflineSyncScheduler.refresh(context, true);
        ReminderScheduler.rescheduleAll(context);
    }
}
