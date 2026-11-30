package app.nya.mobile.config;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

public final class AppPreferences {
    private static final String FILE = "nya_settings";
    private static final String DEFAULT_URL = "ws://127.0.0.1:6199/ws";
    public static final String DEFAULT_OFFLINE_SYNC_URL = "http://127.0.0.1/api/v1/plugins/extensions/astrbot_plugin_nya_life";

    private final SharedPreferences preferences;

    public AppPreferences(Context context) {
        preferences = context.getSharedPreferences(FILE, Context.MODE_PRIVATE);
    }

    public synchronized List<BotProfile> profiles() {
        String stored = preferences.getString("bot_profiles", null);
        if (stored == null) {
            BotProfile migrated = new BotProfile(
                    "default",
                    preferences.getString("bot_name", "Nya"),
                    preferences.getString("server_url", DEFAULT_URL),
                    preferences.getString("token", ""),
                    preferences.getLong("self_id", 10000L),
                    preferences.getLong("user_id", 10001L),
                    true,
                    false,
                    DEFAULT_OFFLINE_SYNC_URL,
                    "",
                    null,
                    null
            );
            List<BotProfile> initial = List.of(migrated);
            persist(initial);
            return new ArrayList<>(initial);
        }
        List<BotProfile> result = new ArrayList<>();
        try {
            JSONArray array = new JSONArray(stored);
            for (int index = 0; index < array.length(); index++) {
                JSONObject item = array.getJSONObject(index);
                result.add(new BotProfile(
                        item.getString("id"),
                        item.getString("name"),
                        item.getString("serverUrl"),
                        item.optString("token"),
                        item.getLong("selfId"),
                        item.getLong("userId"),
                        item.optBoolean("enabled", true),
                        item.optBoolean("offlineSyncEnabled", false),
                        normalizePluginUrl(item.optString("offlineSyncUrl", DEFAULT_OFFLINE_SYNC_URL)),
                        item.optString("openApiKey", ""),
                        nullIfBlank(item.optString("avatarPath")),
                        nullIfBlank(item.optString("backgroundPath"))
                ));
            }
        } catch (JSONException ignored) {
        }
        if (result.isEmpty()) {
            BotProfile fallback = new BotProfile(
                    "default", "Nya", DEFAULT_URL, "", 10000L, 10001L,
                    true, false, DEFAULT_OFFLINE_SYNC_URL, "", null, null
            );
            result.add(fallback);
            persist(result);
        }
        return result;
    }

    public synchronized BotProfile profile(String id) {
        for (BotProfile profile : profiles()) {
            if (profile.id().equals(id)) {
                return profile;
            }
        }
        return null;
    }

    public synchronized String newProfileId() {
        return UUID.randomUUID().toString();
    }

    public synchronized void saveProfile(BotProfile updated) {
        List<BotProfile> profiles = profiles();
        boolean replaced = false;
        for (int index = 0; index < profiles.size(); index++) {
            if (profiles.get(index).id().equals(updated.id())) {
                profiles.set(index, updated);
                replaced = true;
                break;
            }
        }
        if (!replaced) {
            profiles.add(updated);
        }
        persist(profiles);
    }

    public synchronized boolean deleteProfile(String id) {
        List<BotProfile> profiles = profiles();
        if (profiles.size() <= 1) {
            return false;
        }
        boolean removed = profiles.removeIf(profile -> profile.id().equals(id));
        if (removed) {
            persist(profiles);
        }
        return removed;
    }

    private void persist(List<BotProfile> profiles) {
        JSONArray array = new JSONArray();
        for (BotProfile profile : profiles) {
            try {
                array.put(new JSONObject()
                        .put("id", profile.id())
                        .put("name", profile.name())
                        .put("serverUrl", profile.serverUrl())
                        .put("token", profile.token())
                        .put("selfId", profile.selfId())
                        .put("userId", profile.userId())
                        .put("enabled", profile.enabled())
                        .put("offlineSyncEnabled", profile.offlineSyncEnabled())
                        .put("offlineSyncUrl", profile.offlineSyncUrl())
                        .put("openApiKey", profile.openApiKey())
                        .put("avatarPath", profile.avatarPath() == null ? "" : profile.avatarPath())
                        .put("backgroundPath", profile.backgroundPath() == null ? "" : profile.backgroundPath()));
            } catch (JSONException ignored) {
            }
        }
        preferences.edit().putString("bot_profiles", array.toString()).apply();
    }

    private static String nullIfBlank(String value) {
        return value == null || value.isBlank() ? null : value;
    }

    private static String normalizePluginUrl(String value) {
        return value == null ? DEFAULT_OFFLINE_SYNC_URL
                : value.replace("astrbot_plugin_nya_delivery", "astrbot_plugin_nya_life");
    }
}
