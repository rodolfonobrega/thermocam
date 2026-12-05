package dev.thermocam.app.core

import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Fotos JPEG do THG Start trazem, em blocos "NDMP", a calibração, o quadro bruto e os parâmetros. */
class VendorPhoto(val calibration: ByteArray, val frame: ByteArray, val json: String?) {
    companion object {
        fun parse(jpeg: ByteArray): VendorPhoto? = runCatching { read(jpeg) }.getOrNull()

        private fun read(d: ByteArray): VendorPhoto? {
            if (d.size < 4 || d[0] != 0xff.toByte() || d[1] != 0xd8.toByte()) return null
            val groups = HashMap<Pair<Int, Int>, java.io.ByteArrayOutputStream>()
            var i = 2
            while (i + 4 <= d.size && d[i] == 0xff.toByte()) {
                val marker = d[i + 1].toInt() and 0xff
                if (marker == 0xda) break
                val len = ((d[i + 2].toInt() and 0xff) shl 8) or (d[i + 3].toInt() and 0xff)
                if (len < 2 || i + 2 + len > d.size) return null
                if (len >= 18 && String(d, i + 4, 4, Charsets.ISO_8859_1) == "NDMP") {
                    val key = (marker - 0xe0) to word(d, i + 10)
                    groups.getOrPut(key) { java.io.ByteArrayOutputStream() }.write(d, i + 20, len - 18)
                }
                i += 2 + len
            }
            fun entries(key: Pair<Int, Int>): Map<Int, ByteArray> {
                val p = groups[key]?.toByteArray() ?: return emptyMap()
                val b = ByteBuffer.wrap(p).order(ByteOrder.LITTLE_ENDIAN)
                val sizes = intArrayOf(1, 1, 1, 2, 4, 8, 1, 1, 2, 4, 8, 4, 8)
                return (0 until word(p, 0)).associate { e ->
                    val at = 2 + 12 * e
                    val type = word(p, at + 2)
                    val size = sizes.getOrElse(type) { 1 } * b.getInt(at + 4)
                    val from = if (size <= 4) at + 8 else b.getInt(at + 8)
                    word(p, at) to p.copyOfRange(from, from + size)
                }
            }
            val calib = entries(2 to 2)[0x207] ?: return null
            val data = entries(3 to 5)
            val image = data[0] ?: return null
            val info = data[1] ?: return null
            if (image.size != PIXELS * 2) return null
            val frame = ByteArray(FRAME_BYTES)
            image.copyInto(frame)
            info.copyInto(frame, PIXELS * 2, 0, minOf(info.size, FRAME_BYTES - PIXELS * 2))
            val json = entries(3 to 2)[6]?.toString(Charsets.UTF_8)?.trimEnd('\u0000')
            return VendorPhoto(calib, frame, json)
        }
    }
}
