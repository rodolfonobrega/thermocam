package dev.thermocam.app.core

import java.io.IOException

/** Uma transferência de controle USB; devolve a contagem de bytes ou negativo. */
fun interface ControlLink {
    fun transfer(type: Int, request: Int, value: Int, index: Int, data: ByteArray): Int
}

/**
 * Calibração automática (o estalo do obturador) pela unidade de extensão 10 da câmera.
 * Sequência medida no app antigo (analysis/protocolo.md). Tudo o que vier fora do esperado
 * interrompe antes de gravar.
 */
class AutoCalibration(
    private val link: ControlLink,
    vcInterface: Int,
    private val log: (String) -> Unit = {},
    private val pause: (Long) -> Unit = { Thread.sleep(it) },
) {
    private val index = (UNIT shl 8) or vcInterface

    /** Lê o estado e, se [wanted] não for nulo e for diferente, grava. Devolve o estado relido: true = ligada. */
    fun apply(wanted: Boolean?): Boolean {
        handshake()
        val n = length(FUNCTION)
        if (n != 2) throw IOException("seletor 5 tem $n bytes, esperava 2")
        if (send(FUNCTION, byteArrayOf(2, 5)) != 2) throw IOException("troca de função incompleta")
        pause(50)
        val original = read()
        val now = original[STATE].toInt()
        if (original[0].toInt() != 1 || (now != OFF && now != ON)) throw IOException("bloco de ajustes inesperado")
        log("calibração automática lida: $now")
        val target = when (wanted) { null -> now; true -> ON; false -> OFF }
        if (target == now) return now == ON
        val changed = original.copyOf().also { it[STATE] = target.toByte() }
        try {
            write(changed)
            if (!read().contentEquals(changed)) throw IOException("a releitura não bate com o gravado")
        } catch (e: IOException) {
            val restored = runCatching { write(original); read().contentEquals(original) }.getOrDefault(false)
            log("falha ao gravar; bloco original ${if (restored) "restaurado" else "NÃO confirmado"}")
            throw e
        }
        log("calibração automática gravada e relida: $target")
        return target == ON
    }

    /** Logo após plugar, todo GET_LEN responde 512 até a versão do protocolo ser lida. */
    private fun handshake() {
        val n = length(VERSION)
        if (n != 4 && n != 512) throw IOException("seletor 4 tem $n bytes, esperava 4 ou 512")
        val b = ByteArray(n)
        if (receive(VERSION, b) != 4 || String(b, 0, 4, Charsets.US_ASCII) != "2.0\u0000")
            throw IOException("versão de protocolo desconhecida")
    }

    private fun length(selector: Int): Int {
        val b = ByteArray(4)
        if (link.transfer(IN, GET_LEN, selector shl 8, index, b) != 2) throw IOException("a câmera não informou o tamanho do seletor $selector")
        return (b[0].toInt() and 0xff) or ((b[1].toInt() and 0xff) shl 8)
    }

    private fun receive(selector: Int, data: ByteArray) = link.transfer(IN, GET_CUR, selector shl 8, index, data)
    private fun send(selector: Int, data: ByteArray) = link.transfer(OUT, SET_CUR, selector shl 8, index, data)

    private fun checkBlock() {
        val n = length(SETTINGS)
        if (n != SIZE) throw IOException("seletor 2 tem $n bytes, esperava $SIZE")
    }

    private fun read(): ByteArray {
        checkBlock()
        val b = ByteArray(SIZE)
        val got = receive(SETTINGS, b)
        if (got != SIZE) throw IOException("leitura incompleta: $got de $SIZE bytes")
        return b
    }

    private fun write(block: ByteArray) {
        checkBlock()
        val sent = send(SETTINGS, block.copyOf())
        if (sent != SIZE) throw IOException("gravação incompleta: $sent de $SIZE bytes")
        pause(200)
    }

    companion object {
        const val UNIT = 10
        const val UNIT_GUID = "41769ea204dee3478b2bf4341aff003b"
        private const val IN = 0xA1
        private const val OUT = 0x21
        private const val SET_CUR = 0x01
        private const val GET_CUR = 0x81
        private const val GET_LEN = 0x85
        private const val SETTINGS = 2
        private const val VERSION = 4
        private const val FUNCTION = 5
        private const val SIZE = 79
        private const val STATE = 78
        private const val OFF = 1
        private const val ON = 2
    }
}
