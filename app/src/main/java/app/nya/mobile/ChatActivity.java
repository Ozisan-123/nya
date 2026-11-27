package app.nya.mobile;

import android.annotation.SuppressLint;
import android.Manifest;
import android.app.Activity;
import android.app.Dialog;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.WindowInsets;
import android.view.Window;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.GridLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.PopupWindow;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import app.nya.mobile.config.AppPreferences;
import app.nya.mobile.config.BotProfile;
import app.nya.mobile.chatgpt.PersonalRecordsActivity;
import app.nya.mobile.connection.OneBotConnectionService;
import app.nya.mobile.data.ChatMessage;
import app.nya.mobile.data.MessageStore;
import app.nya.mobile.media.MediaLoader;
import app.nya.mobile.media.MediaStorage;
import app.nya.mobile.media.MascotLoader;
import app.nya.mobile.util.ServiceCommands;

public final class ChatActivity extends Activity {
    private static final int PICK_IMAGE = 21;
    private static final String[] EMOJI = {
            "😀", "😂", "🥰", "😍", "🤔", "😎", "😭", "😡",
            "👍", "👎", "👏", "🙏", "💪", "🎉", "❤️", "🔥",
            "🐱", "🌙", "⭐", "🍻", "☕", "🍜", "✅", "❓"
    };

    private final ExecutorService mediaExecutor = Executors.newSingleThreadExecutor();
    private AppPreferences preferences;
    private MessageStore messageStore;
    private BotProfile profile;
    private String botId;
    private TextView statusView;
    private ImageView avatarView;
    private ImageView backgroundView;
    private LinearLayout messageList;
    private ScrollView messageScroll;
    private EditText input;
    private final Map<Long, View> messageViews = new HashMap<>();
    private boolean receiverRegistered;

    private final BroadcastReceiver updates = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (!botId.equals(intent.getStringExtra(OneBotConnectionService.EXTRA_BOT_ID))) {
                return;
            }
            if (OneBotConnectionService.ACTION_STATE_CHANGED.equals(intent.getAction())) {
                setConnectionState(intent.getStringExtra(OneBotConnectionService.EXTRA_STATE));
            } else {
                messageStore.markRead(botId);
                loadMessages();
            }
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        botId = getIntent().getStringExtra(OneBotConnectionService.EXTRA_BOT_ID);
        preferences = new AppPreferences(this);
        messageStore = new MessageStore(this);
        profile = botId == null ? null : preferences.profile(botId);
        if (profile == null) {
            finish();
            return;
        }
        setContentView(buildContent());
        requestNotificationPermission();
    }

    @Override
    protected void onResume() {
        super.onResume();
        profile = preferences.profile(botId);
        if (profile == null) {
            finish();
            return;
        }
        registerUpdateReceiver();
        applyAppearance();
        messageStore.markRead(botId);
        ServiceCommands.start(this, new Intent(this, OneBotConnectionService.class)
                .setAction(OneBotConnectionService.ACTION_APP_VISIBILITY)
                .putExtra(OneBotConnectionService.EXTRA_BOT_ID, botId)
                .putExtra(OneBotConnectionService.EXTRA_VISIBLE, true));
        ServiceCommands.start(this, new Intent(this, OneBotConnectionService.class).setAction(OneBotConnectionService.ACTION_QUERY_STATES));
        loadMessages();
    }

    @Override
    protected void onPause() {
        ServiceCommands.start(this, new Intent(this, OneBotConnectionService.class)
                .setAction(OneBotConnectionService.ACTION_APP_VISIBILITY)
                .putExtra(OneBotConnectionService.EXTRA_BOT_ID, botId)
                .putExtra(OneBotConnectionService.EXTRA_VISIBLE, false));
        if (receiverRegistered) {
            try {
                unregisterReceiver(updates);
            } catch (IllegalArgumentException ignored) {
                // Safe during rapid Activity transitions.
            }
            receiverRegistered = false;
        }
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        mediaExecutor.shutdownNow();
        messageStore.close();
        super.onDestroy();
    }

    private View buildContent() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundResource(R.drawable.bg_app);
        applyInsets(root);

        LinearLayout toolbar = new LinearLayout(this);
        toolbar.setGravity(Gravity.CENTER_VERTICAL);
        toolbar.setPadding(dp(5), dp(9), dp(5), dp(8));
        Button back = new Button(this);
        back.setText("‹");
        back.setTextSize(30);
        back.setTextColor(Color.rgb(55, 139, 185));
        back.setAllCaps(false);
        back.setBackgroundResource(R.drawable.bg_soft_button);
        back.setOnClickListener(view -> finish());
        toolbar.addView(back, new LinearLayout.LayoutParams(dp(52), dp(52)));

        avatarView = new ImageView(this);
        avatarView.setScaleType(ImageView.ScaleType.CENTER_CROP);
        avatarView.setClipToOutline(true);
        avatarView.setBackgroundResource(R.drawable.bg_avatar_circle);
        LinearLayout.LayoutParams avatarParams = new LinearLayout.LayoutParams(dp(46), dp(46));
        avatarParams.setMarginStart(dp(4));
        avatarParams.setMarginEnd(dp(10));
        toolbar.addView(avatarView, avatarParams);

        LinearLayout titleBlock = new LinearLayout(this);
        titleBlock.setOrientation(LinearLayout.VERTICAL);
        TextView title = text(profile.name(), 19, Color.rgb(23, 32, 51));
        title.setTypeface(Typeface.create("sans-serif-rounded", Typeface.BOLD));
        statusView = text(profile.enabled() ? "● 正在连接" : "● 已停用", 12, Color.rgb(198, 116, 36));
        titleBlock.addView(title);
        titleBlock.addView(statusView);
        toolbar.addView(titleBlock, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));

        Button search = smallButton("搜");
        search.setTextSize(14);
        search.setContentDescription("搜索聊天记录");
        search.setOnClickListener(view -> showMessageSearch());
        toolbar.addView(search, new LinearLayout.LayoutParams(dp(48), dp(48)));

        Button settings = new Button(this);
        settings.setText("⋮");
        settings.setTextSize(23);
        settings.setTextColor(Color.rgb(55, 139, 185));
        settings.setAllCaps(false);
        settings.setBackgroundResource(R.drawable.bg_soft_button);
        settings.setOnClickListener(view -> startActivity(new Intent(this, SettingsActivity.class)
                .putExtra(OneBotConnectionService.EXTRA_BOT_ID, botId)));
        toolbar.addView(settings, new LinearLayout.LayoutParams(dp(52), dp(52)));
        root.addView(toolbar);

        FrameLayout chatArea = new FrameLayout(this);
        backgroundView = new ImageView(this);
        backgroundView.setScaleType(ImageView.ScaleType.CENTER_CROP);
        chatArea.addView(backgroundView, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        messageScroll = new ScrollView(this);
        messageScroll.setFillViewport(true);
        messageScroll.setBackgroundColor(Color.TRANSPARENT);
        messageList = new LinearLayout(this);
        messageList.setOrientation(LinearLayout.VERTICAL);
        messageList.setPadding(dp(12), dp(14), dp(12), dp(14));
        messageScroll.addView(messageList, new ScrollView.LayoutParams(ScrollView.LayoutParams.MATCH_PARENT, ScrollView.LayoutParams.WRAP_CONTENT));
        chatArea.addView(messageScroll, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        root.addView(chatArea, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1));

        LinearLayout composer = new LinearLayout(this);
        composer.setGravity(Gravity.BOTTOM);
        composer.setPadding(dp(6), dp(7), dp(6), dp(7));
        composer.setBackgroundResource(R.drawable.bg_panel);
        composer.setElevation(dp(7));
        Button image = smallButton("＋");
        image.setContentDescription("选择图片或表情包");
        image.setOnClickListener(view -> chooseImage());
        composer.addView(image, new LinearLayout.LayoutParams(dp(48), dp(48)));

        Button emoji = smallButton("☺");
        emoji.setContentDescription("选择表情");
        emoji.setOnClickListener(this::showEmojiPicker);
        composer.addView(emoji, new LinearLayout.LayoutParams(dp(48), dp(48)));

        input = new EditText(this);
        input.setHint("消息");
        input.setTextSize(16);
        input.setTypeface(Typeface.create("sans-serif-rounded", Typeface.NORMAL));
        input.setMaxLines(4);
        input.setMinHeight(dp(46));
        input.setBackgroundResource(R.drawable.bg_input);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        input.setImeOptions(EditorInfo.IME_ACTION_SEND);
        input.setOnEditorActionListener((view, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_SEND) {
                submitText();
                return true;
            }
            return false;
        });
        composer.addView(input, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));

        Button send = smallButton("↑");
        send.setTextSize(22);
        send.setTextColor(Color.WHITE);
        send.setBackgroundResource(R.drawable.bg_primary_button);
        send.setOnClickListener(view -> submitText());
        LinearLayout.LayoutParams sendParams = new LinearLayout.LayoutParams(dp(54), dp(48));
        sendParams.setMarginStart(dp(4));
        composer.addView(send, sendParams);
        LinearLayout.LayoutParams composerParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        composerParams.setMargins(dp(8), 0, dp(8), dp(8));
        root.addView(composer, composerParams);

        LinearLayout navigation = new LinearLayout(this);
        navigation.setGravity(Gravity.CENTER);
        navigation.setPadding(dp(8), dp(6), dp(8), dp(6));
        navigation.setBackgroundResource(R.drawable.bg_panel);
        navigation.setElevation(dp(7));
        Button nya = smallButton("●  Nya");
        nya.setTextSize(14);
        nya.setEnabled(false);
        nya.setBackgroundResource(R.drawable.bg_nav_active);
        navigation.addView(nya, new LinearLayout.LayoutParams(0, dp(46), 1));
        Button tools = smallButton("✦  工具区");
        tools.setTextSize(14);
        tools.setOnClickListener(view -> startActivity(new Intent(this, PersonalRecordsActivity.class)));
        LinearLayout.LayoutParams toolsParams = new LinearLayout.LayoutParams(0, dp(46), 1);
        toolsParams.setMarginStart(dp(8));
        navigation.addView(tools, toolsParams);
        LinearLayout.LayoutParams navParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(58));
        navParams.setMargins(dp(12), 0, dp(12), dp(8));
        root.addView(navigation, navParams);
        root.addOnLayoutChangeListener((view, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) -> {
            if (input != null && input.hasFocus() && bottom != oldBottom) {
                scrollToBottom(false);
            }
        });
        applyAppearance();
        return root;
    }

    private void submitText() {
        String value = input.getText().toString().trim();
        if (value.isEmpty()) {
            return;
        }
        messageStore.addText(botId, value, true, true);
        input.setText("");
        loadMessages();
        keepComposerFocused();
        ServiceCommands.start(this, new Intent(this, OneBotConnectionService.class)
                .setAction(OneBotConnectionService.ACTION_SEND_TEXT)
                .putExtra(OneBotConnectionService.EXTRA_BOT_ID, botId)
                .putExtra(OneBotConnectionService.EXTRA_MESSAGE, value));
    }

    private void chooseImage() {
        Intent picker = new Intent(Intent.ACTION_OPEN_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE)
                .setType("image/*");
        startActivityForResult(picker, PICK_IMAGE);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != PICK_IMAGE || resultCode != RESULT_OK || data == null || data.getData() == null) {
            return;
        }
        android.net.Uri selected = data.getData();
        Toast.makeText(this, "正在处理图片…", Toast.LENGTH_SHORT).show();
        mediaExecutor.execute(() -> {
            try {
                MediaStorage.SavedMedia media = MediaStorage.importFromPicker(this, selected);
                runOnUiThread(() -> {
                    messageStore.addMedia(botId, media.kind(), media.path(), media.mimeType(), true, true);
                    loadMessages();
                    ServiceCommands.start(this, new Intent(this, OneBotConnectionService.class)
                            .setAction(OneBotConnectionService.ACTION_SEND_MEDIA)
                            .putExtra(OneBotConnectionService.EXTRA_BOT_ID, botId)
                            .putExtra(OneBotConnectionService.EXTRA_KIND, media.kind())
                            .putExtra(OneBotConnectionService.EXTRA_MEDIA_PATH, media.path())
                            .putExtra(OneBotConnectionService.EXTRA_MIME_TYPE, media.mimeType()));
                });
            } catch (Exception exception) {
                runOnUiThread(() -> Toast.makeText(this, exception.getMessage(), Toast.LENGTH_LONG).show());
            }
        });
    }

    private void showEmojiPicker(View anchor) {
        GridLayout grid = new GridLayout(this);
        grid.setColumnCount(6);
        grid.setPadding(dp(8), dp(8), dp(8), dp(8));
        grid.setBackgroundResource(R.drawable.bg_panel);
        PopupWindow popup = new PopupWindow(grid, dp(300), LinearLayout.LayoutParams.WRAP_CONTENT, true);
        for (String value : EMOJI) {
            TextView cell = text(value, 25, Color.BLACK);
            // Keep emoji on the OEM system fallback font. vivo/iQOO will render its own glyphs.
            cell.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL));
            cell.setGravity(Gravity.CENTER);
            cell.setOnClickListener(view -> {
                int start = Math.max(input.getSelectionStart(), 0);
                input.getText().insert(start, value);
                popup.dismiss();
            });
            grid.addView(cell, new GridLayout.LayoutParams(new android.view.ViewGroup.LayoutParams(dp(46), dp(46))));
        }
        popup.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        popup.setElevation(dp(8));
        popup.showAsDropDown(anchor, 0, -dp(290), Gravity.TOP);
    }

    private void showMessageSearch() {
        Dialog dialog = bottomSheet();
        LinearLayout panel = sheetPanel("搜索聊天记录");
        EditText query = new EditText(this);
        query.setHint("输入关键词");
        query.setSingleLine(true);
        query.setTextSize(16);
        query.setTypeface(Typeface.create("sans-serif-rounded", Typeface.NORMAL));
        query.setBackgroundResource(R.drawable.bg_input);
        panel.addView(query, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(52)));
        LinearLayout actions = new LinearLayout(this);
        actions.setPadding(0, dp(12), 0, 0);
        Button cancel = smallButton("取消");
        cancel.setTextSize(15);
        cancel.setOnClickListener(view -> dialog.dismiss());
        actions.addView(cancel, new LinearLayout.LayoutParams(0, dp(48), 1));
        Button submit = smallButton("搜索");
        submit.setTextSize(15);
        submit.setTextColor(Color.WHITE);
        submit.setBackgroundResource(R.drawable.bg_primary_button);
        submit.setOnClickListener(view -> {
            dialog.dismiss();
            showSearchResults(query.getText().toString().trim());
        });
        LinearLayout.LayoutParams submitParams = new LinearLayout.LayoutParams(0, dp(48), 1);
        submitParams.setMarginStart(dp(9));
        actions.addView(submit, submitParams);
        panel.addView(actions);
        dialog.setContentView(panel);
        dialog.setOnShowListener(ignored -> {
            query.requestFocus();
            query.post(() -> getSystemService(InputMethodManager.class).showSoftInput(query, InputMethodManager.SHOW_IMPLICIT));
        });
        dialog.show();
    }

    private void showSearchResults(String query) {
        if (query.isEmpty()) {
            Toast.makeText(this, "请输入搜索关键词", Toast.LENGTH_SHORT).show();
            return;
        }
        List<ChatMessage> results = messageStore.search(botId, query, 100);
        if (results.isEmpty()) {
            Toast.makeText(this, "没有找到相关消息", Toast.LENGTH_SHORT).show();
            return;
        }
        SimpleDateFormat format = new SimpleDateFormat("MM-dd HH:mm", Locale.getDefault());
        Dialog dialog = bottomSheet();
        LinearLayout panel = sheetPanel("搜索结果 · " + results.size() + " 条");
        ScrollView scroll = new ScrollView(this);
        LinearLayout rows = new LinearLayout(this);
        rows.setOrientation(LinearLayout.VERTICAL);
        for (ChatMessage message : results) {
            String sender = message.fromUser() ? "我" : profile.name();
            Button row = smallButton(format.format(new Date(message.createdAt())) + "  " + sender
                    + "\n" + message.content());
            row.setTextSize(14);
            row.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
            row.setOnClickListener(view -> {
                dialog.dismiss();
                showMessageContext(message.id());
            });
            LinearLayout.LayoutParams rowParams = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, dp(66));
            rowParams.bottomMargin = dp(7);
            rows.addView(row, rowParams);
        }
        scroll.addView(rows);
        panel.addView(scroll, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(360)));
        Button close = smallButton("关闭");
        close.setTextSize(15);
        close.setOnClickListener(view -> dialog.dismiss());
        panel.addView(close, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(48)));
        dialog.setContentView(panel);
        dialog.show();
    }

    private Dialog bottomSheet() {
        Dialog dialog = new Dialog(this);
        Window window = dialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            window.setGravity(Gravity.BOTTOM);
            window.setLayout(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        }
        dialog.setOnShowListener(ignored -> {
            Window shown = dialog.getWindow();
            if (shown != null) shown.setLayout(LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT);
        });
        return dialog;
    }

    private LinearLayout sheetPanel(String heading) {
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dp(20), dp(18), dp(20), dp(20));
        panel.setBackgroundResource(R.drawable.bg_panel);
        TextView title = text(heading, 20, Color.rgb(34, 65, 84));
        title.setTypeface(Typeface.create("sans-serif-rounded", Typeface.BOLD));
        LinearLayout.LayoutParams titleParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        titleParams.bottomMargin = dp(13);
        panel.addView(title, titleParams);
        return panel;
    }

    private void showMessageContext(long messageId) {
        renderMessages(messageStore.around(botId, messageId, 25), messageId);
    }

    private void loadMessages() {
        renderMessages(messageStore.recent(botId, 200), null);
    }

    private void renderMessages(List<ChatMessage> messages, Long targetMessageId) {
        messageList.removeAllViews();
        messageViews.clear();
        if (messages.isEmpty()) {
            TextView empty = text("和 " + profile.name() + " 说声嗨吧 ✦", 15, Color.rgb(92, 124, 145));
            empty.setGravity(Gravity.CENTER);
            empty.setBackgroundResource(R.drawable.bg_card);
            LinearLayout.LayoutParams emptyParams = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, dp(120));
            emptyParams.setMargins(dp(18), dp(28), dp(18), 0);
            messageList.addView(empty, emptyParams);
        } else {
            for (ChatMessage message : messages) {
                View row = messageBubble(message);
                messageViews.put(message.id(), row);
                messageList.addView(row);
            }
        }
        if (targetMessageId == null) {
            scrollToBottom(false);
            return;
        }
        messageScroll.post(() -> {
            View target = messageViews.get(targetMessageId);
            if (target == null) {
                return;
            }
            messageScroll.smoothScrollTo(0, Math.max(0, target.getTop() - dp(72)));
            target.setBackgroundColor(0x55FFD66B);
            target.postDelayed(() -> target.setBackgroundColor(Color.TRANSPARENT), 1800L);
        });
    }

    private void scrollToBottom(boolean smooth) {
        if (messageScroll == null || messageList == null) {
            return;
        }
        messageScroll.post(() -> {
            int bottom = Math.max(0, messageList.getHeight() - messageScroll.getHeight());
            if (smooth) {
                messageScroll.smoothScrollTo(0, bottom);
            } else {
                messageScroll.scrollTo(0, bottom);
            }
        });
    }

    private void keepComposerFocused() {
        input.requestFocus();
        input.setSelection(input.length());
        input.post(() -> {
            input.requestFocus();
            getSystemService(InputMethodManager.class).showSoftInput(input, InputMethodManager.SHOW_IMPLICIT);
            scrollToBottom(false);
        });
    }

    private View messageBubble(ChatMessage message) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity((message.fromUser() ? Gravity.END : Gravity.START) | Gravity.TOP);
        row.setPadding(dp(2), dp(5), dp(2), dp(5));
        LinearLayout bubble = new LinearLayout(this);
        bubble.setOrientation(LinearLayout.VERTICAL);
        bubble.setBackgroundResource(message.fromUser() ? R.drawable.bg_bubble_user : R.drawable.bg_bubble_bot);
        bubble.setElevation(dp(1));

        if (message.kind().equals("text")) {
            TextView content = text(message.content(), 16, message.fromUser() ? Color.WHITE : Color.rgb(23, 32, 51));
            content.setTextIsSelectable(true);
            content.setMaxWidth(Math.round(getResources().getDisplayMetrics().widthPixels * 0.68f));
            bubble.addView(content);
        } else {
            ImageView image = new ImageView(this);
            image.setAdjustViewBounds(true);
            image.setScaleType(ImageView.ScaleType.FIT_CENTER);
            image.setBackgroundColor(message.fromUser() ? 0x2279C8F2 : 0xFFEAF6FD);
            int imageWidth = Math.min(dp(240), getResources().getDisplayMetrics().widthPixels - dp(118));
            bubble.addView(image, new LinearLayout.LayoutParams(imageWidth, dp(message.kind().equals("sticker") ? 180 : 260)));
            MediaLoader.load(this, message.mediaPath(), message.mimeType(), image);
        }

        String time = new SimpleDateFormat("HH:mm", Locale.getDefault()).format(new Date(message.createdAt()));
        TextView timestamp = text(time, 11, message.fromUser() ? Color.rgb(220, 231, 255) : Color.rgb(135, 142, 155));
        timestamp.setGravity(Gravity.END);
        bubble.addView(timestamp);

        View avatar = messageAvatar(message.fromUser());
        LinearLayout.LayoutParams avatarParams = new LinearLayout.LayoutParams(dp(38), dp(38));
        LinearLayout.LayoutParams bubbleParams = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        if (message.fromUser()) {
            bubbleParams.setMarginEnd(dp(8));
            row.addView(bubble, bubbleParams);
            row.addView(avatar, avatarParams);
        } else {
            avatarParams.setMarginEnd(dp(8));
            row.addView(avatar, avatarParams);
            row.addView(bubble, bubbleParams);
        }
        return row;
    }

    private View messageAvatar(boolean fromUser) {
        if (fromUser) {
            TextView mine = text("我", 14, Color.WHITE);
            mine.setGravity(Gravity.CENTER);
            mine.setTypeface(Typeface.create("sans-serif-rounded", Typeface.BOLD));
            GradientDrawable background = new GradientDrawable();
            background.setShape(GradientDrawable.OVAL);
            background.setColor(Color.rgb(99, 185, 231));
            mine.setBackground(background);
            return mine;
        }
        ImageView bot = new ImageView(this);
        bot.setScaleType(ImageView.ScaleType.CENTER_CROP);
        bot.setClipToOutline(true);
        bot.setBackgroundResource(R.drawable.bg_avatar_circle);
        if (profile.avatarPath() == null) {
            MascotLoader.load(this, bot);
        } else {
            MediaLoader.loadAvatar(this, profile.avatarPath(), bot);
        }
        return bot;
    }

    private void setConnectionState(String state) {
        if (state == null) {
            return;
        }
        statusView.setText(getString(R.string.connection_state, state));
        statusView.setTextColor(state.equals("已连接") ? Color.rgb(22, 151, 92) : Color.rgb(198, 116, 36));
    }

    @SuppressLint("UnspecifiedRegisterReceiverFlag")
    private void registerUpdateReceiver() {
        if (receiverRegistered) {
            return;
        }
        IntentFilter filter = new IntentFilter();
        filter.addAction(OneBotConnectionService.ACTION_STATE_CHANGED);
        filter.addAction(OneBotConnectionService.ACTION_MESSAGE_RECEIVED);
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(updates, filter, Context.RECEIVER_NOT_EXPORTED);
        } else {
            registerReceiver(updates, filter);
        }
        receiverRegistered = true;
    }

    private Button smallButton(String label) {
        Button button = new Button(this);
        button.setText(label);
        button.setTextSize(20);
        button.setAllCaps(false);
        button.setTextColor(Color.rgb(55, 139, 185));
        button.setBackgroundResource(R.drawable.bg_soft_button);
        return button;
    }

    private void requestNotificationPermission() {
        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 10);
        }
    }

    private void applyAppearance() {
        if (profile == null || avatarView == null || backgroundView == null) {
            return;
        }
        if (profile.avatarPath() == null) {
            avatarView.setTag(null);
            MascotLoader.load(this, avatarView);
        } else {
            MediaLoader.load(this, profile.avatarPath(), null, avatarView);
        }
        if (profile.backgroundPath() == null) {
            backgroundView.setTag(null);
            backgroundView.setImageDrawable(null);
            backgroundView.setAlpha(1f);
            backgroundView.setBackgroundResource(R.drawable.bg_chat_default);
        } else {
            backgroundView.setBackgroundColor(Color.rgb(234, 247, 254));
            backgroundView.setAlpha(0.42f);
            MediaLoader.load(this, profile.backgroundPath(), null, backgroundView);
        }
    }

    @SuppressWarnings("deprecation")
    private void applyInsets(View root) {
        root.setOnApplyWindowInsetsListener((view, insets) -> {
            if (Build.VERSION.SDK_INT >= 30) {
                android.graphics.Insets bars = insets.getInsets(WindowInsets.Type.systemBars());
                android.graphics.Insets ime = insets.getInsets(WindowInsets.Type.ime());
                view.setPadding(bars.left, bars.top, bars.right, Math.max(bars.bottom, ime.bottom));
            } else {
                view.setPadding(insets.getSystemWindowInsetLeft(), insets.getSystemWindowInsetTop(), insets.getSystemWindowInsetRight(), insets.getSystemWindowInsetBottom());
            }
            if (input != null && input.hasFocus()) {
                scrollToBottom(false);
            }
            return insets;
        });
    }

    private TextView text(String value, int size, int color) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(size);
        view.setTextColor(color);
        view.setTypeface(Typeface.create("sans-serif-rounded", Typeface.NORMAL));
        return view;
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
