package app.nya.mobile.media;

import android.content.Context;
import android.graphics.BitmapFactory;
import android.graphics.Bitmap;
import android.graphics.ImageDecoder;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.Animatable;
import android.net.Uri;
import android.os.Build;
import android.widget.ImageView;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import android.util.LruCache;

import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;

public final class MediaLoader {
    private static final ExecutorService EXECUTOR = Executors.newFixedThreadPool(3);
    private static final OkHttpClient HTTP = new OkHttpClient();
    private static final LruCache<String, Bitmap> AVATAR_CACHE = new LruCache<>(16);

    private MediaLoader() {
    }

    public static void load(Context context, String reference, String mimeType, ImageView target) {
        target.setTag(reference);
        EXECUTOR.execute(() -> {
            try {
                File file = resolve(context, reference, mimeType);
                Drawable drawable = decode(file);
                target.post(() -> {
                    if (reference.equals(target.getTag())) {
                        target.setImageDrawable(drawable);
                        if (drawable instanceof Animatable animated) {
                            animated.start();
                        }
                    }
                });
            } catch (IOException ignored) {
            }
        });
    }

    public static void loadAvatar(Context context, String reference, ImageView target) {
        target.setTag(reference);
        Bitmap cached;
        synchronized (AVATAR_CACHE) {
            cached = AVATAR_CACHE.get(reference);
        }
        if (cached != null && !cached.isRecycled()) {
            target.setImageBitmap(cached);
            return;
        }
        EXECUTOR.execute(() -> {
            try {
                Bitmap bitmap;
                synchronized (AVATAR_CACHE) {
                    bitmap = AVATAR_CACHE.get(reference);
                    if (bitmap == null || bitmap.isRecycled()) {
                        File file = resolve(context, reference, null);
                        BitmapFactory.Options bounds = new BitmapFactory.Options();
                        bounds.inJustDecodeBounds = true;
                        BitmapFactory.decodeFile(file.getAbsolutePath(), bounds);
                        BitmapFactory.Options options = new BitmapFactory.Options();
                        options.inSampleSize = sampleSize(bounds.outWidth, bounds.outHeight, 160);
                        bitmap = BitmapFactory.decodeFile(file.getAbsolutePath(), options);
                        if (bitmap == null) {
                            throw new IOException("头像读取失败");
                        }
                        AVATAR_CACHE.put(reference, bitmap);
                    }
                }
                Bitmap finalBitmap = bitmap;
                target.post(() -> {
                    if (reference.equals(target.getTag())) {
                        target.setImageBitmap(finalBitmap);
                    }
                });
            } catch (IOException ignored) {
            }
        });
    }

    private static int sampleSize(int width, int height, int targetPixels) {
        int sample = 1;
        while (width / (sample * 2) >= targetPixels && height / (sample * 2) >= targetPixels) {
            sample *= 2;
        }
        return sample;
    }

    private static File resolve(Context context, String reference, String mimeType) throws IOException {
        if (reference == null || reference.isBlank()) {
            throw new IOException("图片地址为空");
        }
        if (!reference.startsWith("http://") && !reference.startsWith("https://")) {
            return new File(reference);
        }
        File cached = MediaStorage.cacheFile(context, reference, mimeType);
        if (cached.exists() && cached.length() > 0) {
            return cached;
        }
        Request request = new Request.Builder().url(reference).build();
        try (Response response = HTTP.newCall(request).execute()) {
            if (!response.isSuccessful() || response.body() == null) {
                throw new IOException("图片下载失败");
            }
            long length = response.body().contentLength();
            if (length > 10L * 1024L * 1024L) {
                throw new IOException("图片超过 10 MB");
            }
            try (FileOutputStream output = new FileOutputStream(cached)) {
                byte[] buffer = new byte[32 * 1024];
                int total = 0;
                int read;
                try (java.io.InputStream input = response.body().byteStream()) {
                    while ((read = input.read(buffer)) != -1) {
                        total += read;
                        if (total > 10 * 1024 * 1024) {
                            throw new IOException("图片超过 10 MB");
                        }
                        output.write(buffer, 0, read);
                    }
                }
            }
        }
        return cached;
    }

    @SuppressWarnings("deprecation")
    private static Drawable decode(File file) throws IOException {
        if (Build.VERSION.SDK_INT >= 28) {
            return ImageDecoder.decodeDrawable(ImageDecoder.createSource(file));
        }
        return new android.graphics.drawable.BitmapDrawable(null, BitmapFactory.decodeFile(file.getAbsolutePath()));
    }
}
