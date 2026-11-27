package app.nya.mobile.chatgpt;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.Paint;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.view.Gravity;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.GridLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.HashSet;
import java.util.Set;
import java.util.Comparator;

import app.nya.mobile.R;
import app.nya.mobile.assistant.AssistantStore;
import app.nya.mobile.assistant.LifeRecord;
import app.nya.mobile.reminder.ReminderScheduler;

public final class CategoryRecordsActivity extends Activity {
    public static final String EXTRA_CATEGORY = "category";
    private AssistantStore store;
    private String category;
    private EditText query;
    private LinearLayout list;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        store = new AssistantStore(this);
        category = getIntent().getStringExtra(EXTRA_CATEGORY);
        if (category == null) category = "idea";
        setContentView(buildContent());
    }

    @Override
    protected void onResume() {
        super.onResume();
        render();
    }

    private LinearLayout buildContent() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundResource(R.drawable.bg_app);

        LinearLayout toolbar = new LinearLayout(this);
        toolbar.setGravity(Gravity.CENTER_VERTICAL);
        toolbar.setPadding(dp(6), dp(9), dp(10), dp(7));
        Button back = button("‹");
        back.setTextSize(30);
        back.setOnClickListener(view -> finish());
        toolbar.addView(back, new LinearLayout.LayoutParams(dp(52), dp(50)));
        TextView title = text(title(category), 22, Color.rgb(30, 68, 91));
        title.setTypeface(Typeface.DEFAULT_BOLD);
        toolbar.addView(title, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        Button add = primaryButton("＋ 新增");
        add.setOnClickListener(view -> openEditor(-1));
        toolbar.addView(add, new LinearLayout.LayoutParams(dp(88), dp(46)));
        root.addView(toolbar);

        LinearLayout searchBar = new LinearLayout(this);
        searchBar.setPadding(dp(12), dp(5), dp(12), dp(8));
        query = new EditText(this);
        query.setHint("搜索" + title(category));
        query.setSingleLine(true);
        query.setTextSize(15);
        query.setPadding(dp(14), 0, dp(14), 0);
        query.setBackgroundResource(R.drawable.bg_input);
        searchBar.addView(query, new LinearLayout.LayoutParams(0, dp(48), 1));
        Button search = button("搜索");
        search.setOnClickListener(view -> render());
        LinearLayout.LayoutParams searchParams = new LinearLayout.LayoutParams(dp(68), dp(48));
        searchParams.setMarginStart(dp(8));
        searchBar.addView(search, searchParams);
        root.addView(searchBar);

        ScrollView scroll = new ScrollView(this);
        list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(dp(12), dp(4), dp(12), dp(28));
        scroll.addView(list);
        root.addView(scroll, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1));
        return root;
    }

    private void render() {
        list.removeAllViews();
        if ("expense".equals(category)) addExpenseSummary();
        if ("checkin".equals(category)) {
            addCheckinCalendar();
            addCheckinReminderSettings();
        }
        List<LifeRecord> records = store.records(category, query.getText().toString().trim(), 100);
        if (supportsCompletion()) {
            records.sort(Comparator
                    .comparing(LifeRecord::completed)
                    .thenComparing(record -> record.eventAt() == null ? Long.MAX_VALUE : record.eventAt()));
        }
        if (records.isEmpty()) {
            TextView empty = text("这里还没有内容\n点击右上角新增，也可以在对话里让 Nya 帮你记录", 15,
                    Color.rgb(98, 126, 141));
            empty.setGravity(Gravity.CENTER);
            empty.setPadding(dp(20), dp(70), dp(20), dp(20));
            list.addView(empty);
            return;
        }
        for (LifeRecord record : records) list.addView(recordCard(record));
    }

    private LinearLayout recordCard(LifeRecord record) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(16), dp(14), dp(16), dp(14));
        card.setBackgroundResource(R.drawable.bg_card);
        card.setElevation(dp(2));
        card.setOnClickListener(view -> openEditor(record.id()));
        LinearLayout titleRow = new LinearLayout(this);
        titleRow.setGravity(Gravity.CENTER_VERTICAL);
        if (supportsCompletion()) {
            CheckBox done = new CheckBox(this);
            done.setChecked(record.completed());
            done.setContentDescription("完成状态");
            titleRow.addView(done, new LinearLayout.LayoutParams(dp(44), dp(44)));
            done.setOnCheckedChangeListener((button, checked) -> {
                store.setCompleted(record.id(), checked);
                if (checked) ReminderScheduler.cancelRecord(this, record.id());
                else ReminderScheduler.scheduleRecord(this, store.record(record.id()));
                render();
            });
        }
        TextView title = text(record.title(), 18,
                record.completed() ? Color.rgb(132, 148, 157) : Color.rgb(34, 57, 70));
        title.setTypeface(Typeface.DEFAULT_BOLD);
        if (record.completed()) title.setPaintFlags(title.getPaintFlags() | Paint.STRIKE_THRU_TEXT_FLAG);
        titleRow.addView(title, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        card.addView(titleRow);
        if (!record.content().isBlank()) {
            TextView content = text(record.content(), 14, Color.rgb(71, 94, 106));
            content.setMaxLines(3);
            content.setLineSpacing(0, 1.12f);
            LinearLayout.LayoutParams params = matchWrap();
            params.topMargin = dp(6);
            card.addView(content, params);
        }
        if (record.amount() != null) {
            TextView amount = text(String.format(Locale.getDefault(), "¥ %.2f", record.amount()),
                    17, Color.rgb(47, 139, 109));
            amount.setTypeface(Typeface.DEFAULT_BOLD);
            card.addView(amount);
        }
        long timeValue = record.eventAt() == null ? record.createdAt() : record.eventAt();
        String prefix = record.eventAt() == null ? "记录于 " : "时间 ";
        TextView time = text(prefix + new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault())
                .format(new Date(timeValue)) + "   ›", 12, Color.rgb(119, 143, 155));
        LinearLayout.LayoutParams timeParams = matchWrap();
        timeParams.topMargin = dp(9);
        card.addView(time, timeParams);
        if (record.reminderAt() != null && !record.completed()) {
            TextView reminder = text("铃声提醒 · " + new SimpleDateFormat("MM-dd HH:mm", Locale.getDefault())
                    .format(new Date(record.reminderAt())), 12, Color.rgb(72, 145, 183));
            reminder.setPadding(0, dp(5), 0, 0);
            card.addView(reminder);
        }
        LinearLayout.LayoutParams cardParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        cardParams.bottomMargin = dp(10);
        card.setLayoutParams(cardParams);
        return card;
    }

    private void addExpenseSummary() {
        YearMonth month = YearMonth.now();
        ZoneId zone = ZoneId.systemDefault();
        long start = month.atDay(1).atStartOfDay(zone).toInstant().toEpochMilli();
        long end = month.plusMonths(1).atDay(1).atStartOfDay(zone).toInstant().toEpochMilli();
        double total = store.sumAmountBetween("expense", start, end);
        int count = store.countBetween("expense", start, end);
        LinearLayout summary = new LinearLayout(this);
        summary.setOrientation(LinearLayout.VERTICAL);
        summary.setPadding(dp(18), dp(16), dp(18), dp(16));
        GradientDrawable background = new GradientDrawable();
        background.setColor(Color.rgb(220, 244, 235));
        background.setCornerRadius(dp(20));
        summary.setBackground(background);
        summary.addView(text(month.getYear() + " 年 " + month.getMonthValue() + " 月支出", 14,
                Color.rgb(55, 116, 96)));
        TextView amount = text(String.format(Locale.getDefault(), "¥ %.2f", total), 30,
                Color.rgb(35, 112, 86));
        amount.setTypeface(Typeface.DEFAULT_BOLD);
        summary.addView(amount);
        summary.addView(text("共 " + count + " 笔 · 点击记录可修改金额", 13,
                Color.rgb(78, 126, 110)));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        params.bottomMargin = dp(12);
        list.addView(summary, params);
    }

    private void addCheckinCalendar() {
        YearMonth month = YearMonth.now();
        ZoneId zone = ZoneId.systemDefault();
        long start = month.atDay(1).atStartOfDay(zone).toInstant().toEpochMilli();
        long end = month.plusMonths(1).atDay(1).atStartOfDay(zone).toInstant().toEpochMilli();
        Set<Integer> checkedDays = new HashSet<>();
        for (Long timestamp : store.timestampsBetween("checkin", start, end)) {
            checkedDays.add(Instant.ofEpochMilli(timestamp).atZone(zone).getDayOfMonth());
        }
        LinearLayout calendar = new LinearLayout(this);
        calendar.setOrientation(LinearLayout.VERTICAL);
        calendar.setPadding(dp(12), dp(14), dp(12), dp(14));
        calendar.setBackgroundResource(R.drawable.bg_card);
        calendar.setElevation(dp(2));
        TextView monthTitle = text(month.getYear() + " 年 " + month.getMonthValue()
                + " 月 · 已打卡 " + checkedDays.size() + " 天", 17, Color.rgb(49, 93, 117));
        monthTitle.setTypeface(Typeface.DEFAULT_BOLD);
        calendar.addView(monthTitle);

        GridLayout grid = new GridLayout(this);
        grid.setColumnCount(7);
        String[] week = {"一", "二", "三", "四", "五", "六", "日"};
        for (String value : week) {
            TextView label = text(value, 12, Color.rgb(118, 140, 152));
            label.setGravity(Gravity.CENTER);
            grid.addView(label, cellParams());
        }
        int blankCount = month.atDay(1).getDayOfWeek().getValue() - 1;
        for (int index = 0; index < blankCount; index++) {
            grid.addView(new TextView(this), cellParams());
        }
        for (int day = 1; day <= month.lengthOfMonth(); day++) {
            boolean checked = checkedDays.contains(day);
            TextView cell = text(String.valueOf(day), 14,
                    checked ? Color.WHITE : Color.rgb(61, 83, 95));
            cell.setGravity(Gravity.CENTER);
            if (checked) {
                GradientDrawable mark = new GradientDrawable();
                mark.setShape(GradientDrawable.OVAL);
                mark.setColor(Color.rgb(91, 180, 151));
                cell.setBackground(mark);
            }
            grid.addView(cell, cellParams());
        }
        LinearLayout.LayoutParams gridParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        gridParams.topMargin = dp(10);
        calendar.addView(grid, gridParams);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        params.bottomMargin = dp(12);
        list.addView(calendar, params);
    }

    private void addCheckinReminderSettings() {
        android.content.SharedPreferences preferences = getSharedPreferences("nya_reminders", MODE_PRIVATE);
        int savedHour = preferences.getInt("checkin_hour", 22);
        int savedMinute = preferences.getInt("checkin_minute", 30);
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(16), dp(14), dp(16), dp(14));
        card.setBackgroundResource(R.drawable.bg_card);
        TextView heading = text("每日提醒", 17, Color.rgb(49, 93, 117));
        heading.setTypeface(Typeface.DEFAULT_BOLD);
        card.addView(heading);
        card.addView(text("只提醒当天打卡，不提供补签。当前 "
                + String.format(Locale.getDefault(), "%02d:%02d", savedHour, savedMinute),
                13, Color.rgb(102, 128, 142)));
        LinearLayout choices = new LinearLayout(this);
        String[] labels = {"21:30", "22:30", "23:00"};
        int[][] values = {{21, 30}, {22, 30}, {23, 0}};
        for (int i = 0; i < labels.length; i++) {
            Button choice = button(labels[i]);
            int index = i;
            choice.setOnClickListener(view -> {
                preferences.edit().putInt("checkin_hour", values[index][0])
                        .putInt("checkin_minute", values[index][1]).apply();
                ReminderScheduler.scheduleDailyCheckin(this);
                render();
            });
            LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(0, dp(44), 1);
            if (i > 0) cp.setMarginStart(dp(7));
            choices.addView(choice, cp);
        }
        LinearLayout.LayoutParams choicesParams = matchWrap();
        choicesParams.topMargin = dp(10);
        card.addView(choices, choicesParams);
        LinearLayout.LayoutParams params = matchWrap();
        params.bottomMargin = dp(12);
        list.addView(card, params);
    }

    private GridLayout.LayoutParams cellParams() {
        GridLayout.LayoutParams params = new GridLayout.LayoutParams();
        params.width = 0;
        params.height = dp(40);
        params.columnSpec = GridLayout.spec(GridLayout.UNDEFINED, 1f);
        params.setMargins(dp(3), dp(3), dp(3), dp(3));
        return params;
    }

    private boolean supportsCompletion() {
        return "schedule".equals(category) || "task".equals(category);
    }

    private void openEditor(long id) {
        Intent intent = new Intent(this, RecordEditorActivity.class)
                .putExtra(RecordEditorActivity.EXTRA_CATEGORY, category);
        if (id >= 0) intent.putExtra(RecordEditorActivity.EXTRA_RECORD_ID, id);
        startActivity(intent);
    }

    public static String title(String category) {
        return switch (category) {
            case "schedule" -> "日程安排";
            case "task" -> "任务清单";
            case "idea" -> "想法速记";
            case "journal" -> "我的日记";
            case "checkin" -> "每日打卡";
            case "expense" -> "花销记账";
            case "habit" -> "习惯养成";
            case "study_plan" -> "学习计划";
            default -> "工具记录";
        };
    }

    private Button button(String value) {
        Button button = new Button(this);
        button.setText(value);
        button.setTextSize(14);
        button.setTextColor(Color.rgb(48, 128, 172));
        button.setAllCaps(false);
        button.setBackgroundResource(R.drawable.bg_soft_button);
        return button;
    }

    private Button primaryButton(String value) {
        Button button = button(value);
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

    private LinearLayout.LayoutParams matchWrap() {
        return new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    @Override
    protected void onDestroy() {
        store.close();
        super.onDestroy();
    }
}
