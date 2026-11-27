package app.nya.mobile.chatgpt;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import app.nya.mobile.MainActivity;
import app.nya.mobile.R;
import app.nya.mobile.assistant.AssistantStore;
import app.nya.mobile.assistant.LifeRecord;

import java.util.List;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

public final class PersonalRecordsActivity extends Activity {
    private static final String[] CATEGORIES = {
            "schedule", "task", "idea", "journal", "checkin", "expense"
    };
    private static final String[] TITLES = {
            "日程安排", "任务清单", "想法速记", "我的日记", "每日打卡", "花销记账"
    };
    private static final String[] ICONS = {"日", "任", "想", "记", "签", "账"};
    private static final String[] DESCRIPTIONS = {
            "重要时间与安排", "待办事项和截止日期", "随手保存灵感", "记录每天的生活",
            "留下完成痕迹", "查看本月消费总结"
    };
    private static final int[] COLORS = {
            0xFF69B6DF, 0xFF72A8E8, 0xFF75C5B4, 0xFF9A9DE2,
            0xFFF1A56E, 0xFF72B9A2
    };
    private AssistantStore store;
    private LinearLayout sections;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        store = new AssistantStore(this);
        setContentView(buildContent());
    }

    @Override
    protected void onResume() {
        super.onResume();
        renderSections();
    }

    private View buildContent() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundResource(R.drawable.bg_app);

        LinearLayout header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(16), dp(14), dp(16), dp(8));
        LinearLayout titleBlock = new LinearLayout(this);
        titleBlock.setOrientation(LinearLayout.VERTICAL);
        TextView title = text("工具区", 27, Color.rgb(27, 65, 88));
        title.setTypeface(Typeface.DEFAULT_BOLD);
        titleBlock.addView(title);
        titleBlock.addView(text("把每天的小事，好好收在这里", 13, Color.rgb(98, 128, 144)));
        header.addView(titleBlock, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        root.addView(header);

        ScrollView scroll = new ScrollView(this);
        sections = new LinearLayout(this);
        sections.setOrientation(LinearLayout.VERTICAL);
        sections.setPadding(dp(12), dp(5), dp(12), dp(24));
        scroll.addView(sections);
        root.addView(scroll, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1));

        LinearLayout navigation = new LinearLayout(this);
        navigation.setGravity(Gravity.CENTER);
        navigation.setPadding(dp(8), dp(7), dp(8), dp(7));
        navigation.setBackgroundResource(R.drawable.bg_panel);
        navigation.setElevation(dp(6));
        Button messages = navButton("●  Nya", true);
        messages.setOnClickListener(view -> {
            finish();
        });
        navigation.addView(messages, new LinearLayout.LayoutParams(0, dp(48), 1));
        Button toolbox = navButton("✦  工具区", false);
        toolbox.setEnabled(false);
        toolbox.setBackgroundResource(R.drawable.bg_nav_active);
        LinearLayout.LayoutParams toolboxParams = new LinearLayout.LayoutParams(0, dp(48), 1);
        toolboxParams.setMarginStart(dp(8));
        navigation.addView(toolbox, toolboxParams);
        LinearLayout.LayoutParams navParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(62));
        navParams.setMargins(dp(14), dp(4), dp(14), dp(10));
        root.addView(navigation, navParams);
        return root;
    }

    private void renderSections() {
        sections.removeAllViews();
        LinearLayout summary = new LinearLayout(this);
        summary.setOrientation(LinearLayout.VERTICAL);
        summary.setPadding(dp(18), dp(17), dp(18), dp(16));
        GradientDrawable summaryBackground = new GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{Color.rgb(220, 244, 253), Color.rgb(238, 234, 253)});
        summaryBackground.setCornerRadius(dp(25));
        summary.setBackground(summaryBackground);
        TextView summaryTitle = text("Overview · 今天", 19, Color.rgb(44, 70, 91));
        summaryTitle.setTypeface(Typeface.DEFAULT_BOLD);
        summary.addView(summaryTitle);
        summary.addView(text(overviewText(), 14, Color.rgb(78, 108, 129)));
        LinearLayout.LayoutParams summaryParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        summaryParams.bottomMargin = dp(14);
        sections.addView(summary, summaryParams);
        for (int index = 0; index < CATEGORIES.length; index += 2) {
            LinearLayout row = new LinearLayout(this);
            row.setGravity(Gravity.TOP);
            row.addView(toolCard(index), weightedCardParams(false));
            if (index + 1 < CATEGORIES.length) {
                row.addView(toolCard(index + 1), weightedCardParams(true));
            } else {
                row.addView(new View(this), weightedCardParams(true));
            }
            LinearLayout.LayoutParams rowParams = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            rowParams.bottomMargin = dp(10);
            sections.addView(row, rowParams);
        }
    }

    private View toolCard(int index) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(14), dp(14), dp(14), dp(14));
        card.setBackgroundResource(R.drawable.bg_card);
        card.setElevation(dp(2));
        card.setOnClickListener(view -> startActivity(new Intent(this, CategoryRecordsActivity.class)
                .putExtra(CategoryRecordsActivity.EXTRA_CATEGORY, CATEGORIES[index])));

        TextView icon = text(ICONS[index], 18, Color.WHITE);
        icon.setGravity(Gravity.CENTER);
        icon.setTypeface(Typeface.DEFAULT_BOLD);
        GradientDrawable iconBackground = new GradientDrawable();
        iconBackground.setShape(GradientDrawable.OVAL);
        iconBackground.setColor(COLORS[index]);
        icon.setBackground(iconBackground);
        card.addView(icon, new LinearLayout.LayoutParams(dp(42), dp(42)));
        TextView title = text(TITLES[index], 17, Color.rgb(35, 63, 79));
        title.setTypeface(Typeface.DEFAULT_BOLD);
        LinearLayout.LayoutParams titleParams = matchWrap();
        titleParams.topMargin = dp(10);
        card.addView(title, titleParams);
        TextView description = text(DESCRIPTIONS[index], 12, Color.rgb(105, 129, 142));
        description.setMaxLines(2);
        card.addView(description);
        List<LifeRecord> records = store.records(CATEGORIES[index], "", 100);
        int count = records.size();
        String countLabel;
        if ("schedule".equals(CATEGORIES[index]) || "task".equals(CATEGORIES[index])) {
            long completed = records.stream().filter(LifeRecord::completed).count();
            countLabel = completed + " / " + count + " 已完成  ›";
        } else {
            countLabel = count + " 条记录  ›";
        }
        TextView countView = text(countLabel, 13, COLORS[index]);
        LinearLayout.LayoutParams countParams = matchWrap();
        countParams.topMargin = dp(12);
        card.addView(countView, countParams);
        return card;
    }

    private String overviewText() {
        long now = System.currentTimeMillis();
        LifeRecord next = null;
        for (LifeRecord record : store.records("schedule", "", 100)) {
            if (!record.completed() && record.eventAt() != null && record.eventAt() >= now
                    && (next == null || record.eventAt() < next.eventAt())) next = record;
        }
        long pending = store.records("task", "", 100).stream().filter(item -> !item.completed()).count();
        ZoneId zone = ZoneId.systemDefault();
        LocalDate today = LocalDate.now();
        long dayStart = today.atStartOfDay(zone).toInstant().toEpochMilli();
        long dayEnd = today.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli();
        boolean checked = store.countBetween("checkin", dayStart, dayEnd) > 0;
        YearMonth month = YearMonth.now();
        long monthStart = month.atDay(1).atStartOfDay(zone).toInstant().toEpochMilli();
        long monthEnd = month.plusMonths(1).atDay(1).atStartOfDay(zone).toInstant().toEpochMilli();
        double todaySpend = store.sumAmountBetween("expense", dayStart, dayEnd);
        double monthSpend = store.sumAmountBetween("expense", monthStart, monthEnd);
        String schedule = next == null ? "暂无接下来的日程" : new SimpleDateFormat("MM-dd HH:mm", Locale.getDefault())
                .format(new Date(next.eventAt())) + "  " + next.title();
        return "下一项  " + schedule
                + "\n待完成  " + pending + " 项任务   ·   打卡 " + (checked ? "已完成" : "未完成")
                + "\n花销  今日 ¥" + String.format(Locale.getDefault(), "%.2f", todaySpend)
                + "   ·   本月 ¥" + String.format(Locale.getDefault(), "%.2f", monthSpend);
    }

    private LinearLayout.LayoutParams weightedCardParams(boolean second) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, dp(182), 1);
        if (second) params.setMarginStart(dp(10));
        return params;
    }

    private Button navButton(String value, boolean active) {
        Button button = new Button(this);
        button.setText(value);
        button.setTextSize(14);
        button.setTextColor(active ? Color.rgb(79, 128, 153) : Color.rgb(45, 132, 178));
        button.setAllCaps(false);
        button.setBackgroundColor(Color.TRANSPARENT);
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
