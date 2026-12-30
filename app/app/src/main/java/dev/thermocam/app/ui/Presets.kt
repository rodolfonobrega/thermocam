package dev.thermocam.app.ui

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.thermocam.app.Engine
import dev.thermocam.app.Settings
import dev.thermocam.app.core.Contrast
import dev.thermocam.app.core.ImageOptions
import dev.thermocam.app.core.ScaleMode
import dev.thermocam.app.core.SuperRes

/** [what] diz o que o cenário faz; [tip], como tirar uma leitura em que dá para confiar. */
internal class Preset(val name: String, val icon: ImageVector, val what: String, val tip: String, val apply: (Settings) -> Settings)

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

/*
 * De onde vêm os números:
 * - elétrica: faixas de diferença entre peças iguais da ANSI/NETA MTS (1–3, 4–15, >15 °C); 70 °C é o limite de cabo de PVC (NBR 5410).
 * - motores: guia da Fluke (rolamento 5–10 °C acima da carcaça, carga de pelo menos 40%).
 * - eletrônica: FLIR (plástico e verniz perto de 0,9; metal nu perto de 0,15).
 * - placa solar: IEC TS 62446-3; faixas de 10 e 20 °C e vidro 0,90 de estudos de inspeção fotovoltaica.
 * - isolamento: lista da Fluke (10 °C entre dentro e fora).
 * - alimentos: ANVISA RDC 216 (frio até 5 °C, quente a partir de 60 °C).
 * - pessoas e animais: pele 0,98; a FDA não aceita câmera térmica sozinha como medida de febre.
 * Carro, piso e procurar aparelhos são prática comum, sem norma.
 */
internal val PRESETS = listOf(
    Preset("Geral", Icons.Rounded.AutoAwesome, "Imagem bonita para o dia a dia, sem alarmes.",
        "Na dúvida sobre o material, este serve.",
        scenario(ImageOptions(), 0.95, 0.9)),
    Preset("Elétrica", Icons.Rounded.Bolt, "Quadros, tomadas e cabos. Marca pontos 4 °C acima do entorno e avisa em 70 °C.",
        "Compare peças iguais com a mesma carga: 4 a 15 °C de diferença pede conserto; acima de 15 °C, já. Meça no isolante, não no metal nu.",
        scenario(ImageOptions(palette = 0, contrast = Contrast.LINEAR, hotSpots = true, hotSpotDelta = 4f, minSpan = 8f), 0.95, 1.5, alarmHigh = 70f)),
    Preset("Motores e rolamentos", Icons.Rounded.PrecisionManufacturing, "Motores, bombas e redutores. Marca pontos 5 °C acima do entorno.",
        "Meça com pelo menos 40% de carga. Rolamento 5 a 10 °C mais quente que a carcaça sugere falta de graxa ou desalinhamento.",
        scenario(ImageOptions(palette = 0, contrast = Contrast.LINEAR, hotSpots = true, hotSpotDelta = 5f, minSpan = 8f), 0.95, 1.0)),
    Preset("Eletrônica", Icons.Rounded.Memory, "Placas vistas de perto (25 cm), com mais resolução.",
        "Metal brilhante marca errado: cubra com fita isolante preta.",
        scenario(ImageOptions(palette = 3, contrast = Contrast.LINEAR, superRes = SuperRes.MULTIFRAME, minSpan = 5f), 0.90, 0.25)),
    Preset("Placa solar", Icons.Rounded.SolarPower, "Módulos em funcionamento, a 3 m. Marca pontos 10 °C acima do entorno.",
        "Faça com sol forte e sem vento, sem refletir o céu. 10 a 20 °C: acompanhe; acima de 20 °C: provável defeito.",
        scenario(ImageOptions(palette = 0, contrast = Contrast.LINEAR, hotSpots = true, hotSpotDelta = 10f, minSpan = 8f), 0.90, 3.0)),
    Preset("Carro", Icons.Rounded.DirectionsCar, "Freios, pneus, motor e radiador.",
        "Compare os dois lados logo depois de rodar: freio ou pneu diferente do par merece atenção.",
        scenario(ImageOptions(palette = 0, contrast = Contrast.LINEAR, minSpan = 10f), 0.95, 1.5)),
    Preset("Isolamento e frestas", Icons.Rounded.HomeWork, "Paredes, forros e janelas: sensível a diferenças pequenas.",
        "Precisa de uns 10 °C de diferença entre dentro e fora, estável há algumas horas.",
        scenario(ImageOptions(palette = 6, contrast = Contrast.EQUALIZE, minSpan = 3f, temporal = 3), 0.93, 2.0)),
    Preset("Umidade e infiltração", Icons.Rounded.WaterDrop, "Manchas úmidas em parede e teto: a mais sensível.",
        "Área molhada costuma aparecer mais fria. Confirme com um medidor de umidade.",
        scenario(ImageOptions(palette = 6, contrast = Contrast.EQUALIZE, minSpan = 2f, temporal = 3), 0.95, 1.5)),
    Preset("Piso e tubulação", Icons.Rounded.Plumbing, "Canos embutidos, piso aquecido e vazamento de água quente.",
        "Deixe o sistema aquecer por completo. Vazamento aparece como mancha irregular fora do trajeto do cano.",
        scenario(ImageOptions(palette = 0, contrast = Contrast.EQUALIZE, minSpan = 3f, temporal = 2), 0.93, 1.5)),
    Preset("Geladeira", Icons.Rounded.Kitchen, "Alimentos frios: avisa acima de 5 °C.",
        "Mede só a superfície. Para o centro do alimento use um termômetro de espeto.",
        scenario(ImageOptions(palette = 6, contrast = Contrast.LINEAR, minSpan = 5f), 0.95, 0.6, alarmHigh = 5f)),
    Preset("Comida quente", Icons.Rounded.Restaurant, "Buffet e panelas: avisa abaixo de 60 °C.",
        "Mede só a superfície; mexa antes. Panela de inox brilhante marca errado.",
        scenario(ImageOptions(palette = 0, contrast = Contrast.LINEAR, minSpan = 10f), 0.95, 0.6, alarmLow = 60f)),
    Preset("Pessoas", Icons.Rounded.Person, "Pele, com escala fixa de 28 a 40 °C.",
        "Não serve para medir febre nem diagnosticar. Fique em ambiente estável, longe de sol e vento.",
        scenario(ImageOptions(palette = 1, contrast = Contrast.DETAIL, detail = 0.6f, scaleMode = ScaleMode.MANUAL, manualLo = 28f, manualHi = 40f, temporal = 1), 0.98, 1.5)),
    Preset("Animais", Icons.Rounded.Pets, "Cães, gatos e criação, com escala fixa de 15 a 40 °C.",
        "O pelo esconde o calor da pele: compare os dois lados do corpo. Não substitui o veterinário.",
        scenario(ImageOptions(palette = 1, contrast = Contrast.DETAIL, detail = 0.6f, scaleMode = ScaleMode.MANUAL, manualLo = 15f, manualHi = 40f, temporal = 1), 0.98, 1.0)),
    Preset("Procurar aparelhos", Icons.Rounded.Search, "Fontes e aparelhos escondidos: marca o que esquenta um pouco.",
        "Aparelho econômico quase não esquenta: não achar nada não garante que não exista.",
        scenario(ImageOptions(palette = 7, contrast = Contrast.DETAIL, hotSpots = true, hotSpotDelta = 1f, minSpan = 3f, temporal = 3), 0.95, 1.0)),
)

/** Lista única de cenários, usada pelo atalho e pela aba Mais. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ScenarioSheet(engine: Engine, close: () -> Unit) {
    var naming by remember { mutableStateOf(false) }
    if (naming) TextDialog("Nome do cenário", "", { naming = false }, required = true) { if (it.isNotEmpty()) { engine.saveMode(it); close() } }
    ModalBottomSheet(close, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = Panel, scrimColor = Color(0x44000000)) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Cenários", fontSize = 16.sp, fontWeight = FontWeight.Bold)
            @Composable fun row(icon: ImageVector, name: String, what: String?, tip: String?, onClick: () -> Unit) {
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(12.dp))
                        .border(1.dp, Outline, RoundedCornerShape(12.dp)).clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(icon, null, tint = Accent, modifier = Modifier.size(28.dp))
                    Column {
                        Text(name, fontSize = 14.sp, fontWeight = FontWeight.Bold, color = Color.White)
                        if (what != null) Text(what, fontSize = 12.sp, lineHeight = 16.sp, color = Color.White)
                        if (tip != null) Text(tip, fontSize = 11.sp, lineHeight = 15.sp, color = Muted, modifier = Modifier.padding(top = 4.dp))
                    }
                }
            }
            for (m in engine.modes) row(Icons.Rounded.Star, m.name, null, null) { engine.useMode(m); close() }
            for (p in PRESETS) row(p.icon, p.name, p.what, p.tip) { engine.applyScenario(p.name, p.apply); close() }
            TextButton({ naming = true }) { Text("Salvar os ajustes atuais como cenário…") }
        }
    }
}
