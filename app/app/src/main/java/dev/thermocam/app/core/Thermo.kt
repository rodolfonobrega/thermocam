package dev.thermocam.app.core

import kotlin.math.ln
import kotlin.math.pow

/** Ponto de orvalho (Magnus), em °C: abaixo dele o vapor do ar condensa na superfície. */
fun dewPoint(airC: Double, humidity: Double): Double {
    val g = ln(humidity.coerceIn(1.0, 100.0) / 100.0) + 17.62 * airC / (243.12 + airC)
    return 243.12 * g / (17.62 - g)
}

/** Superfície em que a umidade relativa chega a 80%: a partir daí o mofo consegue crescer. */
fun moldPoint(airC: Double, humidity: Double) = dewPoint(airC, humidity / 0.8)

const val TAPE_EMISSIVITY = 0.95

/**
 * Emissividade de um material comparando-o com fita isolante na mesma temperatura. As duas leituras
 * são feitas com os mesmos ajustes, e [reflectedC] é a temperatura refletida. null se não der para saber.
 */
fun estimateEmissivity(tapeRead: Double, materialRead: Double, reflectedC: Double): Double? {
    fun p(c: Double) = (c + 273.15).pow(4)
    val tape = p(tapeRead) - p(reflectedC)
    if (kotlin.math.abs(tapeRead - reflectedC) < 3.0) return null
    return (TAPE_EMISSIVITY * (p(materialRead) - p(reflectedC)) / tape).takeIf { it in 0.02..1.1 }?.coerceIn(0.05, 1.0)
}

/** Velocidade de mudança em unidades por minuto (reta ajustada). times em milissegundos. */
fun ratePerMinute(times: LongArray, values: FloatArray): Float? {
    val n = minOf(times.size, values.size)
    if (n < 8 || times[n - 1] - times[0] < 8000) return null
    var st = 0.0; var sv = 0.0
    for (i in 0 until n) { st += (times[i] - times[0]) / 60000.0; sv += values[i] }
    val mt = st / n; val mv = sv / n
    var up = 0.0; var down = 0.0
    for (i in 0 until n) { val d = (times[i] - times[0]) / 60000.0 - mt; up += d * (values[i] - mv); down += d * d }
    return if (down <= 0) null else (up / down).toFloat()
}
