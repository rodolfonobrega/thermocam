package dev.thermocam.app.ui

import android.content.Intent
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.thermocam.app.*
import dev.thermocam.app.core.*
import kotlin.math.abs
import kotlin.math.floor

/** Atalhos agrupados da tela principal: medir, focar área, paleta, camadas, modos/tempo, recordes, calibração e apagar. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun QuickBar(engine: Engine, tool: Tool, selectedId: Int?, onTool: (Tool) -> Unit, onSelect: (Int?) -> Unit, requestCamera: () -> Unit, oneLine: Boolean = false) {
    if (engine.scene == null) return
    val s = engine.settings
    var measureMenu by remember { mutableStateOf(false) }
    var palettes by remember { mutableStateOf(false) }
    var layersMenu by remember { mutableStateOf(false) }
    var modesMenu by remember { mutableStateOf(false) }
    var namingMode by remember { mutableStateOf(false) }
    if (namingMode) TextDialog("Nome do cenário", "", { namingMode = false }) { if (it.isNotEmpty()) engine.saveMode(it) }

    if (tool == Tool.ERASE) {
        val out = engine.scene?.out
        val statsMap = out?.shapes?.associate { it.first.id to it.second }.orEmpty()
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 2.dp)
                .clip(RoundedCornerShape(16.dp)).background(DangerSurface)
                .border(1.dp, Hot.copy(alpha = 0.5f), RoundedCornerShape(16.dp))
                .padding(horizontal = 10.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Rounded.DeleteOutline, "Modo apagar", tint = Hot, modifier = Modifier.size(18.dp))
                Text("Toque no que quer apagar", fontSize = 12.sp, fontWeight = FontWeight.Medium, color = Color.White, modifier = Modifier.weight(1f))
                if (engine.shapes.isNotEmpty()) {
                    Row(
                        Modifier.clip(RoundedCornerShape(10.dp)).background(Hot.copy(alpha = 0.18f))
                            .border(1.dp, Hot.copy(alpha = 0.45f), RoundedCornerShape(10.dp))
                            .clickable {
                                engine.deleteShapes(emptyList(), "Marcações apagadas")
                                onSelect(null)
                                onTool(Tool.MOVE)
                            }.padding(horizontal = 9.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(Icons.Rounded.DeleteSweep, null, tint = Hot, modifier = Modifier.size(15.dp))
                        Text("Apagar todas", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = Hot, style = tnumStyle())
                    }
                }
                Row(
                    Modifier.clip(RoundedCornerShape(10.dp)).background(CardElevated)
                        .border(1.dp, Hairline, RoundedCornerShape(10.dp))
                        .clickable { onTool(Tool.MOVE) }.padding(horizontal = 9.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(Icons.Rounded.Check, null, tint = Color.White, modifier = Modifier.size(15.dp))
                    Text("Concluir", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
                }
            }
            if (engine.shapes.isNotEmpty()) {
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (shape in engine.shapes) {
                        val st = statsMap[shape.id]
                        val reading = if (out != null && st != null) {
                            " " + out.measureText(representative(shape to st), s.unit, false)
                        } else ""
                        Row(
                            Modifier.clip(RoundedCornerShape(10.dp)).background(Color(0x66090B10))
                                .border(1.dp, Hot.copy(alpha = 0.45f), RoundedCornerShape(10.dp))
                                .clickable {
                                    if (selectedId == shape.id) onSelect(null)
                                    val remaining = engine.shapes.filter { it.id != shape.id }
                                    engine.deleteShapes(remaining, "${shape.title} apagado")
                                    if (remaining.isEmpty()) onTool(Tool.MOVE)
                                }.padding(horizontal = 8.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(shape.title, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Color.White)
                            if (reading.isNotEmpty()) Text(reading, fontSize = 11.sp, color = Muted, style = tnumStyle())
                            Icon(Icons.Rounded.Close, "Apagar ${shape.title}", tint = Hot, modifier = Modifier.size(14.dp))
                        }
                    }
                }
            }
        }
        return
    }

    val drawingTools = listOf(Tool.POINT, Tool.RECT, Tool.ELLIPSE, Tool.POLYGON, Tool.LINE)
    val drawingActive = tool in drawingTools
    val layersActive = s.fusion != Fusion.OFF
    val timeActive = s.image.liveMode != LiveMode.NORMAL

    @Composable
    fun iconToggle(
        icon: ImageVector,
        label: String,
        description: String,
        active: Boolean,
        badge: String? = null,
        tint: Color = if (active) Accent else Muted,
        onClick: () -> Unit,
    ) {
        Column(
            Modifier.widthIn(min = 48.dp).clip(RoundedCornerShape(10.dp))
                .background(if (active) tint.copy(alpha = 0.18f) else Card)
                .border(1.dp, if (active) tint.copy(alpha = 0.6f) else Hairline, RoundedCornerShape(10.dp))
                .clickable(onClickLabel = description, onClick = onClick).padding(horizontal = 4.dp, vertical = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(Modifier.height(20.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                Icon(icon, description, tint = tint, modifier = Modifier.size(18.dp))
                if (badge != null) Text(badge, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = tint, style = tnumStyle())
            }
            Text(label, fontSize = 11.sp, color = if (active) tint else Color.White, maxLines = 1)
        }
    }

    val items: @Composable () -> Unit = {
        Box {
            iconToggle(
                if (drawingActive) tool.icon else Icons.Rounded.AddCircleOutline,
                if (drawingActive) "Sair" else "Medir",
                if (drawingActive) "Sair de ${tool.label}" else "Medir",
                drawingActive,
                tint = if (drawingActive) Accent else Color.White,
            ) {
                if (drawingActive) onTool(Tool.MOVE) else measureMenu = true
            }
            DropdownMenu(measureMenu, { measureMenu = false }) {
                for (t in drawingTools) {
                    DropdownMenuItem(
                        text = { Text(t.label) },
                        onClick = {
                            onSelect(null)
                            onTool(t)
                            engine.message = when (t) {
                                Tool.POINT -> "Toque na imagem para medir. Toque num ponto para removê-lo."
                                Tool.RECT -> "Arraste na imagem para medir uma área."
                                Tool.LINE -> "Arraste na imagem para traçar um perfil térmico."
                                else -> "Desenhe na imagem para medir."
                            }
                            measureMenu = false
                        },
                        leadingIcon = { Icon(t.icon, null, tint = Accent, modifier = Modifier.size(18.dp)) },
                    )
                }
            }
        }

        val hasArea = engine.shapes.any { it.isArea }
        val areaFocused = s.image.isolateAreas
        iconToggle(
            Icons.Rounded.CropFree,
            "Só área",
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
            iconToggle(Icons.Rounded.Palette, "Cores", "Paleta de cores", s.image.invert, tint = if (s.image.invert) Accent else Color.White) { palettes = true }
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
                HorizontalDivider()
                DropdownMenuItem(
                    text = { Text("Inverter cores") },
                    onClick = { engine.edit { it.copy(invert = !it.invert) } },
                    leadingIcon = { Icon(Icons.Rounded.SwapHoriz, null, modifier = Modifier.size(18.dp)) },
                    trailingIcon = { Checkbox(s.image.invert, null) },
                )
                HorizontalDivider()
                for (c in Contrast.entries) {
                    val label = when (c) {
                        Contrast.LINEAR -> "Contraste: Linear"
                        Contrast.EQUALIZE -> "Contraste: Equalizado"
                        Contrast.DETAIL -> "Contraste: Realce"
                    }
                    val selected = s.image.contrast == c
                    DropdownMenuItem(
                        text = { Text(label, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal) },
                        onClick = { engine.edit { it.copy(contrast = c) }; palettes = false },
                        trailingIcon = if (selected) { { Icon(Icons.Rounded.Check, null, tint = Accent, modifier = Modifier.size(16.dp)) } } else null,
                    )
                }
            }
        }

        Box {
            iconToggle(Icons.Rounded.Layers, "Camadas", "Camadas: fusão e miras", layersActive) { layersMenu = true }
            DropdownMenu(layersMenu, { layersMenu = false }) {
                for (m in Fusion.entries) {
                    val label = when (m) {
                        Fusion.OFF -> "Fusão desligada"
                        Fusion.DETAIL -> "Fusão: Detalhes"
                        Fusion.EDGES -> "Fusão: Contornos"
                        Fusion.BLEND -> "Fusão: Mistura"
                        Fusion.SPLIT -> "Fusão: Cortina"
                    }
                    val selected = s.fusion == m
                    DropdownMenuItem(
                        text = { Text(label, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal) },
                        onClick = {
                            if (m != Fusion.OFF) requestCamera()
                            engine.update(s.copy(fusion = m))
                            layersMenu = false
                        },
                        trailingIcon = if (selected) { { Icon(Icons.Rounded.Check, null, tint = Accent, modifier = Modifier.size(16.dp)) } } else null,
                    )
                }
                HorizontalDivider()
                @Composable fun crossItem(name: String, icon: ImageVector, iconTint: Color, on: Boolean, change: Settings) =
                    DropdownMenuItem(
                        text = { Text(name) },
                        onClick = { engine.update(change) },
                        leadingIcon = { Icon(icon, null, tint = iconTint, modifier = Modifier.size(18.dp)) },
                        trailingIcon = { Checkbox(on, null) },
                    )
                crossItem("Mira: Mais quente", Icons.Rounded.Whatshot, Hot, s.showHot, s.copy(showHot = !s.showHot))
                crossItem("Mira: Mais frio", Icons.Rounded.AcUnit, Cold, s.showCold, s.copy(showCold = !s.showCold))
                crossItem("Mira: Centro", Icons.Rounded.Add, Color.White, s.showCenter, s.copy(showCenter = !s.showCenter))
            }
        }

        if (layersActive) {
            iconToggle(
                Icons.Rounded.OpenWith,
                "Encaixe",
                if (engine.aligningByHand) "Concluir o ajuste do encaixe com os dedos" else "Ajustar o encaixe da fusão com os dedos",
                engine.aligningByHand,
            ) { engine.toggleManualAlign() }
        }

        Box {
            iconToggle(
                if (timeActive) Icons.Rounded.History else Icons.Rounded.Bookmarks,
                "Cenários",
                "Cenários e imagem no tempo",
                timeActive,
                tint = if (timeActive) Accent else Color.White,
            ) { modesMenu = true }
            DropdownMenu(modesMenu, { modesMenu = false }) {
                DropdownMenuItem(text = { Text("Imagem no tempo", fontSize = 12.sp, color = Muted) }, onClick = {}, enabled = false)
                for (m in LiveMode.entries) {
                    val label = when (m) {
                        LiveMode.NORMAL -> "Tempo: Normal"
                        LiveMode.HOLD_MAX -> "Reter máximas"
                        LiveMode.HOLD_MIN -> "Reter mínimas"
                        LiveMode.AIRFLOW -> "Fluxo de ar"
                        LiveMode.DIFFERENCE -> "Diferença"
                    }
                    val selected = s.image.liveMode == m
                    DropdownMenuItem(
                        text = { Text(label, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal) },
                        onClick = {
                            engine.setLiveMode(m)
                            modesMenu = false
                        },
                        trailingIcon = if (selected) { { Icon(Icons.Rounded.Check, null, tint = Accent, modifier = Modifier.size(16.dp)) } } else null,
                    )
                }
                if (s.image.liveMode == LiveMode.AIRFLOW) {
                    for (view in FlowView.entries) DropdownMenuItem(
                        text = { Text("Fluxo · " + view.label) },
                        onClick = { engine.edit { it.copy(flowView = view) }; modesMenu = false },
                        trailingIcon = { if (s.image.flowView == view) Icon(Icons.Rounded.Check, null) },
                    )
                }
                if (timeActive) {
                    DropdownMenuItem(
                        text = { Text("Recomeçar agora") },
                        onClick = { engine.restartHold(); modesMenu = false },
                        leadingIcon = { Icon(Icons.Rounded.Refresh, null, modifier = Modifier.size(18.dp)) },
                    )
                }
                HorizontalDivider()
                HorizontalDivider()
                DropdownMenuItem(text = { Text("Meus cenários", fontSize = 12.sp, color = Muted) }, onClick = {}, enabled = false)
                for (m in engine.modes) {
                    DropdownMenuItem(
                        text = { Text(m.name) },
                        onClick = { engine.useMode(m); modesMenu = false },
                        leadingIcon = { Icon(Icons.Rounded.Star, null, tint = Accent, modifier = Modifier.size(16.dp)) },
                    )
                }
                DropdownMenuItem(
                    text = { Text("Salvar ajustes atuais…") },
                    onClick = { namingMode = true; modesMenu = false },
                    leadingIcon = { Icon(Icons.Rounded.Add, null, modifier = Modifier.size(18.dp)) },
                )
                DropdownMenuItem(text = { Text("Cenários prontos", fontSize = 12.sp, color = Muted) }, onClick = {}, enabled = false)
                for (p in PRESETS) {
                    DropdownMenuItem(
                        text = { Text(p.name) },
                        onClick = { engine.applyScenario(p.name, p.apply); modesMenu = false },
                    )
                }
            }
        }

        if (engine.recordStatus != null || engine.source == Source.LIVE) {
            val recordingRecords = engine.recordStatus != null
            iconToggle(
                Icons.Rounded.TrackChanges,
                "Recordes",
                if (recordingRecords) "Parar captura de recordes" else "Captura automática de recordes",
                recordingRecords,
            ) { engine.toggleRecords() }
        }

        if (engine.source == Source.LIVE) {
            val calibration = engine.cameraCalibration ?: s.autoCalibration
            iconToggle(
                if (calibration == false) Icons.Rounded.SyncDisabled else Icons.Rounded.Autorenew,
                "Autocalibrar",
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
                "Apagar",
                "Apagar marcações",
                false,
                badge = "${engine.shapes.size}",
                tint = Hot,
            ) {
                onSelect(null)
                onTool(Tool.ERASE)
            }
        }
    }

    // em pé nada fica escondido (quebra em duas linhas); deitado falta altura, então rola de lado
    val frame = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 2.dp)
        .clip(RoundedCornerShape(16.dp)).background(Panel)
        .border(1.dp, Hairline, RoundedCornerShape(16.dp))
    val spacing = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally)
    val scroll = rememberScrollState()
    if (oneLine) Box(frame) {
        Row(Modifier.fillMaxWidth().horizontalScroll(scroll).padding(4.dp), horizontalArrangement = spacing) { items() }
        // sem a seta, o que ficou fora da linha pareceria não existir
        if (scroll.canScrollForward) Icon(Icons.Rounded.ChevronRight, "Mais atalhos: arraste", tint = Color.White,
            modifier = Modifier.align(Alignment.CenterEnd).background(Panel, CircleShape).size(22.dp))
    }
    else FlowRow(frame.padding(4.dp), horizontalArrangement = spacing, verticalArrangement = Arrangement.spacedBy(4.dp)) { items() }
}

/** Barra contextual exibida ao tocar numa marcação no modo Mover. */
@Composable
fun SelectedShapeBar(engine: Engine, selectedId: Int?, onDismiss: () -> Unit) {
    if (selectedId == null) return
    val shape = engine.shapes.firstOrNull { it.id == selectedId } ?: return
    val out = engine.scene?.out ?: return
    val st = out.shapes.firstOrNull { it.first.id == selectedId }?.second
    val unit = engine.settings.unit
    fun f(v: Float, difference: Boolean = out.difference) = if (difference == out.difference) out.measureText(v, unit, false) else formatValue(v, out.celsius, difference, unit, false)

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
                    else "máx ${f(st.max.value)} · mín ${f(st.min.value)} · Δ ${f(st.max.value - st.min.value, true)}"
                    Text(summary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, style = tnumStyle(), maxLines = 1)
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

/** Barra de ações ao rever uma foto ou vídeo salvo na biblioteca. */
@Composable
fun ReviewBar(engine: Engine) {
    val context = LocalContext.current
    val cap = engine.reviewCapture
    var annotating by remember { mutableStateOf(false) }
    var reporting by remember { mutableStateOf(false) }
    var showingPhoto by remember { mutableStateOf(false) }

    if (annotating && cap != null) {
        NoteDialog(cap.title, cap.info.optString("note"), { annotating = false }) { title, note ->
            engine.updateReviewNote(title, note)
        }
    }
    if (reporting) {
        NoteDialog(cap?.title.orEmpty(), cap?.info?.optString("note").orEmpty(), { reporting = false }) { title, note ->
            engine.reportScreen(title, note)
        }
    }
    if (showingPhoto && cap != null) {
        val photo = remember(cap.id) { BitmapFactory.decodeFile(cap.photoFile.path)?.asImageBitmap() }
        AlertDialog(
            onDismissRequest = { showingPhoto = false },
            title = { Text("Foto comum") },
            text = { if (photo != null) Image(photo, null, Modifier.fillMaxWidth(), contentScale = ContentScale.Fit) },
            confirmButton = { TextButton({ showingPhoto = false }) { Text("Fechar") } },
        )
    }

    @Composable
    fun action(icon: ImageVector, label: String, tint: Color = Color.White, onClick: () -> Unit) {
        Column(
            Modifier.clip(RoundedCornerShape(10.dp)).clickable(onClick = onClick).padding(horizontal = 8.dp, vertical = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Icon(icon, label, tint = tint, modifier = Modifier.size(20.dp))
            Text(label, fontSize = 11.sp, color = tint, maxLines = 1)
        }
    }

    Row(
        Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 3.dp)
            .clip(RoundedCornerShape(16.dp)).background(Panel)
            .border(1.dp, Hairline, RoundedCornerShape(16.dp))
            .padding(horizontal = 4.dp, vertical = 3.dp),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        action(Icons.Rounded.SaveAlt, "Salvar", Accent) { engine.saveCurrentToGallery() }
        action(Icons.Rounded.Share, "Enviar") {
            engine.saveCurrentToGallery { uri ->
                val send = Intent(Intent.ACTION_SEND).setType("image/png").putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                context.startActivity(Intent.createChooser(send, "Compartilhar"))
            }
        }
        action(Icons.Rounded.PictureAsPdf, "PDF") { reporting = true }
        if (cap?.photoFile?.exists() == true) {
            action(Icons.Rounded.PhotoCamera, "Foto") { showingPhoto = true }
        }
        if (cap != null) {
            action(Icons.Rounded.Edit, "Anotar") { annotating = true }
        }
        action(Icons.Rounded.Close, "Fechar", Muted) { engine.closeReview() }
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
