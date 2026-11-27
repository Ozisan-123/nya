package app.nya.mobile.reminder;

import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;

import java.time.LocalDate;
import java.time.ZoneId;

import app.nya.mobile.R;
import app.nya.mobile.assistant.AssistantStore;
import app.nya.mobile.assistant.LifeRecord;
import app.nya.mobile.chatgpt.CategoryRecordsActivity;

public final class ReminderReceiver extends BroadcastReceiver {
    private static final String CHANNEL = "nya_life_reminders";

    @Override
    public void onReceive(Context context, Intent intent) {
        String kind = intent.getStringExtra(ReminderScheduler.EXTRA_KIND);
        if (ReminderScheduler.KIND_CHECKIN.equals(kind)) {
            ZoneId zone = ZoneId.systemDefault();
            long start = LocalDate.now().atStartOfDay(zone).toInstant().toEpochMilli();
            long end = LocalDate.now().plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli();
            try (AssistantStore store = new AssistantStore(context)) {
                if (store.countBetween("checkin", start, end) == 0) {
                    show(context, 900_001, "今天还没有打卡哦",
                            "睡前给今天留下一枚小小的完成印记吧。", "checkin", -1);
                }
            }
            ReminderScheduler.scheduleDailyCheckin(context);
            return;
        }
        long id = intent.getLongExtra(ReminderScheduler.EXTRA_RECORD_ID, -1);
        if (id < 0) return;
        try (AssistantStore store = new AssistantStore(context)) {
            LifeRecord record = store.record(id);
            if (record == null || record.completed()) return;
            String prefix = "schedule".equals(record.category()) ? "日程快开始啦" : "任务提醒";
            show(context, (int) (id & 0x7fffffff), prefix + " · " + record.title(),
                    record.content().isBlank() ? "点开 Nya 查看详情" : record.content(),
                    record.category(), id);
        }
    }

    private void show(Context context, int notificationId, String title, String body,
                      String category, long recordId) {
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        NotificationChannel channel = new NotificationChannel(CHANNEL, "生活提醒",
                NotificationManager.IMPORTANCE_HIGH);
        channel.setDescription("日程、任务与每日打卡提醒");
        channel.enableLights(true);
        channel.setLightColor(Color.rgb(103, 184, 224));
        manager.createNotificationChannel(channel);
        Intent open = new Intent(context, CategoryRecordsActivity.class)
                .putExtra(CategoryRecordsActivity.EXTRA_CATEGORY, category)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent content = PendingIntent.getActivity(context, notificationId, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        android.app.Notification.Builder builder = new android.app.Notification.Builder(context, CHANNEL);
        builder.setSmallIcon(R.drawable.ic_notification_nya)
                .setContentTitle(title)
                .setContentText(body)
                .setStyle(new android.app.Notification.BigTextStyle().bigText(body))
                .setContentIntent(content)
                .setAutoCancel(true)
                .setColor(Color.rgb(103, 184, 224));
        manager.notify(notificationId, builder.build());
    }
}
