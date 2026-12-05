package dev.thermocam.app.core

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.nio.ByteBuffer
import kotlin.math.abs

enum class PanoStep { FIRST, ADDED, WAITING, LOST, FULL }

private const val MAX_W = 1280
private const val MAX_H = 960

/** Junta imagens de temperatura conforme a pessoa move a câmera. Só considera deslocamento, não giro. */
class Panorama {
    private class Key(val x: Int, val y: Int, val plane: Plane)
    private val keys = ArrayList<Key>()
    val count get() = keys.size

    fun add(p: Plane): PanoStep {
        val last = keys.lastOrNull() ?: run { keys.add(Key(0, 0, p)); return PanoStep.FIRST }
        val s = estimateShift(last.plane, p, 100, 75)
        if (s.score < SHIFT_TRUSTED) return PanoStep.LOST
        if (abs(s.dx) < 40 && abs(s.dy) < 30) return PanoStep.WAITING
        val x = last.x - s.dx
        val y = last.y - s.dy
        val width = maxOf(keys.maxOf { it.x }, x) - minOf(keys.minOf { it.x }, x) + SENSOR_W
        val height = maxOf(keys.maxOf { it.y }, y) - minOf(keys.minOf { it.y }, y) + SENSOR_H
        if (width > MAX_W || height > MAX_H) return PanoStep.FULL
        keys.add(Key(x, y, p))
        return PanoStep.ADDED
    }

    /** Onde nenhuma imagem passou, o valor é NaN. As emendas são suavizadas. */
    fun render(): Plane {
        val left = keys.minOf { it.x }
        val top = keys.minOf { it.y }
        val w = keys.maxOf { it.x } - left + SENSOR_W
        val h = keys.maxOf { it.y } - top + SENSOR_H
        val sum = FloatArray(w * h)
        val weight = FloatArray(w * h)
        for (k in keys) for (y in 0 until SENSOR_H) for (x in 0 until SENSOR_W) {
            val edge = minOf(x + 1, SENSOR_W - x).toFloat() * minOf(y + 1, SENSOR_H - y)
            val f = edge * edge
            val i = (k.y - top + y) * w + k.x - left + x
            sum[i] += k.plane.v[y * SENSOR_W + x] * f
            weight[i] += f
        }
        return Plane(w, h, FloatArray(w * h) { if (weight[it] > 0) sum[it] / weight[it] else Float.NaN })
    }
}

/** Gira em quartos de volta no sentido horário e depois espelha, como a tela faz. */
fun turned(p: Plane, quarter: Int, mirror: Boolean): Plane {
    val q = ((quarter % 4) + 4) % 4
    val w = if (q % 2 == 0) p.w else p.h
    val h = if (q % 2 == 0) p.h else p.w
    return Plane(w, h, FloatArray(w * h) {
        val x = if (mirror) w - 1 - it % w else it % w
        val y = it / w
        when (q) {
            0 -> p.v[y * p.w + x]
            1 -> p.v[(p.h - 1 - x) * p.w + y]
            2 -> p.v[(p.h - 1 - y) * p.w + p.w - 1 - x]
            else -> p.v[x * p.w + p.w - 1 - y]
        }
    })
}

fun writePlane(file: File, p: Plane) = DataOutputStream(file.outputStream().buffered()).use { out ->
    out.writeInt(p.w); out.writeInt(p.h)
    val bytes = ByteBuffer.allocate(p.v.size * 4)
    bytes.asFloatBuffer().put(p.v)
    out.write(bytes.array())
}

fun readPlane(file: File): Plane = DataInputStream(file.inputStream().buffered()).use { input ->
    val w = input.readInt(); val h = input.readInt()
    require(w in 1..4096 && h in 1..4096) { "arquivo danificado" }
    val bytes = ByteArray(w * h * 4)
    input.readFully(bytes)
    Plane(w, h, FloatArray(w * h).also { ByteBuffer.wrap(bytes).asFloatBuffer().get(it) })
}
