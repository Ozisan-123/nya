package app.nya.mobile;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;

import app.nya.mobile.config.AppPreferences;
import app.nya.mobile.config.BotProfile;
import app.nya.mobile.connection.OneBotConnectionService;
import app.nya.mobile.offline.OfflineSyncScheduler;
import app.nya.mobile.reminder.ReminderScheduler;
import app.nya.mobile.util.ServiceCommands;

/** Nya 0.1 only has one conversation, so the launcher routes straight to it. */
public final class MainActivity extends Activity {
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        CrashReporter.showPreviousCrashIfPresent(this);
        ReminderScheduler.rescheduleAll(this);
        OfflineSyncScheduler.refresh(this, true);
        ServiceCommands.startForeground(this, new Intent(this, OneBotConnectionService.class));
        openNya();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (!isFinishing()) openNya();
    }

    private void openNya() {
        BotProfile profile = new AppPreferences(this).profiles().stream()
                .filter(BotProfile::enabled).findFirst().orElse(null);
        if (profile == null) {
            startActivity(new Intent(this, SettingsActivity.class));
        } else {
            startActivity(new Intent(this, ChatActivity.class)
                    .putExtra(OneBotConnectionService.EXTRA_BOT_ID, profile.id()));
        }
        finish();
    }

}
