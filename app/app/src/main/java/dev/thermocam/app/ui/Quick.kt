package dev.thermocam.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.thermocam.app.*
import dev.thermocam.app.core.*
import kotlin.math.abs
import kotlin.math.floor

/** Atalhos da tela principal: medir, paleta, miras, fusão, tempo, modos, recordes e apagar. */
@Composable
fun QuickBar(engine: Engine, tool: Tool, selectedId: Int?, onTool: (Tool) -> Unit, onSelect: (Int?) -> Unit, requestCamera: () -> Unit) {
    if (engine.scene == null) return
    val s = engine.settings
    var crosses by remember { mutableStateOf(false) }
    var palettes by remember { mutableStateOf(false) }
    var fusions by remember { mutableStateOf(false) }
    var timeModes by remember { mutableStateOf(false) }
    var presetsMenu by remember { mutableStateOf(false) }

    if (tool == Tool.ERASE) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 2.dp)
                .clip(RoundedCornerShape(18.dp)).background(DangerSurface)
                .border(1.dp, Hot.copy(alpha = 0.5f), RoundedCornerShape(18.dp))
                .padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(Icons.Rounded.DeleteOutline, "Modo apagar", tint = Hot, modifier = Modifier.size(18.dp))
            Text("Toque para apagar", fontSize = 12.sp, fontWeight = FontWeight.Medium, color = Color.White, modifier = Modifier.weight(1f))
            if (engine.shapes.isNotEmpty()) {
                Row(
                    Modifier.clip(RoundedCornerShape(12.dp)).background(Hot.copy(alpha = 0.18f))
                        .border(1.dp, Hot.copy(alpha = 0.45f), RoundedCornerShape(12.dp))
                        .clickable {
                            engine.deleteShapes(emptyList(), "Marcações apagadas")
                            onSelect(null)
                            onTool(Tool.MOVE)
                        }.padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(Icons.Rounded.DeleteSweep, "Limpar tudo", tint = Hot, modifier = Modifier.size(16.dp))
                    Text("Limpar (${engine.shapes.size})", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = Hot, style = tnumStyle())
                }
            }
            Row(
                Modifier.clip(RoundedCornerShape(12.dp)).background(CardElevated)
                    .border(1.dp, Hairline, RoundedCornerShape(12.dp))
                    .clickable { onTool(Tool.MOVE) }.padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Icon(Icons.Rounded.Check, "Concluir", tint = Color.White, modifier = Modifier.size(16.dp))
                Text("OK", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
            }
        }
        return
    }

    val anyCross = s.showHot || s.showCold || s.showCenter

    @Composable
    fun iconToggle(
        icon: ImageVector,
        description: String,
        active: Boolean,
        badge: String? = null,
        tint: Color = if (active) Accent else Muted,
        onClick: () -> Unit,
    ) {
        Box(
            Modifier.clip(RoundedCornerShape(10.dp))
                .background(if (active) tint.copy(alpha = 0.18f) else Card)
                .border(1.dp, if (active) tint.copy(alpha = 0.6f) else Hairline, RoundedCornerShape(10.dp))
                .clickable(onClick = onClick).padding(horizontal = 8.dp, vertical = 6.dp),
            contentAlignment = Alignment.Center,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                Icon(icon, description, tint = tint, modifier = Modifier.size(17.dp))
                if (badge != null) Text(badge, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = tint, style = tnumStyle())
            }
        }
    }

    @Composable
    fun toolIcon(target: Tool, description: String, hint: String) {
        val active = tool == target
        iconToggle(target.icon, description, active, tint = if (active) Accent else Color.White) {
            onSelect(null)
            if (active) onTool(Tool.MOVE) else { onTool(target); engine.message = hint }
        }
    }

    Row(
        Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 2.dp)
            .clip(RoundedCornerShape(16.dp)).background(Panel)
            .border(1.dp, Hairline, RoundedCornerShape(16.dp))
            .horizontalScroll(rememberScrollState()).padding(horizontal = 6.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        toolIcon(Tool.POINT, "Ponto", "Toque na imagem para medir. Toque num ponto para removê-lo.")
        toolIcon(Tool.RECT, "Área", "Arraste na imagem para medir uma área.")
        toolIcon(Tool.LINE, "Linha", "Arraste na imagem para traçar um perfil térmico.")
        Box(Modifier.width(1.dp).height(18.dp).background(Hairline))
        val hasArea = engine.shapes.any { it.isArea }
        val areaFocused = s.image.isolateAreas
        iconToggle(
            Icons.Rounded.CropFree,
            if (areaFocused) "Voltar à cena inteira" else "Analisar só na área",
            areaFocused,
            tint = if (areaFocused) Accent else Color.White,
        ) {
            if (hasArea) {
                engine.toggleAreaFocus()
            } else {
                engine.toggleAreaFocus()
                if (!areaFocused) {
                    onSelect(null)
                    onTool(Tool.RECT)
                    engine.message = "Desenhe uma área na imagem para analisar só dentro dela."
                }
            }
        }
        Box {
            iconToggle(Icons.Rounded.Palette, "Paleta", false, tint = Color.White) { palettes = true }
            DropdownMenu(palettes, { palettes = false }) {
                PALETTES.forEachIndexed { idx, p ->
                    val selected = idx == s.image.palette
                    DropdownMenuItem(
                        text = { Text(p.name, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal) },
                        onClick = { engine.edit { it.copy(palette = idx) }; palettes = false },
                        leadingIcon = {
                            Box(Modifier.size(28.dp, 14.dp).clip(RoundedCornerShape(4.dp))
                                .background(Brush.horizontalGradient(p.stops.map { Color(0xFF000000 or it.toLong()) })))
                        },
                        trailingIcon = if (selected) { { Icon(Icons.Rounded.Check, null, tint = Accent, modifier = Modifier.size(16.dp)) } } else null,
                    )
                }
            }
        }
        Box {
            iconToggle(Icons.Rounded.CenterFocusWeak, "Miras", anyCross) { crosses = true }
            DropdownMenu(crosses, { crosses = false }) {
                @Composable fun item(name: String, icon: ImageVector, iconTint: Color, on: Boolean, change: Settings) =
                    DropdownMenuItem(
                        text = { Text(name) },
                        onClick = { engine.update(change) },
                        leadingIcon = { Icon(icon, null, tint = iconTint, modifier = Modifier.size(18.dp)) },
                        trailingIcon = { Checkbox(on, null) },
                    )
                item("Mais quente", Icons.Rounded.Whatshot, Hot, s.showHot, s.copy(showHot = !s.showHot))
                item("Mais frio", Icons.Rounded.AcUnit, Cold, s.showCold, s.copy(showCold = !s.showCold))
                item("Centro", Icons.Rounded.Add, Color.White, s.showCenter, s.copy(showCenter = !s.showCenter))
            }
        }
        Box {
            iconToggle(Icons.Rounded.Layers, "Fusão com câmera", s.fusion != Fusion.OFF) { fusions = true }
            DropdownMenu(fusions, { fusions = false }) {
                for (m in Fusion.entries) {
                    val label = when (m) {
                        Fusion.OFF -> "Desligada"
                        Fusion.DETAIL -> "Detalhes"
                        Fusion.EDGES -> "Contornos"
                        Fusion.BLEND -> "Mistura"
                        Fusion.SPLIT -> "Cortina"
                    }
                    val selected = s.fusion == m
                    DropdownMenuItem(
                        text = { Text(label, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal) },
                        onClick = {
                            if (m != Fusion.OFF) requestCamera()
                            engine.update(s.copy(fusion = m))
                            fusions = false
                        },
                        trailingIcon = if (selected) { { Icon(Icons.Rounded.Check, null, tint = Accent, modifier = Modifier.size(16.dp)) } } else null,
                    )
                }
            }
        }
        Box {
            iconToggle(Icons.Rounded.History, "Imagem no tempo", s.image.liveMode != LiveMode.NORMAL) { timeModes = true }
            DropdownMenu(timeModes, { timeModes = false }) {
                for (m in LiveMode.entries) {
                    val label = when (m) {
                        LiveMode.NORMAL -> "Normal"
                        LiveMode.HOLD_MAX -> "Reter máximas"
                        LiveMode.HOLD_MIN -> "Reter mínimas"
                        LiveMode.DIFFERENCE -> "Diferença"
                    }
                    val selected = s.image.liveMode == m
                    DropdownMenuItem(
                        text = { Text(label, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal) },
                        onClick = {
                            engine.edit { it.copy(liveMode = m, palette = if (m == LiveMode.DIFFERENCE) 9 else if (it.liveMode == LiveMode.DIFFERENCE) 0 else it.palette) }
                            timeModes = false
                        },
                        trailingIcon = if (selected) { { Icon(Icons.Rounded.Check, null, tint = Accent, modifier = Modifier.size(16.dp)) } } else null,
                    )
                }
                if (s.image.liveMode != LiveMode.NORMAL) {
                    HorizontalDivider()
                    DropdownMenuItem(
                        text = { Text("Recomeçar agora") },
                        onClick = { engine.restartHold(); timeModes = false },
                        leadingIcon = { Icon(Icons.Rounded.Refresh, null, modifier = Modifier.size(18.dp)) },
                    )
                }
            }
        }
        Box {
            iconToggle(Icons.Rounded.AutoAwesome, "Modos prontos", false, tint = Color.White) { presetsMenu = true }
            DropdownMenu(presetsMenu, { presetsMenu = false }) {
                if (engine.modes.isNotEmpty()) {
                    for (m in engine.modes) {
                        DropdownMenuItem(
                            text = { Text(m.name) },
                            onClick = { engine.useMode(m); presetsMenu = false },
                            leadingIcon = { Icon(Icons.Rounded.Star, null, tint = Accent, modifier = Modifier.size(16.dp)) },
                        )
                    }
                    HorizontalDivider()
                }
                for (p in PRESETS) {
                    DropdownMenuItem(
                        text = { Text(p.name) },
                        onClick = { engine.update(p.apply(s)); engine.message = p.what; presetsMenu = false },
                    )
                }
            }
        }
        if (engine.recordStatus != null || engine.source == Source.LIVE) {
            val recordingRecords = engine.recordStatus != null
            iconToggle(
                Icons.Rounded.TrackChanges,
                if (recordingRecords) "Parar captura de recordes" else "Captura automática de recordes",
                recordingRecords,
            ) { engine.toggleRecords() }
        }
        if (engine.source == Source.LIVE) {
            val calibration = engine.cameraCalibration ?: s.autoCalibration
            iconToggle(
                if (calibration == false) Icons.Rounded.SyncDisabled else Icons.Rounded.Autorenew,
                when (calibration) {
                    null -> "Desligar a calibração automática"
                    true -> "Calibração automática ligada. Toque para desligar"
                    false -> "Calibração automática desligada. Toque para ligar"
                },
                calibration == true,
                badge = if (engine.calibrationFailed) "!" else null,
                tint = when { engine.calibrationFailed -> Hot; calibration == true -> Accent; else -> Muted },
            ) { engine.toggleCalibration() }
        }
        if (engine.shapes.isNotEmpty()) {
            iconToggle(
                Icons.Rounded.DeleteOutline,
                "Apagar marcações",
                false,
                badge = "${engine.shapes.size}",
                tint = Hot,
            ) {
                onSelect(null)
                onTool(Tool.ERASE)
                engine.message = "Toque numa marcação para apagar ou use Limpar."
            }
        }
    }
}

/** Barra contextual exibida ao tocar numa marcação no modo Mover. */
@Composable
fun SelectedShapeBar(engine: Engine, selectedId: Int?, onDismiss: () -> Unit) {
    if (selectedId == null) return
    val shape = engine.shapes.firstOrNull { it.id == selectedId } ?: return
    val out = engine.scene?.out ?: return
    val st = out.shapes.firstOrNull { it.first.id == selectedId }?.second
    val unit = engine.settings.unit
    fun f(v: Float) = formatValue(v, out.celsius, out.difference, unit, false)

    var renaming by remember { mutableStateOf(false) }
    var limiting by remember { mutableStateOf(false) }
    if (renaming) TextDialog("Nome da marcação ${shape.label}", shape.name, { renaming = false }) { n ->
        engine.changeShapes(engine.shapes.map { if (it.id == shape.id) it.copy(name = n) else it })
    }
    if (limiting) LimitsDialog(shape, unit, { limiting = false }) { above, below ->
        engine.changeShapes(engine.shapes.map { if (it.id == shape.id) it.copy(above = above, below = below) else it })
    }

    Column(
        Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 2.dp)
            .clip(RoundedCornerShape(14.dp)).background(Card)
            .border(1.dp, Accent.copy(alpha = 0.55f), RoundedCornerShape(14.dp))
            .padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(shape.title, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Accent, maxLines = 1)
                if (st != null) {
                    val summary = if (shape.kind == ShapeKind.POINT) f(st.max.value)
                    else "máx ${f(st.max.value)} · mín ${f(st.min.value)} · méd ${f(st.average)}"
                    Text(summary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, style = tnumStyle(), maxLines = 1)
                }
            }
            if (shape.isArea) {
                val focused = engine.settings.image.isolateAreas
                IconButton({ engine.toggleAreaFocus() }, Modifier.size(36.dp)) {
                    Icon(Icons.Rounded.CropFree, if (focused) "Voltar à cena inteira" else "Só na área",
                        tint = if (focused) Accent else Color.White, modifier = Modifier.size(18.dp))
                }
            }
            IconButton({ renaming = true }, Modifier.size(36.dp)) {
                Icon(Icons.Rounded.Edit, "Renomear", tint = Color.White, modifier = Modifier.size(18.dp))
            }
            IconButton({ limiting = true }, Modifier.size(36.dp)) {
                Icon(Icons.Rounded.NotificationsActive, "Alarme da marcação",
                    tint = if (shape.above != null || shape.below != null) Accent else Muted, modifier = Modifier.size(18.dp))
            }
            IconButton({
                engine.deleteShapes(engine.shapes.filter { it.id != shape.id }, "Marcação apagada")
                onDismiss()
            }, Modifier.size(36.dp)) {
                Icon(Icons.Rounded.DeleteOutline, "Apagar marcação", tint = Hot, modifier = Modifier.size(18.dp))
            }
            IconButton(onDismiss, Modifier.size(36.dp)) {
                Icon(Icons.Rounded.Close, "Fechar seleção", tint = Muted, modifier = Modifier.size(18.dp))
            }
        }
        if (shape.kind == ShapeKind.LINE && st?.profile != null) {
            LineChart(
                listOf(Series(shape.title, Accent, st.profile.toList())),
                { f(it) },
                Modifier.fillMaxWidth().padding(end = 8.dp, bottom = 4.dp),
            )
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
            ModalBottomSheet(close, containerColor = Panel, scrimColor = Color(0x44000000)) {
                Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 18.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Escala de cores", fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                    TempControl("Máximo", hi, unit, bounds) { high(it) }
                    TempControl("Mínimo", lo, unit, bounds) { low(it) }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        FilterChip(
                            i.scaleMode == ScaleMode.AUTO,
                            { engine.edit { it.copy(scaleMode = ScaleMode.AUTO) } },
                            { Text("Automática") },
                            leadingIcon = { Icon(Icons.Rounded.AutoAwesome, null, Modifier.size(16.dp)) },
                        )
                        FilterChip(
                            i.scaleMode == ScaleMode.LOCKED,
                            { engine.edit { it.copy(scaleMode = ScaleMode.LOCKED) } },
                            { Text("Travar") },
                            leadingIcon = { Icon(Icons.Rounded.Lock, null, Modifier.size(16.dp)) },
                        )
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

private val QUICK_MATERIALS = listOf(
    "Pele" to 0.98,
    "Fita / Fosco" to 0.95,
    "Placa / PCB" to 0.91,
    "Madeira" to 0.90,
    "Vidro" to 0.92,
    "Alumínio anod." to 0.77,
    "Metal oxidado" to 0.70,
    "Aço inox" to 0.30,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EmissivitySheet(engine: Engine, close: () -> Unit) {
    val env = engine.activeEnvironment
    ModalBottomSheet(close, containerColor = Panel, scrimColor = Color(0x44000000)) {
        Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Emissividade do material", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                TextButton(close) { Text("Pronto") }
            }
            Chips(
                QUICK_MATERIALS,
                QUICK_MATERIALS.firstOrNull { abs(it.second - env.emissivity) < 0.005 },
                { "${it?.first} %.2f".format(it?.second) },
            ) { m ->
                m?.let { picked -> engine.env { it.copy(emissivity = picked.second) } }
            }
            Knob("Ajuste fino", env.emissivity.toFloat(), 0.05f..1f, "%.2f".format(env.emissivity),
                "Na dúvida, use 0,95. Metais brilhantes refletem o ambiente; use fita isolante preta (0,95) para medir neles.") { v ->
                engine.env { it.copy(emissivity = Math.round(v * 100) / 100.0) }
            }
        }
    }
}
