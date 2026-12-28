package dev.thermocam.app

import android.content.Context
import dev.thermocam.app.core.*
import org.json.JSONArray
import org.json.JSONObject

enum class TempUnit(val symbol: String) { CELSIUS("°C"), FAHRENHEIT("°F"), KELVIN("K"), RANKINE("°R") }
enum class Fusion { OFF, DETAIL, EDGES, BLEND, SPLIT }
enum class AlarmAction(val label: String) { NOTHING("Só avisar"), PHOTO("Tirar foto"), VIDEO("Gravar vídeo") }
enum class ScalePosition(val label: String) { BOTTOM("Embaixo"), LEFT("Esquerda"), RIGHT("Direita") }

data class Settings(
    val image: ImageOptions = ImageOptions(),
    val env: Environment = Environment(),
    val unit: TempUnit = TempUnit.CELSIUS,
    val rotation: Int = 1,
    val mirror: Boolean = false,
    val smooth: Boolean = true,
    val showHot: Boolean = true,
    val showCold: Boolean = true,
    val showCenter: Boolean = true,
    val alarmHigh: Boolean = false,
    val alarmHighC: Float = 60f,
    val alarmLow: Boolean = false,
    val alarmLowC: Float = 5f,
    val alarmSound: Boolean = true,
    val alarmVibrate: Boolean = true,
    val fusion: Fusion = Fusion.OFF,
    val fusionStrength: Float = 0.6f,
    val split: Float = 0.5f,
    val frontCamera: Boolean = false,
    val alignment: Alignment = Alignment(),
    /** lente traseira usada na fusão (chave de [Lens]); null = a principal */
    val lens: String? = null,
    /** alinhamento de cada lente que já foi usada, para voltar a ela sem refazer */
    val lensAlignments: Map<String, Alignment> = emptyMap(),
    val timelapseSeconds: Int = 10,
    val saveToGallery: Boolean = true,
    val scalePosition: ScalePosition = ScalePosition.BOTTOM,
    /** ar do cômodo, lido num higrômetro; null = ainda não informado */
    val roomTempC: Float? = null,
    val roomHumidity: Int? = null,
    val volumeShutter: Boolean = true,
    /** quadros por segundo do vídeo radiométrico */
    val rawFps: Int = 8,
    /** captura automática de recordes: o que acompanhar e quanto precisa superar */
    val recordHigh: Boolean = true,
    val recordLow: Boolean = false,
    val recordStep: Float = 1f,
    val recordInShapes: Boolean = false,
    val alarmDelta: Boolean = false,
    val alarmDeltaC: Float = 10f,
    val alarmAction: AlarmAction = AlarmAction.NOTHING,
    val alarmVideoSeconds: Int = 15,
    /** calibração automática da câmera, reaplicada a cada conexão; null = nunca escolhida, não envia nada */
    val autoCalibration: Boolean? = null,
)

/** Restauros por aba. Cada um mexe só no que a aba mostra e não toca em medições, alinhamento nem na câmera. */
fun ImageOptions.imageTabDefaults(): ImageOptions {
    val d = ImageOptions()
    return copy(palette = if (liveMode == LiveMode.DIFFERENCE) palette else d.palette, invert = d.invert, contrast = d.contrast,
        detail = d.detail, brightness = d.brightness, gamma = d.gamma, temporal = d.temporal, spatial = d.spatial,
        destripe = d.destripe, sharpen = d.sharpen, superRes = d.superRes, factor = d.factor, bands = d.bands)
}

fun ImageOptions.scaleTabDefaults(): ImageOptions {
    val d = ImageOptions()
    return copy(scaleMode = d.scaleMode, manualLo = d.manualLo, manualHi = d.manualHi, aroundSpan = d.aroundSpan,
        minSpan = d.minSpan, clipPercent = d.clipPercent)
}

fun ImageOptions.rangeTabDefaults(): ImageOptions {
    val d = ImageOptions()
    return copy(isoMode = d.isoMode, isoStyle = d.isoStyle, isoLo = d.isoLo, isoHi = d.isoHi, isoColor = d.isoColor, isolateAreas = d.isolateAreas)
}

/** Fusão: modo e intensidade. O alinhamento tem o botão "Zerar" próprio, para não perder um encaixe trabalhoso. */
fun Settings.fusionTabDefaults(): Settings = Settings().let { copy(fusion = it.fusion, fusionStrength = it.fusionStrength, split = it.split) }

/** Formata uma leitura na unidade escolhida. */
fun Output.measureText(v: Float, unit: TempUnit, withUnit: Boolean = true) =
    formatValue(v, celsius, difference, unit, withUnit) + if (perSecond) "/s" else ""

fun formatValue(v: Float, celsius: Boolean, difference: Boolean, unit: TempUnit, withUnit: Boolean = true): String {
    if (!celsius) return (if (difference && v > 0) "+" else "") + "%.0f".format(v)
    val x = if (difference) { if (unit == TempUnit.FAHRENHEIT || unit == TempUnit.RANKINE) v * 1.8f else v } else when (unit) {
        TempUnit.CELSIUS -> v
        TempUnit.FAHRENHEIT -> v * 1.8f + 32f
        TempUnit.KELVIN -> v + 273.15f
        TempUnit.RANKINE -> (v + 273.15f) * 1.8f
    }
    val suffix = if (!withUnit) "°" else if (difference && unit == TempUnit.CELSIUS) " °C" else " " + unit.symbol
    return (if (difference && x > 0) "+" else "") + "%.1f".format(x) + suffix
}

fun shapesToJson(shapes: List<Shape>) = JSONArray().apply {
    for (s in shapes) put(JSONObject().put("id", s.id).put("kind", s.kind.name).put("name", s.name).putOpt("above", s.above?.toDouble()).putOpt("below", s.below?.toDouble()).put("points", JSONArray().apply {
        for (p in s.points) { put(p.x.toDouble()); put(p.y.toDouble()) }
    }))
}

fun shapesFromJson(a: JSONArray?): List<Shape> = if (a == null) emptyList() else (0 until a.length()).mapNotNull { i ->
    runCatching {
        val o = a.getJSONObject(i)
        val p = o.getJSONArray("points")
        Shape(o.getInt("id"), ShapeKind.valueOf(o.getString("kind")),
            (0 until p.length() / 2).map { Pt(p.getDouble(it * 2).toFloat(), p.getDouble(it * 2 + 1).toFloat()) },
            o.optString("name"),
            if (o.has("above")) o.getDouble("above").toFloat() else null, if (o.has("below")) o.getDouble("below").toFloat() else null)
    }.getOrNull()
}

private inline fun <reified T : Enum<T>> JSONObject.pick(key: String, fallback: T): T =
    enumValues<T>().firstOrNull { it.name == optString(key) } ?: fallback

private fun JSONObject.f(key: String, fallback: Float) = optDouble(key, fallback.toDouble()).toFloat()

fun Environment.toJson(): JSONObject = JSONObject()
    .put("emissivity", emissivity).put("distance", distanceM).put("reflected", reflectedC)
    .put("ambient", ambientC ?: JSONObject.NULL).put("humidity", humidity).put("gain", gain).put("offset", offsetC)

fun environmentFromJson(o: JSONObject?): Environment {
    val d = Environment()
    if (o == null) return d
    return Environment(
        o.optDouble("emissivity", d.emissivity), o.optDouble("distance", d.distanceM), o.optDouble("reflected", d.reflectedC),
        if (o.isNull("ambient")) null else o.optDouble("ambient"), o.optInt("humidity", d.humidity),
        o.optDouble("gain", d.gain), o.optDouble("offset", d.offsetC),
    )
}

fun Settings.toJson(): JSONObject {
    val i = image
    return JSONObject()
        .put("image", JSONObject()
            .put("palette", i.palette).put("invert", i.invert).put("contrast", i.contrast.name).put("detail", i.detail.toDouble())
            .put("brightness", i.brightness.toDouble()).put("gamma", i.gamma.toDouble()).put("temporal", i.temporal)
            .put("spatial", i.spatial).put("destripe", i.destripe).put("sharpen", i.sharpen.toDouble())
            .put("superRes", i.superRes.name).put("factor", i.factor).put("scaleMode", i.scaleMode.name)
            .put("manualLo", i.manualLo.toDouble()).put("manualHi", i.manualHi.toDouble()).put("minSpan", i.minSpan.toDouble())
            .put("clipPercent", i.clipPercent.toDouble()).put("isoMode", i.isoMode.name).put("isoStyle", i.isoStyle.name)
            .put("isoLo", i.isoLo.toDouble()).put("isoHi", i.isoHi.toDouble()).put("isoColor", i.isoColor)
            .put("isolate", i.isolateAreas).put("around", i.aroundSpan.toDouble()).put("bands", i.bands).put("hotSpots", i.hotSpots).put("hotSpotDelta", i.hotSpotDelta.toDouble()).put("flowSpan", i.flowSpan.toDouble()))
        .put("env", env.toJson())
        .put("unit", unit.name).put("rotation", rotation).put("mirror", mirror).put("smooth", smooth)
        .put("showHot", showHot).put("showCold", showCold).put("showCenter", showCenter)
        .put("alarmHigh", alarmHigh).put("alarmHighC", alarmHighC.toDouble()).put("alarmLow", alarmLow)
        .put("alarmLowC", alarmLowC.toDouble()).put("alarmSound", alarmSound).put("alarmVibrate", alarmVibrate)
        .put("fusionStrength", fusionStrength.toDouble()).put("split", split.toDouble()).put("front", frontCamera)
        .put("align", JSONObject().put("quarter", alignment.quarter).put("mirror", alignment.mirror)
            .put("scale", alignment.scale.toDouble()).put("dx", alignment.dx.toDouble()).put("dy", alignment.dy.toDouble()))
        .put("lens", lens ?: JSONObject.NULL)
        .put("lensAlign", JSONObject().apply { for ((k, v) in lensAlignments) put(k, JSONObject().put("quarter", v.quarter).put("mirror", v.mirror)
            .put("scale", v.scale.toDouble()).put("dx", v.dx.toDouble()).put("dy", v.dy.toDouble())) })
        .put("roomTemp", roomTempC?.toDouble() ?: JSONObject.NULL).put("roomHumidity", roomHumidity ?: JSONObject.NULL)
        .put("volumeShutter", volumeShutter).put("rawFps", rawFps).put("recordHigh", recordHigh).put("recordLow", recordLow).put("recordStep", recordStep.toDouble()).put("recordInShapes", recordInShapes)
        .put("alarmDelta", alarmDelta).put("alarmDeltaC", alarmDeltaC.toDouble()).put("alarmAction", alarmAction.name).put("alarmVideo", alarmVideoSeconds)
        .put("autoCalibration", autoCalibration ?: JSONObject.NULL)
        .put("timelapse", timelapseSeconds).put("gallery", saveToGallery).put("scalePosition", scalePosition.name)
}

fun settingsFromJson(o: JSONObject): Settings {
    val d = Settings()
    val di = d.image
    val i = o.optJSONObject("image") ?: JSONObject()
    val a = o.optJSONObject("align") ?: JSONObject()
    return Settings(
        image = ImageOptions(
            palette = i.optInt("palette", di.palette), invert = i.optBoolean("invert"), contrast = i.pick("contrast", di.contrast),
            detail = i.f("detail", di.detail), brightness = i.f("brightness", di.brightness), gamma = i.f("gamma", di.gamma),
            temporal = i.optInt("temporal", di.temporal), spatial = i.optBoolean("spatial", di.spatial),
            destripe = i.optBoolean("destripe", di.destripe), sharpen = i.f("sharpen", di.sharpen),
            superRes = i.pick("superRes", di.superRes), factor = i.optInt("factor", di.factor),
            scaleMode = i.pick("scaleMode", di.scaleMode), manualLo = i.f("manualLo", di.manualLo), manualHi = i.f("manualHi", di.manualHi),
            minSpan = i.f("minSpan", di.minSpan), clipPercent = i.f("clipPercent", i.f("clip", di.clipPercent).takeUnless { it == 0.5f } ?: di.clipPercent), isoMode = i.pick("isoMode", di.isoMode),
            isoStyle = i.pick("isoStyle", di.isoStyle), isoLo = i.f("isoLo", di.isoLo), isoHi = i.f("isoHi", di.isoHi),
            isoColor = i.optInt("isoColor", di.isoColor), isolateAreas = i.optBoolean("isolate"), aroundSpan = i.f("around", di.aroundSpan), bands = i.optInt("bands", di.bands),
            hotSpots = i.optBoolean("hotSpots"), hotSpotDelta = i.f("hotSpotDelta", di.hotSpotDelta), flowSpan = i.f("flowSpan", di.flowSpan),
        ),
        env = environmentFromJson(o.optJSONObject("env")),
        unit = o.pick("unit", d.unit), rotation = o.optInt("rotation", d.rotation), mirror = o.optBoolean("mirror"),
        smooth = o.optBoolean("smooth", true), showHot = o.optBoolean("showHot", true), showCold = o.optBoolean("showCold", true),
        showCenter = o.optBoolean("showCenter", true), alarmHigh = o.optBoolean("alarmHigh"), alarmHighC = o.f("alarmHighC", d.alarmHighC),
        alarmLow = o.optBoolean("alarmLow"), alarmLowC = o.f("alarmLowC", d.alarmLowC), alarmSound = o.optBoolean("alarmSound", true),
        alarmVibrate = o.optBoolean("alarmVibrate", true),
        // a fusão sempre começa desligada, para a câmera do celular não abrir sozinha
        fusion = Fusion.OFF, fusionStrength = o.f("fusionStrength", d.fusionStrength), split = o.f("split", d.split),
        frontCamera = o.optBoolean("front"),
        alignment = Alignment(a.optInt("quarter", d.alignment.quarter), a.optBoolean("mirror"),
            a.f("scale", d.alignment.scale), a.f("dx", 0f), a.f("dy", 0f)),
        autoCalibration = if (o.isNull("autoCalibration")) null else o.optBoolean("autoCalibration"),
        lens = if (o.isNull("lens")) null else o.optString("lens"),
        lensAlignments = o.optJSONObject("lensAlign")?.let { m ->
            m.keys().asSequence().mapNotNull { k -> runCatching {
                val x = m.getJSONObject(k)
                k to Alignment(x.optInt("quarter"), x.optBoolean("mirror"), x.f("scale", d.alignment.scale), x.f("dx", 0f), x.f("dy", 0f))
            }.getOrNull() }.toMap()
        } ?: emptyMap(),
        timelapseSeconds = o.optInt("timelapse", d.timelapseSeconds), saveToGallery = o.optBoolean("gallery", true),
        scalePosition = o.pick("scalePosition", d.scalePosition),
        roomTempC = if (o.isNull("roomTemp")) null else o.optDouble("roomTemp").toFloat(),
        roomHumidity = if (o.isNull("roomHumidity")) null else o.optInt("roomHumidity"),
        volumeShutter = o.optBoolean("volumeShutter", true), rawFps = o.optInt("rawFps", d.rawFps), recordHigh = o.optBoolean("recordHigh", d.recordHigh), recordLow = o.optBoolean("recordLow"), recordStep = o.f("recordStep", d.recordStep), recordInShapes = o.optBoolean("recordInShapes"),
        alarmDelta = o.optBoolean("alarmDelta"), alarmDeltaC = o.f("alarmDeltaC", d.alarmDeltaC),
        alarmAction = o.pick("alarmAction", d.alarmAction), alarmVideoSeconds = o.optInt("alarmVideo", d.alarmVideoSeconds),
    )
}

class SettingsStore(context: Context) {
    private val prefs = context.getSharedPreferences("thermocam", Context.MODE_PRIVATE)
    fun load(): Settings = runCatching { atLaunch(settingsFromJson(JSONObject(prefs.getString("settings", "{}")!!))) }.getOrElse { Settings() }
    fun loadShapes(): List<Shape> = runCatching { shapesFromJson(JSONArray(prefs.getString("shapes", "[]"))) }.getOrElse { emptyList() }
    fun save(s: Settings, shapes: List<Shape>) =
        prefs.edit().putString("settings", s.toJson().toString()).putString("shapes", shapesToJson(shapes).toString()).apply()
}

/** Ao abrir o app a escala vem automática: os limites travados só valem na sessão em que foram travados. */
fun atLaunch(s: Settings) =
    if (s.image.scaleMode == ScaleMode.LOCKED) s.copy(image = s.image.copy(scaleMode = ScaleMode.AUTO)) else s

/** Um cenário não guarda a trava, então ela vira escala manual com os limites [lo] e [hi] da tela. */
fun settingsToSave(s: Settings, lo: Float?, hi: Float?) = when {
    s.image.scaleMode != ScaleMode.LOCKED -> s
    lo == null || hi == null -> atLaunch(s)
    else -> s.copy(image = s.image.copy(scaleMode = ScaleMode.MANUAL, manualLo = lo, manualHi = hi))
}

/** "Meus modos": combinações salvas pela pessoa. Ficam fora dos ajustes, então restaurar o padrão não apaga. */
class UserMode(val name: String, val settings: Settings)

fun applyMode(current: Settings, mode: Settings) = current.copy(
    image = mode.image.copy(liveMode = current.image.liveMode),
    env = current.env.copy(emissivity = mode.env.emissivity, distanceM = mode.env.distanceM, reflectedC = mode.env.reflectedC),
    alarmHigh = mode.alarmHigh, alarmHighC = mode.alarmHighC, alarmLow = mode.alarmLow, alarmLowC = mode.alarmLowC,
)

class ModeStore(context: Context) {
    private val prefs = context.getSharedPreferences("thermocam-modos", Context.MODE_PRIVATE)
    fun load(): List<UserMode> = runCatching {
        val a = JSONArray(prefs.getString("modos", "[]"))
        (0 until a.length()).map { a.getJSONObject(it).let { o -> UserMode(o.getString("name"), settingsFromJson(o.getJSONObject("settings"))) } }
    }.getOrElse { emptyList() }
    fun save(list: List<UserMode>) = prefs.edit().putString("modos",
        JSONArray().apply { for (m in list) put(JSONObject().put("name", m.name).put("settings", m.settings.toJson())) }.toString()).apply()
}
