package app.nya.mobile.offline;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.job.JobParameters;
import android.app.job.JobService;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.drawable.Icon;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import app.nya.mobile.ChatActivity;
import app.nya.mobile.R;
import app.nya.mobile.config.AppPreferences;
import app.nya.mobile.config.BotProfile;
import app.nya.mobile.connection.OneBotConnectionService;
import app.nya.mobile.data.MessageStore;
import app.nya.mobile.media.MediaStorage;
import app.nya.mobile.reminder.ReminderScheduler;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;

public final class OfflineSyncJobService extends JobService {
    private static final String CHANNEL = "nya_messages_v2";
    private static final MediaType JSON = MediaType.get("application/json; charset=utf-8");
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final OkHttpClient http = new OkHttpClient.Builder()
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(25, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .build();
    private volatile boolean stopped;

    @Override
    public boolean onStartJob(JobParameters params) {
        stopped = false;
        executor.execute(() -> {
            boolean retry = false;
            try {
                retry = !syncAll();
            } finally {
                if (!stopped) {
                    jobFinished(params, retry);
                }
            }
        });
        return true;
    }

    @Override
    public boolean onStopJob(JobParameters params) {
        stopped = true;
        http.dispatcher().cancelAll();
        return true;
    }

    @Override
    public void onDestroy() {
        executor.shutdownNow();
        http.dispatcher().executorService().shutdown();
        super.onDestroy();
    }

    private boolean syncAll() {
        boolean success = true;
        AppPreferences preferences = new AppPreferences(this);
        try (MessageStore store = new MessageStore(this)) {
            for (BotProfile profile : preferences.profiles()) {
                if (stopped) {
                    return false;
                }
                if (!profile.enabled() || !profile.offlineSyncEnabled()
                        || profile.offlineSyncUrl().isBlank() || profile.openApiKey().isBlank()) {
                    continue;
                }
                try {
                    syncProfile(profile, store);
                    new LifeSyncClient(this).sync(profile);
                    ReminderScheduler.rescheduleAll(this);
                } catch (Exception exception) {
                    success = false;
                }
            }
        }
        return success;
    }

    private void syncProfile(BotProfile profile, MessageStore store) throws IOException, JSONException {
        JSONObject payload = new JSONObject()
                .put("recipient_id", String.valueOf(profile.userId()))
                .put("limit", 50);
        JSONObject result = post(profile, endpoint(profile, "pull"), payload);
        JSONArray messages = result.optJSONArray("messages");
        if (messages == null || messages.length() == 0) {
            return;
        }

        List<String> acknowledgements = new ArrayList<>();
        for (int messageIndex = 0; messageIndex < messages.length(); messageIndex++) {
            JSONObject message = messages.getJSONObject(messageIndex);
            String deliveryId = message.getString("delivery_id");
            long createdAt = message.optLong("created_at", System.currentTimeMillis());
            if (createdAt < 10_000_000_000L) {
                createdAt *= 1000L;
            }
            JSONArray segments = message.optJSONArray("segments");
            boolean inserted = false;
            String notificationText = message.optString("preview", "新消息");
            if (segments == null || segments.length() == 0) {
                inserted = store.addOfflineText(profile.id(), deliveryId + ":0", notificationText, createdAt);
            } else {
                for (int segmentIndex = 0; segmentIndex < segments.length(); segmentIndex++) {
                    JSONObject segment = segments.getJSONObject(segmentIndex);
                    String type = segment.optString("type", "text");
                    String externalId = deliveryId + ":" + segmentIndex;
                    if ("image".equals(type) || "sticker".equals(type)) {
                        String reference = segment.optString("reference");
                        String mimeType = segment.optString("mime_type", "image/jpeg");
                        if (!reference.isBlank()) {
                            try {
                                String saved = MediaStorage.persistIncomingReference(this, reference, mimeType);
                                inserted |= store.addOfflineMedia(profile.id(), externalId, type, saved, mimeType, createdAt);
                            } catch (IOException exception) {
                                inserted |= store.addOfflineText(profile.id(), externalId, "[图片（离线读取失败）]", createdAt);
                            }
                        }
                    } else {
                        String text = segment.optString("text", "[消息]");
                        inserted |= store.addOfflineText(profile.id(), externalId, text, createdAt);
                    }
                }
            }
            acknowledgements.add(deliveryId);
            if (inserted) {
                showNotification(profile, notificationText, deliveryId);
            }
        }

        JSONObject ack = new JSONObject()
                .put("recipient_id", String.valueOf(profile.userId()))
                .put("delivery_ids", new JSONArray(acknowledgements));
        post(profile, endpoint(profile, "ack"), ack);
        sendBroadcast(new Intent(OneBotConnectionService.ACTION_MESSAGE_RECEIVED)
                .setPackage(getPackageName())
                .putExtra(OneBotConnectionService.EXTRA_BOT_ID, profile.id()));
    }

    private JSONObject post(BotProfile profile, String url, JSONObject payload) throws IOException, JSONException {
        Request request = new Request.Builder()
                .url(url)
                .header("X-API-Key", profile.openApiKey())
                .post(RequestBody.create(payload.toString(), JSON))
                .build();
        try (Response response = http.newCall(request).execute()) {
            String body = response.body() == null ? "" : response.body().string();
            if (!response.isSuccessful()) {
                throw new IOException("离线同步 HTTP " + response.code());
            }
            JSONObject result = new JSONObject(body);
            if ("error".equals(result.optString("status"))) {
                throw new IOException(result.optString("message", "离线同步失败"));
            }
            return result.optJSONObject("data") != null ? result.getJSONObject("data") : result;
        }
    }

    private String endpoint(BotProfile profile, String action) {
        return pluginBase(profile) + "/" + action;
    }

    private String pluginBase(BotProfile profile) {
        String base = profile.offlineSyncUrl().replaceAll("/+$", "")
                .replace("astrbot_plugin_nya_delivery", "astrbot_plugin_nya_life");
        for (String suffix : new String[]{"/pull", "/ack", "/sync", "/status", "/enqueue"}) {
            if (base.endsWith(suffix)) {
                return base.substring(0, base.length() - suffix.length());
            }
        }
        return base;
    }

    private void showNotification(BotProfile profile, String text, String deliveryId) {
        NotificationManager manager = getSystemService(NotificationManager.class);
        manager.createNotificationChannel(new NotificationChannel(
                CHANNEL, "Bot 消息", NotificationManager.IMPORTANCE_HIGH));
        Intent destination = new Intent(this, ChatActivity.class)
                .putExtra(OneBotConnectionService.EXTRA_BOT_ID, profile.id())
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent openChat = PendingIntent.getActivity(
                this, profile.id().hashCode(), destination,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification notification = new Notification.Builder(this, CHANNEL)
                .setSmallIcon(R.drawable.ic_notification_nya)
                .setLargeIcon(Icon.createWithResource(this, R.drawable.nya_mascot))
                .setColor(Color.rgb(120, 200, 244))
                .setContentTitle(profile.name())
                .setContentText(text)
                .setStyle(new Notification.BigTextStyle().bigText(text))
                .setContentIntent(openChat)
                .setAutoCancel(true)
                .build();
        manager.notify(20_000 + Math.abs(deliveryId.hashCode() % 10_000), notification);
    }
}
