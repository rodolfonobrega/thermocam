package dev.thermocam.app

import dev.thermocam.app.core.*
import org.junit.Assert.*
import org.junit.Test

class AirflowTest {
    private val flow = Airflow()
    private fun read(temp: Float, ms: Long, view: FlowView = FlowView.NOW, live: Boolean = true) =
        flow.map(Plane(32, 32, FloatArray(1024) { temp }), view, ms, live).v[500]

    @Test fun averageAndPeakSurviveViewChanges() {
        read(29f, 0)
        read(31f, 1500)
        assertEquals(0f, read(30f, 3000), 0.001f)
        assertEquals(2f, read(25f, 4000), 0.001f)
        assertEquals(0f, read(34f, 5000), 0.001f)
        assertEquals(2f, read(34f, 6000, FlowView.PEAK), 0.001f)
    }

    @Test fun rateUsesElapsedTimeAndIgnoresFrozenFrames() {
        read(30f, 0)
        read(30f, 3000)
        assertEquals(0f, read(5f, 4500, FlowView.RATE, false), 0f)
        assertEquals(1f, read(25f, 5000, FlowView.RATE), 0.001f)
        assertEquals(0f, read(33f, 6000, FlowView.RATE), 0.001f)
    }

    @Test fun rejectsSmallFluctuations() {
        read(30f, 0)
        repeat(8) { assertEquals(0f, read(29.94f, 3000L + it * 1000, FlowView.PEAK), 0f) }
    }

    @Test fun alignsSmallCameraMotion() {
        val a = Plane(96, 96, FloatArray(96 * 96) { if (it % 96 in 30..60 && it / 96 in 20..70) 32f else 23f })
        val b = Plane(96, 96, FloatArray(96 * 96) { a.v[(it - 2).coerceAtLeast(0)] })
        flow.map(a, FlowView.NOW, 0, true)
        assertEquals(0f, flow.map(b, FlowView.NOW, 3100, true).v.max(), 0.01f)
    }
}
