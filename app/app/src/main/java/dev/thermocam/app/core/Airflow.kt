package dev.thermocam.app.core

import kotlin.math.max

enum class FlowView(val label: String) {
    NOW("Instantânea"), PEAK("Acumulada"), RATE("Dinâmica")
}

val flowPalette = Palette("Resfriamento", "Vermelho indica maior resfriamento",
    0x050914, 0x1555ed, 0x00bfab, 0x65de49, 0xffdb22, 0xff7821, 0xe62316)

/** Mapas em coordenadas da referência. Valores positivos indicam perda de calor na superfície. */
class Airflow {
    private var base: Plane? = null
    private var count = 0
    private var start = 0L
    private var sampleAt = 0L
    private var previous: Plane? = null
    private var filtered: Plane? = null
    private var peak: Plane? = null
    private var rate: Plane? = null
    private var current: Plane? = null
    var status = "Aguardando imagem ao vivo"
        private set

    fun map(p: Plane, view: FlowView, now: Long, live: Boolean): Plane {
        if (live) update(boxBlur(p, 1), now)
        val result = when (view) {
            FlowView.NOW -> current
            FlowView.PEAK -> peak
            FlowView.RATE -> rate
        }
        return result?.copy() ?: Plane(p.w, p.h)
    }

    private fun update(p: Plane, now: Long) {
        val ref = base ?: p.copy().also { base = it; start = now }
        val elapsed = now - start
        val shift = if (count == 0) Shift(0, 0, 1f) else smallShift(ref, p)
        val dx = shift.dx
        val dy = shift.dy
        if (previous == null && elapsed < 3000L) {
            status = "Ventilador desligado · referência em ${3 - elapsed / 1000} s"
            count++
        } else if (previous == null) {
            previous = ref.copy()
            filtered = ref.copy()
            peak = Plane(p.w, p.h)
            current = Plane(p.w, p.h)
            rate = Plane(p.w, p.h)
            sampleAt = now
        }
        val dt = now - sampleAt
        val sample = dt >= 1000 && previous != null
        for (y in maxOf(0, -dy) until minOf(p.h, p.h - dy)) {
            for (x in maxOf(0, -dx) until minOf(p.w, p.w - dx)) {
                val i = y * p.w + x
                val v = p.v[i + dy * p.w + dx]
                if (previous == null) {
                    ref.v[i] += (v - ref.v[i]) / count
                    continue
                }
                val f = filtered!!.v
                f[i] += (v - f[i]) * 0.4f
                val drop = ref.v[i] - f[i]
                current!!.v[i] = if (drop >= 0.1f) drop else 0f
                peak!!.v[i] = max(peak!!.v[i], current!!.v[i])
                if (sample) {
                    val change = previous!!.v[i] - f[i]
                    rate!!.v[i] = if (change >= 0.1f) change * 1000f / dt else 0f
                }
            }
        }
        if (sample) { previous = filtered!!.copy(); sampleAt = now }
        if (previous != null) status = if (elapsed < 6000) "Referência pronta · ligue o ventilador" else "Resfriamento da superfície"
    }
}
