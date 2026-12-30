package dev.thermocam.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.thermocam.app.*
import dev.thermocam.app.core.*
import kotlin.math.abs
import kotlin.math.floor

/** Limites dos controles de temperatura, fixados quando o painel abre para não "fugirem" do dedo. */
@Composable
private fun rememberBounds(engine: Engine, vararg include: Float): ClosedFloatingPointRange<Float> {
    val bounds = remember(engine.scene?.out?.celsius, engine.source) {
        val s = engine.scene?.out?.frameStats
        val lo = minOf(s?.min?.value ?: 0f, include.minOrNull() ?: 0f)
        val hi = maxOf(s?.max?.value ?: 50f, include.maxOrNull() ?: 50f)
        floor(lo - 10f)..floor(hi + 25f)
    }
    return bounds
}

@Composable
fun ImagePanel(engine: Engine) {
    val s = engine.settings
    val i = s.image
    Title("Paleta de cores")
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        PALETTES.forEachIndexed { n, p ->
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(68.dp).clickable { engine.edit { it.copy(palette = n) } }) {
                Box(Modifier.size(60.dp, 30.dp).clip(RoundedCornerShape(8.dp))
                    .background(Brush.horizontalGradient(p.stops.map { Color(0xFF000000 or it.toLong()) }))
                    .border(if (n == i.palette) 2.dp else 0.dp, if (n == i.palette) Color.White else Color.Transparent, RoundedCornerShape(8.dp)))
                Text(p.name, fontSize = 11.sp, maxLines = 1, color = if (n == i.palette) Color.White else Muted)
            }
        }
    }
    Hint(PALETTES[i.palette.coerceIn(PALETTES.indices)].hint)
    Toggle("Inverter cores", i.invert) { v -> engine.edit { it.copy(invert = v) } }
    Explained("Cores em degraus", "Em vez de um degradê, usa poucas faixas de cor bem separadas. Cada cor vira um intervalo de temperatura, o que facilita ver os contornos de igual temperatura.") {}
    Chips(listOf(0, 6, 10, 16), i.bands, { if (it == 0) "Contínuas" else "$it faixas" }) { v -> engine.edit { it.copy(bands = v) } }

    Title("Super resolução")
    Chips(SuperRes.entries, i.superRes, {
        when (it) { SuperRes.OFF -> "Desligada"; SuperRes.BICUBIC -> "Suave"; SuperRes.LANCZOS -> "Nítida"; SuperRes.MULTIFRAME -> "Vários quadros" }
    }) { v -> engine.edit { it.copy(superRes = v) } }
    if (i.superRes != SuperRes.OFF) Chips(listOf(2, 3, 4), i.factor, { "${it}x · ${256 * it}×${192 * it}" }) { v -> engine.edit { it.copy(factor = v) } }
    Hint(when (i.superRes) {
        SuperRes.OFF -> "Mostra os 256×192 pixels reais do sensor."
        SuperRes.BICUBIC -> "Interpolação suave: a imagem fica lisa, sem criar detalhe novo."
        SuperRes.LANCZOS -> "Interpolação com bordas mais definidas. Também não cria detalhe novo."
        SuperRes.MULTIFRAME -> "Junta até 10 quadros, aproveitando o tremor da mão para recuperar um pouco de detalhe real. " +
            "Segure na mão (num tripé parado não há ganho). Usando ${engine.scene?.out?.framesUsed ?: 1} quadros agora. Gasta mais bateria."
    } + " As medições usam sempre os pixels reais.")

    Title("Contraste")
    Chips(Contrast.entries, i.contrast, {
        when (it) { Contrast.LINEAR -> "Linear"; Contrast.EQUALIZE -> "Equalizado"; Contrast.DETAIL -> "Realce de detalhe" }
    }) { v -> engine.edit { it.copy(contrast = v) } }
    Hint(when (i.contrast) {
        Contrast.LINEAR -> "Cor proporcional à temperatura. Use para comparar e documentar."
        Contrast.EQUALIZE -> "Distribui as cores onde há mais variação. Revela diferenças pequenas."
        Contrast.DETAIL -> "Reforça contornos e texturas sem estourar a cena. Melhor para enxergar."
    })
    if (i.contrast == Contrast.DETAIL) Knob("Força do realce", i.detail, 0f..1f, "${(i.detail * 100).toInt()}%",
        "30 a 60% costuma ficar natural. Acima disso o ruído aparece.") { v -> engine.edit { it.copy(detail = v) } }
    Knob("Nitidez", i.sharpen, 0f..1f, "${(i.sharpen * 100).toInt()}%",
        "Só age com a super resolução ligada. 20 a 40% é um bom começo.") { v -> engine.edit { it.copy(sharpen = v) } }
    Knob("Brilho", i.brightness, -0.4f..0.4f, "%+d".format((i.brightness * 100).toInt())) { v -> engine.edit { it.copy(brightness = v) } }
    Knob("Gama", i.gamma, 0.4f..2.5f, "%.2f".format(i.gamma), "Acima de 1 clareia as partes frias; abaixo de 1 destaca as quentes.") { v -> engine.edit { it.copy(gamma = v) } }

    Title("Limpeza de ruído")
    Knob("Redução no tempo", i.temporal.toFloat(), 0f..3f, listOf("desligada", "leve", "média", "forte")[i.temporal.coerceIn(0, 3)],
        "Faz a média dos quadros onde nada se mexe. Forte para cenas paradas; leve para movimento.", 2) { v -> engine.edit { it.copy(temporal = Math.round(v)) } }
    Toggle("Alisar áreas uniformes", i.spatial, "Tira o granulado sem borrar contornos.") { v -> engine.edit { it.copy(spatial = v) } }
    Toggle("Remover listras", i.destripe, "Corrige o ruído fixo em linhas e colunas típico deste tipo de sensor.") { v -> engine.edit { it.copy(destripe = v) } }
    Toggle("Suavizar na tela", s.smooth, "Desligue para ver os pixels como blocos.") { engine.update(s.copy(smooth = it)) }
    ResetTab("a imagem") { engine.resetTab("Aba Imagem restaurada.") { engine.update(s.copy(image = i.imageTabDefaults(), smooth = Settings().smooth)) } }
}

private val RANGES = listOf(
    Triple("Corpo", 28f, 40f), Triple("Casa", 15f, 30f), Triple("Parede fria", 8f, 24f), Triple("Geladeira e freezer", -20f, 10f),
    Triple("Ar-condicionado", 5f, 35f), Triple("Eletrônica", 20f, 80f), Triple("Elétrica", 20f, 100f),
    Triple("Cozinha", 20f, 130f), Triple("Motor e carro", 20f, 150f),
)

@Composable
fun ScalePanel(engine: Engine) {
    val s = engine.settings
    val i = s.image
    val out = engine.scene?.out
    Title("Posição na tela")
    Chips(ScalePosition.entries, s.scalePosition, { it.label }) { engine.update(s.copy(scalePosition = it)) }
    Title("Escala de cores")
    Chips(ScaleMode.entries, i.scaleMode, {
        when (it) { ScaleMode.AUTO -> "Automática"; ScaleMode.LOCKED -> "Travada"; ScaleMode.MANUAL -> "Manual"; ScaleMode.AREAS -> "Pelas áreas"; ScaleMode.AROUND -> "Em volta do centro" }
    }) { mode ->
        engine.edit {
            if (mode == ScaleMode.MANUAL && it.scaleMode != ScaleMode.MANUAL && out != null && out.celsius && !out.difference)
                it.copy(scaleMode = mode, manualLo = out.scaleLo, manualHi = out.scaleHi)
            else it.copy(scaleMode = mode)
        }
    }
    Hint(when (i.scaleMode) {
        ScaleMode.AUTO -> "Inclui a mínima e a máxima da cena quando Ignorar extremos está em 0%."
        ScaleMode.LOCKED -> "Congela os limites atuais: a mesma cor passa a significar sempre a mesma temperatura."
        ScaleMode.MANUAL -> "Você define o mínimo e o máximo. Ex.: corpo 28 a 38; casa 15 a 30; eletrônica 20 a 80."
        ScaleMode.AREAS -> "Calcula a escala só com o que está dentro das áreas desenhadas em Medir."
        ScaleMode.AROUND -> "A escala acompanha o que está no centro da imagem, com a folga que você escolher. Bom para comparar o entorno com um alvo."
    })
    if (i.scaleMode == ScaleMode.AROUND) Knob("Folga acima e abaixo", i.aroundSpan, 0.5f..30f, "± " + formatValue(i.aroundSpan, true, true, s.unit).removePrefix("+"),
        "Menor mostra diferenças sutis; maior abrange mais temperaturas.") { v -> engine.edit { it.copy(aroundSpan = v) } }
    Title("Escalas prontas")
    Hint("Só definem o mínimo e o máximo da escala de cores (escala Manual). Não mudam material, paleta nem alarmes. Para mudar tudo de uma vez, veja Cenários na aba Mais.")
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for ((name, lo, hi) in RANGES) AssistChip({
            engine.edit { it.copy(scaleMode = ScaleMode.MANUAL, manualLo = lo, manualHi = hi) }
        }, { Text("$name  ${formatValue(lo, true, false, s.unit, false)} a ${formatValue(hi, true, false, s.unit, false)}") })
    }
    if (i.scaleMode == ScaleMode.MANUAL) {
        if (out?.celsius == true && !out.difference) {
            val bounds = rememberBounds(engine, i.manualLo, i.manualHi)
            TempControl("Máximo", i.manualHi, s.unit, bounds) { v -> engine.edit { it.copy(manualHi = v, manualLo = minOf(it.manualLo, v - 0.1f)) } }
            TempControl("Mínimo", i.manualLo, s.unit, bounds) { v -> engine.edit { it.copy(manualLo = v, manualHi = maxOf(it.manualHi, v + 0.1f)) } }
        } else Hint("A escala manual precisa de temperaturas em °C (e não funciona no modo diferença).")
    }
    if (i.scaleMode == ScaleMode.AUTO || i.scaleMode == ScaleMode.AREAS) {
        Knob("Abertura mínima", i.minSpan, 0.5f..15f, formatValue(i.minSpan, true, true, engine.settings.unit).removePrefix("+"),
            "Impede que uma parede uniforme vire um mar de ruído colorido. O padrão é 5 °C; suba se a imagem ficar confusa e diminua para achar diferenças sutis.") { v -> engine.edit { it.copy(minSpan = v) } }
        Knob("Ignorar extremos", i.clipPercent, 0f..5f, "%.1f%%".format(i.clipPercent),
            "Em 0%, inclui todos os pixels. Acima de 0%, descarta essa porcentagem em cada ponta da escala, sem alterar as medições.") { v -> engine.edit { it.copy(clipPercent = v) } }
    }
    ResetTab("a escala") { engine.resetTab("Aba Escala restaurada.") { engine.edit { it.scaleTabDefaults() } } }
}

@Composable
fun IsothermPanel(engine: Engine) {
    IsothermControls(engine)
    if (engine.settings.image.isoMode != IsoMode.OFF) Toggle("Foto quando a faixa aparecer (uma vez)", engine.rangeShot,
        "Ao vivo, tira uma única foto quando uma mancha de pelo menos 3×3 pixels entrar na faixa e ficar por 1 segundo. Depois desliga sozinho.") { engine.armRange(it) }
    else Hint("Escolha um tipo de faixa para poder tirar uma foto quando ela aparecer.")
    DewSection(engine)
    ResetTab("a faixa") { engine.resetTab("Aba Faixa restaurada.") { engine.edit { it.rangeTabDefaults() } } }
}

@Composable
private fun IsothermControls(engine: Engine) {
    val s = engine.settings
    val i = s.image
    val out = engine.scene?.out
    Title("Mostrar só uma faixa (isoterma)")
    Chips(IsoMode.entries, i.isoMode, {
        when (it) { IsoMode.OFF -> "Desligado"; IsoMode.ABOVE -> "Acima de"; IsoMode.BELOW -> "Abaixo de"; IsoMode.BETWEEN -> "Entre"; IsoMode.OUTSIDE -> "Fora de" }
    }) { v -> engine.edit { it.copy(isoMode = v) } }
    if (i.isoMode == IsoMode.OFF) {
        Hint("Destaque apenas o que está acima, abaixo, dentro ou fora das temperaturas que você escolher.")
        return
    }
    val bounds = rememberBounds(engine, i.isoLo, i.isoHi)
    val two = i.isoMode == IsoMode.BETWEEN || i.isoMode == IsoMode.OUTSIDE
    TempControl(if (two) "Limite 1" else "Limite", i.isoLo, s.unit, bounds) { v -> engine.edit { it.copy(isoLo = v) } }
    if (two) TempControl("Limite 2", i.isoHi, s.unit, bounds) { v -> engine.edit { it.copy(isoHi = v) } }
    if (out != null) TextButton({
        val a = out.frameStats.min.value
        val d = out.frameStats.max.value - a
        engine.edit { it.copy(isoLo = if (it.isoMode == IsoMode.BELOW) a + d * 0.3f else a + d * 0.65f, isoHi = a + d * 0.9f) }
    }) { Text("Sugerir pela cena atual") }
    Title("Como destacar")
    Chips(IsoStyle.entries, i.isoStyle, {
        when (it) { IsoStyle.PAINT -> "Pintar de uma cor"; IsoStyle.ONLY -> "Cores só na faixa"; IsoStyle.HIDE -> "Apagar o resto" }
    }) { v -> engine.edit { it.copy(isoStyle = v) } }
    if (i.isoStyle == IsoStyle.PAINT) Row(horizontalArrangement = Arrangement.spacedBy(14.dp), modifier = Modifier.padding(top = 6.dp)) {
        for ((c, name) in listOf(0xff00e676 to "Verde", 0xff00e5ff to "Ciano", 0xffffea00 to "Amarelo", 0xffff1744 to "Vermelho", 0xffd500f9 to "Roxo", 0xffffffff to "Branco"))
            Box(Modifier.semantics { contentDescription = name; selected = i.isoColor == c.toInt() }.size(40.dp).clip(CircleShape).background(Color(c))
                .border(3.dp, if (i.isoColor == c.toInt()) Color.White else Ink, CircleShape)
                .clickable { engine.edit { it.copy(isoColor = c.toInt()) } })
    }
}

@Composable
fun MeasurePanel(engine: Engine, tool: Tool, onTool: (Tool) -> Unit) {
    val s = engine.settings
    val i = s.image
    val out = engine.scene?.out
    fun f(v: Float, difference: Boolean = out?.difference == true) = if (out != null && difference == out.difference) out.measureText(v, s.unit) else formatValue(v, out?.celsius == true, difference, s.unit)
    Title("Desenhar na imagem")
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for (t in Tool.entries) FilterChip(
            selected = t == tool,
            onClick = { onTool(t) },
            label = { Text(t.label) },
            leadingIcon = { Icon(t.icon, null, Modifier.size(16.dp)) },
        )
    }
    Hint(when (tool) {
        Tool.MOVE -> "Toque numa marcação para ver/editar, arraste para mover, ou segure para selecionar. Dois dedos dão zoom, toque duplo volta."
        Tool.POINT -> "Toque na imagem para medir; toque num ponto existente para removê-lo."
        Tool.ERASE -> "Toque em qualquer marcação na imagem para apagá-la."
        else -> "Toque ou arraste sobre a imagem para criar."
    })
    val results = out?.shapes.orEmpty().filter { (shape, _) -> engine.shapes.any { it.id == shape.id } }
    var renaming by remember { mutableStateOf<Shape?>(null) }
    var limiting by remember { mutableStateOf<Shape?>(null) }
    limiting?.let { r -> LimitsDialog(r, s.unit, { limiting = null }) { above, below -> engine.changeShapes(engine.shapes.map { if (it.id == r.id) it.copy(above = above, below = below) else it }) } }
    renaming?.let { r -> TextDialog("Nome da marcação ${r.label}", r.name, { renaming = null }) { n -> engine.changeShapes(engine.shapes.map { if (it.id == r.id) it.copy(name = n) else it }) } }
    for ((shape, st) in results) {
        Column(
            Modifier.fillMaxWidth().padding(vertical = 3.dp).clip(RoundedCornerShape(12.dp)).background(Card)
                .border(1.dp, Hairline, RoundedCornerShape(12.dp)).padding(horizontal = 12.dp, vertical = 6.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Row(
                    Modifier.width(74.dp).clickable { renaming = engine.shapes.firstOrNull { it.id == shape.id } }.padding(end = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(shape.title, color = Accent, fontSize = 12.sp, maxLines = 2, modifier = Modifier.weight(1f, fill = false))
                    Icon(Icons.Rounded.Edit, "Renomear", tint = Accent.copy(alpha = 0.7f), modifier = Modifier.size(12.dp))
                }
                Column(Modifier.weight(1f)) {
                    if (shape.kind == ShapeKind.POINT) Text(f(st.max.value), fontSize = 16.sp, style = tnumStyle())
                    else {
                        Text("máx ${f(st.max.value)}   mín ${f(st.min.value)}", fontSize = 12.sp, style = tnumStyle())
                        Text("média ${f(st.average)}   Δ ${f(st.max.value - st.min.value, true)}", fontSize = 12.sp, color = Muted, style = tnumStyle())
                    }
                }
                IconButton({ limiting = engine.shapes.firstOrNull { it.id == shape.id } }) {
                    Icon(Icons.Rounded.NotificationsActive, "Alarme da marcação", tint = if (shape.above != null || shape.below != null) Accent else Muted)
                }
                IconButton({ engine.deleteShapes(engine.shapes.filter { it.id != shape.id }, "${shape.title} apagado") }) { Icon(Icons.Rounded.Close, "Apagar", tint = Muted) }
            }
            engine.rate { it.shapes[shape.label] }?.let { r ->
                if (out?.celsius == true && !out.difference) Text("Variação: " + rateText(r, if (shape.isArea) st.average else st.max.value,
                    shape.above ?: if (s.alarmHigh) s.alarmHighC else null, s.unit), fontSize = 12.sp, color = Muted, style = tnumStyle(), modifier = Modifier.padding(bottom = 4.dp))
            }
            st.profile?.let { p -> LineChart(listOf(Series("perfil de ${shape.label}", Accent, p.toList())), { f(it) }, Modifier.fillMaxWidth().padding(bottom = 6.dp)) }
        }
    }
    if (results.size >= 2) {
        val a = results[0]; val b = results[1]
        val va = if (a.first.isArea) a.second.average else a.second.max.value
        val vb = if (b.first.isArea) b.second.average else b.second.max.value
        Text("Diferença ${a.first.title} − ${b.first.title}: ${f(va - vb, true)}", fontSize = 14.sp, modifier = Modifier.padding(vertical = 4.dp))
    }
    if (engine.shapes.isNotEmpty()) TextButton({ engine.deleteShapes(emptyList(), "Marcações apagadas") }) { Text("Apagar todas") }
    Toggle("Analisar só as áreas desenhadas", i.isolateAreas,
        "Escurece tudo que está fora das áreas. Combine com a escala \"Pelas áreas\" para usar todas as cores nelas.") { v ->
        engine.edit { it.copy(isolateAreas = v, scaleMode = if (v) ScaleMode.AREAS else if (it.scaleMode == ScaleMode.AREAS) ScaleMode.AUTO else it.scaleMode) }
    }
    Title("Caça a pontos quentes")
    Toggle("Marcar anomalias pequenas", i.hotSpots,
        "Procura manchas pequenas mais quentes que o entorno: componentes, fontes, carregadores, aparelhos escondidos. " +
        "Um rastreador pequeno e econômico quase não esquenta, então não achar nada NÃO garante que não exista.") { v -> engine.edit { it.copy(hotSpots = v) } }
    if (i.hotSpots) {
        Knob("Sensibilidade (Δ mínimo)", i.hotSpotDelta, 0.4f..8f, formatValue(i.hotSpotDelta, true, true, engine.settings.unit).removePrefix("+"),
            "Menor = mais sensível e mais alarmes falsos. 0,8 a 1,5 °C para procurar aparelhos; 5 °C ou mais em quadros elétricos.") { v -> engine.edit { it.copy(hotSpotDelta = v) } }
        for ((n, a) in out?.hotSpots.orEmpty().withIndex()) Text("${n + 1}. ${f(a.value)}  (+${f(a.delta, true).removePrefix("+")} sobre o entorno, ${a.size} px)", fontSize = 12.sp)
    }
}

@Composable
fun FusionPanel(engine: Engine, requestCamera: () -> Unit) {
    val s = engine.settings
    Title("Sobrepor a câmera do celular")
    Chips(Fusion.entries, s.fusion, {
        when (it) { Fusion.OFF -> "Desligada"; Fusion.DETAIL -> "Detalhes"; Fusion.EDGES -> "Contornos"; Fusion.BLEND -> "Mistura"; Fusion.SPLIT -> "Cortina" }
    }) { requestCamera(); engine.update(s.copy(fusion = it)) }
    Hint(when (s.fusion) {
        Fusion.OFF -> "Use a câmera comum para enxergar o que a térmica não mostra: teclas, textos, bordas. Precisa de luz no ambiente."
        Fusion.DETAIL -> "Aplica os detalhes finos (teclas, letras, frestas) por cima das cores térmicas."
        Fusion.EDGES -> "Desenha só os contornos em branco."
        Fusion.BLEND -> "Mistura a foto colorida com a imagem térmica."
        Fusion.SPLIT -> "Térmica de um lado, foto do outro. Arraste na imagem (ferramenta Mover)."
    })
    if (s.fusion == Fusion.OFF) return
    val lenses = engine.lenses
    if (lenses.size > 1 && !s.frontCamera) {
        Title("Lente do celular")
        Chips(lenses, engine.currentLens(), { it?.label ?: "" }) { it?.let(engine::chooseLens) }
        Hint("Experimente cada uma na mesma cena e distância. A que tem campo de visão mais parecido com o da térmica deixa menos zoom para corrigir.")
    }
    if (s.fusion != Fusion.SPLIT) Knob("Intensidade", s.fusionStrength, 0.1f..1f, "${(s.fusionStrength * 100).toInt()}%") { engine.update(s.copy(fusionStrength = it)) }
    Button({ engine.autoAlignFusion() }, enabled = !engine.aligning, modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
        Icon(Icons.Rounded.AutoFixHigh, null, Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(if (engine.aligning) "Procurando o encaixe…" else "Alinhar automaticamente")
    }
    Hint("O botão faz as duas imagens coincidirem sozinho, comparando os contornos. Aponte para um objeto que aparece nas duas câmeras (monitor ligado, caneca quente, mão), à distância em que vai usar, e toque. " +
        "Ele olha 1 segundo de imagem (fique parado) e só aplica se os quadros concordarem; mantém o giro e o espelhamento atuais. " +
        "As duas lentes ficam em lugares diferentes: se mudar muito a distância, realinhe.")
    OutlinedButton({ engine.toggleManualAlign() }, Modifier.fillMaxWidth()) {
        Icon(Icons.Rounded.OpenWith, null, Modifier.size(16.dp)); Spacer(Modifier.width(6.dp))
        Text(if (engine.aligningByHand) "Concluir ajuste com os dedos" else "Ajustar com os dedos")
    }
    Hint("Na imagem, um dedo move a foto da câmera comum e a pinça dá zoom nela em volta do ponto que você toca. Use Contornos ou Mistura e, se quiser, congele a imagem antes. Vale para a distância em que você alinhou.")
    val a = s.alignment
    fun set(v: dev.thermocam.app.core.Alignment) = engine.update(s.copy(alignment = v))
    Knob("Zoom", a.scale, 0.6f..3.1f, "%.2f×".format(a.scale)) { set(a.copy(scale = it)) }
    Knob("Horizontal do sensor", a.dx, -100f..100f, "%.0f".format(a.dx)) { set(a.copy(dx = it)) }
    Knob("Vertical do sensor", a.dy, -100f..100f, "%.0f".format(a.dy)) { set(a.copy(dy = it)) }
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton({ set(a.copy(quarter = (a.quarter + 1) % 4)) }) {
            Icon(Icons.Rounded.RotateRight, null, Modifier.size(16.dp)); Spacer(Modifier.width(6.dp)); Text("Girar foto")
        }
        OutlinedButton({ set(a.copy(mirror = !a.mirror)) }) {
            Icon(Icons.Rounded.Flip, null, Modifier.size(16.dp)); Spacer(Modifier.width(6.dp)); Text("Espelhar foto")
        }
        OutlinedButton({ set(dev.thermocam.app.core.Alignment()) }) {
            Icon(Icons.Rounded.Refresh, null, Modifier.size(16.dp)); Spacer(Modifier.width(6.dp)); Text("Zerar")
        }
    }
    Toggle("Usar a câmera frontal", s.frontCamera, "Ligue se a térmica estiver virada para o mesmo lado da câmera de selfie.") { engine.update(s.copy(frontCamera = it)) }
    ResetTab("o modo e a intensidade") { engine.resetTab("Fusão restaurada. O alinhamento foi mantido; use Zerar para refazê-lo.") { engine.update(s.fusionTabDefaults()) } }
    Section("Diagnóstico") {
        OutlinedButton({ engine.togglePairs() }, Modifier.fillMaxWidth()) {
            Text(if (engine.pairRecording) "Parar de gravar pares (${engine.pairs})" else "Gravar pares para análise")
        }
        Hint("Grava 1 par por segundo (até 30) das duas câmeras e do alinhamento atual, só no celular, para analisar o encaixe no computador. Aponte para objetos, sem pessoas.")
    }
}

internal class Preset(val name: String, val what: String, val apply: (Settings) -> Settings)

/**
 * Um cenário define TUDO o que é próprio da situação: imagem inteira (paleta, contraste, escala, pontos quentes...),
 * material (emissividade), distância e os dois alarmes (ligados só se o cenário pedir). Assim nada de um cenário
 * anterior sobra no seguinte. Ficam fora o que é do ambiente ou da pessoa: temperatura refletida, umidade,
 * correção com termômetro, unidade, fusão, miras, alinhamento e resolução.
 */
private fun scenario(
    what: ImageOptions, emissivity: Double, distance: Double, alarmHigh: Float? = null, alarmLow: Float? = null,
): (Settings) -> Settings = { s ->
    s.copy(
        image = what.copy(factor = s.image.factor),
        env = s.env.copy(emissivity = emissivity, distanceM = distance),
        alarmHigh = alarmHigh != null, alarmHighC = alarmHigh ?: s.alarmHighC,
        alarmLow = alarmLow != null, alarmLowC = alarmLow ?: s.alarmLowC,
    )
}

internal val PRESETS = listOf(
    Preset("Geral", "Imagem bonita para o dia a dia, material 0,95, sem alarmes.",
        scenario(ImageOptions(), 0.95, 0.9)),
    Preset("Elétrica", "Quadros, tomadas e cabos: pontos quentes marcados, material 0,95, alarme em 60 °C.",
        scenario(ImageOptions(palette = 0, contrast = Contrast.LINEAR, hotSpots = true, hotSpotDelta = 5f, minSpan = 8f), 0.95, 1.5, alarmHigh = 60f)),
    Preset("Casa e umidade", "Infiltração e isolamento: sensível a diferenças pequenas, material 0,93, a 2 m.",
        scenario(ImageOptions(palette = 6, contrast = Contrast.EQUALIZE, minSpan = 2f, temporal = 3), 0.93, 2.0)),
    Preset("Procurar aparelhos", "Rastreadores, câmeras e fontes escondidas: marca o que esquenta um pouco, material 0,95.",
        scenario(ImageOptions(palette = 7, contrast = Contrast.DETAIL, hotSpots = true, hotSpotDelta = 1f, minSpan = 3f, temporal = 3), 0.95, 1.0)),
    Preset("Eletrônica", "Placas: perto (25 cm), material 0,91, escala larga.",
        scenario(ImageOptions(palette = 3, contrast = Contrast.LINEAR, superRes = SuperRes.MULTIFRAME, minSpan = 5f), 0.91, 0.25)),
    Preset("Pessoas e animais", "Corpo à vista: escala de 28 a 40 °C, pele (0,98), a 1,5 m e paleta de formas.",
        scenario(ImageOptions(palette = 1, contrast = Contrast.DETAIL, detail = 0.6f, scaleMode = ScaleMode.MANUAL, manualLo = 28f, manualHi = 40f, temporal = 1), 0.98, 1.5)),
)

@Composable
fun MorePanel(engine: Engine, requestCamera: () -> Unit, openCalibration: () -> Unit) {
    var reporting by remember { mutableStateOf(false) }
    if (reporting) NoteDialog("", "", { reporting = false }) { title, note -> engine.reportScreen(title, note) }
    val s = engine.settings
    val i = s.image
    val out = engine.scene?.out
    Section("Cenários prontos", startOpen = true) {
        Hint("Ajusta imagem, escala, material, distância e alarmes de uma vez. Depois mostra o que mudou, e dá para desfazer.")
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (p in PRESETS) AssistChip({ engine.applyScenario(p.name, p.apply) }, { Text(p.name) })
        }
        engine.scenarioSummary?.let { text ->
            Hint(text)
            TextButton({ engine.undoScenario() }) { Text("Desfazer cenário") }
        }
    }
    Section("Meus cenários") {
        UserModes(engine)
    }
    Section("Imagem no tempo") {
        Chips(LiveMode.entries, i.liveMode, {
            when (it) { LiveMode.NORMAL -> "Normal"; LiveMode.HOLD_MAX -> "Reter máximas"; LiveMode.HOLD_MIN -> "Reter mínimas"; LiveMode.AIRFLOW -> "Fluxo de ar"; LiveMode.DIFFERENCE -> "Diferença" }
        }) { v -> engine.setLiveMode(v) }
        Hint(when (i.liveMode) {
            LiveMode.NORMAL -> "Mostra o que a câmera vê agora."
            LiveMode.HOLD_MAX -> "Cada pixel guarda o maior valor já visto. Bom para algo que pisca ou passa rápido. Mantenha a câmera parada."
            LiveMode.HOLD_MIN -> "Cada pixel guarda o menor valor já visto."
            LiveMode.AIRFLOW -> "Fixe a câmera e aponte para um pano úmido esticado. Aguarde 3 s com o ventilador desligado. As cores mostram resfriamento, sem medir velocidade do ar. Vermelho indica o limite da escala ou mais."
            LiveMode.DIFFERENCE -> "Mostra o que mudou desde a referência: ligue um aparelho e veja só o que esquentou. Mantenha a câmera parada."
        })
        if (i.liveMode == LiveMode.AIRFLOW) {
            Chips(FlowView.entries, i.flowView, { it.label }) { view -> engine.edit { it.copy(flowView = view) } }
            Hint(when (i.flowView) {
                FlowView.NOW -> "Queda em relação à temperatura inicial."
                FlowView.PEAK -> "Maior queda em cada ponto desde o início."
                FlowView.RATE -> "Queda por segundo, atualizada a cada segundo."
            })
            Title("Limite do vermelho")
            Chips(listOf(0.5f, 1f, 2f, 5f, 10f), i.flowSpan, {
                "%.1f".format(it) + if (i.flowView == FlowView.RATE) " °C/s" else " °C"
            }) { span -> engine.edit { it.copy(flowSpan = span) } }
        }
        if (i.liveMode != LiveMode.NORMAL) TextButton({ engine.restartHold() }) { Text("Recomeçar a partir de agora") }
    }
    Section("Orientação") {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton({ engine.update(s.copy(rotation = (s.rotation + 1) % 4)) }) {
                Icon(Icons.Rounded.RotateRight, null, Modifier.size(16.dp)); Spacer(Modifier.width(6.dp)); Text("Girar 90°")
            }
            OutlinedButton({ engine.update(s.copy(mirror = !s.mirror)) }) {
                Icon(Icons.Rounded.Flip, null, Modifier.size(16.dp)); Spacer(Modifier.width(6.dp)); Text(if (s.mirror) "Desespelhar" else "Espelhar")
            }
        }
    }
    Section("Temperatura ao longo do tempo") {
        val data = engine.trend.takeLast(600)
        if (data.size > 2) {
            val series = mutableListOf(
                Series("máx", Hot, data.map { it.max }), Series("mín", Cold, data.map { it.min }), Series("centro", Color.White, data.map { it.center }),
            )
            val colors = listOf(Good, Accent, Color(0xFFD7A6FF), Color(0xFFFFE066))
            data.last().shapes.keys.take(4).forEachIndexed { n, k -> series += Series(k, colors[n], data.map { it.shapes[k] }) }
            LineChart(series, { formatValue(it, out?.celsius == true, out?.difference == true, s.unit) }, Modifier.fillMaxWidth())
            engine.rate { it.center }?.let { r -> if (out?.celsius == true && !out.difference) Text("Centro: " + rateText(r, data.last().center, if (s.alarmHigh) s.alarmHighC else null, s.unit), fontSize = 12.sp, style = tnumStyle()) }
            Hint("Últimos ${(data.last().time - data.first().time) / 1000} s, uma amostra a cada meio segundo.")
        } else Hint("O gráfico aparece com a câmera ao vivo.")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton({ engine.exportTrend() }) {
                Icon(Icons.Rounded.Download, null, Modifier.size(16.dp)); Spacer(Modifier.width(6.dp)); Text("Exportar planilha")
            }
            OutlinedButton({ engine.clearTrend() }) {
                Icon(Icons.Rounded.DeleteOutline, null, Modifier.size(16.dp)); Spacer(Modifier.width(6.dp)); Text("Limpar")
            }
        }
    }
    Section("Ajustar com termômetro") {
        Hint("Um assistente com a imagem na tela e a área de medição marcada.")
        Button(openCalibration, Modifier.fillMaxWidth()) {
            Icon(Icons.Rounded.Tune, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text("Abrir assistente de calibração")
        }
    }
    Section("Descobrir a emissividade") {
        EmissivityFinder(engine)
    }
    Section("Captura automática de recordes") {
        Hint("Tira uma foto ao começar e outra cada vez que a temperatura passar do recorde. Pode olhar a imagem inteira ou só as marcações.")
        val searching = engine.recordStatus != null
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(engine.settings.recordHigh, { engine.update(engine.settings.copy(recordHigh = !engine.settings.recordHigh)) }, { Text("Nova máxima") }, enabled = !searching)
            FilterChip(engine.settings.recordLow, { engine.update(engine.settings.copy(recordLow = !engine.settings.recordLow)) }, { Text("Nova mínima") }, enabled = !searching)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(!engine.settings.recordInShapes, { engine.update(engine.settings.copy(recordInShapes = false)) }, { Text("Imagem inteira") }, enabled = !searching)
            FilterChip(engine.settings.recordInShapes, { engine.update(engine.settings.copy(recordInShapes = true)) }, { Text("Só nas marcações") }, enabled = !searching)
        }
        Knob("Variação mínima", engine.settings.recordStep, 0.3f..10f, formatValue(engine.settings.recordStep, true, true, engine.settings.unit).removePrefix("+"),
            "Quanto precisa superar o recorde para tirar outra. A leitura tem de se manter por 1 segundo; há no mínimo 5 segundos entre fotos e no máximo 50.") { v ->
            engine.update(engine.settings.copy(recordStep = Math.round(v * 10) / 10f))
        }
        Button({ engine.toggleRecords() }, Modifier.fillMaxWidth(), enabled = engine.recordStatus != null || engine.source == Source.LIVE) {
            Icon(if (engine.recordStatus != null) Icons.Rounded.Stop else Icons.Rounded.TrackChanges, null, Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(if (engine.recordStatus != null) "Parar captura de recordes" else "Começar captura de recordes")
        }
    }
    Section("Vídeo radiométrico") {
        Hint("Guarda a temperatura de cada pixel: dá para tocar de novo, marcar pontos depois e exportar planilha. Fica na biblioteca (não é um MP4).")
        Chips(listOf(5, 8, 25), engine.settings.rawFps, { "$it qps · ~${it * 3 / 2} MB/min" }) { engine.update(engine.settings.copy(rawFps = it)) }
        Button({ engine.toggleRawVideo() }, Modifier.fillMaxWidth(), enabled = engine.rawStatus != null || engine.source == Source.LIVE) {
            Icon(if (engine.rawStatus != null) Icons.Rounded.Stop else Icons.Rounded.FiberManualRecord, null, Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(if (engine.rawStatus != null) "Parar vídeo radiométrico" else "Gravar vídeo radiométrico")
        }
    }
    Section("Panorama") {
        Hint("Junta várias imagens numa só, maior. Mova devagar para o lado ou para cima, sem girar, numa cena com contornos. As emendas podem aparecer.")
        Button({ engine.startPanorama() }, Modifier.fillMaxWidth(), enabled = engine.panoramaStatus == null && engine.source == Source.LIVE) {
            Icon(Icons.Rounded.Panorama, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text("Começar panorama")
        }
    }
    Section("Ferramentas") {
        Button({ reporting = true }, Modifier.fillMaxWidth(), enabled = engine.scene != null) {
            Icon(Icons.Rounded.PictureAsPdf, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text("Relatório PDF do que está na tela")
        }
        Toggle("Guardar também a foto comum", engine.keepPhoto, "Cada foto térmica leva junto uma foto da câmera do celular, para lembrar o que era. A câmera do celular fica ligada enquanto isto estiver ativo.") { on ->
            if (on) requestCamera(); engine.keepVisiblePhoto(on)
        }
        Toggle("Som que acompanha a temperatura", engine.toning, "O apito fica mais agudo quando o centro da imagem está mais quente, dentro da escala atual. Bom para procurar olhando para o ambiente.") { engine.toggleTone() }
        Toggle("Foto automática a cada ${s.timelapseSeconds} s", engine.timelapse, "Para acompanhar um aquecimento. O intervalo fica em Ajustes.") { engine.toggleTimelapse() }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton({ engine.exportMatrix() }) { Text("Exportar todas as temperaturas") }
        }
    }
}
