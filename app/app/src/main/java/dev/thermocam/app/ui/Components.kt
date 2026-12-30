package dev.thermocam.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.thermocam.app.TempUnit

fun toUnit(c: Float, unit: TempUnit) = when (unit) {
    TempUnit.CELSIUS -> c; TempUnit.FAHRENHEIT -> c * 1.8f + 32f; TempUnit.KELVIN -> c + 273.15f; TempUnit.RANKINE -> (c + 273.15f) * 1.8f
}

fun fromUnit(v: Float, unit: TempUnit) = when (unit) {
    TempUnit.CELSIUS -> v; TempUnit.FAHRENHEIT -> (v - 32f) / 1.8f; TempUnit.KELVIN -> v - 273.15f; TempUnit.RANKINE -> v / 1.8f - 273.15f
}

@Composable
fun tnumStyle(): TextStyle = LocalTextStyle.current.copy(fontFeatureSettings = "tnum")

@Composable
fun Title(text: String) = Text(text.uppercase(), fontWeight = FontWeight.Bold, fontSize = 11.sp, letterSpacing = 0.7.sp, color = Accent,
    modifier = Modifier.padding(top = 12.dp, bottom = 4.dp))

/** Bloco que abre e fecha pelo título, para a lista longa caber no painel. */
@Composable
fun Section(title: String, startOpen: Boolean = false, content: @Composable ColumnScope.() -> Unit) {
    var open by rememberSaveable(title) { mutableStateOf(startOpen) }
    Row(
        Modifier.fillMaxWidth().clickable(onClickLabel = if (open) "Fechar" else "Abrir") { open = !open }.heightIn(min = 44.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = if (open) Accent else MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f))
        androidx.compose.material3.Icon(if (open) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown, null, tint = Muted)
    }
    if (open) Column(content = content)
}

/** Botão discreto no fim de uma aba: volta só o que a aba controla ao padrão. */
@Composable
fun ResetTab(what: String, onReset: () -> Unit) =
    androidx.compose.material3.TextButton(onReset, Modifier.padding(top = 4.dp)) {
        androidx.compose.material3.Icon(Icons.Rounded.Refresh, null, Modifier.size(16.dp))
        Spacer(Modifier.width(6.dp)); Text("Restaurar $what ao padrão", fontSize = 12.sp)
    }

@Composable
fun Hint(text: String, modifier: Modifier = Modifier) =
    Text(text, color = Muted, fontSize = 12.sp, lineHeight = 16.sp, modifier = modifier.padding(vertical = 3.dp))

@Composable
fun <T> Chips(options: List<T>, selected: T, label: (T) -> String, modifier: Modifier = Modifier, onSelect: (T) -> Unit) {
    Row(modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for (o in options) FilterChip(selected = o == selected, onClick = { onSelect(o) }, label = { Text(label(o)) })
    }
}

/** Linha com título; o ícone "i" abre a explicação. */
@Composable
fun Explained(title: String, help: String?, trailing: @Composable () -> Unit) {
    var open by remember { mutableStateOf(false) }
    Column {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Row(Modifier.weight(1f).clickable(enabled = help != null) { open = !open }.padding(vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Text(title, fontSize = 14.sp)
                if (help != null) Icon(Icons.Rounded.Info, "Explicação", tint = if (open) Accent else Muted,
                    modifier = Modifier.padding(start = 6.dp).size(16.dp))
            }
            trailing()
        }
        if (open && help != null) Box(
            Modifier.fillMaxWidth().padding(bottom = 4.dp).clip(RoundedCornerShape(12.dp)).background(Card)
                .border(1.dp, Hairline, RoundedCornerShape(12.dp)).padding(10.dp)
        ) {
            Hint(help)
        }
    }
}

@Composable
fun Toggle(title: String, checked: Boolean, help: String? = null, onChange: (Boolean) -> Unit) =
    Explained(title, help) { Switch(checked, onChange) }

@Composable
fun Knob(
    title: String, value: Float, range: ClosedFloatingPointRange<Float>, shown: String,
    help: String? = null, steps: Int = 0, onChange: (Float) -> Unit,
) {
    Column {
        Explained(title, help) { Text(shown, color = Muted, fontSize = 12.sp, style = tnumStyle()) }
        Slider(value.coerceIn(range.start, range.endInclusive), onChange, valueRange = range, steps = steps,
            modifier = Modifier.height(30.dp))
    }
}

@Composable
fun NumberDialog(title: String, initial: Float, onDismiss: () -> Unit, onValue: (Float) -> Unit) {
    var text by remember { mutableStateOf("%.1f".format(initial)) }
    val parsed = text.replace(',', '.').toFloatOrNull()?.takeIf { it.isFinite() }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(text, { text = it }, singleLine = true, isError = parsed == null,
                supportingText = if (parsed == null) ({ Text("Digite um número, como 60,5") }) else null,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
        },
        confirmButton = { TextButton({ parsed?.let(onValue); onDismiss() }, enabled = parsed != null) { Text("Aplicar") } },
        dismissButton = { TextButton(onDismiss) { Text("Cancelar") } },
    )
}

/** Temperatura ajustável: botões finos, controle deslizante e digitação ao tocar no número. */
@Composable
fun TempControl(title: String, celsius: Float, unit: TempUnit, bounds: ClosedFloatingPointRange<Float>, onChange: (Float) -> Unit) {
    var typing by remember { mutableStateOf(false) }
    val shown = "%.1f %s".format(toUnit(celsius, unit), unit.symbol)
    @Composable fun stepButton(label: String, delta: Float) {
        Box(
            Modifier.clip(RoundedCornerShape(8.dp)).background(Card).border(1.dp, Hairline, RoundedCornerShape(8.dp))
                .clickable { onChange(celsius + delta) }.padding(horizontal = 8.dp, vertical = 10.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(label, fontSize = 12.sp, fontWeight = FontWeight.Medium, color = Accent, style = tnumStyle())
        }
    }
    Column(Modifier.padding(vertical = 2.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, fontSize = 12.sp, modifier = Modifier.weight(1f))
            stepButton("−1", -1f)
            stepButton("−0,1", -0.1f)
            Box(
                Modifier.clip(RoundedCornerShape(8.dp)).background(CardElevated).border(1.dp, Hairline, RoundedCornerShape(8.dp))
                    .clickable { typing = true }.padding(horizontal = 9.dp, vertical = 5.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(shown, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface, style = tnumStyle())
            }
            stepButton("+0,1", 0.1f)
            stepButton("+1", 1f)
        }
        Slider(celsius.coerceIn(bounds.start, bounds.endInclusive), onChange, valueRange = bounds, modifier = Modifier.height(28.dp))
    }
    if (typing) NumberDialog("$title (${unit.symbol})", toUnit(celsius, unit), { typing = false }) { onChange(fromUnit(it, unit)) }
}
