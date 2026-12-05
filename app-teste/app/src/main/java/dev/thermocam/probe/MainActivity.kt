package dev.thermocam.probe

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.os.Build
import android.os.Bundle
import android.view.ViewGroup.LayoutParams
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.io.File
import kotlin.concurrent.thread

private const val ACTION = "dev.thermocam.probe.USB"

class MainActivity : Activity() {
    private lateinit var logView: TextView
    private lateinit var image: ImageView
    private val usb by lazy { getSystemService(Context.USB_SERVICE) as UsbManager }
    private val dir by lazy { getExternalFilesDir(null)!! }
    private var pending: (() -> Unit)? = null
    @Volatile private var busy = false

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            val ok = i.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false)
            log(if (ok) "permissão USB concedida" else "permissão USB negada")
            val next = pending; pending = null
            if (ok) next?.invoke()
        }
    }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; fitsSystemWindows = true; setPadding(24, 24, 24, 24) }
        fun button(label: String, action: () -> Unit) = root.addView(Button(this).apply { text = label; setOnClickListener { action() } })
        button("1. Ler descritores") { withCamera { _ -> } }
        button("2. Capturar (só UVC padrão)") { withCamera { shoot(it, "uvc") } }
        button("3. Ligar stream térmico e capturar") {
            AlertDialog.Builder(this).setTitle("Enviar comando do fabricante?")
                .setMessage("É o mesmo comando de ligar o stream que o app antigo envia. Não mexe em firmware nem calibração. Se a câmera travar, desplugue e plugue de novo.")
                .setPositiveButton("Enviar") { _, _ -> withCamera { it.enableThermalStream(); shoot(it, "xu") } }
                .setNegativeButton("Cancelar", null).show()
        }
        button("4. Ler autocalibração") { withCamera { calib(it, null) } }
        button("5. Só tamanhos (nenhuma escrita)") { withCamera { it.readLengths() } }
        fun confirm(title: String, target: Int) = AlertDialog.Builder(this).setTitle(title)
            .setMessage("Grava o bloco de ajustes de imagem na câmera, trocando só o byte da calibração automática.")
            .setPositiveButton("Gravar") { _, _ -> withCamera { calib(it, target) } }
            .setNegativeButton("Cancelar", null).show()
        button("6. Desligar autocalibração (grava)") { confirm("Desligar?", 1) }
        button("7. Ligar autocalibração (grava)") { confirm("Ligar?", 2) }
        image = ImageView(this).apply { adjustViewBounds = true }
        root.addView(image, LayoutParams(LayoutParams.MATCH_PARENT, 600))
        logView = TextView(this).apply { textSize = 11f; setTextIsSelectable(true) }
        root.addView(ScrollView(this).apply { addView(logView) }, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        setContentView(root)
        val filter = IntentFilter(ACTION)
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
        else registerReceiver(receiver, filter)
        if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED)
            requestPermissions(arrayOf(Manifest.permission.CAMERA), 1)
    }

    override fun onDestroy() { unregisterReceiver(receiver); super.onDestroy() }

    private fun log(s: String) {
        android.util.Log.i("ThermoProbe", s)
        runOnUiThread { logView.append(s + "\n"); File(dir, "log.txt").appendText(s + "\n") }
    }

    private fun camera(): UsbDevice? = usb.deviceList.values.firstOrNull { it.vendorId == 14260 && it.productId == 258 }

    private fun withCamera(action: (Probe) -> Unit) {
        val d = camera() ?: return log("câmera não encontrada. Plugue e tente de novo.")
        if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED)
            return requestPermissions(arrayOf(Manifest.permission.CAMERA), 1)
        if (!usb.hasPermission(d)) {
            pending = { withCamera(action) }
            val pi = PendingIntent.getBroadcast(this, 0, Intent(ACTION).setPackage(packageName), PendingIntent.FLAG_MUTABLE)
            return usb.requestPermission(d, pi)
        }
        if (busy) return
        busy = true
        thread {
            try {
                val conn = usb.openDevice(d) ?: error("não abriu o dispositivo")
                try {
                    val desc = Descriptors(conn.rawDescriptors)
                    File(dir, "descritores.txt").writeText(desc.text.toString())
                    log(desc.text.toString())
                    action(Probe(d, conn, desc, ::log))
                } finally { conn.close() }
            } catch (e: Exception) {
                log("ERRO: ${e.javaClass.simpleName}: ${e.message}")
            } finally { busy = false }
        }
    }

    private fun calib(p: Probe, target: Int?) {
        val stamp = System.currentTimeMillis()
        var n = 0
        val v = p.autoCalib(target) { File(dir, "ajustes-imagem-$stamp-${n++}.bin").writeBytes(it) }
        log("RESULTADO: calibração automática ${if (v == 2) "LIGADA" else "DESLIGADA"} (byte 78=$v)")
    }

    private fun shoot(p: Probe, tag: String) {
        val frames = p.desc.frames
        val f = frames.firstOrNull { it.width == 256 && it.height == 196 }
            ?: frames.maxByOrNull { it.width * it.height } ?: return log("nenhum formato de vídeo declarado")
        log("usando formato ${f.format} quadro ${f.index}: ${f.width}x${f.height}")
        val got = p.capture(f, 30)
        if (got.isEmpty()) return log("nenhum quadro")
        got.takeLast(5).forEachIndexed { i, b -> File(dir, "$tag-$i.bin").writeBytes(b) }
        show(got.last(), f.width)
    }

    /** Mostra as 192 primeiras linhas como 16 bits little-endian, esticando do mínimo ao máximo. */
    private fun show(b: ByteArray, w: Int) {
        val h = minOf(192, b.size / 2 / w)
        if (h <= 0) return log("quadro pequeno demais para mostrar")
        val v = IntArray(w * h) { (b[it * 2].toInt() and 0xff) or ((b[it * 2 + 1].toInt() and 0xff) shl 8) }
        val lo = v.min(); val hi = v.max()
        log("valores brutos: min=$lo max=$hi")
        val px = IntArray(v.size) { val g = (v[it] - lo) * 255 / maxOf(1, hi - lo); (0xff shl 24) or (g * 0x010101) }
        val bmp = Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888)
        runOnUiThread { image.setImageDrawable(BitmapDrawable(resources, bmp).apply { isFilterBitmap = false }) }
    }
}
