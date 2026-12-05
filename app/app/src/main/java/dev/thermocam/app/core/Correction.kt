package dev.thermocam.app.core

import kotlin.math.abs

/** Ajuste do usuário com um ou dois pontos de referência: T = lida * gain + offset. */
class Correction(val gain: Double, val offset: Double, val pending: Pair<Double, Double>?) {
    companion object {
        fun next(env: Environment, first: Pair<Double, Double>?, shown: Double, real: Double): Correction {
            val read = (shown - env.offsetC) / env.gain // leitura sem a correção atual
            if (first != null && abs(read - first.first) >= 10.0) {
                val gain = ((real - first.second) / (read - first.first)).coerceIn(0.8, 1.2)
                return Correction(gain, real - gain * read, null)
            }
            return Correction(1.0, real - read, read to real)
        }
    }
}
