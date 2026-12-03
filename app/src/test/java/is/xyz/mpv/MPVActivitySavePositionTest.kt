package `is`.xyz.mpv

import android.content.Intent
import android.net.Uri
import android.preference.PreferenceManager.getDefaultSharedPreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.android.controller.ActivityController
import org.robolectric.util.ReflectionHelpers

/**
 * Tests save-on-quit settings and command ordering through the activity lifecycle.
 * Native mpv calls are replaced so the tests can run without native libraries.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], shadows = [ShadowMPVLib::class])
class MPVActivitySavePositionTest {
    private lateinit var activity: MPVActivity
    private lateinit var controller: ActivityController<MPVActivity>

    @Before
    fun setUp() {
        ShadowMPVLib.reset()
        val application = RuntimeEnvironment.getApplication()
        getDefaultSharedPreferences(application).edit().clear().commit()
        val intent = Intent(application, MPVActivity::class.java).apply {
            action = Intent.ACTION_VIEW
            data = Uri.parse("file:///videos/test.mkv")
        }
        controller = Robolectric.buildActivity(MPVActivity::class.java, intent)
            .create().start().resume()
        activity = controller.get()
        // Ignore player initialization; assertions cover only the quit/pause event.
        ShadowMPVLib.reset()
    }

    private fun readSettings() {
        ReflectionHelpers.callInstanceMethod<Void>(activity, "readSettings")
    }

    private fun setSaveOnQuit(enabled: Boolean) {
        getDefaultSharedPreferences(activity).edit()
            .putBoolean("save_position", enabled)
            .commit()
        readSettings()
    }

    private fun pauseActivity() {
        controller.pause()
    }

    private fun quit() {
        activity.finish()
        pauseActivity()
    }

    @Test
    fun `save on quit defaults to off`() {
        readSettings()
        quit()
        assertEquals(listOf(listOf("stop")), ShadowMPVLib.commands)
        assertEquals(emptyList<String>(), ShadowMPVLib.booleanProperties)
    }

    @Test
    fun `disabled setting does not query EOF or save position`() {
        setSaveOnQuit(false)
        quit()
        assertEquals(listOf(listOf("stop")), ShadowMPVLib.commands)
        assertEquals(emptyList<String>(), ShadowMPVLib.booleanProperties)
    }

    @Test
    fun `enabled setting saves the current position before stopping playback`() {
        setSaveOnQuit(true)
        quit()
        assertEquals(
            listOf("get:eof-reached", "command:write-watch-later-config", "command:stop"),
            ShadowMPVLib.calls
        )
        assertEquals(
            listOf(listOf("write-watch-later-config"), listOf("stop")),
            ShadowMPVLib.commands
        )
    }

    @Test
    fun `EOF prevents saving on quit`() {
        setSaveOnQuit(true)
        ShadowMPVLib.eof = true
        quit()
        assertEquals(listOf("eof-reached"), ShadowMPVLib.booleanProperties)
        assertEquals(listOf(listOf("stop")), ShadowMPVLib.commands)
    }

    @Test
    fun `unavailable EOF property prevents saving on quit`() {
        setSaveOnQuit(true)
        ShadowMPVLib.eof = null
        quit()
        assertEquals(listOf("eof-reached"), ShadowMPVLib.booleanProperties)
        assertEquals(listOf(listOf("stop")), ShadowMPVLib.commands)
    }

    @Test
    fun `enabling the preference takes effect when settings are read`() {
        setSaveOnQuit(false)
        setSaveOnQuit(true)
        quit()
        assertEquals(
            listOf(listOf("write-watch-later-config"), listOf("stop")),
            ShadowMPVLib.commands
        )
    }

    @Test
    fun `disabling the preference takes effect when settings are read`() {
        setSaveOnQuit(true)
        setSaveOnQuit(false)
        quit()
        assertEquals(listOf(listOf("stop")), ShadowMPVLib.commands)
        assertEquals(emptyList<String>(), ShadowMPVLib.booleanProperties)
    }

    @Test
    fun `switching apps does not trigger save on quit`() {
        setSaveOnQuit(true)
        pauseActivity()
        assertFalse(ShadowMPVLib.commands.any { it.firstOrNull() == "write-watch-later-config" })
    }

    @Test
    fun `background playback does not save or stop playback`() {
        getDefaultSharedPreferences(activity).edit()
            .putString("background_play", "always")
            .commit()
        setSaveOnQuit(true)
        pauseActivity()
        assertFalse(activity.isFinishing)
        assertEquals(emptyList<List<String>>(), ShadowMPVLib.commands)
        assertEquals(emptyList<String>(), ShadowMPVLib.booleanProperties)
        assertEquals(emptyList<Pair<String, Boolean>>(), ShadowMPVLib.booleanAssignments)
    }
}
