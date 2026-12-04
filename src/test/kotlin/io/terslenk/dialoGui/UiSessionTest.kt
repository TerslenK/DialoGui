package io.terslenk.dialoGui

import io.terslenk.dialoGui.dialog.*
import io.terslenk.dialoGui.layout.guiDefinition
import io.terslenk.dialoGui.state.PagedDataSource
import io.terslenk.dialoGui.state.map
import java.util.UUID
import kotlin.test.*

class UiSessionTest {
    private class Scheduler : UiScheduler {
        data class Job(val run: () -> Unit, var cancelled: Boolean = false)
        val jobs = mutableListOf<Job>()
        var owner = true
        var reject = false
        override fun checkThread() { check(owner) { "Wrong thread" } }
        override fun nextTick(task: () -> Unit, retired: () -> Unit): UiTask? {
            if (reject) return null
            val job = Job(task); jobs += job
            return UiTask { job.cancelled = true }
        }
        fun tick() {
            val current = jobs.toList(); jobs.clear()
            current.filterNot { it.cancelled }.forEach { it.run() }
        }
    }
    private val callbacks = DialogSessions()
    private val scheduler = Scheduler()
    private val playerId = UUID.randomUUID()

    @Test fun changesAreBatchedIntoOneDirectReplacementAndEqualWritesDoNothing() {
        val frames = mutableListOf<Int>()
        val ui = UiSession(playerId, callbacks, scheduler, frames::add)
        val state = ui.state(0)
        ui.start { state.read() }
        ui.batch {
            state.set(1)
            ui.batch { state.update { it + 1 }; state.set(2) }
            state.set(3)
        }
        assertEquals(listOf(0), frames)
        assertEquals(1, scheduler.jobs.size)
        scheduler.tick()
        assertEquals(listOf(0, 3), frames)
        state.set(3)
        assertTrue(scheduler.jobs.isEmpty())
    }

    @Test fun readOnlyProvidersSnapshotOncePerFrameAndRefreshExplicitly() {
        var inventory = listOf("stone")
        var reads = 0
        val frames = mutableListOf<String>()
        val ui = UiSession(playerId, callbacks, scheduler, frames::add)
        val data = ui.provider { reads++; inventory.toList() }
        val count = data.map { it.size }
        ui.start { "${data.read().joinToString()}:${count.read()}" }
        assertEquals(1, reads)
        inventory = listOf("stone", "diamond")
        assertEquals(listOf("stone:1"), frames)
        ui.invalidate(); ui.invalidate(); scheduler.tick()
        assertEquals(2, reads)
        assertEquals("stone, diamond:2", frames.last())
    }

    @Test fun guiInstanceChangesInvalidateAndRebindFreshCallbackFrames() {
        val frames = mutableListOf<Int>()
        val ui = UiSession(playerId, callbacks, scheduler, frames::add)
        val definition = guiDefinition("test:counter", { 0 }) { }
        val instance = ui.attach(definition.instantiate())
        val scopes = mutableListOf<DialogCallbackScope>()
        ui.start { scopes += instance.scope("increment")!!; instance.state }
        instance.update { it + 1 }
        instance.update { it + 1 }
        scheduler.tick()
        assertEquals(listOf(0, 2), frames)
        assertFalse(scopes[0].session.accepts(playerId))
        assertTrue(scopes[1].session.accepts(playerId))
        assertNotEquals(scopes[0].instanceId, scopes[1].instanceId)
        val other = UiSession(UUID.randomUUID(), callbacks, scheduler, { _: Int -> })
        assertFailsWith<IllegalArgumentException> { other.attach(instance) }
    }

    @Test fun readOnlyGuiBindingsRefreshWithoutWritingOrSchedulingAnotherFrame() {
        var live = 1
        val frames = mutableListOf<Int>()
        val ui = UiSession(playerId, callbacks, scheduler, frames::add)
        val definition = guiDefinition("test:inventory", { 0 }) { }
        val instance = ui.attach(definition.instantiate().bind(ui.provider { live }))
        ui.start { instance.state }
        live = 2
        ui.invalidate(); scheduler.tick()
        assertEquals(listOf(1, 2), frames)
        assertTrue(scheduler.jobs.isEmpty())
        assertFailsWith<IllegalStateException> { instance.update { 3 } }
    }

    @Test fun nullableProviderCanClearAnExistingValue() {
        var live: String? = "stone"
        val frames = mutableListOf<String?>()
        val ui = UiSession(playerId, callbacks, scheduler, frames::add)
        val definition = guiDefinition<String?>("test:nullable", { "placeholder" }) { }
        val instance = ui.attach(definition.instantiate().bind(ui.provider { live }))
        ui.start { instance.state }
        live = null
        ui.invalidate(); scheduler.tick()
        assertEquals(listOf("stone", null), frames)
    }

    @Test fun twoPlayersKeepIndependentQueriesPagesAndInventorySnapshots() {
        data class Browser(val query: String, val page: Int)
        val alice = UiSession(playerId, callbacks, scheduler, { _: String -> })
        val bobId = UUID.randomUUID()
        val bobFrames = mutableListOf<String>()
        val bob = UiSession(bobId, callbacks, scheduler, bobFrames::add)
        val a = alice.state(Browser("stone", 1))
        val b = bob.state(Browser("diamond", 3))
        val aInventory = alice.provider { "alice items" }
        val bInventory = bob.provider { "bob items" }
        alice.start { "${a.read()}/${aInventory.read()}" }
        bob.start { "${b.read()}/${bInventory.read()}" }
        a.update { it.copy(query = "iron", page = 0) }
        scheduler.tick()
        assertEquals(Browser("diamond", 3), b.read())
        assertEquals(listOf("Browser(query=diamond, page=3)/bob items"), bobFrames)
        assertFalse(bob.isClosed)
    }

    @Test fun closeCancelsQueuedWorkAndStaleTasksCannotReopenTheView() {
        val frames = mutableListOf<Int>()
        val ui = UiSession(playerId, callbacks, scheduler, frames::add)
        val state = ui.state(1)
        ui.start { state.read() }
        state.set(2)
        val stale = scheduler.jobs.single()
        ui.close()
        assertTrue(stale.cancelled)
        stale.run() // Even a racing task ignores a disposed session.
        assertEquals(listOf(1), frames)
        assertFailsWith<IllegalStateException> { state.set(3) }
    }

    @Test fun externalDialogReplacementPreventsQueuedRefreshAndKeepsNewCallbacksActive() {
        val frames = mutableListOf<Int>()
        val ui = UiSession(playerId, callbacks, scheduler, frames::add)
        ui.start { 1 }
        ui.invalidate()
        val newer = callbacks.begin(playerId)
        scheduler.tick()
        assertTrue(ui.isClosed)
        assertEquals(listOf(1), frames)
        assertTrue(newer.accepts(playerId))
    }

    @Test fun retiredSchedulerAndRenderFailureDisposeTheSession() {
        val ui = UiSession(playerId, callbacks, scheduler, { _: Int -> })
        ui.start { 1 }
        scheduler.reject = true
        ui.invalidate()
        assertTrue(ui.isClosed)
        val errors = mutableListOf<Throwable>()
        val broken = UiSession(playerId, callbacks, Scheduler(), { _: Int -> }, failed = errors::add)
        broken.start { error("provider failed") }
        assertTrue(broken.isClosed)
        assertEquals("provider failed", errors.single().message)
    }

    @Test fun ownershipIsCheckedBeforeReadingOrWritingState() {
        val ui = UiSession(playerId, callbacks, scheduler, { _: Int -> })
        val state = ui.state(1)
        var reads = 0
        val provider = ui.provider { reads++; 1 }
        scheduler.owner = false
        assertFailsWith<IllegalStateException> { state.set(2) }
        assertFailsWith<IllegalStateException> { provider.read() }
        assertFailsWith<IllegalStateException> { ui.invalidate() }
        assertEquals(0, reads)
        scheduler.owner = true
        assertEquals(1, state.read())
    }

    @Test fun invalidationDuringRenderSchedulesOnlyOneFollowingFrame() {
        val frames = mutableListOf<Int>()
        val ui = UiSession(playerId, callbacks, scheduler, frames::add)
        val state = ui.state(0)
        ui.start {
            val before = state.read()
            if (before == 0) { state.set(1); state.set(2) }
            before
        }
        assertEquals(1, scheduler.jobs.size)
        scheduler.tick()
        assertEquals(listOf(0, 2), frames)
        assertTrue(scheduler.jobs.isEmpty())
    }

    @Test fun pagingPreservesOrderClampsBoundsAndCachesOnlyTheCurrentViewerQuery() {
        var filters = 0
        val data = PagedDataSource(listOf("stone", "sand", "steel", "diamond")) { all, q ->
            filters++; all.filter { it.startsWith(q) }
        }
        assertEquals(listOf("stone", "sand"), data.page("s", 0, 2).items)
        assertEquals(listOf("steel"), data.page("s", Int.MAX_VALUE, 2).items)
        assertEquals(1, filters)
        assertEquals(0, data.page("none", -99, 2).index)
        assertEquals(1, data.page("none", 5, 2).pages)
        assertEquals(2, filters)
        assertFailsWith<IllegalArgumentException> { data.page("", 0, 0) }
    }
}
