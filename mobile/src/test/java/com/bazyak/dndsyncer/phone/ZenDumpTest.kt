package com.bazyak.dndsyncer.phone

import com.bazyak.dndsyncer.core.ModeState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ZenDumpTest {

    @Test
    fun manualDndCanTurnOnAndOffWithEitherManualRuleId() {
        for (id in listOf("MANUAL_RULE", "null")) {
            val on = read(manual = manual(id, true))
            assertEquals(ModeState(true, false), on.modes())
            assertEquals(SyncFilter.MANUAL, on.activeDndRules.single().id)
            assertEquals(ModeState(false, false), read(manual = manual(id, false)).modes())
        }
    }

    @Test
    fun bedtimeCanBeOverriddenInEitherDirectionWithoutChangingManualDnd() {
        val on = read(bedtime(false, "OVERRIDE_ACTIVATE"))
        assertEquals(ModeState(false, true), on.modes())
        assertEquals("sleep", on.bedtimeRuleId)
        assertEquals("condition://wellbeing/winddown", on.bedtimeConditionId)
        assertEquals(ModeState(false, false), read(bedtime(true, "OVERRIDE_DEACTIVATE")).modes())
        assertEquals(ModeState(true, true), read(bedtime(true), manual("MANUAL_RULE", true)).modes())
    }

    @Test
    fun disabledRuleAndDeletedRulesDoNotActivateModes() {
        val disabled = bedtime(true).replace("enabled=TRUE", "enabled=FALSE")
        assertEquals(ModeState(false, false), read(disabled, deleted = bedtime(true)).modes())
    }

    @Test
    fun unsupportedManualRuleIsNotInterpretedAsOff() {
        assertNull(ZenDump.parse(config("", "manualRule=ZenRule[unknown]"), app, SyncFilter::byDefault))
    }

    @Test
    fun cleanupOnlyTargetsTheSyncersOwnImplicitRule() {
        val other = bedtime(true).replace("id=sleep", "id=implicit_other")
        val own = other.replace("implicit_other", "implicit_$app")
        assertNull(read(other).implicitRuleId)
        assertEquals("implicit_$app", read("$own,\n$other").implicitRuleId)
    }

    private val app = "com.bazyak.dndsyncer"

    private fun read(
        auto: String = "",
        manual: String = manual("MANUAL_RULE", false),
        deleted: String = "",
    ): ZenDump.State {
        val dump = "    mConfig=" + config(auto, manual, deleted) + "\n    mSuppressedEffects=0\n"
        val current = requireNotNull(ZenDumpSource.currentConfig(dump))
        return requireNotNull(ZenDump.parse(current, app, SyncFilter::byDefault))
    }

    private fun ZenDump.State.modes() = ModeState(dnd, night)

    private fun config(auto: String, manual: String, deleted: String = "") =
        "ZenModeConfig[user=0\nautomaticRules={\n$auto},\n$manual,\ndeletedRules={\n$deleted}]"

    private fun manual(id: String, on: Boolean) =
        "manualRule=ZenRule[id=$id,state=STATE_${if (on) "TRUE" else "FALSE"},enabled=TRUE," +
            "conditionOverride=OVERRIDE_NONE,name=null,zenMode=ZEN_MODE_" +
            "${if (on) "IMPORTANT_INTERRUPTIONS" else "OFF"},conditionId=,pkg=android,type=0]"

    private fun bedtime(on: Boolean, override: String = "OVERRIDE_NONE") =
        "ZenRule[id=sleep,state=STATE_${if (on) "TRUE" else "FALSE"},enabled=TRUE," +
            "conditionOverride=$override,name=Ночной режим,zenMode=ZEN_MODE_IMPORTANT_INTERRUPTIONS," +
            "conditionId=condition://wellbeing/winddown,pkg=com.google.android.apps.wellbeing,type=3]"
}
