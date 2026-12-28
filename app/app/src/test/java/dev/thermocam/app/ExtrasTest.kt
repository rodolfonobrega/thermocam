package dev.thermocam.app

import dev.thermocam.app.core.*
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class ExtrasTest {
    @Test fun migrateOnlyLegacyClipDefault() {
        fun legacy(percent: Double) = settingsFromJson(
            JSONObject().put("image", JSONObject().put("clip", percent))
        ).image.clipPercent
        assertEquals(0f, legacy(0.5), 0f)
        assertEquals(2f, legacy(2.0), 0f)
        val custom = Settings(image = ImageOptions(clipPercent = 0.5f))
        assertEquals(0.5f, settingsFromJson(custom.toJson()).image.clipPercent, 0f)
    }

    @Test fun dewAndMold() {
        assertEquals(9.3, dewPoint(20.0, 50.0), 0.1)
        assertEquals(12.6, moldPoint(20.0, 50.0), 0.1)
        assertEquals(20.0, dewPoint(20.0, 100.0), 0.01)
    }

    /** Usa as tabelas reais: um material de emissividade 0,60 ao lado da fita, lidos com o ajuste em 0,95. */
    @Test fun emissivityAgainstRealTables() {
        val photo = dev.thermocam.app.core.VendorPhoto.parse(javaClass.getResourceAsStream("/foto1.jpg")!!.readBytes())!!
        val r = Radiometry(Calibration(photo.calibration))
        val meta = FrameMeta.fromFrame(photo.frame)
        fun table(e: Double) = r.table(meta, Environment(emissivity = e, reflectedC = 22.0, distanceM = 0.3))
        val tape = table(0.95); val material = table(0.60); val settings = table(0.91)
        for (real in listOf(45.0f, 70.0f)) {
            fun rawFor(t: FloatArray) = t.indices.minBy { kotlin.math.abs(t[it] - real) }
            val found = estimateEmissivity(settings[rawFor(tape)].toDouble(), settings[rawFor(material)].toDouble(), 22.0)!!
            println("emissividade estimada a %.0f °C: %.3f".format(real, found))
            assertEquals(0.60, found, 0.02)
        }
        assertNull(estimateEmissivity(22.5, 22.4, 22.0))
    }

    @Test fun shapeAlarmsAndEdges() {
        val p = Plane(256, 192, FloatArray(PIXELS) { 30f })
        fun result(s: Shape) = listOf(s to Measure.of(p, s)!!)
        val point = Shape(1, ShapeKind.POINT, listOf(Pt(3f, 3f)))
        assertNull(shapeAlarm(result(point)))
        assertTrue(shapeAlarm(result(point.copy(above = 29f)))!!.high)
        assertFalse(shapeAlarm(result(point.copy(below = 31f)))!!.high)
        val e = AlarmEdge()
        assertTrue(e.update(true, 100_000)); assertFalse(e.update(true, 101_000))
        e.update(false, 102_000)
        assertFalse(e.update(true, 103_000))   // piscou rápido: não repete
        assertFalse(e.update(true, 140_000 - 38_000))
        assertTrue(e.update(true, 200_000))
    }

    @Test fun rate() {
        val t = LongArray(40) { it * 500L }
        assertEquals(6f, ratePerMinute(t, FloatArray(40) { 20f + it * 0.05f })!!, 0.01f)
        assertNull(ratePerMinute(t.copyOf(5), FloatArray(5)))
    }

    @Test fun appOpensInAutoAndSavedScenarioKeepsTheLockedLimits() {
        val locked = Settings(image = ImageOptions(palette = 7, contrast = Contrast.LINEAR, scaleMode = ScaleMode.LOCKED))
        assertEquals(ScaleMode.AUTO, atLaunch(locked).image.scaleMode)
        assertEquals(ScaleMode.AUTO, atLaunch(Settings()).image.scaleMode)
        val manual = Settings(image = ImageOptions(scaleMode = ScaleMode.MANUAL))
        assertEquals(manual, atLaunch(manual))

        val saved = settingsFromJson(JSONObject(settingsToSave(locked, 18f, 42f).toJson().toString()))
        val applied = applyMode(Settings(), saved)
        assertEquals(locked.image.copy(scaleMode = ScaleMode.MANUAL, manualLo = 18f, manualHi = 42f), applied.image)
        assertEquals(ScaleMode.AUTO, settingsToSave(locked, null, null).image.scaleMode)
    }

    @Test fun settingsSurviveRestart() {
        val s = Settings(
            image = ImageOptions(palette = 12, aroundSpan = 7f, bands = 10, scaleMode = ScaleMode.AROUND),
            rawFps = 25, recordHigh = false, recordLow = true, recordStep = 2.5f,
            env = Environment(emissivity = 0.5, ambientC = 18.0, gain = 1.02, offsetC = 0.5),
            unit = TempUnit.RANKINE, rotation = 3, mirror = true, smooth = false, showHot = false, showCold = false, showCenter = false,
            alarmHigh = true, alarmHighC = 71f, alarmLow = true, alarmLowC = -3f, alarmSound = false, alarmVibrate = false,
            fusionStrength = 0.3f, split = 0.2f, frontCamera = true, alignment = Alignment(1, true, 1.7f, 3f, -4f),
            timelapseSeconds = 33, saveToGallery = false, scalePosition = ScalePosition.LEFT,
            roomTempC = 21.5f, roomHumidity = 72, volumeShutter = false,
            alarmDelta = true, alarmDeltaC = 4f, alarmAction = AlarmAction.VIDEO, alarmVideoSeconds = 40,
        )
        assertEquals(s, settingsFromJson(JSONObject(s.toJson().toString())))
        assertEquals(Settings(), settingsFromJson(JSONObject()))
        // ajustes de versões anteriores, com chaves que não existem mais, continuam carregando
        assertEquals(Settings(), settingsFromJson(JSONObject("""{"image":{"inScale":true,"markTol":1.2}}""")))
        val shapes = listOf(Shape(1, ShapeKind.POINT, listOf(Pt(1f, 2f)), "Disjuntor 3", above = 60f), Shape(2, ShapeKind.RECT, listOf(Pt(0f, 0f), Pt(3f, 3f)), below = 5f))
        assertEquals(shapes, shapesFromJson(org.json.JSONArray(shapesToJson(shapes).toString())))
    }
}
