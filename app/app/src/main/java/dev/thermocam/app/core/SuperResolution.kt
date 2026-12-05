package dev.thermocam.app.core

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min

/**
 * Super resolução de vários quadros: o tremor natural da mão desloca a imagem frações de pixel;
 * alinhando os últimos quadros numa grade com o dobro da resolução recupera-se um pouco de
 * detalhe real. Com a câmera totalmente parada o resultado volta à interpolação comum.
 */
class MultiFrame(private val depth: Int = 9) {
    private class Past(val image: Plane, val soft: Plane, var dx: Float = 0f, var dy: Float = 0f)

    private val history = ArrayDeque<Past>()
    private var previous: Past? = null
    private val scaler = Scaler()

    /** Quantos quadros anteriores foram aproveitados no último resultado, e o deslocamento médio. */
    var used = 0
        private set
    var motion = 0f
        private set

    /** 0 = todos os quadros na mesma posição dentro do pixel; 1 = bem espalhados. */
    var variety = 0f
        private set

    private fun phaseVariety(shifts: List<Float>): Float {
        var c = 1f
        var s = 0f
        for (d in shifts) {
            val a = 2f * Math.PI.toFloat() * d
            c += kotlin.math.cos(a)
            s += kotlin.math.sin(a)
        }
        return 1f - kotlin.math.sqrt(c * c + s * s) / (shifts.size + 1)
    }

    internal fun shifts() = history.map { it.dx to it.dy }

    fun reset() { history.clear(); previous = null; used = 0; variety = 0f }

    /** noise: diferença típica entre quadros parados, na unidade da imagem. */
    fun process(frame: Plane, noise: Float): Plane {
        val current = frame.copy()
        // o alinhamento usa cópias suavizadas: menos ruído e menos falsas coincidências
        val soft = blur121(current)
        val gx = Plane(current.w, current.h)
        val gy = Plane(current.w, current.h)
        Parallel.ranges(current.h) { from, to -> for (y in from until to) for (x in 0 until current.w) {
            gx.v[y * current.w + x] = (soft.at(x + 1, y) - soft.at(x - 1, y)) * 0.5f
            gy.v[y * current.w + x] = (soft.at(x, y + 1) - soft.at(x, y - 1)) * 0.5f
        } }
        val prev = previous
        if (prev != null) {
            // movimento do quadro anterior para este; serve de palpite para todo o histórico
            val step = align(prev.soft, soft, gx, gy, coarse(prev.soft, soft), 8)
            for (p in history) { p.dx += step.first; p.dy += step.second }
            history.addLast(Past(prev.image, prev.soft, step.first, step.second))
            while (history.size > depth) history.removeFirst()
        }
        previous = Past(current, soft)

        val low = Plane(current.w, current.h)
        val high = Plane(current.w, current.h)
        Parallel.ranges(current.h) { from, to -> for (y in from until to) for (x in 0 until current.w) {
            var a = current.v[y * current.w + x]
            var b = a
            for (oy in -1..1) for (ox in -1..1) {
                val q = current.at(x + ox, y + oy)
                a = min(a, q); b = max(b, q)
            }
            low.v[y * current.w + x] = a; high.v[y * current.w + x] = b
        } }
        val w = current.w * 2
        val h = current.h * 2
        val sum = FloatArray(w * h)
        val weight = FloatArray(w * h)
        // alinha cada quadro antigo ao atual (independentes entre si)
        val candidates = history.filter { abs(it.dx) <= 24f && abs(it.dy) <= 24f }
        Parallel.ranges(candidates.size) { from, to ->
            for (n in from until to) {
                val p = candidates[n]
                val s = align(p.soft, soft, gx, gy, p.dx to p.dy, 4)
                p.dx = s.first; p.dy = s.second
            }
        }
        used = candidates.size
        motion = if (used == 0) 0f else candidates.sumOf { (abs(it.dx) + abs(it.dy)).toDouble() }.toFloat() / used

        /** Espalha as amostras de um quadro, só nas linhas finas [top, bottom). */
        fun splat(image: Plane, dx: Float, dy: Float, gate: Float, top: Int, bottom: Int) {
            val first = max(0, (top - 2) / 2 - dy.toInt() - 2)
            val last = min(image.h, bottom / 2 - dy.toInt() + 3)
            for (y in first until last) {
                val hy = (y + dy) * 2f + 0.5f
                val iy = kotlin.math.floor(hy).toInt()
                if (iy + 1 < top || iy >= bottom) continue
                for (x in 0 until image.w) {
                    val v = image.v[y * image.w + x]
                    var trust = 1f
                    if (gate > 0f) {
                        val px = x + dx
                        val py = y + dy
                        if (px < 0f || py < 0f || px > image.w - 1f || py > image.h - 1f) continue
                        // rejeita o que não cabe na vizinhança do quadro atual (coisas que se moveram)
                        val cx = (px + 0.5f).toInt()
                        val cy = (py + 0.5f).toInt()
                        val e = max(low.at(cx, cy) - v, v - high.at(cx, cy))
                        if (e > gate * 2f) continue
                        if (e > gate) trust = 2f - e / gate
                    }
                    val hx = (x + dx) * 2f + 0.5f
                    val ix = kotlin.math.floor(hx).toInt()
                    for (oy in iy..iy + 1) {
                        if (oy < top || oy >= bottom) continue
                        val ey = hy - oy
                        for (ox in ix..ix + 1) {
                            if (ox < 0 || ox >= w) continue
                            val ex = hx - ox
                            val k = trust * gauss[((ex * ex + ey * ey) * 64f).toInt().coerceAtMost(gauss.size - 1)]
                            sum[oy * w + ox] += v * k
                            weight[oy * w + ox] += k
                        }
                    }
                }
            }
        }
        Parallel.ranges(h) { top, bottom ->
            splat(current, 0f, 0f, 0f, top, bottom)
            for (p in candidates) splat(p.image, p.dx, p.dy, noise * 2.5f, top, bottom)
        }

        val base = scaler.resize(current, w, h, Resampler.BICUBIC)
        val out = Plane(w, h)
        // com a câmera parada todas as amostras caem no mesmo lugar e juntá-las formaria blocos:
        // quanto menos variados os deslocamentos, mais o resultado fica na interpolação comum
        variety = min(phaseVariety(candidates.map { it.dx }), phaseVariety(candidates.map { it.dy }))
        val mix = ((variety - 0.1f) / 0.45f).coerceIn(0f, 1f)
        for (i in out.v.indices) {
            val fused = (sum[i] + base.v[i] * PRIOR) / (weight[i] + PRIOR)
            out.v[i] = base.v[i] + (fused - base.v[i]) * mix
        }
        // retroprojeção: reduzido de volta (e deslocado), o resultado precisa bater com cada quadro medido
        val all = candidates + Past(current, soft)
        val fix = FloatArray(w * h)
        val n = FloatArray(w * h)
        run {
            Parallel.ranges(h) { top, bottom -> for (p in all) backProject(out, p, noise, fix, n, top, bottom) }
            for (i in out.v.indices) if (n[i] > 0f) out.v[i] += fix[i] / max(n[i], 1.5f) * 1.7f
        }
        return out
    }

    private fun backProject(fine: Plane, p: Past, noise: Float, fix: FloatArray, n: FloatArray, top: Int, bottom: Int) {
        val w = fine.w
        val h = fine.h
        val limit = noise * 12f
        val quiet = noise * 0.4f
        for (y in max(0, top / 2 - p.dy.toInt() - 3) until min(p.image.h, bottom / 2 - p.dy.toInt() + 3)) {
            val fy = (y + p.dy) * 2f
            if (fy < 0f || fy >= h - 2f || fy.toInt() + 2 < top || fy.toInt() >= bottom) continue
            val iy = fy.toInt()
            val ty = fy - iy
            for (x in 0 until p.image.w) {
                val fx = (x + p.dx) * 2f
                if (fx < 0f || fx >= w - 2f) continue
                val ix = fx.toInt()
                val tx = fx - ix
                // o pixel do sensor cobre uma área de 2x2 pixels finos, que cai sobre 3x3 da grade
                var seen = 0f
                for (j in 0..2) {
                    val wy = if (j == 0) 1f - ty else if (j == 1) 1f else ty
                    for (i in 0..2) {
                        val wx = if (i == 0) 1f - tx else if (i == 1) 1f else tx
                        seen += fine.v[(iy + j) * w + ix + i] * wx * wy
                    }
                }
                var e = p.image.v[y * p.image.w + x] - seen * 0.25f
                if (abs(e) > limit) continue
                // diferenças do tamanho do ruído não são corrigidas, para não amplificar granulado
                e = if (e > quiet) e - quiet else if (e < -quiet) e + quiet else 0f
                for (j in 0..2) {
                    if (iy + j < top || iy + j >= bottom) continue
                    val wy = if (j == 0) 1f - ty else if (j == 1) 1f else ty
                    for (i in 0..2) {
                        val wx = if (i == 0) 1f - tx else if (i == 1) 1f else tx
                        val k = (iy + j) * w + ix + i
                        fix[k] += e * wx * wy * 0.25f
                        n[k] += wx * wy * 0.25f
                    }
                }
            }
        }
    }

    private fun blur121(p: Plane): Plane {
        val t = Plane(p.w, p.h)
        Parallel.ranges(p.h) { from, to -> for (y in from until to) for (x in 0 until p.w) t.v[y * p.w + x] = (p.at(x - 1, y) + 2f * p.at(x, y) + p.at(x + 1, y)) * 0.25f }
        val o = Plane(p.w, p.h)
        Parallel.ranges(p.h) { from, to -> for (y in from until to) for (x in 0 until p.w) o.v[y * p.w + x] = (t.at(x, y - 1) + 2f * t.at(x, y) + t.at(x, y + 1)) * 0.25f }
        return o
    }

    /** Busca inteira numa versão reduzida, para movimentos maiores. */
    private fun coarse(from: Plane, to: Plane): Pair<Float, Float> {
        val score = FloatArray(13 * 13)
        Parallel.ranges(score.size) { first, end ->
            for (n in first until end) {
                val dx = n % 13 - 6
                val dy = n / 13 - 6
                var s = 0f
                var y = 12
                while (y < from.h - 12) {
                    var x = 12
                    while (x < from.w - 12) {
                        s += abs(from.v[y * from.w + x] - to.v[(y + dy) * to.w + x + dx])
                        x += 5
                    }
                    y += 5
                }
                // em empate (cena lisa) prefere não se mexer
                score[n] = s * (1f + (abs(dx) + abs(dy)) * 0.02f)
            }
        }
        var best = 6 * 13 + 6
        for (n in score.indices) if (score[n] < score[best]) best = n
        return (best % 13 - 6).toFloat() to (best / 13 - 6).toFloat()
    }

    /** Lucas-Kanade de translação: acha s tal que from(p) ≈ to(p + s). */
    private fun align(from: Plane, to: Plane, gx: Plane, gy: Plane, start: Pair<Float, Float>, iterations: Int): Pair<Float, Float> {
        var sx = start.first
        var sy = start.second
        repeat(iterations) {
            var xx = 0f
            var xy = 0f
            var yy = 0f
            var xe = 0f
            var ye = 0f
            var y = 6
            while (y < from.h - 6) {
                var x = 6 + (y and 1)
                while (x < from.w - 6) {
                    val px = x + sx
                    val py = y + sy
                    if (px > 1f && py > 1f && px < to.w - 2f && py < to.h - 2f) {
                        val a = gx.bilinear(px, py)
                        val b = gy.bilinear(px, py)
                        val e = from.v[y * from.w + x] - to.bilinear(px, py)
                        xx += a * a; xy += a * b; yy += b * b; xe += a * e; ye += b * e
                    }
                    x += 2
                }
                y += 2
            }
            val damp = (xx + yy) * 0.001f + 1e-6f
            xx += damp; yy += damp
            val det = xx * yy - xy * xy
            if (det <= 1e-12f) return sx to sy
            sx += (0.8f * (yy * xe - xy * ye) / det).coerceIn(-1f, 1f)
            sy += (0.8f * (xx * ye - xy * xe) / det).coerceIn(-1f, 1f)
        }
        return sx to sy
    }

    private companion object {
        const val PRIOR = 0.08f
        // peso pela distância (ao quadrado, x64) entre a amostra e o centro do pixel fino
        val gauss = FloatArray(160) { exp(-(it / 64f) / (2f * 0.45f * 0.45f)) }
    }
}
