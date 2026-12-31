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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.sp
import dev.thermocam.app.*
import dev.thermocam.app.core.*
import kotlinx.coroutines.delay

private enum class Tab(val label: String, val icon: ImageVector) {
    IMAGE("Imagem", Icons.Rounded.Palette), SCALE("Escala", Icons.Rounded.Straighten), ISO("Destacar", Icons.Rounded.FilterAlt),
    MEASURE("Medir", Icons.Rounded.SquareFoot), FUSION("Fusão", Icons.Rounded.Layers), MORE("Mais", Icons.Rounded.MoreHoriz),
}

private enum class Screen { MAIN, SETTINGS, GUIDE, LIBRARY, CALIBRATE, COMPARE, PANORAMA }

class Actions(val connect: () -> Unit, val requestCamera: () -> Unit)

@Composable
fun App(engine: Engine, actions: Actions) = ThermoTheme {
    var screen by remember { mutableStateOf(Screen.MAIN) }
    var topic by remember { mutableStateOf<String?>(null) }
    var tab by remember { mutableStateOf<Tab?>(null) }
    var tool by remember { mutableStateOf(Tool.MOVE) }
    var selectedId by remember { mutableStateOf<Int?>(null) }
    var deltaPairIndex by remember { mutableStateOf(0) }
    var hideMenu by remember { mutableStateOf(false) }
    // em pé os atalhos ficam recolhidos, para a imagem ocupar o máximo da tela
    var quickOpen by remember { mutableStateOf(false) }
    var pair by remember { mutableStateOf<Pair<Capture, Capture>?>(null) }
    var wideView by remember { mutableStateOf<Capture?>(null) }
    LaunchedEffect(engine.shapes) {
        if (selectedId != null && engine.shapes.none { it.id == selectedId }) selectedId = null
    }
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
                val aligning = aligningNow(engine)
                // ao alinhar, o painel fecha e a imagem fica com a tela inteira
                LaunchedEffect(aligning) { if (aligning) { tab = null; tool = Tool.MOVE; quickOpen = false; selectedId = null } }
                BackHandler(enabled = aligning || hideMenu || quickOpen || selectedId != null || tab != null || tool != Tool.MOVE || engine.source == Source.REVIEW) {
                    if (aligning) engine.toggleManualAlign()
                    else if (hideMenu) hideMenu = false
                    else if (quickOpen) quickOpen = false
                    else if (selectedId != null) selectedId = null
                    else if (tab != null || tool != Tool.MOVE) { tab = null; tool = Tool.MOVE }
                    else engine.closeReview()
                }
                val selectTab: (Tab) -> Unit = { t ->
                    tab = if (tab == t) null else t
                    selectedId = null
                    quickOpen = false
                    if (tab != Tab.MEASURE) tool = Tool.MOVE
                }

                @Composable fun panel(modifier: Modifier) {
                    val open = tab ?: return
                    Column(
                        modifier.clip(RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp)).background(Panel)
                            .border(1.dp, Hairline, RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp))
                    ) {
                        Box(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 2.dp), contentAlignment = Alignment.Center) {
                            Box(Modifier.size(36.dp, 4.dp).clip(CircleShape).background(Hairline))
                        }
                        Row(
                            Modifier.fillMaxWidth().padding(start = 14.dp, end = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(open.icon, null, tint = Accent, modifier = Modifier.size(18.dp))
                            Text(open.label, fontSize = 14.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 8.dp).weight(1f))
                            IconButton({ topic = "Aba ${open.label}"; screen = Screen.GUIDE }, Modifier.size(48.dp)) {
                                Icon(Icons.Rounded.HelpOutline, "Ajuda da aba", tint = Muted, modifier = Modifier.size(19.dp))
                            }
                            IconButton({ tab = null; if (open != Tab.MEASURE) tool = Tool.MOVE }, Modifier.size(48.dp)) {
                                Icon(Icons.Rounded.KeyboardArrowDown, "Fechar aba", tint = Muted, modifier = Modifier.size(22.dp))
                            }
                        }
                        HorizontalDivider(color = Hairline)
                        key(open) {
                            Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 14.dp, vertical = 6.dp)) {
                                when (open) {
                                    Tab.IMAGE -> ImagePanel(engine)
                                    Tab.SCALE -> ScalePanel(engine)
                                    Tab.ISO -> IsothermPanel(engine)
                                    Tab.MEASURE -> MeasurePanel(engine, tool) { tool = it }
                                    Tab.FUSION -> FusionPanel(engine, actions.requestCamera)
                                    Tab.MORE -> MorePanel(engine, actions.requestCamera) { screen = Screen.CALIBRATE }
                                }
                                Spacer(Modifier.height(14.dp))
                            }
                        }
                    }
                }

                @Composable fun picture(modifier: Modifier) {
                    Box(modifier) {
                        ThermalSurface(
                            engine, tool, Modifier.fillMaxSize(),
                            selectedId = selectedId,
                            onSelect = { selectedId = it },
                            onToolChange = { tool = it },
                            onIdleTap = actions.connect,
                        )
                        if (engine.scene == null) Empty(engine, actions, Modifier.align(Alignment.Center))
                        if (engine.stale) Box(Modifier.matchParentSize().background(Color(0x99090B10)))
                        if (!aligningNow(engine)) Banners(engine, actions.connect, Modifier.align(Alignment.TopCenter))
                        val out = engine.scene?.out
                        val results = out?.shapes.orEmpty().filter { (shape, _) -> engine.shapes.any { it.id == shape.id } }
                        if (out != null && results.size >= 2) {
                            val selectedEntry = selectedId?.let { id -> results.firstOrNull { it.first.id == id } }
                            val (a, b) = if (selectedEntry != null) {
                                val others = results.filter { it.first.id != selectedEntry.first.id }
                                selectedEntry to others[deltaPairIndex % others.size]
                            } else {
                                val i = deltaPairIndex % results.size
                                results[i] to results[(i + 1) % results.size]
                            }
                            val diff = representative(a) - representative(b)
                            Row(
                                Modifier.align(Alignment.BottomStart).padding(8.dp)
                                    .clip(RoundedCornerShape(14.dp)).background(Color(0xE6090B10))
                                    .border(1.dp, Outline, RoundedCornerShape(14.dp))
                                    .clickable { deltaPairIndex++ }
                                    .padding(horizontal = 9.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Text("Δ ${a.first.title}−${b.first.title}:", fontSize = 11.sp, color = Accent, fontWeight = FontWeight.Bold)
                                Text(formatValue(diff, out.celsius, true, engine.settings.unit), fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Color.White, style = tnumStyle())
                                if (results.size > 2) Icon(Icons.Rounded.SwapHoriz, null, tint = Muted, modifier = Modifier.size(12.dp))
                            }
                        }
                        if (engine.scene != null && !aligningNow(engine)) {
                            Box(
                                Modifier.align(Alignment.TopEnd).padding(1.dp).size(48.dp).clip(CircleShape)
                                    .clickable {
                                        hideMenu = !hideMenu
                                        if (hideMenu) tab = null
                                    },
                                contentAlignment = Alignment.Center,
                            ) {
                                Box(Modifier.size(34.dp).background(Color(0xA8090B10), CircleShape).border(1.dp, Outline, CircleShape))
                                Icon(
                                    if (hideMenu) Icons.Rounded.FullscreenExit else Icons.Rounded.Fullscreen,
                                    if (hideMenu) "Mostrar menu" else "Esconder menu",
                                    tint = if (hideMenu) Accent else Color.White,
                                    modifier = Modifier.size(19.dp),
                                )
                            }
                            if (hideMenu && !engine.stale) {
                                Box(
                                    Modifier.align(Alignment.BottomCenter).padding(bottom = 8.dp).size(48.dp).clip(CircleShape)
                                        .clickable { engine.capture() },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Box(Modifier.size(44.dp).background(Color(0xB8090B10), CircleShape).border(1.5.dp, Color.White.copy(alpha = 0.6f), CircleShape))
                                    Icon(Icons.Rounded.PhotoCamera, "Tirar foto", tint = Color.White, modifier = Modifier.size(20.dp))
                                }
                            }
                        }
                    }
                }

                val header: @Composable () -> Unit = { Header(engine, wide, { screen = Screen.LIBRARY }, { topic = null; screen = Screen.GUIDE }, { screen = Screen.SETTINGS }) }
                @Composable fun quickBar() = QuickBar(engine, tool, selectedId, { tool = it }, { selectedId = it }, actions.requestCamera)
                // imagem com a escala onde a pessoa escolheu
                @Composable fun stage(modifier: Modifier) {
                    // deitado falta altura: a escala de baixo vai para o lado e a imagem ganha a tela toda
                    val chosen = engine.settings.scalePosition
                    val position = if (wide && chosen == ScalePosition.BOTTOM) ScalePosition.RIGHT else chosen
                    if (position == ScalePosition.BOTTOM) Column(modifier) { picture(Modifier.weight(1f).fillMaxWidth()); Legend(engine) }
                    else Row(modifier) {
                        if (position == ScalePosition.LEFT) SideLegend(engine)
                        picture(Modifier.weight(1f).fillMaxHeight())
                        if (position == ScalePosition.RIGHT) SideLegend(engine)
                    }
                }

                if (aligning) Column(Modifier.fillMaxSize()) {
                    picture(Modifier.weight(1f).fillMaxWidth())
                    Text("Arraste a foto para encaixar; a pinça dá zoom nela.", fontSize = 12.sp, color = Muted,
                        textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp))
                    Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton({ engine.autoAlignFusion() }, Modifier.weight(1f).heightIn(min = 48.dp), enabled = !engine.aligning) {
                            Text(if (engine.aligning) "Alinhando…" else "Alinhar sozinho")
                        }
                        Button({ engine.toggleManualAlign() }, Modifier.weight(1f).heightIn(min = 48.dp)) { Text("Concluir ajuste") }
                    }
                } else if (wide) Row(Modifier.fillMaxSize()) {
                    stage(Modifier.weight(1f).fillMaxHeight())
                    if (!hideMenu) Column(Modifier.width(360.dp).fillMaxHeight()) {
                        header()
                        // o miolo rola em tela baixa, para o disparador e as abas nunca saírem da tela
                        if (tab == null) Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.SpaceBetween) {
                            Readouts(engine)
                            Column {
                                SelectedShapeBar(engine, selectedId) { selectedId = null }
                                QuickBar(engine, tool, selectedId, { tool = it }, { selectedId = it }, actions.requestCamera, oneLine = true)
                            }
                        } else panel(Modifier.weight(1f).fillMaxWidth())
                        PlaybackBar(engine)
                        if (engine.source == Source.REVIEW) ReviewBar(engine) else Shutter(engine, trailing = { FusionButton(engine, actions.requestCamera) })
                        TabBar(tab, selectTab)
                    }
                } else Column(Modifier.fillMaxSize()) {
                    if (!hideMenu) header()
                    Readouts(engine, compact = true)
                    Box(Modifier.weight(1f).fillMaxWidth()) {
                        stage(Modifier.fillMaxSize())
                        if (quickOpen && !hideMenu && tab == null && tool == Tool.MOVE) Box(Modifier.align(Alignment.BottomCenter)) { quickBar() }
                    }
                    PlaybackBar(engine)
                    if (!hideMenu) {
                        if (tab == null) {
                            SelectedShapeBar(engine, selectedId) { selectedId = null }
                            // com uma ferramenta ligada a barra sai de cima da imagem, onde se vai tocar
                            if (tool != Tool.MOVE) quickBar()
                            if (engine.source == Source.REVIEW) {
                                QuickToggle(quickOpen, Modifier.align(Alignment.Start).padding(start = 12.dp)) { quickOpen = !quickOpen }
                                ReviewBar(engine)
                            } else Shutter(engine, { QuickToggle(quickOpen, Modifier) { quickOpen = !quickOpen } }) { FusionButton(engine, actions.requestCamera) }
                        } else panel(Modifier.height(panelHeight).fillMaxWidth())
                        TabBar(tab, selectTab)
                    }
                }
            }
        }
        Toasts(engine)
    }
}

private fun aligningNow(engine: Engine) = engine.aligningByHand && engine.settings.fusion != Fusion.OFF

/** Fusão sempre à mão, ao lado do disparador: modos e alinhamento sem abrir a aba. */
@Composable
private fun FusionButton(engine: Engine, requestCamera: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    val s = engine.settings
    val on = s.fusion != Fusion.OFF
    Box {
        Box(Modifier.size(48.dp).clip(CircleShape).clickable { menu = true }, contentAlignment = Alignment.Center) {
            Box(Modifier.size(44.dp).background(if (on) Accent.copy(alpha = 0.18f) else Panel, CircleShape)
                .border(1.dp, if (on) Accent else Outline, CircleShape))
            Icon(Icons.Rounded.Layers, "Fusão com a câmera", tint = if (on) Accent else Color.White, modifier = Modifier.size(22.dp))
        }
        DropdownMenu(menu, { menu = false }) {
            for (m in Fusion.entries) {
                val label = when (m) {
                    Fusion.OFF -> "Fusão desligada"
                    Fusion.DETAIL -> "Fusão: Detalhes"
                    Fusion.EDGES -> "Fusão: Contornos"
                    Fusion.BLEND -> "Fusão: Mistura"
                    Fusion.SPLIT -> "Fusão: Cortina"
                }
                DropdownMenuItem(
                    text = { Text(label, fontWeight = if (s.fusion == m) FontWeight.Bold else FontWeight.Normal) },
                    onClick = { menu = false; if (m != Fusion.OFF) requestCamera(); engine.update(s.copy(fusion = m)) },
                    trailingIcon = if (s.fusion == m) { { Icon(Icons.Rounded.Check, null, tint = Accent, modifier = Modifier.size(16.dp)) } } else null,
                )
            }
            if (on) {
                HorizontalDivider()
                DropdownMenuItem(text = { Text("Alinhar na tela cheia") }, onClick = { menu = false; engine.toggleManualAlign() },
                    leadingIcon = { Icon(Icons.Rounded.OpenWith, null, modifier = Modifier.size(18.dp)) })
                DropdownMenuItem(text = { Text("Alinhar sozinho") }, enabled = !engine.aligning, onClick = { menu = false; engine.autoAlignFusion() },
                    leadingIcon = { Icon(Icons.Rounded.AutoFixHigh, null, modifier = Modifier.size(18.dp)) })
            }
        }
    }
}

/** Mostra ou recolhe os atalhos sobre a imagem. */
@Composable
private fun QuickToggle(open: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Box(modifier.size(48.dp).clip(CircleShape).clickable(onClick = onClick), contentAlignment = Alignment.Center) {
        Box(Modifier.size(44.dp).background(if (open) Accent.copy(alpha = 0.18f) else Panel, CircleShape)
            .border(1.dp, if (open) Accent else Outline, CircleShape))
        Icon(Icons.Rounded.Apps, if (open) "Fechar atalhos" else "Abrir atalhos", tint = if (open) Accent else Color.White,
            modifier = Modifier.size(22.dp))
    }
}

@Composable
private fun Header(engine: Engine, titled: Boolean, library: () -> Unit, guide: () -> Unit, settings: () -> Unit) {
    var editingEmissivity by remember { mutableStateOf(false) }
    if (editingEmissivity) EmissivitySheet(engine) { editingEmissivity = false }
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 10.dp, end = 6.dp, top = 2.dp, bottom = 0.dp)) {
        val color = when (engine.source) { Source.LIVE -> Good; Source.FROZEN -> Cold; Source.REVIEW -> Accent; else -> Muted }
        Column(Modifier.weight(1f).padding(end = 6.dp)) {
            if (titled) Text("ThermoCam", fontWeight = FontWeight.Bold, fontSize = 16.sp)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Box(Modifier.size(6.dp).clip(CircleShape).background(color))
                val extra = if (engine.source == Source.LIVE && engine.fps > 0) " · %.0f quadros/s".format(engine.fps) else ""
                // até duas linhas: os avisos de permissão e de falha precisam caber inteiros
                Text(engine.status + extra, color = Muted, fontSize = 11.sp, lineHeight = 14.sp, style = tnumStyle(),
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.heightIn(min = 48.dp).widthIn(min = 48.dp).clip(RoundedCornerShape(12.dp)).clickable { editingEmissivity = true }, contentAlignment = Alignment.Center) {
                Column(
                    Modifier.clip(RoundedCornerShape(12.dp)).background(Card)
                        .border(1.dp, Outline, RoundedCornerShape(12.dp))
                        .padding(horizontal = 7.dp, vertical = 3.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text("material", fontSize = 11.sp, lineHeight = 13.sp, color = Accent)
                    Text("%.2f".format(engine.activeEnvironment.emissivity), fontSize = 11.sp, lineHeight = 13.sp, fontWeight = FontWeight.Bold, color = Color.White, style = tnumStyle())
                }
            }
            @Composable fun navBtn(icon: ImageVector, label: String, onClick: () -> Unit) {
                Box(Modifier.size(48.dp).clip(CircleShape).clickable(onClick = onClick), contentAlignment = Alignment.Center) {
                    Box(
                        Modifier.size(32.dp).background(Panel, CircleShape).border(1.dp, Outline, CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(icon, label, tint = Color.White, modifier = Modifier.size(17.dp))
                    }
                }
            }
            navBtn(Icons.Rounded.PhotoLibrary, "Biblioteca", library)
            navBtn(Icons.Rounded.HelpOutline, "Ajuda", guide)
            navBtn(Icons.Rounded.Settings, "Ajustes", settings)
        }
    }
}

@Composable
/** [compact]: só ícone e valor, numa linha fina, para não tirar altura da imagem em pé. */
private fun Readouts(engine: Engine, compact: Boolean = false) {
    val scene = engine.scene ?: return
    val out = scene.out
    val s = engine.settings
    val unit = s.unit
    Row(Modifier.fillMaxWidth().alpha(if (engine.stale) 0.4f else 1f).padding(horizontal = 10.dp, vertical = if (compact) 0.dp else 2.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        fun toggled(name: String, on: Boolean) { engine.message = "Mira $name " + if (on) "ligada." else "desligada." }
        @Composable fun card(label: String, icon: ImageVector, v: Float, color: Color, active: Boolean, onToggle: () -> Unit) {
            Row(
                // em pé não há caixa: só o texto, para a altura ficar com a imagem
                Modifier.weight(1f).clip(RoundedCornerShape(if (compact) 6.dp else 12.dp))
                    .then(if (compact) Modifier else Modifier.background(Panel)
                        .border(1.dp, if (active) color.copy(alpha = 0.45f) else Outline, RoundedCornerShape(12.dp)))
                    .clickable(onClick = onToggle)
                    .semantics { stateDescription = if (active) "ligada" else "desligada" }
                    .padding(vertical = if (compact) 1.dp else 5.dp, horizontal = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
            ) {
                if (compact) {
                    Icon(icon, label, tint = if (active) color else Muted, modifier = Modifier.padding(end = 4.dp).size(14.dp))
                    Text(out.measureText(v, unit), fontSize = 13.sp, fontWeight = FontWeight.Bold, color = if (active) Color.White else Muted, style = tnumStyle(), maxLines = 1)
                } else Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                        Icon(icon, null, tint = if (active) color else Muted, modifier = Modifier.size(12.dp))
                        Text(label, fontSize = 11.sp, color = if (active) Color.White else Muted, maxLines = 1)
                    }
                    Text(out.measureText(v, unit), fontSize = 14.sp, fontWeight = FontWeight.Bold, style = tnumStyle(), maxLines = 1)
                }
            }
        }
        card("Máxima", Icons.Rounded.ArrowUpward, out.shownMax.value, Hot, s.showHot) {
            engine.update(s.copy(showHot = !s.showHot)); toggled("da máxima", !s.showHot)
        }
        card("Centro", Icons.Rounded.MyLocation, out.values.v[96 * 256 + 128], Color.White, s.showCenter) {
            engine.update(s.copy(showCenter = !s.showCenter)); toggled("do centro", !s.showCenter)
        }
        card("Mínima", Icons.Rounded.ArrowDownward, out.shownMin.value, Cold, s.showCold) {
            engine.update(s.copy(showCold = !s.showCold)); toggled("da mínima", !s.showCold)
        }
    }
}

private fun scaleName(mode: ScaleMode, short: Boolean) = when (mode) {
    ScaleMode.AUTO -> if (short) "auto" else "automática"
    ScaleMode.LOCKED, ScaleMode.MANUAL -> "fixa"
    ScaleMode.AREAS -> if (short) "áreas" else "auto: áreas"
    ScaleMode.AROUND -> if (short) "centro" else "auto: centro"
}

private fun scaleIcon(mode: ScaleMode) = when (mode) {
    ScaleMode.AUTO -> Icons.Rounded.AutoAwesome
    ScaleMode.LOCKED -> Icons.Rounded.Lock
    ScaleMode.MANUAL -> Icons.Rounded.Lock
    ScaleMode.AREAS -> Icons.Rounded.CropFree
    ScaleMode.AROUND -> Icons.Rounded.CenterFocusWeak
}

/** Alterna entre fixa e automática. */
private fun toggleLock(engine: Engine) =
    engine.edit { it.copy(scaleMode = if (it.scaleMode == ScaleMode.LOCKED || it.scaleMode == ScaleMode.MANUAL) ScaleMode.AUTO else ScaleMode.LOCKED) }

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
    Column(Modifier.width(56.dp).fillMaxHeight().padding(vertical = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(out.limitLabel(true, out.measureText(out.scaleHi, unit), "\n"), fontSize = 11.sp, style = tnumStyle(), maxLines = 2, textAlign = TextAlign.Center,
            modifier = Modifier.clip(RoundedCornerShape(6.dp)).clickable { editing = ScaleEdit.HIGH }.heightIn(min = 48.dp).wrapContentHeight().padding(horizontal = 4.dp, vertical = 3.dp))
        Canvas(Modifier.weight(1f).width(52.dp).padding(horizontal = 6.dp, vertical = 4.dp)
            .scaleGestures(engine, true, { dragging = it }) { editing = ScaleEdit.BOTH }) {
            val barWidth = size.width * 0.45f
            val barLeft = if (right) 0f else size.width - barWidth
            val step = size.height / out.legend.size
            out.legend.forEachIndexed { i, c -> drawRect(Color(c), Offset(barLeft, size.height - step * (i + 1)), Size(barWidth, step + 1f)) }
            drawRoundRect(Hairline, Offset(barLeft, 0f), Size(barWidth, size.height), CornerRadius(3.dp.toPx()), style = Stroke(1.dp.toPx()))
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
        Text(out.limitLabel(false, out.measureText(out.scaleLo, unit), "\n"), fontSize = 11.sp, style = tnumStyle(), maxLines = 2, textAlign = TextAlign.Center,
            modifier = Modifier.clip(RoundedCornerShape(6.dp)).clickable { editing = ScaleEdit.LOW }.heightIn(min = 48.dp).wrapContentHeight().padding(horizontal = 4.dp, vertical = 3.dp))
        val mode = engine.settings.image.scaleMode
        val locked = mode != ScaleMode.AUTO
        Box(Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable { toggleLock(engine) }, contentAlignment = Alignment.Center) {
            Row(
                Modifier.clip(RoundedCornerShape(8.dp)).background(if (locked) Accent.copy(alpha = 0.14f) else Panel)
                    .border(1.dp, if (locked) Accent.copy(alpha = 0.45f) else Outline, RoundedCornerShape(8.dp))
                    .padding(horizontal = 5.dp, vertical = 3.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                if (dragging == null) Icon(scaleIcon(mode), null, tint = if (locked) Accent else Muted, modifier = Modifier.size(11.dp))
                Text(dragging?.let { draggedText(engine, it) } ?: scaleName(mode, true), fontSize = 11.sp,
                    color = if (dragging != null) Color.White else if (locked) Accent else Muted, maxLines = 2, textAlign = TextAlign.Center)
            }
        }
    }
}

@Composable
private fun Legend(engine: Engine) {
    val out = engine.scene?.out ?: return
    val unit = engine.settings.unit
    var dragging by remember { mutableStateOf<ScaleDragging?>(null) }
    var editing by remember { mutableStateOf<ScaleEdit?>(null) }
    editing?.let { ScaleEditor(engine, it) { editing = null } }
    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 2.dp)) {
        Canvas(Modifier.fillMaxWidth().height(26.dp).scaleGestures(engine, false, { dragging = it }) { editing = ScaleEdit.BOTH }.padding(vertical = 2.dp)) {
            val top = size.height * 0.55f
            val peak = maxOf(1, out.histogram.max())
            val bar = size.width / out.histogram.size
            out.histogram.forEachIndexed { i, n ->
                val h = top * kotlin.math.sqrt(n.toFloat() / peak)
                drawRect(Color(0x55FFFFFF), Offset(i * bar, top - h), Size(bar * 0.8f, h))
            }
            val step = size.width / out.legend.size
            out.legend.forEachIndexed { i, c -> drawRect(Color(c), Offset(i * step, top + 1f), Size(step + 1f, size.height - top - 1f)) }
            drawRoundRect(Hairline, Offset(0f, top + 1f), Size(size.width, size.height - top - 1f), CornerRadius(3.dp.toPx()), style = Stroke(1.dp.toPx()))
            dragging?.let { d ->
                val a = size.width * minOf(d.a, d.b).coerceIn(0f, 1f)
                val b = size.width * maxOf(d.a, d.b).coerceIn(0f, 1f)
                drawRect(Color.White, Offset(a, 0f), Size(b - a, size.height), style = Stroke(2.dp.toPx()))
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(out.limitLabel(false, out.measureText(out.scaleLo, unit)), fontSize = 11.sp, style = tnumStyle(),
                modifier = Modifier.weight(1f).clip(RoundedCornerShape(6.dp)).clickable { editing = ScaleEdit.LOW }.heightIn(min = 48.dp).wrapContentHeight().padding(vertical = 1.dp))
            val mode = engine.settings.image.scaleMode
            val locked = mode != ScaleMode.AUTO
            Box(Modifier.heightIn(min = 48.dp).widthIn(min = 48.dp).clickable { toggleLock(engine) }, contentAlignment = Alignment.Center) {
                Row(
                    Modifier.clip(RoundedCornerShape(10.dp)).background(if (locked) Accent.copy(alpha = 0.14f) else Panel)
                        .border(1.dp, if (locked) Accent.copy(alpha = 0.45f) else Outline, RoundedCornerShape(10.dp))
                        .padding(horizontal = 8.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    if (dragging == null) Icon(scaleIcon(mode), null, tint = if (locked) Accent else Muted, modifier = Modifier.size(11.dp))
                    Text(
                        dragging?.let { draggedText(engine, it) } ?: scaleName(mode, false),
                        fontSize = 11.sp, color = if (dragging != null) Color.White else if (locked) Accent else Muted,
                    )
                }
            }
            Text(out.limitLabel(true, out.measureText(out.scaleHi, unit)), fontSize = 11.sp, style = tnumStyle(), textAlign = TextAlign.End,
                modifier = Modifier.weight(1f).clip(RoundedCornerShape(6.dp)).clickable { editing = ScaleEdit.HIGH }.heightIn(min = 48.dp).wrapContentHeight().padding(vertical = 1.dp))
        }
    }
}

@Composable
private fun Shutter(engine: Engine, leading: (@Composable () -> Unit)? = null, trailing: (@Composable () -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
        leading?.invoke()
        val stopped = engine.source == Source.FROZEN
        val review = engine.source == Source.REVIEW
        val freezeEnabled = engine.source != Source.DEMO && engine.source != Source.NONE
        Box(
            Modifier.size(48.dp).clip(CircleShape)
                .clickable { if (freezeEnabled) engine.toggleFreeze() else engine.message = "Congelar precisa da câmera ligada." },
            contentAlignment = Alignment.Center,
        ) {
            Box(Modifier.size(44.dp).background(if (stopped) Cold.copy(alpha = 0.18f) else Panel, CircleShape)
                .border(1.dp, if (stopped) Cold.copy(alpha = 0.6f) else Outline, CircleShape))
            Icon(
                if (review) Icons.Rounded.Close else if (stopped) Icons.Rounded.PlayArrow else Icons.Rounded.Pause,
                if (review) "Fechar captura" else if (stopped) "Voltar ao vivo" else "Congelar",
                tint = if (!freezeEnabled) Muted.copy(alpha = 0.4f) else if (stopped) Cold else Color.White,
                modifier = Modifier.size(20.dp),
            )
        }
        Box(
            Modifier.alpha(if (engine.stale) 0.35f else 1f).size(56.dp).clip(CircleShape)
                .border(3.dp, if (engine.scene == null) Outline else Color.White, CircleShape)
                .padding(5.dp).clip(CircleShape)
                .background(if (engine.scene == null) Muted.copy(alpha = 0.35f) else Color.White)
                .clickable(enabled = engine.scene != null && !engine.stale) { engine.capture() }
                .semantics { contentDescription = "Tirar foto" },
        )
        val recording = engine.recordingSeconds >= 0
        val recordEnabled = recording || engine.source == Source.LIVE
        // sem câmera ao vivo o próprio toggleRecording() explica o motivo
        Box(
            Modifier.size(48.dp).clip(CircleShape).clickable { engine.toggleRecording() },
            contentAlignment = Alignment.Center,
        ) {
            Box(Modifier.size(44.dp).background(if (recording) DangerSurface else Panel, CircleShape)
                .border(1.dp, if (recording) Hot else Outline, CircleShape))
            Icon(
                if (recording) Icons.Rounded.Stop else Icons.Rounded.Videocam,
                if (recording) "Parar vídeo" else "Gravar vídeo",
                tint = if (!recordEnabled) Muted.copy(alpha = 0.4f) else if (recording) Hot else Color.White,
                modifier = Modifier.size(20.dp),
            )
        }
        if (trailing != null) trailing() else if (leading != null) Spacer(Modifier.size(48.dp))
    }
}

@Composable
private fun TabBar(selected: Tab?, onSelect: (Tab) -> Unit) {
    Column(Modifier.fillMaxWidth().background(Panel)) {
        HorizontalDivider(color = Hairline)
        Row(Modifier.fillMaxWidth()) {
            for (t in Tab.entries) {
                val active = selected == t
                Column(
                    Modifier.weight(1f).clickable { onSelect(t) }.heightIn(min = 48.dp).padding(vertical = 1.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Box(
                        Modifier.clip(RoundedCornerShape(10.dp))
                            .background(if (active) Accent.copy(alpha = 0.16f) else Color.Transparent)
                            .padding(horizontal = 10.dp, vertical = 2.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(t.icon, t.label, tint = if (active) Accent else Muted, modifier = Modifier.size(19.dp))
                    }
                    // com a fonte grande a palavra passa um pouco da coluna em vez de quebrar no meio
                    Text(t.label, fontSize = with(LocalDensity.current) { (11 * minOf(fontScale, 1.3f) / fontScale).sp }, fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                        color = if (active) Accent else Muted, maxLines = 1, softWrap = false, overflow = TextOverflow.Visible)
                }
            }
        }
    }
}

@Composable
private fun Banners(engine: Engine, reconnect: () -> Unit, modifier: Modifier) {
    var discarding by remember { mutableStateOf(false) }
    if (engine.panoramaStatus == null) discarding = false
    if (discarding) AlertDialog(
        onDismissRequest = { discarding = false },
        title = { Text("Descartar o panorama?") },
        text = { Text("As fotos deste panorama serão perdidas.") },
        confirmButton = { TextButton({ discarding = false; engine.cancelPanorama() }) { Text("Descartar") } },
        dismissButton = { TextButton({ discarding = false }) { Text("Continuar") } },
    )
    Column(modifier.padding(8.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        @Composable fun pill(text: String, icon: ImageVector?, color: Color, onClick: (() -> Unit)? = null) {
            Row(
                Modifier.clip(RoundedCornerShape(20.dp)).background(color)
                    .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(20.dp))
                    .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
                    .padding(horizontal = 12.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (icon != null) Icon(icon, null, tint = Color.White, modifier = Modifier.size(14.dp))
                Text(text, fontSize = 12.sp, color = Color.White, textAlign = TextAlign.Center, style = tnumStyle())
            }
        }
        if (engine.stale) {
            pill("Câmera desconectada. Esta imagem é antiga.", Icons.Rounded.Warning, Color(0xEEC62828))
            Button(reconnect) { Text("Reconectar") }
        }
        engine.alarm?.takeIf { engine.source == Source.LIVE }?.let { pill(it, Icons.Rounded.Warning, Color(0xDDC62828)) }
        if (engine.recordingSeconds >= 0) pill("GRAVANDO %d:%02d".format(engine.recordingSeconds / 60, engine.recordingSeconds % 60),
            Icons.Rounded.FiberManualRecord, Color(0xF0C62828))
        engine.rawStatus?.let { pill("RADIOMÉTRICO $it · toque para parar", Icons.Rounded.FiberManualRecord, Color(0xF0C62828)) { engine.stopRawVideo() } }
        engine.recordStatus?.let { pill("Recordes: $it · toque para parar", Icons.Rounded.TrackChanges, Color(0xE01A202E)) { engine.stopRecords() } }
        if (engine.rangeShot) pill("Esperando a faixa · toque para cancelar", Icons.Rounded.TrackChanges, Color(0xE01A202E)) { engine.armRange(false) }
        engine.panoramaStatus?.let { status ->
            pill(status, Icons.Rounded.Panorama, Color(0xE01A202E))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button({ engine.finishPanorama() }) { Text("Concluir") }
                // antes da primeira imagem não há o que perder
                FilledTonalButton({ if ("segure firme" in status) engine.cancelPanorama() else discarding = true }) { Text("Cancelar") }
            }
        }
        engine.scene?.out?.note?.let { pill(it, Icons.Rounded.Info, Color(0xCC6D4C00)) }

        val s = engine.settings
        val i = s.image
        if (i.liveMode == LiveMode.AIRFLOW) engine.scene?.out?.flowStatus?.let {
            pill(it, Icons.Rounded.Info, Color(0xEA064957))
        }
        val areaFocus = i.isolateAreas && engine.shapes.any { it.isArea }
        if (areaFocus || i.isoMode != IsoMode.OFF || i.liveMode != LiveMode.NORMAL || i.hotSpots || s.fusion != Fusion.OFF) {
            Row(
                Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                @Composable fun modePill(text: String, onClose: () -> Unit) {
                    Box(Modifier.heightIn(min = 48.dp).widthIn(min = 48.dp).clickable(onClick = onClose), contentAlignment = Alignment.Center) {
                        Row(
                            Modifier.clip(RoundedCornerShape(16.dp)).background(Color(0xD8121620))
                                .border(1.dp, Accent.copy(alpha = 0.5f), RoundedCornerShape(16.dp))
                                .padding(horizontal = 9.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(text, fontSize = 11.sp, color = Color.White, fontWeight = FontWeight.Normal)
                            Icon(Icons.Rounded.Close, "Desligar $text", tint = Accent, modifier = Modifier.size(13.dp))
                        }
                    }
                }
                if (areaFocus) modePill("Só nas áreas") { engine.toggleAreaFocus() }
                if (i.liveMode != LiveMode.AIRFLOW && i.isoMode != IsoMode.OFF) modePill("Faixa") { engine.edit { it.copy(isoMode = IsoMode.OFF) } }
                if (i.liveMode != LiveMode.NORMAL) {
                    val label = when (i.liveMode) {
                        LiveMode.HOLD_MAX -> "Reter máx."
                        LiveMode.HOLD_MIN -> "Reter mín."
                        LiveMode.AIRFLOW -> "Fluxo · " + i.flowView.label
                        LiveMode.DIFFERENCE -> "Diferença"
                        LiveMode.NORMAL -> ""
                    }
                    Row(
                        Modifier.clip(RoundedCornerShape(16.dp)).background(Color(0xD8121620))
                            .border(1.dp, Accent.copy(alpha = 0.5f), RoundedCornerShape(16.dp))
                            .padding(start = 9.dp, end = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(label, fontSize = 11.sp, color = Color.White, fontWeight = FontWeight.Normal)
                        Box(Modifier.size(48.dp).clip(CircleShape).clickable { engine.restartHold() }, contentAlignment = Alignment.Center) {
                            Icon(Icons.Rounded.Refresh, "Reiniciar retenção", tint = Color.White, modifier = Modifier.size(18.dp))
                        }
                        Box(Modifier.size(48.dp).clip(CircleShape).clickable { engine.setLiveMode(LiveMode.NORMAL) }, contentAlignment = Alignment.Center) {
                            Icon(Icons.Rounded.Close, "Desligar $label", tint = Accent, modifier = Modifier.size(18.dp))
                        }
                    }
                }
                if (i.liveMode != LiveMode.AIRFLOW && i.hotSpots) modePill("Pontos quentes") { engine.edit { it.copy(hotSpots = false) } }
                if (s.fusion != Fusion.OFF) modePill("Fusão") { engine.update(s.copy(fusion = Fusion.OFF)) }
            }
        }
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
            Text("  " + time(engine.videoTime(engine.videoAt)) + " / " + time(engine.videoTime(engine.videoFrames - 1)), fontSize = 12.sp, style = tnumStyle())
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val peaks = engine.videoPeaks
            if (peaks == null) Text("Procurando máxima e mínima…", fontSize = 12.sp, color = Muted)
            else for ((name, peak) in listOf("Máx" to peaks.first, "Mín" to peaks.second)) AssistChip({ engine.showPeak(peak.first) },
                { Text("$name ${formatValue(peak.second, true, false, engine.settings.unit)} em ${time(engine.videoTime(peak.first))} ›", fontSize = 12.sp, style = tnumStyle()) })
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
        Box(
            Modifier.size(80.dp).clip(CircleShape).background(Card).border(1.dp, Hairline, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Rounded.Thermostat, null, tint = Accent, modifier = Modifier.size(44.dp))
        }
        Text(engine.status, textAlign = TextAlign.Center, modifier = Modifier.padding(vertical = 14.dp))
        val connecting = engine.status == "Conectando…"
        Button(actions.connect, enabled = !connecting) {
            if (connecting) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
            else Icon(Icons.Rounded.Usb, null, Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text("Conectar câmera")
        }
    }
}

@Composable
private fun Toasts(engine: Engine) {
    val text = engine.message ?: return
    val undo = engine.undo?.takeIf { it.label == text && (it.onlyFor == null || it.onlyFor == engine.settings) }
    val hasUndo = undo != null
    LaunchedEffect(text, undo) {
        delay(if (hasUndo) 6000L else 2500L + text.length * 35L)
        engine.message = null
        engine.clearUndo()
    }
    Box(Modifier.fillMaxSize().safeDrawingPadding().padding(top = if (engine.stale) 210.dp else 140.dp, start = 20.dp, end = 20.dp), contentAlignment = Alignment.TopCenter) {
        Row(
            Modifier.clip(RoundedCornerShape(14.dp)).background(Color(0xF21A202E))
                .border(1.dp, Outline, RoundedCornerShape(14.dp))
                .clickable { engine.message = null; engine.clearUndo() }
                .padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(text, textAlign = TextAlign.Center, fontSize = 12.sp, lineHeight = 16.sp, modifier = Modifier.weight(1f, fill = false))
            if (hasUndo) {
                Text(
                    "Desfazer",
                    fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Accent,
                    modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(Accent.copy(alpha = 0.16f))
                        .clickable { engine.runUndo() }
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                )
            }
        }
    }
}
