package dev.thermocam.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
fun Title(text: String) = Text(text, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, color = Accent,
    modifier = Modifier.padding(top = 10.dp, bottom = 2.dp))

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
        if (open && help != null) Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(Card).padding(10.dp)) {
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
        Explained(title, help) { Text(shown, color = Muted, fontSize = 13.sp) }
        Slider(value.coerceIn(range.start, range.endInclusive), onChange, valueRange = range, steps = steps,
            modifier = Modifier.height(30.dp))
    }
}

@Composable
fun NumberDialog(title: String, initial: Float, onDismiss: () -> Unit, onValue: (Float) -> Unit) {
    var text by remember { mutableStateOf("%.1f".format(initial)) }
    val parsed = text.replace(',', '.').toFloatOrNull()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(text, { text = it }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
        },
        confirmButton = { TextButton({ parsed?.let(onValue); onDismiss() }, enabled = parsed != null) { Text("OK") } },
        dismissButton = { TextButton(onDismiss) { Text("Cancelar") } },
    )
}

/** Temperatura ajustável: botões finos, controle deslizante e digitação ao tocar no número. */
@Composable
fun TempControl(title: String, celsius: Float, unit: TempUnit, bounds: ClosedFloatingPointRange<Float>, onChange: (Float) -> Unit) {
    var typing by remember { mutableStateOf(false) }
    val shown = "%.1f %s".format(toUnit(celsius, unit), unit.symbol)
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, fontSize = 14.sp, modifier = Modifier.weight(1f))
            TextButton({ onChange(celsius - 1f) }, contentPadding = PaddingValues(0.dp)) { Text("−1") }
            TextButton({ onChange(celsius - 0.1f) }, contentPadding = PaddingValues(0.dp)) { Text("−,1") }
            TextButton({ typing = true }) { Text(shown, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface) }
            TextButton({ onChange(celsius + 0.1f) }, contentPadding = PaddingValues(0.dp)) { Text("+,1") }
            TextButton({ onChange(celsius + 1f) }, contentPadding = PaddingValues(0.dp)) { Text("+1") }
        }
        Slider(celsius.coerceIn(bounds.start, bounds.endInclusive), onChange, valueRange = bounds, modifier = Modifier.height(28.dp))
    }
    if (typing) NumberDialog("$title (${unit.symbol})", toUnit(celsius, unit), { typing = false }) { onChange(fromUnit(it, unit)) }
}
