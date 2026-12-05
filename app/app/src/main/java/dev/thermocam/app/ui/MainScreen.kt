package dev.thermocam.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.thermocam.app.*
import dev.thermocam.app.core.*
import kotlinx.coroutines.delay

private enum class Tab(val label: String, val icon: ImageVector) {
    IMAGE("Imagem", Icons.Rounded.Palette), SCALE("Escala", Icons.Rounded.Straighten), ISO("Faixa", Icons.Rounded.FilterAlt),
    MEASURE("Medir", Icons.Rounded.CropFree), FUSION("Fusão", Icons.Rounded.Layers), MORE("Mais", Icons.Rounded.MoreHoriz),
}

private enum class Screen { MAIN, SETTINGS, GUIDE, LIBRARY, CALIBRATE, COMPARE, PANORAMA }

class Actions(val connect: () -> Unit, val requestCamera: () -> Unit)

@Composable
fun App(engine: Engine, actions: Actions) = ThermoTheme {
    var screen by remember { mutableStateOf(Screen.MAIN) }
    var topic by remember { mutableStateOf<String?>(null) }
    var tab by remember { mutableStateOf<Tab?>(null) }
    var tool by remember { mutableStateOf(Tool.MOVE) }
    var pair by remember { mutableStateOf<Pair<Capture, Capture>?>(null) }
    var wideView by remember { mutableStateOf<Capture?>(null) }
    val back = { screen = Screen.MAIN; engine.persist() }
    SideEffect { engine.onMainScreen = screen == Screen.MAIN }
    Surface(Modifier.fillMaxSize(), color = Ink) {
        when (screen) {
            Screen.SETTINGS -> SettingsPage(engine, { screen = Screen.CALIBRATE }, back)
            Screen.CALIBRATE -> CalibrationPage(engine, back)
            Screen.GUIDE -> GuidePage(topic, back)
            Screen.LIBRARY -> LibraryPage(engine, { a, b -> pair = a to b; screen = Screen.COMPARE }, { wideView = it; screen = Screen.PANORAMA }, back)
            Screen.PANORAMA -> wideView?.let { PanoramaPage(engine, it) { screen = Screen.LIBRARY } }
            Screen.COMPARE -> pair?.let { ComparePage(engine, it.first, it.second) { screen = Screen.LIBRARY } }
            Screen.MAIN -> BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding()) {
                val wide = maxWidth > maxHeight
                val panelHeight = maxHeight * 0.38f
                BackHandler(enabled = tab != null || tool != Tool.MOVE || engine.source == Source.REVIEW) {
                    if (tab != null || tool != Tool.MOVE) { tab = null; tool = Tool.MOVE } else engine.closeReview()
                }
                val selectTab: (Tab) -> Unit = { t -> tab = if (tab == t) null else t; if (tab != Tab.MEASURE) tool = Tool.MOVE }

                @Composable fun panel(modifier: Modifier) {
                    val open = tab ?: return
                    Column(modifier.clip(RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp)).background(Panel)) {
                        key(open) {
                            Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 14.dp, vertical = 4.dp)) {
                                TextButton({ topic = "Aba ${open.label}"; screen = Screen.GUIDE }, Modifier.align(Alignment.End)) {
                                    Icon(Icons.Rounded.HelpOutline, null, Modifier.size(16.dp))
                                    Text("  Como usar esta aba", fontSize = 12.sp)
                                }
                                when (open) {
                                    Tab.IMAGE -> ImagePanel(engine)
                                    Tab.SCALE -> ScalePanel(engine)
                                    Tab.ISO -> IsothermPanel(engine)
                                    Tab.MEASURE -> MeasurePanel(engine, tool) { tool = it }
                                    Tab.FUSION -> FusionPanel(engine, actions.requestCamera)
                                    Tab.MORE -> MorePanel(engine, actions.requestCamera) { screen = Screen.CALIBRATE }
                                }
                                Spacer(Modifier.height(12.dp))
                            }
                        }
                    }
                }

                @Composable fun picture(modifier: Modifier) {
                    Box(modifier) {
                        ThermalSurface(engine, tool, Modifier.fillMaxSize(), onIdleTap = actions.connect)
                        if (engine.scene == null) Empty(engine, actions, Modifier.align(Alignment.Center))
                        Banners(engine, Modifier.align(Alignment.TopCenter))
                    }
                }

                val header: @Composable () -> Unit = { Header(engine, { screen = Screen.LIBRARY }, { topic = null; screen = Screen.GUIDE }, { screen = Screen.SETTINGS }) }
                // imagem com a escala onde a pessoa escolheu
                @Composable fun stage(modifier: Modifier) {
                    val position = engine.settings.scalePosition
                    if (position == ScalePosition.BOTTOM) Column(modifier) { picture(Modifier.weight(1f).fillMaxWidth()); Legend(engine) }
                    else Row(modifier) {
                        if (position == ScalePosition.LEFT) SideLegend(engine)
                        picture(Modifier.weight(1f).fillMaxHeight())
                        if (position == ScalePosition.RIGHT) SideLegend(engine)
                    }
                }

                if (wide) Row(Modifier.fillMaxSize()) {
                    stage(Modifier.weight(1f).fillMaxHeight())
                    Column(Modifier.width(360.dp).fillMaxHeight()) {
                        header()
                        if (tab == null) { Readouts(engine); Spacer(Modifier.weight(1f)) } else panel(Modifier.weight(1f).fillMaxWidth())
                        PlaybackBar(engine)
                        if (tab == null) QuickBar(engine, tool) { tool = it }
                        Shutter(engine)
                        TabBar(tab, selectTab)
                    }
                } else Column(Modifier.fillMaxSize()) {
                    header()
                    Readouts(engine)
                    stage(Modifier.weight(1f).fillMaxWidth())
                    PlaybackBar(engine)
                    if (tab == null) { QuickBar(engine, tool) { tool = it }; Shutter(engine) } else panel(Modifier.height(panelHeight).fillMaxWidth())
                    TabBar(tab, selectTab)
                }
            }
        }
        Toasts(engine)
    }
}

@Composable
private fun Header(engine: Engine, library: () -> Unit, guide: () -> Unit, settings: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 14.dp, end = 4.dp)) {
        val color = when (engine.source) { Source.LIVE -> Good; Source.FROZEN -> Cold; Source.REVIEW -> Accent; else -> Muted }
        Box(Modifier.size(9.dp).clip(CircleShape).background(color))
        Column(Modifier.weight(1f).padding(start = 9.dp)) {
            Text("ThermoCam", fontWeight = FontWeight.Bold, fontSize = 16.sp)
            val extra = if (engine.source == Source.LIVE && engine.fps > 0) " · %.0f qps".format(engine.fps) else ""
            Text(engine.status + extra, color = Muted, fontSize = 11.sp, maxLines = 1)
        }
        IconButton(library) { Icon(Icons.Rounded.PhotoLibrary, "Biblioteca") }
        IconButton(guide) { Icon(Icons.Rounded.HelpOutline, "Ajuda") }
        IconButton(settings) { Icon(Icons.Rounded.Settings, "Ajustes") }
    }
}

@Composable
private fun Readouts(engine: Engine) {
    val scene = engine.scene ?: return
    val out = scene.out
    val unit = engine.settings.unit
    Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        @Composable fun card(name: String, v: Float?, color: Color) {
            Column(Modifier.weight(1f).clip(RoundedCornerShape(14.dp)).background(Panel).padding(vertical = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(name, color = color, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                Text(v?.let { formatValue(it, out.celsius, out.difference, unit) } ?: "—", fontSize = 18.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
            }
        }
        card(if (out.limited) "MÁX. NA ESCALA" else "MÁXIMA", out.shownMax?.value, Hot)
        card("CENTRO", out.values.v[96 * 256 + 128], Color.White)
        card(if (out.limited) "MÍN. NA ESCALA" else "MÍNIMA", out.shownMin?.value, Cold)
    }
}

private fun scaleName(mode: ScaleMode, short: Boolean) = when (mode) {
    ScaleMode.AUTO -> if (short) "auto" else "escala automática"
    ScaleMode.LOCKED -> if (short) "travada 🔒" else "escala travada 🔒"
    ScaleMode.MANUAL -> if (short) "manual ✕" else "escala manual ✕"
    ScaleMode.AREAS -> if (short) "áreas" else "escala pelas áreas"
    ScaleMode.AROUND -> if (short) "centro" else "escala em volta do centro"
}

/** Da automática, trava; de qualquer outra, volta para a automática. */
private fun toggleLock(engine: Engine) =
    engine.edit { it.copy(scaleMode = if (it.scaleMode == ScaleMode.AUTO) ScaleMode.LOCKED else ScaleMode.AUTO) }

private fun draggedText(engine: Engine, d: ScaleDragging): String {
    val r = draggedRange(d.lo, d.hi, d.a, d.b) ?: return "arraste mais"
    val unit = engine.settings.unit
    return formatValue(r.first, true, false, unit) + " a " + formatValue(r.second, true, false, unit)
}

@Composable
private fun SideLegend(engine: Engine) {
    val out = engine.scene?.out ?: return
    val unit = engine.settings.unit
    val right = engine.settings.scalePosition == ScalePosition.RIGHT
    var dragging by remember { mutableStateOf<ScaleDragging?>(null) }
    var editing by remember { mutableStateOf<ScaleEdit?>(null) }
    editing?.let { ScaleEditor(engine, it) { editing = null } }
    Column(Modifier.width(64.dp).fillMaxHeight().padding(vertical = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(formatValue(out.scaleHi, out.celsius, out.difference, unit), fontSize = 11.sp, maxLines = 1,
            modifier = Modifier.clickable { editing = ScaleEdit.HIGH }.padding(vertical = 4.dp))
        Canvas(Modifier.weight(1f).width(52.dp).padding(horizontal = 6.dp, vertical = 4.dp)
            .scaleGestures(engine, true, { dragging = it }) { editing = ScaleEdit.BOTH }) {
            val barWidth = size.width * 0.45f
            val barLeft = if (right) 0f else size.width - barWidth
            val step = size.height / out.legend.size
            out.legend.forEachIndexed { i, c -> drawRect(Color(c), Offset(barLeft, size.height - step * (i + 1)), Size(barWidth, step + 1f)) }
            val peak = maxOf(1, out.histogram.max())
            val row = size.height / out.histogram.size
            val room = size.width - barWidth - 2f
            out.histogram.forEachIndexed { i, n ->
                val length = room * kotlin.math.sqrt(n.toFloat() / peak)
                val x = if (right) barWidth + 2f else room - length
                drawRect(Color(0x55FFFFFF), Offset(x, size.height - row * (i + 1)), Size(length, row * 0.8f))
            }
            dragging?.let { d ->
                val a = size.height * (1f - maxOf(d.a, d.b).coerceIn(0f, 1f))
                val b = size.height * (1f - minOf(d.a, d.b).coerceIn(0f, 1f))
                drawRect(Color.White, Offset(0f, a), Size(size.width, b - a), style = Stroke(2.dp.toPx()))
            }
        }
        Text(formatValue(out.scaleLo, out.celsius, out.difference, unit), fontSize = 11.sp, maxLines = 1,
            modifier = Modifier.clickable { editing = ScaleEdit.LOW }.padding(vertical = 4.dp))
        Text(dragging?.let { draggedText(engine, it) } ?: scaleName(engine.settings.image.scaleMode, true), fontSize = 10.sp,
            color = if (dragging != null) Color.White else Muted, maxLines = 3, textAlign = TextAlign.Center,
            modifier = Modifier.clickable { toggleLock(engine) }.padding(vertical = 4.dp))
    }
}

@Composable
private fun Legend(engine: Engine) {
    val out = engine.scene?.out ?: return
    val unit = engine.settings.unit
    var dragging by remember { mutableStateOf<ScaleDragging?>(null) }
    var editing by remember { mutableStateOf<ScaleEdit?>(null) }
    editing?.let { ScaleEditor(engine, it) { editing = null } }
    Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 4.dp)) {
        Canvas(Modifier.fillMaxWidth().height(38.dp).scaleGestures(engine, false, { dragging = it }) { editing = ScaleEdit.BOTH }.padding(vertical = 4.dp)) {
            val top = size.height * 0.55f
            val peak = maxOf(1, out.histogram.max())
            val bar = size.width / out.histogram.size
            out.histogram.forEachIndexed { i, n ->
                val h = top * kotlin.math.sqrt(n.toFloat() / peak)
                drawRect(Color(0x55FFFFFF), Offset(i * bar, top - h), Size(bar * 0.8f, h))
            }
            val step = size.width / out.legend.size
            out.legend.forEachIndexed { i, c -> drawRect(Color(c), Offset(i * step, top + 1f), Size(step + 1f, size.height - top - 1f)) }
            dragging?.let { d ->
                val a = size.width * minOf(d.a, d.b).coerceIn(0f, 1f)
                val b = size.width * maxOf(d.a, d.b).coerceIn(0f, 1f)
                drawRect(Color.White, Offset(a, 0f), Size(b - a, size.height), style = Stroke(2.dp.toPx()))
            }
        }
        Row {
            Text(formatValue(out.scaleLo, out.celsius, out.difference, unit), fontSize = 12.sp,
                modifier = Modifier.weight(1f).clickable { editing = ScaleEdit.LOW }.padding(vertical = 3.dp))
            Text(
                dragging?.let { draggedText(engine, it) } ?: scaleName(engine.settings.image.scaleMode, false),
                fontSize = 11.sp, color = if (dragging != null) Color.White else Muted,
                modifier = Modifier.clickable { toggleLock(engine) }.padding(horizontal = 8.dp, vertical = 3.dp),
            )
            Text(formatValue(out.scaleHi, out.celsius, out.difference, unit), fontSize = 12.sp, textAlign = TextAlign.End,
                modifier = Modifier.weight(1f).clickable { editing = ScaleEdit.HIGH }.padding(vertical = 3.dp))
        }
    }
}

@Composable
private fun Shutter(engine: Engine) {
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
        val stopped = engine.source == Source.FROZEN
        val review = engine.source == Source.REVIEW
        FilledTonalIconButton({ engine.toggleFreeze() }, Modifier.size(52.dp), enabled = engine.source != Source.DEMO && engine.source != Source.NONE) {
            Icon(if (review) Icons.Rounded.Close else if (stopped) Icons.Rounded.PlayArrow else Icons.Rounded.Pause,
                if (review) "Fechar captura" else if (stopped) "Voltar ao vivo" else "Congelar")
        }
        Box(Modifier.size(68.dp).clip(CircleShape).border(3.dp, Color.White, CircleShape).padding(7.dp).clip(CircleShape)
            .background(if (engine.scene == null) Muted else Color.White).clickable(enabled = engine.scene != null) { engine.capture() })
        val recording = engine.recordingSeconds >= 0
        FilledTonalIconButton({ engine.toggleRecording() }, Modifier.size(52.dp), enabled = recording || engine.source == Source.LIVE) {
            Icon(if (recording) Icons.Rounded.Stop else Icons.Rounded.Videocam, if (recording) "Parar vídeo" else "Gravar vídeo", tint = if (recording) Hot else Color.White)
        }
    }
}

@Composable
private fun TabBar(selected: Tab?, onSelect: (Tab) -> Unit) {
    Row(Modifier.fillMaxWidth().background(Panel).padding(vertical = 6.dp)) {
        for (t in Tab.entries) Column(Modifier.weight(1f).clickable { onSelect(t) }.padding(vertical = 2.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(t.icon, t.label, tint = if (selected == t) Accent else Muted)
            Text(t.label, fontSize = 11.sp, color = if (selected == t) Accent else Muted)
        }
    }
}

@Composable
private fun Banners(engine: Engine, modifier: Modifier) {
    Column(modifier.padding(8.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        @Composable fun pill(text: String, color: Color) = Text(text, fontSize = 12.sp, color = Color.White, textAlign = TextAlign.Center,
            modifier = Modifier.clip(RoundedCornerShape(20.dp)).background(color).padding(horizontal = 12.dp, vertical = 5.dp))
        engine.alarm?.takeIf { engine.source == Source.LIVE }?.let { pill("⚠ $it", Color(0xDDC62828)) }
        if (engine.recordingSeconds >= 0) pill("● GRAVANDO %d:%02d".format(engine.recordingSeconds / 60, engine.recordingSeconds % 60), Color(0xBBC62828))
        engine.rawStatus?.let { Text("● RADIOMÉTRICO $it  ·  toque para parar", fontSize = 12.sp, color = Color.White,
            modifier = Modifier.clip(RoundedCornerShape(20.dp)).background(Color(0xBBC62828)).clickable { engine.stopRawVideo() }.padding(horizontal = 12.dp, vertical = 5.dp)) }
        engine.recordStatus?.let { Text("◎ Recordes: $it  ·  toque para parar", fontSize = 12.sp, color = Color.White, textAlign = TextAlign.Center,
            modifier = Modifier.clip(RoundedCornerShape(20.dp)).background(Color(0xDD2A3246)).clickable { engine.stopRecords() }.padding(horizontal = 12.dp, vertical = 5.dp)) }
        if (engine.rangeShot) Text("◎ Esperando a faixa  ·  toque para cancelar", fontSize = 12.sp, color = Color.White,
            modifier = Modifier.clip(RoundedCornerShape(20.dp)).background(Color(0xDD2A3246)).clickable { engine.armRange(false) }.padding(horizontal = 12.dp, vertical = 5.dp))
        engine.panoramaStatus?.let { status ->
            pill(status, Color(0xDD2A3246))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button({ engine.finishPanorama() }) { Text("Concluir") }
                FilledTonalButton({ engine.cancelPanorama() }) { Text("Cancelar") }
            }
        }
        engine.scene?.out?.note?.let { pill(it, Color(0xBB6D4C00)) }
        if (engine.source == Source.REVIEW) Text("✕ fechar captura", fontSize = 12.sp, color = Color.White,
            modifier = Modifier.clip(RoundedCornerShape(20.dp)).background(Color(0xCC333B4D)).clickable { engine.closeReview() }.padding(horizontal = 12.dp, vertical = 5.dp))
    }
}

@Composable
private fun PlaybackBar(engine: Engine) {
    if (engine.videoFrames == 0) return
    fun time(ms: Int) = "%d:%02d".format(ms / 60000, ms / 1000 % 60)
    Column(Modifier.fillMaxWidth().padding(horizontal = 10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton({ engine.togglePlayback() }) { Icon(if (engine.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, if (engine.playing) "Pausar vídeo" else "Tocar vídeo") }
            Slider(engine.videoAt.toFloat(), { engine.seek(it.toInt()) }, Modifier.weight(1f), valueRange = 0f..maxOf(1, engine.videoFrames - 1).toFloat())
            Text("  " + time(engine.videoTime(engine.videoAt)) + " / " + time(engine.videoTime(engine.videoFrames - 1)), fontSize = 12.sp)
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val peaks = engine.videoPeaks
            if (peaks == null) Text("Procurando máxima e mínima…", fontSize = 12.sp, color = Muted)
            else for ((name, peak) in listOf("Máx" to peaks.first, "Mín" to peaks.second)) AssistChip({ engine.showPeak(peak.first) },
                { Text("$name ${formatValue(peak.second, true, false, engine.settings.unit)} em ${time(engine.videoTime(peak.first))} ›", fontSize = 12.sp) })
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(engine.videoFixed, { engine.fixColors(!engine.videoFixed) }, { Text("Cores fixas no vídeo todo", fontSize = 12.sp) })
            TextButton({ engine.exportVideoCsv() }) { Text("Exportar planilha", fontSize = 12.sp) }
        }
    }
}

@Composable
private fun Empty(engine: Engine, actions: Actions, modifier: Modifier) {
    Column(modifier.padding(30.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(Icons.Rounded.Thermostat, null, tint = Accent, modifier = Modifier.size(64.dp))
        Text(engine.status, textAlign = TextAlign.Center, modifier = Modifier.padding(vertical = 12.dp))
        Button(actions.connect) { Text("Conectar câmera") }
    }
}

@Composable
private fun Toasts(engine: Engine) {
    val text = engine.message ?: return
    LaunchedEffect(text) { delay(2500L + text.length * 35L); engine.message = null }
    Box(Modifier.fillMaxSize().safeDrawingPadding().padding(bottom = 90.dp, start = 24.dp, end = 24.dp), contentAlignment = Alignment.BottomCenter) {
        Text(text, textAlign = TextAlign.Center, fontSize = 13.sp,
            modifier = Modifier.clip(RoundedCornerShape(14.dp)).background(Color(0xF02A3246)).clickable { engine.message = null }.padding(14.dp))
    }
}
