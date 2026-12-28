package dev.thermocam.app

import android.graphics.Bitmap
import android.graphics.BlendMode
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import dev.thermocam.app.core.*

/** Um quadro pronto para desenhar. */
class Scene(
    val out: Output,
    val bitmap: Bitmap,
    val settings: Settings,
    val shapes: List<Shape>,
    val visible: VisibleImage?,
    val frame: ByteArray,
)

data class Viewport(val zoom: Float = 1f, val panX: Float = 0f, val panY: Float = 0f)

/** O mesmo desenho serve para a tela, para a foto salva e para o vídeo. */
class Renderer(private val density: Float) {
    private val image = Paint()
    private val overlay = Paint()
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; isFakeBoldText = true }
    private val pill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xB8090B10.toInt() }
    private val pillRect = RectF()
    private val loupeClip = Path()
    private val loupeMatrix = Matrix()
    private val loupeBorder = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }

    fun matrix(s: Settings, quarter: Int, w: Float, h: Float, view: Viewport): Matrix {
        val turned = quarter % 2 != 0
        val iw = (if (turned) SENSOR_H else SENSOR_W).toFloat()
        val ih = (if (turned) SENSOR_W else SENSOR_H).toFloat()
        val k = minOf(w / iw, h / ih) * view.zoom
        return Matrix().apply {
            postTranslate(-SENSOR_W / 2f, -SENSOR_H / 2f)
            postRotate(90f * quarter)
            if (s.mirror) postScale(-1f, 1f)
            postScale(k, k)
            postTranslate(w / 2 + view.panX, h / 2 + view.panY)
        }
    }

    fun draw(
        canvas: Canvas, w: Float, h: Float, scene: Scene, quarter: Int, view: Viewport = Viewport(),
        draft: Shape? = null, unitScale: Float = density, selectedId: Int? = null, erasing: Boolean = false,
        loupe: Pt? = null,
    ) {
        val s = scene.settings
        val out = scene.out
        val m = matrix(s, quarter, w, h, view)
        val area = RectF(0f, 0f, SENSOR_W.toFloat(), SENSOR_H.toFloat()).also { m.mapRect(it) }
        canvas.save()
        canvas.clipRect(area)
        image.isFilterBitmap = s.smooth
        canvas.drawBitmap(scene.bitmap, Matrix(m).apply { preScale(SENSOR_W.toFloat() / scene.bitmap.width, SENSOR_H.toFloat() / scene.bitmap.height) }, image)
        drawVisible(canvas, scene, m, area)
        canvas.restore()

        val u = unitScale
        text.textSize = 13f * u
        text.setShadowLayer(3f * u, 0f, 0f, Color.BLACK)
        line.setShadowLayer(2f * u, 0f, 0f, Color.BLACK)
        fun map(x: Float, y: Float) = floatArrayOf(x, y).also { m.mapPoints(it) }
        fun value(v: Float) = out.measureText(v, s.unit, false)
        fun label(x: Float, y: Float, content: String, color: Int) {
            val width = text.measureText(content)
            val padX = 4.5f * u
            val padY = 2.5f * u
            val minX = maxOf(2f, area.left + 2f)
            val maxX = maxOf(minX, minOf(w, area.right) - width - padX * 2f - 2f)
            var tx = x + 9f * u
            if (tx + width + padX * 2f > minOf(w, area.right)) tx = x - 9f * u - width - padX * 2f
            tx = tx.coerceIn(minX, maxX)
            val ty = (y - 6f * u).coerceIn(maxOf(0f, area.top) + text.textSize + padY, minOf(h, area.bottom) - padY - 2f)
            pillRect.set(tx - padX, ty - text.textSize - padY * 0.4f, tx + width + padX, ty + padY * 1.4f)
            canvas.drawRoundRect(pillRect, 4f * u, 4f * u, pill)
            text.color = color
            canvas.drawText(content, tx, ty, text)
        }
        fun cross(r: Reading, color: Int, content: String) {
            val p = map(r.x + 0.5f, r.y + 0.5f)
            line.color = color; line.strokeWidth = 1.8f * u
            val a = 8f * u
            canvas.drawCircle(p[0], p[1], a * 0.55f, line)
            canvas.drawLine(p[0] - a, p[1], p[0] - a * 0.3f, p[1], line); canvas.drawLine(p[0] + a * 0.3f, p[1], p[0] + a, p[1], line)
            canvas.drawLine(p[0], p[1] - a, p[0], p[1] - a * 0.3f, line); canvas.drawLine(p[0], p[1] + a * 0.3f, p[0], p[1] + a, line)
            label(p[0], p[1], content, color)
        }

        for (a in out.hotSpots) {
            val box = RectF(a.left.toFloat(), a.top.toFloat(), a.right + 1f, a.bottom + 1f).also { m.mapRect(it) }
            box.inset(-5f * u, -5f * u)
            line.color = 0xffffea00.toInt(); line.strokeWidth = 2f * u
            canvas.drawRoundRect(box, 6f * u, 6f * u, line)
            label(box.right - 9f * u, box.top, "Δ" + formatValue(a.delta, out.celsius, true, s.unit, false), 0xffffea00.toInt())
        }

        val stats = out.shapes.associate { it.first.id to it.second }
        for (shape in scene.shapes + listOfNotNull(draft)) {
            val st = if (shape === draft) null else stats[shape.id]
            line.color = when {
                shape === draft -> 0xffffea00.toInt()
                erasing -> 0xffff5a5f.toInt()
                shape.id == selectedId -> 0xffff8a4c.toInt()
                else -> Color.WHITE
            }
            line.strokeWidth = when {
                erasing -> 2.2f * u
                shape.id == selectedId -> 2.5f * u
                else -> 1.8f * u
            }
            val p = shape.points
            when (shape.kind) {
                ShapeKind.POINT -> {
                    val c = map(p[0].x, p[0].y)
                    canvas.drawCircle(c[0], c[1], 6f * u, line)
                    fill.color = Color.WHITE; canvas.drawCircle(c[0], c[1], 1.8f * u, fill)
                    if (st != null) label(c[0], c[1], "${shape.title} ${value(st.max.value)}", Color.WHITE)
                }
                ShapeKind.LINE -> if (p.size >= 2) {
                    val a = map(p[0].x, p[0].y); val b = map(p[1].x, p[1].y)
                    canvas.drawLine(a[0], a[1], b[0], b[1], line)
                    canvas.drawCircle(a[0], a[1], 4f * u, line); canvas.drawCircle(b[0], b[1], 4f * u, line)
                    if (st != null) label(b[0], b[1], "${shape.title} ↑${value(st.max.value)}", Color.WHITE)
                }
                else -> if (p.size >= 2) {
                    val path = Path()
                    if (shape.kind == ShapeKind.POLYGON) {
                        p.forEachIndexed { i, q -> val c = map(q.x, q.y); if (i == 0) path.moveTo(c[0], c[1]) else path.lineTo(c[0], c[1]) }
                        path.close()
                    } else {
                        val box = RectF(minOf(p[0].x, p[1].x), minOf(p[0].y, p[1].y), maxOf(p[0].x, p[1].x), maxOf(p[0].y, p[1].y))
                        m.mapRect(box)
                        if (shape.kind == ShapeKind.RECT) path.addRect(box, Path.Direction.CW) else path.addOval(box, Path.Direction.CW)
                    }
                    canvas.drawPath(path, line)
                    if (st != null) {
                        val bounds = RectF().also { path.computeBounds(it, true) }
                        label(bounds.left - 9f * u, bounds.top, "${shape.title} ↑${value(st.max.value)} ~${value(st.average)}", Color.WHITE)
                        for ((r, color) in listOf(st.max to 0xffff5252.toInt(), st.min to 0xff40c4ff.toInt())) {
                            val c = map(r.x + 0.5f, r.y + 0.5f)
                            fill.color = color; canvas.drawCircle(c[0], c[1], 3.5f * u, fill)
                        }
                    }
                }
            }
        }

        if (s.showHot) out.shownMax.let { cross(it, 0xffff5252.toInt(), value(it.value)) }
        if (s.showCold) out.shownMin.let { cross(it, 0xff40c4ff.toInt(), value(it.value)) }
        if (s.showCenter) {
            val c = out.values.v[(SENSOR_H / 2) * SENSOR_W + SENSOR_W / 2]
            cross(Reading(SENSOR_W / 2, SENSOR_H / 2, c), Color.WHITE, value(c))
        }

        if (loupe != null) {
            val p = map(loupe.x, loupe.y)
            val radius = 44f * u
            val cx = p[0].coerceIn(radius + 8f * u, maxOf(radius + 8f * u, w - radius - 8f * u))
            val cy = if (p[1] - 82f * u - radius >= 6f * u) p[1] - 82f * u else minOf(h - radius - 6f * u, p[1] + 82f * u)
            val turned = quarter % 2 != 0
            val iw = (if (turned) SENSOR_H else SENSOR_W).toFloat()
            val ih = (if (turned) SENSOR_W else SENSOR_H).toFloat()
            val k = minOf(w / iw, h / ih) * view.zoom * 3.5f

            loupeClip.reset()
            loupeClip.addCircle(cx, cy, radius, Path.Direction.CW)
            canvas.save()
            canvas.clipPath(loupeClip)
            canvas.drawColor(0xFF090B10.toInt())
            loupeMatrix.reset()
            loupeMatrix.postScale(SENSOR_W.toFloat() / scene.bitmap.width, SENSOR_H.toFloat() / scene.bitmap.height)
            loupeMatrix.postTranslate(-loupe.x, -loupe.y)
            loupeMatrix.postRotate(90f * quarter)
            if (s.mirror) loupeMatrix.postScale(-1f, 1f)
            loupeMatrix.postScale(k, k)
            loupeMatrix.postTranslate(cx, cy)
            image.isFilterBitmap = s.smooth
            canvas.drawBitmap(scene.bitmap, loupeMatrix, image)
            line.color = Color.WHITE; line.strokeWidth = 1.4f * u
            val cr = 9f * u
            canvas.drawLine(cx - cr, cy, cx - 2.5f * u, cy, line)
            canvas.drawLine(cx + 2.5f * u, cy, cx + cr, cy, line)
            canvas.drawLine(cx, cy - cr, cx, cy - 2.5f * u, line)
            canvas.drawLine(cx, cy + 2.5f * u, cx, cy + cr, line)
            canvas.restore()

            loupeBorder.color = 0xCC090B10.toInt(); loupeBorder.strokeWidth = 3.5f * u
            canvas.drawCircle(cx, cy, radius, loupeBorder)
            loupeBorder.color = 0xFFFF8A4C.toInt(); loupeBorder.strokeWidth = 2f * u
            canvas.drawCircle(cx, cy, radius, loupeBorder)

            val sx = loupe.x.toInt().coerceIn(0, SENSOR_W - 1)
            val sy = loupe.y.toInt().coerceIn(0, SENSOR_H - 1)
            val vText = value(out.values.v[sy * SENSOR_W + sx])
            val tw = text.measureText(vText)
            val padX = 5f * u
            val padY = 2.5f * u
            val ty = (cy + radius + text.textSize + 2f * u).coerceAtMost(h - padY - 2f)
            val tx = (cx - tw / 2f).coerceIn(padX + 2f, maxOf(padX + 2f, w - tw - padX - 2f))
            pillRect.set(tx - padX, ty - text.textSize - padY * 0.4f, tx + tw + padX, ty + padY * 1.4f)
            canvas.drawRoundRect(pillRect, 5f * u, 5f * u, pill)
            text.color = Color.WHITE
            canvas.drawText(vText, tx, ty, text)
        }
    }

    private fun drawVisible(canvas: Canvas, scene: Scene, m: Matrix, area: RectF) {
        val s = scene.settings
        val v = scene.visible ?: return
        if (s.fusion == Fusion.OFF || v.mode != s.fusion) return
        val b = v.bitmap
        val src = floatArrayOf(0f, 0f, b.width.toFloat(), 0f, 0f, b.height.toFloat())
        val dst = FloatArray(6)
        val point = FloatArray(2)
        for (k in 0..2) {
            s.alignment.toSensor(src[k * 2], src[k * 2 + 1], b.width, b.height, point)
            dst[k * 2] = point[0]; dst[k * 2 + 1] = point[1]
        }
        val place = Matrix().apply { setPolyToPoly(src, 0, dst, 0, 3); postConcat(m) }
        overlay.reset()
        overlay.isFilterBitmap = true
        overlay.alpha = (s.fusionStrength.coerceIn(0f, 1f) * 255).toInt()
        if (s.fusion == Fusion.DETAIL) overlay.blendMode = BlendMode.OVERLAY
        if (s.fusion == Fusion.SPLIT) {
            overlay.alpha = 255
            val x = area.left + area.width() * s.split
            canvas.save(); canvas.clipRect(x, area.top, area.right, area.bottom)
            canvas.drawColor(Color.BLACK)
            canvas.drawBitmap(b, place, overlay)
            canvas.restore()
            line.color = Color.WHITE; line.strokeWidth = 2f * density
            canvas.drawLine(x, area.top, x, area.bottom, line)
        } else canvas.drawBitmap(b, place, overlay)
    }

    /** Foto ou quadro de vídeo: imagem com barra de escala (embaixo ou na lateral) e rodapé. */
    fun compose(canvas: Canvas, w: Float, h: Float, scene: Scene, quarter: Int, footer: String) {
        val u = w / 420f
        val s = scene.settings
        val out = scene.out
        canvas.drawColor(0xff0b0d12.toInt())
        val side = s.scalePosition != ScalePosition.BOTTOM
        val barWidth = if (side) 68f * u else 0f
        val barHeight = (if (side) 24f else 54f) * u
        val imageHeight = h - barHeight
        val imageLeft = if (s.scalePosition == ScalePosition.LEFT) barWidth else 0f
        canvas.save()
        canvas.translate(imageLeft, 0f)
        canvas.clipRect(0f, 0f, w - barWidth, imageHeight)
        draw(canvas, w - barWidth, imageHeight, scene, quarter, unitScale = u)
        canvas.restore()
        val lo = out.limitLabel(false, formatValue(out.scaleLo, out.celsius, out.difference, s.unit))
        val hi = out.limitLabel(true, formatValue(out.scaleHi, out.celsius, out.difference, s.unit))
        text.textSize = 13f * u; text.color = Color.WHITE; text.clearShadowLayer()
        if (side) {
            val center = (if (s.scalePosition == ScalePosition.LEFT) 0f else w - barWidth) + barWidth / 2
            val top = 26f * u
            val bottom = imageHeight - 26f * u
            val step = (bottom - top) / 256f
            for (i in out.legend.indices) {
                fill.color = out.legend[i]
                canvas.drawRect(center - 8f * u, bottom - step * (i + 1), center + 8f * u, bottom - step * i + 1f, fill)
            }
            canvas.drawText(hi, center - text.measureText(hi) / 2, top - 8f * u, text)
            canvas.drawText(lo, center - text.measureText(lo) / 2, bottom + 18f * u, text)
        } else {
            val left = 14f * u
            val right = w - 14f * u
            val top = imageHeight + 8f * u
            for (i in out.legend.indices) {
                fill.color = out.legend[i]
                canvas.drawRect(left + (right - left) * i / 256f, top, left + (right - left) * (i + 1) / 256f + 1f, top + 10f * u, fill)
            }
            canvas.drawText(lo, left, top + 27f * u, text)
            canvas.drawText(hi, right - text.measureText(hi), top + 27f * u, text)
        }
        text.textSize = 10f * u; text.color = 0xffaab0bc.toInt()
        canvas.drawText(footer, (w - text.measureText(footer)) / 2, h - (if (side) 8f else 5f) * u, text)
    }
}
