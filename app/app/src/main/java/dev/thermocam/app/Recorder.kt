package dev.thermocam.app

import android.content.ContentValues
import android.content.Context
import android.graphics.Canvas
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import android.view.Surface

/** Grava em MP4 o mesmo desenho da tela. Sem áudio: o microfone nem é pedido. Usar numa única thread. */
class Recorder(private val context: Context, name: String, val width: Int, val height: Int) {
    private val uri: Uri
    private val file: ParcelFileDescriptor
    private val codec: MediaCodec
    private val surface: Surface
    private val muxer: MediaMuxer
    private val info = MediaCodec.BufferInfo()
    private var track = -1
    private var written = 0
    val started = System.currentTimeMillis()

    init {
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, "$name.mp4")
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            put(MediaStore.Video.Media.RELATIVE_PATH, "Movies/ThermoCam")
            put(MediaStore.Video.Media.IS_PENDING, 1)
        }
        uri = context.contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values) ?: error("a galeria recusou o vídeo")
        try {
            file = context.contentResolver.openFileDescriptor(uri, "rw")!!
            codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
            val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height).apply {
                setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
                setInteger(MediaFormat.KEY_BIT_RATE, 8_000_000)
                setInteger(MediaFormat.KEY_FRAME_RATE, 25)
                setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
            }
            codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            surface = codec.createInputSurface()
            codec.start()
            muxer = MediaMuxer(file.fileDescriptor, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        } catch (e: Exception) {
            context.contentResolver.delete(uri, null, null)
            throw e
        }
    }

    fun frame(draw: (Canvas) -> Unit) {
        drain(false)
        val canvas = surface.lockHardwareCanvas()
        try { draw(canvas) } finally { surface.unlockCanvasAndPost(canvas) }
    }

    private fun drain(end: Boolean) {
        if (end) codec.signalEndOfInputStream()
        var waits = 0
        while (true) {
            val i = codec.dequeueOutputBuffer(info, if (end) 10_000L else 0L)
            if (i == MediaCodec.INFO_TRY_AGAIN_LATER) { if (!end || ++waits > 100) return }
            else if (i == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) { track = muxer.addTrack(codec.outputFormat); muxer.start() }
            else if (i >= 0) {
                val data = codec.getOutputBuffer(i)!!
                if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) info.size = 0
                if (info.size > 0 && track >= 0) { muxer.writeSampleData(track, data, info); written++ }
                codec.releaseOutputBuffer(i, false)
                if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return
            }
        }
    }

    /** Devolve true se o vídeo ficou salvo. */
    fun finish(): Boolean {
        var ok = runCatching { drain(true) }.isSuccess
        runCatching { codec.stop() }
        codec.release()
        surface.release()
        ok = runCatching { muxer.stop() }.isSuccess && ok && written > 0
        runCatching { muxer.release() }
        runCatching { file.close() }
        if (ok) context.contentResolver.update(uri, ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }, null, null)
        else context.contentResolver.delete(uri, null, null)
        return ok
    }
}
