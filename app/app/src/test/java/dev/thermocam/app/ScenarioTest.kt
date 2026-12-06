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
        assertTrue("emissividade" !in text && "distância" !in text)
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
