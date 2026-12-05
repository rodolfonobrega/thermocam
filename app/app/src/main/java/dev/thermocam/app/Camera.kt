package dev.thermocam.app

import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbInterface
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicReference
import android.util.Log
import dev.thermocam.app.core.*

/**
 * Streaming UVC padrão (probe/commit + bulk). O único comando proprietário é o da calibração
 * automática, e só é enviado depois que a pessoa escolhe ligar ou desligar.
 *
 * [calibration] é a escolha salva (null = nunca mexeu, não envia nada). [onCalibration] chega na
 * thread da câmera com o estado relido ou o erro.
 */
class Camera(
    private val device: UsbDevice,
    private val conn: UsbDeviceConnection,
    calibration: Boolean?,
    private val onCalibration: (Result<Boolean>) -> Unit,
) {
    @Volatile var running = true
    private val calibrationRequest = AtomicReference(calibration)

    /** Pede para ligar ou desligar a calibração automática; é feito entre duas leituras de vídeo. */
    fun requestCalibration(on: Boolean) = calibrationRequest.set(on)

    /** Roda na própria thread da câmera, então nunca disputa a conexão com o fechamento. */
    private fun applyCalibration(desc: Descriptors) {
        val wanted = calibrationRequest.getAndSet(null) ?: return
        val result = runCatching {
            if (desc.units.none { it.id == AutoCalibration.UNIT && it.guid == AutoCalibration.UNIT_GUID })
                throw IOException("esta câmera não tem o controle esperado")
            val link = ControlLink { type, request, value, index, data -> conn.controlTransfer(type, request, value, index, data, data.size, 1000) }
            AutoCalibration(link, desc.vcInterface, log = { Log.i("ThermoCam", it) }).apply(wanted)
        }
        result.onFailure { Log.w("ThermoCam", "calibração automática: ${it.message}") }
        onCalibration(result)
    }

    private fun iface(id: Int): UsbInterface =
        (0 until device.interfaceCount).map { device.getInterface(it) }.first { it.id == id }

    private fun control(type: Int, req: Int, value: Int, index: Int, data: ByteArray) {
        if (conn.controlTransfer(type, req, value, index, data, data.size, 1000) < 0)
            throw IOException("controle USB recusado")
    }

    /** Bloqueia até running=false ou a câmera parar de responder. O array entregue é reutilizado. */
    fun stream(onFrame: (ByteArray) -> Unit) {
        val desc = Descriptors(conn.rawDescriptors)
        val f = desc.frames.firstOrNull { it.width == SENSOR_W && it.height == FRAME_LINES }
            ?: throw IOException("a câmera não oferece 256x196")
        val vc = iface(desc.vcInterface)
        val vs = iface(desc.vsInterface)
        if (!conn.claimInterface(vc, true) || !conn.claimInterface(vs, true))
            throw IOException("não consegui reservar as interfaces USB")
        val ep = (0 until vs.endpointCount).map { vs.getEndpoint(it) }.first {
            it.type == UsbConstants.USB_ENDPOINT_XFER_BULK && it.direction == UsbConstants.USB_DIR_IN
        }
        try {
            applyCalibration(desc)
            val size = when { desc.bcdUvc >= 0x0150 -> 48; desc.bcdUvc >= 0x0110 -> 34; else -> 26 }
            val p = ByteArray(size)
            ByteBuffer.wrap(p).order(ByteOrder.LITTLE_ENDIAN).apply {
                putShort(0, 1); put(2, f.format.toByte()); put(3, f.index.toByte()); putInt(4, f.interval)
            }
            control(0x21, 0x01, 0x0100, vs.id, p)
            control(0xA1, 0x81, 0x0100, vs.id, p)
            val chunk = ByteBuffer.wrap(p).order(ByteOrder.LITTLE_ENDIAN).getInt(22).coerceIn(512, 1 shl 20)
            control(0x21, 0x01, 0x0200, vs.id, p)

            val buf = ByteArray(chunk)
            val frame = ByteArray(FRAME_BYTES)
            var used = 0
            var broken = false
            var fid = -1
            var timeouts = 0
            fun finish() {
                if (used == FRAME_BYTES && !broken) onFrame(frame)
                used = 0; broken = false
            }
            while (running) {
                if (calibrationRequest.get() != null) { applyCalibration(desc); broken = true }
                val n = conn.bulkTransfer(ep, buf, buf.size, 1000)
                if (n < 0) {
                    if (++timeouts >= 3) throw IOException("a câmera parou de enviar")
                    continue
                }
                timeouts = 0
                if (n < 2) continue
                val h = buf[0].toInt() and 0xff
                val info = buf[1].toInt() and 0xff
                if (h < 2 || h > n) { broken = true; continue }
                if (fid >= 0 && (info and 1) != fid) finish()
                fid = info and 1
                if (info and 0x40 != 0) broken = true
                val len = n - h
                if (used + len > FRAME_BYTES) broken = true
                else { System.arraycopy(buf, h, frame, used, len); used += len }
                if (info and 2 != 0) finish()
            }
        } finally {
            conn.controlTransfer(0x02, 0x01, 0, ep.address, null, 0, 500)
            conn.releaseInterface(vs)
            conn.releaseInterface(vc)
        }
    }
}
