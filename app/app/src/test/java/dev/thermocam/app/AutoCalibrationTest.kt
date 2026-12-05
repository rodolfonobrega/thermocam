package dev.thermocam.app

import dev.thermocam.app.core.AutoCalibration
import dev.thermocam.app.core.ControlLink
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.IOException

class AutoCalibrationTest {
    /** Câmera de mentira com o comportamento medido na de verdade. */
    private class Fake(state: Int = 2) : ControlLink {
        var unlocked = false
        var function = false
        var block = ByteArray(79) { it.toByte() }.also { it[0] = 1; it[78] = state.toByte() }
        var version = "2.0\u0000"
        var functionLength = 2
        var corruptNextWrite = false
        val writes = mutableListOf<Pair<Int, ByteArray>>()

        override fun transfer(type: Int, request: Int, value: Int, index: Int, data: ByteArray): Int {
            assertEquals(0x0A00, index)
            val selector = value shr 8
            if (type == 0xA1 && request == 0x85) {
                val n = if (!unlocked) 512 else when (selector) { 2 -> if (function) 79 else 1; 4 -> 4; 5 -> functionLength; else -> 1 }
                data[0] = n.toByte(); data[1] = (n shr 8).toByte()
                return 2
            }
            if (type == 0xA1 && request == 0x81) {
                if (selector == 4) { unlocked = true; version.toByteArray().copyInto(data); return 4 }
                assertTrue(function)
                block.copyInto(data); return 79
            }
            assertEquals(0x21, type)
            writes += selector to data.copyOf()
            if (selector == 5) function = true
            else {
                block = data.copyOf()
                if (corruptNextWrite) { block[10] = 99; corruptNextWrite = false }
            }
            return data.size
        }
    }

    private fun calibration(camera: Fake) = AutoCalibration(camera, 0, pause = {})
    private fun Fake.blockWrites() = writes.filter { it.first == 2 }

    @Test fun turnsOffFromFreshPlugChangingOnlyTheStateByte() {
        val camera = Fake()
        val before = camera.block.copyOf()
        assertFalse(calibration(camera).apply(false))
        assertArrayEquals(byteArrayOf(2, 5), camera.writes.first().second)
        assertArrayEquals(before.also { it[78] = 1 }, camera.blockWrites().single().second)
    }

    @Test fun doesNotWriteWhenAlreadyAsWanted() {
        val camera = Fake(state = 1)
        assertFalse(calibration(camera).apply(false))
        assertTrue(calibration(camera).apply(null).not())
        assertTrue(camera.blockWrites().isEmpty())
    }

    @Test fun sendsNothingWhenVersionOrLengthIsUnexpected() {
        val other = Fake().apply { version = "3.0\u0000" }
        assertThrows(IOException::class.java) { calibration(other).apply(false) }
        assertTrue(other.writes.isEmpty())
        val odd = Fake().apply { functionLength = 4 }
        assertThrows(IOException::class.java) { calibration(odd).apply(false) }
        assertTrue(odd.writes.isEmpty())
    }

    @Test fun doesNotWriteAnUnknownBlock() {
        val camera = Fake(state = 7)
        assertThrows(IOException::class.java) { calibration(camera).apply(false) }
        assertTrue(camera.blockWrites().isEmpty())
    }

    @Test fun restoresTheOriginalWhenReadbackDiffers() {
        val camera = Fake().apply { corruptNextWrite = true }
        val before = camera.block.copyOf()
        assertThrows(IOException::class.java) { calibration(camera).apply(false) }
        assertEquals(2, camera.blockWrites().size)
        assertArrayEquals(before, camera.block)
    }
}
