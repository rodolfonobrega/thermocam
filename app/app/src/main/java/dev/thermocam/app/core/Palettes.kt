package dev.thermocam.app.core

import kotlin.math.roundToInt

class Palette(val name: String, val hint: String, vararg val stops: Int) {
    val lut = IntArray(1024) { i ->
        val pos = i / 1023f * (stops.size - 1)
        val k = pos.toInt().coerceAtMost(stops.size - 2)
        val t = pos - k
        fun mix(shift: Int): Int {
            val a = (stops[k] shr shift) and 0xff
            val b = (stops[k + 1] shr shift) and 0xff
            return (a + (b - a) * t).roundToInt()
        }
        (0xff shl 24) or (mix(16) shl 16) or (mix(8) shl 8) or mix(0)
    }

    fun color(t: Float, inverted: Boolean = false): Int {
        val i = (t * 1023f).toInt().coerceIn(0, 1023)
        return lut[if (inverted) 1023 - i else i]
    }
}

val PALETTES = listOf(
    Palette("Ferro", "Uso geral; contraste bom e leitura intuitiva.",
        0x000000, 0x20008c, 0x8c0096, 0xe04040, 0xff9a00, 0xffe34d, 0xffffff),
    Palette("Branco quente", "Mais natural para ver formas e detalhes.", 0x000000, 0xffffff),
    Palette("Preto quente", "Bom ao ar livre e para silhuetas.", 0xffffff, 0x000000),
    Palette("Inferno", "Uniforme para os olhos; bom para comparar diferenças.",
        0x000004, 0x280b54, 0x65156e, 0x9f2a63, 0xd44842, 0xf57d15, 0xfac127, 0xfcffa4),
    Palette("Arco-íris", "Máxima separação de cores; mostra diferenças pequenas.",
        0x000080, 0x0060ff, 0x00d0c0, 0x30d030, 0xffe000, 0xff6000, 0xd00000),
    Palette("Arco-íris forte", "Faixas bem marcadas, para achar gradientes.",
        0x000000, 0x7000a0, 0x0000ff, 0x00c0ff, 0x00ff80, 0xa0ff00, 0xffff00, 0xff8000, 0xff0000, 0xffffff),
    Palette("Ártico", "Frio em azul, quente em laranja; bom para casa e isolamento.",
        0x001030, 0x0050a0, 0x40c0e0, 0xe0e0e0, 0xffc040, 0xff5000),
    Palette("Lava", "Destaca pontos quentes sobre fundo escuro.",
        0x000000, 0x400060, 0xb00020, 0xff5000, 0xffd000, 0xffffc0),
    Palette("Só o quente", "Cinza, com vermelho apenas no topo da escala.",
        0x000000, 0x404040, 0x808080, 0xb0b0b0, 0xd0d0d0, 0xff6000, 0xff0000),
    Palette("Divergente", "Ideal para o modo diferença: azul esfriou, vermelho esquentou.",
        0x2040ff, 0x80a0ff, 0x202020, 0xffa080, 0xff3020),
    Palette("Visão noturna", "Verde; confortável no escuro.", 0x000000, 0x0a5020, 0x30c050, 0xd0ffd0),
    Palette("Sépia", "Branco quente em tom dourado; cansa menos a vista em uso longo.",
        0x100804, 0x4a2e18, 0x8c6638, 0xd0aa70, 0xfff0d0),
    Palette("Âmbar", "Tons de laranja sobre preto; bom no escuro sem ofuscar.",
        0x000000, 0x402000, 0xa05800, 0xffa000, 0xffe8a0),
    Palette("Vermelho", "Preserva a visão noturna; quente em vermelho vivo.",
        0x000000, 0x400000, 0xa00000, 0xff2010, 0xffb0a0),
    Palette("Só o frio", "Cinza, com azul apenas no fundo da escala: vazamentos de ar e geladeiras.",
        0x0030ff, 0x20b0ff, 0x505050, 0x808080, 0xb0b0b0, 0xe0e0e0, 0xffffff),
    Palette("Brilho", "Do azul ao amarelo passando por roxo e vermelho; corpos saltam aos olhos.",
        0x000020, 0x1830a0, 0x8020b0, 0xe02060, 0xff7000, 0xfff000, 0xffffff),
    Palette("Médico", "Muitas cores em passos curtos, para diferenças pequenas. Não serve para diagnóstico.",
        0x000000, 0x303090, 0x0090c0, 0x00a060, 0x90c000, 0xf0d000, 0xf06000, 0xd00060, 0xffe0f0),
    Palette("Magma", "Uniforme para os olhos, escura e suave.",
        0x000004, 0x1c1044, 0x4f127b, 0x812581, 0xb5367a, 0xe55064, 0xfb8761, 0xfec287, 0xfcfdbf),
    Palette("Plasma", "Uniforme e viva, sem preto no fundo.",
        0x0d0887, 0x4c02a1, 0x7e03a8, 0xaa2395, 0xcc4778, 0xe66c5c, 0xf89540, 0xfdc527, 0xf0f921),
    Palette("Viridis", "Uniforme; boa para comparar valores e para quem não distingue bem as cores.",
        0x440154, 0x472d7b, 0x3b528b, 0x2c728e, 0x21918c, 0x28ae80, 0x5ec962, 0xaddc30, 0xfde725),
    Palette("Daltônico (cividis)", "Feita para daltonismo: azul escuro ao amarelo.",
        0x00224e, 0x233e6c, 0x575d6d, 0x7d7c78, 0xa59c74, 0xd2c060, 0xfee838),
    Palette("Turbo", "Arco-íris moderno, com transições mais regulares.",
        0x30123b, 0x4662d7, 0x36aaf9, 0x1ae4b6, 0x72fe5e, 0xc7ef34, 0xfaba39, 0xf66b19, 0xca2a04, 0x7a0403),
)
