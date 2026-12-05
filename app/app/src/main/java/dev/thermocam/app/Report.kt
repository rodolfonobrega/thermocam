package dev.thermocam.app

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.pdf.PdfDocument
import android.text.StaticLayout
import android.text.TextPaint
import dev.thermocam.app.core.*
import java.io.OutputStream
import java.text.DateFormat
import java.util.Date

private const val W = 595
private const val H = 842
private const val LEFT = 40f

/** Relatório em PDF (A4) de uma imagem: foto, medidas, ajustes e anotação. */
fun writeReport(out: OutputStream, scene: Scene, picture: Bitmap, env: Environment, title: String, note: String, taken: Long) {
    val pdf = PdfDocument()
    var number = 1
    var page = pdf.startPage(PdfDocument.PageInfo.Builder(W, H, number).create())
    var canvas: Canvas = page.canvas
    var y = 56f
    val text = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK }
    fun room(needed: Float) {
        if (y + needed <= H - 40) return
        pdf.finishPage(page); number++
        page = pdf.startPage(PdfDocument.PageInfo.Builder(W, H, number).create()); canvas = page.canvas; y = 56f
    }
    fun line(s: String, size: Float = 10.5f, bold: Boolean = false, gray: Boolean = false) {
        text.textSize = size; text.isFakeBoldText = bold; text.color = if (gray) Color.DKGRAY else Color.BLACK
        val layout = StaticLayout.Builder.obtain(s, 0, s.length, text, (W - 2 * LEFT).toInt()).build()
        room(layout.height.toFloat() + 4)
        canvas.save(); canvas.translate(LEFT, y); layout.draw(canvas); canvas.restore()
        y += layout.height + 4
    }
    val unit = scene.settings.unit
    val data = scene.out
    fun v(x: Float, difference: Boolean = data.difference) = formatValue(x, data.celsius, difference, unit)

    line(title.ifBlank { "Relatório térmico" }, 18f, true)
    line(DateFormat.getDateTimeInstance(DateFormat.LONG, DateFormat.SHORT).format(Date(taken)), gray = true)
    y += 6
    val scale = minOf((W - 2 * LEFT) / picture.width, 430f / picture.height)
    val width = picture.width * scale
    canvas.drawBitmap(picture, null, RectF((W - width) / 2, y, (W + width) / 2, y + picture.height * scale), Paint(Paint.FILTER_BITMAP_FLAG))
    y += picture.height * scale + 14
    if (note.isNotBlank()) { line("Anotação", 12f, true); line(note); y += 6 }
    line("Medidas", 12f, true)
    line("Imagem inteira: máxima ${v(data.frameStats.max.value)}, mínima ${v(data.frameStats.min.value)}, centro ${v(data.values.v[(SENSOR_H / 2) * SENSOR_W + SENSOR_W / 2])}")
    for ((s, st) in data.shapes) {
        val values = if (s.kind == ShapeKind.POINT) v(st.max.value)
            else "máxima ${v(st.max.value)}, mínima ${v(st.min.value)}, média ${v(st.average)}"
        val limits = listOfNotNull(s.above?.let { "alarme acima de ${formatValue(it, true, false, unit)}" }, s.below?.let { "alarme abaixo de ${formatValue(it, true, false, unit)}" })
        line("${s.title}${if (s.name.isNotBlank()) " (${s.label})" else ""}: $values" + if (limits.isEmpty()) "" else " · " + limits.joinToString(", "))
    }
    if (data.shapes.size >= 2) line("Diferença ${data.shapes[0].first.title} − ${data.shapes[1].first.title}: ${v(representative(data.shapes[0]) - representative(data.shapes[1]), true)}")
    if (data.limited) line("Na figura, as miras marcam a máxima e a mínima dentro da escala, não as da imagem inteira.", 9f, gray = true)
    y += 8
    line("Ajustes usados", 12f, true)
    line("Emissividade %.2f · distância %.1f m · temperatura refletida %.0f °C · ar %s · umidade %d%% · correção × %.4f %+.2f °C".format(
        env.emissivity, env.distanceM, env.reflectedC, env.ambientC?.let { "%.0f °C".format(it) } ?: "automático", env.humidity, env.gain, env.offsetC))
    y += 8
    line("Medido com câmera térmica de 256×192 pixels. A precisão típica desta classe é de cerca de ±2 °C e depende da emissividade informada. " +
        "Não substitui instrumento calibrado nem laudo profissional.", 9f, gray = true)
    pdf.finishPage(page)
    pdf.writeTo(out)
    pdf.close()
}
