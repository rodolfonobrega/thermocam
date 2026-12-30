package dev.thermocam.app.ui

import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.thermocam.app.*
import java.text.SimpleDateFormat
import java.util.Locale

@Composable
fun Page(title: String, onBack: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    BackHandler(onBack = onBack)
    Surface(Modifier.fillMaxSize(), color = Ink) {
        Column(Modifier.fillMaxSize().safeDrawingPadding()) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 2.dp)) {
                IconButton(onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Voltar") }
                Text(title, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            }
            HorizontalDivider(color = Hairline)
            content()
        }
    }
}

private val MATERIALS = listOf(
    "Pele humana" to 0.98, "Fita isolante preta" to 0.95, "Pintura fosca" to 0.95, "Plástico / borracha" to 0.94,
    "Água" to 0.96, "Tijolo" to 0.93, "Concreto" to 0.92, "Vidro" to 0.92, "Papel" to 0.93, "Placa de circuito" to 0.91,
    "Madeira" to 0.90, "Alumínio anodizado" to 0.77, "Metal oxidado" to 0.70,
    "Aço inox" to 0.30, "Alumínio polido" to 0.05,
)

@Composable
private fun Group(title: String, icon: ImageVector, content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.fillMaxWidth().padding(vertical = 6.dp).clip(RoundedCornerShape(16.dp)).background(Panel)
            .border(1.dp, Hairline, RoundedCornerShape(16.dp)).padding(14.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(bottom = 4.dp)) {
            Icon(icon, null, tint = Accent, modifier = Modifier.size(18.dp))
            Text(title, fontWeight = FontWeight.Bold, fontSize = 14.sp, color = Accent)
        }
        content()
    }
}

@Composable
fun SettingsPage(engine: Engine, openCalibration: () -> Unit, onBack: () -> Unit) = Page("Ajustes", onBack) {
    val s = engine.settings
    val env = engine.activeEnvironment
    val out = engine.scene?.out
    Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 14.dp, vertical = 6.dp)) {
        Group("Material da superfície (emissividade)", Icons.Rounded.Texture) {
            Hint("Muda só a temperatura calculada, não as cores nem a escala. Quanto a superfície emite calor, de 0 a 1: é o ajuste que mais muda a leitura. Na dúvida, use 0,95. " +
                "Metais brilhantes enganam muito: cole um pedaço de fita isolante preta e meça em cima dela com 0,95.")
            Chips(MATERIALS, MATERIALS.firstOrNull { kotlin.math.abs(it.second - env.emissivity) < 0.001 }, { "${it?.first} %.2f".format(it?.second) }) { m ->
                engine.env { it.copy(emissivity = m!!.second) }
            }
            Knob("Emissividade", env.emissivity.toFloat(), 0.05f..1f, "%.2f".format(env.emissivity)) { v -> engine.env { it.copy(emissivity = Math.round(v * 100) / 100.0) } }
        }
        Group("Ambiente", Icons.Rounded.Thermostat) {
            Knob("Distância até o alvo", env.distanceM.toFloat(), 0.2f..20f, "%.1f m".format(env.distanceM),
                "Corrige a atmosfera. Use a distância aproximada; abaixo de 3 m faz pouca diferença.") { v -> engine.env { it.copy(distanceM = Math.round(v * 10) / 10.0) } }
            Knob("Temperatura refletida", env.reflectedC.toFloat(), -20f..80f, formatValue(env.reflectedC.toFloat(), true, false, s.unit),
                "A temperatura do que está em volta e se reflete no alvo. Em ambiente interno, use a temperatura do cômodo. Importa muito com emissividade baixa.") { v -> engine.env { it.copy(reflectedC = Math.round(v).toDouble()) } }
            Toggle("Temperatura do ar automática", env.ambientC == null,
                "Usa a temperatura interna da câmera menos 1 °C.") { auto -> engine.env { it.copy(ambientC = if (auto) null else 25.0) } }
            env.ambientC?.let { a -> Knob("Temperatura do ar", a.toFloat(), -20f..60f, formatValue(a.toFloat(), true, false, s.unit)) { v -> engine.env { it.copy(ambientC = Math.round(v).toDouble()) } } }
            Knob("Umidade do ar", env.humidity.toFloat(), 0f..100f, "${env.humidity}%", "60% serve na maioria dos casos.") { v -> engine.env { it.copy(humidity = Math.round(v)) } }
        }
        Group("Ajuste fino com termômetro", Icons.Rounded.Tune) {
            Text("Ajuste atual: %+.2f °C (fator %.4f)".format(env.offsetC, env.gain), fontSize = 12.sp, style = tnumStyle())
            Spacer(Modifier.height(6.dp))
            OutlinedButton(openCalibration) { Text("Abrir assistente de calibração") }
        }
        Group("Alarmes", Icons.Rounded.NotificationsActive) {
            Toggle("Avisar acima de um limite", s.alarmHigh, "Bom para quadros elétricos (60 °C) ou comida e forno.") { engine.update(s.copy(alarmHigh = it)) }
            if (s.alarmHigh) TempControl("Máxima", s.alarmHighC, s.unit, 0f..180f) { engine.update(engine.settings.copy(alarmHighC = it)) }
            Toggle("Avisar abaixo de um limite", s.alarmLow, "Bom para geladeiras, freezers e risco de condensação.") { engine.update(s.copy(alarmLow = it)) }
            if (s.alarmLow) TempControl("Mínima", s.alarmLowC, s.unit, -40f..40f) { engine.update(engine.settings.copy(alarmLowC = it)) }
            Toggle("Avisar diferença entre as duas primeiras marcações", s.alarmDelta, "Compara a primeira e a segunda marcação, em qualquer sentido. Ex.: um disjuntor e o vizinho.") { engine.update(s.copy(alarmDelta = it)) }
            if (s.alarmDelta) Knob("Diferença que avisa", s.alarmDeltaC, 1f..60f, formatValue(s.alarmDeltaC, true, true, s.unit).removePrefix("+")) { engine.update(engine.settings.copy(alarmDeltaC = Math.round(it).toFloat())) }
            Hint("Cada marcação também pode ter o próprio alarme: toque no sino dela na aba Medir.")
            Explained("Quando um alarme disparar", "Vale uma vez a cada disparo, com pelo menos 30 s entre um e outro. O app precisa estar aberto e ao vivo.") {}
            Chips(AlarmAction.entries, s.alarmAction, { it.label }) { engine.update(s.copy(alarmAction = it)) }
            if (s.alarmAction == AlarmAction.VIDEO) Knob("Duração do vídeo do alarme", s.alarmVideoSeconds.toFloat(), 5f..120f, "${s.alarmVideoSeconds} s") { engine.update(engine.settings.copy(alarmVideoSeconds = Math.round(it))) }
            Toggle("Som", s.alarmSound) { engine.update(s.copy(alarmSound = it)) }
            Toggle("Vibração", s.alarmVibrate) { engine.update(s.copy(alarmVibrate = it)) }
        }
        Group("Exibição e arquivos", Icons.Rounded.DisplaySettings) {
            Chips(TempUnit.entries, s.unit, { it.symbol }) { engine.update(s.copy(unit = it)) }
            Explained("Posição da escala de cores", "Vale para a tela, as fotos e os vídeos. Na lateral sobra mais altura para a imagem.") {}
            Chips(ScalePosition.entries, s.scalePosition, { it.label }) { engine.update(s.copy(scalePosition = it)) }
            Toggle("Marcar o ponto mais quente", s.showHot) { engine.update(s.copy(showHot = it)) }
            Toggle("Marcar o ponto mais frio", s.showCold) { engine.update(s.copy(showCold = it)) }
            Toggle("Marcar o centro", s.showCenter) { engine.update(s.copy(showCenter = it)) }
            Toggle("Foto pelo botão de volume", s.volumeShutter, "Na tela principal, qualquer botão de volume tira a foto.") { engine.update(s.copy(volumeShutter = it)) }
            Toggle("Copiar fotos para a galeria", s.saveToGallery, "A biblioteca do app sempre guarda os dados brutos, para reanalisar depois.") { engine.update(s.copy(saveToGallery = it)) }
            Knob("Intervalo da foto automática", s.timelapseSeconds.toFloat(), 2f..120f, "${s.timelapseSeconds} s") { engine.update(s.copy(timelapseSeconds = Math.round(it))) }
        }
        Group("Calibração e privacidade", Icons.Rounded.VerifiedUser) {
            Text("Câmera conectada: ${engine.cameraSerial ?: "nenhuma"}", fontSize = 12.sp)
            Text("Calibração em uso: ${engine.calibrationSerial ?: "nenhuma (valores brutos)"}", fontSize = 12.sp)
            Hint("Cada câmera tem a sua calibração de fábrica. O app já traz a da sua (EA6311888); outra unidade mostraria só valores brutos.")
            Hint("Este app não tem permissão de internet: nada sai do celular. Não usa bibliotecas do fabricante e não grava nada na câmera.")
        }
        var resetting by remember { mutableStateOf(false) }
        OutlinedButton({ resetting = true }, Modifier.fillMaxWidth().padding(top = 8.dp)) { Text("Restaurar ajustes padrão") }
        if (resetting) AlertDialog(onDismissRequest = { resetting = false }, title = { Text("Restaurar os ajustes padrão?") },
            text = { Text("Volta imagem, exibição e alarmes ao padrão e apaga as marcações. Material, ambiente, correção com termômetro, capturas, calibração, rotação, alinhamento da fusão e a escolha da calibração automática da câmera são mantidos.") },
            confirmButton = { TextButton({
                engine.update(Settings(env = engine.settings.env, rotation = s.rotation, mirror = s.mirror, alignment = s.alignment, frontCamera = s.frontCamera, autoCalibration = s.autoCalibration))
                engine.changeShapes(emptyList()); resetting = false
            }) { Text("Restaurar") } },
            dismissButton = { TextButton({ resetting = false }) { Text("Cancelar") } })
        Spacer(Modifier.height(30.dp))
    }
}

@OptIn(ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
@Composable
fun LibraryPage(engine: Engine, compare: (Capture, Capture) -> Unit, panorama: (Capture) -> Unit, onBack: () -> Unit) = Page("Biblioteca", onBack) {
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    var items by remember { mutableStateOf(engine.library.list()) }
    var removing by remember { mutableStateOf<Capture?>(null) }
    var removingMany by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<Capture?>(null) }
    var showing by remember { mutableStateOf<Capture?>(null) }
    var picking by remember { mutableStateOf(false) }
    var first by remember { mutableStateOf<Capture?>(null) }
    var selecting by remember { mutableStateOf(false) }
    var selectedIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    BackHandler(enabled = selecting || picking) {
        selecting = false; selectedIds = emptySet(); picking = false; first = null
    }
    editing?.let { c ->
        NoteDialog(c.title, c.info.optString("note"), { editing = null }) { title, note ->
            engine.library.annotate(c, title, note); items = engine.library.list()
        }
    }
    if (items.isNotEmpty()) FlowRow(
        Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (selecting) {
            Text("${selectedIds.size} " + if (selectedIds.size == 1) "selecionada" else "selecionadas", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Accent, style = tnumStyle(),
                modifier = Modifier.align(Alignment.CenterVertically))
            OutlinedButton({
                val picked = items.filter { it.id in selectedIds }
                engine.exportCapturesToGallery(picked) {
                    items = engine.library.list()
                    selecting = false
                    selectedIds = emptySet()
                }
            }, enabled = selectedIds.isNotEmpty()) {
                Icon(Icons.Rounded.SaveAlt, null, tint = if (selectedIds.isNotEmpty()) Accent else Muted, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("Salvar na galeria", color = if (selectedIds.isNotEmpty()) Accent else Muted)
            }
            val selectedPhotos = items.filter { it.id in selectedIds && it.kind.isEmpty() }
            if (selectedIds.size == 2 && selectedPhotos.size == 2) {
                OutlinedButton({
                    val a = selectedPhotos[0]; val b = selectedPhotos[1]
                    selecting = false; selectedIds = emptySet()
                    if (a.time <= b.time) compare(a, b) else compare(b, a)
                }) {
                    Icon(Icons.Rounded.Compare, null, Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Antes e depois")
                }
            }
            OutlinedButton({ selectedIds = if (selectedIds.size == items.size) emptySet() else items.map { it.id }.toSet() }) {
                Text(if (selectedIds.size == items.size) "Nenhuma" else "Todas")
            }
            OutlinedButton({ removingMany = true }, enabled = selectedIds.isNotEmpty()) {
                Icon(Icons.Rounded.DeleteOutline, null, tint = if (selectedIds.isNotEmpty()) Hot else Muted, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("Apagar", color = if (selectedIds.isNotEmpty()) Hot else Muted)
            }
            IconButton({ selecting = false; selectedIds = emptySet() }) {
                Icon(Icons.Rounded.Close, "Cancelar seleção")
            }
        } else {
            if (items.size >= 2) {
                OutlinedButton({ picking = !picking; first = null }) {
                    Icon(if (picking) Icons.Rounded.Close else Icons.Rounded.Compare, null, Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(if (picking) "Cancelar" else "Antes e depois")
                }
            }
            if (picking) Text(if (first == null) "Toque na primeira" else "Toque na segunda", fontSize = 12.sp, color = Accent, modifier = Modifier.align(Alignment.CenterVertically))
            Spacer(Modifier.weight(1f))
            OutlinedButton({ selecting = true; picking = false; first = null }) {
                Icon(Icons.Rounded.Checklist, null, Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Selecionar")
            }
        }
    }
    if (items.isEmpty()) Column(
        Modifier.fillMaxWidth().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(Modifier.size(64.dp).clip(CircleShape).background(Panel).border(1.dp, Hairline, CircleShape), contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.PhotoLibrary, null, tint = Muted, modifier = Modifier.size(30.dp))
        }
        Hint("Nenhuma captura ainda. Toque no círculo branco na tela principal para tirar a primeira foto. Ela fica guardada aqui com os dados brutos.")
        Button(onBack) { Text("Voltar à câmera") }
    }
    LazyVerticalGrid(GridCells.Adaptive(160.dp), contentPadding = PaddingValues(10.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        items(items, key = { it.id }) { c ->
            val image = remember(c.id) { BitmapFactory.decodeFile(c.thumbnail.path)?.asImageBitmap() }
            val isFirst = first?.id == c.id
            val isSelected = selecting && c.id in selectedIds
            val date = SimpleDateFormat("dd/MM HH:mm", Locale.ROOT).format(java.util.Date(c.time))
            val description = "Captura de $date" + if (c.title.isNotEmpty()) ", ${c.title}" else ""
            Column(
                Modifier.clip(RoundedCornerShape(14.dp)).background(if (isFirst || isSelected) Card else Panel)
                    .border(if (isFirst || isSelected) 2.dp else 1.dp, if (isFirst || isSelected) Accent else Hairline, RoundedCornerShape(14.dp))
                    .combinedClickable(
                        onClick = {
                            if (selecting) {
                                selectedIds = if (c.id in selectedIds) selectedIds - c.id else selectedIds + c.id
                            } else if (!picking) {
                                if (c.kind == "pano") panorama(c) else { engine.open(c); onBack() }
                            } else if (c.kind.isEmpty()) {
                                val a = first
                                if (a == null) first = c else if (a.id != c.id) { picking = false; first = null; if (a.time <= c.time) compare(a, c) else compare(c, a) }
                            }
                        },
                        onLongClick = {
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                            picking = false; first = null
                            selecting = true
                            selectedIds = selectedIds + c.id
                        },
                    ),
            ) {
                Box(Modifier.fillMaxWidth().aspectRatio(0.8f)) {
                    if (image != null) Image(image, description, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                    else Icon(Icons.Rounded.BrokenImage, description, tint = Muted, modifier = Modifier.align(Alignment.Center).size(40.dp))
                    if (selecting) {
                        Box(
                            Modifier.align(Alignment.TopEnd).padding(6.dp).size(24.dp).clip(CircleShape)
                                .background(if (isSelected) Accent else Color(0x99090B10))
                                .border(1.5.dp, if (isSelected) Accent else Color.White, CircleShape),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (isSelected) Icon(Icons.Rounded.Check, null, tint = Color(0xFF2A1000), modifier = Modifier.size(16.dp))
                        }
                    }
                    if (c.kind == "video") Row(
                        Modifier.align(Alignment.TopStart).padding(6.dp).clip(RoundedCornerShape(8.dp))
                            .background(Color(0xB8090B10)).padding(horizontal = 6.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        Icon(Icons.Rounded.PlayArrow, null, tint = Accent, modifier = Modifier.size(12.dp))
                        Text("%d:%02d".format(c.info.optInt("seconds") / 60, c.info.optInt("seconds") % 60),
                            fontSize = 11.sp, color = Color.White, style = tnumStyle())
                    }
                    if (c.kind == "pano") Text(
                        "Panorama",
                        fontSize = 11.sp, color = Color.White,
                        modifier = Modifier.align(Alignment.TopStart).padding(6.dp).clip(RoundedCornerShape(8.dp))
                            .background(Color(0xB8090B10)).padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                    if (c.info.optBoolean("celsius")) Text(
                        formatValue(c.info.optDouble("max").toFloat(), true, false, engine.settings.unit),
                        fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Color.White, style = tnumStyle(),
                        modifier = Modifier.align(Alignment.BottomEnd).padding(6.dp).clip(RoundedCornerShape(8.dp))
                            .background(Color(0xB8090B10)).padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).padding(start = 10.dp, top = 6.dp, bottom = 6.dp)) {
                        if (c.title.isNotEmpty()) Text(c.title, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 2)
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(date,
                                fontSize = 11.sp, color = Muted, style = tnumStyle())
                            if (c.info.optString("uri").isNotEmpty()) {
                                Icon(Icons.Rounded.PhotoLibrary, "Na galeria", tint = Good, modifier = Modifier.size(11.dp))
                            }
                        }
                    }
                    var menu by remember { mutableStateOf(false) }
                    Box {
                        IconButton({ menu = true }) { Icon(Icons.Rounded.MoreVert, "Opções", tint = Muted) }
                        DropdownMenu(menu, { menu = false }) {
                            @Composable fun item(label: String, icon: ImageVector, tint: Color = Color.White, action: () -> Unit) =
                                DropdownMenuItem(
                                    text = { Text(label) },
                                    onClick = { menu = false; action() },
                                    leadingIcon = { Icon(icon, null, tint = tint, modifier = Modifier.size(18.dp)) },
                                )
                            item("Salvar na galeria", Icons.Rounded.SaveAlt, Accent) {
                                engine.exportCapturesToGallery(listOf(c)) { items = engine.library.list() }
                            }
                            item("Enviar imagem", Icons.Rounded.Share) {
                                engine.shareCapture(c) { uri ->
                                    items = engine.library.list()
                                    val send = Intent(Intent.ACTION_SEND).setType("image/png").putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                    context.startActivity(Intent.createChooser(send, "Compartilhar"))
                                }
                            }
                            item("Nome e anotação", Icons.Rounded.Edit) { editing = c }
                            if (c.kind.isEmpty()) item("Relatório PDF", Icons.Rounded.PictureAsPdf) { engine.reportCapture(c) }
                            if (c.photoFile.exists()) item("Ver foto comum", Icons.Rounded.PhotoCamera) { showing = c }
                            item("Apagar", Icons.Rounded.DeleteOutline, Hot) { removing = c }
                        }
                    }
                }
            }
        }
    }
    showing?.let { c ->
        val photo = remember(c.id) { BitmapFactory.decodeFile(c.photoFile.path)?.asImageBitmap() }
        AlertDialog(onDismissRequest = { showing = null }, title = { Text("Foto comum") },
            text = { if (photo != null) Image(photo, null, Modifier.fillMaxWidth(), contentScale = ContentScale.Fit) else Text("A foto não pôde ser lida.") },
            confirmButton = { TextButton({ showing = null }) { Text("Fechar") } })
    }
    removing?.let { c ->
        AlertDialog(onDismissRequest = { removing = null }, title = { Text("Apagar " + c.title.ifEmpty { "a captura de " + SimpleDateFormat("dd/MM HH:mm", Locale.ROOT).format(java.util.Date(c.time)) } + "?") },
            text = { Text("Os dados brutos são apagados. As cópias na galeria, se houver, continuam lá.") },
            confirmButton = { TextButton({ engine.library.delete(c); items = engine.library.list(); removing = null }) { Text("Apagar", color = Hot) } },
            dismissButton = { TextButton({ removing = null }) { Text("Cancelar") } })
    }
    if (removingMany) {
        AlertDialog(onDismissRequest = { removingMany = false }, title = { Text("Apagar ${selectedIds.size} capturas?") },
            text = { Text("Os dados brutos selecionados serão apagados. As cópias na galeria, se houver, continuam lá.") },
            confirmButton = {
                TextButton({
                    items.filter { it.id in selectedIds }.forEach { engine.library.delete(it) }
                    items = engine.library.list()
                    selecting = false; selectedIds = emptySet(); removingMany = false
                }) { Text("Apagar", color = Hot) }
            },
            dismissButton = { TextButton({ removingMany = false }) { Text("Cancelar") } })
    }
}
