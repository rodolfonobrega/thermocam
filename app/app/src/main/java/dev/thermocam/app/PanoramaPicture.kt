package dev.thermocam.app

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import dev.thermocam.app.core.*

class PanoramaColors(val bitmap: Bitmap, val lo: Float, val hi: Float)

fun colorize(p: Plane, palette: Int, invert: Boolean): PanoramaColors {
    val sorted = p.v.filter { !it.isNaN() }.toFloatArray().also { it.sort() }
    val lo = sorted[sorted.size / 200]
    val hi = maxOf(sorted[sorted.size - 1 - sorted.size / 200], lo + 1f)
    val colors = PALETTES[palette.coerceIn(PALETTES.indices)]
    val pixels = IntArray(p.v.size) { if (p.v[it].isNaN()) Color.BLACK else colors.color(((p.v[it] - lo) / (hi - lo)).coerceIn(0f, 1f), invert) }
    return PanoramaColors(Bitmap.createBitmap(pixels, p.w, p.h, Bitmap.Config.ARGB_8888), lo, hi)
}

/** Imagem para a galeria: o panorama ampliado, com a escala embaixo. */
fun panoramaPicture(p: Plane, s: Settings): Bitmap {
    val c = colorize(p, s.image.palette, s.image.invert)
    val w = p.w * 3
    val h = p.h * 3
    val out = Bitmap.createBitmap(w, h + 110, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(out)
    canvas.drawColor(Color.BLACK)
    canvas.drawBitmap(Bitmap.createScaledBitmap(c.bitmap, w, h, true), 0f, 0f, null)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    val colors = PALETTES[s.image.palette.coerceIn(PALETTES.indices)]
    for (x in 0 until w - 40) {
        paint.color = colors.color(x / (w - 41f), s.image.invert)
        canvas.drawRect(20f + x, h + 20f, 21f + x, h + 50f, paint)
    }
    paint.color = Color.WHITE; paint.textSize = 34f
    canvas.drawText(formatValue(c.lo, true, false, s.unit), 20f, h + 92f, paint)
    paint.textAlign = Paint.Align.RIGHT
    canvas.drawText(formatValue(c.hi, true, false, s.unit), w - 20f, h + 92f, paint)
    paint.textAlign = Paint.Align.CENTER; paint.textSize = 26f
    canvas.drawText("ThermoCam · panorama", w / 2f, h + 90f, paint)
    return out
}
