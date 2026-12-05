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
