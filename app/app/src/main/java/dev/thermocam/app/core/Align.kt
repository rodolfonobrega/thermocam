package dev.thermocam.app.core

import kotlin.math.abs
import kotlin.math.sqrt

/** Como a imagem da câmera comum se encaixa sobre o sensor térmico. */
data class Alignment(
    val quarter: Int = 0,
    val mirror: Boolean = false,
    val scale: Float = 1.4f,
    /** deslocamento em pixels do sensor térmico */
    val dx: Float = 0f,
    val dy: Float = 0f,
) {
    /** Ponto na imagem visível de tamanho w x h -> ponto no sensor térmico. */
    fun toSensor(x: Float, y: Float, w: Int, h: Int, out: FloatArray) {
        val turned = quarter % 2 != 0
        val k = scale * SENSOR_W / (if (turned) h else w).toFloat()
        val a = x - w / 2f
        val b = y - h / 2f
        var u: Float
        val v: Float
        when (((quarter % 4) + 4) % 4) {
            0 -> { u = a; v = b }
            1 -> { u = -b; v = a }
            2 -> { u = -a; v = -b }
            else -> { u = b; v = -a }
        }
        if (mirror) u = -u
        out[0] = u * k + SENSOR_W / 2f + dx
        out[1] = v * k + SENSOR_H / 2f + dy
    }

    /** Ponto do sensor térmico -> ponto na imagem visível de tamanho w x h. */
    fun toVisible(x: Float, y: Float, w: Int, h: Int, out: FloatArray) {
        val turned = quarter % 2 != 0
        val k = scale * SENSOR_W / (if (turned) h else w).toFloat()
        var u = (x - SENSOR_W / 2f - dx) / k
        val v = (y - SENSOR_H / 2f - dy) / k
        if (mirror) u = -u
        val a: Float
        val b: Float
        when (((quarter % 4) + 4) % 4) {
            0 -> { a = u; b = v }
            1 -> { a = v; b = -u }
            2 -> { a = -u; b = -v }
            else -> { a = -v; b = u }
        }
        out[0] = a + w / 2f
        out[1] = b + h / 2f
    }
}

/**
 * Zoom de [ratio] em volta do ponto ([pivotX], [pivotY]) do sensor (o que está sob ele fica parado) e depois
 * deslocamento ([moveX], [moveY]) em pixels do sensor, que é a unidade de dx e dy.
 */
fun Alignment.adjusted(ratio: Float, pivotX: Float, pivotY: Float, moveX: Float, moveY: Float): Alignment {
    val newScale = (scale * ratio).coerceIn(0.5f, MAX_SCALE)
    val r = newScale / scale
    val cx = SENSOR_W / 2f
    val cy = SENSOR_H / 2f
    return copy(
        scale = newScale,
        dx = (pivotX - cx - r * (pivotX - cx - dx) + moveX).coerceIn(-100f, 100f),
        dy = (pivotY - cy - r * (pivotY - cy - dy) + moveY).coerceIn(-100f, 100f),
    )
}

fun gradient(p: Plane): Plane {
    val g = Plane(p.w, p.h)
    for (y in 1 until p.h - 1) for (x in 1 until p.w - 1) {
        val i = y * p.w + x
        g.v[i] = abs(p.v[i + 1] - p.v[i - 1]) + abs(p.v[i + p.w] - p.v[i - p.w])
    }
    return g
}

/**
 * Alinhamento automático: procura orientação, zoom e deslocamento em que as bordas das duas
 * imagens mais coincidem. Devolve null se a cena não tiver bordas suficientes.
 */
val ALL_ORIENTATIONS: List<Pair<Int, Boolean>> = (0..3).flatMap { q -> listOf(q to false, q to true) }

/**
 * Junta os resultados de vários quadros e só aceita o que se repete: com a cena sem contorno cada quadro
 * devolve um encaixe diferente e sem sentido; com contorno de verdade os quadros concordam.
 * Devolve a mediana do maior grupo (mesma orientação, zoom e deslocamento parecidos) e a confiança,
 * ou null se menos de [need] quadros concordarem.
 */
fun alignConsensus(results: List<Pair<Alignment, Float>>, total: Int, need: Int = 3, floor: Float = 0.30f, strong: Float = 0.36f): Pair<Alignment, Float>? {
    val usable = results.filter { it.second >= floor }
    var group: List<Pair<Alignment, Float>> = emptyList()
    for (center in usable) {
        val c = center.first
        val members = usable.filter { (a, _) ->
            a.quarter == c.quarter && a.mirror == c.mirror && a.scale / c.scale in 0.94f..1.06f &&
                abs(a.dx - c.dx) <= 6f && abs(a.dy - c.dy) <= 24f
        }
        if (members.size > group.size || (members.size == group.size && members.sumOf { it.second.toDouble() } > group.sumOf { it.second.toDouble() })) group = members
    }
    if (group.size < need) return null
    // um encaixe falso pode se repetir quadro a quadro numa cena parada, mas com nota baixa
    if (group.map { it.second }.sorted()[group.size / 2] < strong) return null
    fun median(f: (Alignment) -> Float): Float = group.map { f(it.first) }.sorted().let { (it[(it.size - 1) / 2] + it[it.size / 2]) / 2f }
    val first = group.first().first
    val a = Alignment(first.quarter, first.mirror, median { it.scale }, median { it.dx }, median { it.dy })
    val confidence = group.map { it.second }.sorted().let { it[it.size / 2] } * group.size / total
    return a to confidence
}

/**
 * Alinha a partir de vários quadros. Tenta primeiro manter giro e espelho de [current]; se os quadros não
 * concordarem nessa orientação, procura nas oito (o que estava salvo pode ser uma orientação errada de
 * antes). Em qualquer caso o resultado só vale com consenso e nota boa.
 */
/**
 * Alinha a partir de vários quadros, na [orientation] dada (giro e espelho não mudam com a cena: a térmica
 * e as lentes ficam presas ao celular). Só vale com consenso e nota boa.
 */
fun alignFrames(frames: List<Pair<Plane, Plane>>, current: Alignment, orientation: Pair<Int, Boolean>): Pair<Alignment, Float>? =
    alignConsensus(frames.mapNotNull { (t, v) -> autoAlign(t, v, listOf(orientation), current.copy(quarter = orientation.first, mirror = orientation.second)) }, frames.size)

fun alignmentScore(thermal: Plane, visible: Plane, a: Alignment): Float? = EdgeMatch.of(thermal, visible, 1)?.score(a)

const val MAX_SCALE = 3.1f

/** Os melhores [n] pontos que não são vizinhos uns dos outros (mesma orientação, longe em zoom ou deslocamento). */
fun distinctPeaks(sorted: List<Pair<Alignment, Float>>, n: Int): List<Pair<Alignment, Float>> {
    val out = ArrayList<Pair<Alignment, Float>>()
    for (c in sorted) {
        val a = c.first
        if (out.none { (b, _) -> a.quarter == b.quarter && a.mirror == b.mirror && abs(a.dx - b.dx) < 18f && abs(a.dy - b.dy) < 18f && a.scale / b.scale in 0.88f..1.14f }) out += c
        if (out.size == n) break
    }
    return out
}

fun autoAlign(thermal: Plane, visible: Plane, orientations: List<Pair<Int, Boolean>> = ALL_ORIENTATIONS, start: Alignment? = null, minScore: Float = 0.12f): Pair<Alignment, Float>? {
    val coarse = EdgeMatch.of(thermal, visible, 3) ?: return null
    val fine = EdgeMatch.of(thermal, visible, 1) ?: return null
    val candidates = ArrayList<Pair<Alignment, Float>>()
    for ((quarter, mirror) in orientations) {
        val grid = ArrayList<Pair<Alignment, Float>>()
        var scale = 0.9f
        while (scale <= MAX_SCALE) {
            for (dy in -48..48 step 6) for (dx in -64..64 step 6) {
                val a = Alignment(quarter, mirror, scale, dx.toFloat(), dy.toFloat())
                grid += a to coarse.score(a)
            }
            scale *= 1.09f
        }
        // vários picos distintos por orientação: o melhor da grade nem sempre é o encaixe certo
        for (c in distinctPeaks(grid.sortedByDescending { it.second }, 3)) candidates += c
    }
    if (start != null && (start.quarter to start.mirror) in orientations) candidates += start to coarse.score(start)
    var winner: Pair<Alignment, Float>? = null
    for ((seed, _) in distinctPeaks(candidates.sortedByDescending { it.second }, 5)) {
        var best = seed
        for (match in listOf(coarse, fine)) {
            var value = match.score(best)
            var move = 4f
            var zoom = 0.05f
            repeat(5) {
                var improved = true
                while (improved) {
                    improved = false
                    for (c in listOf(best.copy(dx = best.dx + move), best.copy(dx = best.dx - move), best.copy(dy = best.dy + move),
                        best.copy(dy = best.dy - move), best.copy(scale = best.scale * (1 + zoom)), best.copy(scale = best.scale / (1 + zoom)))) {
                        if (c.scale !in 0.5f..MAX_SCALE || abs(c.dx) > 70f || abs(c.dy) > 56f) continue
                        val s = match.score(c)
                        if (s > value + 1e-5f) { best = c; value = s; improved = true }
                    }
                }
                move /= 2; zoom /= 2
            }
        }
        val value = fine.score(best)
        if (winner == null || value > winner.second) winner = best to value
    }
    return winner?.takeIf { it.second >= minScore }
}

private class EdgeMatch(private val v: Plane, private val index: IntArray, private val tv: FloatArray, private val tVar: Float) {
    private val point = FloatArray(2)
    private val vv = FloatArray(index.size)

    fun score(a: Alignment): Float {
        var sum = 0f
        var inside = 0
        for (i in index.indices) {
            a.toVisible((index[i] % SENSOR_W) + 0.5f, (index[i] / SENSOR_W) + 0.5f, v.w, v.h, point)
            val ok = point[0] >= 0 && point[1] >= 0 && point[0] < v.w - 1 && point[1] < v.h - 1
            vv[i] = if (ok) { inside++; v.bilinear(point[0], point[1]) } else 0f
            sum += vv[i]
        }
        if (inside < index.size * 0.7f) return -1f
        val mean = sum / index.size
        var cross = 0f
        var variance = 0f
        for (i in index.indices) { val d = vv[i] - mean; cross += tv[i] * d; variance += d * d }
        return if (variance < 1e-6f) -1f else cross / sqrt(tVar * variance)
    }

    companion object {
        fun of(thermal: Plane, visible: Plane, blur: Int): EdgeMatch? {
            fun edges(p: Plane, radius: Int): Plane {
                val g = gradient(p)
                for (i in g.v.indices) g.v[i] = sqrt(g.v[i])
                return boxBlur(g, radius)
            }
            val t = edges(thermal, blur)
            val v = edges(visible, (visible.w * blur / 200).coerceAtLeast(1))
            val xs = ArrayList<Int>()
            for (y in 6 until SENSOR_H - 6 step 3) for (x in 6 until SENSOR_W - 6 step 3) xs += y * SENSOR_W + x
            val index = xs.toIntArray()
            val tv = FloatArray(index.size) { t.v[index[it]] }
            val mean = tv.average().toFloat()
            var variance = 0f
            for (i in tv.indices) { tv[i] -= mean; variance += tv[i] * tv[i] }
            return if (variance < 1e-6f) null else EdgeMatch(v, index, tv, variance)
        }
    }
}
