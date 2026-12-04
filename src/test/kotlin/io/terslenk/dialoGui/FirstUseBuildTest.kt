package io.terslenk.dialoGui

import io.terslenk.dialoGui.core.FirstUseBuild
import java.util.concurrent.CompletableFuture
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame
import kotlin.test.assertFailsWith

class FirstUseBuildTest {
    @Test
    fun simultaneousRequestsShareOneBuildAndSuccessfulBuildIsCached() {
        val cache = FirstUseBuild<String>()
        val pending = CompletableFuture<String>()
        var calls = 0
        val first = cache.getOrStart { calls++; pending }
        val second = cache.getOrStart { calls++; error("Must reuse pending build") }
        assertSame(first, second)
        pending.complete("ready")
        assertEquals("ready", cache.getOrStart { error("Must reuse ready build") }.join())
        assertEquals(1, calls)
    }

    @Test
    fun testFailuresCanBeRetriedWithoutRestarting() {
        val cache = FirstUseBuild<String>()
        val pending = CompletableFuture<String>()
        cache.getOrStart { pending }
        pending.completeExceptionally(IllegalStateException("Download failed"))
        assertEquals("ready", cache.getOrStart { CompletableFuture.completedFuture("ready") }.join())
    }

    @Test
    fun testSynchronousSnapshotFailuresDoNotPoisonTheCache() {
        val cache = FirstUseBuild<String>()
        assertFailsWith<java.util.concurrent.CompletionException> {
            cache.getOrStart { error("Nova is not ready") }.join()
        }
        assertEquals("ready", cache.getOrStart { CompletableFuture.completedFuture("ready") }.join())
    }
}
