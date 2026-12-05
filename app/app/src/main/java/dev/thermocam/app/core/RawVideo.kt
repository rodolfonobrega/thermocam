package dev.thermocam.app.core

import java.io.Closeable
import java.io.DataOutputStream
import java.io.File
import java.io.RandomAccessFile
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.zip.Deflater
import java.util.zip.Inflater
import kotlin.concurrent.thread

private const val MAGIC = 0x54435631 // "TCV1"

/** Bytes baixos e altos separados: os altos quase não mudam e comprimem muito melhor assim. */
private fun pack(frame: ByteArray, deflater: Deflater, buffer: ByteArray): Int {
    val n = frame.size / 2
    val split = ByteArray(frame.size)
    for (i in 0 until n) { split[i] = frame[i * 2]; split[n + i] = frame[i * 2 + 1] }
    deflater.reset(); deflater.setInput(split); deflater.finish()
    var size = 0
    while (!deflater.finished()) size += deflater.deflate(buffer, size, buffer.size - size)
    return size
}

/**
 * Grava quadros brutos (com temperatura) numa thread própria. Se o armazenamento não acompanhar,
 * quadros são descartados em vez de travar a câmera.
 */
class RawRecorder(file: File, fps: Int) {
    private class Item(val time: Int, val frame: ByteArray)
    private val queue = ArrayBlockingQueue<Item>(24)
    private val interval = 1000L / fps
    private var due = 0L
    val started = System.currentTimeMillis()
    @Volatile var frames = 0; private set
    @Volatile var bytes = 0L; private set
    @Volatile var failed = false; private set
    @Volatile private var open = true
    private val out = DataOutputStream(file.outputStream().buffered(1 shl 17)).apply { writeInt(MAGIC) }
    private val writer = thread(name = "gravar-bruto") {
        val deflater = Deflater(1)
        val buffer = ByteArray(FRAME_BYTES + 4096)
        try {
            while (open || queue.isNotEmpty()) {
                val item = queue.poll(100, TimeUnit.MILLISECONDS) ?: continue
                val size = pack(item.frame, deflater, buffer)
                out.writeInt(item.time); out.writeInt(size); out.write(buffer, 0, size)
                frames++; bytes += size + 8
            }
        } catch (e: Exception) { failed = true; open = false }
        deflater.end()
    }

    /** O quadro não pode ser alterado depois de entregue. */
    @Synchronized fun offer(frame: ByteArray, now: Long) {
        if (!open || now < due - 15) return
        due = if (due == 0L) now + interval else maxOf(due + interval, now)
        queue.offer(Item((now - started).toInt(), frame))
    }

    fun stop() {
        open = false
        writer.join()
        runCatching { out.close() }.onFailure { failed = true }
    }
}

/** Leitura com acesso a qualquer quadro. Um final cortado (app encerrado no meio) é ignorado. */
class RawVideo(file: File) : Closeable {
    private val data = RandomAccessFile(file, "r")
    private val offsets = ArrayList<Long>()
    private val sizes = ArrayList<Int>()
    val times = ArrayList<Int>()
    val count get() = offsets.size
    val duration get() = times.lastOrNull() ?: 0

    init {
        require(data.length() >= 4 && data.readInt() == MAGIC) { "não é um vídeo radiométrico" }
        while (data.filePointer + 8 <= data.length()) {
            val time = data.readInt()
            val size = data.readInt()
            if (size <= 0 || data.filePointer + size > data.length()) break
            times.add(time); sizes.add(size); offsets.add(data.filePointer)
            data.seek(data.filePointer + size)
        }
    }

    @Synchronized fun frame(i: Int): ByteArray {
        val packed = ByteArray(sizes[i])
        data.seek(offsets[i]); data.readFully(packed)
        val split = ByteArray(FRAME_BYTES)
        val inflater = Inflater()
        inflater.setInput(packed)
        var done = 0
        while (done < FRAME_BYTES) {
            val n = inflater.inflate(split, done, FRAME_BYTES - done)
            require(n > 0) { "quadro danificado" }
            done += n
        }
        inflater.end()
        val half = FRAME_BYTES / 2
        return ByteArray(FRAME_BYTES) { if (it % 2 == 0) split[it / 2] else split[half + it / 2] }
    }

    @Synchronized override fun close() = data.close()
}
