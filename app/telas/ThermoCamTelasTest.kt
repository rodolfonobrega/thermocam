package dev.thermocam.app

import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import com.github.takahirom.roborazzi.captureRoboImage
import com.github.takahirom.roborazzi.captureScreenRoboImage
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import dev.thermocam.app.core.VendorPhoto
import dev.thermocam.app.ui.Actions
import dev.thermocam.app.ui.App
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@OptIn(ExperimentalRoborazziApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w360dp-h780dp-xxhdpi")
class ThermoCamTelasTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private fun open(demo: Boolean = true): Engine {
        val context = RuntimeEnvironment.getApplication()
        val file = File(context.getExternalFilesDir(null), "demo.bin")
        if (demo) file.writeBytes(VendorPhoto.parse(javaClass.getResourceAsStream("/foto1.jpg")!!.readBytes())!!.frame) else file.delete()
        val engine = Engine(context)
        rule.setContent { App(engine, Actions({}, {})) }
        rule.runOnUiThread { engine.resume() }
        if (demo) {
            var tries = 0
            while (engine.scene == null && tries++ < 200) { Thread.sleep(50); shadowOf(Looper.getMainLooper()).idle() }
            check(engine.scene != null) { "sem imagem" }
        }
        rule.waitForIdle()
        return engine
    }

    private fun shot(name: String) { rule.waitForIdle(); captureScreenRoboImage("${System.getProperty("telas.saida")}/$name.png") }
    private fun tap(text: String) { rule.onAllNodes(hasText(text) or hasContentDescription(text)).onFirst().performClick() }

    @Test fun principal() { open(); shot("01-principal") }
    @Test fun atalhos() { open(); tap("Abrir atalhos"); shot("01b-atalhos") }
    @Test fun cenarios() { open(); tap("Abrir atalhos"); tap("Escolher cenário"); shot("01c-cenarios") }
    @Test fun escalaFixa() { open(); tap("Escala"); tap("Fixa"); shot("04b-escala-fixa") }
    @Test fun fusaoMenu() { open(); tap("Fusão com a câmera"); shot("01d-fusao-menu") }
    @Test fun fusaoAlinhar() { open(); tap("Fusão com a câmera"); tap("Fusão: Contornos"); tap("Fusão com a câmera"); tap("Alinhar na tela cheia"); shot("01e-alinhar") }
    @Test fun semCamera() { open(false); shot("02-sem-camera") }
    @Test fun abaImagem() { open(); tap("Imagem"); shot("03-aba-imagem") }
    @Test fun abaEscala() { open(); tap("Escala"); shot("04-aba-escala") }
    @Test fun abaMais() { open(); tap("Mais"); shot("05-aba-mais") }
    @Test fun biblioteca() { open(); tap("Biblioteca"); shot("06-biblioteca") }
    @Test fun ajustes() { open(); tap("Ajustes"); shot("07-ajustes") }
    @Test @Config(qualifiers = "w780dp-h360dp-land-xxhdpi") fun deitado() { open(); shot("08-deitado") }
    @Test @Config(fontScale = 1.5f) fun fonteGrande() { open(); shot("09-fonte-grande") }
}
