package app.nya.mobile.offline;

import android.app.job.JobInfo;
import android.app.job.JobScheduler;
import android.content.ComponentName;
import android.content.Context;

import app.nya.mobile.config.AppPreferences;

public final class OfflineSyncScheduler {
    private static final int PERIODIC_JOB_ID = 62150;
    private static final int IMMEDIATE_JOB_ID = 62151;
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
            return;
        }

        ComponentName service = new ComponentName(app, OfflineSyncJobService.class);
        JobInfo periodic = new JobInfo.Builder(PERIODIC_JOB_ID, service)
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .setPeriodic(FIFTEEN_MINUTES)
                .setPersisted(true)
                .build();
        scheduler.schedule(periodic);

        if (runNow) {
            JobInfo immediate = new JobInfo.Builder(IMMEDIATE_JOB_ID, service)
                    .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                    .setMinimumLatency(1_000L)
                    .setOverrideDeadline(10_000L)
                    .build();
            scheduler.schedule(immediate);
        }
    }
}
