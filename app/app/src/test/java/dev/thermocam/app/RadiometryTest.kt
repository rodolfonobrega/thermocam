package dev.thermocam.app

import dev.thermocam.app.core.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RadiometryTest {
    private fun photo(name: String) =
        VendorPhoto.parse(javaClass.getResourceAsStream("/$name")!!.readBytes())!!

    private fun d3(json: String, key: String) =
        Regex("\"$key\"\\s*:\\s*\\{\\s*\"d3\"\\s*:\\s*(-?\\d+)").find(json)!!.groupValues[1].toInt() / 8192.0

    private class Truth(val name: String, val ambient: Double, val points: List<Pair<Int, Double>>, val reference: List<Double>)

    private val photos = listOf(
        // valores esperados: os do app original; "reference": a conta de referência em Python
        Truth("foto1.jpg", 246251 / 8192.0, listOf(5546 to 36.90, 5150 to 21.80, 5504 to 35.50), listOf(37.093, 21.901, 35.614)),
        Truth("foto2.jpg", 219381 / 8192.0, listOf(5638 to 36.60, 5339 to 25.50, 5446 to 29.60), listOf(36.734, 25.594, 29.733)),
        Truth("foto3.jpg", 201195 / 8192.0, listOf(6143 to 50.90, 5352 to 23.30, 5414 to 25.80), listOf(50.949, 23.488, 25.940)),
    )

    private fun oldEnv(ambient: Double?) = Environment(
        emissivity = 7454 / 8192.0, distanceM = 7372 / 8192.0, reflectedC = 25.0, ambientC = ambient, humidity = 60,
    )

    @Test fun matchesOldApp() {
        for (t in photos) {
            val p = photo(t.name)
            val meta = FrameMeta.fromFrame(p.frame)
            for (env in listOf(oldEnv(t.ambient), oldEnv(null))) {
                val table = Radiometry(Calibration(p.calibration)).table(meta, env)
                t.points.forEachIndexed { i, (raw, expected) ->
                    assertEquals("${t.name} bruto $raw", expected, table[raw].toDouble(), 0.25)
                    assertEquals("${t.name} referência $raw", t.reference[i], table[raw].toDouble(), 0.03)
                }
            }
        }
    }

    @Test fun calibrationKnowsItsCamera() {
        val c = Calibration(photo("foto1.jpg").calibration)
        assertTrue(c.belongsTo("EA6311888"))
        assertTrue(!c.belongsTo("EA0000000"))
        assertEquals("EA6311888", c.serial)
    }

    @Test fun jsonIsReadable() {
        val json = photo("foto1.jpg").json!!
        assertEquals(30.06, d3(json, "AtmosphericTemperature"), 0.01)
    }

    @Test fun tablesStayMonotonicAndFinite() {
        val p = photo("foto1.jpg")
        val r = Radiometry(Calibration(p.calibration))
        val base = FrameMeta.fromFrame(p.frame)
        for (cavity in listOf(1000, 1250, 1554, 1900, 2300))
            for (e in listOf(0.05, 0.1, 0.5, 0.95, 1.0))
                for (distance in listOf(0.1, 0.5, 0.9, 3.0, 10.0, 30.0, 50.0)) {
                    val env = Environment(emissivity = e, distanceM = distance)
                    val t = r.table(base.copy(cavity = cavity), env)
                    var last = -1e9f
                    for (v in t) {
                        assertTrue("não finito", v.isFinite())
                        assertTrue("decresceu e=$e d=$distance", v >= last - 0.001f)
                        last = v
                    }
                }
    }

    @Test fun atmosphereLosesWithDistance() {
        val r = Radiometry(Calibration(photo("foto1.jpg").calibration))
        var last = 0x4100
        for (cm in listOf(60L, 90L, 200L, 500L, 1000L, 2000L, 5000L)) {
            val tau = r.atmosphere(0, 1500, 60, cm)
            assertTrue("tau $tau a $cm cm", tau in 8000..0x4000 && tau <= last)
            last = tau
        }
    }
}
