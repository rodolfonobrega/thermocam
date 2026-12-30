package dev.thermocam.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.thermocam.app.*
import dev.thermocam.app.core.*
import kotlin.math.floor
import kotlin.math.roundToInt

@Composable
fun PanoramaPage(engine: Engine, capture: Capture, onBack: () -> Unit) = Page("Panorama", onBack) {
    val plane = remember(capture.id) { runCatching { readPlane(capture.panoramaFile) }.getOrNull() }
    if (plane == null) {
        Column(Modifier.padding(20.dp)) {
            Hint("Este panorama não pôde ser lido. Apague-o na Biblioteca e faça outro.")
            Button(onBack) { Text("Voltar à Biblioteca") }
        }
        return@Page
    }
    val settings = engine.settings
    val colors = remember(capture.id, settings.image.palette, settings.image.invert) { colorize(plane, settings.image.palette, settings.image.invert) }
    val image = remember(colors) { colors.bitmap.asImageBitmap() }
    var zoom by remember { mutableStateOf(1f) }
    var pan by remember { mutableStateOf(Offset.Zero) }
    var box by remember { mutableStateOf(IntSize(1, 1)) }
    var picked by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    fun scale() = minOf(box.width.toFloat() / plane.w, box.height.toFloat() / plane.h) * zoom
    fun origin() = Offset((box.width - plane.w * scale()) / 2, (box.height - plane.h * scale()) / 2) + pan
    fun v(x: Float) = formatValue(x, true, false, settings.unit)
    Column(Modifier.fillMaxSize()) {
        Canvas(Modifier.weight(1f).fillMaxWidth().clipToBounds().onSizeChanged { box = it }
            .pointerInput(plane) { detectTapGestures { at ->
                val p = (at - origin()) / scale()
                val x = floor(p.x).toInt(); val y = floor(p.y).toInt()
                picked = if (x in 0 until plane.w && y in 0 until plane.h && !plane.v[y * plane.w + x].isNaN()) x to y else null
            } }
            .pointerInput(plane) { detectTransformGestures { center, move, change, _ ->
                val next = (zoom * change).coerceIn(1f, 8f)
                val middle = Offset(box.width / 2f, box.height / 2f)
                pan = if (next == 1f) Offset.Zero else (pan + middle - center) * (next / zoom) + center - middle + move
                zoom = next
            } }) {
            val k = scale(); val o = origin()
            drawImage(image, dstOffset = IntOffset(o.x.roundToInt(), o.y.roundToInt()), dstSize = IntSize((plane.w * k).roundToInt(), (plane.h * k).roundToInt()), filterQuality = FilterQuality.Low)
            picked?.let { (x, y) ->
                val at = o + Offset((x + 0.5f) * k, (y + 0.5f) * k)
                drawCircle(Color.Black, 9.dp.toPx(), at, style = androidx.compose.ui.graphics.drawscope.Stroke(4.dp.toPx()))
                drawCircle(Color.White, 9.dp.toPx(), at, style = androidx.compose.ui.graphics.drawscope.Stroke(2.dp.toPx()))
            }
        }
        Column(Modifier.padding(14.dp)) {
            Text(picked?.let { "Ponto tocado: " + v(plane.v[it.second * plane.w + it.first]) } ?: "Toque na imagem para ler a temperatura", fontSize = 16.sp, style = tnumStyle())
            Text("Máxima ${v(capture.info.optDouble("max").toFloat())} · mínima ${v(capture.info.optDouble("min").toFloat())}", fontSize = 12.sp, style = tnumStyle())
            Hint("Cores de ${v(colors.lo)} a ${v(colors.hi)}. Dois dedos aproximam. A paleta é a escolhida na aba Imagem.")
        }
    }
}
