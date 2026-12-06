package dev.thermocam.app

import dev.thermocam.app.core.Plane
import org.json.JSONObject
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Grava pares (térmica + câmera comum no mesmo instante) para melhorar o alinhamento automático no PC.
 * Cada par: NNN.termica.f32 (temperaturas, float32 little-endian), NNN.visivel.u8 (luminosidade 0..255,
 * sem cor) e NNN.json (alinhamento, lente e tamanhos). Ficam na pasta do app e não saem do celular.
 */
class PairCapture(private val dir: File) {
    init { dir.mkdirs() }

    fun save(n: Int, thermal: Plane, visible: Plane, meta: JSONObject) {
        val name = "%03d".format(n)
        val t = ByteBuffer.allocate(thermal.v.size * 4).order(ByteOrder.LITTLE_ENDIAN)
        for (x in thermal.v) t.putFloat(x)
        File(dir, "$name.termica.f32").writeBytes(t.array())
        File(dir, "$name.visivel.u8").writeBytes(ByteArray(visible.v.size) { visible.v[it].toInt().coerceIn(0, 255).toByte() })
        meta.put("thermalW", thermal.w).put("thermalH", thermal.h).put("visibleW", visible.w).put("visibleH", visible.h)
        File(dir, "$name.json").writeText(meta.toString(1))
    }
}
