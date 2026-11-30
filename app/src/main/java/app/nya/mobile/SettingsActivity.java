package app.nya.mobile;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import app.nya.mobile.config.AppPreferences;
import app.nya.mobile.config.BotProfile;
import app.nya.mobile.connection.OneBotConnectionService;
import app.nya.mobile.offline.OfflineSyncScheduler;
import app.nya.mobile.data.MessageStore;
import app.nya.mobile.media.MediaLoader;
import app.nya.mobile.media.MediaStorage;
import app.nya.mobile.media.MascotLoader;
import app.nya.mobile.util.ServiceCommands;

public final class SettingsActivity extends Activity {
    private static final int PICK_AVATAR = 31;
    private static final int PICK_BACKGROUND = 32;
    private final ExecutorService mediaExecutor = Executors.newSingleThreadExecutor();
    private AppPreferences preferences;
    private MessageStore messageStore;
    private BotProfile existing;
    private String profileId;
    private EditText serverUrl;
    private EditText token;
    private EditText botName;
    private EditText selfId;
    private EditText userId;
    private EditText offlineSyncUrl;
    private EditText openApiKey;
    private Switch enabled;
    private Switch offlineSyncEnabled;
    private ImageView avatarPreview;
    private ImageView backgroundPreview;
    private String avatarPath;
    private String backgroundPath;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        preferences = new AppPreferences(this);
        messageStore = new MessageStore(this);
        String requestedId = getIntent().getStringExtra(OneBotConnectionService.EXTRA_BOT_ID);
        existing = requestedId == null ? null : preferences.profile(requestedId);
        profileId = existing == null ? preferences.newProfileId() : existing.id();
        setContentView(buildContent());
    }

    @Override
    protected void onDestroy() {
        mediaExecutor.shutdownNow();
        messageStore.close();
        super.onDestroy();
    }

    private ScrollView buildContent() {
        BotProfile defaults = defaults();
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundResource(R.drawable.bg_app);
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(20), dp(18), dp(20), dp(24));

        LinearLayout header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        Button back = new Button(this);
        back.setText("‹");
        back.setTextSize(28);
        back.setAllCaps(false);
        back.setBackgroundResource(R.drawable.bg_soft_button);
        back.setTextColor(Color.rgb(55, 139, 185));
        back.setOnClickListener(view -> finish());
        header.addView(back, new LinearLayout.LayoutParams(dp(52), dp(50)));
        TextView title = label(existing == null ? "添加 Bot" : "编辑 Bot", 25);
        title.setTypeface(Typeface.create("sans-serif-rounded", Typeface.BOLD));
        header.addView(title, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        content.addView(header);

        TextView help = label("每个 Bot 都保持独立连接、聊天记录和未读消息。使用同一个 AstrBot 时，请给不同 Bot 设置不同的协议账号 ID 和本机用户 ID。", 14);
        help.setTextColor(Color.rgb(103, 112, 130));
        help.setPadding(0, dp(6), 0, dp(10));
        content.addView(help);

        avatarPath = defaults.avatarPath();
        backgroundPath = defaults.backgroundPath();
        TextView appearanceTitle = label("会话外观", 17);
        appearanceTitle.setTypeface(Typeface.create("sans-serif-rounded", Typeface.BOLD));
        appearanceTitle.setPadding(0, dp(10), 0, dp(8));
        content.addView(appearanceTitle);

        LinearLayout appearance = new LinearLayout(this);
        appearance.setGravity(Gravity.CENTER_VERTICAL);
        avatarPreview = new ImageView(this);
        avatarPreview.setScaleType(ImageView.ScaleType.CENTER_CROP);
        avatarPreview.setClipToOutline(true);
        avatarPreview.setBackgroundResource(R.drawable.bg_avatar_circle);
        appearance.addView(avatarPreview, new LinearLayout.LayoutParams(dp(76), dp(76)));
        LinearLayout appearanceActions = new LinearLayout(this);
        appearanceActions.setOrientation(LinearLayout.VERTICAL);
        appearanceActions.setPadding(dp(12), 0, 0, 0);
        Button avatarButton = softButton("选择 Bot 头像");
        avatarButton.setOnClickListener(view -> chooseImage(PICK_AVATAR));
        appearanceActions.addView(avatarButton, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(46)));
        Button backgroundButton = softButton("选择聊天背景");
        backgroundButton.setOnClickListener(view -> chooseImage(PICK_BACKGROUND));
        LinearLayout.LayoutParams backgroundButtonParams = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(46));
        backgroundButtonParams.topMargin = dp(7);
        appearanceActions.addView(backgroundButton, backgroundButtonParams);
        appearance.addView(appearanceActions, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        content.addView(appearance);

        backgroundPreview = new ImageView(this);
        backgroundPreview.setScaleType(ImageView.ScaleType.CENTER_CROP);
        backgroundPreview.setBackgroundResource(R.drawable.bg_chat_default);
        LinearLayout.LayoutParams backgroundPreviewParams = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(112));
        backgroundPreviewParams.topMargin = dp(10);
        content.addView(backgroundPreview, backgroundPreviewParams);
        Button resetAppearance = softButton("恢复默认头像与背景");
        resetAppearance.setOnClickListener(view -> {
            avatarPath = null;
            backgroundPath = null;
            showAppearance();
        });
        LinearLayout.LayoutParams resetParams = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(44));
        resetParams.topMargin = dp(8);
        content.addView(resetAppearance, resetParams);
        showAppearance();

        botName = field("Bot 名称", defaults.name(), InputType.TYPE_CLASS_TEXT, content);
        serverUrl = field("WebSocket 地址", defaults.serverUrl(), InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI, content);
        token = field("Token", defaults.token(), InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD, content);
        selfId = field("协议账号 ID（X-Self-ID）", String.valueOf(defaults.selfId()), InputType.TYPE_CLASS_NUMBER, content);
        userId = field("本机用户 ID（用于区分 AstrBot 会话）", String.valueOf(defaults.userId()), InputType.TYPE_CLASS_NUMBER, content);

        enabled = new Switch(this);
        enabled.setText("启用并保持连接");
        enabled.setTextSize(16);
        enabled.setChecked(defaults.enabled());
        enabled.setPadding(dp(14), 0, dp(12), 0);
        enabled.setBackgroundResource(R.drawable.bg_input);
        LinearLayout.LayoutParams enabledParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(52));
        enabledParams.topMargin = dp(14);
        content.addView(enabled, enabledParams);

        TextView offlineTitle = label("离线消息与后台通知", 17);
        offlineTitle.setTypeface(Typeface.create("sans-serif-rounded", Typeface.BOLD));
        offlineTitle.setPadding(0, dp(18), 0, 0);
        content.addView(offlineTitle);
        TextView offlineHelp = label("安装 Nya 综合服务插件后，Android 会用周期任务与闹钟兜底领取主动通知，并同步生活数据。地址是 AstrBot WebUI 下的插件接口；密钥需要 OpenAPI 的 plugin 权限。", 13);
        offlineHelp.setTextColor(Color.rgb(103, 112, 130));
        offlineHelp.setPadding(0, dp(5), 0, 0);
        content.addView(offlineHelp);
        offlineSyncEnabled = new Switch(this);
        offlineSyncEnabled.setText("启用后台定期领取");
        offlineSyncEnabled.setTextSize(16);
        offlineSyncEnabled.setChecked(defaults.offlineSyncEnabled());
        offlineSyncEnabled.setPadding(dp(14), 0, dp(12), 0);
        offlineSyncEnabled.setBackgroundResource(R.drawable.bg_input);
        LinearLayout.LayoutParams offlineSwitchParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(52));
        offlineSwitchParams.topMargin = dp(10);
        content.addView(offlineSyncEnabled, offlineSwitchParams);
        offlineSyncUrl = field("Nya 综合服务 API 地址", defaults.offlineSyncUrl(), InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI, content);
        openApiKey = field("AstrBot OpenAPI Key", defaults.openApiKey(), InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD, content);

        Button save = new Button(this);
        save.setText("保存");
        save.setTextSize(16);
        save.setTextColor(Color.WHITE);
        save.setAllCaps(false);
        save.setBackgroundResource(R.drawable.bg_primary_button);
        save.setOnClickListener(view -> save());
        LinearLayout.LayoutParams saveParams = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(52));
        saveParams.topMargin = dp(12);
        content.addView(save, saveParams);

        if (existing != null) {
            Button delete = new Button(this);
            delete.setText(R.string.delete_bot);
            delete.setTextSize(15);
            delete.setTextColor(Color.rgb(196, 54, 58));
            delete.setAllCaps(false);
            delete.setBackgroundResource(R.drawable.bg_soft_button);
            delete.setOnClickListener(view -> deleteProfile());
            LinearLayout.LayoutParams deleteParams = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(50));
            deleteParams.topMargin = dp(10);
            content.addView(delete, deleteParams);
        }
        scroll.addView(content);
        return scroll;
    }

    private BotProfile defaults() {
        if (existing != null) {
            return existing;
        }
        List<BotProfile> profiles = preferences.profiles();
        BotProfile first = profiles.isEmpty()
                ? new BotProfile("default", "Nya", "ws://127.0.0.1:6199/ws", "", 10000L, 10001L, true, false, AppPreferences.DEFAULT_OFFLINE_SYNC_URL, "", null, null)
                : profiles.get(0);
        int offset = profiles.size();
        return new BotProfile(
                profileId,
                "Bot " + (offset + 1),
                first.serverUrl(),
                first.token(),
                first.selfId() + offset,
                first.userId() + offset,
                true,
                first.offlineSyncEnabled(),
                first.offlineSyncUrl(),
                first.openApiKey(),
                null,
                null
        );
    }

    private EditText field(String captionText, String value, int inputType, LinearLayout parent) {
        TextView caption = label(captionText, 14);
        caption.setPadding(0, dp(12), 0, dp(5));
        parent.addView(caption);
        EditText input = new EditText(this);
        input.setText(value);
        input.setTextSize(16);
        input.setSingleLine(true);
        input.setInputType(inputType);
        input.setPadding(dp(14), 0, dp(14), 0);
        input.setBackgroundResource(R.drawable.bg_input);
        parent.addView(input, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(52)));
        return input;
    }

    private void save() {
        String url = serverUrl.getText().toString().trim();
        String name = botName.getText().toString().trim();
        if ((!url.startsWith("ws://") && !url.startsWith("wss://")) || name.isEmpty()) {
            Toast.makeText(this, "请填写 ws:// 或 wss:// 地址和 Bot 名称", Toast.LENGTH_LONG).show();
            return;
        }
        String syncUrl = offlineSyncUrl.getText().toString().trim();
        String apiKey = openApiKey.getText().toString().trim();
        if (offlineSyncEnabled.isChecked()
                && ((!syncUrl.startsWith("http://") && !syncUrl.startsWith("https://")) || apiKey.isEmpty())) {
            Toast.makeText(this, "启用离线领取时，请填写 http(s) API 地址和 OpenAPI Key", Toast.LENGTH_LONG).show();
            return;
        }
        try {
            long parsedSelfId = Long.parseLong(selfId.getText().toString());
            long parsedUserId = Long.parseLong(userId.getText().toString());
            if (parsedSelfId <= 0 || parsedUserId <= 0) {
                throw new NumberFormatException();
            }
            preferences.saveProfile(new BotProfile(
                    profileId,
                    name,
                    url,
                    token.getText().toString(),
                    parsedSelfId,
                    parsedUserId,
                    enabled.isChecked(),
                    offlineSyncEnabled.isChecked(),
                    syncUrl,
                    apiKey,
                    avatarPath,
                    backgroundPath
            ));
            reloadConnections();
            Toast.makeText(this, "Bot 设置已保存", Toast.LENGTH_SHORT).show();
            finish();
        } catch (NumberFormatException exception) {
            Toast.makeText(this, "两个 ID 都必须是正整数", Toast.LENGTH_LONG).show();
        }
    }

    private void deleteProfile() {
        if (!preferences.deleteProfile(profileId)) {
            Toast.makeText(this, "至少保留一个 Bot", Toast.LENGTH_LONG).show();
            return;
        }
        messageStore.deleteBotMessages(profileId);
        reloadConnections();
        Toast.makeText(this, "Bot 已删除", Toast.LENGTH_SHORT).show();
        finish();
    }

    private void reloadConnections() {
        ServiceCommands.start(this, new Intent(this, OneBotConnectionService.class).setAction(OneBotConnectionService.ACTION_RELOAD_PROFILES));
        OfflineSyncScheduler.refresh(this, true);
    }

    private void chooseImage(int requestCode) {
        Intent picker = new Intent(Intent.ACTION_OPEN_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE)
                .setType("image/*");
        startActivityForResult(picker, requestCode);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if ((requestCode != PICK_AVATAR && requestCode != PICK_BACKGROUND)
                || resultCode != RESULT_OK || data == null || data.getData() == null) {
            return;
        }
        android.net.Uri selected = data.getData();
        mediaExecutor.execute(() -> {
            try {
                MediaStorage.SavedMedia media = MediaStorage.importFromPicker(this, selected);
                runOnUiThread(() -> {
                    if (requestCode == PICK_AVATAR) {
                        avatarPath = media.path();
                    } else {
                        backgroundPath = media.path();
                    }
                    showAppearance();
                });
            } catch (Exception exception) {
                runOnUiThread(() -> Toast.makeText(this, exception.getMessage(), Toast.LENGTH_LONG).show());
            }
        });
    }

    private void showAppearance() {
        if (avatarPreview == null || backgroundPreview == null) {
            return;
        }
        if (avatarPath == null) {
            MascotLoader.load(this, avatarPreview);
        } else {
            MediaLoader.load(this, avatarPath, null, avatarPreview);
        }
        if (backgroundPath == null) {
            backgroundPreview.setImageDrawable(null);
            backgroundPreview.setBackgroundResource(R.drawable.bg_chat_default);
        } else {
            backgroundPreview.setBackgroundColor(Color.rgb(234, 247, 254));
            MediaLoader.load(this, backgroundPath, null, backgroundPreview);
        }
    }

    private Button softButton(String text) {
        Button button = new Button(this);
        button.setText(text);
        button.setTextSize(14);
        button.setTextColor(Color.rgb(53, 128, 170));
        button.setAllCaps(false);
        button.setBackgroundResource(R.drawable.bg_soft_button);
        return button;
    }

    private TextView label(String value, int size) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(size);
        view.setTextColor(Color.rgb(23, 32, 51));
        view.setTypeface(Typeface.create("sans-serif-rounded", Typeface.NORMAL));
        return view;
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
