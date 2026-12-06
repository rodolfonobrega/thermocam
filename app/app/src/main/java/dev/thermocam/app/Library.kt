package dev.thermocam.app

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.provider.MediaStore
import dev.thermocam.app.core.*
import org.json.JSONObject
import java.io.File
import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Captura radiométrica guardada: o quadro bruto permite refazer a análise depois. */
class Capture(val id: String, private val dir: File) {
    val frameFile get() = File(dir, "$id.frame")
    val infoFile get() = File(dir, "$id.json")
    val thumbnail get() = File(dir, "$id.jpg")
    val photoFile get() = File(dir, "${id}_foto.jpg")
    val videoFile get() = File(dir, "$id.tcv")
    val panoramaFile get() = File(dir, "$id.pano")
    /** vazio = foto; "video" ou "pano" */
    val kind: String get() = info.optString("kind")
    val title: String get() = info.optString("title")
    val time: Long get() = runCatching { SimpleDateFormat("yyyyMMdd_HHmmss", Locale.ROOT).parse(id.substringAfter('_'))!!.time }.getOrDefault(frameFile.lastModified())
    val info: JSONObject by lazy { runCatching { JSONObject(infoFile.readText()) }.getOrElse { JSONObject() } }
}

fun timestampName(prefix: String) = prefix + "_" + SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.ROOT).format(Date())

class Library(private val context: Context) {
    private val captures = File(context.getExternalFilesDir(null), "captures").apply { mkdirs() }
    val freeSpace get() = captures.usableSpace
    fun capture(id: String) = Capture(id, captures)

    fun list(): List<Capture> = (captures.listFiles { f -> f.name.endsWith(".json") } ?: emptyArray())
        .map { Capture(it.name.removeSuffix(".json"), captures) }.filter { it.frameFile.exists() }.sortedByDescending { it.id.substringAfter('_') }

    fun save(id: String, frame: ByteArray, info: JSONObject, picture: Bitmap, toGallery: Boolean): Capture {
        val c = Capture(id, captures)
        c.frameFile.writeBytes(frame)
        val thumb = Bitmap.createScaledBitmap(picture, 360, 360 * picture.height / picture.width, true)
        c.thumbnail.outputStream().use { thumb.compress(Bitmap.CompressFormat.JPEG, 88, it) }
        if (toGallery) publish("$id.png", "image/png", "Pictures/ThermoCam", MediaStore.Images.Media.EXTERNAL_CONTENT_URI) {
            picture.compress(Bitmap.CompressFormat.PNG, 100, it)
        }.let { info.put("uri", it.toString()) }
        c.infoFile.writeText(info.toString())
        return c
    }

    fun annotate(c: Capture, title: String, note: String) {
        val info = JSONObject(c.info.toString()).put("title", title).put("note", note)
        c.infoFile.writeText(info.toString())
    }

    fun linkGalleryUri(c: Capture, uri: Uri) {
        val info = JSONObject(c.info.toString()).put("uri", uri.toString())
        c.infoFile.writeText(info.toString())
    }

    fun exportToGallery(name: String, picture: Bitmap): Uri =
        publish("$name.png", "image/png", "Pictures/ThermoCam", MediaStore.Images.Media.EXTERNAL_CONTENT_URI) {
            picture.compress(Bitmap.CompressFormat.PNG, 100, it)
        }

    fun delete(c: Capture) { c.frameFile.delete(); c.infoFile.delete(); c.thumbnail.delete(); c.photoFile.delete(); c.videoFile.delete(); c.panoramaFile.delete() }

    fun savePhoto(id: String, photo: Bitmap, toGallery: Boolean) {
        Capture(id, captures).photoFile.outputStream().use { photo.compress(Bitmap.CompressFormat.JPEG, 92, it) }
        if (toGallery) publish("${id}_foto.jpg", "image/jpeg", "Pictures/ThermoCam", MediaStore.Images.Media.EXTERNAL_CONTENT_URI) {
            photo.compress(Bitmap.CompressFormat.JPEG, 92, it)
        }
    }

    fun exportReport(name: String, write: (OutputStream) -> Unit): Uri =
        publish("$name.pdf", "application/pdf", "Download/ThermoCam", MediaStore.Downloads.EXTERNAL_CONTENT_URI, write)

    private fun publish(name: String, mime: String, folder: String, collection: Uri, write: (OutputStream) -> Unit): Uri {
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, mime)
            put(MediaStore.MediaColumns.RELATIVE_PATH, folder)
        }
        val uri = context.contentResolver.insert(collection, values) ?: error("o sistema recusou o arquivo")
        context.contentResolver.openOutputStream(uri)!!.use(write)
        return uri
    }

    fun exportCsv(name: String, content: String): Uri =
        publish("$name.csv", "text/csv", "Download/ThermoCam", MediaStore.Downloads.EXTERNAL_CONTENT_URI) { it.write(content.toByteArray()) }

    // ---- calibrações ----

    private fun bundled(): Calibration? = runCatching {
        val name = context.assets.list("")!!.first { it.startsWith("calibracao-") }
        Calibration(context.assets.open(name).use { it.readBytes() })
    }.getOrNull()

    /** Só devolve a calibração embutida se ela for mesmo desta câmera. */
    fun calibrationFor(serial: String?): Calibration? = serial?.let { s -> bundled()?.takeIf { it.belongsTo(s) } }

    /** Para o modo demonstração, quando não há câmera. */
    fun defaultCalibration(): Calibration? = bundled()

    fun demoFrame(): ByteArray? = File(context.getExternalFilesDir(null), "demo.bin").takeIf { it.length() == FRAME_BYTES.toLong() }?.readBytes()
}
