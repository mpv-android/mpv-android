package is.xyz.filepicker;

import android.content.Context;
import android.content.SharedPreferences;

public final class PlaybackProgress {
    private static final String PREFERENCES = "playback_progress";

    private PlaybackProgress() {}

    public static void save(Context context, String key, long positionMs, long durationMs) {
        if (key == null || key.isEmpty() || positionMs < 0 || durationMs <= 0)
            return;
        preferences(context).edit()
                .putLong("positionMs:" + key, positionMs)
                .putLong("durationMs:" + key, durationMs)
                .apply();
    }

    public static int getPercent(String key, Context context) {
        SharedPreferences prefs = preferences(context);
        long positionMs = prefs.getLong("positionMs:" + key, 0);
        long durationMs = prefs.getLong("durationMs:" + key, 0);
        if (positionMs <= 0 || durationMs <= 0)
            return 0;
        return (int) Math.max(1, Math.min(100, positionMs * 100 / durationMs));
    }

    private static SharedPreferences preferences(Context context) {
        return context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE);
    }
}
