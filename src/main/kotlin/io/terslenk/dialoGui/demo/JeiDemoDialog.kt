package io.terslenk.dialoGui.demo

import io.papermc.paper.datacomponent.DataComponentTypes
import io.papermc.paper.dialog.Dialog
import io.papermc.paper.registry.data.dialog.ActionButton
import io.papermc.paper.registry.data.dialog.DialogBase
import io.papermc.paper.registry.data.dialog.type.DialogType
import io.terslenk.dialoGui.assets.CreativeItemCatalog
import io.terslenk.dialoGui.assets.IconProvider
import io.terslenk.dialoGui.assets.ItemCatalog
import io.terslenk.dialoGui.assets.VanillaItemIcons
import io.terslenk.dialoGui.controls.PaginationState
import io.terslenk.dialoGui.controls.SubmissionGate
import io.terslenk.dialoGui.controls.TextControl
import io.terslenk.dialoGui.core.DialoGui
import io.terslenk.dialoGui.dialog.DialogSessions
import io.terslenk.dialoGui.dialog.PlayerUiRuntime
import io.terslenk.dialoGui.dialog.UiSession
import io.terslenk.dialoGui.items.GuiItem
import io.terslenk.dialoGui.items.ItemAppearance
import io.terslenk.dialoGui.items.PlayerInventorySnapshot
import io.terslenk.dialoGui.items.SmartItems
import io.terslenk.dialoGui.items.smartItemGrid
import io.terslenk.dialoGui.layout.BlobTileset
import io.terslenk.dialoGui.layout.GridAlignment
import io.terslenk.dialoGui.layout.GridComponent
import io.terslenk.dialoGui.layout.GridInteractionMode
import io.terslenk.dialoGui.layout.GridRenderOrder
import io.terslenk.dialoGui.layout.GuiInstance
import io.terslenk.dialoGui.layout.Tileset
import io.terslenk.dialoGui.layout.WidgetFonts
import io.terslenk.dialoGui.layout.gridComponent
import io.terslenk.dialoGui.layout.guiDefinition
import io.terslenk.dialoGui.layout.iconShift
import io.terslenk.dialoGui.layout.widgets
import io.terslenk.dialoGui.state.MutableState
import io.terslenk.dialoGui.state.PagedDataSource
import io.terslenk.dialoGui.viewport.PlayerViewport
import io.terslenk.dialoGui.viewport.PlayerViewportStore
import net.kyori.adventure.key.Key
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.event.ClickEvent
import net.kyori.adventure.text.event.HoverEvent
import net.kyori.adventure.text.format.NamedTextColor
import net.kyori.adventure.text.format.ShadowColor
import net.kyori.adventure.text.format.TextColor
import org.bukkit.Registry
import org.bukkit.entity.Player
import org.bukkit.inventory.ItemType
import org.bukkit.plugin.java.JavaPlugin

/** Item browser using pixel-positioned widgets. Prepare resources before writing the pack. */
class JeiDemoDialog(
    private val gui: DialoGui,
    private val fonts: WidgetFonts,
    private val icons: IconProvider = IconProvider { null },
    private val sourceItems: List<String>? = null,
    private val interactions: GridInteractionMode = GridInteractionMode.GLYPHS,
    private val sessions: DialogSessions = DialogSessions(),
    private val suppliedRuntime: PlayerUiRuntime? = null,
    private val viewports: PlayerViewportStore? = null,
    private val onCalibrate: ((Player, () -> Unit) -> Unit)? = null
) {

    /**
     * Responsive JEI layout computed from a player's [PlayerViewport].
     * Adapts across all 16 width presets (`280px`..`880px`) without horizontal overflow:
     * - `< 320px`: tabbed single-panel view (Inventory / JEI toggle).
     * - `320px..399px`: compact side-by-side (`5..7` dynamic JEI columns).
     * - `400px..639px`: full 9-column imported JEI + Inventory, smoothly centering as width grows.
     * - `640px`: classic centered layout (`leftSpacer = 220`, `gap = 40`, `9` columns).
     * - `680px..880px`: centered Inventory + expanded dynamic JEI (`10..15` columns).
     */
    data class JeiLayoutPlan(
        val viewportWidth: Int,
        val jeiColumns: Int,
        val leftSpacer: Int,
        val gap: Int,
        val tabbed: Boolean
    ) {
        val inventoryWidth: Int get() = INVENTORY_WIDTH
        val jeiWidth: Int get() = jeiColumns * CELL
        val totalWidth: Int
            get() = if (tabbed) maxOf(inventoryWidth, jeiWidth)
            else leftSpacer + inventoryWidth + gap + jeiWidth

        companion object {
            const val INVENTORY_WIDTH = 180
            /** 20px ScrollableLayout scrollbar reserve + 8px GridBuilder MESSAGE_PADDING. */
            const val DIALOG_CHROME_WIDTH = PlayerViewport.DEFAULT_MARGIN + 8
            const val MIN_DYNAMIC_COLUMNS = 5
            const val MAX_DYNAMIC_COLUMNS = 15

            fun forViewport(viewport: PlayerViewport): JeiLayoutPlan {
                val w = viewport.width
                if (w < 320) {
                    return JeiLayoutPlan(w, jeiColumns = COLUMNS, leftSpacer = 0, gap = 0, tabbed = true)
                }
                if (w < 400) {
                    val gap = if (w < 360) 8 else 12
                    val cols = ((w - DIALOG_CHROME_WIDTH - INVENTORY_WIDTH - gap) / CELL).coerceIn(MIN_DYNAMIC_COLUMNS, COLUMNS)
                    return JeiLayoutPlan(w, jeiColumns = cols, leftSpacer = 0, gap = gap, tabbed = false)
                }
                if (w < 640) {
                    val gap = if (w < 440) 8 else 20
                    val availableSpacer = (w - DIALOG_CHROME_WIDTH - INVENTORY_WIDTH - gap - COLUMNS * CELL).coerceAtLeast(0)
                    val centeredSpacer = minOf(availableSpacer, COLUMNS * CELL + gap)
                    return JeiLayoutPlan(w, jeiColumns = COLUMNS, leftSpacer = centeredSpacer, gap = gap, tabbed = false)
                }
                val gap = 32
                val cols = ((w - DIALOG_CHROME_WIDTH - INVENTORY_WIDTH - 2 * gap) / (2 * CELL))
                    .coerceIn(COLUMNS, MAX_DYNAMIC_COLUMNS)
                val leftSpacer = cols * CELL + gap
                return JeiLayoutPlan(w, jeiColumns = cols, leftSpacer = leftSpacer, gap = gap, tabbed = false)
            }
        }
    }

    companion object {
        private val SEARCH_WHITESPACE = Regex("\\s+")
        const val ROW_HEIGHT = 18
        const val CELL = 20
        const val COLUMNS = 9

        /** Match the actual item-layer Y/size from the editable JSON during icon asset baking. */
        fun importedItemIconShift(): Int {
            val region = ImportedJeiProjectLayout.load().itemGrid
            return iconShift(region.y, region.width)
        }

        fun allItemIds(): List<String> =
            CreativeItemCatalog.load(Registry.ITEM.filter { it != ItemType.AIR }.map { it.key().asString() })
                .category(ItemCatalog.ALL).items
    }

    // ---- layout (GUI pixels) -------------------------------------------------------------
    // The actual user-edited v3 project is bundled in the plugin JAR. No hand-drawn
    // inventory or 9-column JEI panels: each non-item visual layer comes from that JSON.
    private val importedLayout by lazy { ImportedJeiProjectLayout.load() }

    private val gray = TextColor.color(0x8b8b8b)

    // ---- textures ------------------------------------------------------------------------
    private val fontKey = Key.key("dialo_gui:default")

    private fun tileset(start: Char) = BlobTileset(
        BlobTileset.fromUnicodeBlock(start, fontKey).tiles
            .map { it.shadowColor(ShadowColor.none()) }
            .toTypedArray()
    )

    private val mainField = tileset('\uE000')
    private val subField = tileset('\uE100')

    // ---- data ----------------------------------------------------------------------------
    private val items: List<String> by lazy { sourceItems ?: allItemIds() }

    private val itemTypes: Map<String, ItemType> by lazy {
        Registry.ITEM.filter { it != ItemType.AIR }.associateBy { it.key().asString() }
    }

    private fun hover(id: String): HoverEvent<Component> {
        val name = itemTypes[id]?.let {
            it.getDefaultData(DataComponentTypes.ITEM_NAME)
                ?: Component.translatable(it.translationKey())
        } ?: Component.text(id)
        return HoverEvent.showText(name.appendNewline().append(Component.text(id, NamedTextColor.DARK_GRAY)))
    }

    private fun filterItems(source: List<String>, query: String): List<String> {
        val terms = query.lowercase().trim().split(SEARCH_WHITESPACE).filter { it.isNotEmpty() }
        if (terms.isEmpty()) return source
        return source.filter { id ->
            val name = id.removePrefix("minecraft:")
            terms.all { it in name }
        }
    }

    private enum class Action { PREVIOUS, NEXT, SEARCH, CLEAR, INSPECT, BACK, FILTER, APPLY_SEARCH, TOGGLE_TAB, CALIBRATE }
    private enum class CompactTab { JEI, INVENTORY }

    private val searchInput = TextControl("q", "Search", maxLength = 256)

    private val runtime by lazy { suppliedRuntime ?: PlayerUiRuntime(JavaPlugin.getProvidingPlugin(JeiDemoDialog::class.java), sessions) }
    private sealed interface View {
        data object Browser : View
        data class ItemRecipe(val id: String) : View
    }

    // ---- public API ----------------------------------------------------------------------
    fun open(player: Player, query: String = "", page: Int = 0) {
        val viewport = viewports?.get(player) ?: PlayerViewport.DEFAULT
        val liveColumns: () -> Int = { JeiLayoutPlan.forViewport(viewports?.get(player) ?: PlayerViewport.DEFAULT).jeiColumns }
        runtime.open(player) { ui ->
            val view = ui.state<View>(View.Browser)
            val compactTab = ui.state(CompactTab.JEI)
            val browser = ui.attach(jeiDefinition.instantiate(newBrowserState(query, page, liveColumns()).copy(
                columnsFor = liveColumns,
                onInspect = { _, id -> view.set(View.ItemRecipe(id)) }
            )))
            // A viewer-specific, read-only snapshot, refreshed once per rendered frame.
            val inventory = ui.provider { PlayerInventorySnapshot.capture(player.inventory) }
            val inventoryGui = ui.attach(inventoryDefinition.instantiate().bind(inventory))
            ui.start {
                val activeViewport = viewports?.get(player) ?: viewport
                val activePlan = JeiLayoutPlan.forViewport(activeViewport)
                when (val screen = view.read()) {
                    View.Browser -> build(inventoryGui, browser, ui, activeViewport, activePlan, compactTab)
                    is View.ItemRecipe -> itemDetailsDialog(ui, browser, view, screen.id, activeViewport)
                }
            }
        }
    }

    /** Inspection preserves the browser instance's page/query and never grants items. */
    private fun itemDetailsDialog(
        ui: UiSession<Dialog>,
        browser: GuiInstance<BrowserState>,
        view: MutableState<View>,
        id: String,
        viewport: PlayerViewport = PlayerViewport.DEFAULT
    ): Dialog {
        val scope = ui.scope("jei/details")
        val displayName = itemTypes[id]?.let { type ->
            type.getDefaultData(DataComponentTypes.ITEM_NAME)
                ?: Component.translatable(type.translationKey())
        } ?: Component.text(id)
        val back = scope.action(Action.BACK, id) { view.set(View.Browser) }
        val filter = scope.action(Action.FILTER, id) {
            ui.batch {
                browser.update { it.copy(query = id.substringAfter(':'), page = 0) }
                view.set(View.Browser)
            }
        }
        val safeWidth = viewport.safeContentWidth().coerceAtMost(300)
        val buttonCols = if (safeWidth >= 300) 2 else 1
        val buttonWidth = if (buttonCols == 2) 148 else safeWidth.coerceAtMost(220)
        return gui.buildDialog(displayName) {
            afterAction = DialogBase.DialogAfterAction.NONE
            type = DialogType.multiAction(listOf(
                ActionButton.create(Component.text("Back to JEI"), null, buttonWidth, back),
                ActionButton.create(Component.text("Filter to this item"), null, buttonWidth, filter)
            ), null, buttonCols)
            body {
                plainMessage(Component.text("Item ID: $id"), safeWidth)
                plainMessage(Component.text("No Recipe Dialog has been added yet."), safeWidth)
            }
        }
    }

    /** Prepare all layout states before writing context, widget fonts, and icon resources. */
    fun prepareResources() {
        build()
        build("__dialo_gui_no_matching_items__")
        // Resource packs are generated before a player opens JEI. Pre-register
        // every inventory amount-label font even when no player is online.
        build("", 0, PlayerInventorySnapshot.FONT_WARMUP, PlayerViewport.DEFAULT)
        // Warm up dynamic JEI column layouts (narrow + ultrawide) so header/empty fonts exist in the pack.
        build("", 0, PlayerInventorySnapshot.EMPTY, PlayerViewport(320))
        build("__dialo_gui_no_matching_items__", 0, PlayerInventorySnapshot.EMPTY, PlayerViewport(320))
        build("", 0, PlayerInventorySnapshot.EMPTY, PlayerViewport(880))
    }

    /** Resource/layout preview only; use [open] to bind interactive callbacks to a player. */
    fun build(query: String = "", page: Int = 0, viewport: PlayerViewport = PlayerViewport.DEFAULT): Dialog =
        build(query, page, PlayerInventorySnapshot.EMPTY, viewport)

    private data class BrowserState(
        val data: PagedDataSource<String>,
        val query: String = "",
        val page: Int = 0,
        val columns: Int = COLUMNS,
        val columnsFor: (() -> Int)? = null,
        val onSearch: (Player) -> Unit = {},
        val onInspect: (Player, String) -> Unit = { _, _ -> }
    ) {
        fun activeColumns(): Int = columnsFor?.invoke() ?: columns
    }

    private fun newBrowserState(query: String = "", page: Int = 0, columns: Int = COLUMNS) =
        BrowserState(PagedDataSource(items, ::filterItems), query, page, columns)

    private fun pageSizeFor(columns: Int): Int = columns * importedLayout.itemGrid.rows

    private fun browserActions(browser: GuiInstance<BrowserState>): Map<String, ImportedJeiProjectLayout.BrowserAction> {
        val state = browser.state
        val pageSize = pageSizeFor(state.activeColumns())
        val page = state.data.page(state.query, state.page, pageSize)
        val controls = browser.scope("controls")
        fun click(action: Action, enabled: Boolean = true, block: (Player) -> Unit): ClickEvent<*>? =
            if (!enabled) null else controls?.click(action) { block(it.player) }
        fun step(delta: Int) = browser.update {
            val latest = it.data.page(it.query, it.page, pageSizeFor(it.activeColumns()))
            val navigation = PaginationState(latest.index, latest.pages)
            it.copy(page = if (delta < 0) navigation.previous().index else navigation.next().index)
        }
        val onPrev = click(Action.PREVIOUS, page.index > 0) { step(-1) }
        val onNext = click(Action.NEXT, page.index < page.pages - 1) { step(1) }
        val onSearch = click(Action.SEARCH) { state.onSearch(it) }
        val onClear = click(Action.CLEAR, state.query.isNotEmpty()) { browser.update { it.copy(query = "", page = 0) } }
        return mapOf(
            "jei_prev" to ImportedJeiProjectLayout.BrowserAction(onPrev, page.index > 0, "Previous page"),
            "jei_next" to ImportedJeiProjectLayout.BrowserAction(onNext, page.index < page.pages - 1, "Next page"),
            "jei_search" to ImportedJeiProjectLayout.BrowserAction(onSearch, true, "Search item IDs"),
            "jei_clear" to ImportedJeiProjectLayout.BrowserAction(onClear, state.query.isNotEmpty(), "Clear search")
        )
    }

    private class ClickableTileset(
        private val base: Tileset,
        private val state: ImportedJeiProjectLayout.BrowserAction,
        private val tooltip: String
    ) : Tileset {
        override fun getTile(
            n: Boolean, w: Boolean, e: Boolean, s: Boolean,
            nw: Boolean, ne: Boolean, sw: Boolean, se: Boolean
        ): Component = base.getTile(n, w, e, s, nw, ne, sw, se)
            .clickEvent(if (state.enabled) state.click else null)
            .hoverEvent(Component.text(tooltip))
    }

    /**
     * Dynamically builds a JEI panel of [columns] width (`5..15`) matching the exact visual
     * style and row geometry of the 9-column imported editor layout.
     */
    internal fun dynamicJeiStructure(
        columns: Int,
        actions: Map<String, ImportedJeiProjectLayout.BrowserAction>
    ): GridComponent = gridComponent("dialo_gui:dynamic_jei_$columns") {
        val buttonCols = if (columns >= 7) 2 else 1
        val middleCols = columns - 2 * buttonCols
        val prevAction = actions.getValue("jei_prev")
        val nextAction = actions.getValue("jei_next")
        val prevToken = '\uF000'
        val nextToken = '\uF001'
        val headerRow = prevToken.toString().repeat(buttonCols) +
            "S".repeat(middleCols) +
            nextToken.toString().repeat(buttonCols)

        layer {
            id = "JEI / JEI header"
            defaultCharWidth = CELL
            rowHeight = CELL
            renderWidth = CELL
            renderHeight = CELL
            offsetX = 0
            offsetY = 0
            structure(headerRow)
            autoTile('S', subField)
            autoTile(prevToken, ClickableTileset(mainField, prevAction, prevAction.tooltip))
            autoTile(nextToken, ClickableTileset(mainField, nextAction, nextAction.tooltip))
        }

        val buttons = listOf(
            Triple("jei_prev", 0, prevAction),
            Triple("jei_next", (buttonCols + middleCols) * CELL, nextAction)
        )
        for ((key, x, state) in buttons) {
            val width = buttonCols * CELL
            if (interactions == GridInteractionMode.REGIONS) {
                hitRegion(
                    key, x, 0, width, CELL,
                    enabled = state.enabled,
                    click = state.click,
                    hover = HoverEvent.showText(Component.text(state.tooltip))
                )
            } else {
                for (row in 0..1) {
                    if (row * 18 + 9 < CELL && row * 18 + 18 > 0) {
                        hitbox(row, x, width) { c ->
                            c.clickEvent(if (state.enabled) state.click else null)
                                .hoverEvent(Component.text(state.tooltip))
                        }
                    }
                }
            }
        }

        layer {
            id = "JEI / JEI panel"
            defaultCharWidth = CELL
            rowHeight = CELL
            renderWidth = CELL
            renderHeight = CELL
            offsetX = 0
            offsetY = CELL
            val bodyRow = "S".repeat(columns)
            structure(*Array(13) { bodyRow })
            autoTile('S', subField)
        }
    }

    private val inventoryDefinition by lazy {
        guiDefinition("dialo_gui:inventory", { PlayerInventorySnapshot.EMPTY }) { instance ->
            val inventory = instance.state
            include(importedLayout.createInventory(mainField, subField), instanceId = "structure")
            widgets(fonts) {
                // The player inventory isn't an editable Bukkit inventory here:
                // these are read-only bitmap icon overlays in the imported slots.
                fun playerSlots(
                    name: String, region: ImportedJeiProjectLayout.ItemGrid,
                    stacks: List<PlayerInventorySnapshot.Slot?>
                ) {
                    require(stacks.size == region.columns * region.rows)
                    val alignedIcons = if (icons is VanillaItemIcons)
                        icons.forShift(region.iconY(0)) else icons
                    val model = instance.remember("items-$name") {
                        SmartItems<PlayerInventorySnapshot.Slot>("inventory/$name", region.columns, region.rows) { context ->
                            val stack = context.data
                            val nameComponent = itemTypes[stack.itemId]?.let {
                                it.getDefaultData(DataComponentTypes.ITEM_NAME)
                                    ?: Component.translatable(it.translationKey())
                            } ?: Component.text(stack.itemId)
                            ItemAppearance(iconId = stack.itemId, tooltip = nameComponent.appendNewline().append(
                                Component.text("${stack.amount} × ${stack.itemId}", NamedTextColor.DARK_GRAY)))
                        }
                    }
                    val resolved = model.resolve(stacks.mapIndexed { index, stack ->
                        stack?.let { GuiItem("$name/$index", it, enabled = false) }
                    })
                    val rowIcon: ((String, Int) -> Component?)? =
                        if (icons is VanillaItemIcons) { id, row -> icons.forShift(region.iconY(row)).icon(id) } else null
                    smartItemGrid(region.x, region.y, region.columns, region.rows,
                        resolved, alignedIcons, iconAtRow = rowIcon)
                    // Display stack amounts like a normal inventory, without granting
                    // click events or modifying the player's real ItemStacks.
                    stacks.forEachIndexed { i, stack ->
                        if (stack != null && stack.amount > 1) {
                            val slotX = region.x + (i % region.columns) * 18
                            val slotY = region.y + (i / region.columns) * 18
                            label(slotX + 4, slotY + 8, 14,
                                stack.amount.toString(), height = 14,
                                align = GridAlignment.RIGHT, shadow = true)
                        }
                    }
                }
                val slots = importedLayout.inventorySlots
                playerSlots("armor", slots.armor, inventory.armor)
                playerSlots("offhand", slots.offhand, inventory.offhand)
                playerSlots("storage", slots.storage, inventory.storage)
                playerSlots("hotbar", slots.hotbar, inventory.hotbar)
            }
        }
    }

    private val jeiDefinition by lazy {
        guiDefinition("dialo_gui:jei", { newBrowserState() }) { instance ->
            val state = instance.state
            val cols = state.activeColumns()
            val query = state.query
            val pageSize = pageSizeFor(cols)
            val page = state.data.page(query, state.page, pageSize)
            val current = page.index
            val pages = page.pages
            val slice = page.items
            val actions = browserActions(instance)
            val importedItemRegion = importedLayout.itemGrid.let { it.copy(x = it.x - importedLayout.jeiOriginX) }
            val useImported = cols == COLUMNS
            val itemRegion = if (useImported) importedItemRegion else importedItemRegion.copy(
                x = (cols * CELL - cols * 18) / 2,
                columns = cols
            )
            // Use the exact imported editor structure for the 9-column layout; reflow dynamically otherwise.
            val structure = if (useImported) {
                importedLayout.createJei(mainField, subField, actions, includeLegacySearch = false)
            } else {
                dynamicJeiStructure(cols, actions)
            }
            include(structure, instanceId = "structure")
            val model = instance.remember("catalog-$cols") {
                SmartItems<String>("jei/catalog", itemRegion.columns, itemRegion.rows) { context ->
                    ItemAppearance(iconId = context.data, tooltip = hover(context.data).value())
                }
            }
            val resolved = model.resolve(slice.map { id -> GuiItem(id, id, onClick = { event ->
                state.onInspect(event.event.player, event.context.data)
            }) })
            widgets(fonts) {
                val catalogIcons = icons as? VanillaItemIcons
                val catalogAtRow: ((String, Int) -> Component?)? =
                    if (catalogIcons != null) { id, row ->
                        catalogIcons.forShift(itemRegion.iconY(row)).icon(id)
                    } else null
                smartItemGrid(itemRegion.x, itemRegion.y, itemRegion.columns, itemRegion.rows,
                    resolved, icons,
                    onClick = { item -> model.click(item.context.id, instance.scope("catalog-${item.context.slotIndex}")) },
                    iconAtRow = catalogAtRow)

                fun decorateAction(action: ImportedJeiProjectLayout.BrowserAction?): (Component) -> Component = { text ->
                    if (action == null) text else text
                        .clickEvent(if (action.enabled) action.click else null)
                        .hoverEvent(Component.text(action.tooltip))
                }

                if (useImported) {
                    // Search... and X were editor labels, not native buttons.
                    for (templateLabel in importedLayout.browserLabels(includeLegacySearch = false)) {
                        val action = importedLayout.labelAction(templateLabel, actions)
                        val value = when (templateLabel.actionKey) {
                            "jei_prev" -> "<"
                            "jei_next" -> ">"
                            else -> if (Regex("\\d+/\\d+").matches(templateLabel.text))
                                "${current + 1}/$pages" else templateLabel.text
                        }
                        val color = when (templateLabel.actionKey) {
                            "jei_prev" -> if (current > 0) TextColor.color(0xffffff) else TextColor.color(0x555555)
                            "jei_next" -> if (current < pages - 1) TextColor.color(0xffffff) else TextColor.color(0x555555)
                            else -> templateLabel.color
                        }
                        labelAt(templateLabel.x - importedLayout.jeiOriginX, templateLabel.y, templateLabel.width, value,
                            align = templateLabel.alignment,
                            color = color, style = decorateAction(action))
                    }
                } else {
                    val buttonCols = if (cols >= 7) 2 else 1
                    val middleCols = cols - 2 * buttonCols
                    val prevColor = if (current > 0) TextColor.color(0xffffff) else TextColor.color(0x555555)
                    val nextColor = if (current < pages - 1) TextColor.color(0xffffff) else TextColor.color(0x555555)
                    labelAt(0, 6, buttonCols * CELL, "<",
                        align = GridAlignment.CENTER, color = prevColor, style = decorateAction(actions["jei_prev"]))
                    labelAt(buttonCols * CELL, 6, middleCols * CELL, "${current + 1}/$pages",
                        align = GridAlignment.CENTER, color = TextColor.color(0xffffff))
                    labelAt((buttonCols + middleCols) * CELL, 6, buttonCols * CELL, ">",
                        align = GridAlignment.CENTER, color = nextColor, style = decorateAction(actions["jei_next"]))
                }

                if (slice.isEmpty()) {
                    // Keep the text baseline on a whole 18px row to avoid
                    // creating an invalid upward-shifted vanilla bitmap font.
                    label(itemRegion.x, ROW_HEIGHT * 7,
                        itemRegion.columns * 18, "No matching items", color = gray)
                }
            }
        }
    }

    private fun build(
        query: String,
        page: Int,
        inventory: PlayerInventorySnapshot,
        viewport: PlayerViewport
    ): Dialog {
        val plan = JeiLayoutPlan.forViewport(viewport)
        return build(
            inventoryDefinition.instantiate(inventory),
            jeiDefinition.instantiate(newBrowserState(query, page, plan.jeiColumns)),
            ui = null,
            viewport = viewport,
            plan = plan,
            compactTab = null
        )
    }

    private fun build(
        inventory: GuiInstance<PlayerInventorySnapshot>,
        browser: GuiInstance<BrowserState>,
        ui: UiSession<Dialog>? = null,
        viewport: PlayerViewport = PlayerViewport.DEFAULT,
        plan: JeiLayoutPlan = JeiLayoutPlan.forViewport(viewport),
        compactTab: MutableState<CompactTab>? = null
    ): Dialog {
        val state = browser.state
        val submitGate = SubmissionGate()
        val apply = ui?.scope("jei/inline-search")?.submit(Action.APPLY_SEARCH,
            read = { response -> searchInput.read(response, state.query) }) { event ->
            submitGate.run { browser.update { it.copy(query = event.value, page = 0) } }
        }

        val footerButtons = mutableListOf<ActionButton>()
        val activeTab = compactTab?.read() ?: CompactTab.JEI
        val buttonWidth = if (plan.tabbed) 124 else 140
        footerButtons += ActionButton.create(Component.text("Apply Search"), null, buttonWidth, apply)

        if (plan.tabbed) {
            val toggleAction = ui?.scope("jei/tab")?.action(Action.TOGGLE_TAB) {
                compactTab?.set(if (activeTab == CompactTab.JEI) CompactTab.INVENTORY else CompactTab.JEI)
            }
            val toggleLabel = if (activeTab == CompactTab.JEI) "View: Inventory" else "View: JEI"
            footerButtons += ActionButton.create(Component.text(toggleLabel), null, buttonWidth, toggleAction)
        }

        if (onCalibrate != null) {
            val calibrateAction = ui?.scope("jei/calibrate")?.action(Action.CALIBRATE) { event ->
                val currentQuery = browser.state.query
                val currentPage = browser.state.page
                onCalibrate.invoke(event.player) { open(event.player, currentQuery, currentPage) }
            }
            footerButtons += ActionButton.create(
                Component.text("Scale (${viewport.width}px)"),
                Component.text("Calibrate dialog size for your screen & GUI scale.", NamedTextColor.GRAY),
                if (plan.tabbed) 124 else 110,
                calibrateAction
            )
        }

        val footerColumns = if (plan.tabbed) 2 else footerButtons.size.coerceAtMost(3)
        val searchWidth = viewport.safeContentWidth().coerceIn(160, 240)
        val adaptiveSearch = TextControl("q", "Search", width = searchWidth, maxLength = 256)

        return gui.buildDialog(Component.text(importedLayout.title)) {
            afterAction = DialogBase.DialogAfterAction.NONE
            type = DialogType.multiAction(footerButtons, null, footerColumns)

            body {
                grid {
                    rowHeight = ROW_HEIGHT
                    renderOrder = GridRenderOrder.LAYER_MAJOR
                    interactionMode = interactions
                    if (plan.tabbed) {
                        if (activeTab == CompactTab.INVENTORY) {
                            include(inventory, x = 0, instanceId = "inventory")
                        } else {
                            include(browser, x = 0, instanceId = "jei")
                        }
                    } else {
                        include(inventory, x = plan.leftSpacer, instanceId = "inventory")
                        include(
                            browser,
                            x = plan.leftSpacer + JeiLayoutPlan.INVENTORY_WIDTH + plan.gap,
                            instanceId = "jei"
                        )
                    }
                }
            }
            input(requireNotNull(adaptiveSearch.input(state.query.take(adaptiveSearch.maxLength))))
        }
    }
}
