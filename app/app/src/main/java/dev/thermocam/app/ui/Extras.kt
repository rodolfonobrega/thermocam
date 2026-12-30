package dev.thermocam.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.thermocam.app.*
import dev.thermocam.app.core.*

@Composable
fun TextDialog(title: String, initial: String, onDismiss: () -> Unit, lines: Int = 1, required: Boolean = false, onValue: (String) -> Unit) {
    var text by remember { mutableStateOf(initial) }
    val missing = required && text.isBlank()
    AlertDialog(onDismissRequest = onDismiss, title = { Text(title) },
        text = { OutlinedTextField(text, { text = it.take(if (lines > 1) 600 else 40) }, singleLine = lines == 1, minLines = lines,
            supportingText = if (missing) ({ Text("Digite um nome para o cenário.") }) else null) },
        confirmButton = { TextButton({ onValue(text.trim()); onDismiss() }, enabled = !missing) { Text("Salvar") } },
        dismissButton = { TextButton(onDismiss) { Text("Cancelar") } })
}

/** Condensação e mofo, a partir do ar do cômodo medido num higrômetro. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DewSection(engine: Engine) {
    val s = engine.settings
    var typing by remember { mutableStateOf(false) }
    var typingHumidity by remember { mutableStateOf(false) }
    Title("Condensação e mofo")
    Hint("Informe o ar do cômodo, lido num termômetro com medidor de umidade. O app não consegue medir isso sozinho.")
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton({ typing = true }) { Text("Ar do cômodo: " + (s.roomTempC?.let { formatValue(it, true, false, s.unit) } ?: "informar")) }
        OutlinedButton({ typingHumidity = true }) { Text("Umidade do cômodo: " + (s.roomHumidity?.let { "$it%" } ?: "informar")) }
    }
    if (typing) NumberDialog("Temperatura do ar (${s.unit.symbol})", toUnit(s.roomTempC ?: 22f, s.unit), { typing = false }) { v ->
        engine.update(engine.settings.copy(roomTempC = fromUnit(v, s.unit).coerceIn(-30f, 60f)))
    }
    if (s.roomTempC != null || s.roomHumidity != null) TextButton({ engine.update(engine.settings.copy(roomTempC = null, roomHumidity = null)) }) { Text("Esquecer o ar do cômodo") }
    if (typingHumidity) NumberDialog("Umidade relativa (%)", (s.roomHumidity ?: 60).toFloat(), { typingHumidity = false }) { v ->
        engine.update(engine.settings.copy(roomHumidity = Math.round(v).coerceIn(1, 100)))
    }
    val air = s.roomTempC
    val humidity = s.roomHumidity
    if (air == null || humidity == null) return
    val dew = dewPoint(air.toDouble(), humidity.toDouble()).toFloat()
    val mold = moldPoint(air.toDouble(), humidity.toDouble()).toFloat()
    Text("Condensa abaixo de ${formatValue(dew, true, false, s.unit)}.  Risco de mofo abaixo de ${formatValue(mold, true, false, s.unit)}.", fontSize = 14.sp)
    fun paint(limit: Float, color: Int) = engine.edit { it.copy(isoMode = IsoMode.BELOW, isoStyle = IsoStyle.PAINT, isoLo = limit, isoColor = color) }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button({ paint(dew, 0xff2979ff.toInt()) }) { Text("Pintar condensação") }
        Button({ paint(mold, 0xff00e5ff.toInt()) }) { Text("Pintar mofo") }
    }
    Hint("Superfícies pintadas estão frias o bastante. O mofo precisa disso por muitas horas; confirme com um medidor de umidade na parede.")
}

@Composable
fun UserModes(engine: Engine) {
    var naming by remember { mutableStateOf(false) }
    var removing by remember { mutableStateOf<UserMode?>(null) }
    Hint("Guarda a imagem, a escala, o material e os alarmes de agora com um nome, para voltar depois com um toque.")
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for (m in engine.modes) InputChip(false, { engine.useMode(m) }, { Text(m.name) },
            trailingIcon = { IconButton({ removing = m }, Modifier.size(48.dp)) { Icon(Icons.Rounded.Close, "Apagar cenário", tint = Muted, modifier = Modifier.size(16.dp)) } })
        AssistChip({ naming = true }, { Text("Salvar atual") }, leadingIcon = { Icon(Icons.Rounded.Add, null, Modifier.size(16.dp)) })
    }
    if (naming) TextDialog("Nome do cenário", "", { naming = false }, required = true) { if (it.isNotEmpty()) engine.saveMode(it) }
    removing?.let { m ->
        AlertDialog(onDismissRequest = { removing = null }, title = { Text("Apagar o cenário ${m.name}?") },
            confirmButton = { TextButton({ engine.deleteMode(m); removing = null }) { Text("Apagar cenário") } },
            dismissButton = { TextButton({ removing = null }) { Text("Cancelar") } })
    }
}

@Composable
fun EmissivityFinder(engine: Engine) {
    val s = engine.settings
    val results = engine.scene?.out?.shapes.orEmpty()
    Hint("Cole fita isolante preta no material e espere ficar na mesma temperatura. Em Medir, marque primeiro a fita e depois o material ao lado. " +
        "Funciona melhor com a peça pelo menos 15 °C mais quente ou mais fria que o ambiente.")
    if (results.size < 2 || engine.scene?.out?.celsius != true || engine.scene?.out?.difference == true) {
        Hint("Faltam as duas marcações (fita e material), com a imagem em temperatura.")
        return
    }
    val (tape, material) = results
    fun read(p: Pair<Shape, Stats>) = (if (p.first.isArea) p.second.average else p.second.max.value).toDouble()
    val env = engine.activeEnvironment
    val found = estimateEmissivity(read(tape), read(material), env.reflectedC)
    Text("Fita ${tape.first.title}: ${formatValue(read(tape).toFloat(), true, false, s.unit)}   Material ${material.first.title}: ${formatValue(read(material).toFloat(), true, false, s.unit)}", fontSize = 12.sp)
    if (found == null) Hint("Não dá para calcular: a peça está perto demais da temperatura do ambiente, ou a fita e o material não estão na mesma temperatura.")
    else {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Emissividade estimada: %.2f".format(found), fontSize = 16.sp, modifier = Modifier.weight(1f))
            Button({ engine.env { it.copy(emissivity = Math.round(found * 100) / 100.0) }; engine.message = "Emissividade aplicada." }) { Text("Usar") }
        }
        if (kotlin.math.abs(read(tape) - env.reflectedC) < 15) Hint("Pouca diferença para o ambiente: trate o valor como aproximado.")
    }
}

/** Texto como "+2,1 °C/min", com estimativa para chegar ao limite quando houver. */
fun rateText(rate: Float, now: Float, limit: Float?, unit: TempUnit): String {
    val base = formatValue(rate, true, true, unit) + "/min"
    if (limit == null || kotlin.math.abs(rate) < 0.3f) return base
    val minutes = (limit - now) / rate
    return if (minutes in 0.0f..180f) "$base · chega a ${formatValue(limit, true, false, unit)} em ~${Math.ceil(minutes.toDouble()).toInt()} min" else base
}

@Composable
fun NoteDialog(initialTitle: String, initialNote: String, onDismiss: () -> Unit, onSave: (String, String) -> Unit) {
    var title by remember { mutableStateOf(initialTitle) }
    var note by remember { mutableStateOf(initialNote) }
    AlertDialog(onDismissRequest = onDismiss, title = { Text("Nome e anotação") },
        text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(title, { title = it.take(40) }, label = { Text("Nome") }, singleLine = true)
            OutlinedTextField(note, { note = it.take(600) }, label = { Text("Anotação") }, minLines = 3)
        } },
        confirmButton = { TextButton({ onSave(title.trim(), note.trim()); onDismiss() }) { Text("Salvar") } },
        dismissButton = { TextButton(onDismiss) { Text("Cancelar") } })
}

/** Limites de alarme de uma marcação; campo vazio = sem alarme. */
@Composable
fun LimitsDialog(shape: Shape, unit: TempUnit, onDismiss: () -> Unit, onSave: (Float?, Float?) -> Unit) {
    fun text(c: Float?) = c?.let { "%.1f".format(toUnit(it, unit)) } ?: ""
    var above by remember { mutableStateOf(text(shape.above)) }
    var below by remember { mutableStateOf(text(shape.below)) }
    fun value(t: String) = t.replace(',', '.').toFloatOrNull()?.takeIf { it.isFinite() }?.let { fromUnit(it, unit) }
    // vazio é "sem alarme"; texto que não é número segura o diálogo em vez de apagar o alarme
    fun bad(t: String) = t.isNotBlank() && value(t) == null
    var checked by remember { mutableStateOf(false) }
    val error: @Composable () -> Unit = { Text("Digite um número, como 60,5.") }
    val numbers = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Decimal)
    AlertDialog(onDismissRequest = onDismiss, title = { Text("Alarme de ${shape.title}") },
        text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(above, { above = it; checked = false }, label = { Text("Avisar acima de (${unit.symbol})") }, singleLine = true, keyboardOptions = numbers,
                isError = checked && bad(above), supportingText = if (checked && bad(above)) error else null)
            OutlinedTextField(below, { below = it; checked = false }, label = { Text("Avisar abaixo de (${unit.symbol})") }, singleLine = true, keyboardOptions = numbers,
                isError = checked && bad(below), supportingText = if (checked && bad(below)) error else null)
            Hint("Deixe em branco para não avisar.")
        } },
        confirmButton = { TextButton({
            if (bad(above) || bad(below)) checked = true else { onSave(value(above), value(below)); onDismiss() }
        }) { Text("Salvar") } },
        dismissButton = { TextButton(onDismiss) { Text("Cancelar") } })
}
