# Android Compatibility Guide

mpv-android is designed to work on **all Android versions from API 23 (Android 6.0) to API 36 (Android 16)** and future releases.

## Supported Versions

| Android Version | API Level | Status | Notes |
|-----------------|-----------|--------|-------|
| Android 6.0 | 23 | ✅ Supported (minSdk) | Baseline |
| Android 7.0 | 24 | ✅ Supported | Multi-window, file picker |
| Android 8.0 | 26 | ✅ Supported | Notification channels, PiP |
| Android 9.0 | 28 | ✅ Supported | Cutout, gesture nav |
| Android 10 | 29 | ✅ Supported | Scoped storage, dark theme |
| Android 11 | 30 | ✅ Supported | Scoped storage enforced, `allstorage` flavor |
| Android 12 | 31 | ✅ Supported | Splash screen, PendingIntent mutability, backup rules |
| Android 13 | 33 | ✅ Supported | POST_NOTIFICATIONS, per-app language, predictive back, themed icons |
| Android 14 | 34 | ✅ Supported | Foreground service types, photo picker, per-app language |
| Android 15 | 35 | ✅ Supported | **Edge-to-edge enforced**, predictive back, 16KB page size |
| Android 16 | 36 | ✅ Supported (targetSdk) | Live updates, predictive back, edge-to-edge |

## Compatibility Features Implemented

### 1. Edge-to-Edge (Android 15+ Enforcement)
- **Problem**: Android 15 enforces edge-to-edge; deprecated `windowTranslucentStatus/Navigation` are ignored.
- **Solution**: 
  - Removed deprecated translucent attributes from `styles.xml`
  - Added transparent status/navigation bars via `android:statusBarColor` / `android:navigationBarColor`
  - Added `Compat.setupEdgeToEdge()` using `androidx.activity.enableEdgeToEdge()` in all activities
  - `WindowCompat.setDecorFitsSystemWindows(window, false)` for immersive mode

### 2. Notification Permission (Android 13+)
- **Problem**: Android 13 requires runtime `POST_NOTIFICATIONS` permission; without it, background playback notification is hidden.
- **Solution**:
  - Added `<uses-permission android:name="android.permission.POST_NOTIFICATIONS" />` to manifest
  - Added runtime request via `ActivityResultContracts.RequestPermission()` in `MainActivity` and `MPVActivity`
  - Graceful handling in `BackgroundPlaybackService` (try/catch `SecurityException`)

### 3. Predictive Back (Android 13+)
- **Problem**: Android 13+ predictive back animations require opt-in.
- **Solution**: Added `android:enableOnBackInvokedCallback="true"` to `<application>` in manifest. Activities using `OnBackPressedDispatcher` automatically support it.

### 4. Backup Rules (Android 12+)
- **Problem**: Android 12+ requires `dataExtractionRules` and `fullBackupContent` for cloud backup.
- **Solution**: Created `res/xml/backup_rules.xml` and `res/xml/data_extraction_rules.xml` including SharedPreferences and mpv config files, excluding cache.

### 5. Scoped Storage (Android 10+)
- **Problem**: `Environment.getExternalStorageDirectory()` and `getExternalStoragePublicDirectory()` are deprecated and restricted on Android 10+.
- **Solution**: Added `Compat.getPrimaryExternalStorageDirectory()` and `Compat.getScreenshotDirectory()` using `getExternalFilesDir()` on Android 10+ with fallback to legacy APIs on older versions.

### 6. Deprecated APIs Replaced
| Deprecated API | Replacement | Files Updated |
|----------------|-------------|---------------|
| `android.preference.PreferenceManager` | `androidx.preference.PreferenceManager` | MPVActivity, MPVView, FilePickerActivity, MainScreenFragment |
| `startActivityForResult` / `onActivityResult` | `ActivityResultLauncher` | MPVActivity |
| `Environment.getExternalStorage*` | `Compat` helpers | MPVView, FilePickerActivity |

### 7. Foreground Service Types (Android 14+)
- **Problem**: Android 14 requires explicit `foregroundServiceType` in manifest and runtime.
- **Solution**: Already declared `android:foregroundServiceType="mediaPlayback"` in manifest; added `Compat.getForegroundServiceType()` for runtime. Handles `ForegroundServiceStartNotAllowedException` on Android 12+.

### 8. Per-App Language (Android 13+)
- **Problem**: Android 13+ per-app language requires `localeConfig`.
- **Solution**: Already present (`android:localeConfig="@xml/locales_config"` with 16 locales (incl. Arabic)). No change needed.

### 9. Splash Screen (Android 12+)
- **Problem**: Android 12+ shows system splash screen.
- **Solution**: Added `android:windowSplashScreenBackground` to `AppTheme`. Works on all versions via AppCompat.

### 10. PendingIntent Mutability (Android 12+)
- **Problem**: Android 12+ requires explicit mutability flag for `PendingIntent`.
- **Solution**: Already correct via `PendingIntentCompat` with `mutable=false` (immutable) in `BackgroundPlaybackService` and `NotificationButtonReceiver`.

## Central Helper: `Compat.kt`

All version-specific logic is centralized in `app/src/main/java/is/xyz/mpv/Compat.kt`:

```kotlin
object Compat {
    fun isAtLeast(version: Int): Boolean
    fun isAndroid13OrHigher(): Boolean
    fun isAndroid15OrHigher(): Boolean
    fun getDefaultSharedPreferences(context: Context): SharedPreferences
    fun setupEdgeToEdge(activity: ComponentActivity)
    fun hasNotificationPermission(context: Context): Boolean
    fun requestNotificationPermissionIfNeeded(activity: Activity): Boolean
    fun getPrimaryExternalStorageDirectory(context: Context): File
    fun getScreenshotDirectory(context: Context): File
    fun hasAllFilesAccess(): Boolean
    fun getForegroundServiceType(): Int
}
```

## Build Configuration

- `compileSdk = 36`, `targetSdk = 36`, `minSdk = 23` — covers Android 6.0 through 16
- Java/Kotlin 17 for all versions
- `android.nonTransitiveRClass=true`, `android.nonFinalResIds=true` for AGP 9.x
- Lint configured to not abort on deprecated warnings (handled via Compat)

## Testing Checklist

- [ ] Android 6.0 (API 23) emulator: app installs, plays video, file picker works
- [ ] Android 10 (API 29): scoped storage, screenshot dir, dark theme
- [ ] Android 12 (API 31): splash screen, backup/restore, PendingIntent
- [ ] Android 13 (API 33): notification permission dialog, per-app language, predictive back
- [ ] Android 14 (API 34): foreground service type, photo picker
- [ ] Android 15 (API 35): edge-to-edge (content draws behind status/nav bars), predictive back
- [ ] Android 16 (API 36): targetSdk behavior, live updates

## Native Libraries Note (16KB Page Size)

Android 15+ devices with 16KB page size require native `.so` files built with 16KB alignment.
The `buildscripts/` (ffmpeg, mpv, libplacebo) must be rebuilt with NDK r27+ and `-Wl,-z,max-page-size=16384` for full 16KB support. This is a build-time concern, not app code.

## Future Versions

When Android 17 (API 37) is released:
1. Bump `compileSdk`/`targetSdk` to 37
2. Add `isAndroid17OrHigher()` to `Compat.kt`
3. Check release notes for new enforcement (e.g., edge-to-edge already handled)
4. Update this document
