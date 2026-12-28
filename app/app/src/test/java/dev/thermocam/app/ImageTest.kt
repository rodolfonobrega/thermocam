package dev.thermocam.app

import dev.thermocam.app.core.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random
import kotlin.math.PI
import kotlin.math.log10
import kotlin.math.sin

class ImageTest {
    private fun frame() = VendorPhoto.parse(javaClass.getResourceAsStream("/foto1.jpg")!!.readBytes())!!

    private fun scene(x: Float, y: Float): Float {
        var v = 5000f + 60f * sin(2 * PI.toFloat() * x / 7.3f) * sin(2 * PI.toFloat() * y / 9.1f)
        // blocos irregulares, como numa cena real (padrão perfeitamente repetido confunde qualquer alinhamento)
        val cell = kotlin.math.floor(x / 11f).toInt() * 7919 + kotlin.math.floor(y / 13f).toInt() * 104729
        if (((cell * 2654435761L.toInt()) ushr 29) and 1 == 0) v += 90f
        if ((x - 250) * (x - 250) + (y - 190) * (y - 190) < 3600) v += 200f
        return v
    }

    /** Sensor simulado: cada pixel é a média de uma área 2x2 da cena fina, deslocada de (dx, dy). */
    private fun capture(dx: Float, dy: Float, noise: Float, random: Random) = Plane(256, 192).also { p ->
        for (y in 0 until 192) for (x in 0 until 256) {
            var s = 0f
            for (j in 0 until 4) for (i in 0 until 4)
                s += scene(x * 2 + (i + 0.5f) / 2 - 0.5f + dx * 2, y * 2 + (j + 0.5f) / 2 - 0.5f + dy * 2)
            p.v[y * 256 + x] = s / 16 + (random.nextGaussian() * noise).toFloat()
        }
    }

    private fun psnr(a: Plane): Double {
        var e = 0.0
        var n = 0
        for (y in 20 until a.h - 20) for (x in 20 until a.w - 20) {
            val d = a.v[y * a.w + x] - scene(x.toFloat(), y.toFloat())
            e += d * d; n++
        }
        return 10 * log10(400.0 * 400.0 / (e / n))
    }

    @Test fun multiFrameBeatsInterpolation() {
        val random = Random(7)
        val multi = MultiFrame()
        var result = Plane(512, 384)
        var last = Plane(256, 192)
        var x = 0f
        var y = 0f
        val truth = ArrayList<Pair<Float, Float>>()
        repeat(16) { n ->
            if (n < 15) { x = random.nextFloat() * 2.4f - 1.2f; y = random.nextFloat() * 2.4f - 1.2f } else { x = 0f; y = 0f }
            truth += x to y
            last = capture(x, y, 4f, random)
            result = multi.process(last, 4f)
        }
        multi.shifts().forEachIndexed { i, s ->
            val real = truth[truth.size - 10 + i]
            assertEquals(real.first, s.first, 0.2f); assertEquals(real.second, s.second, 0.2f)
        }
        val bicubic = psnr(Scaler().resize(last, 512, 384, Resampler.BICUBIC))
        val several = psnr(result)
        println("PSNR bicúbica %.2f dB, vários quadros %.2f dB, quadros usados %d".format(bicubic, several, multi.used))
        assertTrue("sem ganho: $several vs $bicubic", several > bicubic + 1.0)
    }

    @Test fun multiFrameStillCameraIsNotWorse() {
        val random = Random(11)
        val multi = MultiFrame()
        var result = Plane(512, 384)
        var last = Plane(256, 192)
        repeat(12) {
            last = capture(0f, 0f, 4f, random)
            result = multi.process(last, 4f)
        }
        val bicubic = psnr(Scaler().resize(last, 512, 384, Resampler.BICUBIC))
        val several = psnr(result)
        println("câmera parada: PSNR bicúbica %.2f dB, vários quadros %.2f dB".format(bicubic, several))
        assertTrue("pior que a interpolação: $several vs $bicubic", several > bicubic - 0.3)
    }

    /** Cena grande sem repetição (retângulos sorteados), da qual se recortam "fotos". */
    private val room: Plane by lazy {
        val r = Random(5)
        Plane(512, 384, FloatArray(512 * 384) { 5000f }).also { p ->
            repeat(120) {
                val w = 6 + r.nextInt(60); val h = 6 + r.nextInt(50)
                val left = r.nextInt(512 - w); val top = r.nextInt(384 - h); val v = 4800f + r.nextInt(400)
                for (y in top until top + h) for (x in left until left + w) p.v[y * 512 + x] = v
            }
        }
    }

    private fun shot(left: Int, top: Int, random: Random) =
        Plane(256, 192, FloatArray(PIXELS) { room.v[(top + it / 256) * 512 + left + it % 256] + random.nextGaussian().toFloat() * 4 })

    @Test fun findsLargeShiftsBetweenShots() {
        val random = Random(3)
        val a = shot(100, 80, random)
        for ((dx, dy) in listOf(37 to -21, -60 to 12, 3 to 2, 0 to 44)) {
            // o ponto (x, y) de "a" aparece em (x+dx, y+dy) de "b"
            val s = estimateShift(a, shot(100 - dx, 80 - dy, random), 80, 60)
            println("deslocamento $dx,$dy -> ${s.dx},${s.dy} confiança ${s.score}")
            assertEquals(dx, s.dx); assertEquals(dy, s.dy); assertTrue(s.score >= SHIFT_TRUSTED)
        }
        fun flat() = Plane(256, 192, FloatArray(PIXELS) { 5000f + random.nextGaussian().toFloat() * 4 })
        val s = estimateShift(flat(), flat(), 80, 60)
        println("parede lisa: confiança ${s.score}")
        assertTrue(s.score < SHIFT_TRUSTED)
    }

    @Test fun stillCameraWithWeakDetailStaysPut() {
        // um único objeto de pouco contraste sobre fundo liso, com bastante ruído
        for (seed in 1L..20L) {
            val random = Random(seed)
            fun weak() = Plane(256, 192, FloatArray(PIXELS) {
                val x = it % 256; val y = it / 256
                (if (x in 90..150 && y in 60..120) 5012f else 5000f) + random.nextGaussian().toFloat() * 4
            })
            val s = estimateShift(weak(), weak(), 80, 60)
            if (s.score >= SHIFT_TRUSTED) { assertEquals(0, s.dx); assertEquals(0, s.dy) }
        }
    }

    @Test fun panoramaRebuildsThePannedScene() {
        val random = Random(9)
        val pano = Panorama()
        val path = (0..20).map { 20 + it * 11 to 30 } + (1..8).map { 240 to 30 + it * 9 }
        for ((x, y) in path) assertTrue(pano.add(shot(x, y, random)) != PanoStep.LOST)
        val out = pano.render()
        println("panorama ${out.w}x${out.h} com ${pano.count} imagens")
        assertTrue(out.w > 400 && out.h > 220)
        var error = 0.0; var n = 0
        for (y in 0 until out.h) for (x in 0 until out.w) {
            val v = out.v[y * out.w + x]
            if (v.isNaN()) continue
            error += kotlin.math.abs(v - room.v[(30 + y) * 512 + 20 + x]); n++
        }
        assertTrue(error / n < 6.0)
        assertEquals(PanoStep.LOST, pano.add(Plane(256, 192, FloatArray(PIXELS) { 5000f + random.nextGaussian().toFloat() * 4 })))
    }

    @Test fun planeTurnsLikeTheScreen() {
        // 3x2: 0 1 2 / 3 4 5
        val p = Plane(3, 2, FloatArray(6) { it.toFloat() })
        fun t(q: Int, mirror: Boolean = false) = turned(p, q, mirror).v.map { it.toInt() }
        assertEquals(listOf(3, 0, 4, 1, 5, 2), t(1))
        assertEquals(listOf(5, 4, 3, 2, 1, 0), t(2))
        assertEquals(listOf(2, 5, 1, 4, 0, 3), t(3))
        assertEquals(listOf(2, 1, 0, 5, 4, 3), t(0, true))
        val file = java.io.File.createTempFile("pano", ".bin")
        writePlane(file, p)
        assertEquals(t(0), readPlane(file).v.map { it.toInt() })
        file.delete()
    }

    @Test fun rawVideoKeepsEveryByte() {
        val file = java.io.File.createTempFile("video", ".tcv")
        val original = frame().frame
        val recorder = RawRecorder(file, 25)
        val frames = (0 until 12).map { n -> original.copyOf().also { it[n * 2] = n.toByte() } }
        frames.forEachIndexed { i, f -> recorder.offer(f, recorder.started + i * 40L) }
        recorder.stop()
        RawVideo(file).use { v ->
            assertEquals(12, v.count)
            for (i in frames.indices) assertTrue(v.frame(i).contentEquals(frames[i]))
            assertEquals(440, v.duration)
        }
        println("vídeo bruto: ${file.length() / 12} bytes por quadro")
        // arquivo cortado no meio continua abrindo
        java.io.RandomAccessFile(file, "rw").use { it.setLength(file.length() - 10) }
        RawVideo(file).use { assertEquals(11, it.count) }
        file.delete()
    }

    @Test fun resizeKeepsConstantsAndSize() {
        val p = Plane(256, 192, FloatArray(PIXELS) { 42f })
        for (r in Resampler.entries) {
            val q = Scaler().resize(p, 768, 576, r)
            assertTrue(q.v.all { kotlin.math.abs(it - 42f) < 0.001f })
        }
    }

    @Test fun shapesMeasureRealPixels() {
        val p = Plane(256, 192, FloatArray(PIXELS) { (it % 256).toFloat() })
        val rect = Measure.of(p, Shape(1, ShapeKind.RECT, listOf(Pt(10f, 10f), Pt(20f, 20f))))!!
        assertEquals(10f, rect.min.value); assertEquals(19f, rect.max.value); assertEquals(100, rect.count)
        val line = Measure.of(p, Shape(2, ShapeKind.LINE, listOf(Pt(0f, 5f), Pt(100f, 5f))))!!
        assertEquals(101, line.profile!!.size)
        val tri = Measure.of(p, Shape(3, ShapeKind.POLYGON, listOf(Pt(0f, 0f), Pt(40f, 0f), Pt(0f, 40f))))!!
        assertTrue(tri.count in 700..900)
    }

    @Test fun findsASmallWarmSpot() {
        val p = Plane(256, 192, FloatArray(PIXELS) { 22f })
        for (y in 100..103) for (x in 60..63) p.v[y * 256 + x] = 25f
        val found = findHotSpots(p, 1.5f)
        assertEquals(1, found.size)
        assertEquals(16, found[0].size)
        assertTrue(found[0].delta > 2.5f)
    }

    @Test fun autoIncludesIsolatedPeaksAndLockKeepsColors() {
        fun scene(background: Int, peak: Int) = ByteArray(FRAME_BYTES).also { bytes ->
            for (i in 0 until PIXELS) {
                val v = when (i) { 0 -> 2000; 1 -> peak; 2 -> 3000; else -> background }
                bytes[2 * i] = v.toByte()
                bytes[2 * i + 1] = (v shr 8).toByte()
            }
        }
        for (contrast in Contrast.entries) {
            val pipeline = Pipeline()
            val o = ImageOptions(temporal = 0, spatial = false, destripe = false, superRes = SuperRes.OFF,
                contrast = contrast, detail = 0f)
            fun run(bg: Int, peak: Int, options: ImageOptions = o) =
                pipeline.process(scene(bg, peak), options, Environment(), emptyList())
            run(2500, 3400)
            val auto = run(2500, 3800)
            assertEquals(3800f, auto.scaleHi, 0f)
            assertEquals(2000f, auto.scaleLo, 0f)
            val locked = o.copy(scaleMode = ScaleMode.LOCKED)
            repeat(3) {
                val next = run(3600, 4500, locked)
                assertEquals(auto.scaleHi, next.scaleHi, 0f)
                assertTrue(auto.legend.contentEquals(next.legend))
                assertEquals(auto.pixels[2], next.pixels[2])
            }
        }
    }

    @Test fun arrowsIgnoreNoiseAtTheLimits() {
        fun scene(bg: Int, low: Int, high: Int) = ByteArray(FRAME_BYTES).also { bytes ->
            for (i in 0 until PIXELS) {
                val v = when (i) { 0 -> low; 1 -> high; else -> bg }
                bytes[2 * i] = v.toByte()
                bytes[2 * i + 1] = (v shr 8).toByte()
            }
        }
        val o = ImageOptions(temporal = 0, spatial = false, destripe = false, superRes = SuperRes.OFF, detail = 0f)
        val locked = o.copy(scaleMode = ScaleMode.LOCKED)
        val pipeline = Pipeline()
        fun run(low: Int, high: Int, options: ImageOptions = o) = pipeline.process(scene(2500, low, high), options, Environment(), emptyList())
        run(2000, 3800)
        val noise = run(1999, 3801, locked)
        assertTrue("ruído na trava", !noise.above && !noise.below)
        val beyond = run(1500, 4500, locked)
        assertTrue(beyond.above && beyond.below)

        // automática sem cortar extremos: nunca há nada fora, apesar do arredondamento
        val random = Random(3)
        repeat(300) {
            val low = 100 + random.nextInt(2000)
            val high = low + 200 + random.nextInt(12000)
            val out = Pipeline().process(scene(low + 100, low, high), o, Environment(), emptyList())
            assertTrue("automática $low..$high", !out.above && !out.below)
        }
    }

    private fun sensor(bg: Int) = ByteArray(FRAME_BYTES).also { bytes ->
        for (i in 0 until PIXELS) {
            val v = when (i) { 0 -> 2000; 1 -> 4000; in 2..20000 -> bg + 300; else -> bg }
            bytes[2 * i] = v.toByte()
            bytes[2 * i + 1] = (v shr 8).toByte()
        }
    }

    @Test fun manualDetailScaleKeepsTheSameColors() {
        val manual = ImageOptions(temporal = 0, spatial = false, destripe = false, superRes = SuperRes.OFF,
            scaleMode = ScaleMode.MANUAL, contrast = Contrast.DETAIL)
        val pipeline = Pipeline()
        fun run(bg: Int) = pipeline.process(sensor(bg), manual, Environment(), emptyList())
        assertTrue(run(2200).legend.contentEquals(run(3300).legend))
    }

    @Test fun lockSurvivesABadFrameAndAReconnection() {
        val photo = frame()
        val pipeline = Pipeline().apply { radiometry = Radiometry(Calibration(photo.calibration)) }
        val env = Environment(ambientC = 30.06, emissivity = 0.91)
        var now2 = env
        fun run(bytes: ByteArray, o: ImageOptions) = pipeline.process(bytes, o, now2, emptyList())
        val locked = ImageOptions(scaleMode = ScaleMode.LOCKED, temporal = 0)
        val first = run(photo.frame, ImageOptions(temporal = 0))
        fun same(label: String) {
            val now = run(photo.frame, locked)
            assertEquals(label, first.scaleLo, now.scaleLo, 0.001f)
            assertEquals(label, first.scaleHi, now.scaleHi, 0.001f)
            assertTrue(label, first.legend.contentEquals(now.legend))
        }
        same("trava")
        // daqui em diante a cena lê 15 °C a mais: uma trava refeita teria outros limites
        now2 = env.copy(offsetC = 15.0)
        // quadro com a faixa de medição inválida (palavra 5 das informações)
        val bad = photo.frame.copyOf().also { it[PIXELS * 2 + 10] = 9 }
        assertTrue(!run(bad, locked).celsius)
        same("depois de um quadro inválido")
        pipeline.reset(keepLock = true)
        same("depois de reconectar")
    }

    @Test fun lockedAndManualScalesStayPut() {
        val photo = frame()
        val pipeline = Pipeline().apply { radiometry = Radiometry(Calibration(photo.calibration)) }
        fun run(o: ImageOptions, env: Environment) = pipeline.process(photo.frame, o, env, emptyList(), still = true)
        val auto = run(ImageOptions(), Environment())
        val locked = ImageOptions(scaleMode = ScaleMode.LOCKED)
        val first = run(locked, Environment())
        val shifted = run(locked, Environment(offsetC = 15.0))
        assertEquals(auto.scaleLo, first.scaleLo, 0.001f)
        assertEquals(first.scaleLo, shifted.scaleLo, 0.001f); assertEquals(first.scaleHi, shifted.scaleHi, 0.001f)
        assertEquals(auto.scaleHi + 15f, run(ImageOptions(), Environment(offsetC = 15.0)).scaleHi, 0.1f)
        val manual = run(ImageOptions(scaleMode = ScaleMode.MANUAL, manualLo = 18f, manualHi = 42f), Environment())
        assertEquals(18f, manual.scaleLo, 0.001f); assertEquals(42f, manual.scaleHi, 0.001f)
    }

    @Test fun marksShowTheRealExtremesEvenOutsideAFixedScale() {
        val photo = frame()
        val pipeline = Pipeline().apply { radiometry = Radiometry(Calibration(photo.calibration)) }
        val env = Environment(ambientC = 30.06, emissivity = 0.91)
        fun run(o: ImageOptions, shapes: List<Shape> = emptyList()) = pipeline.process(photo.frame, o, env, shapes, still = true)

        val auto = run(ImageOptions())
        assertTrue(!auto.above && !auto.below)
        assertEquals("40", auto.limitLabel(true, "40"))

        val fixed = ImageOptions(scaleMode = ScaleMode.MANUAL, manualLo = 23f, manualHi = 30f, aroundSpan = 1f)
        for (mode in listOf(ScaleMode.MANUAL, ScaleMode.LOCKED, ScaleMode.AROUND)) {
            val out = run(fixed.copy(scaleMode = mode))
            assertEquals(out.frameStats.max, out.shownMax)
            assertEquals(out.frameStats.min, out.shownMin)
            assertTrue(out.above)
            assertEquals("▲30", out.limitLabel(true, "30"))
            assertEquals(out.shownMin.value < out.scaleLo, out.below)
        }
        val cold = run(fixed.copy(manualLo = 80f, manualHi = 90f))
        assertTrue(cold.below && !cold.above)
        assertEquals("▼80", cold.limitLabel(false, "80"))

        // com a análise restrita à área, as marcas e as setas seguem a área
        val area = Shape(1, ShapeKind.RECT, listOf(Pt(0f, 0f), Pt(20f, 20f)))
        val focused = run(fixed.copy(isolateAreas = true), listOf(area))
        assertEquals(focused.shapes[0].second.max.value, focused.shownMax.value, 0f)
        assertEquals(focused.shownMax.value > focused.scaleHi, focused.above)
    }

    @Test fun recordsNeedToHoldAndBeatTheStep() {
        val hunt = RecordHunt(high = true, low = false)
        var now = 0L
        fun feed(max: Float, ms: Long): List<Record> {
            val found = ArrayList<Record>()
            val end = now + ms
            while (now < end) { now += 40; hunt.update(max, 20f, now, 1f)?.let { found.add(it) } }
            return found
        }
        assertEquals(listOf(Record.FIRST), feed(32f, 8000))
        assertEquals(emptyList<Record>(), feed(32.6f, 8000))    // não superou o passo
        assertEquals(emptyList<Record>(), feed(40f, 400))       // pico curto
        assertEquals(emptyList<Record>(), feed(32f, 8000))
        assertEquals(listOf(Record.HIGH), feed(33.2f, 8000))    // uma foto só, mesmo continuando lá
        assertEquals(33.2f, hunt.best!!, 0.001f)
        assertEquals(listOf(Record.HIGH), feed(35f, 3000))
        assertEquals(emptyList<Record>(), feed(37f, 2000))      // ainda no intervalo mínimo
        assertEquals(listOf(Record.HIGH), feed(37f, 4000))
    }

    @Test fun rangeDraggedOnTheScale() {
        assertEquals(22.5f to 27.5f, draggedRange(20f, 30f, 0.75f, 0.25f))
        assertEquals(20f to 30f, draggedRange(20f, 30f, -0.4f, 1.8f))
        assertTrue(draggedRange(20f, 30f, 0.5f, 0.52f) == null)
    }

    @Test fun countsPixelsInTheRange() {
        val p = Plane(256, 192, FloatArray(PIXELS) { if (it < 12) 50f else 20f })
        assertEquals(12, pixelsInRange(p, ImageOptions(isoMode = IsoMode.ABOVE, isoLo = 40f)))
        assertEquals(PIXELS - 12, pixelsInRange(p, ImageOptions(isoMode = IsoMode.BETWEEN, isoLo = 30f, isoHi = 10f)))
        assertEquals(0, pixelsInRange(p, ImageOptions()))
    }

    @Test fun bandsAndAroundCentreScale() {
        val photo = frame()
        val pipeline = Pipeline().apply { radiometry = Radiometry(Calibration(photo.calibration)) }
        val out = pipeline.process(photo.frame, ImageOptions(scaleMode = ScaleMode.AROUND, aroundSpan = 4f, bands = 6), Environment(), emptyList(), still = true)
        assertEquals(8f, out.scaleHi - out.scaleLo, 0.01f)
        // o centro da escala é a média dos 5x5 pixels do meio
        var sum = 0f
        for (y in 94..98) for (x in 126..130) sum += out.values.v[y * 256 + x]
        assertEquals(sum / 25f, (out.scaleHi + out.scaleLo) / 2, 0.01f)
        assertEquals(6, out.legend.toSet().size)
        PALETTES.indices.forEach { pipeline.process(photo.frame, ImageOptions(palette = it), Environment(), emptyList()) }
    }

    @Test fun twoPointCorrectionRecoversSlopeAndOffset() {
        // sensor simulado: lida = (real - 2) / 1,05
        fun raw(real: Double) = (real - 2.0) / 1.05
        val one = Correction.next(Environment(), null, raw(0.0), 0.0)
        val env = Environment(gain = one.gain, offsetC = one.offset)
        val two = Correction.next(env, one.pending, raw(50.0) * env.gain + env.offsetC, 50.0)
        assertEquals(1.05, two.gain, 1e-9); assertEquals(2.0, two.offset, 1e-9)
        assertTrue(two.pending == null)
    }

    @Test fun pipelineRunsEveryOption() {
        val photo = frame()
        val pipeline = Pipeline().apply { radiometry = Radiometry(Calibration(photo.calibration)) }
        val shapes = listOf(
            Shape(1, ShapeKind.RECT, listOf(Pt(100f, 60f), Pt(180f, 150f))),
            Shape(2, ShapeKind.POINT, listOf(Pt(128f, 96f))),
        )
        val variants = linkedMapOf(
            "nativa" to ImageOptions(superRes = SuperRes.OFF, contrast = Contrast.LINEAR, spatial = false, destripe = false, sharpen = 0f),
            "padrao" to ImageOptions(factor = 4),
            "lanczos" to ImageOptions(superRes = SuperRes.LANCZOS, factor = 4, contrast = Contrast.EQUALIZE),
            "isoterma" to ImageOptions(isoMode = IsoMode.ABOVE, isoLo = 30f, factor = 4),
            "areas" to ImageOptions(isolateAreas = true, scaleMode = ScaleMode.AREAS, factor = 4),
        )
        for ((name, options) in variants) {
            val out = pipeline.process(photo.frame, options, Environment(ambientC = 30.06, emissivity = 0.91), shapes, still = true)
            assertTrue(out.celsius)
            assertEquals(21.8f, out.frameStats.min.value, 0.4f)
            assertEquals(36.9f, out.frameStats.max.value, 0.4f)
            assertEquals(35.5f, out.shapes[1].second.average, 0.4f)
        }
        for (mode in LiveMode.entries) for (sr in SuperRes.entries) for (iso in IsoMode.entries)
            repeat(2) { pipeline.process(photo.frame, ImageOptions(liveMode = mode, superRes = sr, isoMode = iso, factor = 3, hotSpots = true), Environment(), shapes) }
        pipeline.radiometry = null
        assertTrue(!pipeline.process(photo.frame, ImageOptions(), Environment(), shapes).celsius)
    }
}
