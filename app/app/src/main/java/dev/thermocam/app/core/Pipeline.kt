package dev.thermocam.app.core

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

enum class Contrast { LINEAR, EQUALIZE, DETAIL }
enum class ScaleMode { AUTO, LOCKED, MANUAL, AREAS, AROUND }
enum class IsoMode { OFF, ABOVE, BELOW, BETWEEN, OUTSIDE }
enum class IsoStyle { PAINT, ONLY, HIDE }
enum class SuperRes { OFF, BICUBIC, LANCZOS, MULTIFRAME }
enum class LiveMode { NORMAL, HOLD_MAX, HOLD_MIN, DIFFERENCE, AIRFLOW }

data class ImageOptions(
    val palette: Int = 0,
    val invert: Boolean = false,
    val contrast: Contrast = Contrast.DETAIL,
    val detail: Float = 0.5f,          // 0..1
    val brightness: Float = 0f,        // -0.5..0.5
    val gamma: Float = 1f,
    val temporal: Int = 2,             // 0..3
    val spatial: Boolean = true,
    val destripe: Boolean = true,
    val sharpen: Float = 0.2f,         // 0..1
    val superRes: SuperRes = SuperRes.BICUBIC,
    val factor: Int = 2,               // 2, 3 ou 4
    val scaleMode: ScaleMode = ScaleMode.AUTO,
    val manualLo: Float = 15f,
    val manualHi: Float = 40f,
    val aroundSpan: Float = 5f,        // ± em volta do centro
    val bands: Int = 0,                // 0 = cores contínuas; senão, número de degraus
    val minSpan: Float = 5f,
    val clipPercent: Float = 0f,
    val isoMode: IsoMode = IsoMode.OFF,
    val isoStyle: IsoStyle = IsoStyle.PAINT,
    val isoLo: Float = 25f,
    val isoHi: Float = 35f,
    val isoColor: Int = 0xff00e676.toInt(),
    val isolateAreas: Boolean = false,
    val liveMode: LiveMode = LiveMode.NORMAL,
    val flowView: FlowView = FlowView.NOW,
    val flowSpan: Float = 2f,
    val hotSpots: Boolean = false,
    val hotSpotDelta: Float = 1.5f,
)

class Output(
    val width: Int,
    val height: Int,
    val pixels: IntArray,
    /** Imagem medida (pixels reais do sensor), em °C ou, sem calibração, em valor bruto. */
    val values: Plane,
    val celsius: Boolean,
    val difference: Boolean,
    val frameStats: Stats,
    val scaleLo: Float,
    val scaleHi: Float,
    /** Cores da barra de escala, do menor para o maior valor, igualmente espaçadas em valor. */
    val legend: IntArray,
    val histogram: IntArray,
    val shapes: List<Pair<Shape, Stats>>,
    val hotSpots: List<Anomaly>,
    val note: String?,
    val framesUsed: Int,
    /** máxima e mínima a mostrar: as da imagem inteira ou, na análise por área, as das áreas */
    val shownMax: Reading = frameStats.max,
    val shownMin: Reading = frameStats.min,
    /** a máxima ou a mínima mostrada passa do limite da escala de cores */
    val above: Boolean = false,
    val below: Boolean = false,
    val flowStatus: String? = null,
    val perSecond: Boolean = false,
) {
    /** Rótulo de um limite da escala, com ▲ ou ▼ quando há leitura além dele. */
    fun limitLabel(high: Boolean, text: String, separator: String = "") =
        if (high && above) "▲$separator$text" else if (!high && below) "▼$separator$text" else text
}

private const val CURVE = 1024

class Pipeline {
    private val temporal = TemporalDenoiser()
    private val multi = MultiFrame()
    private val scaler = Scaler()
    private data class Scale(val lo: Float, val hi: Float, val curve: FloatArray, val contrast: Contrast)
    /** Trava guardada por unidade (°C ou bruto): um quadro sem °C não apaga a trava em °C. */
    private val locks = arrayOfNulls<Scale>(2)
    private var smoothLo = Float.NaN
    private var smoothHi = Float.NaN
    private var held: Plane? = null
    private var airflow = Airflow()
    private var flowEnv: Environment? = null
    private var reference: Plane? = null
    private var lastMode = LiveMode.NORMAL
    private var lastCelsius = false
    private var table: FloatArray? = null
    private var tableKey: Any? = null
    private var lastMeta: FrameMeta? = null
    private var lastFrame: ByteArray? = null
    private var lastSmoothed: FloatArray? = null
    var radiometry: Radiometry? = null
        set(value) { field = value; tableKey = null; table = null; lastMeta = null }

    /** keepLock: a mesma câmera voltando (app reaberto, cabo mexido) mantém a escala travada. */
    fun reset(keepLock: Boolean = false) {
        if (!keepLock) locks.fill(null)
        lastFrame = null; temporal.reset(); multi.reset(); held = null; reference = null; airflow = Airflow()
        smoothLo = Float.NaN; tableKey = null; table = null; lastMeta = null
    }

    /** Reinicia o pico/mínimo e toma o próximo quadro como nova referência da diferença. */
    fun restartHold() { held = null; reference = null; airflow = Airflow() }

    private fun temperatureTable(meta: FrameMeta, env: Environment): Pair<FloatArray?, String?> {
        val r = radiometry ?: return null to "Sem calibração: mostrando valores brutos"
        // durante o obturador os metadados não servem; mantém os anteriores
        val m = if (meta.busy) lastMeta ?: meta else meta.also { lastMeta = it }
        val key = Triple(m.cavity, m.range * 16 + m.gain, env)
        if (key != tableKey) {
            try {
                table = r.table(m, env, table ?: FloatArray(16384))
                tableKey = key
            } catch (e: Unsupported) {
                table = null; tableKey = null
                return null to "°C indisponível: ${e.message}"
            }
        }
        val warning = if (m.range != 1 || m.gain != 0) "Faixa de medição não conferida: confira com um termômetro" else null
        return table to warning
    }

    fun process(frame: ByteArray, o: ImageOptions, env: Environment, shapes: List<Shape>, still: Boolean = false): Output {
        val raw = rawPixels(frame)
        // congelado: reaproveita a média temporal do último quadro ao vivo
        val smoothed = if (!still) temporal.apply(raw, o.temporal).also { lastFrame = frame; lastSmoothed = it.copyOf() }
            else if (frame === lastFrame) lastSmoothed!!.copyOf()
            else FloatArray(PIXELS) { raw[it].toFloat() }
        val meta = FrameMeta.fromFrame(frame)
        val (lut, note) = temperatureTable(meta, env)
        val celsius = lut != null
        if (celsius != lastCelsius) { lastCelsius = celsius; held = null; reference = null; airflow = Airflow(); smoothLo = Float.NaN; multi.reset() }

        var sensor = Plane(SENSOR_W, SENSOR_H, smoothed)
        if (o.destripe) removeStripes(sensor, 6f)
        var values = if (lut == null) sensor else Plane(SENSOR_W, SENSOR_H, FloatArray(PIXELS) {
            val v = sensor.v[it].coerceIn(0f, 16382f)
            val i = v.toInt()
            lut[i] + (lut[i + 1] - lut[i]) * (v - i)
        })
        // "um passo" da unidade: 1 contagem bruta, ou cerca de 0,025 °C
        val unit = if (celsius) 0.025f else 1f

        if (o.liveMode != lastMode) { lastMode = o.liveMode; held = null; reference = null; airflow = Airflow(); smoothLo = Float.NaN; locks.fill(null); multi.reset() }
        val flow = o.liveMode == LiveMode.AIRFLOW
        when (o.liveMode) {
            LiveMode.AIRFLOW -> {
                if (flowEnv != env) { airflow = Airflow(); flowEnv = env }
                if (celsius) values = airflow.map(values, o.flowView, System.nanoTime() / 1_000_000L,
                    !still && !meta.busy)
            }
            LiveMode.NORMAL -> {}
            LiveMode.HOLD_MAX, LiveMode.HOLD_MIN -> {
                val h = held
                if (h == null) held = values.copy() else {
                    for (i in h.v.indices)
                        h.v[i] = if (o.liveMode == LiveMode.HOLD_MAX) max(h.v[i], values.v[i]) else min(h.v[i], values.v[i])
                }
                values = held!!.copy()
            }
            LiveMode.DIFFERENCE -> {
                val ref = reference ?: values.copy().also { reference = it }
                values = Plane(SENSOR_W, SENSOR_H, FloatArray(PIXELS) { values.v[it] - ref.v[it] })
            }
        }
        val difference = flow || o.liveMode == LiveMode.DIFFERENCE

        val stats = Measure.whole(values)
        val measured = shapes.mapNotNull { s -> Measure.of(values, s)?.let { s to it } }
        val hot = if (!flow && o.hotSpots) findHotSpots(values, if (celsius) o.hotSpotDelta else o.hotSpotDelta / unit) else emptyList()
        val areaMask = Measure.mask(shapes)

        // ---- escala ----
        val sample = if (o.scaleMode == ScaleMode.AREAS && areaMask != null)
            values.v.filterIndexed { i, _ -> areaMask[i] }.toFloatArray() else values.v.copyOf()
        sample.sort()
        val cut = (sample.size * o.clipPercent / 100f).toInt().coerceIn(0, sample.size / 3)
        var autoLo = sample[cut]
        var autoHi = sample[sample.size - 1 - cut]
        val minSpan = max(if (celsius) o.minSpan else o.minSpan / unit, unit)
        if (autoHi - autoLo < minSpan) {
            val mid = (autoHi + autoLo) / 2
            autoLo = mid - minSpan / 2; autoHi = mid + minSpan / 2
        }
        if (smoothLo.isNaN() || still) { smoothLo = autoLo; smoothHi = autoHi }
        else {
            // Inclui novos extremos imediatamente e suaviza só a contração.
            smoothLo = min(autoLo, smoothLo + (autoLo - smoothLo) * 0.18f)
            smoothHi = max(autoHi, smoothHi + (autoHi - smoothHi) * 0.18f)
        }
        val slot = if (celsius) 0 else 1
        val locked = locks[slot].takeIf { o.scaleMode == ScaleMode.LOCKED }
        var lo = smoothLo
        var hi = smoothHi
        when (o.scaleMode) {
            ScaleMode.LOCKED -> if (locked != null) { lo = locked.lo; hi = locked.hi }
            ScaleMode.MANUAL -> if (celsius && !difference) { lo = min(o.manualLo, o.manualHi - 0.1f); hi = o.manualHi }
            ScaleMode.AROUND -> {
                var sum = 0f
                for (y in -2..2) for (x in -2..2) sum += values.v[(SENSOR_H / 2 + y) * SENSOR_W + SENSOR_W / 2 + x]
                val half = max(if (celsius) o.aroundSpan else o.aroundSpan / unit, unit)
                lo = sum / 25f - half; hi = sum / 25f + half
            }
            else -> {}
        }
        if (difference && locked == null) {
            val m = max(abs(lo), abs(hi)); lo = -m; hi = m
        }
        if (flow && celsius) { lo = 0f; hi = o.flowSpan.coerceIn(0.5f, 10f) }
        val span = max(hi - lo, unit)
        val areaFocus = areaMask != null && (o.isolateAreas || o.scaleMode == ScaleMode.AREAS)
        val areas = if (areaFocus) measured.filter { it.first.isArea } else emptyList()
        val shownMax = if (areas.isEmpty()) stats.max else areas.maxBy { it.second.max.value }.second.max
        val shownMin = if (areas.isEmpty()) stats.min else areas.minBy { it.second.min.value }.second.min
        // folga das setas: o ruído em cima do limite (escala travada, arredondamento) não conta como fora
        val slack = max(if (celsius) 0.3f else 3f, span * 0.02f)

        // ---- curva de contraste (valor -> 0..1) ----
        val histogram = IntArray(64)
        for (v in values.v) {
            val i = ((v - lo) / span * 64f).toInt()
            if (i in 0..63) histogram[i]++
        }
        // A trava conserva também a equalização da última imagem exibida.
        val frozen = locked?.takeIf { it.contrast == o.contrast }
        val curve = frozen?.curve ?: FloatArray(CURVE + 1) { it / CURVE.toFloat() }
        // na escala fixa a mesma cor é a mesma temperatura: o contraste não pode redistribuir as cores pela cena
        val fixedTones = o.scaleMode == ScaleMode.MANUAL && o.contrast != Contrast.LINEAR
        if (frozen == null && o.contrast != Contrast.LINEAR && !difference && !fixedTones) {
            val bins = IntArray(CURVE)
            for (v in values.v) bins[((v - lo) / span * (CURVE - 1)).toInt().coerceIn(0, CURVE - 1)]++
            // equalização com teto: regiões enormes (fundo) não roubam todas as cores
            val plateau = max(4, PIXELS / CURVE * 3)
            var total = 0L
            for (i in bins.indices) { bins[i] = min(bins[i], plateau); total += bins[i] }
            val strength = if (o.contrast == Contrast.EQUALIZE) 0.9f else 0.35f
            var acc = 0L
            for (i in 0..CURVE) {
                val eq = acc.toFloat() / max(1L, total)
                curve[i] = curve[i] * (1 - strength) + eq * strength
                if (i < CURVE) acc += bins[i]
            }
        }

        locks[slot] = Scale(lo, lo + span, curve, o.contrast)

        // ---- resolução ----
        val multiFrame = o.superRes == SuperRes.MULTIFRAME && !still && o.liveMode == LiveMode.NORMAL
        val factor = if (o.superRes == SuperRes.OFF) 1 else o.factor.coerceIn(2, 4)
        val resampler = when (o.superRes) {
            SuperRes.OFF -> Resampler.NEAREST
            SuperRes.LANCZOS -> Resampler.LANCZOS
            else -> Resampler.BICUBIC
        }
        var shown = if (o.spatial && !multiFrame) smoothFlat(values, unit * 5f) else values
        val fine: Plane = if (multiFrame) smoothFlat(multi.process(values, unit * 4f), unit * 3f) else { multi.reset(); shown }
        if (multiFrame) shown = fine

        // ---- contraste, com realce de detalhe se pedido ----
        val base = when {
            flow || o.contrast != Contrast.DETAIL -> null
            // a base é lisa: calculada nos pixels reais e ampliada, custa bem menos
            multiFrame -> scaler.resize(guidedBase(values, 3, (unit * 24f).pow(2)), shown.w, shown.h, Resampler.BILINEAR)
            else -> guidedBase(shown, 3, (unit * 24f).pow(2))
        }
        fun mapped(v: Float): Float {
            val t = ((v - lo) / span).coerceIn(0f, 1f) * CURVE
            val i = t.toInt().coerceAtMost(CURVE - 1)
            return curve[i] + (curve[i + 1] - curve[i]) * (t - i)
        }
        val tone = Plane(shown.w, shown.h)
        if (base == null) for (i in tone.v.indices) tone.v[i] = mapped(shown.v[i])
        else {
            val gain = o.detail * 3.5f
            val limit = unit * 80f
            val noise = (unit * 5f).pow(2)
            for (i in tone.v.indices) {
                val d = shown.v[i] - base.v[i]
                // só amplifica o que está acima do ruído, e com limite para não criar halos nas bordas fortes
                val boosted = d * gain * (d * d / (d * d + noise))
                tone.v[i] = mapped(shown.v[i]) + boosted / (1f + abs(boosted) / limit) / span
            }
        }
        val width = SENSOR_W * factor
        val height = SENSOR_H * factor
        val large = scaler.resize(tone, width, height, resampler)
        if (o.sharpen > 0f && factor > 1) sharpen(large, o.sharpen * (if (multiFrame) 0.7f else 1.1f), if (factor > 2) 2 else 1)

        // ---- cores, isotermas e isolamento de áreas ----
        val palette = if (flow && celsius) flowPalette else PALETTES[o.palette.coerceIn(PALETTES.indices)]
        val gammaTable = FloatArray(1024) { if (flow) it / 1023f else ((it / 1023f).pow(1f / o.gamma.coerceIn(0.3f, 3f)) + o.brightness).coerceIn(0f, 1f) }
        val iso = !flow && o.isoMode != IsoMode.OFF
        val isolate = o.isolateAreas && areaMask != null
        val fineValues = if (iso) scaler.resize(if (multiFrame) fine else values, width, height,
            if (factor > 1) Resampler.BILINEAR else Resampler.NEAREST) else null
        val isoLo = min(o.isoLo, o.isoHi)
        val isoHi = max(o.isoLo, o.isoHi)
        val bands = if (flow) 0 else o.bands
        fun step(g: Float) = if (bands < 2) g else (min((g * bands).toInt(), bands - 1)) / (bands - 1f)
        val pixels = IntArray(width * height)
        Parallel.ranges(height) { from, to -> for (y in from until to) {
            val row = y * width
            val sy = (y / factor) * SENSOR_W
            for (x in 0 until width) {
                val i = row + x
                val g = gammaTable[(large.v[i] * 1023f).toInt().coerceIn(0, 1023)]
                var color = palette.color(step(g), !flow && o.invert)
                if (fineValues != null) {
                    val v = fineValues.v[i]
                    val match = when (o.isoMode) {
                        IsoMode.ABOVE -> v >= o.isoLo
                        IsoMode.BELOW -> v <= o.isoLo
                        IsoMode.BETWEEN -> v in isoLo..isoHi
                        IsoMode.OUTSIDE -> v < isoLo || v > isoHi
                        IsoMode.OFF -> true
                    }
                    when (o.isoStyle) {
                        IsoStyle.PAINT -> color = if (match) shade(o.isoColor, 0.45f + g * 0.55f) else gray(g)
                        IsoStyle.ONLY -> if (!match) color = gray(g * 0.45f)
                        IsoStyle.HIDE -> if (!match) color = 0xff000000.toInt()
                    }
                }
                if (isolate && !areaMask!![sy + x / factor]) color = gray(g * 0.3f)
                pixels[i] = color
            }
        } }

        // ---- barra de escala: inverte a curva para os rótulos continuarem lineares em valor ----
        val legend = IntArray(256) { palette.color(step(gammaTable[(mapped(lo + span * it / 255f) * 1023f).toInt().coerceIn(0, 1023)]), !flow && o.invert) }

        return Output(
            width, height, pixels, values, celsius, difference, stats, lo, lo + span, legend, histogram,
            measured, hot, note, if (multiFrame) multi.used + 1 else 1, shownMax, shownMin,
            shownMax.value > lo + span + slack,
            // no fluxo de ar o zero é o piso da escala: ruído abaixo dele não é leitura fora da faixa
            !flow && shownMin.value < lo - slack,
            when {
                !flow -> null
                !celsius -> "Fluxo indisponível sem calibração"
                still -> "Fluxo pausado · use a câmera ao vivo"
                meta.busy -> "Aguardando calibração"
                else -> airflow.status
            },
            flow && celsius && o.flowView == FlowView.RATE,
        )
    }

    private fun gray(g: Float): Int {
        val c = (g * 255f).toInt().coerceIn(0, 255)
        return (0xff shl 24) or (c shl 16) or (c shl 8) or c
    }

    private fun shade(color: Int, k: Float): Int {
        val r = (((color shr 16) and 0xff) * k).toInt().coerceIn(0, 255)
        val g = (((color shr 8) and 0xff) * k).toInt().coerceIn(0, 255)
        val b = ((color and 0xff) * k).toInt().coerceIn(0, 255)
        return (0xff shl 24) or (r shl 16) or (g shl 8) or b
    }
}
