package dev.thermocam.app

import android.Manifest
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.hardware.display.DisplayManager
import android.hardware.usb.UsbManager
import android.os.Build
import android.os.Bundle
import android.view.KeyEvent
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import dev.thermocam.app.ui.Actions
import dev.thermocam.app.ui.App

private const val ACTION = "dev.thermocam.app.USB"

class MainActivity : ComponentActivity() {
    private lateinit var engine: Engine
    private val usb by lazy { getSystemService(Context.USB_SERVICE) as UsbManager }
    private var asked = false
    private var resumed = false

    private val cameraPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) { askAndConnect(); engine.update(engine.settings) }
        else {
            engine.update(engine.settings.copy(fusion = Fusion.OFF))
            // sem justificativa a mostrar depois de negar: o Android não pergunta mais
            if (shouldShowRequestPermissionRationale(Manifest.permission.CAMERA)) engine.message = "Sem permissão de câmera, o Android não libera a térmica. Toque em Conectar câmera para pedir de novo."
            else offerAppSettings()
        }
    }


    private fun offerAppSettings() {
        android.app.AlertDialog.Builder(this)
            .setMessage("A permissão de câmera está negada. Ative Câmera nas configurações do app.")
            .setPositiveButton("Abrir configurações do app") { _, _ ->
                asked = false // na volta, o pedido da permissão USB ainda pode ser feito
                startActivity(Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.fromParts("package", packageName, null)))
            }
            .setNegativeButton("Agora não", null)
            .show()
    }

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            when (i.action) {
                ACTION -> if (i.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false)) engine.connect()
                          else engine.message = "Permissão USB negada. Toque em Conectar para tentar de novo."
                UsbManager.ACTION_USB_DEVICE_ATTACHED -> { asked = false; askAndConnect() }
                UsbManager.ACTION_USB_DEVICE_DETACHED -> if (engine.device() == null) { engine.disconnect(); engine.connect() }
            }
        }
    }

    private val displays = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(id: Int) {}
        override fun onDisplayRemoved(id: Int) {}
        override fun onDisplayChanged(id: Int) { orientation() }
    }

    private fun orientation() { engine.displayQuarter = display?.rotation ?: 0 }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        val darkBar = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        enableEdgeToEdge(statusBarStyle = darkBar, navigationBarStyle = darkBar)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        engine = Engine(applicationContext)
        if (Build.VERSION.SDK_INT >= 30) orientation()
        setContent {
            App(engine, Actions(
                connect = {
                    asked = false
                    if (engine.device() == null && engine.source == Source.NONE) engine.message = "Nenhuma câmera encontrada. Plugue e tente de novo."
                    askAndConnect()
                },
                requestCamera = { if (!hasCamera()) cameraPermission.launch(Manifest.permission.CAMERA) },
            ))
        }
        val filter = IntentFilter(ACTION).apply {
            addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED); addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
        }
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
        else registerReceiver(receiver, filter)
        (getSystemService(Context.DISPLAY_SERVICE) as DisplayManager).registerDisplayListener(displays, null)
    }

    /** Botões de volume como disparador, na tela principal. */
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val volume = event.keyCode == KeyEvent.KEYCODE_VOLUME_UP || event.keyCode == KeyEvent.KEYCODE_VOLUME_DOWN
        if (volume && engine.settings.volumeShutter && !engine.toning && engine.onMainScreen && engine.scene != null) {
            if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) engine.capture()
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    private fun hasCamera() = checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED

    /** O Android exige a permissão de câmera antes de liberar um dispositivo USB de vídeo. */
    private fun askAndConnect() {
        if (!resumed) return
        val d = engine.device() ?: return engine.connect()
        if (!hasCamera()) { if (!asked) { asked = true; cameraPermission.launch(Manifest.permission.CAMERA) }; return }
        if (!usb.hasPermission(d)) {
            if (!asked) {
                asked = true
                usb.requestPermission(d, PendingIntent.getBroadcast(this, 0, Intent(ACTION).setPackage(packageName), PendingIntent.FLAG_MUTABLE))
            }
            return
        }
        engine.connect()
    }

    override fun onResume() { super.onResume(); resumed = true; engine.resume(); askAndConnect() }
    override fun onPause() { resumed = false; engine.pause(); super.onPause() }
    override fun onDestroy() {
        unregisterReceiver(receiver)
        (getSystemService(Context.DISPLAY_SERVICE) as DisplayManager).unregisterDisplayListener(displays)
        super.onDestroy()
    }
}
