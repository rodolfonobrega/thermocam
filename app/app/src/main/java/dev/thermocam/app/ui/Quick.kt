package dev.thermocam.app.ui

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.thermocam.app.*
import dev.thermocam.app.core.*
import kotlin.math.abs
import kotlin.math.floor

/** Atalhos da tela principal: medir, escolher as miras e apagar marcações. */
@Composable
fun QuickBar(engine: Engine, tool: Tool, onTool: (Tool) -> Unit) {
    if (engine.scene == null) return
    val s = engine.settings
    var crosses by remember { mutableStateOf(false) }
    var erasing by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        FilterChip(tool == Tool.POINT, {
            if (tool == Tool.POINT) onTool(Tool.MOVE) else { onTool(Tool.POINT); engine.message = "Toque na imagem para medir. Toque num ponto para removê-lo." }
        }, { Text("＋ Ponto") })
        FilterChip(tool == Tool.RECT, {
            if (tool == Tool.RECT) onTool(Tool.MOVE) else { onTool(Tool.RECT); engine.message = "Arraste na imagem para medir uma área." }
        }, { Text("▭ Área") })
        Box {
            AssistChip({ crosses = true }, { Text("Miras ▾") })
            DropdownMenu(crosses, { crosses = false }) {
                @Composable fun item(name: String, on: Boolean, change: Settings) =
                    DropdownMenuItem({ Text(name) }, { engine.update(change) }, leadingIcon = { Checkbox(on, null) })
                item("Mais quente", s.showHot, s.copy(showHot = !s.showHot))
                item("Mais frio", s.showCold, s.copy(showCold = !s.showCold))
                item("Centro", s.showCenter, s.copy(showCenter = !s.showCenter))
            }
        }
        if (engine.shapes.isNotEmpty()) Box {
            AssistChip({ erasing = true }, { Text("Apagar ▾") })
            DropdownMenu(erasing, { erasing = false }) {
                DropdownMenuItem({ Text("Apagar a última marcação") }, { erasing = false; engine.changeShapes(engine.shapes.dropLast(1)) })
                DropdownMenuItem({ Text("Apagar todas (${engine.shapes.size})") }, { erasing = false; engine.changeShapes(emptyList()) })
            }
        }
    }
}

/** Trecho sendo arrastado na barra da escala; [lo] e [hi] ficam parados durante o gesto. */
data class ScaleDragging(val a: Float, val b: Float, val lo: Float, val hi: Float)

fun setScale(engine: Engine, lo: Float, hi: Float) = engine.edit { it.copy(scaleMode = ScaleMode.MANUAL, manualLo = lo, manualHi = hi) }

private fun editable(engine: Engine) = engine.scene?.out?.let { it.celsius && !it.difference } == true

/** Arrastar escolhe o trecho; tocar abre o ajuste fino. */
fun Modifier.scaleGestures(engine: Engine, vertical: Boolean, dragging: (ScaleDragging?) -> Unit, tapped: () -> Unit): Modifier =
    semantics { contentDescription = "Barra da escala" }.pointerInput(vertical) {
        awaitEachGesture {
            val down = awaitFirstDown()
            val out = engine.scene?.out
            if (out == null || !editable(engine)) return@awaitEachGesture
            fun place(x: Float, y: Float) = if (vertical) 1f - y / size.height else x / size.width
            val a = place(down.position.x, down.position.y)
            val lo = out.scaleLo
            val hi = out.scaleHi
            var current: ScaleDragging? = null
            var cancelled = false
            while (true) {
                val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: run { cancelled = true; null } ?: break
                if (!change.pressed) break
                val moved = change.position - down.position
                if (current != null || abs(if (vertical) moved.y else moved.x) > viewConfiguration.touchSlop) {
                    current = ScaleDragging(a, place(change.position.x, change.position.y), lo, hi)
                    dragging(current)
                    change.consume()
                }
            }
            dragging(null)
            if (cancelled) return@awaitEachGesture
            val made = current
            if (made == null) tapped() else draggedRange(made.lo, made.hi, made.a, made.b)?.let { setScale(engine, it.first, it.second) }
        }
    }

/** Qual parte da escala está sendo ajustada. */
enum class ScaleEdit { LOW, HIGH, BOTH }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScaleEditor(engine: Engine, what: ScaleEdit, close: () -> Unit) {
    val out = engine.scene?.out ?: return
    if (!editable(engine)) { LaunchedEffect(Unit) { close() }; return }
    val i = engine.settings.image
    val unit = engine.settings.unit
    val manual = i.scaleMode == ScaleMode.MANUAL
    val lo = if (manual) i.manualLo else out.scaleLo
    val hi = if (manual) i.manualHi else out.scaleHi
    fun low(v: Float) = setScale(engine, v, maxOf(hi, v + 0.1f))
    fun high(v: Float) = setScale(engine, minOf(lo, v - 0.1f), v)
    when (what) {
        ScaleEdit.LOW -> NumberDialog("Mínimo da escala (${unit.symbol})", toUnit(lo, unit), close) { low(fromUnit(it, unit)) }
        ScaleEdit.HIGH -> NumberDialog("Máximo da escala (${unit.symbol})", toUnit(hi, unit), close) { high(fromUnit(it, unit)) }
        ScaleEdit.BOTH -> {
            val bounds = remember { floor(minOf(out.frameStats.min.value, lo) - 10f)..floor(maxOf(out.frameStats.max.value, hi) + 25f) }
            ModalBottomSheet(close, scrimColor = androidx.compose.ui.graphics.Color(0x22000000)) {
                Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
                    Text("Escala de cores", fontSize = 16.sp)
                    TempControl("Máximo", hi, unit, bounds) { high(it) }
                    TempControl("Mínimo", lo, unit, bounds) { low(it) }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        FilterChip(i.scaleMode == ScaleMode.AUTO, { engine.edit { it.copy(scaleMode = ScaleMode.AUTO) } }, { Text("Automática") })
                        FilterChip(i.scaleMode == ScaleMode.LOCKED, { engine.edit { it.copy(scaleMode = ScaleMode.LOCKED) } }, { Text("Travar") })
                        Spacer(Modifier.weight(1f))
                        TextButton(close) { Text("Pronto") }
                    }
                    if (i.scaleMode != ScaleMode.AUTO) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(i.extremesInScale, { engine.edit { it.copy(extremesInScale = true) } }, { Text("Miras só na escala") })
                        FilterChip(!i.extremesInScale, { engine.edit { it.copy(extremesInScale = false) } }, { Text("Miras na imagem toda") })
                    }
                }
            }
        }
    }
}
