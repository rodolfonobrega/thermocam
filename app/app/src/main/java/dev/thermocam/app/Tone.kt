package dev.thermocam.app

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import kotlin.concurrent.thread
import kotlin.math.PI
import kotlin.math.pow
import kotlin.math.sin

private const val RATE = 22050

/** Som contínuo que fica mais agudo conforme o alvo esquenta. Usa o volume de mídia do celular. */
class Tone {
    @Volatile private var running = true
    @Volatile private var target = 400.0
    @Volatile private var fed = 0L

    /** level: 0 (frio, na escala) a 1 (quente). */
    fun feed(level: Float) { target = 300.0 * 2.0.pow(level.coerceIn(0f, 1f) * 2.6); fed = System.currentTimeMillis() }

    fun stop() { running = false; worker.join(500) }

    private val worker = thread(name = "som") {
        val track = AudioTrack.Builder()
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
            .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(RATE).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
            .setBufferSizeInBytes(maxOf(AudioTrack.getMinBufferSize(RATE, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT), 4096))
            .build()
        try {
            track.play()
            val block = ShortArray(512)
            var phase = 0.0
            var frequency = target
            var gain = 0.0
            while (running) {
                val wanted = if (System.currentTimeMillis() - fed < 1000) 0.22 else 0.0
                for (i in block.indices) {
                    frequency += (target - frequency) * 0.002
                    gain += (wanted - gain) * 0.003
                    phase = (phase + 2 * PI * frequency / RATE) % (2 * PI)
                    block[i] = (sin(phase) * gain * Short.MAX_VALUE).toInt().toShort()
                }
                track.write(block, 0, block.size)
            }
        } catch (e: Exception) {
            android.util.Log.w("ThermoCam", "som", e)
        } finally {
            track.release()
        }
    }
}
