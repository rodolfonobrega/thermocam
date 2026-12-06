package dev.thermocam.app.core

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

data class Pt(val x: Float, val y: Float)

enum class ShapeKind { POINT, RECT, ELLIPSE, POLYGON, LINE }

/** Forma desenhada pelo usuário, em coordenadas do sensor. */
data class Shape(val id: Int, val kind: ShapeKind, val points: List<Pt>, val name: String = "",
    /** alarmes só desta marcação, em °C */
    val above: Float? = null, val below: Float? = null,
) {
    /** Nome mostrado; [label] continua sendo a chave fixa nos gráficos e planilhas. */
    val title get() = name.ifBlank { label }

    val isArea get() = kind == ShapeKind.RECT || kind == ShapeKind.ELLIPSE || kind == ShapeKind.POLYGON

    val label get() = when (kind) {
        ShapeKind.POINT -> "P$id"
        ShapeKind.LINE -> "L$id"
        else -> "A$id"
    }

    fun contains(x: Float, y: Float): Boolean {
        if (points.size < 2) return false
        val a = points[0]
        val b = points[1]
        return when (kind) {
            ShapeKind.RECT -> x >= min(a.x, b.x) && x <= max(a.x, b.x) && y >= min(a.y, b.y) && y <= max(a.y, b.y)
            ShapeKind.ELLIPSE -> {
                val rx = max(abs(a.x - b.x) / 2f, 0.5f)
                val ry = max(abs(a.y - b.y) / 2f, 0.5f)
                val dx = (x - (a.x + b.x) / 2f) / rx
                val dy = (y - (a.y + b.y) / 2f) / ry
                dx * dx + dy * dy <= 1f
            }
            ShapeKind.POLYGON -> {
                var inside = false
                var j = points.size - 1
                for (i in points.indices) {
                    val p = points[i]
                    val q = points[j]
                    if ((p.y > y) != (q.y > y) && x < (q.x - p.x) * (y - p.y) / (q.y - p.y) + p.x) inside = !inside
                    j = i
                }
                inside
            }
            else -> false
        }
    }

    fun moved(dx: Float, dy: Float) = copy(points = points.map {
        Pt((it.x + dx).coerceIn(0f, SENSOR_W.toFloat()), (it.y + dy).coerceIn(0f, SENSOR_H.toFloat()))
    })
}

data class Reading(val x: Int, val y: Int, val value: Float)

class Stats(val min: Reading, val max: Reading, val average: Float, val count: Int, val profile: FloatArray? = null)

/** As medições sempre usam os pixels reais do sensor, nunca os interpolados. */
object Measure {
    fun mask(shapes: List<Shape>): BooleanArray? {
        val areas = shapes.filter { it.isArea }
        if (areas.isEmpty()) return null
        return BooleanArray(PIXELS) { i ->
            val x = i % SENSOR_W + 0.5f
            val y = i / SENSOR_W + 0.5f
            areas.any { it.contains(x, y) }
        }
    }

    fun whole(p: Plane): Stats = collect(p) { _, _ -> true }!!

    /**
     * Máxima e mínima entre os pixels que cabem em [lo, hi]. A borda borrada (3 pixels) do que passa
     * bem do limite não conta, senão a "máxima" seria sempre o contorno do objeto quente que ficou de
     * fora. O que passa só um pouco não apaga a vizinhança: o próprio objeto continua valendo.
     */
    /** Última posição escolhida de cada extremo, para a marca não pular entre pixels praticamente iguais. */
    class Hold { var high: Reading? = null; var low: Reading? = null; fun clear() { high = null; low = null } }

    /**
     * Com [hold], a marca fica onde estava enquanto esse pixel ainda cabe na escala e vale quase o mesmo
     * (até [tolerance]) que o melhor candidato. Sem isso, uma escala que corta uma região contínua, ou
     * uma parede cheia de pixels iguais, faz o extremo saltar de lugar a cada quadro por causa do ruído.
     */
    fun within(p: Plane, lo: Float, hi: Float, hold: Hold? = null, tolerance: Float = 0f): Pair<Reading?, Reading?> {
        val margin = max(2f, (hi - lo) * 0.15f)
        fun best(high: Boolean): Reading? {
            val outside = Plane(p.w, p.h, FloatArray(p.v.size) { if (if (high) p.v[it] > hi + margin else p.v[it] < lo - margin) 1f else 0f })
            val near = boxBlur(outside, 3)
            var at = -1
            for (i in p.v.indices) {
                val v = p.v[i]
                if (v < lo || v > hi || near.v[i] > 0.01f) continue
                if (at < 0 || (if (high) v > p.v[at] else v < p.v[at])) at = i
            }
            val previous = if (high) hold?.high else hold?.low
            if (previous != null && at >= 0 && previous.x in 0 until p.w && previous.y in 0 until p.h) {
                val k = previous.y * p.w + previous.x
                if (p.v[k] >= lo - tolerance && p.v[k] <= hi + tolerance && near.v[k] <= 0.01f && abs(p.v[k] - p.v[at]) <= tolerance) at = k
            }
            return if (at < 0) null else Reading(at % p.w, at / p.w, p.v[at])
        }
        val result = best(true) to best(false)
        if (hold != null) { hold.high = result.first; hold.low = result.second }
        return result
    }

    fun of(p: Plane, s: Shape): Stats? = when (s.kind) {
        ShapeKind.POINT -> {
            val x = s.points[0].x.toInt().coerceIn(0, p.w - 1)
            val y = s.points[0].y.toInt().coerceIn(0, p.h - 1)
            val r = Reading(x, y, p.v[y * p.w + x])
            Stats(r, r, r.value, 1)
        }
        ShapeKind.LINE -> line(p, s.points[0], s.points[1])
        else -> collect(p) { x, y -> s.contains(x + 0.5f, y + 0.5f) }
    }

    private fun collect(p: Plane, include: (Int, Int) -> Boolean): Stats? {
        var lo = -1
        var hi = -1
        var sum = 0.0
        var n = 0
        for (y in 0 until p.h) for (x in 0 until p.w) {
            if (!include(x, y)) continue
            val i = y * p.w + x
            if (lo < 0 || p.v[i] < p.v[lo]) lo = i
            if (hi < 0 || p.v[i] > p.v[hi]) hi = i
            sum += p.v[i]
            n++
        }
        if (n == 0) return null
        fun reading(i: Int) = Reading(i % p.w, i / p.w, p.v[i])
        return Stats(reading(lo), reading(hi), (sum / n).toFloat(), n)
    }

    private fun line(p: Plane, a: Pt, b: Pt): Stats {
        val steps = max(1, max(abs(b.x - a.x), abs(b.y - a.y)).roundToInt())
        var lo: Reading? = null
        var hi: Reading? = null
        var sum = 0.0
        val profile = FloatArray(steps + 1) { i ->
            val x = (a.x + (b.x - a.x) * i / steps).toInt().coerceIn(0, p.w - 1)
            val y = (a.y + (b.y - a.y) * i / steps).toInt().coerceIn(0, p.h - 1)
            val v = p.v[y * p.w + x]
            if (lo == null || v < lo!!.value) lo = Reading(x, y, v)
            if (hi == null || v > hi!!.value) hi = Reading(x, y, v)
            sum += v
            v
        }
        return Stats(lo!!, hi!!, (sum / profile.size).toFloat(), profile.size, profile)
    }
}

class Anomaly(val x: Int, val y: Int, val delta: Float, val value: Float, val size: Int, val left: Int, val top: Int, val right: Int, val bottom: Int)

/**
 * Procura pequenas manchas mais quentes que o entorno (componentes ligados, fontes, rastreadores).
 */
fun findHotSpots(p: Plane, threshold: Float, maxSize: Int = 600, limit: Int = 8): List<Anomaly> {
    // fundo: média ampla, recalculada sem os próprios candidatos para não ser puxada por eles
    var background = boxBlur(p, 12)
    val clipped = Plane(p.w, p.h, FloatArray(p.v.size) { min(p.v[it], background.v[it] + threshold * 0.5f) })
    background = boxBlur(clipped, 12)
    val hot = BooleanArray(p.v.size) { p.v[it] - background.v[it] >= threshold }
    val found = ArrayList<Anomaly>()
    val stack = IntArray(p.v.size)
    for (start in p.v.indices) {
        if (!hot[start]) continue
        var top = 0
        stack[top++] = start
        hot[start] = false
        var size = 0
        var best = start
        var l = p.w
        var r = 0
        var t = p.h
        var b = 0
        while (top > 0) {
            val i = stack[--top]
            val x = i % p.w
            val y = i / p.w
            size++
            if (p.v[i] > p.v[best]) best = i
            l = min(l, x); r = max(r, x); t = min(t, y); b = max(b, y)
            fun push(j: Int) { if (hot[j]) { hot[j] = false; stack[top++] = j } }
            if (x > 0) push(i - 1)
            if (x < p.w - 1) push(i + 1)
            if (y > 0) push(i - p.w)
            if (y < p.h - 1) push(i + p.w)
        }
        if (size in 2..maxSize)
            found += Anomaly(best % p.w, best / p.w, p.v[best] - background.v[best], p.v[best], size, l, t, r, b)
    }
    return found.sortedByDescending { it.delta }.take(limit)
}

/** Primeiro alarme de marcação disparado: (marcação, true se passou do máximo, valor, limite). */
class ShapeAlarm(val shape: Shape, val high: Boolean, val value: Float, val limit: Float)

fun shapeAlarm(results: List<Pair<Shape, Stats>>): ShapeAlarm? {
    for ((s, st) in results) {
        s.above?.let { if (st.max.value >= it) return ShapeAlarm(s, true, st.max.value, it) }
        s.below?.let { if (st.min.value <= it) return ShapeAlarm(s, false, st.min.value, it) }
    }
    return null
}

/** Valor que representa a marcação numa comparação: média da área, ou o ponto / máximo da linha. */
fun representative(p: Pair<Shape, Stats>) = if (p.first.isArea) p.second.average else p.second.max.value

/** Dispara só na subida: o alarme precisa ficar quieto por um tempo antes de agir de novo. */
class AlarmEdge(private val quietMs: Long = 3000, private val cooldownMs: Long = 30000) {
    private var lastOn = Long.MIN_VALUE / 2
    private var lastFired = Long.MIN_VALUE / 2
    fun update(on: Boolean, now: Long): Boolean {
        if (!on) return false
        val rising = now - lastOn > quietMs && now - lastFired > cooldownMs
        lastOn = now
        if (rising) lastFired = now
        return rising
    }
}

/** Média dos 5x5 pixels do centro. */
fun centerPatch(p: Plane): Float {
    var sum = 0f
    for (y in -2..2) for (x in -2..2) sum += p.v[(SENSOR_H / 2 + y) * SENSOR_W + SENSOR_W / 2 + x]
    return sum / 25f
}
