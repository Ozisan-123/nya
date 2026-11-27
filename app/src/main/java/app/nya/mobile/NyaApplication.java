package app.nya.mobile;

import android.app.Application;

import app.nya.mobile.offline.OfflineSyncScheduler;

public final class NyaApplication extends Application {
    @Override
    public void onCreate() {
        super.onCreate();
        CrashReporter.install(this);
        OfflineSyncScheduler.refresh(this, false);
    }
}
