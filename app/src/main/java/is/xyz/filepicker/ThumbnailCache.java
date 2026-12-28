package is.xyz.filepicker;

import android.content.Context;
import android.graphics.Bitmap;
import android.media.ThumbnailUtils;
import android.net.Uri;
import android.os.Build;
import android.os.CancellationSignal;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.util.LruCache;
import android.util.Log;
import android.util.Size;
import android.widget.ImageView;
import android.view.View;

import androidx.annotation.NonNull;

import java.io.File;
import java.io.IOException;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class ThumbnailCache {
    private static final String TAG = "ThumbnailCache";
    private static final int CACHE_BYTES = 12 * 1024 * 1024;
    private static final Set<String> VIDEO_EXTENSIONS = new HashSet<>(Arrays.asList(
            "3gp", "asf", "avi", "divx", "flv", "f4v", "m2ts", "m4v", "mkv",
            "mov", "mp4", "mpeg", "mpg", "mts", "ogv", "rm", "rmvb", "ts",
            "vob", "webm", "wmv"
    ));
    private static final LruCache<String, Bitmap> CACHE = new LruCache<String, Bitmap>(CACHE_BYTES) {
        @Override
        protected int sizeOf(@NonNull String key, @NonNull Bitmap bitmap) {
            return bitmap.getByteCount();
        }
    };
    private static final ExecutorService EXECUTOR = Executors.newFixedThreadPool(2);
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private ThumbnailCache() {}

    public static boolean bind(Context context, Object item, String name, ImageView image, View holder) {
        holder.setTag(R.id.item_thumbnail, null);
        image.setVisibility(ImageView.GONE);
        if (context == null || item == null || name == null)
            return false;

        String extension = name.substring(name.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT);
        if (!VIDEO_EXTENSIONS.contains(extension) || (!(item instanceof File) && !(item instanceof Uri)))
            return false;

        String key = item.toString();
        holder.setTag(R.id.item_thumbnail, key);
        Bitmap cached = CACHE.get(key);
        if (cached != null) {
            image.setImageBitmap(cached);
            image.setVisibility(ImageView.VISIBLE);
            return true;
        }

        Context appContext = context.getApplicationContext();
        EXECUTOR.execute(() -> {
            Bitmap bitmap = null;
            try {
                if (item instanceof File) {
                    File file = (File) item;
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q)
                        bitmap = ThumbnailUtils.createVideoThumbnail(file, new Size(256, 144), (CancellationSignal) null);
                    else
                        bitmap = ThumbnailUtils.createVideoThumbnail(file.getAbsolutePath(), MediaStore.Images.Thumbnails.MINI_KIND);
                } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    bitmap = appContext.getContentResolver().loadThumbnail((Uri) item, new Size(256, 144), null);
                }
            } catch (IOException | RuntimeException e) {
                Log.w(TAG, "Unable to load thumbnail for " + key, e);
            }

            if (bitmap == null)
                return;
            CACHE.put(key, bitmap);
            Bitmap result = bitmap;
            MAIN.post(() -> {
                if (key.equals(holder.getTag(R.id.item_thumbnail))) {
                    image.setImageBitmap(result);
                    image.setVisibility(ImageView.VISIBLE);
                }
            });
        });
        return true;
    }
}
