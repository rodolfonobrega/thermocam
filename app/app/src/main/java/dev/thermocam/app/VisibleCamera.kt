package dev.thermocam.app

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageFormat
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.params.OutputConfiguration
import android.hardware.camera2.params.SessionConfiguration
import android.media.Image
import android.media.ImageReader
import android.os.Handler
import android.os.HandlerThread
import dev.thermocam.app.core.Plane
import java.util.concurrent.Executor
import kotlin.math.abs

private const val W = 640
private const val H = 480

class VisibleImage(val bitmap: Bitmap, val mode: Fusion)

/** Uma lente traseira do celular. [focalOverWidth] = distância focal / largura do sensor (zoom relativo). */
class Lens(
    val key: String, val label: String, val cameraId: String, val physicalId: String?,
    val fov: Int, val focalOverWidth: Float, val orientation: Int, val isDefault: Boolean,
)

/** Câmera comum do celular, usada na sobreposição. As imagens não são gravadas nem enviadas a lugar nenhum. */
class VisibleCamera(private val context: Context, private val onError: (String) -> Unit) {
    @Volatile var mode = Fusion.OFF
    @Volatile var latest: VisibleImage? = null
        private set

    private var thread: HandlerThread? = null
    private var device: CameraDevice? = null
    private var reader: ImageReader? = null
    private var front = false
    private val luma = IntArray(W * H)
    private val pixels = IntArray(W * H)
    private val integral = LongArray((W + 1) * (H + 1))
    private val pool = arrayOfNulls<Bitmap>(3)
    private var turn = 0
    private var last = 0L
    @Volatile private var generation = 0

    val running get() = thread != null

    private val wanted = java.util.concurrent.atomic.AtomicReference<Pair<Int, (Bitmap) -> Unit>?>(null)
    private var orientation = 90

    /** Entrega a próxima imagem em cores, já em pé. screenDegrees é a rotação atual da tela. */
    fun requestPhoto(screenDegrees: Int, receive: (Bitmap) -> Unit) = wanted.set(screenDegrees to receive)

    /** Cópia da luminosidade atual, para o alinhamento automático. */
    fun luminance(): Plane? = if (latest == null) null else synchronized(luma) { Plane(W, H, FloatArray(W * H) { luma[it].toFloat() }) }

    companion object {
        /** Lentes traseiras do celular (só leitura das características, não abre câmera nenhuma). Vazio se não der. */
        fun lenses(context: Context): List<Lens> = runCatching {
            val manager = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
            class Found(val id: String, val physical: String?, val focal: Float, val width: Float, val orientation: Int)
            val found = mutableListOf<Found>()
            fun add(id: String, physical: String?, c: CameraCharacteristics) {
                val focal = c.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)?.firstOrNull() ?: return
                val width = c.get(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE)?.width ?: return
                if (focal <= 0f || width <= 0f) return
                if (found.none { abs(it.focal - focal) < 0.05f && abs(it.width - width) < 0.05f })
                    found += Found(id, physical, focal, width, c.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 90)
            }
            val back = manager.cameraIdList.filter { manager.getCameraCharacteristics(it).get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_BACK }
            for (id in back) add(id, null, manager.getCameraCharacteristics(id))
            for (id in back) for (p in manager.getCameraCharacteristics(id).physicalCameraIds)
                runCatching { add(id, p, manager.getCameraCharacteristics(p)) }
            val main = found.firstOrNull() ?: return emptyList()
            val mainRatio = main.focal / main.width
            found.sortedBy { it.focal / it.width }.map { f ->
                val ratio = f.focal / f.width
                val fov = Math.round(Math.toDegrees(2 * Math.atan(1.0 / (2 * ratio))).toFloat())
                val kind = when {
                    f === main -> "Principal"
                    ratio < mainRatio * 0.7f -> "Ultra-angular"
                    ratio > mainRatio * 1.4f -> "Tele"
                    else -> "Outra"
                }
                Lens("%.2f mm".format(f.focal), "$kind · $fov°", f.id, f.physical, fov, ratio, f.orientation, f === main)
            }
        }.getOrDefault(emptyList())
    }

    private var lensKey: String? = null

    @SuppressLint("MissingPermission")
    fun start(useFront: Boolean, lens: String? = null) {
        if (thread != null && front == useFront && lensKey == lens) return
        stop()
        front = useFront
        lensKey = lens
        val t = HandlerThread("visivel").apply { start() }
        thread = t
        val handler = Handler(t.looper)
        val mine = ++generation
        try {
            val manager = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
            val wanted = if (useFront) CameraCharacteristics.LENS_FACING_FRONT else CameraCharacteristics.LENS_FACING_BACK
            // só câmeras do próprio celular (a térmica pode aparecer como externa)
            val chosen = if (useFront || lens == null) null else lenses(context).firstOrNull { it.key == lens && !it.isDefault }
            val id = chosen?.cameraId ?: manager.cameraIdList.firstOrNull { manager.getCameraCharacteristics(it).get(CameraCharacteristics.LENS_FACING) == wanted }
                ?: return fail("O celular não tem essa câmera.")
            val physical = chosen?.physicalId
            orientation = chosen?.orientation ?: manager.getCameraCharacteristics(id).get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 90
            val r = ImageReader.newInstance(W, H, ImageFormat.YUV_420_888, 3)
            reader = r
            r.setOnImageAvailableListener({ source ->
                val image = runCatching { source.acquireLatestImage() }.getOrNull() ?: return@setOnImageAvailableListener
                image.use { if (mine == generation) consume(it) }
            }, handler)
            manager.openCamera(id, object : CameraDevice.StateCallback() {
                override fun onOpened(camera: CameraDevice) {
                    if (mine != generation) return camera.close()
                    device = camera
                    runCatching {
                        val request = camera.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
                            addTarget(r.surface)
                            set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_VIDEO)
                        }.build()
                        val executor = Executor { handler.post(it) }
                        camera.createCaptureSession(SessionConfiguration(SessionConfiguration.SESSION_REGULAR,
                            listOf(OutputConfiguration(r.surface).also { if (physical != null) it.setPhysicalCameraId(physical) }), executor, object : CameraCaptureSession.StateCallback() {
                                override fun onConfigured(session: CameraCaptureSession) {
                                    runCatching { session.setRepeatingRequest(request, null, handler) }
                                }
                                override fun onConfigureFailed(session: CameraCaptureSession) = fail("A câmera do celular recusou a configuração.")
                            }))
                    }.onFailure { fail("Não consegui usar a câmera do celular: ${it.message}") }
                }
                override fun onDisconnected(camera: CameraDevice) = camera.close()
                override fun onError(camera: CameraDevice, error: Int) { camera.close(); fail("Erro $error na câmera do celular.") }
            }, handler)
        } catch (e: Exception) {
            fail("Não consegui abrir a câmera do celular: ${e.message}")
        }
    }

    private fun fail(message: String) { onError(message) }

    fun stop() {
        generation++
        runCatching { device?.close() }
        thread?.quitSafely()
        runCatching { thread?.join(500) }
        runCatching { reader?.close() }
        device = null; reader = null; thread = null; latest = null
    }

    private fun consume(image: Image) {
        val now = System.nanoTime()
        if (now - last < 45_000_000L) return
        last = now
        val m = mode
        val y = image.planes[0]
        val row = ByteArray(y.rowStride)
        synchronized(luma) {
            for (j in 0 until H) {
                y.buffer.position(j * y.rowStride)
                y.buffer.get(row, 0, minOf(row.size, y.buffer.remaining()))
                for (i in 0 until W) luma[j * W + i] = row[i * y.pixelStride].toInt() and 0xff
            }
        }
        when (m) {
            Fusion.DETAIL -> detail()
            Fusion.EDGES -> edges()
            else -> color(image)
        }
        turn = (turn + 1) % pool.size
        val bitmap = pool[turn] ?: Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888).also { pool[turn] = it }
        bitmap.setPixels(pixels, 0, W, 0, 0, W, H)
        latest = VisibleImage(bitmap, m)
        wanted.getAndSet(null)?.let { (screen, receive) ->
            color(image) // reaproveita pixels: a sobreposição já foi copiada para o bitmap
            val raw = Bitmap.createBitmap(pixels, W, H, Bitmap.Config.ARGB_8888)
            val turn = if (front) (orientation + screen) % 360 else (orientation - screen + 360) % 360
            receive(Bitmap.createBitmap(raw, 0, 0, W, H, android.graphics.Matrix().apply { postRotate(turn.toFloat()) }, true))
        }
    }

    private fun buildIntegral() {
        val s = W + 1
        for (j in 0 until H) {
            var sum = 0L
            for (i in 0 until W) {
                sum += luma[j * W + i]
                integral[(j + 1) * s + i + 1] = integral[j * s + i + 1] + sum
            }
        }
    }

    /** Só o detalhe fino, em torno do cinza médio: no modo OVERLAY ele "desenha" sobre as cores térmicas. */
    private fun detail() {
        buildIntegral()
        val s = W + 1
        val r = 4
        for (j in 0 until H) {
            val a = maxOf(0, j - r); val b = minOf(H, j + r + 1)
            for (i in 0 until W) {
                val c = maxOf(0, i - r); val d = minOf(W, i + r + 1)
                val mean = (integral[b * s + d] - integral[a * s + d] - integral[b * s + c] + integral[a * s + c]) / ((b - a) * (d - c))
                val raw = luma[j * W + i] - mean.toInt()
                val g = if (abs(raw) <= 4) 128 else {
                    val delta = if (raw > 0) raw - 4 else raw + 4
                    (128 + delta * 5).coerceIn(0, 255)
                }
                pixels[j * W + i] = (0xff shl 24) or (g shl 16) or (g shl 8) or g
            }
        }
    }

    private fun edges() {
        buildIntegral()
        val s = W + 1
        fun smooth(x: Int, y: Int): Int {
            val a = maxOf(0, y - 1); val b = minOf(H, y + 2)
            val c = maxOf(0, x - 1); val d = minOf(W, x + 2)
            return ((integral[b * s + d] - integral[a * s + d] - integral[b * s + c] + integral[a * s + c]) / ((b - a) * (d - c))).toInt()
        }
        for (j in 0 until H) for (i in 0 until W) {
            val k = j * W + i
            if (i <= 1 || j <= 1 || i >= W - 2 || j >= H - 2) { pixels[k] = 0; continue }
            val gx = smooth(i + 1, j) - smooth(i - 1, j) +
                (smooth(i + 1, j - 1) - smooth(i - 1, j - 1) + smooth(i + 1, j + 1) - smooth(i - 1, j + 1)) / 2
            val gy = smooth(i, j + 1) - smooth(i, j - 1) +
                (smooth(i - 1, j + 1) - smooth(i - 1, j - 1) + smooth(i + 1, j + 1) - smooth(i + 1, j - 1)) / 2
            val a = ((abs(gx) + abs(gy) - 20) * 5).coerceIn(0, 255)
            pixels[k] = (a shl 24) or 0xffffff
        }
    }

    private fun color(image: Image) {
        val u = image.planes[1]
        val v = image.planes[2]
        val ub = u.buffer
        val vb = v.buffer
        for (j in 0 until H) for (i in 0 until W) {
            val at = (j / 2) * u.rowStride + (i / 2) * u.pixelStride
            val cb = (ub.get(minOf(at, ub.limit() - 1)).toInt() and 0xff) - 128
            val cr = (vb.get(minOf(at, vb.limit() - 1)).toInt() and 0xff) - 128
            val l = luma[j * W + i]
            val r = (l + ((cr * 359) shr 8)).coerceIn(0, 255)
            val g = (l - ((cb * 88 + cr * 183) shr 8)).coerceIn(0, 255)
            val b = (l + ((cb * 454) shr 8)).coerceIn(0, 255)
            pixels[j * W + i] = (0xff shl 24) or (r shl 16) or (g shl 8) or b
        }
    }
}
