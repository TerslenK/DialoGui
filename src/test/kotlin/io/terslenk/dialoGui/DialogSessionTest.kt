package io.terslenk.dialoGui

import io.papermc.paper.dialog.DialogResponseView
import io.terslenk.dialoGui.dialog.DialogEvent
import io.terslenk.dialoGui.dialog.DialogSessions
import net.kyori.adventure.audience.Audience
import org.bukkit.entity.Player
import java.lang.reflect.Proxy
import java.time.Duration
import java.util.UUID
import kotlin.test.*

class DialogSessionTest {
    private enum class Action { INSPECT, SEARCH }
    private val aliceId = UUID.randomUUID()
    private val bobId = UUID.randomUUID()
    private val alice = player(aliceId)
    private val bob = player(bobId)

    @Test fun repeatedAndNestedComponentInstancesKeepDistinctContexts() {
        val session = DialogSessions().begin(aliceId)
        val left = session.component("panel/item")
        val right = session.component("panel/item")
        val events = mutableListOf<DialogEvent<Action, Unit>>()
        left.clickCallback(Action.INSPECT, "minecraft:stone", events::add).accept(alice)
        right.clickCallback(Action.INSPECT, "minecraft:diamond", events::add).accept(alice)
        assertEquals(listOf("minecraft:stone", "minecraft:diamond"), events.map { it.itemId })
        assertEquals(listOf(left.instanceId, right.instanceId), events.map { it.instanceId })
        assertNotEquals(left.instanceId, right.instanceId)
        assertTrue(events.all { it.player === alice && it.session === session && it.action == Action.INSPECT })
        assertEquals("panel/item", events.first().componentId)
    }

    @Test fun callbacksRejectOtherPlayersAndNonPlayerAudiences() {
        val scope = DialogSessions().begin(aliceId).component("item")
        var calls = 0
        val callback = scope.clickCallback(Action.INSPECT) { calls++ }
        callback.accept(bob)
        callback.accept(Audience.empty())
        assertEquals(0, calls)
        callback.accept(alice)
        assertEquals(1, calls)
    }

    @Test fun reopeningInvalidatesOldCallbacksWithoutAffectingAnotherPlayer() {
        val sessions = DialogSessions()
        var oldCalls = 0
        var bobCalls = 0
        val old = sessions.begin(aliceId)
        val oldClick = old.component("item").clickCallback(Action.INSPECT) { oldCalls++ }
        val bobClick = sessions.begin(bobId).component("item").clickCallback(Action.INSPECT) { bobCalls++ }
        val current = sessions.begin(aliceId)
        old.close() // An obsolete screen must not close its replacement.
        oldClick.accept(alice)
        bobClick.accept(bob)
        assertEquals(0, oldCalls)
        assertEquals(1, bobCalls)
        assertTrue(current.accepts(aliceId))
    }

    @Test fun transitioningWithinAHandlerRejectsRepeatedDelivery() {
        val sessions = DialogSessions()
        var calls = 0
        val callback = sessions.begin(aliceId).component("next").clickCallback(Action.INSPECT) {
            calls++
            sessions.begin(it.player.uniqueId)
        }
        callback.accept(alice)
        callback.accept(alice)
        assertEquals(1, calls)
    }

    @Test fun nativeSubmissionsDecodeOnlyForTheCurrentOwnerAndKeepTypedValues() {
        val sessions = DialogSessions()
        val scope = sessions.begin(aliceId).component("search")
        var reads = 0
        val values = mutableListOf<DialogEvent<Action, String>>()
        val submit = scope.submitCallback(Action.SEARCH, read = {
            reads++
            it.getText("q")?.takeIf { text -> text.length <= 256 }
        }, handler = values::add)
        submit.accept(response("stone"), bob)
        assertEquals(0, reads)
        submit.accept(response("stone"), alice)
        submit.accept(response(null), alice)
        submit.accept(response("x".repeat(257)), alice)
        submit.accept(response(""), alice) // Explicit empty submission clears a search.
        assertEquals(listOf("stone", ""), values.map { it.value })
        assertTrue(values.all { it.action == Action.SEARCH && it.componentId == "search" })
        assertEquals(4, reads)
        sessions.begin(aliceId)
        submit.accept(response("stale"), alice)
        assertEquals(4, reads)
    }

    @Test fun independentPlayerSearchesNeverShareValues() {
        val sessions = DialogSessions()
        val queries = mutableMapOf<UUID, String>()
        val submitAlice = sessions.begin(aliceId).component("search").submitCallback(Action.SEARCH,
            read = { it.getText("q") }) { queries[it.player.uniqueId] = it.value }
        val submitBob = sessions.begin(bobId).component("search").submitCallback(Action.SEARCH,
            read = { it.getText("q") }) { queries[it.player.uniqueId] = it.value }
        submitAlice.accept(response("stone"), alice)
        submitBob.accept(response("diamond"), bob)
        submitAlice.accept(response("wrong"), bob)
        assertEquals(mapOf(aliceId to "stone", bobId to "diamond"), queries)
    }

    @Test fun disconnectShutdownAndExpiryInvalidateCallbacks() {
        var now = 0L
        val sessions = DialogSessions(Duration.ofSeconds(1)) { now }
        val old = sessions.begin(aliceId)
        now = 999_999_999L
        assertTrue(old.accepts(aliceId))
        now++
        assertFalse(old.accepts(aliceId))
        val rejoined = sessions.begin(aliceId)
        sessions.close(aliceId)
        assertFalse(rejoined.accepts(aliceId))
        val a = sessions.begin(aliceId)
        val b = sessions.begin(bobId)
        sessions.clear()
        assertFalse(a.accepts(aliceId))
        assertFalse(b.accepts(bobId))
    }

    @Test fun invalidConfigurationIsRejected() {
        assertFailsWith<IllegalArgumentException> { DialogSessions(Duration.ZERO) }
        assertFailsWith<IllegalArgumentException> { DialogSessions().begin(aliceId).component(" ") }
    }

    private fun player(id: UUID): Player = Proxy.newProxyInstance(
        Player::class.java.classLoader, arrayOf(Player::class.java)
    ) { _, method, _ ->
        when (method.name) {
            "getUniqueId" -> id
            "toString" -> "Player($id)"
            else -> error("Unexpected Player call: ${method.name}")
        }
    } as Player

    private fun response(text: String?): DialogResponseView = Proxy.newProxyInstance(
        DialogResponseView::class.java.classLoader, arrayOf(DialogResponseView::class.java)
    ) { _, method, args ->
        check(method.name == "getText" && args?.single() == "q")
        text
    } as DialogResponseView
}
