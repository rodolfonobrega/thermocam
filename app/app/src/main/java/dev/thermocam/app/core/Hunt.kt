package dev.thermocam.app.core

/** Só confirma um valor que se manteve por [hold] ms: um quadro isolado de ruído não conta. */
class Sustain(private val hold: Long = 1000) {
    private val window = ArrayDeque<Pair<Long, Float>>()

    fun reset() = window.clear()

    /** O menor valor do último intervalo, ou null enquanto ele não estiver completo. */
    fun floor(value: Float, now: Long): Float? {
        if (window.isNotEmpty() && now - window.last().first > hold) window.clear()
        window.addLast(now to value)
        while (window.size > 1 && now - window[1].first >= hold) window.removeFirst()
        return if (now - window.first().first >= hold) window.minOf { it.second } else null
    }
}

enum class Record { FIRST, HIGH, LOW }

/** Avisa quando a máxima (ou a mínima) supera o recorde por pelo menos o passo pedido. */
class RecordHunt(private val high: Boolean, private val low: Boolean, private val quiet: Long = 5000) {
    private val top = Sustain()
    private val bottom = Sustain()
    var best: Float? = null; private set
    var worst: Float? = null; private set
    private var last = 0L

    fun restart() { top.reset(); bottom.reset(); best = null; worst = null }

    /** O primeiro valor estável também é avisado: é o ponto de partida. */
    fun update(max: Float, min: Float, now: Long, step: Float): Record? {
        val hot = top.floor(max, now)
        val cold = bottom.floor(-min, now)?.let { -it }
        if (hot == null || cold == null) return null
        val record = best
        if (record == null) { best = hot; worst = cold; last = now; return Record.FIRST }
        if (now - last < quiet) return null
        if (high && hot >= record + step) { best = hot; last = now; return Record.HIGH }
        if (low && cold <= worst!! - step) { worst = cold; last = now; return Record.LOW }
        return null
    }
}

/** Quantos pixels reais caem na faixa escolhida na aba Faixa. */
fun pixelsInRange(p: Plane, o: ImageOptions): Int {
    val lo = minOf(o.isoLo, o.isoHi)
    val hi = maxOf(o.isoLo, o.isoHi)
    return p.v.count {
        when (o.isoMode) {
            IsoMode.OFF -> false
            IsoMode.ABOVE -> it >= o.isoLo
            IsoMode.BELOW -> it <= o.isoLo
            IsoMode.BETWEEN -> it in lo..hi
            IsoMode.OUTSIDE -> it < lo || it > hi
        }
    }
}

/** Mancha mínima (3x3 pixels) para a faixa valer. */
const val RANGE_PIXELS = 9
