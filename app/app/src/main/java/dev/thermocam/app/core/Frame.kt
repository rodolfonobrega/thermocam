package dev.thermocam.app.core

const val SENSOR_W = 256
const val SENSOR_H = 192
const val PIXELS = SENSOR_W * SENSOR_H
const val FRAME_LINES = 196          // 192 de imagem + 4 de informações
const val FRAME_BYTES = SENSOR_W * FRAME_LINES * 2

/** Informações que a câmera manda junto de cada quadro (temperaturas em unidades de 0,02 °C). */
data class FrameMeta(
    val cavity: Int,
    val zeroCavity: Int,
    val heating: Int,
    val range: Int,
    val gain: Int,
    val busy: Boolean,
) {
    val cavityC get() = cavity / 50.0

    companion object {
        fun of(words: IntArray): FrameMeta {
            fun s14(v: Int) = if (v and 0x2000 != 0) -(0x2000 - (v and 0x3fff)) else v and 0x3fff
            return FrameMeta(
                cavity = s14(words[1]), zeroCavity = s14(words[20]), heating = s14(words[27]),
                range = words[5], gain = words[13], busy = words[6] == 1 || words[7] == 1,
            )
        }

        fun fromFrame(frame: ByteArray): FrameMeta {
            val start = PIXELS * 2
            return of(IntArray(64) { word(frame, start + it * 2) })
        }
    }
}

fun word(b: ByteArray, at: Int) = (b[at].toInt() and 0xff) or ((b[at + 1].toInt() and 0xff) shl 8)

/** Valores brutos da imagem. */
fun rawPixels(frame: ByteArray, out: IntArray = IntArray(PIXELS)): IntArray {
    for (i in 0 until PIXELS) out[i] = word(frame, i * 2)
    return out
}
