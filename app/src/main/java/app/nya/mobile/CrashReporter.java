package app.nya.mobile;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.pm.PackageInfo;
import android.os.Build;
import android.widget.Toast;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicBoolean;

public final class CrashReporter {
    private static final String FILE_NAME = "last_crash.txt";
    private static final AtomicBoolean INSTALLED = new AtomicBoolean();

    private CrashReporter() {
    }

    public static void install(Context context) {
        if (!INSTALLED.compareAndSet(false, true)) {
            return;
        }
        Thread.UncaughtExceptionHandler previous = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((thread, throwable) -> {
            write(context.getApplicationContext(), thread, throwable);
            if (previous != null) {
                previous.uncaughtException(thread, throwable);
            }
        });
    }

    public static void showPreviousCrashIfPresent(Activity activity) {
        File file = new File(activity.getFilesDir(), FILE_NAME);
        if (!file.isFile()) {
            return;
        }
        try {
            String report;
            try (FileInputStream input = new FileInputStream(file)) {
                ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                byte[] buffer = new byte[4096];
                int read;
                while ((read = input.read(buffer)) != -1) {
                    bytes.write(buffer, 0, read);
                }
                report = new String(bytes.toByteArray(), StandardCharsets.UTF_8);
            }
            new AlertDialog.Builder(activity)
                    .setTitle("检测到上次异常退出")
                    .setMessage("当前版本已启用本地诊断。若问题仍出现，请复制报告发给我。\n\n" + abbreviate(report, 3500))
                    .setPositiveButton("复制报告", (dialog, which) -> {
                        ClipboardManager clipboard = activity.getSystemService(ClipboardManager.class);
                        clipboard.setPrimaryClip(ClipData.newPlainText("Nya crash report", report));
                        file.delete();
                        Toast.makeText(activity, "崩溃报告已复制", Toast.LENGTH_SHORT).show();
                    })
                    .setNegativeButton("忽略", (dialog, which) -> file.delete())
                    .setCancelable(false)
                    .show();
        } catch (Exception ignored) {
            file.delete();
        }
    }

    private static void write(Context context, Thread thread, Throwable throwable) {
        try {
            StringWriter stack = new StringWriter();
            throwable.printStackTrace(new PrintWriter(stack));
            PackageInfo info = context.getPackageManager().getPackageInfo(context.getPackageName(), 0);
            String report = "Nya " + info.versionName + " (" + info.versionCode + ")\n"
                    + "Android " + Build.VERSION.RELEASE + " / API " + Build.VERSION.SDK_INT + "\n"
                    + "Device " + Build.MANUFACTURER + " " + Build.MODEL + "\n"
                    + "Thread " + thread.getName() + "\n\n" + stack;
            try (FileOutputStream output = new FileOutputStream(new File(context.getFilesDir(), FILE_NAME))) {
                output.write(report.getBytes(StandardCharsets.UTF_8));
            }
        } catch (Exception ignored) {
        }
    }

    private static String abbreviate(String value, int limit) {
        return value.length() <= limit ? value : value.substring(0, limit) + "\n…（完整内容可复制）";
    }
}
