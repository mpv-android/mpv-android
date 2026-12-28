package `is`.xyz.mpv

import android.content.Context
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.util.ReflectionHelpers

/**
 * Replaces native I/O only, so activity tests do not need Android .so libraries.
 * Records commands and rejects unconfigured string-property reads.
 */
@Implements(value = MPVLib::class, isInAndroidSdk = false)
class ShadowMPVLib {
    @Implementation
    fun create(context: Context) {}

    @Implementation
    fun init() {}

    @Implementation
    fun destroy() {}

    @Implementation
    fun setOptionString(name: String, value: String): Int = 0

    @Implementation
    fun observeProperty(property: String, format: Int) {}

    @Implementation
    fun setPropertyInt(property: String, value: Int) {}

    @Implementation
    fun getPropertyDouble(property: String): Double? = null

    @Implementation
    fun getPropertyBoolean(property: String): Boolean? {
        booleanProperties.add(property)
        calls.add("get:$property")
        check(property == "eof-reached") { "Unexpected boolean property: $property" }
        return eof
    }

    @Implementation
    fun getPropertyString(property: String): String? {
        if (!stringProperties.containsKey(property))
            throw AssertionError("Unexpected string property: $property")
        return stringProperties[property]
    }

    @Implementation
    fun setPropertyBoolean(property: String, value: Boolean) {
        booleanAssignments.add(property to value)
    }

    @Implementation
    fun command(command: Array<out String>) {
        commands.add(command.toList())
        calls.add("command:${command.joinToString(" ")}")
    }

    companion object {
        var eof: Boolean? = false
        val stringProperties = mutableMapOf<String, String?>()
        val commands = mutableListOf<List<String>>()
        val booleanProperties = mutableListOf<String>()
        val booleanAssignments = mutableListOf<Pair<String, Boolean>>()
        val calls = mutableListOf<String>()

        @JvmStatic
        @Implementation
        fun __staticInitializer__() {
            // Skip System.loadLibrary, but keep the Kotlin object's instance.
            ReflectionHelpers.setStaticField(
                MPVLib::class.java, "INSTANCE",
                ReflectionHelpers.callConstructor(MPVLib::class.java)
            )
            ReflectionHelpers.setStaticField(
                MPVLib::class.java, "observers", mutableListOf<MPVLib.EventObserver>()
            )
            ReflectionHelpers.setStaticField(
                MPVLib::class.java, "log_observers", mutableListOf<MPVLib.LogObserver>()
            )
        }

        fun reset() {
            eof = false
            stringProperties.clear()
            commands.clear()
            booleanProperties.clear()
            booleanAssignments.clear()
            calls.clear()
        }
    }
}
