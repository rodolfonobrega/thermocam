package dev.thermocam.app

import dev.thermocam.app.core.Contrast
import dev.thermocam.app.core.ImageOptions
import dev.thermocam.app.core.PALETTES
import dev.thermocam.app.core.ScaleMode
import dev.thermocam.app.core.SuperRes
import java.util.Locale

private fun g(v: Float) = String.format(Locale("pt", "BR"), "%.1f", v).removeSuffix(",0")

/**
 * O que um cenário mudou, em palavras, comparando antes e depois. Só cita o que realmente mudou, então o
 * texto nunca diz uma coisa que o cenário não fez. O que não está na lista aparece como "outros ajustes".
 */
fun describeChanges(before: Settings, after: Settings): List<String> {
    val a = before.image
    val b = after.image
    val out = ArrayList<String>()
    if (a.palette != b.palette) out += "paleta ${PALETTES.getOrNull(b.palette)?.name ?: b.palette}"
    if (a.contrast != b.contrast) out += "contraste " + when (b.contrast) { Contrast.LINEAR -> "linear"; Contrast.EQUALIZE -> "equalizado"; Contrast.DETAIL -> "com realce de detalhes" }
    if (a.scaleMode != b.scaleMode || (b.scaleMode == ScaleMode.MANUAL && (a.manualLo != b.manualLo || a.manualHi != b.manualHi)))
        out += "escala " + when (b.scaleMode) {
            ScaleMode.AUTO -> "automática"; ScaleMode.LOCKED -> "fixa"; ScaleMode.AREAS -> "automática pelas áreas"; ScaleMode.AROUND -> "automática pelo centro"
            ScaleMode.MANUAL -> "fixa de ${g(b.manualLo)} a ${g(b.manualHi)} °C"
        }
    if (a.minSpan != b.minSpan) out += "faixa mínima da escala ${g(b.minSpan)} °C"
    if (a.hotSpots != b.hotSpots || (b.hotSpots && a.hotSpotDelta != b.hotSpotDelta))
        out += if (b.hotSpots) "pontos quentes ligados (Δ mínimo ${g(b.hotSpotDelta)} °C)" else "pontos quentes desligados"
    if (a.temporal != b.temporal) out += "suavização no tempo ${b.temporal}"
    if (a.detail != b.detail) out += "detalhe ${(b.detail * 100).toInt()}%"
    if (a.superRes != b.superRes) out += "super-resolução " + when (b.superRes) { SuperRes.OFF -> "desligada"; SuperRes.BICUBIC -> "suave"; SuperRes.LANCZOS -> "nítida"; SuperRes.MULTIFRAME -> "com vários quadros" }
    if (before.env.emissivity != after.env.emissivity) out += "emissividade ${String.format(Locale("pt", "BR"), "%.2f", after.env.emissivity)}"
    if (before.env.distanceM != after.env.distanceM) out += "distância ${g(after.env.distanceM.toFloat())} m"
    if (before.alarmHigh != after.alarmHigh || (after.alarmHigh && before.alarmHighC != after.alarmHighC))
        out += if (after.alarmHigh) "alarme acima de ${g(after.alarmHighC)} °C" else "alarme de máxima desligado"
    if (before.alarmLow != after.alarmLow || (after.alarmLow && before.alarmLowC != after.alarmLowC))
        out += if (after.alarmLow) "alarme abaixo de ${g(after.alarmLowC)} °C" else "alarme de mínima desligado"
    // o que sobrou diferente na imagem e não foi citado acima
    val explained: ImageOptions = a.copy(palette = b.palette, contrast = b.contrast, scaleMode = b.scaleMode, manualLo = b.manualLo, manualHi = b.manualHi,
        minSpan = b.minSpan, hotSpots = b.hotSpots, hotSpotDelta = b.hotSpotDelta, temporal = b.temporal, detail = b.detail, superRes = b.superRes)
    if (explained != b) out += "outros ajustes de imagem"
    return out
}
