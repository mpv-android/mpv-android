package `is`.xyz.mpv

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.os.Build
import android.os.Environment
import androidx.activity.ComponentActivity
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.preference.PreferenceManager
import java.io.File

/**
 * Central compatibility helper to make mpv-android work on all Android versions
 * from API 23 (Android 6.0) to API 36 (Android 16) and future releases.
 *
 * Covers:
 * - Edge-to-edge enforcement (Android 15+)
 * - Runtime notification permission (Android 13+)
 * - Scoped storage (Android 10+)
 * - Predictive back (Android 13+)
 * - Per-app language (Android 13+)
 * - Foreground service types (Android 14+)
 * - Splash screen (Android 12+)
 * - Deprecated API replacements
 */
object Compat {

    // ===== Version checks =====

    fun isAtLeast(version: Int): Boolean = Build.VERSION.SDK_INT >= version

    fun isAndroid12OrHigher(): Boolean = isAtLeast(Build.VERSION_CODES.S) // 31
    fun isAndroid13OrHigher(): Boolean = isAtLeast(Build.VERSION_CODES.TIRAMISU) // 33
    fun isAndroid14OrHigher(): Boolean = isAtLeast(Build.VERSION_CODES.UPSIDE_DOWN_CAKE) // 34
    fun isAndroid15OrHigher(): Boolean = isAtLeast(Build.VERSION_CODES.VANILLA_ICE_CREAM) // 35
    fun isAndroid16OrHigher(): Boolean = isAtLeast(36) // Baklava

    // ===== SharedPreferences (replaces deprecated android.preference.PreferenceManager) =====

    /**
     * Returns default SharedPreferences using AndroidX PreferenceManager.
     * Works on all API levels (23+) and is not deprecated.
     * Note: Uses same file name as legacy android.preference.PreferenceManager
     * ("is.xyz.mpv_preferences") so existing user settings are preserved.
     */
    fun getDefaultSharedPreferences(context: Context): SharedPreferences {
        return PreferenceManager.getDefaultSharedPreferences(context)
    }

    // ===== Edge-to-Edge (Android 15+ enforcement) =====

    /**
     * Sets up edge-to-edge display for an Activity.
     * - On Android 15+ this is enforced by the system; we opt-in explicitly.
     * - On older versions, WindowCompat handles it via AppCompat.
     * Call this before setContentView().
     */
    fun setupEdgeToEdge(activity: ComponentActivity) {
        // enableEdgeToEdge() from androidx.activity handles all API levels
        // and sets transparent status/navigation bars correctly.
        activity.enableEdgeToEdge()
        // Ensure decor fits system windows is disabled for edge-to-edge
        WindowCompat.setDecorFitsSystemWindows(activity.window, false)
    }

    /**
     * For non-ComponentActivity contexts (e.g. dialogs), ensure window is edge-to-edge.
     */
    fun setDecorFitsSystemWindows(activity: Activity, fits: Boolean) {
        WindowCompat.setDecorFitsSystemWindows(activity.window, fits)
    }

    // ===== Notification permission (Android 13+) =====

    /**
     * Checks if POST_NOTIFICATIONS permission is granted.
     * On Android < 13, notifications are always allowed (returns true).
     */
    fun hasNotificationPermission(context: Context): Boolean {
        if (!isAndroid13OrHigher()) return true
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.POST_NOTIFICATIONS
        ) == PackageManager.PERMISSION_GRANTED
    }

    /**
     * Requests POST_NOTIFICATIONS permission on Android 13+.
     * Should be called from an Activity/Fragment via ActivityResultLauncher
     * or ActivityCompat.requestPermissions().
     * Returns true if permission is already granted or not needed.
     */
    fun requestNotificationPermissionIfNeeded(activity: Activity): Boolean {
        if (!isAndroid13OrHigher()) return true
        if (hasNotificationPermission(activity)) return true
        ActivityCompat.requestPermissions(
            activity,
            arrayOf(Manifest.permission.POST_NOTIFICATIONS),
            REQUEST_POST_NOTIFICATIONS
        )
        return false
    }

    /**
     * Registers a permission launcher for POST_NOTIFICATIONS.
     * Preferred modern approach (AndroidX Activity Result API).
     * Call from Activity.onCreate() before requesting.
     */
    fun registerNotificationPermissionLauncher(
        activity: ComponentActivity,
        onResult: (Boolean) -> Unit = {}
    ) = activity.registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        // granted == true means user allowed notifications
        onResult(granted)
    }

    // ===== Storage (Scoped Storage, Android 10+) =====

    /**
     * Returns the primary external storage directory in a scoped-storage-safe way.
     * - Android 10+ (API 29+): Uses Environment.getExternalStorageDirectory() is deprecated
     *   and may return restricted path. Prefer getExternalFilesDir() or MediaStore.
     *   For file picker default path, we return /storage/emulated/0 if accessible,
     *   otherwise app-specific external files dir.
     * - Older: Returns Environment.getExternalStorageDirectory()
     */
    fun getPrimaryExternalStorageDirectory(context: Context): File {
        return if (isAtLeast(Build.VERSION_CODES.Q)) {
            // Android 10+ scoped storage: try primary external storage root
            // This is still readable via SAF / file picker, but direct access is limited.
            // Fall back to app-specific dir if primary is not accessible.
            val primary = Environment.getExternalStorageDirectory()
            if (primary.exists() && primary.canRead()) {
                primary
            } else {
                context.getExternalFilesDir(null) ?: primary
            }
        } else {
            @Suppress("DEPRECATION")
            Environment.getExternalStorageDirectory()
        }
    }

    /**
     * Returns screenshot directory in a scoped-storage-safe way.
     * - Android 10+ (API 29+): Uses MediaStore Pictures via getExternalFilesDir
     *   or public Pictures if accessible. mpv writes screenshots here.
     * - Older: Uses Environment.getExternalStoragePublicDirectory(Pictures)
     */
    fun getScreenshotDirectory(context: Context): File {
        return if (isAtLeast(Build.VERSION_CODES.Q)) {
            // Android 10+ scoped storage: prefer app-specific external Pictures
            // to avoid needing WRITE_EXTERNAL_STORAGE permission.
            // Fall back to public Pictures if available.
            val appPictures = context.getExternalFilesDir(Environment.DIRECTORY_PICTURES)
            if (appPictures != null && appPictures.exists()) {
                appPictures
            } else {
                @Suppress("DEPRECATION")
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES)
            }
        } else {
            @Suppress("DEPRECATION")
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES)
        }
    }

    /**
     * Checks if app has all-files access (MANAGE_EXTERNAL_STORAGE).
     * Only relevant for `allstorage` flavor on Android 11+.
     */
    fun hasAllFilesAccess(): Boolean {
        if (!isAtLeast(Build.VERSION_CODES.R)) return true
        return Environment.isExternalStorageManager()
    }

    // ===== Predictive Back (Android 13+) =====

    /**
     * Predictive back is enabled via manifest:
     * android:enableOnBackInvokedCallback="true"
     * No code needed, but this helper documents the requirement.
     * Activities using OnBackPressedDispatcher automatically support it.
     */
    fun isPredictiveBackEnabled(): Boolean = isAndroid13OrHigher()

    // ===== Splash Screen (Android 12+) =====

    /**
     * Splash screen is handled by AndroidX SplashScreen API via theme.
     * Our AppTheme extends Theme.AppCompat / Material3 which works on all versions.
     * On Android 12+, system splash is shown automatically if theme is correct.
     * No extra code needed.
     */
    fun supportsSplashScreen(): Boolean = isAndroid12OrHigher()

    // ===== Foreground Service (Android 14+) =====

    /**
     * Returns foreground service type for media playback.
     * Android 14+ requires explicit type declaration in manifest + runtime.
     */
    fun getForegroundServiceType(): Int {
        return if (isAtLeast(Build.VERSION_CODES.Q)) {
            android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
        } else {
            0
        }
    }

    // ===== Constants =====

    const val REQUEST_POST_NOTIFICATIONS = 1002
}
