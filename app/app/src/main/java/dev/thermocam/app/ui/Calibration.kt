package dev.thermocam.app.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.thermocam.app.*

private val REFERENCES = listOf("Água" to 0.96, "Fita isolante preta" to 0.95)

/** Calibração com a imagem sempre à vista: captura a leitura estável e depois recebe o valor do termômetro. */
@Composable
fun CalibrationPage(engine: Engine, onBack: () -> Unit) = Page("Calibrar com termômetro", onBack) {
    var reference by remember { mutableStateOf(REFERENCES[0]) }
    var captured by remember { mutableStateOf<Float?>(null) }
    var typed by remember { mutableStateOf("") }
    DisposableEffect(reference) { engine.calibrate(reference.second); onDispose { engine.calibrate(null) } }
    val unit = engine.settings.unit
    val env = engine.settings.env
    val second = engine.referencePoint != null
    val live = engine.source == Source.LIVE
    val reading = engine.centerReading?.takeIf { live }
    Column(Modifier.fillMaxSize().imePadding()) {
        ThermalSurface(engine, Tool.MOVE, Modifier.fillMaxWidth().weight(1f), target = true) {}
        Column(Modifier.fillMaxWidth().weight(1.1f).verticalScroll(rememberScrollState()).padding(horizontal = 14.dp)) {
            Chips(REFERENCES, reference, { it.first }) { reference = it; captured = null }
            Hint(if (!second) "Ponto 1: encha o quadrado verde com a referência, sem pegar a borda do copo. O melhor é água com gelo, bem mexida (0 °C)."
                else "Ponto 2 (opcional): agora algo pelo menos 10 °C diferente, como água a uns 50 °C. Mexa, meça logo e deixe o termômetro logo abaixo da superfície, que esfria por evaporação.")
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(reading?.let { formatValue(it.first, true, false, unit) } ?: "—", fontSize = 30.sp, fontWeight = FontWeight.Bold, style = tnumStyle())
                    Text(when { !live -> "Precisa da câmera ao vivo."; reading == null -> "Precisa da imagem em °C, no modo Normal."
                        reading.second -> "Estável ✓"; else -> "Aguarde estabilizar…" }, fontSize = 12.sp, color = if (reading?.second == true) Good else Muted)
                }
                Button({ captured = reading?.first; typed = "" }, enabled = reading?.second == true) { Text("Capturar leitura") }
            }
            captured?.let { shown ->
                Text("Leitura guardada: ${formatValue(shown, true, false, unit)}. Pode digitar com calma.", fontSize = 12.sp)
                val value = typed.replace(',', '.').toFloatOrNull()
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(typed, { typed = it }, Modifier.weight(1f), singleLine = true, label = { Text("Termômetro (${unit.symbol})") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                    Button({ engine.informReference(shown, fromUnit(value!!, unit)); captured = null }, enabled = value != null) {
                        Text(if (second) "Aplicar ponto 2" else "Aplicar ponto 1")
                    }
                }
            }
            Text("Ajuste atual: %+.2f °C (fator %.4f)".format(env.offsetC, env.gain), fontSize = 12.sp, style = tnumStyle(), modifier = Modifier.padding(top = 8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton({ engine.clearReference(); captured = null }) { Text("Zerar correção") }
                OutlinedButton(onBack) { Text("Concluir") }
            }
            Hint("Deixe a câmera ligada uns 5 minutos antes. Enquanto esta tela está aberta, o app usa a emissividade da referência escolhida; seus ajustes não mudam.")
        }
    }
}
