package app.nya.mobile.reminder;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;

import app.nya.mobile.assistant.AssistantStore;
import app.nya.mobile.assistant.LifeRecord;

public final class ReminderScheduler {
    public static final String EXTRA_RECORD_ID = "record_id";
    public static final String EXTRA_KIND = "kind";
    public static final String KIND_RECORD = "record";
    public static final String KIND_CHECKIN = "checkin";
    private static final int CHECKIN_REQUEST = 900_001;

    private ReminderScheduler() {}

    public static void scheduleRecord(Context context, LifeRecord record) {
        cancelRecord(context, record.id());
        if (record.deleted() || record.completed() || record.reminderAt() == null
                || record.reminderAt() <= System.currentTimeMillis()) return;
        alarm(context).setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, record.reminderAt(),
                recordIntent(context, record.id()));
    }

    public static void cancelRecord(Context context, long recordId) {
        alarm(context).cancel(recordIntent(context, recordId));
    }

    public static void scheduleDailyCheckin(Context context) {
        int hour = context.getSharedPreferences("nya_reminders", Context.MODE_PRIVATE)
                .getInt("checkin_hour", 22);
        int minute = context.getSharedPreferences("nya_reminders", Context.MODE_PRIVATE)
                .getInt("checkin_minute", 30);
        LocalDateTime now = LocalDateTime.now();
        LocalDateTime next = now.withHour(hour).withMinute(minute).withSecond(0).withNano(0);
        if (!next.isAfter(now)) next = next.plusDays(1);
        Intent intent = new Intent(context, ReminderReceiver.class)
                .putExtra(EXTRA_KIND, KIND_CHECKIN);
        PendingIntent pending = PendingIntent.getBroadcast(context, CHECKIN_REQUEST, intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        alarm(context).setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,
                next.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli(), pending);
    }

    public static void rescheduleAll(Context context) {
        try (AssistantStore store = new AssistantStore(context)) {
            List<LifeRecord> records = store.records("all", "", 100);
            for (LifeRecord record : records) scheduleRecord(context, record);
        }
        scheduleDailyCheckin(context);
    }

    private static PendingIntent recordIntent(Context context, long recordId) {
        Intent intent = new Intent(context, ReminderReceiver.class)
                .putExtra(EXTRA_KIND, KIND_RECORD)
                .putExtra(EXTRA_RECORD_ID, recordId);
        return PendingIntent.getBroadcast(context, (int) (recordId & 0x7fffffff), intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    private static AlarmManager alarm(Context context) {
        return (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
    }
}
