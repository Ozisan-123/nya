package app.nya.mobile.offline;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.IOException;
import java.util.concurrent.TimeUnit;

import app.nya.mobile.assistant.AssistantStore;
import app.nya.mobile.assistant.LifeRecord;
import app.nya.mobile.config.BotProfile;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;

/** Small two-way sync client. The AstrBot plugin remains the canonical shared copy. */
public final class LifeSyncClient {
    private static final MediaType JSON = MediaType.get("application/json; charset=utf-8");
    private final Context context;
    private final OkHttpClient http = new OkHttpClient.Builder()
            .connectTimeout(12, TimeUnit.SECONDS).readTimeout(25, TimeUnit.SECONDS).build();

    public LifeSyncClient(Context context) {
        this.context = context.getApplicationContext();
    }

    public void sync(BotProfile profile) throws Exception {
        try (AssistantStore store = new AssistantStore(context)) {
            long cursor = context.getSharedPreferences("nya_life_sync", Context.MODE_PRIVATE)
                    .getLong("cursor_" + profile.id(), 0L);
            JSONArray outgoing = new JSONArray();
            for (LifeRecord record : store.syncRecords(1000)) outgoing.put(toJson(record));
            JSONObject payload = new JSONObject()
                    .put("owner_id", String.valueOf(profile.userId()))
                    .put("cursor", cursor)
                    .put("records", outgoing);
            Request request = new Request.Builder().url(endpoint(profile))
                    .header("X-API-Key", profile.openApiKey())
                    .post(RequestBody.create(payload.toString(), JSON)).build();
            try (Response response = http.newCall(request).execute()) {
                String body = response.body() == null ? "" : response.body().string();
                if (!response.isSuccessful()) throw new IOException("生活数据同步 HTTP " + response.code());
                JSONObject root = new JSONObject(body);
                JSONObject data = root.optJSONObject("data") == null ? root : root.getJSONObject("data");
                JSONArray incoming = data.optJSONArray("records");
                if (incoming != null) {
                    for (int i = 0; i < incoming.length(); i++) {
                        LifeRecord record = fromJson(incoming.getJSONObject(i));
                        store.applyRemoteRecord(record);
                    }
                }
                context.getSharedPreferences("nya_life_sync", Context.MODE_PRIVATE).edit()
                        .putLong("cursor_" + profile.id(), data.optLong("cursor", cursor)).apply();
            }
        }
    }

    private String endpoint(BotProfile profile) {
        String base = profile.offlineSyncUrl().replaceAll("/+$", "")
                .replace("astrbot_plugin_nya_delivery", "astrbot_plugin_nya_life");
        for (String suffix : new String[]{"/pull", "/ack", "/sync", "/status", "/enqueue"}) {
            if (base.endsWith(suffix)) {
                base = base.substring(0, base.length() - suffix.length());
                break;
            }
        }
        return base + "/sync";
    }

    private JSONObject toJson(LifeRecord value) throws Exception {
        JSONObject json = new JSONObject().put("sync_key", value.syncKey())
                .put("category", value.category()).put("title", value.title())
                .put("content", value.content()).put("completed", value.completed())
                .put("created_at", value.createdAt()).put("updated_at", value.updatedAt())
                .put("deleted", value.deleted());
        json.put("event_at", value.eventAt() == null ? JSONObject.NULL : value.eventAt());
        json.put("reminder_at", value.reminderAt() == null ? JSONObject.NULL : value.reminderAt());
        json.put("amount", value.amount() == null ? JSONObject.NULL : value.amount());
        return json;
    }

    private LifeRecord fromJson(JSONObject json) {
        return new LifeRecord(-1, json.optString("category", "idea"),
                json.optString("title"), json.optString("content"),
                json.isNull("event_at") ? null : json.optLong("event_at"),
                json.isNull("reminder_at") ? null : json.optLong("reminder_at"),
                json.isNull("amount") ? null : json.optDouble("amount"),
                json.optBoolean("completed"), json.optLong("created_at"),
                json.optString("sync_key"), json.optLong("updated_at"),
                json.optBoolean("deleted"));
    }
}
