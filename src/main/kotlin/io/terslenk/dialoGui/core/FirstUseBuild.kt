package io.terslenk.dialoGui.core

import java.util.concurrent.CompletableFuture

/** Shares an in-flight build and caches success. Failed attempts can be retried on the next request. */
internal class FirstUseBuild<T> {
    private var cached: CompletableFuture<T>? = null

    @Synchronized
    fun getOrStart(start: () -> CompletableFuture<T>): CompletableFuture<T> {
        cached?.takeUnless { it.isCompletedExceptionally || it.isCancelled }?.let { return it }
        return try {
            start().also { cached = it }
        } catch (e: Exception) {
            CompletableFuture.failedFuture(e)
        }
    }
}
