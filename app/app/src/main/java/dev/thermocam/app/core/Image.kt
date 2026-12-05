package dev.thermocam.app.core

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** Imagem de um canal em ponto flutuante. */
class Plane(val w: Int, val h: Int, val v: FloatArray = FloatArray(w * h)) {
    fun at(x: Int, y: Int) = v[y.coerceIn(0, h - 1) * w + x.coerceIn(0, w - 1)]

    fun bilinear(x: Float, y: Float): Float {
        val cx = x.coerceIn(0f, w - 1.001f)
        val cy = y.coerceIn(0f, h - 1.001f)
        val ix = cx.toInt()
        val iy = cy.toInt()
        val fx = cx - ix
        val fy = cy - iy
        val i = iy * w + ix
        val a = v[i] + (v[i + 1] - v[i]) * fx
        val b = v[i + w] + (v[i + w + 1] - v[i + w]) * fx
        return a + (b - a) * fy
    }

    fun copy() = Plane(w, h, v.copyOf())
}

enum class Resampler { NEAREST, BILINEAR, BICUBIC, LANCZOS }

private fun kernel(r: Resampler, t: Float): Float {
    val x = abs(t)
    return when (r) {
        Resampler.NEAREST -> if (t >= -0.5f && t < 0.5f) 1f else 0f
        Resampler.BILINEAR -> max(0f, 1f - x)
        // Catmull-Rom
        Resampler.BICUBIC -> when {
            x < 1f -> 1.5f * x * x * x - 2.5f * x * x + 1f
            x < 2f -> -0.5f * x * x * x + 2.5f * x * x - 4f * x + 2f
            else -> 0f
        }
        Resampler.LANCZOS -> when {
            x < 1e-5f -> 1f
            x < 3f -> {
                val p = (Math.PI * x).toFloat()
                (3f * sin(p) * sin(p / 3f)) / (p * p)
            }
            else -> 0f
        }
    }
}

private class Taps(val n: Int, val index: IntArray, val weight: FloatArray)

private fun taps(from: Int, to: Int, r: Resampler): Taps {
    val radius = when (r) { Resampler.NEAREST -> 1; Resampler.BILINEAR -> 1; Resampler.BICUBIC -> 2; Resampler.LANCZOS -> 3 }
    val n = radius * 2
    val index = IntArray(to * n)
    val weight = FloatArray(to * n)
    for (o in 0 until to) {
        val center = (o + 0.5f) * from / to - 0.5f
        val first = floor(center).toInt() - radius + 1
        var sum = 0f
        for (k in 0 until n) {
            val w = kernel(r, center - (first + k))
            index[o * n + k] = (first + k).coerceIn(0, from - 1)
            weight[o * n + k] = w
            sum += w
        }
        if (sum != 0f) for (k in 0 until n) weight[o * n + k] /= sum
    }
    return Taps(n, index, weight)
}

/** Redimensionamento separável. Guarda os coeficientes, então reutilize a instância. */
class Scaler {
    private val cache = HashMap<Triple<Int, Int, Resampler>, Taps>()
    private var middle = FloatArray(0)

    private fun get(a: Int, b: Int, r: Resampler) = cache.getOrPut(Triple(a, b, r)) { taps(a, b, r) }

    fun resize(src: Plane, w: Int, h: Int, r: Resampler, out: Plane = Plane(w, h)): Plane {
        if (src.w == w && src.h == h) { src.v.copyInto(out.v); return out }
        val tx = get(src.w, w, r)
        val ty = get(src.h, h, r)
        if (middle.size < w * src.h) middle = FloatArray(w * src.h)
        val m = middle
        Parallel.ranges(src.h) { from, to ->
            for (y in from until to) {
                val row = y * src.w
                var k = 0
                for (x in 0 until w) {
                    var s = 0f
                    for (t in 0 until tx.n) { s += src.v[row + tx.index[k]] * tx.weight[k]; k++ }
                    m[y * w + x] = s
                }
            }
        }
        Parallel.ranges(h) { from, to ->
            for (y in from until to) {
                val o = y * w
                for (x in 0 until w) out.v[o + x] = 0f
                for (t in 0 until ty.n) {
                    val wt = ty.weight[y * ty.n + t]
                    if (wt == 0f) continue
                    val s = ty.index[y * ty.n + t] * w
                    for (x in 0 until w) out.v[o + x] += m[s + x] * wt
                }
            }
        }
        return out
    }
}

/** Média temporal que só atua onde quase não há movimento. strength 0..3. */
class TemporalDenoiser {
    private var acc: FloatArray? = null

    fun reset() { acc = null }

    fun apply(raw: IntArray, strength: Int): FloatArray {
        var a = acc
        if (a == null || a.size != raw.size || strength <= 0) {
            a = FloatArray(raw.size) { raw[it].toFloat() }
            acc = a
            return a.copyOf()
        }
        val floorK = when (strength) { 1 -> 0.45f; 2 -> 0.22f; else -> 0.1f }
        for (i in raw.indices) {
            val d = raw[i] - a[i]
            // diferenças grandes (movimento) passam quase direto
            val ad = abs(d)
            val k = min(1f, floorK + ad * ad / 900f)
            a[i] += d * k
        }
        return a.copyOf()
    }
}

/** Remove o ruído fixo em colunas e linhas típico de microbolômetros, sem borrar bordas. */
fun removeStripes(p: Plane, limit: Float) {
    fun pass(count: Int, length: Int, index: (Int, Int) -> Int) {
        val offsets = FloatArray(count)
        val scratch = FloatArray(length)
        for (c in 1 until count - 1) {
            for (i in 0 until length)
                scratch[i] = p.v[index(c, i)] - (p.v[index(c - 1, i)] + p.v[index(c + 1, i)]) * 0.5f
            scratch.sort()
            offsets[c] = scratch[length / 2].coerceIn(-limit, limit)
        }
        for (c in 1 until count - 1) for (i in 0 until length) p.v[index(c, i)] -= offsets[c] * 0.8f
    }
    pass(p.w, p.h) { c, i -> i * p.w + c }
    pass(p.h, p.w) { c, i -> c * p.w + i }
}

/** Filtro sigma 3x3: média só com vizinhos parecidos. */
fun smoothFlat(p: Plane, sigma: Float): Plane {
    val out = Plane(p.w, p.h)
    val s2 = 1f / (2f * sigma * sigma)
    val table = FloatArray(256) { exp(-(it / 32f)) }
    Parallel.ranges(p.h) { from, to -> for (y in from until to) for (x in 0 until p.w) {
        val c = p.v[y * p.w + x]
        var sum = 0f
        var weight = 0f
        for (dy in -1..1) for (dx in -1..1) {
            val q = p.at(x + dx, y + dy)
            val e = (q - c) * (q - c) * s2
            val w = if (e >= 7.9f) 0f else table[(e * 32f).toInt()]
            sum += q * w
            weight += w
        }
        out.v[y * p.w + x] = sum / weight
    } }
    return out
}

fun boxBlur(p: Plane, radius: Int): Plane {
    val w = p.w
    val h = p.h
    val t = Plane(w, h)
    val out = Plane(w, h)
    val norm = 1f / (radius * 2 + 1)
    Parallel.ranges(h) { from, to ->
        for (y in from until to) {
            val row = y * w
            var s = 0f
            for (k in -radius..radius) s += p.v[row + k.coerceIn(0, w - 1)]
            for (x in 0 until w) {
                t.v[row + x] = s * norm
                s += p.v[row + minOf(x + radius + 1, w - 1)] - p.v[row + maxOf(x - radius, 0)]
            }
        }
    }
    // vertical percorrendo linha a linha (muito mais rápido que coluna a coluna)
    Parallel.ranges(w) { from, to ->
        val s = FloatArray(to - from)
        for (k in -radius..radius) { val row = k.coerceIn(0, h - 1) * w; for (x in from until to) s[x - from] += t.v[row + x] }
        for (y in 0 until h) {
            val row = y * w
            val add = minOf(y + radius + 1, h - 1) * w
            val drop = maxOf(y - radius, 0) * w
            for (x in from until to) {
                out.v[row + x] = s[x - from] * norm
                s[x - from] += t.v[add + x] - t.v[drop + x]
            }
        }
    }
    return out
}

/** Filtro guiado (preserva bordas): devolve a camada de "base" usada no realce de detalhe. */
fun guidedBase(p: Plane, radius: Int, eps: Float): Plane {
    val mean = boxBlur(p, radius)
    val sq = Plane(p.w, p.h, FloatArray(p.v.size) { p.v[it] * p.v[it] })
    val meanSq = boxBlur(sq, radius)
    val a = Plane(p.w, p.h)
    val b = Plane(p.w, p.h)
    for (i in p.v.indices) {
        val variance = max(0f, meanSq.v[i] - mean.v[i] * mean.v[i])
        a.v[i] = variance / (variance + eps)
        b.v[i] = mean.v[i] * (1f - a.v[i])
    }
    val ma = boxBlur(a, radius)
    val mb = boxBlur(b, radius)
    return Plane(p.w, p.h, FloatArray(p.v.size) { ma.v[it] * p.v[it] + mb.v[it] })
}

fun sharpen(p: Plane, amount: Float, radius: Int) {
    if (amount <= 0f) return
    val blur = boxBlur(p, radius)
    for (i in p.v.indices) p.v[i] += (p.v[i] - blur.v[i]) * amount
}
