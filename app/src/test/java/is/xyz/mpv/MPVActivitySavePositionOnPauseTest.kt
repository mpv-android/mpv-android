package `is`.xyz.mpv

import android.content.Intent
import android.net.Uri
import android.preference.PreferenceManager.getDefaultSharedPreferences
import android.support.v4.media.session.MediaSessionCompat
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.util.ReflectionHelpers

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], shadows = [ShadowMPVLib::class])
class MPVActivitySavePositionOnPauseTest {
    private lateinit var controller: ActivityController<MPVActivity>
    private lateinit var activity: MPVActivity
    private var activityPaused = false

    @Before
    fun setUp() {
        ShadowMPVLib.reset()
        val application = RuntimeEnvironment.getApplication()
        getDefaultSharedPreferences(application).edit().clear().commit()
        val intent = Intent(application, MPVActivity::class.java).apply {
            action = Intent.ACTION_VIEW
            data = Uri.parse("file:///videos/first.mkv")
        }
        controller = Robolectric.buildActivity(MPVActivity::class.java, intent)
            .create().start().resume()
        activity = controller.get()
        ShadowMPVLib.reset()
        ShadowMPVLib.stringProperties["path"] = "/videos/first.mkv"
    }

    @After
    fun tearDown() {
        if (!activityPaused) {
            activity.finish()
            controller.pause()
        }
        controller.stop().destroy()
    }

    private fun setSettings(
        saveOnPause: Boolean,
        saveOnQuit: Boolean = false,
        backgroundPlayback: Boolean = false
    ) {
        getDefaultSharedPreferences(activity).edit()
            .putBoolean("save_position_on_pause", saveOnPause)
            .putBoolean("save_position", saveOnQuit)
            .putString("background_play", if (backgroundPlayback) "always" else "never")
            .commit()
        ReflectionHelpers.callInstanceMethod<Void>(activity, "readSettings")
    }

    private fun pausePlayback() {
        activity.eventProperty("pause", false)
        activity.eventProperty("pause", true)
    }

    private fun pauseActivity() {
        controller.pause()
        activityPaused = true
    }

    private fun quit() {
        activity.finish()
        pauseActivity()
    }

    private fun endPlayback() {
        activity.event(MPVLib.MpvEvent.MPV_EVENT_END_FILE)
    }

    private fun assertWrites() {
        assertEquals(listOf(listOf("write-watch-later-config")), ShadowMPVLib.commands)
    }

    @Test
    fun `save on pause defaults to off`() {
        pausePlayback()
        endPlayback()
        assertTrue(ShadowMPVLib.commands.isEmpty())
        assertTrue(ShadowMPVLib.booleanProperties.isEmpty())
    }

    @Test
    fun `pause saving does not enable save on quit`() {
        setSettings(saveOnPause = true)
        pausePlayback()
        quit()
        assertEquals(
            listOf(listOf("write-watch-later-config"), listOf("stop")),
            ShadowMPVLib.commands
        )
    }

    @Test
    fun `quit saving does not enable save on pause`() {
        setSettings(saveOnPause = false, saveOnQuit = true)
        pausePlayback()
        assertTrue(ShadowMPVLib.commands.isEmpty())
        quit()
        assertEquals(
            listOf(listOf("write-watch-later-config"), listOf("stop")),
            ShadowMPVLib.commands
        )
    }

    @Test
    fun `both settings save on their respective events`() {
        setSettings(saveOnPause = true, saveOnQuit = true)
        pausePlayback()
        quit()
        assertEquals(
            listOf(
                listOf("write-watch-later-config"),
                listOf("write-watch-later-config"),
                listOf("stop")
            ),
            ShadowMPVLib.commands
        )
    }

    @Test
    fun `initial paused notification does not save`() {
        setSettings(saveOnPause = true)
        activity.eventProperty("pause", true)
        assertTrue(ShadowMPVLib.commands.isEmpty())
    }

    @Test
    fun `initial playing notification does not save`() {
        setSettings(saveOnPause = true)
        activity.eventProperty("pause", false)
        assertTrue(ShadowMPVLib.commands.isEmpty())
    }

    @Test
    fun `repeated paused notifications do not save again`() {
        setSettings(saveOnPause = true)
        pausePlayback()
        activity.eventProperty("pause", true)
        activity.eventProperty("pause", true)
        assertWrites()
    }

    @Test
    fun `resuming playback deletes the pause checkpoint`() {
        setSettings(saveOnPause = true)
        pausePlayback()
        activity.eventProperty("pause", false)
        assertEquals(
            listOf(
                listOf("write-watch-later-config"),
                listOf("delete-watch-later-config", "/videos/first.mkv")
            ),
            ShadowMPVLib.commands
        )
    }

    @Test
    fun `each subsequent pause updates the checkpoint`() {
        setSettings(saveOnPause = true)
        pausePlayback()
        pausePlayback()
        assertEquals(
            listOf(
                listOf("write-watch-later-config"),
                listOf("delete-watch-later-config", "/videos/first.mkv"),
                listOf("write-watch-later-config")
            ),
            ShadowMPVLib.commands
        )
    }

    @Test
    fun `enabling the preference takes effect when settings are read`() {
        pausePlayback()
        setSettings(saveOnPause = true)
        pausePlayback()
        assertWrites()
    }

    @Test
    fun `disabling the preference prevents new saves but still cleans up on resume`() {
        setSettings(saveOnPause = true)
        pausePlayback()
        setSettings(saveOnPause = false)
        pausePlayback()
        assertEquals(
            listOf(
                listOf("write-watch-later-config"),
                listOf("delete-watch-later-config", "/videos/first.mkv")
            ),
            ShadowMPVLib.commands
        )
    }

    @Test
    fun `pausing at EOF does not save`() {
        setSettings(saveOnPause = true)
        ShadowMPVLib.eof = true
        pausePlayback()
        endPlayback()
        assertTrue(ShadowMPVLib.commands.isEmpty())
    }

    @Test
    fun `unavailable EOF property prevents saving on pause`() {
        setSettings(saveOnPause = true)
        ShadowMPVLib.eof = null
        pausePlayback()
        assertTrue(ShadowMPVLib.commands.isEmpty())
    }

    @Test
    fun `missing path does not write or delete a pause checkpoint`() {
        setSettings(saveOnPause = true)
        ShadowMPVLib.stringProperties["path"] = null
        pausePlayback()
        endPlayback()
        assertTrue(ShadowMPVLib.commands.isEmpty())
    }

    @Test
    fun `resume cleanup uses the path captured when pausing`() {
        setSettings(saveOnPause = true)
        pausePlayback()
        ShadowMPVLib.stringProperties["path"] = "/videos/second.mkv"
        activity.eventProperty("pause", false)
        assertEquals(
            listOf(
                listOf("write-watch-later-config"),
                listOf("delete-watch-later-config", "/videos/first.mkv")
            ),
            ShadowMPVLib.commands
        )
    }

    @Test
    fun `resuming without a pause checkpoint does not delete anything`() {
        setSettings(saveOnPause = true)
        activity.eventProperty("pause", true)
        activity.eventProperty("pause", false)
        assertTrue(ShadowMPVLib.commands.isEmpty())
    }

    @Test
    fun `ending playback retains the checkpoint and clears resume tracking`() {
        setSettings(saveOnPause = true)
        pausePlayback()
        endPlayback()
        ShadowMPVLib.stringProperties["path"] = "/videos/second.mkv"
        activity.eventProperty("pause", false)
        assertWrites()
    }

    @Test
    fun `repeated resume notifications delete the checkpoint only once`() {
        setSettings(saveOnPause = true)
        pausePlayback()
        activity.eventProperty("pause", false)
        activity.eventProperty("pause", false)
        assertEquals(2, ShadowMPVLib.commands.size)
    }

    @Test
    fun `a late resume notification does not delete a quit checkpoint`() {
        setSettings(saveOnPause = true, saveOnQuit = true)
        pausePlayback()
        quit()
        activity.eventProperty("pause", false)
        assertEquals(
            listOf(
                listOf("write-watch-later-config"),
                listOf("write-watch-later-config"),
                listOf("stop")
            ),
            ShadowMPVLib.commands
        )
    }

    @Test
    fun `finishing prevents resume cleanup before quit-time saving`() {
        setSettings(saveOnPause = true, saveOnQuit = true)
        pausePlayback()
        activity.finish()
        activity.eventProperty("pause", false)
        pauseActivity()
        assertEquals(
            listOf(
                listOf("write-watch-later-config"),
                listOf("write-watch-later-config"),
                listOf("stop")
            ),
            ShadowMPVLib.commands
        )
    }

    @Test
    fun `shutdown notifications do not create another pause checkpoint`() {
        setSettings(saveOnPause = true)
        activity.eventProperty("pause", false)
        activity.finish()
        activity.eventProperty("pause", true)
        pauseActivity()
        assertEquals(listOf(listOf("stop")), ShadowMPVLib.commands)
    }

    @Test
    fun `resume cleanup does not affect quit saving after playback continues`() {
        setSettings(saveOnPause = true, saveOnQuit = true)
        pausePlayback()
        activity.eventProperty("pause", false)
        quit()
        assertEquals(
            listOf(
                listOf("write-watch-later-config"),
                listOf("delete-watch-later-config", "/videos/first.mkv"),
                listOf("write-watch-later-config"),
                listOf("stop")
            ),
            ShadowMPVLib.commands
        )
    }

    @Test
    fun `a later file can save and clean up its own checkpoint`() {
        setSettings(saveOnPause = true)
        pausePlayback()
        endPlayback()
        ShadowMPVLib.stringProperties["path"] = "/videos/second.mkv"
        pausePlayback()
        activity.eventProperty("pause", false)
        assertEquals(
            listOf(
                listOf("write-watch-later-config"),
                listOf("write-watch-later-config"),
                listOf("delete-watch-later-config", "/videos/second.mkv")
            ),
            ShadowMPVLib.commands
        )
    }

    @Test
    fun `a checkpoint is retained while playback remains paused`() {
        setSettings(saveOnPause = true)
        pausePlayback()
        activity.eventProperty("pause", true)
        assertWrites()
    }

    @Test
    fun `buffering alone does not save a pause checkpoint`() {
        setSettings(saveOnPause = true)
        activity.eventProperty("paused-for-cache", true)
        assertTrue(ShadowMPVLib.commands.isEmpty())
    }

    @Test
    fun `notification pause saves while the activity is in the background`() {
        setSettings(saveOnPause = true, backgroundPlayback = true)
        activity.eventProperty("pause", false)
        pauseActivity()
        NotificationButtonReceiver().onReceive(activity, Intent("is.xyz.mpv.PLAY_PAUSE"))
        // libmpv reports the resulting property change on its event thread.
        activity.eventProperty("pause", true)
        assertEquals(
            listOf(listOf("cycle", "pause"), listOf("write-watch-later-config")),
            ShadowMPVLib.commands
        )
    }

    @Test
    fun `media session pause saves while the activity is in the background`() {
        setSettings(saveOnPause = true, backgroundPlayback = true)
        activity.eventProperty("pause", false)
        pauseActivity()
        val callback = ReflectionHelpers.getField<MediaSessionCompat.Callback>(
            activity, "mediaSessionCallback"
        )
        callback.onPause()
        activity.eventProperty("pause", true)
        assertEquals(listOf("pause" to true), ShadowMPVLib.booleanAssignments)
        assertWrites()
    }

    @Test
    fun `media session resume cleans up while the activity is in the background`() {
        setSettings(saveOnPause = true, backgroundPlayback = true)
        activity.eventProperty("pause", false)
        pauseActivity()
        val callback = ReflectionHelpers.getField<MediaSessionCompat.Callback>(
            activity, "mediaSessionCallback"
        )
        callback.onPause()
        activity.eventProperty("pause", true)
        callback.onPlay()
        activity.eventProperty("pause", false)
        assertEquals(listOf("pause" to true, "pause" to false), ShadowMPVLib.booleanAssignments)
        assertEquals(
            listOf(
                listOf("write-watch-later-config"),
                listOf("delete-watch-later-config", "/videos/first.mkv")
            ),
            ShadowMPVLib.commands
        )
    }

    @Test
    fun `automatic pause when switching apps saves when enabled`() {
        setSettings(saveOnPause = true)
        activity.eventProperty("pause", false)
        pauseActivity()
        activity.eventProperty("pause", true)
        assertWrites()
    }

    @Test
    fun `network checkpoint cleanup uses the original URL`() {
        setSettings(saveOnPause = true)
        val url = "https://example.com/video.mp4?token=abc"
        ShadowMPVLib.stringProperties["path"] = url
        pausePlayback()
        activity.eventProperty("pause", false)
        assertEquals(listOf("delete-watch-later-config", url), ShadowMPVLib.commands.last())
    }
}
