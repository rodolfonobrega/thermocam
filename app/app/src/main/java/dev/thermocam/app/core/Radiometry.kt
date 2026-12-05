package dev.thermocam.app.core

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.pow

/*
 * Conversão do valor bruto em °C, reescrita a partir da análise do aplicativo original
 * (variante inteira). Conferida contra 9 pontos de 3 fotos dele: diferença máxima de 0,19 °C.
 * Ramos que esta calibração não usa NÃO foram portados e geram Unsupported em vez de um número errado.
 */

class Unsupported(message: String) : Exception(message)

class Calibration(val bytes: ByteArray) {
    private val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)

    init {
        if (bytes.size < 14336) throw Unsupported("arquivo de calibração incompleto")
        if (int(0) != 0x404) throw Unsupported("versão de calibração desconhecida")
        if (int(2) !in 0x50..0x57) throw Unsupported("tipo de sensor ainda não suportado")
    }

    fun int(index: Int) = buf.getInt(index * 4)
    fun long(index: Int) = buf.getLong(index * 4)

    /** O número de série da câmera está gravado dentro do arquivo. */
    fun belongsTo(serial: String) =
        serial.length >= 6 && String(bytes, Charsets.ISO_8859_1).contains(serial)

    val serial: String
        get() = Regex("[A-Z]{2}[0-9]{7}").findAll(String(bytes, Charsets.ISO_8859_1)).lastOrNull()?.value ?: "?"
}

data class Environment(
    val emissivity: Double = 0.95,
    val distanceM: Double = 0.9,
    val reflectedC: Double = 25.0,
    /** null = automático (temperatura interna da câmera menos 1 °C). */
    val ambientC: Double? = null,
    val humidity: Int = 60,
    /** Ajuste do usuário (calibração com referências): T = lida * gain + offset. */
    val gain: Double = 1.0,
    val offsetC: Double = 0.0,
)

private const val KELVIN = 0x111266 / 4096.0

private fun expQ8(x: Long): Long {
    val whole = exp((x shr 14).toDouble())
    val frac = floor(exp((x and 0x3fff).toDouble() / 16384.0) * 16384.0)
    return (whole * frac * 0.015625).toLong()
}

class Radiometry(val calibration: Calibration) {
    private class Model(
        val base: Long, val invResponse: Long, val r: Long, val b: Long, val o: Long, val f: Long,
        val tMin: Int, val tMax: Int,
    )

    private fun model(m: FrameMeta): Model {
        val c = calibration
        val g = m.gain
        val f = m.range
        if (g !in 0..1 || f !in 0..3) throw Unsupported("faixa de medição desconhecida")
        val scale = c.int(0x2b10 / 4)
        if (scale != 1 || c.int(0x2b14 / 4) != 0) throw Unsupported("escala de metadados diferente")
        val cav = m.cavity.toLong()
        val tCal = c.int(g * 5 + f + 0x9b).toLong()
        if (tCal !in 1..5000) throw Unsupported("a calibração não cobre esta faixa")

        var d = cav - tCal
        val l1: Double
        val l2: Double
        if (kotlin.math.abs(d) < 0x2ef) { d *= 2; l1 = 1e6; l2 = 1e12 } else { d /= 10; l1 = 5e4; l2 = 2.5e9 }
        var k = g * 0x50 + f * 0x10
        val r1 = (d.toDouble() * d * c.long(k + 0x936) / l2).toLong() +
            (c.long(k + 0x934).toDouble() * d / l1).toLong() + (1L shl 32)
        val r2 = (d.toDouble() * d * c.long(k + 0x93a) / l2).toLong() +
            (c.long(k + 0x938).toDouble() * d / l1).toLong()
        if (r2 !in -0x1ff..0x1ff) throw Unsupported("resposta quadrática ainda não suportada")
        if (r1 <= 0) throw Unsupported("resposta do sensor inválida")

        k = g * 0x55 + f * 0x11
        val rc = c.int(k + 0x195).toLong()
        val b = c.int(k + 0x196).toLong()
        val oc = c.int(k + 0x197).toLong()
        val fc = c.int(k + 0x198).toLong()
        if (rc <= 0 || b <= 0) throw Unsupported("a calibração não cobre esta faixa")
        k = g * 0x2d + f * 9
        val c0 = c.int(k + 0x33e).toLong()
        val c1 = c.int(k + 0x33f).toLong()
        val r = (rc * c1) shr 20
        val o = (oc * c1 + c0 * 0x1000) shr 20
        fun q8(v: Long) = (if (v < 0) v + 0xff else v) shr 8
        fun blackBody(t: Long): Long {
            val e = expQ8(b * 1000 / (t * 20 + 273150)) - fc
            if (e <= 0) throw Unsupported("curva de calibração inválida")
            return r / e
        }
        val baseCal = blackBody(tCal) + q8(o)
        if (maxOf(c.int(0x2b18 / 4), 10) != 1000) throw Unsupported("lente com transmissão diferente")
        val o2 = o - baseCal * 256
        val iv = blackBody(cav) + q8(o2)
        val delta = ((r1 + r2 * iv) * iv) shr 32
        k = g * 0x28 + f * 8
        if (listOf(0x7a4, 0x7a5, 0x7a6, 0x7a9).any { c.int(k + it) != 0 })
            throw Unsupported("compensação de aquecimento ainda não suportada")
        val coef = c.int(k + 0x7a7) * (cav - tCal) / 50 + c.int(k + 0x7a3)
        val base = baseCal - ((coef * delta) shr 14)
        return Model(
            base, ((1L shl 46).toDouble() / r1).toLong(), r, b, o2, fc,
            c.int(0x50 / 4 + g), c.int(0x64 / 4 + g),
        )
    }

    /** Transmissão da atmosfera em Q14 (cópia fiel da conta inteira original). */
    fun atmosphere(gain: Int, ambient50: Long, humidity: Int, distanceCm: Long): Int {
        val c = calibration
        val at = 0x21ac / 4 + gain * 8
        val p0 = c.int(at).toLong()
        val p1 = c.int(at + 1).toLong()
        val p2 = c.int(at + 2).toLong()
        var lv7 = (distanceCm - p2) * p1
        var lv6 = p0 * (distanceCm - p2)
        val lv5 = lv6 * 0x800000
        val lv1 = minOf(if (lv5 > 100000) lv7 else -lv7, 20000000L)
        lv7 = if (lv5 > 100000) lv6 else -lv6
        val u = ambient50 * ambient50 * 0x200 / 0x9c4
        var l4 = u * (ambient50 / 0x32)
        val poly = ((ambient50 * 0x5756 / 0x32) shr 7) + ((u * 0x138fb) shr 0x17) +
            ((l4 * 0x2b13) shr 0x1a) + (((ambient50 / 0x32) * l4 * 0x2988) shr 0x20) + 0x98d
        l4 = ((((lv7 * 0x3fe) shr 10) * humidity * poly / 0x1312d) * -0x826) shr 0x11
        val l12 = l4 * l4 * l4
        val l13 = (l12 shr 0x20) * l4
        val l10 = lv1 * 0x10
        val mul: Long
        val add: Long
        if (l10 > 320000000L) { mul = -0x2fd; add = 0x27df } else {
            val n = ATM_LIMITS.count { l10 > it }
            mul = ATM_MUL[n]; add = ATM_ADD[n]
        }
        val l6 = lv7 * -0x9a / 100000
        val l7 = l6 * l6 * l6
        val l8 = l7 * l6
        val a = (((mul * ((lv1 * 0x1fd1) shr 0xd) / 100000) shr 6) + add) and 0xffffffffL
        val e1 = l4 + ((l4 * l4) shr 0x11) + (l12 shr 0x21) / 3 + (l13 shr 0x13) / 3 + ((l13 * l4) shr 0x23) / 15 + 0x10000
        val e2 = l6 + ((l6 * l6) shr 0xf) + (l7 shr 0x1d) / 3 + (l8 shr 0x2d) / 3 + ((l8 * l6) shr 0x3b) / 15 + 0x4000
        var v = ((a * e1) shr 0x10) * (e2 and 0xffffffffL)
        if (v < 0 || v >= 0x10004000L) throw Unsupported("distância/umidade fora do alcance da correção")
        v = v shr 0xe
        if (lv5 < 0x186a1) v = (((0x4000 - v) * 3) shr 1) + 0x4000
        if (v <= 0) throw Unsupported("atmosfera opaca demais nesta distância")
        return v.toInt()
    }

    /** Tabela bruto (0..16383) -> °C para as condições deste quadro. */
    fun table(meta: FrameMeta, env: Environment, out: FloatArray = FloatArray(16384)): FloatArray {
        val m = model(meta)
        val ambient = env.ambientC ?: (meta.cavityC - 1.0)
        val ambient50 = (floor(ambient * 10000).toLong() + 5) / 200
        val distanceCm = ((floor(env.distanceM.coerceIn(0.1, 50.0) * 10000).toLong() + 5) / 10) / 10
        val tau = atmosphere(meta.gain, ambient50, env.humidity.coerceIn(0, 100), distanceCm)
            .coerceAtMost(0x4000) / 16384.0
        val emissivity = env.emissivity.coerceIn(0.05, 1.0)
        val epsTau = emissivity * tau
        val ta4 = (ambient50 / 50.0 + KELVIN).pow(4)
        val tr4 = (env.reflectedC + KELVIN).pow(4)
        val p0 = ta4 * (0x7b / 4096.0) - (ta4 * (1 - tau) + tr4 * (tau - epsTau))
        for (raw in out.indices) {
            val g = ((raw - m.base) * m.invResponse) shr 14
            val den = g * 256 - m.o
            val t8 = if (den <= 0) m.tMin else {
                val num = m.r - ((m.f * m.o) shr 8) + m.f * g
                val ratio = num.toDouble() / den
                if (ratio <= 1.0) m.tMax
                else ((m.b / 16384.0 / ln(ratio) * 256).toInt() - 0x11126).coerceIn(m.tMin, m.tMax)
            }
            val tbb = t8 / 256.0 + KELVIN
            val t4 = ((0xf85 / 4096.0) * tbb.pow(4) + p0) / epsTau
            val c = if (t4 > 0) t4.pow(0.25) - KELVIN else -KELVIN
            out[raw] = (c * env.gain + env.offsetC).toFloat()
        }
        return out
    }

    private companion object {
        val ATM_LIMITS = longArrayOf(300000, 0xc3500, 0x186a00, 0x30d400, 0x7a1200, 0xf42400, 0x1e84800, 0x4c4b400, 0x9896800)
        val ATM_MUL = longArrayOf(-78643, -69905, -50332, -41943, -21671, -11115, -6711, -3426, -1552, -765)
        val ATM_ADD = longArrayOf(16384, 16357, 16204, 16073, 15439, 14615, 13926, 12900, 11436, 10207)
    }
}
