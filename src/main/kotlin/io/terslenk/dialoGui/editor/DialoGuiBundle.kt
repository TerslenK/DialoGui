package io.terslenk.dialoGui.editor

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import io.papermc.paper.dialog.Dialog
import io.papermc.paper.dialog.DialogResponseView
import io.papermc.paper.registry.data.dialog.ActionButton
import io.papermc.paper.registry.data.dialog.DialogBase.DialogAfterAction
import io.papermc.paper.registry.data.dialog.action.DialogAction
import io.papermc.paper.registry.data.dialog.action.DialogActionCallback
import io.papermc.paper.registry.data.dialog.input.DialogInput
import io.papermc.paper.registry.data.dialog.input.SingleOptionDialogInput
import io.papermc.paper.registry.data.dialog.type.DialogType
import io.terslenk.dialoGui.assets.DialoGuiPack
import io.terslenk.dialoGui.assets.IconProvider
import io.terslenk.dialoGui.assets.UiAssetBundle
import io.terslenk.dialoGui.dialog.DialoGuiDialogs
import io.terslenk.dialoGui.dialog.PlayerUiRuntime
import io.terslenk.dialoGui.layout.GridAlignment
import io.terslenk.dialoGui.layout.GridBuilder
import io.terslenk.dialoGui.layout.GridInteractionMode
import io.terslenk.dialoGui.layout.GridRenderOrder
import io.terslenk.dialoGui.layout.getTile
import io.terslenk.dialoGui.layout.widgets
import net.kyori.adventure.key.Key
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.event.ClickCallback
import net.kyori.adventure.text.event.ClickEvent
import net.kyori.adventure.text.event.HoverEvent
import net.kyori.adventure.text.format.NamedTextColor
import net.kyori.adventure.text.format.ShadowColor
import net.kyori.adventure.text.format.TextColor
import net.kyori.adventure.text.format.TextDecoration
import net.kyori.adventure.text.minimessage.MiniMessage
import org.bukkit.Material
import org.bukkit.entity.Player
import org.bukkit.inventory.ItemStack
import org.bukkit.plugin.Plugin
import java.io.File
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.Path
import java.security.MessageDigest
import java.time.Duration
import java.util.HexFormat
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.ceil

/**
 * Event delivered to action handlers registered on a [DialoGuiBundle].
 *
 * - For Paper dialog footer/action buttons, [response] contains submitted dialog input values.
 * - For grid buttons, item cells, and interactive labels, [response] is `null`.
 * - For linked component projects, [state] and [setState] expose the enclosing component instance state.
 * - Call [openScreen] with any screen ID or external ID to navigate within the bundle (or via [DialoGuiDialogs]).
 */
data class BundleActionEvent(
    val player: Player,
    val key: String,
    val screenId: String,
    val response: DialogResponseView? = null,
    val openScreen: (String) -> Boolean = { false },
    val state: Map<String, Any> = emptyMap(),
    val setState: ((String, Any) -> Unit)? = null
)

/**
 * Unified runtime loader for `.dialog` bundles exported from the DialoGui web editor.
 *
 * Supports all three bundle layouts seamlessly:
 * 1. **Linked Component Studio projects** (`ui-project.json`) — delegated to [EditorProjectRuntime].
 * 2. **Multi-screen editor bundles** (`screens.json`) — full Paper dialog metadata, inputs + conditional
 *    routes, `LAYER_MAJOR` + `REGIONS` hitboxes, named `UiAssets`, and collision-safe embedded labels.
 * 3. **Single-screen editor bundles** (`dialog.json`) — backwards-compatible with every `.dialog` export.
 *
 * Embedded label and brush fonts are automatically namespaced per bundle hash before being registered
 * on [DialoGuiPack], allowing multiple bundles to coexist safely in one resource pack.
 */
class DialoGuiBundle private constructor(
    private val pack: DialoGuiPack,
    private val icons: IconProvider,
    val linkedRuntime: EditorProjectRuntime?,
    private val screens: List<ScreenSpec>,
    private val initialScreenId: String,
    private val sharedBrushes: List<JsonObject>,
    private val brushFontKey: Key?,
    private val screenLabelFonts: Map<String, Key>
) {
    private data class ScreenSpec(
        val id: String,
        val name: String,
        val externalId: String,
        val data: JsonObject,
        val labelFontName: String
    )

    private val handlers = ConcurrentHashMap<String, (BundleActionEvent) -> Unit>()
    @Volatile
    private var fallbackHandler: ((BundleActionEvent) -> Unit)? = null

    private val screensById: Map<String, ScreenSpec> = screens.associateBy { it.id }
    private val screensByExternalId: Map<String, ScreenSpec> = screens.associateBy { it.externalId }

    /** True when this bundle runs through [EditorProjectRuntime] (linked component workspace). */
    val isLinkedProject: Boolean get() = linkedRuntime != null

    /** Default screen ID opened when calling [open] without an explicit screen argument. */
    val initialScreen: String get() = linkedRuntime?.plan?.initialScreen ?: initialScreenId

    /** Ordered list of screen IDs contained in this bundle. */
    val screenIds: List<String> get() = linkedRuntime?.plan?.screens?.keys?.toList() ?: screens.map { it.id }

    /** Mapping from internal screen ID to stable external dialog ID (e.g. `dialo_gui:screen_1`). */
    val externalIds: Map<String, String> = linkedRuntime?.plan?.screens?.keys?.associateWith { "dialo_gui:$it" }
        ?: screens.associate { it.id to it.externalId }

    /** Callback keys discovered across all screens (or declared by the linked project). */
    val callbackKeys: Set<String> = linkedRuntime?.plan?.callbacks?.toSet()
        ?: collectCallbackKeys(screens)

    private val actionOptions: ClickCallback.Options = ClickCallback.Options.builder()
        .uses(ClickCallback.UNLIMITED_USES)
        .lifetime(Duration.ofMinutes(30))
        .build()

    /** Register a handler for a specific callback key (button, item, label, dialog action, or studio route). */
    fun onAction(key: String, handler: (BundleActionEvent) -> Unit): DialoGuiBundle {
        require(key.isNotBlank()) { "Callback key cannot be blank" }
        handlers[key] = handler
        linkedRuntime?.onAction?.set(key) { editorAction ->
            handler(
                BundleActionEvent(
                    player = editorAction.player,
                    key = editorAction.route,
                    screenId = editorAction.instancePath,
                    response = null,
                    openScreen = { target -> open(editorAction.player, target) },
                    state = editorAction.state,
                    setState = editorAction.setValue
                )
            )
        }
        return this
    }

    /** Register a catch-all handler invoked when no specific [onAction] handler is registered for a key. */
    fun onAnyAction(handler: (BundleActionEvent) -> Unit): DialoGuiBundle {
        fallbackHandler = handler
        linkedRuntime?.let { rt ->
            for (key in rt.plan.callbacks) {
                if (!handlers.containsKey(key)) {
                    rt.onAction[key] = { editorAction ->
                        (handlers[key] ?: fallbackHandler)?.invoke(
                            BundleActionEvent(
                                player = editorAction.player,
                                key = editorAction.route,
                                screenId = editorAction.instancePath,
                                response = null,
                                openScreen = { target -> open(editorAction.player, target) },
                                state = editorAction.state,
                                setState = editorAction.setValue
                            )
                        )
                    }
                }
            }
        }
        return this
    }

    /**
     * Warm all lazy fonts, named texture variants, and widget fonts across every screen.
     * Call this BEFORE calling [DialoGuiPack.writeZip] or [DialoGuiPack.writeResources].
     */
    fun prepareResources(): DialoGuiBundle {
        if (linkedRuntime != null) {
            linkedRuntime.prepareResources()
        } else {
            for (screen in screens) {
                previewGrid(screen.id).build()
            }
        }
        return this
    }

    /**
     * Build the underlying [GridBuilder] for [screen] without invoking Paper's [Dialog.create] registry.
     * Useful for resource warming, geometry inspection, and unit tests.
     */
    internal fun previewGrid(screen: String = initialScreen): GridBuilder {
        if (linkedRuntime != null) return linkedRuntime.previewGrid(screen)
        val spec = resolveScreen(screen)
            ?: throw IllegalArgumentException("Unknown screen '$screen'. Available: ${screenIds.joinToString()}")
        return GridBuilder(pack.context).apply {
            buildScreenGrid(this, spec)
        }
    }

    /**
     * Build a Paper [Dialog] for the given screen ID or external ID.
     * Note: Linked component projects manage per-player reactive sessions via [open] instead.
     */
    fun buildDialog(screen: String = initialScreen): Dialog {
        require(linkedRuntime == null) {
            "Linked component projects require per-player sessions; call open(player, screen) instead of buildDialog()."
        }
        val spec = resolveScreen(screen)
            ?: throw IllegalArgumentException("Unknown screen '$screen'. Available: ${screenIds.joinToString()}")
        return buildScreenDialog(spec)
    }

    /**
     * Register all non-linked screens in [DialoGuiDialogs] under their stable external IDs
     * so external plugins or cross-bundle navigation can open them by ID.
     */
    fun registerAll(): DialoGuiBundle {
        if (linkedRuntime == null) {
            for (spec in screens) {
                DialoGuiDialogs.register(spec.externalId, buildScreenDialog(spec))
            }
        }
        return this
    }

    /**
     * Open a screen from this bundle (matching either screen ID or external ID) for [player].
     * Falls back to [DialoGuiDialogs.open] when [screen] is a namespaced external dialog ID
     * outside this bundle.
     */
    fun open(player: Player, screen: String = initialScreen): Boolean {
        if (linkedRuntime != null) {
            if (screen in linkedRuntime.plan.screens) {
                ensureLinkedCallbacksBound()
                linkedRuntime.open(player, screen)
                return true
            }
            return DialoGuiDialogs.open(player, screen)
        }
        val spec = resolveScreen(screen)
        if (spec != null) {
            player.showDialog(buildScreenDialog(spec))
            return true
        }
        return DialoGuiDialogs.open(player, screen)
    }

    /** Refresh an active linked component session for [player] (no-op for static screen bundles). */
    fun refresh(player: Player) {
        linkedRuntime?.refresh(player)
    }

    /** Close an active linked component session for [player] (no-op for static screen bundles). */
    fun close(player: Player) {
        linkedRuntime?.close(player)
    }

    private fun ensureLinkedCallbacksBound() {
        val rt = linkedRuntime ?: return
        val fb = fallbackHandler ?: return
        for (key in rt.plan.callbacks) {
            if (key !in rt.onAction) {
                rt.onAction[key] = { editorAction ->
                    (handlers[key] ?: fb).invoke(
                        BundleActionEvent(
                            player = editorAction.player,
                            key = editorAction.route,
                            screenId = editorAction.instancePath,
                            response = null,
                            openScreen = { target -> open(editorAction.player, target) },
                            state = editorAction.state,
                            setState = editorAction.setValue
                        )
                    )
                }
            }
        }
    }

    private fun resolveScreen(idOrExternal: String): ScreenSpec? =
        screensById[idOrExternal] ?: screensByExternalId[idOrExternal]

    private fun buildScreenDialog(spec: ScreenSpec): Dialog {
        val data = spec.data
        val dialogObj = data.obj("dialog")
        val titleComp = parseTitle(dialogObj?.obj("title"), spec.name)

        return pack.gui.buildDialog(titleComp) {
            val extTitle = dialogObj?.obj("externalTitle")
            if (extTitle != null && extTitle.bool("enabled", false) && extTitle.str("text").isNotBlank()) {
                externalTitle = parseTitle(extTitle, "")
            }
            canCloseWithEscape = dialogObj?.bool("canCloseWithEscape", true) ?: true
            pause = dialogObj?.bool("pause", false) ?: false
            afterAction = parseAfterAction(dialogObj?.str("afterAction", "CLOSE") ?: "CLOSE")

            val inputsArray = dialogObj?.arr("inputs")
            val hasInputRoutes = inputsArray?.any { elem ->
                elem.isJsonObject && (elem.asJsonObject.arr("routes")?.size() ?: 0) > 0
            } ?: false

            if (inputsArray != null) {
                for (elem in inputsArray) {
                    if (elem.isJsonObject) {
                        parseInput(elem.asJsonObject)?.let { input(it) }
                    }
                }
            }

            type = parseDialogType(dialogObj, spec, hasInputRoutes)

            body {
                grid {
                    buildScreenGrid(this, spec)
                }
                val itemBodies = data.arr("itemBodies")
                if (itemBodies != null) {
                    for (elem in itemBodies) {
                        if (!elem.isJsonObject) continue
                        val matName = elem.asJsonObject.str("material").uppercase()
                        val mat = runCatching { Material.valueOf(matName) }.getOrNull() ?: continue
                        if (!mat.isAir) item(ItemStack(mat))
                    }
                }
            }
        }
    }

    private fun buildScreenGrid(grid: GridBuilder, spec: ScreenSpec) {
        val data = spec.data
        grid.renderOrder = GridRenderOrder.LAYER_MAJOR
        grid.interactionMode = GridInteractionMode.REGIONS
        val globalRowHeight = data.int("globalRowHeight", 18).takeIf { it > 0 && it % 9 == 0 } ?: 18
        grid.rowHeight = globalRowHeight

        val brushes = (data.arr("customBrushes")?.mapNotNull { it.takeIf { e -> e.isJsonObject }?.asJsonObject }
            ?: emptyList()) + sharedBrushes
        val brushByChar = linkedMapOf<Char, JsonObject>()
        for (b in brushes) {
            val ch = b.str("char").firstOrNull() ?: continue
            brushByChar.putIfAbsent(ch, b)
        }
        val itemDefsByChar = linkedMapOf<Char, JsonObject>()
        data.arr("itemDefs")?.forEach { elem ->
            if (!elem.isJsonObject) return@forEach
            val obj = elem.asJsonObject
            val ch = obj.str("char").firstOrNull() ?: return@forEach
            itemDefsByChar[ch] = obj
        }

        // Visual layers: prefer renderLayers (pre-split by brush render size), fall back to layers.
        val visualLayers = data.arr("renderLayers") ?: data.arr("layers")
        val gridWidth = data.int("gridWidth", 9)
        val gridHeight = data.int("gridHeight", 6)

        if (visualLayers != null) {
            for ((index, elem) in visualLayers.withIndex()) {
                if (!elem.isJsonObject) continue
                val layerJson = elem.asJsonObject
                if (!layerJson.bool("visible", true)) continue
                val rawGrid = layerJson.arr("grid") ?: continue
                val rowsChars = extractGridRows(rawGrid)
                if (rowsChars.isEmpty()) continue

                var minX = Int.MAX_VALUE
                var minY = Int.MAX_VALUE
                val usedChars = linkedSetOf<Char>()
                for (y in rowsChars.indices) {
                    val row = rowsChars[y]
                    for (x in row.indices) {
                        val c = row[x]
                        if (c != ' ') {
                            usedChars += c
                            if (x < minX) minX = x
                            if (y < minY) minY = y
                        }
                    }
                }
                if (usedChars.isEmpty()) continue

                val cellW = layerJson.int("cellW", 18)
                val cellH = layerJson.int("cellH", globalRowHeight)
                val expOffsetX = layerJson.flt("offsetX", 0f) + minX * cellW
                val expOffsetY = layerJson.flt("offsetY", 0f) + minY * cellH
                val usesProviderIcon = usedChars.any { ch ->
                    val def = itemDefsByChar[ch]
                    def != null && def.str("iconMode", "provider") == "provider"
                }

                grid.layer {
                    id = "layer-$index"
                    offsetX = expOffsetX
                    offsetY = expOffsetY
                    defaultCharWidth = cellW
                    rowHeight = cellH
                    if (!usesProviderIcon) {
                        layerJson.intOrNull("renderW")?.let { renderWidth = it }
                        layerJson.intOrNull("renderH")?.let { renderHeight = it }
                    } else {
                        measureWidth = { c -> icons.advance(c) }
                        shiftVertically = { c, px ->
                            runCatching { icons.translate(c, px) }
                                .getOrElse { pack.context.shiftVertically(c, px) }
                        }
                    }

                    val trimmedRows = mutableListOf<String>()
                    for (y in minY until rowsChars.size) {
                        val row = rowsChars[y]
                        val line = if (minX < row.length) row.substring(minX).trimEnd() else ""
                        trimmedRows += line
                    }
                    while (trimmedRows.isNotEmpty() && trimmedRows.last().isEmpty()) {
                        trimmedRows.removeAt(trimmedRows.lastIndex)
                    }
                    structure(*trimmedRows.toTypedArray())

                    if ('M' in usedChars) autoTile('M', pack.mainFieldTileset)
                    if ('S' in usedChars) autoTile('S', pack.subFieldTileset)
                    if ('m' in usedChars) ingredient('m', pack.mainFieldTileset.getTile(0))
                    if ('s' in usedChars) ingredient('s', pack.subFieldTileset.getTile(0))

                    for (ch in usedChars) {
                        if (ch == 'M' || ch == 'S' || ch == 'm' || ch == 's') continue
                        val itemDef = itemDefsByChar[ch]
                        if (itemDef != null) {
                            resolveItemComponent(itemDef, brushByChar)?.let { ingredient(ch, it) }
                            continue
                        }
                        val brush = brushByChar[ch]
                        if (brush != null) {
                            resolveBrushComponent(brush)?.let { ingredient(ch, it) }
                        }
                    }
                }
            }
        }

        // Labels: use namespaced baked label font if present, else fall back to WidgetFonts.
        val labelsArray = data.arr("labels")
        val bakedLabelFont = screenLabelFonts[spec.id]
        if (labelsArray != null && labelsArray.size() > 0) {
            if (bakedLabelFont != null) {
                for (i in 0 until labelsArray.size()) {
                    val label = labelsArray[i].takeIf { it.isJsonObject }?.asJsonObject ?: continue
                    val lx = label.int("x", 0)
                    val ly = label.int("y", 0)
                    val text = label.str("text")
                    val width = label.intOrNull("w") ?: (text.length * 6).coerceAtLeast(1)
                    val height = label.intOrNull("h") ?: label.int("size", 8)
                    val advance = label.fltOrNull("advance") ?: width.toFloat()
                    val rowCount = ceil((ly + height).toDouble() / globalRowHeight).toInt().coerceAtLeast(1)
                    val hasRich = RICH_COLOR_RE.containsMatchIn(text)
                    val colorHex = if (hasRich) "#ffffff" else label.str("color", "#ffffff")
                    val color = TextColor.fromHexString(colorHex) ?: TextColor.color(0xffffff)

                    grid.layer {
                        id = "label-$i"
                        offsetX = lx
                        offsetY = 0
                        alignment = GridAlignment.LEFT
                        defaultCharWidth = width
                        structure("L", *Array(rowCount - 1) { "" })
                        measureWidth = { advance }
                        shiftVertically = { c, _ -> c }
                        val ch = (0xE000 + i).toChar().toString()
                        ingredient(
                            'L',
                            Component.text(ch)
                                .font(bakedLabelFont)
                                .color(color)
                                .shadowColor(ShadowColor.none())
                        )
                    }
                }
            } else {
                grid.widgets(pack.fonts) {
                    for (i in 0 until labelsArray.size()) {
                        val label = labelsArray[i].takeIf { it.isJsonObject }?.asJsonObject ?: continue
                        val text = label.str("text")
                        val maxW = label.int("maxW", 0).takeIf { it > 0 } ?: maxOf(1, text.length * 6)
                        val align = when (label.str("align", "left")) {
                            "center" -> GridAlignment.CENTER
                            "right" -> GridAlignment.RIGHT
                            else -> GridAlignment.LEFT
                        }
                        val color = TextColor.fromHexString(label.str("color", "#ffffff")) ?: TextColor.color(0xffffff)
                        labelAt(label.int("x", 0), label.int("y", 0), maxW, text, align, color)
                    }
                }
            }
        }

        // Hit regions: interactive item cells, button regions, and interactive labels (in priority order).
        var regionCounter = 0
        val sourceLayers = data.arr("layers")
        if (sourceLayers != null) {
            for ((li, elem) in sourceLayers.withIndex()) {
                if (!elem.isJsonObject) continue
                val layer = elem.asJsonObject
                if (!layer.bool("visible", true)) continue
                val cellW = layer.int("cellW", 18)
                val cellH = layer.int("cellH", globalRowHeight)
                val offX = layer.flt("offsetX", 0f)
                val offY = layer.flt("offsetY", 0f)

                // Item cell hit regions
                val rawGrid = layer.arr("grid")
                if (rawGrid != null && itemDefsByChar.isNotEmpty()) {
                    val rowsChars = extractGridRows(rawGrid)
                    for (y in rowsChars.indices) {
                        val row = rowsChars[y]
                        var x = 0
                        while (x < row.length) {
                            val def = itemDefsByChar[row[x]]
                            if (def == null) {
                                x++
                                continue
                            }
                            var x1 = x
                            while (x1 + 1 < row.length && row[x1 + 1] == row[x]) x1++
                            val state = def.str("state", "normal")
                            val disabled = state == "disabled"
                            val itemId = def.str("itemId")
                            val hover = parseHover(effectiveHover(def), itemId)
                            val fallbackKey = "${slug(itemId.substringAfter(':'))}_click"
                            val click = if (disabled) null else parseClickEvent(def.obj("action"), fallbackKey, spec)
                            if (hover != null || click != null || disabled) {
                                grid.hitRegion(
                                    id = "item-$li-${regionCounter++}",
                                    x = offX + x * cellW,
                                    y = offY + y * cellH,
                                    width = (x1 - x + 1) * cellW,
                                    height = cellH,
                                    priority = 10 + li,
                                    enabled = !disabled,
                                    click = click,
                                    hover = hover
                                )
                            }
                            x = x1 + 1
                        }
                    }
                }

                // Button regions
                val buttons = layer.arr("buttons")
                if (buttons != null) {
                    for ((bi, btnElem) in buttons.withIndex()) {
                        if (!btnElem.isJsonObject) continue
                        val btn = btnElem.asJsonObject
                        val state = btn.str("state", "normal")
                        val disabled = state == "disabled"
                        val hover = parseHover(effectiveHover(btn), "")
                        val fallbackKey = slug(btn.str("name", "button_$bi"))
                        val click = if (disabled) null else parseClickEvent(btn.obj("action"), fallbackKey, spec)
                        if (hover == null && click == null && !disabled) continue
                        val bx = btn.int("x", 0)
                        val by = btn.int("y", 0)
                        val bw = btn.int("w", 1).coerceAtLeast(1)
                        val bh = btn.int("h", 1).coerceAtLeast(1)
                        val w = minOf(bw, maxOf(1, gridWidth - bx)) * cellW
                        val h = minOf(bh, maxOf(1, gridHeight - by)) * cellH
                        grid.hitRegion(
                            id = "btn-$li-$bi-${regionCounter++}",
                            x = offX + bx * cellW,
                            y = offY + by * cellH,
                            width = w,
                            height = h,
                            priority = 50 + li,
                            enabled = !disabled,
                            click = click,
                            hover = hover
                        )
                    }
                }
            }
        }

        // Interactive label hit regions
        if (labelsArray != null) {
            for (i in 0 until labelsArray.size()) {
                val label = labelsArray[i].takeIf { it.isJsonObject }?.asJsonObject ?: continue
                val interactive = label.obj("interactive") ?: continue
                if (!interactive.bool("enabled", false)) continue
                val text = label.str("text")
                val hover = parseHover(interactive.obj("hover"), "")
                val click = parseClickEvent(interactive.obj("action"), slug(text), spec)
                if (hover == null && click == null) continue
                val lx = label.int("x", 0)
                val ly = label.int("y", 0)
                val lw = (label.intOrNull("w") ?: (text.length * 6)).coerceAtLeast(1)
                val lh = (label.intOrNull("h") ?: label.int("size", 8)).coerceAtLeast(1)
                grid.hitRegion(
                    id = "lbl-$i-${regionCounter++}",
                    x = lx,
                    y = ly,
                    width = lw,
                    height = lh,
                    priority = 100,
                    enabled = true,
                    click = click,
                    hover = hover
                )
            }
        }
    }

    private fun resolveBrushComponent(brush: JsonObject): Component? {
        val assetId = brush.str("assetId")
        if (assetId.isNotEmpty() && pack.assets.hasAsset(assetId)) {
            return pack.assets.texture(assetId)
        }
        val glyph = brush.str("glyph")
        val font = brush.str("font")
        if (glyph.isNotEmpty() && font.isNotEmpty()) {
            val key = runCatching { Key.key(font) }.getOrNull()
            if (key != null) {
                return Component.text(glyph).font(key).color(TextColor.color(0xffffff)).shadowColor(ShadowColor.none())
            }
        }
        val assigned = brush.str("assignedUnicode")
        if (assigned.isNotEmpty() && brushFontKey != null) {
            return Component.text(assigned).font(brushFontKey).color(TextColor.color(0xffffff)).shadowColor(ShadowColor.none())
        }
        return null
    }

    private fun resolveItemComponent(def: JsonObject, brushByChar: Map<Char, JsonObject>): Component? {
        val tint = stateTint(def)
        val raw = when (def.str("iconMode", "provider")) {
            "provider" -> icons.icon(def.str("itemId")) ?: Component.text("?")
            "texture" -> {
                val bChar = def.str("brush").firstOrNull()
                bChar?.let { brushByChar[it] }?.let { resolveBrushComponent(it) } ?: Component.text("?")
            }
            "glyph" -> {
                val glyph = def.str("glyph")
                val font = def.str("font")
                if (glyph.isNotEmpty() && font.isNotEmpty()) {
                    runCatching { Key.key(font) }.getOrNull()?.let {
                        Component.text(glyph).font(it).shadowColor(ShadowColor.none())
                    }
                } else null
            }
            "sprite" -> {
                val id = def.str("itemId", "minecraft:stone")
                val ns = id.substringBefore(':', "minecraft")
                val path = id.substringAfter(':')
                MiniMessage.miniMessage().deserialize("<sprite:\"minecraft:items\":\"$ns:item/$path\">")
                    .shadowColor(ShadowColor.none())
            }
            else -> icons.icon(def.str("itemId")) ?: Component.text("?")
        } ?: return null
        return if (tint != null) raw.color(tint) else raw
    }

    private fun parseDialogType(dialogObj: JsonObject?, spec: ScreenSpec, hasInputRoutes: Boolean): DialogType {
        if (dialogObj == null) return DialogType.notice()
        return when (dialogObj.str("type", "notice")) {
            "confirmation" -> {
                val conf = dialogObj.obj("confirmation")
                val yes = parseActionButton(conf?.obj("yes"), "Yes", "yes", spec)
                val no = parseActionButton(conf?.obj("no"), "No", "no", spec)
                DialogType.confirmation(yes, no)
            }
            "multiAction" -> {
                val multi = dialogObj.obj("multiAction")
                val actions = multi?.arr("actions")?.mapIndexedNotNull { idx, elem ->
                    elem.takeIf { it.isJsonObject }?.asJsonObject?.let {
                        parseActionButton(it, "Action ${idx + 1}", "action_${idx + 1}", spec)
                    }
                }.orEmpty()
                if (actions.isEmpty()) return DialogType.notice()
                val exit = if (multi?.bool("exitEnabled", false) == true) {
                    parseActionButton(multi.obj("exit"), "Close", "exit", spec)
                } else null
                val cols = multi?.int("columns", 2)?.coerceIn(1, 10) ?: 2
                DialogType.multiAction(actions, exit, cols)
            }
            "serverLinks" -> {
                val sl = dialogObj.obj("serverLinks")
                val exit = if (sl?.bool("exitEnabled", true) == true) {
                    parseActionButton(sl.obj("exit"), "Close", "exit", spec)
                } else null
                val cols = sl?.int("columns", 2)?.coerceIn(1, 10) ?: 2
                val width = sl?.int("buttonWidth", 150)?.coerceIn(1, 1024) ?: 150
                DialogType.serverLinks(exit, cols, width)
            }
            else -> {
                val notice = dialogObj.obj("notice")
                if (notice != null && notice.bool("custom", false)) {
                    DialogType.notice(parseActionButton(notice.obj("button"), "OK", "ok", spec))
                } else if (hasInputRoutes) {
                    DialogType.notice(
                        ActionButton.create(
                            Component.text("OK"),
                            null,
                            150,
                            createDialogAction("__dialo_gui_submit__", spec)
                        )
                    )
                } else {
                    DialogType.notice()
                }
            }
        }
    }

    private fun parseActionButton(
        btnObj: JsonObject?,
        defaultLabel: String,
        fallbackKey: String,
        spec: ScreenSpec
    ): ActionButton {
        val label = btnObj?.str("label", defaultLabel)?.ifEmpty { defaultLabel } ?: defaultLabel
        val tooltipText = btnObj?.str("tooltip", "").orEmpty().trim()
        val tooltip = if (tooltipText.isNotEmpty()) Component.text(tooltipText) else null
        val width = btnObj?.int("width", 150)?.coerceIn(1, 1024) ?: 150
        val action = parseDialogAction(btnObj?.obj("action"), slug(label).ifEmpty { fallbackKey }, spec)
        return ActionButton.create(Component.text(label), tooltip, width, action)
    }

    private fun parseDialogAction(actionObj: JsonObject?, fallbackKey: String, spec: ScreenSpec): DialogAction? {
        if (actionObj == null) return null
        return when (actionObj.str("type", "none")) {
            "callback" -> createDialogAction(actionObj.str("key").trim().ifEmpty { fallbackKey }, spec)
            "goto" -> {
                val target = resolveGotoTarget(actionObj) ?: return null
                createDialogAction("$OPEN_PREFIX$target", spec)
            }
            "command" -> {
                val cmd = actionObj.str("command").trim()
                if (cmd.isNotEmpty()) DialogAction.staticAction(ClickEvent.runCommand(cmd)) else null
            }
            "url" -> {
                val url = actionObj.str("url").trim()
                if (url.isNotEmpty()) DialogAction.staticAction(ClickEvent.openUrl(url)) else null
            }
            else -> null
        }
    }

    private fun parseClickEvent(actionObj: JsonObject?, fallbackKey: String, spec: ScreenSpec): ClickEvent<*>? {
        if (actionObj == null) return null
        return when (actionObj.str("type", "none")) {
            "callback" -> {
                val key = actionObj.str("key").trim().ifEmpty { fallbackKey }
                ClickEvent.callback({ audience ->
                    (audience as? Player)?.let { dispatchAction(key, it, null, spec) }
                }, actionOptions)
            }
            "goto" -> {
                val target = resolveGotoTarget(actionObj) ?: return null
                ClickEvent.callback({ audience ->
                    (audience as? Player)?.let { dispatchAction("$OPEN_PREFIX$target", it, null, spec) }
                }, actionOptions)
            }
            "command" -> actionObj.str("command").trim().takeIf { it.isNotEmpty() }?.let { ClickEvent.runCommand(it) }
            "url" -> actionObj.str("url").trim().takeIf { it.isNotEmpty() }?.let { ClickEvent.openUrl(it) }
            else -> null
        }
    }

    private fun createDialogAction(key: String, spec: ScreenSpec): DialogAction =
        DialogAction.customClick(DialogActionCallback { view, audience ->
            (audience as? Player)?.let { dispatchAction(key, it, view, spec) }
        }, actionOptions)

    private fun dispatchAction(key: String, player: Player, response: DialogResponseView?, spec: ScreenSpec) {
        // 1. Evaluate conditional input routes first when a dialog response was submitted.
        if (response != null) {
            val matchedTarget = evaluateInputRoutes(spec.data.obj("dialog")?.arr("inputs"), response)
            if (matchedTarget != null) {
                open(player, matchedTarget)
                return
            }
        }
        // 2. Built-in navigation actions.
        if (key.startsWith(OPEN_PREFIX)) {
            open(player, key.removePrefix(OPEN_PREFIX))
            return
        }
        if (key == "__dialo_gui_submit__") return

        // 3. Registered callback or fallback handler.
        val handler = handlers[key] ?: fallbackHandler ?: return
        handler(
            BundleActionEvent(
                player = player,
                key = key,
                screenId = spec.id,
                response = response,
                openScreen = { target -> open(player, target) }
            )
        )
    }

    private fun evaluateInputRoutes(inputs: JsonArray?, response: DialogResponseView): String? {
        if (inputs == null) return null
        for (elem in inputs) {
            if (!elem.isJsonObject) continue
            val inp = elem.asJsonObject
            val routes = inp.arr("routes") ?: continue
            val inputKey = inp.str("key")
            val inputType = inp.str("type", "text")
            for (routeElem in routes) {
                if (!routeElem.isJsonObject) continue
                val route = routeElem.asJsonObject
                val target = resolveRouteTarget(route) ?: continue
                val op = route.str("operator", "equals")
                val rawVal = route.str("value")
                val matched = when (inputType) {
                    "range" -> {
                        val expected = rawVal.toFloatOrNull() ?: continue
                        val actual = response.getFloat(inputKey) ?: Float.NaN
                        when (op) {
                            "equals" -> actual == expected
                            "notEquals" -> actual != expected
                            "greaterThan" -> actual > expected
                            "greaterOrEqual" -> actual >= expected
                            "lessThan" -> actual < expected
                            "lessOrEqual" -> actual <= expected
                            else -> actual == expected
                        }
                    }
                    "boolean" -> {
                        val expected = rawVal == "true"
                        val actual = response.getBoolean(inputKey)
                        if (op == "notEquals") actual != expected else actual == expected
                    }
                    else -> {
                        val actual = response.getText(inputKey).orEmpty()
                        when (op) {
                            "equals" -> actual == rawVal
                            "notEquals" -> actual != rawVal
                            "contains" -> actual.contains(rawVal)
                            "startsWith" -> actual.startsWith(rawVal)
                            "endsWith" -> actual.endsWith(rawVal)
                            else -> actual == rawVal
                        }
                    }
                }
                if (matched) return target
            }
        }
        return null
    }

    private fun resolveGotoTarget(actionObj: JsonObject): String? {
        val kind = actionObj.str("targetKind", "screen")
        val target = actionObj.str("target").trim()
        if (target.isEmpty()) return null
        return if (kind == "external") target else (screensById[target]?.externalId ?: target)
    }

    private fun resolveRouteTarget(routeObj: JsonObject): String? {
        val kind = routeObj.str("targetKind", "screen")
        val target = routeObj.str("target").trim()
        if (target.isEmpty()) return null
        return if (kind == "external") target else (screensById[target]?.externalId ?: target)
    }

    private fun parseInput(inp: JsonObject): DialogInput? {
        val key = inp.str("key").trim()
        if (key.isEmpty()) return null
        val label = Component.text(inp.str("label"))
        val width = inp.int("width", 200).coerceIn(1, 1024)
        return when (inp.str("type", "text")) {
            "text" -> DialogInput.text(
                key,
                width,
                label,
                inp.bool("labelVisible", true),
                inp.str("initial"),
                inp.int("maxLength", 32).coerceAtLeast(1),
                null
            )
            "boolean" -> DialogInput.bool(key, label, inp.bool("initial", false), "true", "false")
            "single" -> {
                val options = inp.arr("options")?.mapNotNull { elem ->
                    if (!elem.isJsonObject) return@mapNotNull null
                    val opt = elem.asJsonObject
                    val optId = opt.str("id")
                    val optLabel = opt.str("label").takeIf { it.isNotEmpty() }?.let { Component.text(it) }
                    SingleOptionDialogInput.OptionEntry.create(optId, optLabel, opt.bool("initial", false))
                }.orEmpty()
                if (options.isEmpty()) return null
                DialogInput.singleOption(key, width, options, label, inp.bool("labelVisible", true))
            }
            "range" -> {
                val start = inp.flt("start", 0f)
                val end = inp.flt("end", 100f)
                val initial = inp.flt("initial", start).coerceIn(start, end)
                val step = inp.flt("step", 1f).takeIf { it > 0f } ?: 1f
                DialogInput.numberRange(key, label, start, end)
                    .initial(initial)
                    .step(step)
                    .width(width)
                    .build()
            }
            else -> null
        }
    }

    private fun parseTitle(titleObj: JsonObject?, fallback: String): Component {
        if (titleObj == null) return Component.text(fallback)
        val text = titleObj.str("text", fallback)
        var comp = if (titleObj.bool("useColor", false)) {
            Component.text(text, parseColor(titleObj.str("color", "#ffffff")))
        } else {
            Component.text(text)
        }
        if (titleObj.bool("bold", false)) comp = comp.decorate(TextDecoration.BOLD)
        if (titleObj.bool("italic", false)) comp = comp.decorate(TextDecoration.ITALIC)
        if (titleObj.bool("underlined", false)) comp = comp.decorate(TextDecoration.UNDERLINED)
        return comp
    }

    private fun effectiveHover(obj: JsonObject): JsonObject? {
        val state = obj.str("state", "normal")
        if (state != "normal") {
            val stateObj = obj.obj("states")?.obj(state)
            val tip = stateObj?.str("tooltip").orEmpty().trim()
            if (tip.isNotEmpty()) {
                return JsonObject().apply {
                    addProperty("mode", "custom")
                    addProperty("name", tip)
                    addProperty("nameColor", if (state == "disabled") "#aaaaaa" else "#ffffff")
                    add("lore", JsonArray())
                    addProperty("showId", false)
                }
            }
        }
        return obj.obj("hover")
    }

    private fun stateTint(obj: JsonObject): TextColor? {
        val state = obj.str("state", "normal")
        if (state == "normal") return null
        val custom = obj.obj("states")?.obj(state)?.str("tint").orEmpty()
        val hex = custom.ifEmpty {
            when (state) {
                "disabled" -> "#6b6b6b"
                "selected" -> "#8bdf9b"
                "hovered" -> "#d8ecff"
                "active" -> "#b8d6ff"
                else -> ""
            }
        }
        return if (hex.isNotEmpty()) TextColor.fromHexString(hex) else null
    }

    private fun parseHover(hover: JsonObject?, itemId: String): HoverEvent<*>? {
        if (hover == null) return null
        val mode = hover.str("mode", "none")
        if (mode == "none") return null
        if (mode == "vanilla") {
            if (itemId.isBlank()) return null
            val key = runCatching { Key.key(itemId) }.getOrNull() ?: return null
            return HoverEvent.showItem(key, 1)
        }
        val lines = mutableListOf<Pair<String, String>>()
        val name = hover.str("name")
        if (name.isNotEmpty()) {
            lines += name to hover.str("nameColor", "#ffffff")
        }
        hover.arr("lore")?.forEach { elem ->
            if (!elem.isJsonObject) return@forEach
            val line = elem.asJsonObject
            lines += line.str("text") to line.str("color", "#aaaaaa")
        }
        if (hover.bool("showId", false) && itemId.isNotBlank()) {
            lines += itemId to "#555555"
        }
        if (lines.isEmpty()) return null
        var comp = styledText(lines[0].first, lines[0].second)
        for (i in 1 until lines.size) {
            comp = comp.appendNewline().append(styledText(lines[i].first, lines[i].second))
        }
        return HoverEvent.showText(comp)
    }

    private fun styledText(text: String, hex: String): Component =
        if (hex.equals("#ffffff", ignoreCase = true)) Component.text(text)
        else Component.text(text, parseColor(hex))

    private fun parseColor(hex: String): TextColor =
        if (hex.equals("#555555", ignoreCase = true)) NamedTextColor.DARK_GRAY
        else TextColor.fromHexString(hex) ?: TextColor.color(0xffffff)

    private fun parseAfterAction(name: String): DialogAfterAction = when (name) {
        "NONE" -> DialogAfterAction.NONE
        "WAIT_FOR_RESPONSE" -> DialogAfterAction.WAIT_FOR_RESPONSE
        else -> DialogAfterAction.CLOSE
    }

    private fun extractGridRows(rawGrid: JsonArray): List<String> = rawGrid.map { rowElem ->
        if (rowElem.isJsonArray) {
            buildString {
                for (cell in rowElem.asJsonArray) {
                    append(if (cell.isJsonPrimitive) cell.asString else " ")
                }
            }
        } else if (rowElem.isJsonPrimitive) {
            rowElem.asString
        } else ""
    }

    companion object {
        private const val OPEN_PREFIX = "__dialo_gui_open__:"
        private val RICH_COLOR_RE = Regex("\\[#[0-9a-fA-F]{6}\\]")

        @JvmStatic
        @JvmOverloads
        fun load(
            file: File,
            pack: DialoGuiPack,
            plugin: Plugin? = null,
            icons: IconProvider = IconProvider { null },
            catalog: List<String> = emptyList(),
            runtime: PlayerUiRuntime? = null
        ): DialoGuiBundle = fromBytes(Files.readAllBytes(file.toPath()), pack, plugin, icons, catalog, runtime)

        @JvmStatic
        @JvmOverloads
        fun load(
            path: Path,
            pack: DialoGuiPack,
            plugin: Plugin? = null,
            icons: IconProvider = IconProvider { null },
            catalog: List<String> = emptyList(),
            runtime: PlayerUiRuntime? = null
        ): DialoGuiBundle = fromBytes(Files.readAllBytes(path), pack, plugin, icons, catalog, runtime)

        @JvmStatic
        @JvmOverloads
        fun fromStream(
            input: InputStream,
            pack: DialoGuiPack,
            plugin: Plugin? = null,
            icons: IconProvider = IconProvider { null },
            catalog: List<String> = emptyList(),
            runtime: PlayerUiRuntime? = null
        ): DialoGuiBundle = fromBytes(input.use { it.readBytes() }, pack, plugin, icons, catalog, runtime)

        @JvmStatic
        @JvmOverloads
        fun fromResource(
            owner: Class<*>,
            resourcePath: String,
            pack: DialoGuiPack,
            plugin: Plugin? = null,
            icons: IconProvider = IconProvider { null },
            catalog: List<String> = emptyList(),
            runtime: PlayerUiRuntime? = null
        ): DialoGuiBundle {
            val normalized = if (resourcePath.startsWith("/")) resourcePath else "/$resourcePath"
            val stream = owner.getResourceAsStream(normalized)
                ?: error("Missing DialoGui bundle resource: $normalized")
            return fromStream(stream, pack, plugin, icons, catalog, runtime)
        }

        @JvmStatic
        @JvmOverloads
        fun fromBytes(
            bytes: ByteArray,
            pack: DialoGuiPack,
            plugin: Plugin? = null,
            icons: IconProvider = IconProvider { null },
            catalog: List<String> = emptyList(),
            runtime: PlayerUiRuntime? = null
        ): DialoGuiBundle {
            val entries = UiAssetBundle.readZipEntries(bytes)

            // 1. Always merge named UiAssets if present in the bundle.
            UiAssetBundle.readIfPresent(bytes)?.let { pack.assets.mergeFrom(it, skipIdentical = true) }

            // 2. If this is a linked Component Studio project and a Plugin is supplied, delegate to EditorProjectRuntime.
            if ("ui-project.json" in entries && plugin != null) {
                val linked = EditorProjectRuntime.load(bytes, pack, plugin, icons, catalog, runtime)
                return DialoGuiBundle(
                    pack = pack,
                    icons = icons,
                    linkedRuntime = linked,
                    screens = emptyList(),
                    initialScreenId = linked.plan.initialScreen,
                    sharedBrushes = emptyList(),
                    brushFontKey = null,
                    screenLabelFonts = emptyMap()
                )
            }

            // 3. Parse multi-screen (screens.json) or single-screen (dialog.json).
            val bundleHash = HexFormat.of().formatHex(
                MessageDigest.getInstance("SHA-256").digest(bytes)
            ).take(10)

            val sharedBrushes = mutableListOf<JsonObject>()
            val screens = mutableListOf<ScreenSpec>()
            var initialScreenId: String

            when {
                "screens.json" in entries -> {
                    val root = JsonParser.parseString(entries.getValue("screens.json").toString(Charsets.UTF_8)).asJsonObject
                    root.arr("customBrushes")?.forEach { elem ->
                        if (elem.isJsonObject) sharedBrushes += elem.asJsonObject
                    }
                    val screenArray = root.arr("screens")
                        ?: throw IllegalArgumentException("screens.json is missing a 'screens' array")
                    require(screenArray.size() > 0) { "screens.json must contain at least one screen" }
                    for (i in 0 until screenArray.size()) {
                        val s = screenArray[i].asJsonObject
                        val id = s.str("id", "screen_${i + 1}").ifEmpty { "screen_${i + 1}" }
                        val name = s.str("name", "Screen ${i + 1}")
                        val externalId = s.str("externalId", "dialo_gui:screen_${i + 1}")
                        val data = s.obj("data")
                            ?: throw IllegalArgumentException("Screen '$id' in screens.json is missing 'data'")
                        val labelFontName = s.str("labelFont", "editor_labels_$id")
                        screens += ScreenSpec(id, name, externalId, data, labelFontName)
                    }
                    val activeIdx = root.int("active", 0).coerceIn(0, screens.lastIndex)
                    initialScreenId = screens[activeIdx].id
                }
                "dialog.json" in entries -> {
                    val data = JsonParser.parseString(entries.getValue("dialog.json").toString(Charsets.UTF_8)).asJsonObject
                    val title = data.obj("dialog")?.obj("title")?.str("text", "Dialog").orEmpty().ifBlank { "Dialog" }
                    screens += ScreenSpec("main", title, "dialo_gui:screen_1", data, "editor_labels")
                    initialScreenId = "main"
                }
                "ui-project.json" in entries -> {
                    throw IllegalArgumentException(
                        "This bundle contains a linked Component Studio project (ui-project.json) and requires a Bukkit Plugin instance."
                    )
                }
                else -> {
                    throw IllegalArgumentException(
                        "Invalid .dialog bundle: expected screens.json, dialog.json, or ui-project.json."
                    )
                }
            }

            // 4. Namespace and register embedded label fonts/textures and legacy brush fonts cleanly on pack.
            val extraResources = linkedMapOf<String, ByteArray>()
            val screenLabelFonts = linkedMapOf<String, Key>()

            val brushFontKey = registerNamespacedFont(
                entries = entries,
                sourceFontName = "editor_brushes",
                targetFontName = "bundle_$bundleHash/editor_brushes",
                pack = pack,
                extraResources = extraResources,
                advances = emptyMap()
            )

            for (spec in screens) {
                val labelsArray = spec.data.arr("labels")
                if (labelsArray == null || labelsArray.size() == 0) continue
                val sourceFont = when {
                    "assets/dialo_gui/font/${spec.labelFontName}.json" in entries -> spec.labelFontName
                    "assets/dialo_gui/font/editor_labels.json" in entries && screens.size == 1 -> "editor_labels"
                    else -> null
                } ?: continue

                val labelAdvances = linkedMapOf<Char, Float>()
                for (i in 0 until labelsArray.size()) {
                    val lbl = labelsArray[i].takeIf { it.isJsonObject }?.asJsonObject ?: continue
                    val adv = lbl.fltOrNull("advance")
                        ?: lbl.intOrNull("w")?.toFloat()
                        ?: (lbl.str("text").length * 6f).coerceAtLeast(1f)
                    labelAdvances[(0xE000 + i).toChar()] = adv
                }
                val safeFontId = spec.labelFontName.replace(Regex("[^a-z0-9_.-]"), "_")
                val key = registerNamespacedFont(
                    entries = entries,
                    sourceFontName = sourceFont,
                    targetFontName = "bundle_$bundleHash/$safeFontId",
                    pack = pack,
                    extraResources = extraResources,
                    advances = labelAdvances
                )
                if (key != null) {
                    screenLabelFonts[spec.id] = key
                }
            }

            if (extraResources.isNotEmpty()) {
                pack.includeExtraResources(extraResources)
            }

            return DialoGuiBundle(
                pack = pack,
                icons = icons,
                linkedRuntime = null,
                screens = screens,
                initialScreenId = initialScreenId,
                sharedBrushes = sharedBrushes,
                brushFontKey = brushFontKey,
                screenLabelFonts = screenLabelFonts
            )
        }

        private fun registerNamespacedFont(
            entries: Map<String, ByteArray>,
            sourceFontName: String,
            targetFontName: String,
            pack: DialoGuiPack,
            extraResources: MutableMap<String, ByteArray>,
            advances: Map<Char, Float>
        ): Key? {
            val fontPath = "assets/dialo_gui/font/$sourceFontName.json"
            val fontBytes = entries[fontPath] ?: return null
            val fontJson = JsonParser.parseString(fontBytes.toString(Charsets.UTF_8)).asJsonObject
            val providers = fontJson.arr("providers") ?: return null
            if (providers.size() == 0) return null

            val rewrittenProviders = JsonArray()
            for (elem in providers) {
                if (!elem.isJsonObject) continue
                val provider = elem.asJsonObject.deepCopy()
                val rawFile = provider.str("file")
                val texRel = rawFile.substringAfter(':', rawFile)
                val sourceTexPath = "assets/dialo_gui/textures/$texRel"
                val texBytes = entries[sourceTexPath]
                if (texBytes != null) {
                    val fileName = texRel.substringAfterLast('/')
                    val targetTexRel = "$targetFontName/$fileName"
                    provider.addProperty("file", "dialo_gui:$targetTexRel")
                    extraResources["assets/dialo_gui/textures/$targetTexRel"] = texBytes
                }
                rewrittenProviders.add(provider)
            }

            val rewrittenFont = JsonObject().apply { add("providers", rewrittenProviders) }
            extraResources["assets/dialo_gui/font/$targetFontName.json"] =
                rewrittenFont.toString().toByteArray(Charsets.UTF_8)

            val fontKey = Key.key("dialo_gui", targetFontName)
            if (advances.isNotEmpty()) {
                pack.fontContext.registerFontMetrics(fontKey, advances)
            }
            return fontKey
        }

        private fun collectCallbackKeys(screens: List<ScreenSpec>): Set<String> {
            val keys = linkedSetOf<String>()
            fun collectAction(actionObj: JsonObject?, fallback: String) {
                if (actionObj == null) return
                if (actionObj.str("type") == "callback") {
                    val k = actionObj.str("key").trim().ifEmpty { fallback }
                    if (k.isNotEmpty() && !k.startsWith(OPEN_PREFIX)) keys += k
                }
            }
            for (spec in screens) {
                val data = spec.data
                data.arr("layers")?.forEach { layerElem ->
                    if (!layerElem.isJsonObject) return@forEach
                    val layer = layerElem.asJsonObject
                    layer.arr("buttons")?.forEachIndexed { bi, btnElem ->
                        if (!btnElem.isJsonObject) return@forEachIndexed
                        val btn = btnElem.asJsonObject
                        collectAction(btn.obj("action"), slug(btn.str("name", "button_$bi")))
                    }
                }
                data.arr("itemDefs")?.forEach { defElem ->
                    if (!defElem.isJsonObject) return@forEach
                    val def = defElem.asJsonObject
                    collectAction(def.obj("action"), "${slug(def.str("itemId").substringAfter(':'))}_click")
                }
                data.arr("labels")?.forEach { lblElem ->
                    if (!lblElem.isJsonObject) return@forEach
                    val lbl = lblElem.asJsonObject
                    val interactive = lbl.obj("interactive")
                    if (interactive != null && interactive.bool("enabled", false)) {
                        collectAction(interactive.obj("action"), slug(lbl.str("text")))
                    }
                }
                val dialog = data.obj("dialog")
                if (dialog != null) {
                    when (dialog.str("type", "notice")) {
                        "notice" -> {
                            val notice = dialog.obj("notice")
                            if (notice != null && notice.bool("custom", false)) {
                                val btn = notice.obj("button")
                                collectAction(btn?.obj("action"), slug(btn?.str("label", "ok").orEmpty()))
                            }
                        }
                        "confirmation" -> {
                            val conf = dialog.obj("confirmation")
                            val yes = conf?.obj("yes")
                            val no = conf?.obj("no")
                            collectAction(yes?.obj("action"), slug(yes?.str("label", "yes").orEmpty()))
                            collectAction(no?.obj("action"), slug(no?.str("label", "no").orEmpty()))
                        }
                        "multiAction" -> {
                            val multi = dialog.obj("multiAction")
                            multi?.arr("actions")?.forEach { aElem ->
                                if (!aElem.isJsonObject) return@forEach
                                val btn = aElem.asJsonObject
                                collectAction(btn.obj("action"), slug(btn.str("label")))
                            }
                            if (multi?.bool("exitEnabled", false) == true) {
                                val exit = multi.obj("exit")
                                collectAction(exit?.obj("action"), slug(exit?.str("label", "exit").orEmpty()))
                            }
                        }
                        "serverLinks" -> {
                            val sl = dialog.obj("serverLinks")
                            if (sl?.bool("exitEnabled", true) == true) {
                                val exit = sl.obj("exit")
                                collectAction(exit?.obj("action"), slug(exit?.str("label", "exit").orEmpty()))
                            }
                        }
                    }
                }
            }
            return keys
        }

        private fun slug(raw: String): String = raw.lowercase()
            .replace(Regex("[^a-z0-9]+"), "_")
            .trim('_')
            .ifEmpty { "action" }
    }
}

private fun JsonObject.str(key: String, default: String = ""): String =
    get(key)?.takeIf { it.isJsonPrimitive }?.asString ?: default

private fun JsonObject.int(key: String, default: Int = 0): Int =
    get(key)?.takeIf { it.isJsonPrimitive }?.let { runCatching { it.asInt }.getOrNull() } ?: default

private fun JsonObject.intOrNull(key: String): Int? =
    get(key)?.takeIf { it.isJsonPrimitive }?.let { runCatching { it.asInt }.getOrNull() }

private fun JsonObject.flt(key: String, default: Float = 0f): Float =
    get(key)?.takeIf { it.isJsonPrimitive }?.let { runCatching { it.asFloat }.getOrNull() } ?: default

private fun JsonObject.fltOrNull(key: String): Float? =
    get(key)?.takeIf { it.isJsonPrimitive }?.let { runCatching { it.asFloat }.getOrNull() }

private fun JsonObject.bool(key: String, default: Boolean = false): Boolean =
    get(key)?.takeIf { it.isJsonPrimitive }?.let { runCatching { it.asBoolean }.getOrNull() } ?: default

private fun JsonObject.obj(key: String): JsonObject? =
    get(key)?.takeIf { it.isJsonObject }?.asJsonObject

private fun JsonObject.arr(key: String): JsonArray? =
    get(key)?.takeIf { it.isJsonArray }?.asJsonArray
