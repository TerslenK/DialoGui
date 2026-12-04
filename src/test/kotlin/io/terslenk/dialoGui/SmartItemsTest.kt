package io.terslenk.dialoGui

import io.terslenk.dialoGui.assets.IconProvider
import io.terslenk.dialoGui.assets.UiAssets
import io.terslenk.dialoGui.core.DialoGuiContext
import io.terslenk.dialoGui.demo.ImportedJeiProjectLayout
import io.terslenk.dialoGui.dialog.DialogSessions
import io.terslenk.dialoGui.items.*
import io.terslenk.dialoGui.layout.*
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.event.ClickEvent
import org.bukkit.entity.Player
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.lang.reflect.Proxy
import java.util.UUID
import javax.imageio.ImageIO
import kotlin.test.*

class SmartItemsTest {
    private fun appearance(context: ItemContext<String>) = ItemAppearance(iconId = context.data,
        tooltip = Component.text("${context.id}/${context.index}/${context.neighborMask}"))
    private fun items(count: Int) = List(count) { GuiItem("item-$it", "minecraft:item_$it") }

    @Test fun contextsSeparateOrderSlotCoordinatesAndVisualPriority() {
        val model = SmartItems("panel", 3, 2, ::appearance)
        val slots = listOf(GuiItem("a", "a", zIndex = 9), null, GuiItem("b", "b"), GuiItem("c", "c"))
        val plan = model.resolve(slots)
        assertNull(plan[1])
        val contexts = plan.filterNotNull().map { it.context }
        assertEquals(listOf(0, 1, 2), contexts.map { it.index })
        assertEquals(listOf(0, 2, 3), contexts.map { it.slotIndex })
        assertEquals(listOf(0, 0, 1), contexts.map { it.row })
        assertEquals(listOf(0, 2, 0), contexts.map { it.column })
        assertEquals(listOf(9, 0, 0), contexts.map { it.zIndex })
        assertTrue(contexts.all { it.parent.itemCount == 3 && it.parentId == "panel" })
    }

    @Test fun neighborMasksDoNotWrapRowsAndGateDiagonalCorners() {
        val model = SmartItems("panel", 3, 3, ::appearance)
        val full = model.resolve(items(9))
        assertEquals(255, full[4]!!.context.neighborMask)
        assertEquals(TileNeighbors.E or TileNeighbors.S or TileNeighbors.SE, full[0]!!.context.neighborMask)
        val sparse = MutableList<GuiItem<String>?>(9) { null }
        sparse[2] = GuiItem("right", "r"); sparse[3] = GuiItem("left", "l")
        assertTrue(model.resolve(sparse).filterNotNull().all { it.context.neighborMask == 0 })
        sparse[4] = GuiItem("center", "c")
        val withCorner = model.resolve(sparse)
        assertEquals(TileNeighbors.W, withCorner[4]!!.context.neighborMask) // NE alone is not a connection.
    }

    @Test fun canonicalMasksReuseTheExistingBlobLookupForAll256Neighborhoods() {
        val blob = BlobTileset(Array(48) { Component.text("tile-$it") })
        for (raw in 0..255) {
            val bits = (0..7).map { raw and (1 shl it) != 0 }
            val mask = TileNeighbors.mask(bits[0], bits[1], bits[2], bits[3], bits[4], bits[5], bits[6], bits[7])
            assertEquals(blob.getTile(bits[0], bits[1], bits[2], bits[3], bits[4], bits[5], bits[6], bits[7]), blob.getTile(mask))
            if (mask and TileNeighbors.NW != 0) assertEquals(3, mask and 3)
            if (mask and TileNeighbors.NE != 0) assertEquals(5, mask and 5)
            if (mask and TileNeighbors.SW != 0) assertEquals(10, mask and 10)
            if (mask and TileNeighbors.SE != 0) assertEquals(12, mask and 12)
        }
    }

    @Test fun selectionAndDataChangesOnlyEvaluateChangedContexts() {
        val called = mutableListOf<String>()
        val model = SmartItems<String>("row", 6, 1) { called += it.id; appearance(it) }
        val initial = items(6)
        model.resolve(initial)
        assertEquals(6, called.size)
        called.clear(); model.resolve(initial.toList()); assertTrue(called.isEmpty())
        val selected = initial.mapIndexed { i, item -> if (i == 2) item.copy(selected = true) else item }
        model.resolve(selected); assertEquals(listOf("item-2"), called)
        called.clear()
        model.resolve(selected.mapIndexed { i, item -> if (i == 4) item.copy(data = "changed", enabled = false) else item })
        assertEquals(listOf("item-4"), called)
        model.invalidate(); model.resolve(initial)
        assertEquals(7, called.size) // One changed provider plus six after explicit invalidation.
    }

    @Test fun connectionGroupChangesInvalidateAffectedNeighborMasks() {
        val model = SmartItems("row", 5, 1, ::appearance)
        val initial = items(5)
        val before = model.resolve(initial)
        val after = model.resolve(initial.mapIndexed { i, item -> if (i == 2) item.copy(connectionGroup = null) else item })
        assertSame(before[0], after[0]); assertSame(before[4], after[4])
        assertNotSame(before[1], after[1]); assertNotSame(before[2], after[2]); assertNotSame(before[3], after[3])
        assertEquals(0, after[2]!!.context.neighborMask)
    }

    @Test fun reorderKeepsStableIdentityAndSelectionWhileEdgesFollowPosition() {
        val model = SmartItems<String>("row", 3, 1) {
            ItemAppearance(iconId = when { it.selected -> "selected"; it.index == 0 -> "left";
                it.index == it.parent.itemCount - 1 -> "right"; else -> "middle" })
        }
        val entries = items(3).mapIndexed { i, item -> item.copy(selected = i == 1) }
        model.resolve(entries)
        val moved = model.resolve(listOf(entries[1], entries[2], entries[0])).filterNotNull()
        assertEquals(listOf("item-1", "item-2", "item-0"), moved.map { it.context.id })
        assertEquals(listOf("selected", "middle", "right"), moved.map { it.appearance.iconId })
        assertEquals(listOf(0, 1, 2), moved.map { it.context.index })
    }

    @Test fun hiddenItemsAndRemovedItemsAreEvictedAndCannotDispatch() {
        val model = SmartItems("row", 2, 1, ::appearance)
        var clicks = 0
        val entry = GuiItem("a", "a", onClick = { _: UiItemClick<String> -> clicks++ })
        val owner = DialogSessions(); val id = UUID.randomUUID()
        val callback = owner.begin(id).component("row").clickCallback(ItemAction.ACTIVATE) { model.dispatch("a", it) }
        model.resolve(listOf(entry)); callback.accept(player(id))
        model.resolve(listOf(entry.copy(visible = false))); callback.accept(player(id))
        model.resolve(listOf(entry.copy(enabled = false))); callback.accept(player(id))
        model.resolve(emptyList()); callback.accept(player(id))
        assertEquals(1, clicks)
        assertNull(model.click("a", null))
    }

    @Test fun callbacksUseStableIdsLatestContextAndCurrentHandler() {
        val model = SmartItems("row", 2, 1, ::appearance)
        val hits = mutableListOf<String>()
        val first = GuiItem("a", "a", onClick = { e: UiItemClick<String> -> hits += "old:${e.context.index}" })
        val b = GuiItem("b", "b")
        model.resolve(listOf(first, b))
        val id = UUID.randomUUID(); val owner = DialogSessions()
        val callback = owner.begin(id).component("row").clickCallback(ItemAction.ACTIVATE) { model.dispatch("a", it) }
        model.resolve(listOf(b, first.copy(onClick = { e -> hits += "new:${e.context.index}" })))
        callback.accept(player(UUID.randomUUID())); callback.accept(player(id))
        owner.begin(id); callback.accept(player(id))
        assertEquals(listOf("new:1"), hits)
    }

    @Test fun handlerChangesDoNotReevaluateSpritesAndInstancesKeepIndependentCaches() {
        val a = SmartItems("row", 1, 1, ::appearance)
        val b = SmartItems("row", 1, 1, ::appearance)
        val entry = GuiItem("same", "same")
        val before = a.resolve(listOf(entry)).single()
        assertSame(before, a.resolve(listOf(entry.copy(onClick = {}))).single())
        val other = b.resolve(listOf(entry)).single()!!
        assertNotEquals(before!!.context.parent.instanceId, other.context.parent.instanceId)
        a.resolve(listOf(entry.copy(selected = true)))
        assertEquals(1, b.evaluations)
        val definition = guiDefinition("test:row", { Unit }) { }
        val left = definition.instantiate(); val right = definition.instantiate()
        assertSame(a, left.remember("items") { a })
        assertSame(a, left.remember<SmartItems<String>>("items") { error("Recreated") })
        assertSame(b, right.remember("items") { b })
    }

    @Test fun invalidLayoutsAndFailedProvidersDoNotPublishPartialFrames() {
        val model = SmartItems<String>("row", 2, 1) { if (it.data == "fail") error("failed provider") else appearance(it) }
        val first = GuiItem("a", "a")
        val initial = model.resolve(listOf(first))
        assertFailsWith<IllegalArgumentException> { model.resolve(listOf(first, first)) }
        assertFailsWith<IllegalArgumentException> { model.resolve(items(3)) }
        assertFailsWith<IllegalStateException> { model.resolve(listOf(first.copy(data = "changed"), GuiItem("b", "fail"))) }
        assertSame(initial.single(), model.resolve(listOf(first)).single())
        assertFailsWith<IllegalArgumentException> { SmartItems("bad", 0, 1, ::appearance) }
    }

    @Test fun catalogAdapterPreservesAll126PositionsInOneLayer() {
        val region = ImportedJeiProjectLayout.load().itemGrid
        val model = SmartItems("catalog", region.columns, region.rows, ::appearance)
        val plan = model.resolve(items(126))
        val rows = mutableListOf<Int>()
        val grid = grid().apply {
            widgets(WidgetFonts(8)) {
                smartItemGrid(region.x, region.y, region.columns, region.rows, plan, icons,
                    onClick = { ClickEvent.runCommand("/inspect ${it.context.id}") },
                    iconAtRow = { id, row -> rows += row; icons.icon(id) })
            }
        }
        assertEquals(1, grid.layerBuilders.size)
        assertEquals(126, grid.hitRegions.size)
        assertEquals((0..13).flatMap { row -> List(9) { row } }, rows)
        assertEquals(region.x.toFloat(), grid.hitRegions.first().x)
        assertEquals((region.x + 8 * 18).toFloat(), grid.hitRegions.last().x)
        assertEquals((region.y + 13 * 18).toFloat(), grid.hitRegions.last().y)
        assertEquals(126, grid.buildScene(base).commands.size)
        assertTrue(grid.hitRegions.all { it.click != null && it.hover != null })
    }

    @Test fun inventoryAdaptersPreserve41SlotsAndLeaveHolesBlankWithoutActions() {
        val slots = ImportedJeiProjectLayout.load().inventorySlots
        var count = 0
        for (region in listOf(slots.armor, slots.offhand, slots.storage, slots.hotbar)) {
            val size = region.columns * region.rows
            count += size
            val model = SmartItems("inventory", region.columns, region.rows, ::appearance)
            val entries = List(size) { i -> if (i == 1) null else GuiItem("slot-$i", "minecraft:stone", enabled = false) }
            val grid = grid().apply {
                widgets(WidgetFonts(8)) { smartItemGrid(region.x, region.y, region.columns, region.rows, model.resolve(entries), icons) }
            }
            assertEquals(1, grid.layerBuilders.size)
            assertEquals(entries.count { it != null }, grid.hitRegions.size)
            assertTrue(grid.hitRegions.all { it.click == null && it.hover != null })
            if (size > 2) {
                val third = grid.hitRegions[1]
                assertEquals((region.x + (2 % region.columns) * 18).toFloat(), third.x)
                assertEquals((region.y + (2 / region.columns) * 18).toFloat(), third.y)
            }
        }
        assertEquals(41, count)
    }

    @Test fun zOrderDoesNotChangeSlotPositionsAndDisabledItemsDoNotAllocateActions() {
        val model = SmartItems("row", 3, 1, ::appearance)
        val plan = model.resolve(listOf(GuiItem("a", "a", zIndex = 3), GuiItem("b", "b", enabled = false), GuiItem("c", "c")))
        val actions = mutableListOf<String>()
        val grid = grid().apply { widgets(WidgetFonts(8)) {
            smartItemGrid(0, 0, 3, 1, plan, icons, onClick = { actions += it.context.id; ClickEvent.runCommand("/inspect") })
        } }
        assertEquals(listOf("c", "a"), actions)
        val scene = grid.buildScene(base)
        assertEquals(listOf(0, 0, 3), scene.sortedCommands.map { it.zIndex })
        assertEquals(listOf(19f, 37f, 1f), scene.sortedCommands.map { it.x })
    }

    @Test fun spriteOnlyItemsGetTooltipsAndActionsButDisabledSpritesDoNot() {
        val assets = UiAssets().importPng("test:tile", png())
        val model = SmartItems<String>("row", 2, 1) {
            ItemAppearance(background = ItemSprite.Texture("test:tile"), tooltip = Component.text(it.id))
        }
        val plan = model.resolve(listOf(GuiItem("active", "a"), GuiItem("disabled", "b", enabled = false)))
        val actions = mutableListOf<String>()
        val grid = grid().apply {
            smartItemBackgrounds(5, 9, plan, assets, onClick = { actions += it.context.id; ClickEvent.runCommand("/action") })
        }
        assertEquals(listOf("active"), actions)
        assertEquals(2, grid.hitRegions.size)
        assertNotNull(grid.hitRegions[0].click)
        assertNull(grid.hitRegions[1].click)
        assertFalse(grid.hitRegions[1].enabled)
        assertTrue(grid.hitRegions.all { it.hover != null })
        assertEquals(listOf(5f, 23f), grid.hitRegions.map { it.x })
    }

    @Test fun lightweightTilesAllocateNoInputRegionsAndHiddenTilesDrawNothing() {
        val assets = UiAssets().importPng("test:tile", png())
        val grid = grid()
        grid.tile(Tile("visible", ItemSprite.Texture("test:tile"), zIndex = 4), 7, 9, 18, 18, assets)
        grid.tile(Tile("hidden", ItemSprite.Texture("test:tile"), visible = false), 0, 0, 18, 18, assets)
        assertTrue(grid.hitRegions.isEmpty())
        assertEquals(1, grid.layerBuilders.size)
        val command = grid.buildScene(base).commands.single()
        assertEquals(7f, command.x); assertEquals(9f, command.y); assertEquals(4, command.zIndex)
    }

    private val base = object : DialoGuiContext {
        override fun measureWidth(component: Component, lang: String) = 17f
        override fun move(pixels: Float): Component = Component.empty()
    }
    private val icons = IconProvider { if (it.isEmpty()) null else Component.text(it) }
    private fun grid() = GridBuilder(base).apply {
        renderOrder = GridRenderOrder.LAYER_MAJOR; interactionMode = GridInteractionMode.REGIONS
    }
    private fun png() = ByteArrayOutputStream().also { out ->
        val image = BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB); image.setRGB(0, 0, -1)
        ImageIO.write(image, "png", out)
    }.toByteArray()
    private fun player(id: UUID): Player = Proxy.newProxyInstance(Player::class.java.classLoader, arrayOf(Player::class.java)) { _, method, _ ->
        when (method.name) { "getUniqueId" -> id; "toString" -> id.toString(); else -> error(method.name) }
    } as Player
}
