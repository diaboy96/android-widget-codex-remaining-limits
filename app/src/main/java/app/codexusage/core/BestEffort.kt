package app.codexusage.core

import kotlinx.coroutines.CancellationException

/** Runs a cleanup step whose failure must not abort the caller. Cancellation is still propagated. */
inline fun bestEffort(block: () -> Unit) {
    try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        // Intentionally ignored: the step is optional.
    }
}
