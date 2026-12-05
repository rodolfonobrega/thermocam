package dev.thermocam.probe

import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbEndpoint
import android.hardware.usb.UsbInterface
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder

private const val SET_CUR = 0x01
private const val GET_CUR = 0x81
private const val GET_LEN = 0x85
private const val OUT = 0x21
private const val IN = 0xA1

class Probe(
    private val device: UsbDevice,
    private val conn: UsbDeviceConnection,
    val desc: Descriptors,
    private val log: (String) -> Unit,
) {
    private fun hex(b: ByteArray) = b.joinToString(" ") { "%02x".format(it) }

    private fun iface(id: Int): UsbInterface =
        (0 until device.interfaceCount).map { device.getInterface(it) }.first { it.id == id }

    private fun control(type: Int, req: Int, value: Int, index: Int, data: ByteArray): Int {
        val n = conn.controlTransfer(type, req, value, index, data, data.size, 1000)
        log("ctrl %02x %02x wValue=%04x wIndex=%04x len=%d -> %d [%s]".format(
            type, req, value, index, data.size, n, hex(data)))
        if (n < 0) throw IOException("controle USB recusado")
        return n
    }

    /** Comando de ligar o stream térmico, igual ao do app antigo: função (seletor 3, sub 20), byEnable=1. */
    fun enableThermalStream() {
        val unit = 10
        if (desc.units.none { it.id == unit }) throw IOException("a câmera não declara a XU 10; não vou enviar nada")
        val index = (unit shl 8) or desc.vcInterface
        fun length(selector: Int): Int {
            val b = ByteArray(2)
            control(IN, GET_LEN, selector shl 8, index, b)
            val n = (b[0].toInt() and 0xff) or ((b[1].toInt() and 0xff) shl 8)
            if (n !in 1..64) throw IOException("tamanho inesperado no seletor $selector: $n")
            return n
        }
        val switch = byteArrayOf(3, 20, 1, 0).copyOf(length(5))
        control(OUT, SET_CUR, 5 shl 8, index, switch)
        Thread.sleep(50)
        val payload = ByteArray(length(3)).also { it[0] = 1 }
        control(OUT, SET_CUR, 3 shl 8, index, payload)
        Thread.sleep(50)
    }

    /** Apenas pedidos de leitura (GET_LEN, 4 bytes como o app antigo). Nenhuma escrita. */
    fun readLengths() {
        val unit = 10
        if (desc.units.none { it.id == unit }) throw IOException("a câmera não declara a XU 10")
        val vc = iface(desc.vcInterface)
        val index = (unit shl 8) or desc.vcInterface
        if (!conn.claimInterface(vc, true)) throw IOException("não consegui reservar a interface de controle")
        try {
            for (selector in 1..8) {
                runCatching { control(IN, 0x86, selector shl 8, index, ByteArray(1)) }   // GET_INFO
                    .onFailure { log("seletor $selector info: ${it.message}") }
                runCatching { control(IN, GET_LEN, selector shl 8, index, ByteArray(4)) }
                    .onFailure { log("seletor $selector len: ${it.message}") }
                Thread.sleep(30)
            }
        } finally { conn.releaseInterface(vc) }
    }

    /**
     * Autocalibração, com os comandos capturados do app antigo (analysis/protocolo.md).
     * target nulo só lê; 1 desliga, 2 liga. Só o byte 78 do bloco lido é trocado.
     */
    fun autoCalib(target: Int?, save: (ByteArray) -> Unit): Int {
        require(target == null || target == 1 || target == 2)
        val unit = 10
        if (desc.units.none { it.id == unit }) throw IOException("a câmera não declara a XU 10; não vou enviar nada")
        val vc = iface(desc.vcInterface)
        val index = (unit shl 8) or desc.vcInterface
        if (!conn.claimInterface(vc, true)) throw IOException("não consegui reservar a interface de controle")
        try {
            fun length(selector: Int): Int {
                val b = ByteArray(4)
                if (control(IN, GET_LEN, selector shl 8, index, b) != 2) throw IOException("GET_LEN inesperado no seletor $selector")
                return (b[0].toInt() and 0xff) or ((b[1].toInt() and 0xff) shl 8)
            }
            fun checkBlockLength() {
                val n = length(2)
                if (n != 79) throw IOException("seletor 2 tem $n bytes, esperava 79; parei")
            }
            fun read(): ByteArray {
                checkBlockLength()
                val b = ByteArray(79)
                val got = control(IN, GET_CUR, 2 shl 8, index, b)
                if (got != 79) throw IOException("leitura incompleta: $got de 79 bytes")
                return b
            }
            fun write(b: ByteArray) {
                checkBlockLength()
                val sent = control(OUT, SET_CUR, 2 shl 8, index, b.copyOf())
                if (sent != 79) throw IOException("gravação incompleta: $sent de 79 bytes")
                Thread.sleep(200)
            }
            // Aperto de mão do app antigo, só leitura: logo após plugar, todo GET_LEN responde 512 até
            // a versão do protocolo (seletor 4) ser lida.
            val n4 = length(4)
            if (n4 != 4 && n4 != 512) throw IOException("seletor 4 tem $n4 bytes, esperava 4 ou 512; não enviei nada")
            val version = ByteArray(n4)
            val got4 = control(IN, GET_CUR, 4 shl 8, index, version)
            if (got4 != 4 || String(version, 0, 4, Charsets.US_ASCII) != "2.0\u0000") {
                throw IOException("versão de protocolo inesperada; não enviei nada")
            }
            val n5 = length(5)
            if (n5 != 2) throw IOException("seletor 5 tem $n5 bytes, esperava 2; não enviei nada")
            if (control(OUT, SET_CUR, 5 shl 8, index, byteArrayOf(2, 5)) != 2) throw IOException("troca de função incompleta")
            Thread.sleep(50)
            val original = read()
            save(original)
            val now = original[78].toInt()
            if (original[0].toInt() != 1 || now !in 1..2) throw IOException("bloco inesperado (byte0=${original[0]}, byte78=$now); não gravei")
            if (target == null || target == now) return now
            val wanted = original.copyOf().also { it[78] = target.toByte() }
            try {
                write(wanted)
                val after = read()
                save(after)
                if (!after.contentEquals(wanted)) throw IOException("a releitura não bate com o gravado")
                return after[78].toInt()
            } catch (e: IOException) {
                log("FALHA: ${e.message}. Regravando o bloco original uma vez.")
                write(original)
                log(if (read().contentEquals(original)) "original restaurado e conferido" else "ATENÇÃO: o original NÃO conferiu")
                throw e
            }
        } finally { conn.releaseInterface(vc) }
    }

    /** Probe/commit UVC padrão e leitura bulk. Devolve os quadros montados. */
    fun capture(frame: Frame, wanted: Int): List<ByteArray> {
        val vc = iface(desc.vcInterface)
        val vs = iface(desc.vsInterface)
        if (!conn.claimInterface(vc, true) || !conn.claimInterface(vs, true))
            throw IOException("não consegui reservar as interfaces USB")
        var endpoint: UsbEndpoint? = null
        try {
            endpoint = (0 until vs.endpointCount).map { vs.getEndpoint(it) }.first {
                it.type == UsbConstants.USB_ENDPOINT_XFER_BULK && it.direction == UsbConstants.USB_DIR_IN
            }
            val size = when { desc.bcdUvc >= 0x0150 -> 48; desc.bcdUvc >= 0x0110 -> 34; else -> 26 }
            val p = ByteArray(size)
            ByteBuffer.wrap(p).order(ByteOrder.LITTLE_ENDIAN).apply {
                putShort(0, 1); put(2, frame.format.toByte()); put(3, frame.index.toByte()); putInt(4, frame.interval)
            }
            control(OUT, SET_CUR, 0x0100, vs.id, p)
            control(IN, GET_CUR, 0x0100, vs.id, p)
            val b = ByteBuffer.wrap(p).order(ByteOrder.LITTLE_ENDIAN)
            val maxFrame = b.getInt(18)
            val maxPayload = b.getInt(22)
            log("negociado: maxQuadro=$maxFrame maxPayload=$maxPayload")
            control(OUT, SET_CUR, 0x0200, vs.id, p)
            return read(endpoint, maxPayload.coerceIn(512, 1 shl 20), wanted)
        } finally {
            endpoint?.let { conn.controlTransfer(0x02, 0x01, 0, it.address, null, 0, 500) } // CLEAR_FEATURE: encerra o stream bulk
            conn.releaseInterface(vs)
            conn.releaseInterface(vc)
        }
    }

    private fun read(ep: UsbEndpoint, chunk: Int, wanted: Int): List<ByteArray> {
        val buf = ByteArray(chunk)
        val current = ByteArrayOutputStream()
        val out = mutableListOf<ByteArray>()
        var fid = -1
        var inPayload = 0
        var timeouts = 0
        var logged = 0
        val end = System.currentTimeMillis() + 8000
        fun finish() {
            if (current.size() > 0) { out += current.toByteArray(); current.reset() }
        }
        while (out.size < wanted && System.currentTimeMillis() < end) {
            val n = conn.bulkTransfer(ep, buf, buf.size, 1000)
            if (n < 0) { if (++timeouts >= 3) break else continue }
            if (n == 0) { inPayload = 0; continue }
            var start = 0
            var eof = false
            if (inPayload == 0) {
                val h = buf[0].toInt() and 0xff
                if (h < 2 || h > n) { log("cabeçalho inesperado: n=$n ${hex(buf.copyOf(minOf(n, 16)))}"); continue }
                val info = buf[1].toInt() and 0xff
                if (logged++ < 5) log("payload n=$n cabeçalho=${hex(buf.copyOf(h))}")
                if (fid >= 0 && (info and 1) != fid) finish()
                fid = info and 1
                eof = info and 2 != 0
                start = h
            }
            current.write(buf, start, n - start)
            inPayload += n
            val payloadDone = n < buf.size || inPayload >= chunk
            if (payloadDone) inPayload = 0
            if (eof && payloadDone) finish()
        }
        log("quadros recebidos: ${out.size}, tamanhos: ${out.take(8).map { it.size }}, timeouts=$timeouts")
        return out
    }
}
