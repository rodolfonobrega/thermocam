package dev.thermocam.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

class Series(val name: String, val color: Color, val values: List<Float?>)

@Composable
fun LineChart(series: List<Series>, format: (Float) -> String, modifier: Modifier = Modifier) {
    val all = series.flatMap { it.values.filterNotNull() }
    if (all.isEmpty()) return
    var lo = all.min()
    var hi = all.max()
    val description = "Gráfico de ${series.joinToString { it.name }}. De ${format(lo)} a ${format(hi)}."
    if (hi - lo < 0.5f) { lo -= 0.25f; hi += 0.25f }
    Column(modifier.clip(RoundedCornerShape(12.dp)).background(Card).padding(8.dp).semantics { contentDescription = description }) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            for (s in series) Text("● ${s.name}", color = s.color, fontSize = 11.sp)
        }
        Text(format(hi), color = Muted, fontSize = 11.sp)
        Canvas(Modifier.fillMaxWidth().height(90.dp)) {
            for (k in 0..2) drawLine(Color(0x22FFFFFF), Offset(0f, size.height * k / 2f), Offset(size.width, size.height * k / 2f))
            for (s in series) {
                val path = Path()
                var open = false
                s.values.forEachIndexed { i, v ->
                    if (v == null) { open = false; return@forEachIndexed }
                    val x = size.width * i / maxOf(1, s.values.size - 1)
                    val y = size.height * (1f - (v - lo) / (hi - lo))
                    if (open) path.lineTo(x, y) else { path.moveTo(x, y); open = true }
                }
                drawPath(path, s.color, style = Stroke(2.dp.toPx()))
            }
        }
        Text(format(lo), color = Muted, fontSize = 11.sp)
    }
}
