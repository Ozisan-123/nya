package app.nya.mobile.connection;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.graphics.Color;
import android.graphics.drawable.Icon;
import android.net.ConnectivityManager;
import android.net.Network;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;

import app.nya.mobile.ChatActivity;
import app.nya.mobile.MainActivity;
import app.nya.mobile.R;
import app.nya.mobile.config.AppPreferences;
import app.nya.mobile.config.BotProfile;
import app.nya.mobile.data.MessageStore;
import app.nya.mobile.media.MediaStorage;
import app.nya.mobile.protocol.OneBotProtocol;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import okhttp3.OkHttpClient;
import okhttp3.MediaType;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;
import okhttp3.WebSocket;
import okhttp3.WebSocketListener;

public final class OneBotConnectionService extends Service {
    public static final String ACTION_RELOAD_PROFILES = "app.nya.mobile.RELOAD_PROFILES";
    public static final String ACTION_SEND_TEXT = "app.nya.mobile.SEND_TEXT";
    public static final String ACTION_SEND_MEDIA = "app.nya.mobile.SEND_MEDIA";
    public static final String ACTION_APP_VISIBILITY = "app.nya.mobile.APP_VISIBILITY";
    public static final String ACTION_QUERY_STATES = "app.nya.mobile.QUERY_STATES";
    public static final String ACTION_STATE_CHANGED = "app.nya.mobile.STATE_CHANGED";
    public static final String ACTION_MESSAGE_RECEIVED = "app.nya.mobile.MESSAGE_RECEIVED";
    public static final String EXTRA_BOT_ID = "bot_id";
    public static final String EXTRA_MESSAGE = "message";
    public static final String EXTRA_MEDIA_PATH = "media_path";
    public static final String EXTRA_MIME_TYPE = "mime_type";
    public static final String EXTRA_KIND = "kind";
    public static final String EXTRA_VISIBLE = "visible";
    public static final String EXTRA_STATE = "state";

    private static final String LEGACY_SERVICE_CHANNEL = "nya_connection";
    private static final String SERVICE_CHANNEL = "nya_connection_v2";
    private static final String MESSAGE_CHANNEL = "nya_messages_v2";
    private static final int LEGACY_SERVICE_NOTIFICATION = 7;
    private static final int SERVICE_NOTIFICATION = 17;
    private static final long HEARTBEAT_INTERVAL = 30_000L;
    private static final MediaType JSON = MediaType.get("application/json; charset=utf-8");

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final AtomicInteger messageIds = new AtomicInteger((int) (System.currentTimeMillis() & 0x3fffffff));
    private final Map<String, BotConnection> connections = new ConcurrentHashMap<>();
    private final ExecutorService mediaExecutor = Executors.newFixedThreadPool(2);
    private final OkHttpClient client = new OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(0, TimeUnit.MILLISECONDS)
            .pingInterval(25, TimeUnit.SECONDS)
            .build();
    private final OkHttpClient presenceClient = new OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.SECONDS)
            .writeTimeout(10, TimeUnit.SECONDS)
            .build();

    private AppPreferences preferences;
    private MessageStore messageStore;
    private volatile String visibleBotId;
    private ConnectivityManager connectivityManager;
    private ConnectivityManager.NetworkCallback networkCallback;

    @Override
    public void onCreate() {
        super.onCreate();
        preferences = new AppPreferences(this);
        messageStore = new MessageStore(this);
        NotificationManager notificationManager = getSystemService(NotificationManager.class);
        notificationManager.cancel(LEGACY_SERVICE_NOTIFICATION);
        notificationManager.deleteNotificationChannel(LEGACY_SERVICE_CHANNEL);
        createNotificationChannels();
        Notification notification = serviceNotification("正在连接 Bot");
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(SERVICE_NOTIFICATION, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_REMOTE_MESSAGING);
        } else if (Build.VERSION.SDK_INT >= 29) {
            startForeground(SERVICE_NOTIFICATION, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MANIFEST);
        } else {
            startForeground(SERVICE_NOTIFICATION, notification);
        }
        registerNetworkRecovery();
        reloadConnections();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent == null) {
            return START_STICKY;
        }
        String action = intent.getAction();
        String botId = intent.getStringExtra(EXTRA_BOT_ID);
        if (ACTION_RELOAD_PROFILES.equals(action)) {
            reloadConnections();
        } else if (ACTION_SEND_TEXT.equals(action)) {
            send(botId, new PendingPayload("text", intent.getStringExtra(EXTRA_MESSAGE), null));
        } else if (ACTION_SEND_MEDIA.equals(action)) {
            send(botId, new PendingPayload(
                    intent.getStringExtra(EXTRA_KIND),
                    intent.getStringExtra(EXTRA_MEDIA_PATH),
                    intent.getStringExtra(EXTRA_MIME_TYPE)
            ));
        } else if (ACTION_APP_VISIBILITY.equals(action)) {
            visibleBotId = intent.getBooleanExtra(EXTRA_VISIBLE, false) ? botId : null;
        } else if (ACTION_QUERY_STATES.equals(action)) {
            connections.values().forEach(connection -> publishState(connection.profile.id(), connection.state));
        }
        return START_STICKY;
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    private synchronized void reloadConnections() {
        connections.values().forEach(BotConnection::stop);
        connections.clear();
        for (BotProfile profile : preferences.profiles()) {
            if (profile.enabled()) {
                BotConnection connection = new BotConnection(profile);
                connections.put(profile.id(), connection);
                connection.connect();
            } else {
                publishState(profile.id(), "已停用");
            }
        }
        updateServiceNotification();
    }

    private void send(String botId, PendingPayload payload) {
        if (botId == null || payload.value() == null || payload.value().isBlank()) {
            return;
        }
        BotConnection connection = connections.get(botId);
        if (connection == null) {
            publishState(botId, "Bot 未启用");
            return;
        }
        connection.send(payload);
    }

    private final class BotConnection {
        private final BotProfile profile;
        private final ConcurrentLinkedQueue<PendingPayload> pending = new ConcurrentLinkedQueue<>();
        private volatile WebSocket socket;
        private volatile boolean stopped;
        private volatile boolean connected;
        private volatile boolean connecting;
        private volatile int generation;
        private volatile String state = "正在连接";

        private BotConnection(BotProfile profile) {
            this.profile = profile;
        }

        private void connect() {
            if (stopped || connecting) {
                return;
            }
            int currentGeneration = ++generation;
            connected = false;
            connecting = true;
            setState("正在连接");
            Request.Builder request;
            try {
                request = new Request.Builder()
                        .url(profile.serverUrl())
                        .header("X-Self-ID", String.valueOf(profile.selfId()))
                        .header("X-Client-Role", "Universal")
                        .header("User-Agent", "Nya-OneBot/0.1.1");
            } catch (IllegalArgumentException exception) {
                connecting = false;
                setState("地址无效");
                return;
            }
            if (!profile.token().isBlank()) {
                request.header("Authorization", "Bearer " + profile.token());
            }
            WebSocket previous = socket;
            if (previous != null) {
                previous.cancel();
            }
            socket = client.newWebSocket(request.build(), listener(currentGeneration));
        }

        private WebSocketListener listener(int currentGeneration) {
            return new WebSocketListener() {
                @Override
                public void onOpen(WebSocket webSocket, Response response) {
                    if (!isCurrent(currentGeneration)) {
                        webSocket.cancel();
                        return;
                    }
                    socket = webSocket;
                    connected = true;
                    connecting = false;
                    setState("已连接");
                    try {
                        webSocket.send(OneBotProtocol.lifecycle(profile.selfId()).toString());
                    } catch (JSONException ignored) {
                    }
                    flushPending();
                    publishPresence(profile);
                    scheduleHeartbeat(currentGeneration);
                }

                @Override
                public void onMessage(WebSocket webSocket, String text) {
                    if (isCurrent(currentGeneration)) {
                        handleAction(BotConnection.this, webSocket, text);
                    }
                }

                @Override
                public void onClosing(WebSocket webSocket, int code, String reason) {
                    webSocket.close(code, reason);
                }

                @Override
                public void onClosed(WebSocket webSocket, int code, String reason) {
                    disconnected(currentGeneration, "连接已关闭");
                }

                @Override
                public void onFailure(WebSocket webSocket, Throwable error, Response response) {
                    String detail = response == null ? readableError(error) : "连接失败 HTTP " + response.code();
                    disconnected(currentGeneration, detail);
                }
            };
        }

        private void send(PendingPayload payload) {
            if (!connected || socket == null) {
                pending.add(payload);
                setState("消息已排队，等待连接");
                return;
            }
            dispatch(payload);
        }

        private void dispatch(PendingPayload payload) {
            WebSocket target = socket;
            int currentGeneration = generation;
            mediaExecutor.execute(() -> {
                if (!isCurrent(currentGeneration) || target == null) {
                    pending.add(payload);
                    return;
                }
                try {
                    JSONObject event;
                    int messageId = messageIds.incrementAndGet();
                    if (payload.kind().equals("text")) {
                        event = OneBotProtocol.privateTextMessage(profile.selfId(), profile.userId(), messageId, payload.value());
                    } else {
                        String reference = MediaStorage.toBase64Reference(payload.value());
                        event = OneBotProtocol.privateImageMessage(profile.selfId(), profile.userId(), messageId, reference, payload.kind().equals("sticker"));
                    }
                    if (!target.send(event.toString())) {
                        pending.add(payload);
                        setState("发送队列已关闭，等待重连");
                    }
                } catch (IOException | JSONException exception) {
                    setState("媒体消息编码失败");
                }
            });
        }

        private void flushPending() {
            PendingPayload payload;
            while ((payload = pending.poll()) != null) {
                dispatch(payload);
            }
        }

        private void disconnected(int currentGeneration, String detail) {
            if (!isCurrent(currentGeneration)) {
                return;
            }
            connected = false;
            connecting = false;
            setState(detail + "，5 秒后重连");
            handler.postDelayed(() -> {
                if (isCurrent(currentGeneration)) {
                    connect();
                }
            }, 5_000L);
        }

        private void scheduleHeartbeat(int currentGeneration) {
            handler.postDelayed(() -> {
                if (!isCurrent(currentGeneration) || !connected || socket == null) {
                    return;
                }
                try {
                    socket.send(OneBotProtocol.heartbeat(profile.selfId(), HEARTBEAT_INTERVAL).toString());
                } catch (JSONException ignored) {
                }
                publishPresence(profile);
                scheduleHeartbeat(currentGeneration);
            }, HEARTBEAT_INTERVAL);
        }

        private boolean isCurrent(int currentGeneration) {
            return !stopped && generation == currentGeneration && connections.get(profile.id()) == this;
        }

        private void setState(String newState) {
            state = newState;
            publishState(profile.id(), newState);
            updateServiceNotification();
        }

        private void stop() {
            stopped = true;
            ++generation;
            connecting = false;
            WebSocket current = socket;
            if (current != null) {
                current.close(1000, "Bot profile reloaded");
            }
        }

        private void reconnectForAvailableNetwork() {
            if (!stopped && !connected && !connecting) {
                connect();
            }
        }

        private void waitForNetwork() {
            if (stopped) {
                return;
            }
            ++generation;
            connected = false;
            connecting = false;
            WebSocket current = socket;
            socket = null;
            if (current != null) {
                current.cancel();
            }
            setState("网络不可用，等待恢复");
        }
    }

    private void registerNetworkRecovery() {
        connectivityManager = getSystemService(ConnectivityManager.class);
        networkCallback = new ConnectivityManager.NetworkCallback() {
            @Override
            public void onAvailable(Network network) {
                handler.post(() -> connections.values().forEach(BotConnection::reconnectForAvailableNetwork));
            }

            @Override
            public void onLost(Network network) {
                handler.post(() -> {
                    if (connectivityManager.getActiveNetwork() == null) {
                        connections.values().forEach(BotConnection::waitForNetwork);
                    }
                });
            }
        };
        connectivityManager.registerDefaultNetworkCallback(networkCallback);
    }

    private void handleAction(BotConnection connection, WebSocket socket, String raw) {
        Object echo = null;
        try {
            JSONObject request = new JSONObject(raw);
            String action = request.optString("action");
            if (action.isBlank()) {
                return;
            }
            echo = request.opt("echo");
            JSONObject params = request.optJSONObject("params");
            if (params == null) {
                params = new JSONObject();
            }
            Object data;
            switch (action) {
                case "send_private_msg", "send_msg", "send_group_msg" -> {
                    int id = messageIds.incrementAndGet();
                    receiveBotMessage(connection.profile, params.opt("message"), id);
                    data = new JSONObject().put("message_id", id);
                }
                case "get_login_info" -> data = new JSONObject()
                        .put("user_id", connection.profile.selfId())
                        .put("nickname", connection.profile.name());
                case "get_status" -> data = new JSONObject().put("online", true).put("good", true);
                case "get_version_info" -> data = new JSONObject()
                        .put("app_name", "Nya")
                        .put("app_version", "0.1.1")
                        .put("protocol_version", "v11");
                case "get_friend_list" -> data = new JSONArray().put(new JSONObject()
                        .put("user_id", connection.profile.userId())
                        .put("nickname", "手机用户")
                        .put("remark", "手机用户"));
                case "get_stranger_info" -> data = new JSONObject()
                        .put("user_id", params.optLong("user_id", connection.profile.userId()))
                        .put("nickname", "手机用户")
                        .put("sex", "unknown")
                        .put("age", 0);
                case "can_send_image" -> data = new JSONObject().put("yes", true);
                case "can_send_record" -> data = new JSONObject().put("yes", false);
                default -> {
                    socket.send(OneBotProtocol.failure(echo, 1404, "Nya 暂不支持动作 " + action).toString());
                    return;
                }
            }
            socket.send(OneBotProtocol.success(echo, data).toString());
        } catch (JSONException exception) {
            try {
                socket.send(OneBotProtocol.failure(echo, 1400, "请求格式无效").toString());
            } catch (JSONException ignored) {
            }
        }
    }

    private void receiveBotMessage(BotProfile profile, Object rawMessage, int messageId) throws JSONException {
        List<OneBotProtocol.IncomingSegment> segments = OneBotProtocol.incomingSegments(rawMessage);
        boolean visible = profile.id().equals(visibleBotId);
        String notificationText = "新消息";
        for (OneBotProtocol.IncomingSegment segment : segments) {
            if (segment.kind().equals("text")) {
                messageStore.addText(profile.id(), segment.text(), false, visible);
                notificationText = segment.text();
            } else if (segment.reference() != null && !segment.reference().isBlank()) {
                try {
                    String saved = MediaStorage.persistIncomingReference(this, segment.reference(), segment.mimeType());
                    messageStore.addMedia(profile.id(), segment.kind(), saved, segment.mimeType(), false, visible);
                    notificationText = segment.text();
                } catch (IOException exception) {
                    messageStore.addText(profile.id(), segment.text() + "（读取失败）", false, visible);
                }
            }
        }
        sendBroadcast(new Intent(ACTION_MESSAGE_RECEIVED)
                .setPackage(getPackageName())
                .putExtra(EXTRA_BOT_ID, profile.id()));
        if (!visible && !segments.isEmpty()) {
            showMessageNotification(profile, notificationText, messageId);
        }
    }

    private void showMessageNotification(BotProfile profile, String text, int messageId) {
        Intent destination = new Intent(this, ChatActivity.class)
                .putExtra(EXTRA_BOT_ID, profile.id())
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent openChat = PendingIntent.getActivity(
                this,
                profile.id().hashCode(),
                destination,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
        );
        Notification notification = new Notification.Builder(this, MESSAGE_CHANNEL)
                .setSmallIcon(R.drawable.ic_notification_nya)
                .setLargeIcon(Icon.createWithResource(this, R.drawable.nya_mascot))
                .setColor(Color.rgb(120, 200, 244))
                .setContentTitle(profile.name())
                .setContentText(text)
                .setStyle(new Notification.BigTextStyle().bigText(text))
                .setContentIntent(openChat)
                .setAutoCancel(true)
                .build();
        getSystemService(NotificationManager.class).notify(1000 + Math.abs(messageId % 1000), notification);
    }

    private void publishState(String botId, String state) {
        sendBroadcast(new Intent(ACTION_STATE_CHANGED)
                .setPackage(getPackageName())
                .putExtra(EXTRA_BOT_ID, botId)
                .putExtra(EXTRA_STATE, state));
    }

    private void updateServiceNotification() {
        long connectedCount = connections.values().stream().filter(connection -> connection.connected).count();
        String state = connectedCount + "/" + connections.size() + " 个 Bot 已连接";
        getSystemService(NotificationManager.class).notify(SERVICE_NOTIFICATION, serviceNotification(state));
    }

    private Notification serviceNotification(String state) {
        PendingIntent openApp = PendingIntent.getActivity(
                this,
                0,
                new Intent(this, MainActivity.class),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
        );
        return new Notification.Builder(this, SERVICE_CHANNEL)
                .setSmallIcon(R.drawable.ic_notification_nya)
                .setLargeIcon(Icon.createWithResource(this, R.drawable.nya_mascot))
                .setColor(Color.rgb(120, 200, 244))
                .setContentTitle("Nya OneBot 11")
                .setContentText(state)
                .setContentIntent(openApp)
                .setOngoing(true)
                .build();
    }

    private void createNotificationChannels() {
        NotificationManager manager = getSystemService(NotificationManager.class);
        manager.createNotificationChannel(new NotificationChannel(SERVICE_CHANNEL, "连接状态", NotificationManager.IMPORTANCE_LOW));
        manager.createNotificationChannel(new NotificationChannel(MESSAGE_CHANNEL, "Bot 消息", NotificationManager.IMPORTANCE_HIGH));
    }

    private String readableError(Throwable error) {
        String message = error.getMessage();
        return message == null || message.isBlank() ? "连接失败" : "连接失败：" + message;
    }

    private void publishPresence(BotProfile profile) {
        if (!profile.offlineSyncEnabled() || profile.offlineSyncUrl().isBlank()
                || profile.openApiKey().isBlank()) {
            return;
        }
        mediaExecutor.execute(() -> {
            try {
                JSONObject payload = new JSONObject()
                        .put("recipient_id", String.valueOf(profile.userId()))
                        .put("online", true);
                Request request = new Request.Builder()
                        .url(pluginBase(profile) + "/presence")
                        .header("X-API-Key", profile.openApiKey())
                        .post(RequestBody.create(payload.toString(), JSON))
                        .build();
                try (Response ignored = presenceClient.newCall(request).execute()) {
                    // Presence is best-effort; offline pulling still works if this request fails.
                }
            } catch (Exception ignored) {
                // Do not disturb the OneBot connection for an optional presence heartbeat.
            }
        });
    }

    private String pluginBase(BotProfile profile) {
        String base = profile.offlineSyncUrl().replaceAll("/+$", "")
                .replace("astrbot_plugin_nya_delivery", "astrbot_plugin_nya_life");
        for (String suffix : new String[]{"/pull", "/ack", "/sync", "/status", "/enqueue", "/presence"}) {
            if (base.endsWith(suffix)) {
                return base.substring(0, base.length() - suffix.length());
            }
        }
        return base;
    }

    @Override
    public void onDestroy() {
        connections.values().forEach(BotConnection::stop);
        connections.clear();
        handler.removeCallbacksAndMessages(null);
        mediaExecutor.shutdownNow();
        client.dispatcher().executorService().shutdown();
        presenceClient.dispatcher().executorService().shutdown();
        if (connectivityManager != null && networkCallback != null) {
            try {
                connectivityManager.unregisterNetworkCallback(networkCallback);
            } catch (IllegalArgumentException ignored) {
            }
        }
        messageStore.close();
        super.onDestroy();
    }

    private record PendingPayload(String kind, String value, String mimeType) {
    }
}
