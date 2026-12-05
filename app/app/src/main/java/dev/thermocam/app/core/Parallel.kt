package dev.thermocam.app.core

import java.util.concurrent.Callable
import java.util.concurrent.Executors

/** Divide laços pesados entre os núcleos do aparelho. Não chamar de dentro de outro bloco paralelo. */
object Parallel {
    private val workers = (Runtime.getRuntime().availableProcessors() - 2).coerceIn(1, 6)
    private val pool = Executors.newFixedThreadPool(workers) { r -> Thread(r, "calculo").apply { isDaemon = true } }

    fun ranges(count: Int, block: (Int, Int) -> Unit) {
        // mais pedaços que threads: núcleos lentos não seguram os rápidos
        val parts = if (workers == 1) 1 else minOf(workers * 3, count)
        if (parts <= 1) { block(0, count); return }
        pool.invokeAll((0 until parts).map { p -> Callable { block(count * p / parts, count * (p + 1) / parts) } })
            .forEach { it.get() }
    }
}
