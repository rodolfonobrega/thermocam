package dev.thermocam.app.core

import kotlin.math.sqrt

/** b(x + dx, y + dy) corresponde a a(x, y). score: 0 a 1, quanto os contornos coincidem. */
class Shift(val dx: Int, val dy: Int, val score: Float)

const val SHIFT_TRUSTED = 0.4f

private fun edgesOf(p: Plane): Plane {
    val g = gradient(boxBlur(p, 1))
    for (i in g.v.indices) g.v[i] = sqrt(g.v[i])
    return g
}

private fun shrink(p: Plane, f: Int) = Plane(p.w / f, p.h / f).also { out ->
    for (y in 0 until out.h) for (x in 0 until out.w) {
        var s = 0f
        for (j in 0 until f) for (i in 0 until f) s += p.v[(y * f + j) * p.w + x * f + i]
        out.v[y * out.w + x] = s / (f * f)
    }
}

/** Correlação dos contornos na região em comum; -1 se a sobreposição for pequena demais. */
private fun match(a: Plane, b: Plane, dx: Int, dy: Int, border: Int, stride: Int = 1): Float {
    val x0 = maxOf(border, border - dx); val x1 = minOf(a.w - border, b.w - border - dx)
    val y0 = maxOf(border, border - dy); val y1 = minOf(a.h - border, b.h - border - dy)
    if (x1 <= x0 || y1 <= y0 || (x1 - x0) * (y1 - y0) < a.w * a.h * 0.3f) return -1f
    var sa = 0.0; var sb = 0.0; var saa = 0.0; var sbb = 0.0; var sab = 0.0
    var samples = 0
    for (y in y0 until y1 step stride) {
        var i = y * a.w + x0
        var k = (y + dy) * b.w + x0 + dx
        for (x in x0 until x1 step stride) {
            val u = a.v[i].toDouble(); val v = b.v[k].toDouble()
            i += stride; k += stride; samples++
            sa += u; sb += v; saa += u * u; sbb += v * v; sab += u * v
        }
    }
    val n = samples.toDouble()
    val va = saa - sa * sa / n; val vb = sbb - sb * sb / n
    return if (va <= 1e-9 || vb <= 1e-9) -1f else ((sab - sa * sb / n) / sqrt(va * vb)).toFloat()
}

/** Busca local amostrada para compensar tremores sem a busca ampla do panorama. */
internal fun smallShift(a: Plane, b: Plane): Shift {
    val ea = edgesOf(a)
    val eb = edgesOf(b)
    val zero = match(ea, eb, 0, 0, 3, 4)
    var best = Shift(0, 0, zero)
    for (dy in -3..3) for (dx in -3..3) {
        val score = match(ea, eb, dx, dy, 3, 4)
        if (score > best.score && score > zero + 0.05f && score >= SHIFT_TRUSTED)
            best = Shift(dx, dy, score)
    }
    return best
}

/** Procura o deslocamento entre duas imagens da mesma cena, primeiro em resolução reduzida. */
fun estimateShift(a: Plane, b: Plane, maxX: Int, maxY: Int): Shift {
    val ea = edgesOf(a); val eb = edgesOf(b)
    val sa = shrink(ea, 4); val sb = shrink(eb, 4)
    var bx = 0; var by = 0; var best = -2f
    for (dy in -maxY / 4..maxY / 4) for (dx in -maxX / 4..maxX / 4) {
        val s = match(sa, sb, dx, dy, 1)
        if (s > best) { best = s; bx = dx; by = dy }
    }
    var fx = bx * 4; var fy = by * 4; best = -2f
    for (dy in by * 4 - 4..by * 4 + 4) for (dx in bx * 4 - 4..bx * 4 + 4) {
        val s = match(ea, eb, dx, dy, 3)
        if (s > best) { best = s; fx = dx; fy = dy }
    }
    // câmera parada em cena com poucos contornos: só aceita deslocamento se for claramente melhor que nenhum
    val zero = match(ea, eb, 0, 0, 3)
    if (best - zero < 0.05f) { fx = 0; fy = 0; best = zero }
    return Shift(fx, fy, best.coerceAtLeast(0f))
}

/** depois - antes, já deslocando "depois"; fora da região em comum fica zero. */
fun difference(before: Plane, after: Plane, shift: Shift) = Plane(before.w, before.h).also { out ->
    for (y in 0 until out.h) for (x in 0 until out.w) {
        val u = x + shift.dx; val v = y + shift.dy
        if (u in 0 until after.w && v in 0 until after.h) out.v[y * out.w + x] = after.v[v * after.w + u] - before.v[y * before.w + x]
    }
}
