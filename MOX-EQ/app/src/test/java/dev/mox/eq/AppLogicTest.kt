package dev.mox.eq

import dev.mox.eq.core.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Library, profile, automation and backup behaviour against the real stores (Robolectric provides the Android runtime). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AppLogicTest {
    private fun preset(name: String) = PresetStore.list.first { it.name == name }

    @Test fun presetLibraryLifecycle() {
        AudioState.applyPreset(preset("Rock")); AudioState.setBand(0, 9f)
        assertTrue(AudioState.edited)
        val p = PresetStore.saveCurrent("Mine")
        assertFalse(AudioState.edited); assertEquals(9f, p.config.gains[0], 0f)
        assertEquals("Mine 2", PresetStore.saveCurrent("Mine").name)                 // names stay unique
        PresetStore.rename(p.id, "Renamed"); assertEquals("Renamed", PresetStore.find(p.id)!!.name)
        PresetStore.toggleFavorite(p.id); assertTrue(PresetStore.find(p.id)!!.favorite)
        val d = PresetStore.duplicate(p.id)!!; assertEquals("Renamed copy", d.name)
        PresetStore.init()                                                            // reload from disk
        assertEquals("Renamed", PresetStore.find(p.id)!!.name); assertTrue(PresetStore.find(p.id)!!.favorite)
        PresetStore.delete(p.id); assertNull(PresetStore.find(p.id))
        PresetStore.delete("builtin:rock"); assertNotNull(PresetStore.find("builtin:rock"))   // built-ins cannot be deleted
        val before = PresetStore.list.size
        assertNotNull(PresetStore.import("garbage").error); assertEquals(before, PresetStore.list.size)
    }

    @Test fun builtInPresetKeepsTheBandLayoutAndStickySafetySettings() {
        AudioState.applyPreset(preset("Flat")); AudioState.setBandCount(31); AudioState.setFx("ceiling", -4f); AudioState.setFx("rev", 30f)
        AudioState.applyPreset(preset("MOX Deep"))
        assertEquals(31, AudioState.freqs.size); assertTrue(AudioState.gains[2] > 4f)
        assertEquals(-4f, AudioState.g("ceiling"), 0f)       // safety choice survives a preset change
        assertEquals(0f, AudioState.g("rev"), 0f)            // effects of the previous sound do not leak into the next preset
        assertEquals(3f, AudioState.g("sub"), 0f)
        AudioState.setBandCount(10)
    }

    @Test fun abComparisonKeepsTwoIndependentSettings() {
        AudioState.endCompare(); AudioState.applyPreset(preset("Flat"))
        AudioState.selectSlot(1); AudioState.selectSlot(2); AudioState.setBand(3, 6f)
        AudioState.selectSlot(1); assertEquals(0f, AudioState.gains[3], 0f)
        AudioState.selectSlot(2); assertEquals(6f, AudioState.gains[3], 0f)
        AudioState.endCompare(); assertEquals(0, AudioState.slot)
    }

    @Test fun deviceProfilesRememberTheirOwnSound() {
        val a = Profiles.create("Cans", 0, -1, ""); val b = Profiles.create("Buds", 3, -1, "")
        Profiles.select(a.id, true); AudioState.applyPreset(preset("Jazz")); AudioState.setBand(0, 7f)
        Profiles.select(b.id, true); Profiles.assignPreset(b.id, "builtin:vocal")
        assertEquals("Vocal", AudioState.presetName)
        Profiles.select(a.id, true)
        assertEquals(7f, AudioState.gains[0], 0f)            // the sound left on profile A came back
        Profiles.select(b.id, true); assertEquals("Vocal", AudioState.presetName)
        assertEquals(b.id, Profiles.matchFor(Output(2, "Buds", 8)).let { Profiles.bind(b.id, 2, "Buds"); Profiles.matchFor(Output(2, "Buds", 8))!!.id })
        Profiles.delete(a.id); Profiles.delete(b.id)
    }

    @Test fun automationRunsByPriorityAndRecordsHistory() {
        Automation.rules.clear(); Automation.history.clear()
        val top = Automation.create("Top").copy(trigger = Trigger.CHARGE_ON, actions = listOf(RuleAction(ActionType.PRESET, "builtin:pop", 0f)))
        val low = Automation.create("Low").copy(trigger = Trigger.CHARGE_ON, actions = listOf(RuleAction(ActionType.PRESET, "builtin:rock", 0f), RuleAction(ActionType.EFFECT, "width", 150f)))
        val off = Automation.create("Off").copy(enabled = false, trigger = Trigger.CHARGE_ON, actions = listOf(RuleAction(ActionType.POWER, "", 1f)))
        val bt = Automation.create("BT").copy(trigger = Trigger.BT_ON, arg = "sony", actions = listOf(RuleAction(ActionType.PRESET, "builtin:jazz", 0f)))
        listOf(top, low, off, bt).forEach { Automation.put(it) }
        assertEquals(2, Automation.fire(Trigger.CHARGE_ON))
        assertEquals("Pop", AudioState.presetName)           // rule 1 runs last and wins
        assertEquals(2, Automation.history.size); assertEquals("Top", Automation.history[0].rule)
        assertEquals(0, Automation.fire(Trigger.BT_ON, "JBL Flip")); assertEquals(1, Automation.fire(Trigger.BT_ON, "Sony WH-1000XM4"))
        assertEquals("Jazz", AudioState.presetName)
        Automation.run(Automation.create("Broken").copy(actions = listOf(RuleAction(ActionType.PRESET, "gone", 0f))))
        assertFalse(Automation.history[0].ok)
        Automation.rules.clear(); Automation.save()
    }

    @Test fun backupRestoresEverythingAndRejectsForeignFiles() {
        AudioState.applyPreset(preset("Flat")); AudioState.setBand(1, 5f)
        val mine = PresetStore.saveCurrent("Backup me")
        val prof = Profiles.create("Studio", 5, -1, ""); Profiles.assignPreset(prof.id, mine.id)
        val theme = Themes.put(Themes.builtins[2].copy(name = "My graphite", radius = 20f))
        val text = Backup.bundle().toString()
        PresetStore.delete(mine.id); Profiles.delete(prof.id); Themes.delete(theme.id)
        assertNotNull(Backup.restore("{\"format\":\"moxeq\",\"type\":\"preset\"}"))
        assertNotNull(Backup.restore("not json"))
        assertNull(PresetStore.find(mine.id))
        assertNull(Backup.restore(text))
        assertEquals("Backup me", PresetStore.find(mine.id)!!.name)
        assertEquals(mine.id, Profiles.list.first { it.name == "Studio" }.presetId)   // references survive the round trip
        assertTrue(Themes.custom.any { it.name == "My graphite" && it.radius == 20f })
        assertTrue(Backup.files.isNotEmpty())                                           // a safety backup was written before restoring
    }

    @Test fun safetyWarnings() {
        AudioState.applyPreset(preset("Flat")); AudioState.setFx("limiter", 1f); AudioState.setFx("boost", 0f)
        assertNull(AudioState.warning())
        AudioState.setFx("boost", 9f); assertNotNull(AudioState.warning())
        AudioState.setFx("boost", 0f); AudioState.setBand(5, 12f); AudioState.setFx("limiter", 0f); assertNotNull(AudioState.warning())
        AudioState.setFx("limiter", 1f); AudioState.tune()
        assertTrue(AudioState.peakDb() <= 0.5f); assertNull(AudioState.warning())
    }
}
