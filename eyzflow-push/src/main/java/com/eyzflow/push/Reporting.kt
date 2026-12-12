package com.eyzflow.push

import kotlinx.coroutines.CancellationException

/**
 * Runs background work (token rotation, a registration left over from before) and hands every failure to [onError]
 * instead of letting it reach the thread's uncaught exception handler, which would end the app's process. Errors that
 * are not the library's own come wrapped in [EYZFlowPushException.Unexpected]. An error thrown by [onError] itself is
 * dropped for the same reason.
 */
internal suspend fun reportingErrors(onError: ((EYZFlowPushException) -> Unit)?, block: suspend () -> Unit) {
    val error = try {
        block()
        return
    } catch (e: CancellationException) {
        throw e
    } catch (e: EYZFlowPushException) {
        e
    } catch (e: Exception) {
        EYZFlowPushException.Unexpected(e)
    }
    try {
        onError?.invoke(error)
    } catch (_: Exception) {
        // The app's error handler failed; nothing else can be told.
    }
}
