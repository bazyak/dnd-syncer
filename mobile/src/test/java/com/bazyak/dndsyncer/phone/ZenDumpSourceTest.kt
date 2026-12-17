package com.bazyak.dndsyncer.phone

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ZenDumpSourceTest {

    @Test
    fun readsModesFromContextualServiceAfterRefactor() {
        val config = config("STATE_TRUE")
        val result = ZenDumpSource.read { command ->
            when (command) {
                "dumpsys contextual_mode" -> dump(config)
                else -> error("Notification dump has no Zen config after the refactor")
            }
        }
        assertEquals(config, result)
    }

    @Test
    fun usesNotificationServiceOnOlderFirmware() {
        val config = config("STATE_FALSE")
        val result = ZenDumpSource.read { command ->
            when (command) {
                "dumpsys contextual_mode" -> "Can't find service: contextual_mode"
                "dumpsys notification" -> dump(config)
                else -> error(command)
            }
        }
        assertEquals(config, result)
    }

    @Test
    fun ignoresInactiveContextualServiceWhenFlagIsOff() {
        val config = config("STATE_TRUE")
        assertEquals(config, ZenDumpSource.read { command ->
            if (command == "dumpsys contextual_mode") "User states:\n" else dump(config)
        })
    }

    @Test
    fun historyAndOtherUsersCannotOverwriteCurrentRules() {
        val current = config("STATE_FALSE")
        val withHistory = """
            mConfigs[u=10]=ZenModeConfig[user=10
            manualRule=ZenRule[id=MANUAL_RULE,state=STATE_TRUE]
        """.trimIndent() + "\n" + dump(current) + """

              Zen Log:
                config: ZenModeConfig[user=0
            manualRule=ZenRule[id=MANUAL_RULE,state=STATE_TRUE]
        """.trimIndent()
        assertEquals(current, ZenDumpSource.currentConfig(withHistory))
    }

    @Test
    fun unreadableOrUnsupportedDumpIsNotAnOffState() {
        assertNull(ZenDumpSource.read { null })
        assertNull(ZenDumpSource.read { "Permission Denial" })
        assertNull(ZenDumpSource.read { "Current Notification Manager state:\n" })
        assertNull(ZenDumpSource.currentConfig("    mConfig=ZenModeConfig[user=0\n"))
    }

    @Test
    fun acceptsOffStateWithNoAutomaticRules() {
        val config = "    mConfig=ZenModeConfig[user=0\nautomaticRules={},\nmanualRule=null]"
        assertEquals(config, ZenDumpSource.currentConfig(dump(config)))
    }

    private fun config(state: String) = """
        |    mConfig=ZenModeConfig[user=0
        |automaticRules={
        |ZenRule[id=bedtime,state=$state,enabled=TRUE,conditionOverride=OVERRIDE_NONE,type=3]},
        |manualRule=ZenRule[id=MANUAL_RULE,state=$state,zenMode=ZEN_MODE_IMPORTANT_INTERRUPTIONS],
        |deletedRules={}]
    """.trimMargin()

    private fun dump(config: String) = "Zen Mode:\n$config\n    mSuppressedEffects=0\n"
}
