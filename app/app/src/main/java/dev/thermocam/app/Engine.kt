package dev.thermocam.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.thermocam.app.core.*
import org.json.JSONObject
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import java.io.File
import kotlin.concurrent.thread

enum class Source { NONE, LIVE, FROZEN, REVIEW, DEMO }

class Sample(val time: Long, val max: Float, val min: Float, val center: Float, val shapes: Map<String, Float>)

const val CAMERA_VENDOR = 14260
const val CAMERA_PRODUCT = 258

/**
 * Junta câmera, processamento e saídas. Os campos observáveis são alterados só na thread da tela;
 * todo o processamento acontece na thread "imagem".
 */
class Engine(private val context: Context) {
    private val store = SettingsStore(context)
    val library = Library(context)
    private val modeStore = ModeStore(context)
    var modes by mutableStateOf(modeStore.load()); private set
    var toning by mutableStateOf(false); private set
    @Volatile private var tone: Tone? = null
    /** emissividade usada enquanto o assistente de calibração está aberto; não muda os ajustes salvos */
    @Volatile private var calibrating: Double? = null
    /** média do centro nos últimos 2 s e se está estável */
    var centerReading by mutableStateOf<Pair<Float, Boolean>?>(null); private set
    private val centerWindow = ArrayDeque<Pair<Long, Float>>()
    private val edge = AlarmEdge()
    /** a tela principal está na frente (os botões de volume só fotografam nela) */
    var onMainScreen = true
    private val main = Handler(Looper.getMainLooper())
    private val FRAMES = 5

    var settings by mutableStateOf(store.load()); private set
    var shapes by mutableStateOf(store.loadShapes()); private set
    /** Última ação que dá para desfazer; o botão só aparece junto do aviso dela. */
    class Undo(val label: String, val onlyFor: Settings?, val action: () -> Unit)
    var undo by mutableStateOf<Undo?>(null); private set
    var scene by mutableStateOf<Scene?>(null); private set
    var reviewCapture by mutableStateOf<Capture?>(null); private set
    var source by mutableStateOf(Source.NONE); private set
    var status by mutableStateOf("Plugue a câmera"); private set
    var fps by mutableStateOf(0f); private set
    var message by mutableStateOf<String?>(null)
    var alarm by mutableStateOf<String?>(null); private set
    var recordingSeconds by mutableStateOf(-1); private set
    var timelapse by mutableStateOf(false); private set
    var trend by mutableStateOf<List<Sample>>(emptyList()); private set
    var calibrationSerial by mutableStateOf<String?>(null); private set
    var cameraSerial by mutableStateOf<String?>(null); private set
    /** estado da calibração automática informado pela câmera ligada agora; null = ainda não lido */
    var cameraCalibration by mutableStateOf<Boolean?>(null); private set
    var calibrationFailed by mutableStateOf(false); private set
    private var calibrationAsked = false
    var aligning by mutableStateOf(false); private set
    /** quartos de volta extras por causa da rotação da tela */
    @Volatile var displayQuarter = 0
    val quarter get() = ((settings.rotation - displayQuarter) % 4 + 4) % 4

    @Volatile private var current = settings
    @Volatile private var currentShapes = shapes
    private val lock = Object()
    private var dirty = false
    private val pending = AtomicReference<ByteArray?>(null)
    @Volatile private var still: ByteArray? = null
    private val recent = ArrayDeque<ByteArray>()
    private val tasks = ConcurrentLinkedQueue<() -> Unit>()
    private val posting = AtomicBoolean(false)
    @Volatile private var active = false
    private var processor: Thread? = null

    private val pipeline = Pipeline()
    private val reviewPipeline = Pipeline()
    @Volatile private var reviewing = false
    private var reviewEnv by mutableStateOf<Environment?>(null)
    private val renderer = Renderer(context.resources.displayMetrics.density)
    private val pool = arrayOfNulls<Bitmap>(4)
    private var turn = 0
    private var latest: Scene? = null
    private var recorder: Recorder? = null
    private val samples = ArrayList<Sample>()
    private var lastSample = 0L
    private var lastAlarm = 0L
    private var lastTimelapse = 0L
    private var frames = 0
    private var since = System.currentTimeMillis()

    val visible = VisibleCamera(context) { m -> main.post { message = m; keepPhoto = false; update(settings.copy(fusion = Fusion.OFF)) } }
    /** guardar a foto comum junto de cada captura; só nesta sessão, como a fusão */
    var keepPhoto by mutableStateOf(false); private set
    @Volatile private var wantsPhoto = false

    fun keepVisiblePhoto(on: Boolean) { keepPhoto = on; wantsPhoto = on; syncVisible() }

    private var camera: Camera? = null

    // vídeo radiométrico: gravação
    @Volatile private var raw: RawRecorder? = null
    private var rawId = ""
    var rawStatus by mutableStateOf<String?>(null); private set
    // vídeo radiométrico: reprodução
    private var video: RawVideo? = null
    /** máxima e mínima do vídeo inteiro: quadro e valor */
    var videoPeaks by mutableStateOf<Pair<Pair<Int, Float>, Pair<Int, Float>>?>(null); private set
    @Volatile private var scan = 0
    var videoFrames by mutableStateOf(0); private set
    var videoAt by mutableStateOf(0); private set
    var playing by mutableStateOf(false); private set
    var videoFixed by mutableStateOf(true); private set
    @Volatile private var videoRange: Pair<Float, Float>? = null
    @Volatile private var fixedColors = true
    // captura automática (vale só enquanto o app está aberto)
    @Volatile private var records: RecordHunt? = null
    var recordStatus by mutableStateOf<String?>(null); private set
    private var recordShots = 0
    private var recordEnv: Environment? = null
    var rangeShot by mutableStateOf(false); private set
    @Volatile private var wantsRange = false
    private val rangeHold = Sustain()
    private var rangeKey: Any? = null
    // panorama
    @Volatile private var panorama: Panorama? = null
    private var panoramaFrame: ByteArray? = null
    private var lastPanorama = 0L
    var panoramaStatus by mutableStateOf<String?>(null); private set
    private var reader: Thread? = null

    // ---------------- ciclo de vida ----------------

    fun resume() {
        if (active) return
        active = true
        processor = thread(name = "imagem") { loop() }
        syncVisible()
        connect()
        poke()
    }

    fun pause() {
        if (!active) return
        stopRecording()
        stopRawVideo()
        pausePlayback()
        stopTone()
        disconnect()
        visible.stop()
        active = false
        poke()
        processor?.join(1500)
        processor = null
        posting.set(false)
        persist()
    }

    private fun poke() = synchronized(lock) { dirty = true; lock.notifyAll() }

    // ---------------- câmera térmica ----------------

    fun device(): UsbDevice? = (context.getSystemService(Context.USB_SERVICE) as UsbManager).deviceList.values
        .firstOrNull { it.vendorId == CAMERA_VENDOR && it.productId == CAMERA_PRODUCT }

    /** Só abre se a permissão USB já tiver sido dada; quem pede é a Activity. */
    fun connect() {
        if (!active || reader?.isAlive == true) return
        val usb = context.getSystemService(Context.USB_SERVICE) as UsbManager
        val d = device()
        if (d == null) { if (source == Source.NONE || source == Source.DEMO) demo(); return }
        if (!usb.hasPermission(d)) { status = "Toque na imagem para permitir a câmera"; return }
        val connection = usb.openDevice(d) ?: run { status = "Não consegui abrir a câmera"; return }
        val serial = runCatching { d.serialNumber }.getOrNull()
        cameraSerial = serial
        val calibration = library.calibrationFor(serial)
        calibrationSerial = calibration?.serial
        val owner = serial ?: "camera"
        val sameCamera = owner == lockOwner
        lockOwner = owner
        tasks.add { pipeline.reset(keepLock = sameCamera); pipeline.radiometry = calibration?.let { Radiometry(it) } }
        cameraCalibration = null; calibrationFailed = false; calibrationAsked = false
        var opened: Camera? = null
        val c = Camera(d, connection, settings.autoCalibration) { result -> main.post { opened?.let { calibrationResult(it, result) } } }
        opened = c
        camera = c
        // a imagem da conexão anterior não pode passar por atual enquanto o primeiro quadro não chega
        if (source != Source.REVIEW) { clearScene(); still = null; source = Source.LIVE; status = "Conectando…" }
        reader = thread(name = "camera") {
            try {
                c.stream { frame ->
                    val copy = frame.copyOf()
                    synchronized(recent) { recent.addLast(copy); while (recent.size > 4) recent.removeFirst() }
                    raw?.offer(copy, System.currentTimeMillis())
                    pending.set(copy)
                    synchronized(lock) { lock.notifyAll() }
                }
            } catch (e: Exception) {
                main.post { stopRawVideo(); if (source != Source.REVIEW) status = "Câmera parou: ${e.message}. Toque na imagem para reconectar."; if (source == Source.LIVE) source = Source.NONE; fps = 0f }
            } finally { connection.close() }
        }
    }

    fun disconnect() {
        stopRawVideo()
        camera?.running = false
        reader?.join(2500)
        reader = null; camera = null; pending.set(null); fps = 0f
        cameraCalibration = null; calibrationFailed = false; calibrationAsked = false
        if (source == Source.LIVE) { source = Source.NONE; status = "Plugue a câmera" }
    }

    /** Sem estado conhecido, o primeiro toque desliga: a câmera volta ligada a cada vez que é plugada. */
    fun toggleCalibration() {
        val c = camera ?: return
        val on = (cameraCalibration ?: settings.autoCalibration)?.not() ?: false
        calibrationAsked = true; calibrationFailed = false
        update(settings.copy(autoCalibration = on))
        c.requestCalibration(on)
    }

    private fun calibrationResult(from: Camera, result: Result<Boolean>) {
        if (camera !== from) return
        val asked = calibrationAsked
        calibrationAsked = false
        result.onSuccess { on ->
            cameraCalibration = on; calibrationFailed = false
            if (asked) message = if (on) "Calibração automática ligada." else "Calibração automática desligada: sem estalos sozinhos."
        }.onFailure {
            cameraCalibration = null; calibrationFailed = true
            message = "Não consegui ajustar a calibração automática: ${it.message}"
        }
    }

    /** Câmera dona da trava de escala atual. */
    private var lockOwner: String? = null

    private fun demo() {
        val frame = library.demoFrame() ?: run { status = "Plugue a câmera"; return }
        val calibration = library.defaultCalibration()
        calibrationSerial = calibration?.serial
        tasks.add { pipeline.reset(keepLock = true); pipeline.radiometry = calibration?.let { Radiometry(it) } }
        source = Source.DEMO
        status = "Demonstração com um quadro gravado"
        still = frame
        poke()
    }

    // ---------------- ajustes ----------------

    private val saver = Runnable { persist() }

    fun update(s: Settings) {
        settings = s; current = s
        // salva logo (sem esperar o app sair da tela)
        main.removeCallbacks(saver); main.postDelayed(saver, 600)
        syncVisible()
        poke()
    }

    fun edit(change: (ImageOptions) -> ImageOptions) = update(settings.copy(image = change(settings.image)))

    fun env(change: (Environment) -> Environment) {
        if (source == Source.REVIEW) { reviewEnv = change(reviewEnv ?: settings.env); poke(); main.removeCallbacks(rescan); main.postDelayed(rescan, 700) }
        else update(settings.copy(env = change(settings.env)))
    }

    val activeEnvironment: Environment get() = if (source == Source.REVIEW) reviewEnv ?: settings.env else settings.env

    /** Primeiro ponto do ajuste por referência (lida sem correção, valor real). Sobrevive à troca de tela. */
    var referencePoint by mutableStateOf<Pair<Double, Double>?>(null)
        private set

    /** shown: leitura do centro no momento do toque; real: valor do termômetro. */
    fun informReference(shown: Float, real: Float) {
        val c = Correction.next(settings.env, referencePoint, shown.toDouble(), real.toDouble())
        referencePoint = c.pending
        calibrate(calibrating)
        env { it.copy(gain = c.gain, offsetC = c.offset) }
        message = if (c.pending == null) "Correção de dois pontos aplicada."
        else "Ponto 1 aplicado. Para corrigir a inclinação, informe outro pelo menos 10 °C diferente."
    }

    fun clearReference() {
        val point = referencePoint
        val gain = settings.env.gain
        val offset = settings.env.offsetC
        referencePoint = null; env { it.copy(gain = 1.0, offsetC = 0.0) }; calibrate(calibrating)
        offerUndo("Correção zerada") { referencePoint = point; env { it.copy(gain = gain, offsetC = offset) }; calibrate(calibrating) }
    }

    fun toggleTone() {
        if (toning) stopTone() else { tone = Tone(); toning = true; message = "Aponte o centro: quanto mais quente, mais agudo. Volume pelos botões do celular." }
    }

    private fun stopTone() { val t = tone; tone = null; toning = false; t?.stop() }

    fun calibrate(emissivity: Double?) {
        calibrating = emissivity
        tasks.add { centerWindow.clear() }
        centerReading = null
        poke()
    }

    fun saveMode(name: String) {
        val out = scene?.out?.takeIf { it.celsius && !it.difference }
        val old = modes.firstOrNull { it.name == name }
        modes = modes.filter { it.name != name } + UserMode(name, settingsToSave(settings, out?.scaleLo, out?.scaleHi))
        modeStore.save(modes)
        if (old == null) message = "Cenário $name salvo."
        else offerUndo("Cenário $name substituído.") { modes = modes.filter { it.name != name } + old; modeStore.save(modes) }
    }
    fun deleteMode(m: UserMode) { modes = modes - m; modeStore.save(modes) }
    fun useMode(m: UserMode) = applyScenario("Cenário ${m.name}") { applyMode(it, m.settings) }

    /** O que o último cenário mudou, para mostrar ao lado do botão de desfazer. */
    var scenarioSummary by mutableStateOf<String?>(null); private set
    private var scenarioBefore: Settings? = null

    /** Aplica um cenário (vários ajustes de uma vez), diz o que mudou e guarda o estado anterior para desfazer. */
    fun applyScenario(name: String, change: (Settings) -> Settings) {
        val before = settings
        // a imagem no tempo (reter máximas, diferença...) não faz parte de um cenário
        val after = change(before).let { it.copy(image = it.image.copy(liveMode = before.image.liveMode)) }
        scenarioBefore = before
        update(after)
        val changes = describeChanges(before, after)
        // material e distância são os que mais passam despercebidos: mostra sempre, mesmo quando já estavam assim
        val kept = buildList {
            if (before.env.emissivity == after.env.emissivity) add("emissividade ${String.format(java.util.Locale("pt", "BR"), "%.2f", after.env.emissivity)}")
            if (before.env.distanceM == after.env.distanceM) add("distância ${String.format(java.util.Locale("pt", "BR"), "%.2f", after.env.distanceM).removeSuffix("0")} m")
        }
        scenarioSummary = "$name: " + (if (changes.isEmpty()) "nada mudou, já estava assim" else changes.joinToString("; ")) +
            (if (kept.isNotEmpty()) ". Mantidos: " + kept.joinToString(", ") else "") + "."
        message = scenarioSummary
    }

    fun undoScenario() {
        val before = scenarioBefore ?: return
        val now = settings
        update(now.copy(
            image = before.image.copy(liveMode = now.image.liveMode),
            env = now.env.copy(emissivity = before.env.emissivity, distanceM = before.env.distanceM, reflectedC = before.env.reflectedC),
            alarmHigh = before.alarmHigh, alarmHighC = before.alarmHighC, alarmLow = before.alarmLow, alarmLowC = before.alarmLowC,
        ))
        scenarioBefore = null; scenarioSummary = null
        message = "Cenário desfeito."
    }

    /** °C por minuto de uma série do gráfico nos últimos 30 s, só ao vivo. */
    fun rate(pick: (Sample) -> Float?): Float? {
        if (source != Source.LIVE) return null
        val last = trend.lastOrNull()?.time ?: return null
        val used = trend.filter { last - it.time <= 30_000 }.mapNotNull { s -> pick(s)?.let { s.time to it } }
        return ratePerMinute(LongArray(used.size) { used[it].first }, FloatArray(used.size) { used[it].second })
    }

    fun changeShapes(list: List<Shape>) { shapes = list; currentShapes = list; main.removeCallbacks(saver); main.postDelayed(saver, 600); poke() }
    fun addShape(s: Shape): Int {
        val id = (shapes.maxOfOrNull { it.id } ?: 0) + 1
        changeShapes(shapes + s.copy(id = id))
        return id
    }
    fun deleteShapes(next: List<Shape>, label: String) {
        val removed = shapes.filter { old -> next.none { it.id == old.id } }
        changeShapes(next)
        // devolve só o que saiu: o que foi desenhado depois do aviso continua
        offerUndo(label) {
            var free = (shapes + removed).maxOfOrNull { it.id } ?: 0
            val back = removed.map { r -> if (shapes.any { it.id == r.id }) r.copy(id = ++free) else r }
            changeShapes((shapes + back).sortedBy { it.id })
        }
    }
    private fun offerUndo(label: String, onlyFor: Settings? = null, action: () -> Unit) { undo = Undo(label, onlyFor, action); message = label }
    fun runUndo() { val u = undo ?: return; undo = null; message = null; u.action() }
    fun clearUndo() { undo = null }

    /** Volta uma aba ao padrão, com desfazer. */
    fun resetTab(label: String, reset: () -> Unit) {
        val before = settings
        reset()
        // se a pessoa mexer em outro ajuste depois, o desfazer some em vez de reverter também o novo
        offerUndo(label, settings) { update(before) }
    }

    private var paletteBeforeDifference = 0
    fun setLiveMode(mode: LiveMode) {
        val now = settings.image
        if (mode == LiveMode.DIFFERENCE && now.liveMode != LiveMode.DIFFERENCE) paletteBeforeDifference = now.palette
        edit { it.copy(liveMode = mode, palette = if (mode == LiveMode.DIFFERENCE) 9 else if (it.liveMode == LiveMode.DIFFERENCE) paletteBeforeDifference else it.palette) }
    }

    /** A câmera caiu e o que está na tela é o último quadro recebido. */
    val stale get() = source == Source.NONE && scene != null

    private fun refuseStale(): Boolean {
        if (stale) message = "Sem câmera: a imagem é antiga e nada foi salvo."
        return stale
    }

    /** Muda a cada limpeza: um quadro que já estava sendo processado não volta para a tela. */
    @Volatile private var generation = 0
    private fun clearScene() { generation++; scene = null; latest = null }
    fun toggleAreaFocus() = edit {
        val on = !it.isolateAreas
        it.copy(
            isolateAreas = on,
            scaleMode = if (on) ScaleMode.AREAS else if (it.scaleMode == ScaleMode.AREAS) ScaleMode.AUTO else it.scaleMode,
        )
    }
    fun restartHold() { tasks.add { pipeline.restartHold() }; poke() }
    fun persist() = store.save(settings, if (reviewing) store.loadShapes() else shapes)

    private fun syncVisible() {
        visible.mode = current.fusion
        if (active && (current.fusion != Fusion.OFF || keepPhoto) && context.checkSelfPermission(android.Manifest.permission.CAMERA) == android.content.pm.PackageManager.PERMISSION_GRANTED)
            visible.start(current.frontCamera, current.lens)
        else if (visible.running) visible.stop()
    }

    /** Lentes traseiras do celular, lidas uma vez. */
    val lenses: List<Lens> by lazy { VisibleCamera.lenses(context) }
    fun currentLens(): Lens? = lenses.firstOrNull { it.key == settings.lens } ?: lenses.firstOrNull { it.isDefault }

    /** Troca a lente da fusão guardando o alinhamento da anterior; numa lente nova, parte do zoom proporcional. */
    fun chooseLens(lens: Lens) {
        val old = currentLens() ?: return
        if (old.key == lens.key) return
        val s = settings
        val saved = s.lensAlignments + (old.key to s.alignment)
        val a = saved[lens.key] ?: s.alignment.copy(scale = s.alignment.scale * old.focalOverWidth / lens.focalOverWidth, dx = 0f, dy = 0f)
        update(s.copy(lens = if (lens.isDefault) null else lens.key, alignment = a, lensAlignments = saved))
        message = "Lente ${lens.label}. Alinhe de novo se precisar: cada lente guarda o seu alinhamento."
    }

    // ---------------- pares para análise do alinhamento ----------------

    var pairs by mutableStateOf(0); private set
    var pairRecording by mutableStateOf(false); private set
    private var pairCapture: PairCapture? = null
    private val pairTick = object : Runnable {
        override fun run() {
            if (!pairRecording) return
            val s = latest
            val picture = visible.luminance()
            val saver = pairCapture
            if (s != null && picture != null && saver != null) {
                val n = pairs + 1
                val a = settings.alignment
                val meta = org.json.JSONObject().put("n", n).put("time", System.currentTimeMillis())
                    .put("lens", currentLens()?.label ?: "").put("front", settings.frontCamera).put("celsius", s.out.celsius)
                    .put("align", org.json.JSONObject().put("quarter", a.quarter).put("mirror", a.mirror)
                        .put("scale", a.scale.toDouble()).put("dx", a.dx.toDouble()).put("dy", a.dy.toDouble()))
                val thermal = s.out.values.copy()
                thread(name = "par") { runCatching { saver.save(n, thermal, picture, meta) } }
                pairs = n
            }
            if (pairs >= 30) { stopPairs(); message = "30 pares gravados. Pode parar e me avisar." } else main.postDelayed(this, 1000)
        }
    }

    /** Liga ou desliga a gravação de um par por segundo (no máximo 30 por sessão). */
    fun togglePairs() {
        if (pairRecording) { stopPairs(); message = "$pairs pares gravados."; return }
        if (visible.luminance() == null) { message = "Ligue a fusão primeiro, para a câmera comum estar ativa."; return }
        pairCapture = PairCapture(File(context.getExternalFilesDir(null), "fusao/" + java.text.SimpleDateFormat("yyyyMMdd_HHmmss", java.util.Locale.ROOT).format(java.util.Date())))
        pairs = 0; pairRecording = true
        main.post(pairTick)
    }

    private fun stopPairs() { pairRecording = false; main.removeCallbacks(pairTick) }

    /**
     * Olha [FRAMES] quadros em cerca de 1 s, alinha cada um partindo do encaixe atual e só aceita se a
     * maioria concordar. Giro e espelhamento não são procurados: ficam fixos.
     */
    // ---------------- ajuste do encaixe com os dedos ----------------

    var aligningByHand by mutableStateOf(false); private set

    fun toggleManualAlign() {
        if (!aligningByHand && settings.fusion == Fusion.OFF) { message = "Ligue a fusão (aba Fusão) para ajustar o encaixe."; return }
        aligningByHand = !aligningByHand
        if (aligningByHand) message = "Arraste para mover a foto; use a pinça para dar zoom nela."
    }

    /**
     * Zoom de [ratio] em volta do ponto ([pivotX], [pivotY]) do sensor (ele fica parado) e depois desloca
     * ([moveX], [moveY]) em pixels do sensor, que é a unidade do deslocamento do encaixe.
     */
    fun adjustAlignment(ratio: Float, pivotX: Float, pivotY: Float, moveX: Float, moveY: Float) {
        update(settings.copy(alignment = settings.alignment.adjusted(ratio, pivotX, pivotY, moveX, moveY)))
    }

    fun autoAlignFusion() {
        if (latest == null || visible.luminance() == null) { message = "Ligue a sobreposição primeiro."; return }
        aligning = true
        val current = settings.alignment
        thread(name = "alinhar") {
            val frames = ArrayList<Pair<Plane, Plane>>()
            repeat(FRAMES) { i ->
                val s = latest; val picture = visible.luminance()
                if (s != null && picture != null) frames += s.out.values.copy() to picture
                if (i < FRAMES - 1) Thread.sleep(250)
            }
            // traseira: orientação fixa (giro 0, sem espelho); a frontal mantém a que estiver
            val orientation = if (settings.frontCamera) current.quarter to current.mirror else 0 to false
            val found = alignFrames(frames, current, orientation)
            main.post {
                aligning = false
                if (found == null) message = "Não achei um encaixe confiável: os quadros não concordaram. Mantive o atual. Fique parado, com contornos quentes e frios à vista."
                else {
                    update(settings.copy(alignment = found.first))
                    val turned = found.first.quarter != current.quarter || found.first.mirror != current.mirror
                    message = "Alinhado (confiança ${(found.second * 100).toInt()}%)" + (if (turned) ", com o giro e o espelho recolocados no normal" else "") + ". Ajuste fino nos controles."
                }
            }
        }
    }

    // ---------------- congelar e revisar ----------------

    fun toggleFreeze() {
        when (source) {
            Source.LIVE -> {
                // média dos últimos quadros: imagem parada com menos ruído
                val list = synchronized(recent) { recent.toList() }
                if (list.isEmpty()) return
                still = list.last().copyOf().also { merged ->
                    for (i in 0 until PIXELS) {
                        var sum = 0
                        for (f in list) sum += word(f, i * 2)
                        val v = (sum + list.size / 2) / list.size
                        merged[i * 2] = v.toByte(); merged[i * 2 + 1] = (v shr 8).toByte()
                    }
                }
                source = Source.FROZEN; status = "Imagem congelada"
            }
            Source.FROZEN -> {
                still = null
                if (reader?.isAlive == true) { source = Source.LIVE; status = "Ao vivo" } else { source = Source.NONE; status = "Plugue a câmera"; connect() }
            }
            Source.REVIEW -> closeReview()
            else -> {}
        }
        poke()
    }

    private fun review(frame: ByteArray, calibration: Calibration?, env: Environment, title: String) {
        endPlayback()
        cancelPanorama()
        stopRawVideo()
        if (!reviewing) persist()
        undo = null
        reviewing = true
        reviewEnv = env
        tasks.add { reviewPipeline.reset(); reviewPipeline.radiometry = calibration?.let { Radiometry(it) } }
        still = frame
        source = Source.REVIEW
        status = title
        poke()
    }

    fun open(c: Capture) {
        val frame = runCatching { c.frameFile.readBytes() }.getOrNull()?.takeIf { it.size == FRAME_BYTES }
            ?: run { message = "Captura danificada."; return }
        val serial = c.info.optString("serial").ifEmpty { null }
        reviewCapture = c
        val title = c.title.ifEmpty { "Captura de " + java.text.SimpleDateFormat("dd/MM HH:mm", java.util.Locale.ROOT).format(java.util.Date(c.time)) }
        review(frame, library.calibrationFor(serial), environmentFromJson(c.info.optJSONObject("env")), title)
        changeShapes(shapesFromJson(c.info.optJSONArray("shapes")))
        if (c.kind == "video") startPlayback(c)
    }

    fun closeReview() {
        endPlayback()
        reviewCapture = null
        reviewing = false; reviewEnv = null; still = null
        changeShapes(store.loadShapes())
        source = Source.NONE; status = "Plugue a câmera"
        undo = null
        clearScene()
        if (reader?.isAlive == true) source = Source.LIVE else connect()
        poke()
    }

    fun updateReviewNote(title: String, note: String) {
        val c = reviewCapture ?: return
        library.annotate(c, title, note)
        reviewCapture = library.capture(c.id)
        if (title.isNotEmpty()) status = title
        message = "Anotação salva."
    }

    // ---------------- saídas ----------------

    private fun footer(s: Scene): String {
        val e = if (reviewing) reviewEnv ?: s.settings.env else s.settings.env
        return "ThermoCam  ·  emiss. %.2f  ·  dist. %.1f m  ·  %s".format(e.emissivity, e.distanceM,
            java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.SHORT, java.text.DateFormat.MEDIUM).format(java.util.Date()))
    }

    private fun outputSize(q: Int) =
        if (settings.scalePosition == ScalePosition.BOTTOM) { if (q % 2 == 1) 960 to 1344 else 1280 to 1056 }
        else { if (q % 2 == 1) 1088 to 1344 else 1440 to 1008 }

    private fun picture(s: Scene, q: Int): Bitmap {
        val (w, h) = outputSize(q)
        return Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { renderer.compose(Canvas(it), w.toFloat(), h.toFloat(), s, q, footer(s)) }
    }

    private fun captureInfo(s: Scene, e: Environment) = JSONObject().put("env", e.toJson()).put("shapes", shapesToJson(s.shapes))
        .put("serial", (if (reviewing) reviewPipeline else pipeline).radiometry?.calibration?.serial ?: "")
        .put("max", s.out.frameStats.max.value.toDouble()).put("min", s.out.frameStats.min.value.toDouble())
        .put("celsius", s.out.celsius)

    private fun saveNow(s: Scene, quiet: Boolean, title: String? = null) {
        try {
            val e = if (reviewing) reviewEnv ?: s.settings.env else s.settings.env
            val info = captureInfo(s, e)
            title?.let { info.put("title", it) }
            val id = timestampName("termica")
            library.save(id, s.frame, info, picture(s, quarter), s.settings.saveToGallery)
            if (wantsPhoto && !reviewing) visible.requestPhoto(displayQuarter * 90) { photo ->
                runCatching { library.savePhoto(id, photo, s.settings.saveToGallery) }.onFailure { main.post { message = "A foto comum não foi salva." } }
            }
            if (!quiet) main.post { message = if (s.settings.saveToGallery) "Foto salva na galeria e na biblioteca" else "Foto salva na biblioteca" }
        } catch (e: Exception) {
            main.post { message = "Não salvou: ${e.message}" }
        }
    }

    fun capture() { if (refuseStale()) return; tasks.add { latest?.let { saveNow(it, false) } }; synchronized(lock) { lock.notifyAll() } }

    fun saveCurrentToGallery(onUri: ((Uri) -> Unit)? = null) {
        tasks.add {
            val s = latest ?: return@add
            runCatching {
                val uri = library.exportToGallery(timestampName("termica"), picture(s, quarter))
                reviewCapture?.let { library.linkGalleryUri(it, uri); main.post { reviewCapture = library.capture(it.id) } }
                main.post {
                    if (onUri != null) onUri(uri)
                    else message = "Salva na galeria (Pictures/ThermoCam)"
                }
            }.onFailure { main.post { message = "Não salvou na galeria: ${it.message}" } }
        }
        synchronized(lock) { lock.notifyAll() }
    }

    private fun renderCaptureBitmap(c: Capture): Bitmap? = if (c.kind == "pano") {
        runCatching { readPlane(c.panoramaFile) }.getOrNull()?.let { panoramaPicture(it, settings) }
    } else {
        process(c)?.first?.let { picture(it, quarter) }
    }

    fun exportCapturesToGallery(list: List<Capture>, onDone: () -> Unit = {}) {
        if (list.isEmpty()) return
        thread(name = "galeria") {
            var saved = 0
            for (c in list) {
                val bmp = renderCaptureBitmap(c) ?: continue
                runCatching {
                    val uri = library.exportToGallery(c.id, bmp)
                    library.linkGalleryUri(c, uri)
                    saved++
                }
            }
            main.post {
                message = when (saved) {
                    0 -> "Não consegui enviar para a galeria."
                    1 -> "Foto enviada para a galeria (Pictures/ThermoCam)"
                    else -> "$saved fotos enviadas para a galeria"
                }
                onDone()
            }
        }
    }

    fun shareCapture(c: Capture, onUri: (Uri) -> Unit) {
        val existing = c.info.optString("uri")
        if (existing.isNotEmpty()) { onUri(Uri.parse(existing)); return }
        thread(name = "compartilhar") {
            val bmp = renderCaptureBitmap(c)
            if (bmp == null) { main.post { message = "Captura danificada." }; return@thread }
            runCatching {
                val uri = library.exportToGallery(c.id, bmp)
                library.linkGalleryUri(c, uri)
                main.post { onUri(uri) }
            }.onFailure { main.post { message = "Não consegui compartilhar: ${it.message}" } }
        }
    }

    fun toggleRecording() {
        if (recordingSeconds >= 0) { stopRecording(); return }
        if (source != Source.LIVE) { message = "Grave com a câmera ao vivo."; return }
        recordingSeconds = 0
        tasks.add {
            try {
                val (w, h) = outputSize(quarter)
                recorder = Recorder(context, timestampName("video"), w, h)
            } catch (e: Exception) {
                main.post { recordingSeconds = -1; message = "Não consegui gravar: ${e.message}" }
            }
        }
    }

    private val autoStop = Runnable { stopRecording() }

    /** Gravação iniciada por alarme: para sozinha. */
    private fun recordFor(seconds: Int) {
        if (recordingSeconds >= 0 || source != Source.LIVE) return
        toggleRecording()
        main.postDelayed(autoStop, seconds * 1000L)
    }

    private fun stopRecording() {
        main.removeCallbacks(autoStop)
        if (recordingSeconds < 0) return
        recordingSeconds = -1
        tasks.add { finishRecording() }
        synchronized(lock) { lock.notifyAll() }
    }

    private fun finishRecording() {
        val r = recorder ?: return
        recorder = null
        val ok = r.finish()
        main.post { message = if (ok) "Vídeo salvo em Movies/ThermoCam" else "O vídeo não pôde ser salvo" }
    }

    fun toggleTimelapse() {
        timelapse = !timelapse
        lastTimelapse = 0
        message = if (timelapse) "Foto automática a cada ${settings.timelapseSeconds} s (com o app aberto)" else "Foto automática desligada"
    }

    fun clearTrend() {
        val old = synchronized(samples) { samples.toList().also { samples.clear() } }
        trend = emptyList()
        if (old.isNotEmpty()) offerUndo("Gráfico limpo") {
            trend = synchronized(samples) { samples.addAll(0, old); while (samples.size > 3600) samples.removeAt(0); samples.toList() }
        }
    }

    fun exportTrend() {
        val list = synchronized(samples) { samples.toList() }
        if (list.isEmpty()) { message = "Ainda não há dados no gráfico."; return }
        val names = list.flatMap { it.shapes.keys }.distinct()
        val csv = buildString {
            appendLine("segundos;maxima;minima;centro" + names.joinToString("") { ";$it" })
            for (s in list) appendLine("%.1f;%.2f;%.2f;%.2f".format((s.time - list[0].time) / 1000.0, s.max, s.min, s.center) +
                names.joinToString("") { n -> ";" + (s.shapes[n]?.let { "%.2f".format(it) } ?: "") })
        }
        export(timestampName("tendencia"), csv)
    }

    fun exportMatrix() {
        if (refuseStale()) return
        val s = scene ?: return
        val v = s.out.values
        val csv = buildString {
            for (y in 0 until v.h) appendLine((0 until v.w).joinToString(";") { x -> "%.2f".format(v.v[y * v.w + x]) })
        }
        export(timestampName(if (s.out.celsius) "temperaturas" else "brutos"), csv)
    }

    private fun export(name: String, csv: String) {
        message = runCatching { library.exportCsv(name, csv); "Planilha salva em Download/ThermoCam" }.getOrElse { "Não exportou: ${it.message}" }
    }

    // ---------------- vídeo radiométrico ----------------

    fun toggleRawVideo() {
        if (rawStatus != null) { stopRawVideo(); return }
        if (source != Source.LIVE) { message = "Grave com a câmera ao vivo."; return }
        if (library.freeSpace < 500_000_000) { message = "Pouco espaço livre no celular."; return }
        rawStatus = "0:00"
        tasks.add {
            val s = latest
            if (s == null) { main.post { rawStatus = null }; return@add }
            try {
                val id = timestampName("radiometrico")
                val c = library.save(id, s.frame, captureInfo(s, s.settings.env).put("kind", "video"), picture(s, quarter), false)
                val r = RawRecorder(c.videoFile, s.settings.rawFps)
                main.post { if (rawStatus == null) { thread { r.stop(); library.delete(c) } } else { rawId = id; raw = r } }
            } catch (e: Exception) {
                main.post { rawStatus = null; message = "Não consegui gravar: ${e.message}" }
            }
        }
        synchronized(lock) { lock.notifyAll() }
    }

    fun stopRawVideo() {
        rawStatus = null
        val r = raw ?: return
        raw = null
        r.stop()
        val c = library.capture(rawId)
        if (r.frames == 0) { library.delete(c); return }
        val seconds = ((System.currentTimeMillis() - r.started) / 1000).toInt()
        c.infoFile.writeText(JSONObject(c.info.toString()).put("seconds", seconds).put("frames", r.frames).toString())
        message = "Vídeo radiométrico na biblioteca: %d s, %d quadros, %.1f MB%s".format(seconds, r.frames, r.bytes / 1e6, if (r.failed) " (a gravação falhou no meio)" else "")
    }

    private fun startPlayback(c: Capture) {
        val v = runCatching { RawVideo(c.videoFile) }.getOrNull()?.takeIf { it.count > 0 } ?: run { message = "Não consegui abrir o vídeo."; return }
        video = v
        videoFrames = v.count; videoAt = 0
        still = v.frame(0)
        status = "Vídeo radiométrico"
        scanVideo(library.calibrationFor(c.info.optString("serial").ifEmpty { null }), environmentFromJson(c.info.optJSONObject("env")))
        poke()
    }

    private var videoCalibration: Calibration? = null
    private val rescan = Runnable { if (video != null) scanVideo(videoCalibration, activeEnvironment) }

    /** Em segundo plano: primeiro a faixa de cores (quadros espalhados), depois a máxima e a mínima de todos os quadros. */
    private fun scanVideo(calibration: Calibration?, env: Environment) {
        val v = video ?: return
        videoCalibration = calibration
        val mine = ++scan
        videoPeaks = null
        thread(name = "analise-do-video") {
            runCatching {
                val p = Pipeline().apply { radiometry = calibration?.let { Radiometry(it) } }
                var lo = Float.MAX_VALUE; var hi = -Float.MAX_VALUE
                for (k in 0 until 24) {
                    if (mine != scan) return@runCatching
                    val out = p.process(v.frame(k * (v.count - 1) / 23), plain, env, emptyList(), still = true)
                    if (!out.celsius) return@runCatching
                    lo = minOf(lo, out.scaleLo); hi = maxOf(hi, out.scaleHi)
                }
                main.post { if (mine == scan) { videoRange = lo to hi; poke() } }
                var top = 0 to -Float.MAX_VALUE; var bottom = 0 to Float.MAX_VALUE
                for (i in 0 until v.count) {
                    if (mine != scan) return@runCatching
                    val stats = p.process(v.frame(i), plain, env, emptyList(), still = true).frameStats
                    if (stats.max.value > top.second) top = i to stats.max.value
                    if (stats.min.value < bottom.second) bottom = i to stats.min.value
                }
                main.post { if (mine == scan) videoPeaks = top to bottom }
            }
        }
    }

    fun showPeak(i: Int) { pausePlayback(); seek(i) }

    private val plain = ImageOptions(superRes = SuperRes.OFF, contrast = Contrast.LINEAR, spatial = false, sharpen = 0f)

    private val step = object : Runnable {
        override fun run() {
            val v = video ?: return
            if (!playing) return
            if (videoAt >= v.count - 1) { playing = false; return }
            val next = videoAt + 1
            seek(next)
            val wait = if (next + 1 < v.count) (v.times[next + 1] - v.times[next]).coerceIn(20, 1000) else 20
            main.postDelayed(this, wait.toLong())
        }
    }

    fun seek(i: Int) {
        val v = video ?: return
        val at = i.coerceIn(0, v.count - 1)
        val frame = runCatching { v.frame(at) }.getOrNull() ?: run { playing = false; message = "Quadro danificado."; return }
        videoAt = at; still = frame; poke()
    }

    fun videoTime(i: Int) = video?.times?.getOrNull(i) ?: 0

    fun togglePlayback() {
        val v = video ?: return
        if (playing) pausePlayback() else { if (videoAt >= v.count - 1) seek(0); playing = true; main.post(step) }
    }

    private fun pausePlayback() { playing = false; main.removeCallbacks(step) }

    fun fixColors(on: Boolean) { videoFixed = on; fixedColors = on; poke() }

    private fun endPlayback() {
        pausePlayback()
        val v = video ?: return
        scan++; main.removeCallbacks(rescan)
        video = null; videoRange = null; videoFrames = 0; videoPeaks = null
        v.close()
    }

    fun exportVideoCsv() {
        val v = video ?: return
        val calibration = (reviewPipeline.radiometry ?: return).calibration
        val env = activeEnvironment
        val marks = shapes
        message = "Calculando o vídeo inteiro…"
        thread(name = "planilha-do-video") {
            val result = runCatching {
                val p = Pipeline().apply { radiometry = Radiometry(calibration) }
                val csv = buildString {
                    appendLine("segundos;maxima;minima;centro" + marks.joinToString("") { ";${it.label}" })
                    for (i in 0 until v.count) {
                        val out = p.process(v.frame(i), plain, env, marks, still = true)
                        appendLine("%.2f;%.2f;%.2f;%.2f".format(v.times[i] / 1000.0, out.frameStats.max.value, out.frameStats.min.value, centerPatch(out.values)) +
                            out.shapes.joinToString("") { ";%.2f".format(representative(it)) })
                    }
                }
                library.exportCsv(timestampName("video-temperaturas"), csv)
            }
            main.post { message = result.fold({ "Planilha salva em Download/ThermoCam" }, { "Não exportou: o vídeo foi fechado ou está danificado." }) }
        }
    }

    // ---------------- captura automática ----------------

    fun toggleRecords() {
        if (records != null) { stopRecords(); return }
        if (!settings.recordHigh && !settings.recordLow) { message = "Escolha máxima, mínima ou as duas."; return }
        if (settings.recordInShapes && shapes.isEmpty()) { message = "Marque pelo menos um ponto ou área primeiro."; return }
        recordShots = 0
        recordStatus = "esperando a leitura firmar"
        records = RecordHunt(settings.recordHigh, settings.recordLow)
    }

    fun stopRecords() { records = null; recordStatus = null }

    fun armRange(on: Boolean) {
        tasks.add { rangeHold.reset(); rangeKey = null }
        rangeShot = on; wantsRange = on
        if (on) message = "Vou tirar uma foto quando a faixa aparecer."
    }

    private fun hunt(s: Scene, env: Environment, now: Long) {
        val out = s.out
        if (!out.celsius || out.difference || calibrating != null) return
        val cfg = s.settings
        fun show(v: Float) = formatValue(v, true, false, cfg.unit)
        records?.let { r ->
            // mudar material ou distância muda os números: não é um recorde de verdade
            if (env != recordEnv) { recordEnv = env; r.restart() }
            val (hi, lo) = if (cfg.recordInShapes) {
                if (out.shapes.isEmpty()) return@let
                out.shapes.maxOf { it.second.max.value } to out.shapes.minOf { it.second.min.value }
            } else {
                out.frameStats.max.value to out.frameStats.min.value
            }
            val found = r.update(hi, lo, now, cfg.recordStep) ?: return@let
            val title = when (found) {
                Record.FIRST -> "Início " + show(if (cfg.recordHigh) hi else lo)
                Record.HIGH -> "Recorde máx. " + show(hi)
                Record.LOW -> "Recorde mín. " + show(lo)
            }
            saveNow(s, true, title)
            recordShots++
            val full = recordShots >= 50
            val text = listOfNotNull(if (cfg.recordHigh) "máx " + show(r.best!!) else null, if (cfg.recordLow) "mín " + show(r.worst!!) else null)
                .joinToString(" · ") + " · $recordShots " + if (recordShots == 1) "foto" else "fotos"
            main.post {
                if (records !== r) return@post
                if (full) { stopRecords(); message = "Captura de recordes parou em 50 fotos." }
                else { recordStatus = text; message = "Foto: $title" }
            }
        }
        if (wantsRange) {
            val o = cfg.image
            if (o.isoMode == IsoMode.OFF) { wantsRange = false; main.post { rangeShot = false }; return }
            val key = Triple(o.isoMode, o.isoLo, o.isoHi)
            if (key != rangeKey) { rangeKey = key; rangeHold.reset() }
            val held = rangeHold.floor(pixelsInRange(out.values, o).toFloat(), now) ?: return
            if (held >= RANGE_PIXELS) {
                wantsRange = false
                saveNow(s, true, "Faixa apareceu")
                main.post { rangeShot = false; message = "A faixa apareceu: foto salva na biblioteca." }
            }
        }
    }

    // ---------------- panorama ----------------

    fun startPanorama() {
        if (source != Source.LIVE) { message = "Faça o panorama com a câmera ao vivo."; return }
        panoramaStatus = "Panorama: segure firme um instante"
        panoramaFrame = null
        panorama = Panorama()
    }

    fun cancelPanorama() { panorama = null; panoramaStatus = null }

    fun finishPanorama() {
        val p = panorama ?: return
        panorama = null
        panoramaStatus = null
        tasks.add {
            val s = latest
            val first = panoramaFrame
            if (p.count < 2 || s == null || first == null) { main.post { message = "Panorama descartado: só havia uma imagem." }; return@add }
            runCatching {
                val plane = turned(p.render(), quarter, s.settings.mirror)
                val id = timestampName("panorama")
                val valid = plane.v.filter { !it.isNaN() }
                val info = captureInfo(s, s.settings.env).put("kind", "pano").put("shapes", shapesToJson(emptyList()))
                    .put("max", valid.max().toDouble()).put("min", valid.min().toDouble()).put("images", p.count)
                writePlane(library.capture(id).panoramaFile, plane)
                library.save(id, first, info, panoramaPicture(plane, s.settings), s.settings.saveToGallery)
            }.fold({ main.post { message = "Panorama salvo na biblioteca" } }, { e -> main.post { message = "Não salvou o panorama: ${e.message}" } })
        }
        synchronized(lock) { lock.notifyAll() }
    }

    private fun feedPanorama(s: Scene, now: Long) {
        val p = panorama ?: return
        if (now - lastPanorama < 300 || !s.out.celsius || s.out.difference) return
        lastPanorama = now
        val result = p.add(s.out.values.copy())
        if (result == PanoStep.FIRST) panoramaFrame = s.frame.copyOf()
        val count = p.count
        val text = when (result) {
            PanoStep.FIRST, PanoStep.ADDED, PanoStep.WAITING -> "Panorama: $count ${if (count == 1) "imagem" else "imagens"}. Mova devagar, sem girar o celular."
            PanoStep.LOST -> "Panorama: não reconheci a cena. Volte um pouco, ou há poucos contornos aqui."
            PanoStep.FULL -> "Panorama: chegou ao tamanho máximo. Toque em Concluir."
        }
        main.post { if (panorama === p) panoramaStatus = text }
    }

    // ---------------- relatórios e comparação ----------------

    /** Reprocessa uma captura guardada, sem mexer no que está na tela. Chamar fora da thread da tela. */
    fun process(c: Capture, change: (ImageOptions) -> ImageOptions = { it }): Pair<Scene, Environment>? = runCatching {
        val frame = c.frameFile.readBytes().also { require(it.size == FRAME_BYTES) }
        val env = environmentFromJson(c.info.optJSONObject("env"))
        val base = settings
        val options = change(base.image.copy(liveMode = LiveMode.NORMAL, isolateAreas = false))
        val p = Pipeline().apply { radiometry = library.calibrationFor(c.info.optString("serial").ifEmpty { null })?.let { Radiometry(it) } }
        val marks = shapesFromJson(c.info.optJSONArray("shapes"))
        val out = p.process(frame, options, env, marks, still = true)
        val bitmap = Bitmap.createBitmap(out.pixels, out.width, out.height, Bitmap.Config.ARGB_8888)
        Scene(out, bitmap, base.copy(image = options, fusion = Fusion.OFF), marks, null, frame) to env
    }.getOrNull()

    private fun report(s: Scene, env: Environment, title: String, note: String, taken: Long, q: Int, painter: Renderer) {
        val (w, h) = outputSize(q)
        val clean = Scene(s.out, s.bitmap, s.settings.copy(fusion = Fusion.OFF), s.shapes, null, s.frame)
        val picture = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { painter.compose(Canvas(it), w.toFloat(), h.toFloat(), clean, q, "ThermoCam") }
        val result = runCatching { library.exportReport(timestampName("relatorio")) { writeReport(it, clean, picture, env, title, note, taken) } }
        main.post { message = result.fold({ "Relatório salvo em Download/ThermoCam" }, { "Não consegui gerar o PDF: ${it.message}" }) }
    }

    fun reportScreen(title: String, note: String) {
        if (refuseStale()) return
        tasks.add { latest?.let { report(it, if (reviewing) reviewEnv ?: it.settings.env else it.settings.env, title, note, System.currentTimeMillis(), quarter, renderer) } }
        synchronized(lock) { lock.notifyAll() }
    }

    fun reportCapture(c: Capture) {
        message = "Gerando o relatório…"
        val q = quarter
        thread(name = "relatorio") {
            val done = process(c) ?: return@thread run { main.post { message = "Captura danificada." } }
            report(done.first, done.second, c.title, c.info.optString("note"), c.time, q, Renderer(context.resources.displayMetrics.density))
        }
    }

    // ---------------- processamento ----------------

    private fun loop() {
        var lastStill: ByteArray? = null
        while (active) {
            synchronized(lock) { if (active && pending.get() == null && !dirty && tasks.isEmpty()) lock.wait(200) }
            while (true) (tasks.poll() ?: break).invoke()
            if (!active) break
            val changed: Boolean
            synchronized(lock) { changed = dirty; dirty = false }
            val born = generation
            val frozen = still
            val live = pending.getAndSet(null)
            val settingsNow = current
            // com a imagem parada, a sobreposição continua se mexendo
            val animate = frozen != null && settingsNow.fusion != Fusion.OFF
            val frame = if (frozen != null) { if (changed || frozen !== lastStill || animate) frozen else null } else live
            lastStill = frozen
            if (frame == null) { if (animate) Thread.sleep(40); continue }
            try {
                val review = reviewing
                var env = if (review) reviewEnv ?: settingsNow.env else settingsNow.env
                calibrating?.let { if (!review) env = env.copy(emissivity = it, distanceM = 0.3) }
                var image = settingsNow.image
                val range = videoRange
                if (review && range != null && fixedColors && image.scaleMode == ScaleMode.AUTO)
                    image = image.copy(scaleMode = ScaleMode.MANUAL, manualLo = range.first, manualHi = range.second)
                val out = (if (review) reviewPipeline else pipeline).process(frame, image, env, currentShapes, frozen != null)
                turn = (turn + 1) % pool.size
                var bitmap = pool[turn]
                if (bitmap == null || bitmap.width != out.width || bitmap.height != out.height) {
                    bitmap = Bitmap.createBitmap(out.width, out.height, Bitmap.Config.ARGB_8888); pool[turn] = bitmap
                }
                bitmap.setPixels(out.pixels, 0, out.width, 0, 0, out.width, out.height)
                val s = Scene(out, bitmap, settingsNow, currentShapes, visible.latest, frame)
                if (born != generation) continue
                latest = s
                if (frozen == null) { liveEffects(s); if (!review) hunt(s, env, System.currentTimeMillis()) }
                if (posting.compareAndSet(false, true)) main.post { if (born == generation) scene = s; posting.set(false) }
                if (animate) Thread.sleep(40)
            } catch (e: Exception) {
                android.util.Log.e("ThermoCam", "falha no processamento", e)
                main.post { message = "Falha no processamento: ${e.message}" }
                Thread.sleep(300)
            }
        }
        finishRecording()
    }

    private fun liveEffects(s: Scene) {
        val now = System.currentTimeMillis()
        frames++
        if (now - since >= 1000) {
            val rate = frames * 1000f / (now - since)
            frames = 0; since = now
            main.post { fps = rate; if (source == Source.LIVE) status = "Ao vivo" }
        }
        recorder?.let { r ->
            runCatching { r.frame { c -> renderer.compose(c, r.width.toFloat(), r.height.toFloat(), s, if (r.width < r.height) 1 or (quarter and 2) else quarter and 2, footer(s)) } }
                .onFailure { finishRecording(); main.post { recordingSeconds = -1 } }
            val seconds = ((now - r.started) / 1000).toInt()
            main.post { if (recordingSeconds >= 0) recordingSeconds = seconds }
        }
        raw?.let { r ->
            val seconds = ((now - r.started) / 1000).toInt()
            val text = "%d:%02d · %.1f MB".format(seconds / 60, seconds % 60, r.bytes / 1e6)
            val full = seconds >= 600 || r.failed || library.freeSpace < 300_000_000
            main.post { if (raw === r) { if (full) stopRawVideo() else rawStatus = text } }
        }
        feedPanorama(s, now)
        val out = s.out
        if (now - lastSample >= 500) {
            lastSample = now
            val sample = Sample(now, out.frameStats.max.value, out.frameStats.min.value,
                out.values.v[(SENSOR_H / 2) * SENSOR_W + SENSOR_W / 2],
                out.shapes.associate { (shape, st) -> shape.label to (if (shape.isArea) st.average else st.max.value) })
            val copy = synchronized(samples) { samples.add(sample); while (samples.size > 3600) samples.removeAt(0); samples.toList() }
            main.post { trend = copy }
        }
        if (calibrating != null) {
            if (out.celsius && !out.difference && s.settings.image.liveMode == LiveMode.NORMAL) {
                centerWindow.addLast(now to centerPatch(out.values))
                while (now - centerWindow.first().first > 2000) centerWindow.removeFirst()
                val values = centerWindow.map { it.second }
                val full = now - centerWindow.first().first > 1500
                val reading = values.average().toFloat() to (full && values.max() - values.min() < 0.4f)
                main.post { if (calibrating != null) centerReading = reading }
            } else main.post { centerReading = null }
        }
        tone?.feed((centerPatch(out.values) - out.scaleLo) / maxOf(out.scaleHi - out.scaleLo, 0.01f))
        val cfg = s.settings
        val usable = out.celsius && !out.difference && calibrating == null
        val high = usable && cfg.alarmHigh && out.frameStats.max.value >= cfg.alarmHighC
        val low = usable && cfg.alarmLow && out.frameStats.min.value <= cfg.alarmLowC
        val marked = if (usable) shapeAlarm(out.shapes) else null
        val delta = if (usable && cfg.alarmDelta && out.shapes.size >= 2) representative(out.shapes[0]) - representative(out.shapes[1]) else null
        fun show(v: Float) = formatValue(v, true, false, cfg.unit)
        val text = when {
            marked != null -> "${marked.shape.title} " + (if (marked.high) "acima de " else "abaixo de ") + show(marked.limit) + ": " + show(marked.value)
            delta != null && kotlin.math.abs(delta) >= cfg.alarmDeltaC ->
                "Diferença ${out.shapes[0].first.title} − ${out.shapes[1].first.title}: " + formatValue(delta, true, true, cfg.unit)
            high -> "Acima de " + show(cfg.alarmHighC) + ": " + show(out.frameStats.max.value)
            low -> "Abaixo de " + show(cfg.alarmLowC) + ": " + show(out.frameStats.min.value)
            else -> null
        }
        main.post { alarm = text }
        if (text != null && now - lastAlarm > 1500) {
            lastAlarm = now
            if (cfg.alarmVibrate) runCatching { (context.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator).vibrate(VibrationEffect.createOneShot(250, VibrationEffect.DEFAULT_AMPLITUDE)) }
            if (cfg.alarmSound) runCatching {
                val beep = ToneGenerator(AudioManager.STREAM_NOTIFICATION, 80)
                beep.startTone(ToneGenerator.TONE_PROP_BEEP2, 250)
                main.postDelayed({ beep.release() }, 600)
            }
        }
        if (edge.update(text != null, now)) when (cfg.alarmAction) {
            AlarmAction.NOTHING -> {}
            AlarmAction.PHOTO -> { saveNow(s, true); main.post { message = "Foto do alarme salva" } }
            AlarmAction.VIDEO -> main.post { recordFor(cfg.alarmVideoSeconds) }
        }
        if (timelapse && now - lastTimelapse >= cfg.timelapseSeconds * 1000L) { lastTimelapse = now; saveNow(s, true) }
    }
}
