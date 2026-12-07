package dev.thermocam.app

import dev.thermocam.app.core.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.Random

class AlignTest {
    @Test fun zoomKeepsThePointUnderTheFingerAndDragMovesThePhoto() {
        val a = Alignment(0, false, 1.8f, -20f, 10f)
        val out = FloatArray(2)
        // ponto do sensor sob o dedo e o ponto da foto que está ali
        val px = 170f; val py = 60f
        a.toVisible(px, py, 640, 480, out); val vx = out[0]; val vy = out[1]
        val zoomed = a.adjusted(1.4f, px, py, 0f, 0f)
        assertEquals(1.8f * 1.4f, zoomed.scale, 1e-4f)
        zoomed.toSensor(vx, vy, 640, 480, out)
        assertEquals(px, out[0], 0.01f); assertEquals(py, out[1], 0.01f)
        // arrastar 7 px do sensor leva a foto 7 px junto
        val moved = a.adjusted(1f, px, py, 7f, -3f)
        moved.toSensor(vx, vy, 640, 480, out)
        assertEquals(px + 7f, out[0], 0.01f); assertEquals(py - 3f, out[1], 0.01f)
        // limites
        assertEquals(MAX_SCALE, a.adjusted(10f, px, py, 0f, 0f).scale, 1e-4f)
    }

    @Test fun consensusAcceptsAgreementAndRejectsScatter() {
        fun r(q: Int, m: Boolean, z: Float, dx: Float, dy: Float, s: Float) = Alignment(q, m, z, dx, dy) to s
        val good = listOf(r(0, false, 2.66f, -37f, 4f, .51f), r(0, false, 2.71f, -39f, 23f, .47f), r(0, false, 2.71f, -38f, 21f, .47f), r(0, false, 2.68f, -37f, 4f, .51f), r(0, false, 2.71f, -39f, 19f, .47f))
        val a = alignConsensus(good, 5)!!.first
        assertEquals(2.71f, a.scale, 0.03f); assertEquals(-38f, a.dx, 1.5f); assertEquals(0, a.quarter)
        val scatter = listOf(r(2, true, .94f, 55f, 15f, .32f), r(3, true, 1.04f, 21f, -2f, .36f), r(0, false, 1.89f, 63f, 68f, .36f), r(2, true, .97f, 56f, 19f, .34f), r(0, false, 1.5f, -20f, 0f, .2f))
        assertNull(alignConsensus(scatter, 5))
        // um quadro ruim com nota alta não arrasta o grupo
        assertEquals(2.7f, alignConsensus(good + r(0, false, 1.56f, -38f, -12f, .41f), 6)!!.first.scale, 0.05f)
    }

    @Test fun recoversOrientationScaleAndOffset() {
        val random = Random(3)
        // cena visível 640x480 com retângulos aleatórios
        val visible = Plane(640, 480, FloatArray(640 * 480) { 40f })
        repeat(60) {
            val x = random.nextInt(600); val y = random.nextInt(440)
            val w = 20 + random.nextInt(90); val h = 20 + random.nextInt(90)
            val c = 60f + random.nextInt(180)
            for (j in y until minOf(480, y + h)) for (i in x until minOf(640, x + w)) visible.v[j * 640 + i] = c
        }
        for (truth in listOf(Alignment(1, false, 1.5f, 12f, -9f), Alignment(3, true, 1.2f, -20f, 6f), Alignment(0, false, 1.7f, 0f, 0f))) {
            val point = FloatArray(2)
            val thermal = Plane(256, 192, FloatArray(PIXELS) {
                truth.toVisible(it % 256 + 0.5f, it / 256 + 0.5f, 640, 480, point)
                // contraste diferente do visível, como numa câmera térmica
                35f - visible.bilinear(point[0], point[1]) * 0.05f + random.nextGaussian().toFloat() * 0.05f
            })
            val found = autoAlign(thermal, visible)!!.first
            println("ALIGN real $truth achado $found")
            assertEquals(truth.quarter, found.quarter)
            assertEquals(truth.mirror, found.mirror)
            assertEquals(truth.scale, found.scale, 0.06f)
            assertEquals(truth.dx, found.dx, 3f)
            assertEquals(truth.dy, found.dy, 3f)
        }
    }
}

class AlignRoundTripTest {
    @Test fun toSensorInvertsToVisible() {
        val a = FloatArray(2); val b = FloatArray(2)
        for (q in 0..3) for (m in listOf(false, true)) {
            val al = Alignment(q, m, 1.3f, 7f, -4f)
            al.toVisible(30f, 150f, 640, 480, a); al.toSensor(a[0], a[1], 640, 480, b)
            assertEquals(30f, b[0], 0.001f); assertEquals(150f, b[1], 0.001f)
        }
    }
}
