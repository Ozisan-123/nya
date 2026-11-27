package app.nya.mobile.media;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.util.Base64;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.util.Locale;
import java.util.UUID;

public final class MediaStorage {
    private static final int MAX_DIMENSION = 1600;
    private static final int MAX_ANIMATED_BYTES = 6 * 1024 * 1024;

    public record SavedMedia(String path, String mimeType, String kind) {
    }

    private MediaStorage() {
    }

    public static SavedMedia importFromPicker(Context context, Uri uri) throws IOException {
        String mime = context.getContentResolver().getType(uri);
        if (mime == null || !mime.startsWith("image/")) {
            throw new IOException("请选择图片文件");
        }
        if (mime.equals("image/gif") || mime.equals("image/webp")) {
            File target = mediaFile(context, extension(mime));
            try (InputStream input = context.getContentResolver().openInputStream(uri);
                 FileOutputStream output = new FileOutputStream(target)) {
                if (input == null) {
                    throw new IOException("无法读取图片");
                }
                copyLimited(input, output, MAX_ANIMATED_BYTES);
            }
            return new SavedMedia(target.getAbsolutePath(), mime, "sticker");
        }

        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        try (InputStream input = context.getContentResolver().openInputStream(uri)) {
            BitmapFactory.decodeStream(input, null, bounds);
        }
        int sample = 1;
        while (bounds.outWidth / sample > MAX_DIMENSION || bounds.outHeight / sample > MAX_DIMENSION) {
            sample *= 2;
        }
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inSampleSize = sample;
        Bitmap bitmap;
        try (InputStream input = context.getContentResolver().openInputStream(uri)) {
            bitmap = BitmapFactory.decodeStream(input, null, options);
        }
        if (bitmap == null) {
            throw new IOException("无法解析图片");
        }
        Bitmap scaled = scaleDown(bitmap);
        boolean png = mime.equals("image/png");
        File target = mediaFile(context, png ? ".png" : ".jpg");
        try (FileOutputStream output = new FileOutputStream(target)) {
            scaled.compress(png ? Bitmap.CompressFormat.PNG : Bitmap.CompressFormat.JPEG, png ? 100 : 84, output);
        } finally {
            if (scaled != bitmap) {
                scaled.recycle();
            }
            bitmap.recycle();
        }
        return new SavedMedia(target.getAbsolutePath(), png ? "image/png" : "image/jpeg", "image");
    }

    public static String toBase64Reference(String path) throws IOException {
        byte[] bytes = Files.readAllBytes(new File(path).toPath());
        return "base64://" + Base64.encodeToString(bytes, Base64.NO_WRAP);
    }

    public static String persistIncomingReference(Context context, String reference, String mimeType) throws IOException {
        if (reference == null || reference.isBlank()) {
            return null;
        }
        String encoded = null;
        if (reference.startsWith("base64://")) {
            encoded = reference.substring("base64://".length());
        } else if (reference.startsWith("data:image/") && reference.contains(",")) {
            encoded = reference.substring(reference.indexOf(',') + 1);
        }
        if (encoded == null) {
            return reference;
        }
        byte[] bytes;
        try {
            bytes = Base64.decode(encoded, Base64.DEFAULT);
        } catch (IllegalArgumentException exception) {
            throw new IOException("图片 Base64 无效", exception);
        }
        File target = mediaFile(context, extension(mimeType));
        try (FileOutputStream output = new FileOutputStream(target)) {
            output.write(bytes);
        }
        return target.getAbsolutePath();
    }

    public static File cacheFile(Context context, String key, String mimeType) {
        String safe = Integer.toHexString(key.hashCode());
        File directory = new File(context.getFilesDir(), "media-cache");
        if (!directory.exists()) {
            directory.mkdirs();
        }
        return new File(directory, safe + extension(mimeType));
    }

    private static Bitmap scaleDown(Bitmap source) {
        int width = source.getWidth();
        int height = source.getHeight();
        if (width <= MAX_DIMENSION && height <= MAX_DIMENSION) {
            return source;
        }
        float ratio = Math.min((float) MAX_DIMENSION / width, (float) MAX_DIMENSION / height);
        return Bitmap.createScaledBitmap(source, Math.round(width * ratio), Math.round(height * ratio), true);
    }

    private static File mediaFile(Context context, String extension) throws IOException {
        File directory = new File(context.getFilesDir(), "media");
        if (!directory.exists() && !directory.mkdirs()) {
            throw new IOException("无法创建媒体目录");
        }
        return new File(directory, UUID.randomUUID() + extension);
    }

    private static String extension(String mimeType) {
        if (mimeType == null) {
            return ".img";
        }
        return switch (mimeType.toLowerCase(Locale.ROOT)) {
            case "image/png" -> ".png";
            case "image/gif" -> ".gif";
            case "image/webp" -> ".webp";
            default -> ".jpg";
        };
    }

    private static void copyLimited(InputStream input, FileOutputStream output, int limit) throws IOException {
        byte[] buffer = new byte[32 * 1024];
        int total = 0;
        int read;
        while ((read = input.read(buffer)) != -1) {
            total += read;
            if (total > limit) {
                throw new IOException("动态表情包不能超过 6 MB");
            }
            output.write(buffer, 0, read);
        }
    }
}
