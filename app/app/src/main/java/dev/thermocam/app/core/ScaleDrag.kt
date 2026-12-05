package dev.thermocam.app.core

import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Faixa escolhida arrastando o dedo na barra da escala. [a] e [b] são posições de 0 (frio) a 1 (quente)
 * numa barra que vai de [lo] a [hi]. Devolve null quando o trecho é curto demais para ser uma escala.
 */
fun draggedRange(lo: Float, hi: Float, a: Float, b: Float): Pair<Float, Float>? {
    fun at(f: Float) = ((lo + f.coerceIn(0f, 1f) * (hi - lo)) * 10).roundToInt() / 10f
    val from = at(min(a, b))
    val to = at(max(a, b))
    return if (to - from < 0.45f) null else from to to
}
