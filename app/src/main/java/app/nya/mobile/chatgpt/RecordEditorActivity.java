package app.nya.mobile.chatgpt;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.text.SimpleDateFormat;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Date;
import java.util.Locale;

import app.nya.mobile.R;
import app.nya.mobile.assistant.AssistantStore;
import app.nya.mobile.assistant.LifeRecord;
import app.nya.mobile.reminder.ReminderScheduler;

public final class RecordEditorActivity extends Activity {
    public static final String EXTRA_CATEGORY = "category";
    public static final String EXTRA_RECORD_ID = "record_id";
    private AssistantStore store;
    private String category;
    private long recordId;
    private EditText title;
    private EditText content;
    private EditText time;
    private EditText amount;
    private EditText reminderMinutes;
    private CheckBox completed;
    private boolean deleteArmed;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        store = new AssistantStore(this);
        category = getIntent().getStringExtra(EXTRA_CATEGORY);
        if (category == null) category = "idea";
        recordId = getIntent().getLongExtra(EXTRA_RECORD_ID, -1L);
        setContentView(buildContent());
        loadRecord();
    }

    private ScrollView buildContent() {
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundResource(R.drawable.bg_app);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(16), dp(10), dp(16), dp(30));

        LinearLayout toolbar = new LinearLayout(this);
        toolbar.setGravity(Gravity.CENTER_VERTICAL);
        Button back = softButton("‹");
        back.setTextSize(30);
        back.setOnClickListener(view -> finish());
        toolbar.addView(back, new LinearLayout.LayoutParams(dp(52), dp(50)));
        TextView pageTitle = text(recordId < 0 ? "新增" + CategoryRecordsActivity.title(category)
                : "编辑" + CategoryRecordsActivity.title(category), 22, Color.rgb(29, 68, 91));
        pageTitle.setTypeface(Typeface.DEFAULT_BOLD);
        toolbar.addView(pageTitle, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        root.addView(toolbar);

        TextView type = text(CategoryRecordsActivity.title(category), 14, Color.WHITE);
        type.setGravity(Gravity.CENTER);
        type.setBackgroundResource(R.drawable.bg_primary_button);
        LinearLayout.LayoutParams typeParams = new LinearLayout.LayoutParams(dp(112), dp(38));
        typeParams.topMargin = dp(12);
        root.addView(type, typeParams);

        title = field(titleHint(), false);
        root.addView(caption("标题"));
        root.addView(title, fieldParams(54));

        content = field(contentHint(), true);
        root.addView(caption("内容"));
        root.addView(content, fieldParams(170));

        completed = new CheckBox(this);
        completed.setText("标记为已完成");
        completed.setTextSize(16);
        completed.setTextColor(Color.rgb(49, 82, 100));
        completed.setPadding(dp(14), 0, dp(12), 0);
        completed.setBackgroundResource(R.drawable.bg_input);
        boolean supportsCompletion = supportsCompletion();
        completed.setVisibility(supportsCompletion ? View.VISIBLE : View.GONE);
        LinearLayout.LayoutParams completedParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(52));
        completedParams.topMargin = dp(14);
        root.addView(completed, completedParams);

        time = field("例如 2026-11-18 15:00", false);
        boolean usesTime = "schedule".equals(category) || "task".equals(category);
        TextView timeCaption = caption("时间（可留空）");
        timeCaption.setVisibility(usesTime ? View.VISIBLE : View.GONE);
        time.setVisibility(usesTime ? View.VISIBLE : View.GONE);
        root.addView(timeCaption);
        root.addView(time, fieldParams(54));

        reminderMinutes = field("例如 30", false);
        reminderMinutes.setInputType(InputType.TYPE_CLASS_NUMBER);
        if (recordId < 0 && "schedule".equals(category)) {
            reminderMinutes.setText(R.string.default_reminder_minutes);
        }
        TextView reminderCaption = caption("提前提醒（分钟，可留空）");
        reminderCaption.setVisibility(usesTime ? View.VISIBLE : View.GONE);
        reminderMinutes.setVisibility(usesTime ? View.VISIBLE : View.GONE);
        root.addView(reminderCaption);
        root.addView(reminderMinutes, fieldParams(54));

        amount = field("输入金额", false);
        amount.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL);
        boolean usesAmount = "expense".equals(category);
        TextView amountCaption = caption("金额");
        amountCaption.setVisibility(usesAmount ? View.VISIBLE : View.GONE);
        amount.setVisibility(usesAmount ? View.VISIBLE : View.GONE);
        root.addView(amountCaption);
        root.addView(amount, fieldParams(54));

        Button save = primaryButton("保存");
        save.setOnClickListener(view -> save());
        LinearLayout.LayoutParams saveParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(54));
        saveParams.topMargin = dp(22);
        root.addView(save, saveParams);

        if (recordId >= 0) {
            Button delete = softButton("删除这条记录");
            delete.setTextColor(Color.rgb(190, 66, 72));
            delete.setOnClickListener(view -> {
                if (!deleteArmed) {
                    deleteArmed = true;
                    delete.setText("再次点击确认删除");
                    Toast.makeText(this, "再次点击即可删除，离开页面会取消", Toast.LENGTH_SHORT).show();
                } else {
                    store.deleteRecord(recordId);
                    ReminderScheduler.cancelRecord(this, recordId);
                    finish();
                }
            });
            LinearLayout.LayoutParams deleteParams = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, dp(50));
            deleteParams.topMargin = dp(10);
            root.addView(delete, deleteParams);
        }
        scroll.addView(root);
        return scroll;
    }

    private void loadRecord() {
        if (recordId < 0) return;
        LifeRecord record = store.record(recordId);
        if (record == null) {
            Toast.makeText(this, "记录不存在", Toast.LENGTH_SHORT).show();
            finish();
            return;
        }
        title.setText(record.title());
        content.setText(record.content());
        if (record.eventAt() != null) {
            time.setText(new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault())
                    .format(new Date(record.eventAt())));
        }
        if (record.eventAt() != null && record.reminderAt() != null) {
            long minutes = Math.max(0, (record.eventAt() - record.reminderAt()) / 60_000L);
            reminderMinutes.setText(String.valueOf(minutes));
        }
        if (record.amount() != null) amount.setText(String.valueOf(record.amount()));
        completed.setChecked(record.completed());
    }

    private void save() {
        try {
            String titleValue = title.getText().toString().trim();
            if (titleValue.isEmpty()) throw new IllegalArgumentException("请填写标题");
            String timeValue = time.getText().toString().trim();
            Long eventAt = timeValue.isEmpty() ? null : LocalDateTime.parse(timeValue,
                    DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"))
                    .atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();
            String reminderValue = reminderMinutes.getText().toString().trim();
            Long reminderAt = null;
            if (!reminderValue.isEmpty()) {
                if (eventAt == null) throw new IllegalArgumentException("设置提醒前请先填写时间");
                long minutes = Long.parseLong(reminderValue);
                if (minutes < 0 || minutes > 10080) {
                    throw new IllegalArgumentException("提醒时间需在 0～10080 分钟之间");
                }
                reminderAt = eventAt - minutes * 60_000L;
                if (reminderAt <= System.currentTimeMillis()) {
                    throw new IllegalArgumentException("提醒时间已经过去，请调整日程时间");
                }
            }
            String amountValue = amount.getText().toString().trim();
            Double parsedAmount = amountValue.isEmpty() ? null : Double.parseDouble(amountValue);
            if (parsedAmount != null && parsedAmount <= 0) {
                throw new IllegalArgumentException("金额必须大于 0");
            }
            if (recordId < 0) {
                long newId = store.addRecord(category, titleValue,
                        content.getText().toString().trim(), eventAt, reminderAt, parsedAmount);
                if (supportsCompletion()) store.setCompleted(newId, completed.isChecked());
                ReminderScheduler.scheduleRecord(this, store.record(newId));
            } else {
                store.updateRecord(recordId, category, titleValue,
                        content.getText().toString().trim(), eventAt, reminderAt, parsedAmount);
                if (supportsCompletion()) store.setCompleted(recordId, completed.isChecked());
                ReminderScheduler.scheduleRecord(this, store.record(recordId));
            }
            Toast.makeText(this, "已保存", Toast.LENGTH_SHORT).show();
            finish();
        } catch (Exception exception) {
            Toast.makeText(this, readable(exception), Toast.LENGTH_LONG).show();
        }
    }

    private String titleHint() {
        return switch (category) {
            case "expense" -> "例如：午饭";
            case "checkin" -> "例如：背单词";
            case "habit" -> "例如：每天阅读";
            case "study_plan" -> "例如：Java 面试复习";
            default -> "输入一个清楚的标题";
        };
    }

    private boolean supportsCompletion() {
        return "schedule".equals(category) || "task".equals(category);
    }

    private String contentHint() {
        return switch (category) {
            case "journal" -> "写下今天发生的事情和感受…";
            case "idea" -> "先把想法完整记下来，之后再慢慢整理…";
            case "habit" -> "频率、目标以及你想坚持它的原因…";
            case "study_plan" -> "学习目标、步骤和复习节奏…";
            default -> "补充说明（可留空）";
        };
    }

    private TextView caption(String value) {
        TextView caption = text(value, 14, Color.rgb(63, 96, 114));
        caption.setTypeface(Typeface.DEFAULT_BOLD);
        caption.setPadding(dp(2), dp(16), 0, dp(6));
        return caption;
    }

    private EditText field(String hint, boolean multiline) {
        EditText field = new EditText(this);
        field.setHint(hint);
        field.setTextSize(16);
        field.setTextColor(Color.rgb(35, 53, 63));
        field.setHintTextColor(Color.rgb(135, 156, 167));
        field.setGravity(multiline ? Gravity.TOP | Gravity.START : Gravity.CENTER_VERTICAL);
        field.setSingleLine(!multiline);
        field.setPadding(dp(14), dp(11), dp(14), dp(11));
        field.setBackgroundResource(R.drawable.bg_input);
        return field;
    }

    private LinearLayout.LayoutParams fieldParams(int height) {
        return new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(height));
    }

    private Button softButton(String value) {
        Button button = new Button(this);
        button.setText(value);
        button.setTextSize(15);
        button.setTextColor(Color.rgb(49, 126, 169));
        button.setAllCaps(false);
        button.setBackgroundResource(R.drawable.bg_soft_button);
        return button;
    }

    private Button primaryButton(String value) {
        Button button = softButton(value);
        button.setTextColor(Color.WHITE);
        button.setBackgroundResource(R.drawable.bg_primary_button);
        return button;
    }

    private TextView text(String value, float size, int color) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(size);
        view.setTextColor(color);
        return view;
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private String readable(Throwable throwable) {
        String message = throwable.getMessage();
        return message == null || message.isBlank() ? "保存失败" : message;
    }

    @Override
    protected void onDestroy() {
        store.close();
        super.onDestroy();
    }
}
