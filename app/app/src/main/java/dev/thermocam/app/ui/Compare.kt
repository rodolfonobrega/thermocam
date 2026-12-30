package dev.thermocam.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import android.graphics.Bitmap
import dev.thermocam.app.*
import dev.thermocam.app.core.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.abs

/** Desenha um quadro já pronto, sem gestos. */
@Composable
fun SceneView(scene: Scene, quarter: Int, modifier: Modifier) {
    val density = LocalDensity.current.density
    val renderer = remember { Renderer(density) }
    Canvas(modifier.clipToBounds()) { drawIntoCanvas { renderer.draw(it.nativeCanvas, size.width, size.height, scene, quarter) } }
}

private class Compared(
    val before: Scene, val after: Scene, val changed: Scene, val shift: Shift, val lo: Float, val hi: Float, val range: Float,
    val marks: List<Pair<Shape, Pair<Stats, Stats?>>>,
)

private fun compare(engine: Engine, a: Capture, b: Capture): Compared? {
    val one = engine.process(a)?.first ?: return null
    val two = engine.process(b)?.first ?: return null
    if (!one.out.celsius || !two.out.celsius) return null
    // mesma escala nas duas, senão a mesma cor significaria temperaturas diferentes
    val lo = minOf(one.out.scaleLo, two.out.scaleLo)
    val hi = maxOf(one.out.scaleHi, two.out.scaleHi)
    val common: (ImageOptions) -> ImageOptions = { it.copy(scaleMode = ScaleMode.MANUAL, manualLo = lo, manualHi = hi, contrast = Contrast.LINEAR, isoMode = IsoMode.OFF) }
    val before = engine.process(a, common)!!.first
    val after = engine.process(b, common)!!.first
    val shift = estimateShift(before.out.values, after.out.values, 80, 60)
    val used = if (shift.score >= SHIFT_TRUSTED) shift else Shift(0, 0, shift.score)
    val d = difference(before.out.values, after.out.values, used)
    val range = maxOf(2f, d.v.map { abs(it) }.sorted()[d.v.size * 995 / 1000])
    val palette = PALETTES[9]
    val pixels = IntArray(PIXELS) { palette.color(((d.v[it] / range + 1f) / 2f).coerceIn(0f, 1f), false) }
    val o = before.out
    val changed = Scene(
        Output(SENSOR_W, SENSOR_H, pixels, d, true, true, Measure.whole(d), -range, range, IntArray(256) { palette.color(it / 255f, false) },
            IntArray(64), emptyList(), emptyList(), null, 1),
        Bitmap.createBitmap(pixels, SENSOR_W, SENSOR_H, Bitmap.Config.ARGB_8888),
        o.let { before.settings.copy(showCenter = false) }, emptyList(), null, before.frame,
    )
    val marks = before.shapes.mapNotNull { s ->
        val first = Measure.of(before.out.values, s) ?: return@mapNotNull null
        s to (first to Measure.of(after.out.values, s.moved(used.dx.toFloat(), used.dy.toFloat())))
    }
    return Compared(before, after, changed, shift, lo, hi, range, marks)
}

@Composable
fun ComparePage(engine: Engine, a: Capture, b: Capture, onBack: () -> Unit) = Page("Antes e depois", onBack) {
    var result by remember { mutableStateOf<Compared?>(null) }
    var failed by remember { mutableStateOf(false) }
    var showChange by remember { mutableStateOf(false) }
    LaunchedEffect(a.id, b.id) {
        result = withContext(Dispatchers.Default) { compare(engine, a, b) }
        failed = result == null
    }
    val c = result
    if (c == null) {
        Column(Modifier.padding(20.dp)) {
            Hint(if (failed) "Não dá para comparar: uma destas fotos não tem temperatura. Volte à Biblioteca e escolha fotos em °C." else "Comparando…")
            if (failed) Button(onBack) { Text("Voltar à Biblioteca") }
        }
        return@Page
    }
    val unit = engine.settings.unit
    val quarter = engine.quarter
    fun v(x: Float) = formatValue(x, true, false, unit)
    fun d(x: Float) = formatValue(x, true, true, unit)
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.padding(horizontal = 14.dp)) { Chips(listOf(false, true), showChange, { if (it) "O que mudou" else "Lado a lado" }) { showChange = it } }
        if (showChange) {
            SceneView(c.changed, quarter, Modifier.fillMaxWidth().weight(1.4f))
            Hint("Vermelho esquentou, azul esfriou. Escala de ${d(-c.range)} a ${d(c.range)}.", Modifier.padding(horizontal = 14.dp))
        } else {
            Row(Modifier.fillMaxWidth().weight(1.4f), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                for ((label, scene) in listOf("Antes" to c.before, "Depois" to c.after)) Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(label, fontSize = 12.sp, color = Accent)
                    SceneView(scene, quarter, Modifier.fillMaxSize())
                }
            }
            Hint("Mesma escala nas duas: ${v(c.lo)} a ${v(c.hi)}.", Modifier.padding(horizontal = 14.dp))
        }
        Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 14.dp)) {
            if (c.shift.score < SHIFT_TRUSTED) Text("Não consegui alinhar as duas imagens: a diferença por ponto pode enganar. Fotografe do mesmo lugar.", color = Accent, fontSize = 12.sp)
            else Text("Imagens alinhadas: deslocamento ${c.shift.dx}, ${c.shift.dy} pixels (confiança ${(c.shift.score * 100).toInt()}%).", fontSize = 12.sp, color = Muted)
            @Composable fun row(name: String, x: Float, y: Float) = Text("$name: ${v(x)} → ${v(y)}  (${d(y - x)})", fontSize = 14.sp, style = tnumStyle(), modifier = Modifier.padding(vertical = 2.dp))
            row("Máxima", c.before.out.frameStats.max.value, c.after.out.frameStats.max.value)
            row("Mínima", c.before.out.frameStats.min.value, c.after.out.frameStats.min.value)
            for ((s, st) in c.marks) st.second?.let { row(s.title, if (s.isArea) st.first.average else st.first.max.value, if (s.isArea) it.average else it.max.value) }
            Hint("As marcações usadas são as da captura mais antiga.")
        }
    }
}
