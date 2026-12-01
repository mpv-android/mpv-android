package `is`.xyz.mpv

import android.os.Bundle
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.color.DynamicColors

class MainActivity : AppCompatActivity(R.layout.activity_main) {

    // Android 13+ notification permission launcher
    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { /* granted or denied - background playback will still work, notification may be hidden */ }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Edge-to-edge for Android 15+ enforcement (works on all versions via AndroidX)
        Compat.setupEdgeToEdge(this)

        // Material You dynamic colors (Android 12+), respects user preference
        if (Compat.getDefaultSharedPreferences(this).getBoolean("material_you_theming", false)) {
            DynamicColors.applyToActivityIfAvailable(this)
        }

        // Request notification permission on Android 13+ for background playback notification
        if (Compat.isAndroid13OrHigher() && !Compat.hasNotificationPermission(this)) {
            notificationPermissionLauncher.launch(android.Manifest.permission.POST_NOTIFICATIONS)
        }

        supportActionBar?.setTitle(R.string.mpv_activity)

        // The original plan was to have the file/doc picker live as fragments
        // under here but that requires refactoring I'm really not willing to figure out now.
        // ~sfan5, 2022-06-30

        if (savedInstanceState == null) {
            with (supportFragmentManager.beginTransaction()) {
                setReorderingAllowed(true)
                add(R.id.fragment_container_view, MainScreenFragment())
                commit()
            }
        }
    }
}
