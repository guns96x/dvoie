package ua.dvoie.chat.data

import kotlinx.coroutines.CancellationException

/** Збій кодека дозволяє запасний шлях. Скасування робітника має дійти до WorkManager. */
internal inline fun <T> withFallback(fallback: T, block: () -> T): T = try {
    block()
} catch (e: CancellationException) {
    throw e
} catch (_: Exception) {
    fallback
}
