package dev.thermocam.app.ui

import android.graphics.Matrix
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import dev.thermocam.app.*
import dev.thermocam.app.core.*
import kotlin.math.abs
import kotlin.math.hypot

enum class Tool(val label: String, val icon: ImageVector) {
    MOVE("Mover", Icons.Rounded.OpenWith),
    POINT("Ponto", Icons.Rounded.MyLocation),
    RECT("Área", Icons.Rounded.CropSquare),
    ELLIPSE("Elipse", Icons.Rounded.RadioButtonUnchecked),
    POLYGON("Livre", Icons.Rounded.Gesture),
    LINE("Linha", Icons.Rounded.Timeline),
    ERASE("Apagar", Icons.Rounded.DeleteOutline),
}

private fun distanceToSegment(p: Offset, a: Offset, b: Offset): Float {
    val d = b - a
    val len = d.x * d.x + d.y * d.y
    val t = if (len == 0f) 0f else (((p.x - a.x) * d.x + (p.y - a.y) * d.y) / len).coerceIn(0f, 1f)
    return hypot(p.x - a.x - d.x * t, p.y - a.y - d.y * t)
}

private fun hit(shape: Shape, x: Float, y: Float, reach: Float): Boolean = when (shape.kind) {
    ShapeKind.POINT -> hypot(shape.points[0].x - x, shape.points[0].y - y) <= reach
    ShapeKind.LINE -> distanceToSegment(Offset(x, y), Offset(shape.points[0].x, shape.points[0].y), Offset(shape.points[1].x, shape.points[1].y)) <= reach
    else -> shape.contains(x, y)
}

/** Botão redondo sobre a imagem: 48dp de toque, 40dp visíveis. */
@Composable
private fun OverlayButton(icon: ImageVector, label: String, onClick: () -> Unit) {
    Box(Modifier.size(48.dp).clip(CircleShape).clickable(onClick = onClick), contentAlignment = Alignment.Center) {
        Box(
            Modifier.size(40.dp).background(Color(0xE6090B10), CircleShape).border(1.dp, Outline, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, label, tint = Color.White, modifier = Modifier.size(20.dp))
        }
    }
}

@Composable
fun ThermalSurface(
    engine: Engine,
    tool: Tool,
    modifier: Modifier,
    target: Boolean = false,
    selectedId: Int? = null,
    onSelect: (Int?) -> Unit = {},
    onToolChange: (Tool) -> Unit = {},
    onIdleTap: () -> Unit,
) {
    val density = LocalDensity.current.density
    val haptics = LocalHapticFeedback.current
    val renderer = remember { Renderer(density) }
    var view by remember { mutableStateOf(Viewport()) }
    var draft by remember { mutableStateOf<Shape?>(null) }
    var loupe by remember { mutableStateOf<Pt?>(null) }
    val currentTool by rememberUpdatedState(tool)
    val currentSelected by rememberUpdatedState(selectedId)
    val select by rememberUpdatedState(onSelect)
    val changeTool by rememberUpdatedState(onToolChange)
    val idle by rememberUpdatedState(onIdleTap)
    val alignByHand by rememberUpdatedState(engine.aligningByHand && engine.settings.fusion != Fusion.OFF)

    // um pixel do sensor na direção da tela, levando em conta giro e espelho
    fun nudge(x: Float, y: Float) {
        val v = floatArrayOf(x, y)
        Matrix().also { renderer.matrix(engine.settings, engine.quarter, SENSOR_W.toFloat(), SENSOR_H.toFloat(), Viewport()).invert(it) }.mapVectors(v)
        val length = hypot(v[0], v[1])
        engine.adjustAlignment(1f, SENSOR_W / 2f, SENSOR_H / 2f, v[0] / length, v[1] / length)
    }

    Box(modifier) {
        Canvas(Modifier.fillMaxSize().clipToBounds().pointerInput(Unit) {
            var lastTap = 0L
            awaitEachGesture {
                val down = awaitFirstDown()
                val w = size.width.toFloat()
                val h = size.height.toFloat()
                fun inverse() = Matrix().also { renderer.matrix(engine.settings, engine.quarter, w, h, view).invert(it) }
                val toSensor = inverse()
                fun sensor(o: Offset): Pt {
                    val p = floatArrayOf(o.x, o.y); toSensor.mapPoints(p)
                    return Pt(p[0].coerceIn(0f, SENSOR_W.toFloat()), p[1].coerceIn(0f, SENSOR_H.toFloat()))
                }
                if (alignByHand) {
                    // ajuste do encaixe: um dedo move a foto, a pinça dá zoom nela em volta do ponto tocado
                    fun raw(o: Offset): Pt { val p = floatArrayOf(o.x, o.y); toSensor.mapPoints(p); return Pt(p[0], p[1]) }
                    var prev = down.position
                    var fingers = 1
                    while (true) {
                        val event = awaitPointerEvent()
                        val touching = event.changes.filter { it.pressed }
                        if (touching.isEmpty()) break
                        val centre = touching.map { it.position }.reduce { a, b -> a + b } / touching.size.toFloat()
                        if (touching.size != fingers) { fingers = touching.size; prev = centre; event.changes.forEach { it.consume() }; continue }
                        val ratio = if (touching.size >= 2) event.calculateZoom() else 1f
                        val before = raw(prev)
                        val now = raw(centre)
                        engine.adjustAlignment(ratio, before.x, before.y, now.x - before.x, now.y - before.y)
                        prev = centre
                        event.changes.forEach { it.consume() }
                    }
                    return@awaitEachGesture
                }
                val start = sensor(down.position)
                val reach = floatArrayOf(22f * density).also { v -> floatArrayOf(v[0], 0f).also { toSensor.mapVectors(it); v[0] = hypot(it[0], it[1]) } }[0]
                val grabbed = if (currentTool == Tool.MOVE) engine.shapes.lastOrNull { hit(it, start.x, start.y, reach) } else null
                if (currentTool == Tool.POINT) loupe = start
                val path = arrayListOf(start)
                var pinching = false
                var travelled = 0f
                var last = down.position
                var held = false
                var upTime = down.uptimeMillis
                while (true) {
                    // com o dedo parado não chega evento: o tempo de segurar precisa de um relógio
                    val event = if (currentTool == Tool.MOVE && grabbed != null && !held && !pinching && travelled <= 10f * density) {
                        withTimeoutOrNull(maxOf(1L, 600L - (upTime - down.uptimeMillis))) { awaitPointerEvent() } ?: run {
                            held = true; loupe = null
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                            // segurar só seleciona: apagar fica na barra que abre, e dá para arrastar em seguida
                            select(grabbed.id)
                            null
                        } ?: continue
                    } else awaitPointerEvent()
                    val pressed = event.changes.filter { it.pressed }
                    upTime = event.changes.first().uptimeMillis
                    if (pressed.size >= 2) {
                        pinching = true; draft = null; loupe = null
                        val zoom = (view.zoom * event.calculateZoom()).coerceIn(1f, 8f)
                        val pan = event.calculatePan()
                        view = Viewport(zoom, (view.panX + pan.x).coerceIn(-w * (zoom - 1), w * (zoom - 1)),
                            (view.panY + pan.y).coerceIn(-h * (zoom - 1), h * (zoom - 1)))
                        event.changes.forEach { it.consume() }
                        continue
                    }
                    if (pressed.isEmpty()) break
                    if (pinching) continue
                    val c = pressed[0]
                    val delta = c.position - last
                    last = c.position
                    travelled += abs(delta.x) + abs(delta.y)
                    val here = sensor(c.position)
                    val moved = travelled > 10f * density
                    when (currentTool) {
                        Tool.MOVE -> if (grabbed != null) {
                            if (moved) {
                                if (grabbed.kind == ShapeKind.POINT) loupe = here
                                val shifted = grabbed.moved(here.x - start.x, here.y - start.y)
                                engine.changeShapes(engine.shapes.map { if (it.id == grabbed.id) shifted else it })
                            }
                        } else if (engine.settings.fusion == Fusion.SPLIT && moved) {
                            val m = renderer.matrix(engine.settings, engine.quarter, w, h, view)
                            val area = android.graphics.RectF(0f, 0f, SENSOR_W.toFloat(), SENSOR_H.toFloat()).also { m.mapRect(it) }
                            engine.update(engine.settings.copy(split = ((c.position.x - area.left) / area.width()).coerceIn(0f, 1f)))
                        } else if (view.zoom > 1f) view = view.copy(panX = view.panX + delta.x, panY = view.panY + delta.y)
                        Tool.POINT -> { draft = Shape(0, ShapeKind.POINT, listOf(here)); loupe = here }
                        Tool.RECT -> draft = Shape(0, ShapeKind.RECT, listOf(start, here))
                        Tool.ELLIPSE -> draft = Shape(0, ShapeKind.ELLIPSE, listOf(start, here))
                        Tool.LINE -> draft = Shape(0, ShapeKind.LINE, listOf(start, here))
                        Tool.POLYGON -> {
                            if (hypot(here.x - path.last().x, here.y - path.last().y) > 2.5f && path.size < 120) path += here
                            draft = Shape(0, ShapeKind.POLYGON, path.toList())
                        }
                        Tool.ERASE -> {}
                    }
                    c.consume()
                }
                val made = draft
                draft = null
                loupe = null
                if (pinching || held) return@awaitEachGesture
                when {
                    currentTool == Tool.ERASE && travelled <= 10f * density -> {
                        val doomed = engine.shapes.lastOrNull { hit(it, start.x, start.y, reach) }
                        if (doomed != null) {
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                            if (currentSelected == doomed.id) select(null)
                            val remaining = engine.shapes.filter { it.id != doomed.id }
                            engine.deleteShapes(remaining, "Marcação apagada")
                            if (remaining.isEmpty()) changeTool(Tool.MOVE)
                        }
                    }
                    // um toque em cima de um ponto existente o remove
                    currentTool == Tool.POINT -> {
                        val old = if (travelled > 10f * density) null
                            else engine.shapes.lastOrNull { it.kind == ShapeKind.POINT && hit(it, start.x, start.y, reach * 0.75f) }
                        if (old != null) engine.deleteShapes(engine.shapes.filter { it.id != old.id }, "Ponto apagado")
                        else engine.addShape(Shape(0, ShapeKind.POINT, listOf(made?.points?.get(0) ?: start)))
                    }
                    made != null && made.kind == ShapeKind.POLYGON -> if (made.points.size >= 3) {
                        select(engine.addShape(made))
                        changeTool(Tool.MOVE)
                    }
                    made != null -> if (hypot(made.points[1].x - made.points[0].x, made.points[1].y - made.points[0].y) > 3f) {
                        select(engine.addShape(made))
                        changeTool(Tool.MOVE)
                    }
                    currentTool == Tool.MOVE && travelled <= 10f * density -> {
                        if (grabbed != null) select(if (currentSelected == grabbed.id) null else grabbed.id)
                        else {
                            if (upTime - lastTap < 350) view = Viewport()
                            else if (currentSelected != null) select(null)
                            else idle()
                            lastTap = upTime
                        }
                    }
                }
            }
        }) {
            val scene = engine.scene ?: return@Canvas
            val quarter = engine.quarter
            val shown = Scene(scene.out, scene.bitmap, engine.settings, engine.shapes, scene.visible, scene.frame)
            drawIntoCanvas {
                renderer.draw(
                    it.nativeCanvas, size.width, size.height, shown, quarter, view, draft,
                    selectedId = selectedId, erasing = tool == Tool.ERASE, loupe = loupe,
                )
                // área de medição da calibração, um pouco maior que os 5x5 pixels usados
                if (target) {
                    val box = android.graphics.RectF(SENSOR_W / 2 - 4f, SENSOR_H / 2 - 4f, SENSOR_W / 2 + 5f, SENSOR_H / 2 + 5f)
                    renderer.matrix(engine.settings, quarter, size.width, size.height, view).mapRect(box)
                    it.nativeCanvas.drawRect(box, android.graphics.Paint().apply { style = android.graphics.Paint.Style.STROKE; strokeWidth = 2f * density; color = 0xff00e676.toInt() })
                }
            }
        }
        if (alignByHand) {
            Row(
                Modifier.align(Alignment.TopCenter).padding(8.dp)
                    .clip(RoundedCornerShape(16.dp)).background(Color(0xE0090B10))
                    .border(1.dp, Accent, RoundedCornerShape(16.dp))
                    .clickable { engine.toggleManualAlign() }
                    .padding(horizontal = 12.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(Icons.Rounded.OpenWith, null, tint = Accent, modifier = Modifier.size(16.dp))
                Text("Arraste a foto · pinça = zoom", fontSize = 12.sp, color = Color.White)
                Text("Concluir", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Accent)
            }
        }
        if (alignByHand && engine.scene != null) {
            // acima do disparador e da diferença entre áreas, que ficam rente à base
            Column(Modifier.align(Alignment.BottomCenter).padding(bottom = 64.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Row {
                    OverlayButton(Icons.Rounded.KeyboardArrowUp, "Mover para cima") { nudge(0f, -1f) }
                }
                Row {
                    OverlayButton(Icons.Rounded.KeyboardArrowLeft, "Mover para a esquerda") { nudge(-1f, 0f) }
                    OverlayButton(Icons.Rounded.KeyboardArrowDown, "Mover para baixo") { nudge(0f, 1f) }
                    OverlayButton(Icons.Rounded.KeyboardArrowRight, "Mover para a direita") { nudge(1f, 0f) }
                }
            }
        }
        if (view.zoom > 1.02f) {
            Row(
                Modifier.align(Alignment.BottomEnd).padding(8.dp)
                    .clip(RoundedCornerShape(16.dp)).background(Color(0xC8090B10))
                    .border(1.dp, Outline, RoundedCornerShape(16.dp))
                    .clickable { view = Viewport() }
                    .padding(horizontal = 9.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Icon(Icons.Rounded.ZoomOutMap, "Voltar ao zoom 1x", tint = Accent, modifier = Modifier.size(14.dp))
                Text("%.1f×".format(view.zoom), fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Color.White, style = tnumStyle())
            }
        }
    }
}
