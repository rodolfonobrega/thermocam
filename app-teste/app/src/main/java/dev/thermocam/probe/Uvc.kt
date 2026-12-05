package dev.thermocam.probe

import java.nio.ByteBuffer
import java.nio.ByteOrder

data class Frame(val format: Int, val index: Int, val width: Int, val height: Int, val interval: Int, val guid: String)
data class ExtensionUnit(val id: Int, val guid: String, val controls: Int)

/** Leitura dos descritores UVC crus. */
class Descriptors(raw: ByteArray) {
    var vcInterface = -1
    var vsInterface = -1
    var bcdUvc = 0x0100
    val units = mutableListOf<ExtensionUnit>()
    val frames = mutableListOf<Frame>()
    val text = StringBuilder()

    init {
        var i = 0
        var iface = -1
        var sub = -1
        var format = 0
        var guid = ""
        while (i + 2 <= raw.size) {
            val len = u8(raw, i)
            if (len < 2 || i + len > raw.size) break
            val d = raw.copyOfRange(i, i + len)
            val type = u8(d, 1)
            if (type == 0x04 && len >= 9) {            // interface
                iface = u8(d, 2)
                sub = if (u8(d, 5) == 14) u8(d, 6) else -1
                if (sub == 1) vcInterface = iface
                if (sub == 2) vsInterface = iface
            } else if (type == 0x24 && len >= 3) {     // CS_INTERFACE
                val st = u8(d, 2)
                if (sub == 1 && st == 0x01 && len >= 5) bcdUvc = u16(d, 3)
                if (sub == 1 && st == 0x06 && len >= 24) {
                    val u = ExtensionUnit(u8(d, 3), guid(d, 4), u8(d, 20))
                    units += u
                    text.appendLine("XU id=${u.id} guid=${u.guid} controles=${u.controls}")
                }
                if (sub == 2 && (st == 0x04 || st == 0x10) && len >= 21) {
                    format = u8(d, 3); guid = guid(d, 5)
                    text.appendLine("formato $format subtipo=$st guid=$guid bpp=${u8(d, 21.coerceAtMost(len - 1))}")
                }
                if (sub == 2 && st == 0x06 && len >= 4) {
                    format = u8(d, 3); guid = "MJPEG"
                    text.appendLine("formato $format MJPEG")
                }
                if (sub == 2 && (st == 0x05 || st == 0x07 || st == 0x11) && len >= 26) {
                    val interval = if (st == 0x11) u32(d, 17) else u32(d, 21)
                    val f = Frame(format, u8(d, 3), u16(d, 5), u16(d, 7), interval, guid)
                    frames += f
                    text.appendLine("  quadro ${f.index}: ${f.width}x${f.height} intervalo=${f.interval}")
                }
            }
            i += len
        }
        text.insert(0, "UVC %x.%02x  VC=%d VS=%d\n".format(bcdUvc shr 8, bcdUvc and 0xff, vcInterface, vsInterface))
        text.appendLine("bytes: " + raw.joinToString("") { "%02x".format(it) })
    }

    private fun u8(b: ByteArray, o: Int) = b[o].toInt() and 0xff
    private fun u16(b: ByteArray, o: Int) = u8(b, o) or (u8(b, o + 1) shl 8)
    private fun u32(b: ByteArray, o: Int) = ByteBuffer.wrap(b, o, 4).order(ByteOrder.LITTLE_ENDIAN).int
    private fun guid(b: ByteArray, o: Int) = b.copyOfRange(o, o + 16).joinToString("") { "%02x".format(it) }
}
