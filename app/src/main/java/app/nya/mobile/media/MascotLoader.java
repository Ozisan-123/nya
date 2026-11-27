package app.nya.mobile.media;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.drawable.BitmapDrawable;
import android.widget.ImageView;

import java.lang.ref.SoftReference;

import app.nya.mobile.R;

public final class MascotLoader {
    private static SoftReference<Bitmap> cached = new SoftReference<>(null);

    private MascotLoader() {
    }

    public static synchronized void load(Context context, ImageView target) {
        Bitmap bitmap = cached.get();
        if (bitmap == null || bitmap.isRecycled()) {
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeResource(context.getResources(), R.drawable.nya_mascot, bounds);

            BitmapFactory.Options options = new BitmapFactory.Options();
            options.inSampleSize = sampleSize(bounds.outWidth, bounds.outHeight, 320);
            options.inPreferredConfig = Bitmap.Config.ARGB_8888;
            bitmap = BitmapFactory.decodeResource(context.getResources(), R.drawable.nya_mascot, options);
            cached = new SoftReference<>(bitmap);
        }
        target.setImageDrawable(new BitmapDrawable(context.getResources(), bitmap));
    }

    private static int sampleSize(int width, int height, int targetPixels) {
        int sample = 1;
        while (width / (sample * 2) >= targetPixels && height / (sample * 2) >= targetPixels) {
            sample *= 2;
        }
        return sample;
    }
}
