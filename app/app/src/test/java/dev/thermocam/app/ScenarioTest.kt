package dev.thermocam.app

import dev.thermocam.app.core.*
import dev.thermocam.app.ui.PRESETS
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ScenarioTest {
    private fun scenario(name: String) = PRESETS.first { it.name == name }

    @Test fun summaryOnlyMentionsWhatChanged() {
        val base = Settings()
        val after = scenario("Elétrica").apply(base)
        val text = describeChanges(base, after).joinToString("; ")
        println(text)
        assertTrue("alarme" in text && "pontos quentes ligados" in text && "contraste linear" in text)
        assertEquals(0.95, after.env.emissivity, 0.0); assertEquals(1.5, after.env.distanceM, 0.0)
        assertTrue(after.alarmHigh && after.alarmHighC == 60f)
    }

    @Test fun nothingLeftOverFromThePreviousScenario() {
        val electrical = scenario("Elétrica").apply(Settings())
        val house = scenario("Casa e umidade").apply(electrical)
        assertTrue(!house.alarmHigh && !house.alarmLow && !house.image.hotSpots)
        assertEquals(0.93, house.env.emissivity, 0.0); assertEquals(2.0, house.env.distanceM, 0.0)
        val people = scenario("Pessoas e animais").apply(house)
        assertEquals(0.98, people.env.emissivity, 0.0)
        val back = scenario("Geral").apply(people)
        assertEquals(ScaleMode.AUTO, back.image.scaleMode); assertEquals(0.95, back.env.emissivity, 0.0)
        // o que é da pessoa fica
        val mine = Settings(image = ImageOptions(factor = 4, markTolerance = 1.2f), env = Environment(reflectedC = 31.0, gain = 1.02))
        val kept = scenario("Elétrica").apply(mine)
        assertEquals(4, kept.image.factor); assertEquals(1.2f, kept.image.markTolerance, 0f)
        assertEquals(31.0, kept.env.reflectedC, 0.0); assertEquals(1.02, kept.env.gain, 0.0)
    }

    @Test fun peopleScenarioSetsScaleAndSkinTogether() {
        val after = scenario("Pessoas e animais").apply(Settings())
        assertEquals(ScaleMode.MANUAL, after.image.scaleMode)
        assertEquals(28f, after.image.manualLo, 0f); assertEquals(40f, after.image.manualHi, 0f)
        assertEquals(0.98, after.env.emissivity, 0.0)
        val text = describeChanges(Settings(), after).joinToString("; ")
        println(text)
        assertTrue("28" in text && "40" in text && "emissividade 0,98" in text)
    }

    @Test fun noChangeIsReportedAsEmpty() {
        val s = scenario("Geral").apply(Settings())
        assertTrue(describeChanges(s, scenario("Geral").apply(s)).isEmpty())
    }
}
