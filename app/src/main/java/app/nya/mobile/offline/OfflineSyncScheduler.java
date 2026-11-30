package app.nya.mobile.offline;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.app.job.JobInfo;
import android.app.job.JobScheduler;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;

import app.nya.mobile.config.AppPreferences;

public final class OfflineSyncScheduler {
    private static final int PERIODIC_JOB_ID = 62150;
    private static final int IMMEDIATE_JOB_ID = 62151;
    private static final int WAKE_REQUEST_ID = 62152;
    private static final long FIFTEEN_MINUTES = 15L * 60L * 1000L;

    private OfflineSyncScheduler() {
    }

    public static void refresh(Context context, boolean runNow) {
        Context app = context.getApplicationContext();
        JobScheduler scheduler = app.getSystemService(JobScheduler.class);
        boolean enabled = new AppPreferences(app).profiles().stream()
                .anyMatch(profile -> profile.offlineSyncEnabled()
                        && profile.enabled()
                        && !profile.openApiKey().isBlank());
        if (!enabled) {
            scheduler.cancel(PERIODIC_JOB_ID);
            scheduler.cancel(IMMEDIATE_JOB_ID);
            cancelWakeAlarm(app);
            return;
        }

        ComponentName service = new ComponentName(app, OfflineSyncJobService.class);
        JobInfo periodic = new JobInfo.Builder(PERIODIC_JOB_ID, service)
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .setPeriodic(FIFTEEN_MINUTES)
                .setPersisted(true)
                .build();
        scheduler.schedule(periodic);
        scheduleWakeAlarm(app);

        if (runNow) {
            JobInfo immediate = new JobInfo.Builder(IMMEDIATE_JOB_ID, service)
                    .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                    .setMinimumLatency(1_000L)
                    .setOverrideDeadline(10_000L)
                    .build();
            scheduler.schedule(immediate);
        }
    }

    private static void scheduleWakeAlarm(Context context) {
        AlarmManager alarm = context.getSystemService(AlarmManager.class);
        alarm.setAndAllowWhileIdle(
                AlarmManager.RTC_WAKEUP,
                System.currentTimeMillis() + FIFTEEN_MINUTES,
                wakeIntent(context)
        );
    }

    private static void cancelWakeAlarm(Context context) {
        context.getSystemService(AlarmManager.class).cancel(wakeIntent(context));
    }

    private static PendingIntent wakeIntent(Context context) {
        Intent intent = new Intent(context, OfflineSyncWakeReceiver.class)
                .setAction("app.nya.mobile.OFFLINE_SYNC_WAKE");
        return PendingIntent.getBroadcast(context, WAKE_REQUEST_ID, intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }
}
