package io.terslenk.dialoGui.editor

import com.google.gson.JsonObject
import io.papermc.paper.dialog.Dialog
import io.papermc.paper.registry.data.dialog.ActionButton
import io.papermc.paper.registry.data.dialog.DialogBase
import io.papermc.paper.registry.data.dialog.type.DialogType
import io.terslenk.dialoGui.assets.*
import io.terslenk.dialoGui.controls.*
import io.terslenk.dialoGui.core.DialoGui
import io.terslenk.dialoGui.items.PlayerInventorySnapshot
import io.terslenk.dialoGui.state.StateProvider
import io.terslenk.dialoGui.dialog.*
import io.terslenk.dialoGui.items.*
import io.terslenk.dialoGui.layout.*
import net.kyori.adventure.key.Key
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.event.ClickEvent
import net.kyori.adventure.text.event.HoverEvent
import net.kyori.adventure.text.format.TextColor
import org.bukkit.entity.Player
import org.bukkit.plugin.Plugin
import java.io.File
import java.io.InputStream

data class EditorAction(val player: Player, val route: String, val instancePath: String, val state: Map<String, Any>, val setValue: (String, Any) -> Unit)

/** Runtime for linked component bundles exported by the component workspace. */
class EditorProjectRuntime private constructor(val plan: EditorProjectPlan, private val gui: DialoGui,
    private val assets: UiAssets, private val fonts: WidgetFonts, private val icons: IconProvider,
    plugin: Plugin, private val catalog: List<String>, suppliedRuntime: PlayerUiRuntime? = null) {
    private val runtime = suppliedRuntime ?: PlayerUiRuntime(plugin, DialogSessions())
    val onAction = mutableMapOf<String, (EditorAction) -> Unit>()
    private val main = BlobTileset.fromUnicodeBlock('\uE000', Key.key("dialo_gui:default"))
    private val sub = BlobTileset.fromUnicodeBlock('\uE100', Key.key("dialo_gui:default"))

    private inner class View(val ui: UiSession<Dialog>?, initial: String, val player: Player? = null) {
        var root = initial
        var form = false
        var previewVariant = 0
        var warmAsset: String? = null
        var inspected: Triple<JsonObject, String, String>? = null
        val instances = EditorInstances(plan, ui) { grid, sid, path -> screen(grid, this, sid, path) }
        val controls = mutableMapOf<String, GuiInstance<ButtonState>>()
        val fields = mutableListOf<Field>()
        val inventory = ui?.provider { PlayerInventorySnapshot.capture(requireNotNull(player).inventory) }
        init {
            for ((path, sid) in instances.paths) for (node in plan.nodes(sid)) {
                if (node.s("kind") !in listOf("button", "toggle")) continue
                val definition = buttonInstance(node, this)
                val control = definition.bind(StateProvider { buttonState(node, path, this) })
                controls["$path/${node.s("id")}"] = ui?.attach(control) ?: control
            }
        }
        fun state(path: String) = instances.state(path)
        fun change(path: String, key: String, value: Any) = instances.change(path, key, value)
        fun scope(path: String) = ui?.scope(path)
    }
    private data class Field(val path: String, val bind: String, val key: String, val node: JsonObject, val value: Any)

    fun open(player: Player, screen: String = plan.initialScreen) {
        require(screen in plan.screens)
        require(plan.callbacks.all { it in onAction }) { "Register handlers in onAction for: ${plan.callbacks.filterNot { it in onAction }}" }
        runtime.open(player) { ui -> val view = View(ui, screen, player); ui.start { build(view) } }
    }

    fun refresh(player: Player) = runtime.refresh(player)
    fun close(player: Player) = runtime.close(player.uniqueId)

    /** Include fonts/assets after calling this. All reachable positions and explicit style states are warmed. */
    fun prepareResources() {
        val styles=plan.screens.keys.flatMap{plan.nodes(it)}.flatMap{node->listOf("asset","selectedAsset","disabledAsset","leftAsset","middleAsset","rightAsset").map{node.s(it)}}.filter{it.isNotEmpty()}.distinct()
        for (screen in plan.screens.keys) {
            for (variant in 0..2) {
                val view = View(null, screen).apply { previewVariant = variant }
                build(view)
                view.form = true; build(view)
            }
            for(asset in styles)build(View(null,screen).apply{warmAsset=asset})
        }
    }

    internal fun previewGrid(screen: String = plan.initialScreen): GridBuilder = GridBuilder(gui.context).apply {
        renderOrder=GridRenderOrder.LAYER_MAJOR;interactionMode=GridInteractionMode.REGIONS
        val view = View(null, screen)
        include(view.instances.instance(screen), instanceId = "root")
    }

    private fun build(view: View): Dialog {
        view.fields.clear()
        // Render first so nested input bindings are collected independently of native form placement.
        val body = view.instances.instance(view.root)
        val gridDialog = gui.buildDialog(Component.text(plan.screens.getValue(view.root).s("name"))) {
            afterAction = DialogBase.DialogAfterAction.NONE
            body { grid { renderOrder = GridRenderOrder.LAYER_MAJOR; interactionMode = GridInteractionMode.REGIONS; include(body, instanceId = "root") } }
            if (view.fields.isNotEmpty()) {
                val actions=mutableListOf(ActionButton.create(Component.text("Edit inputs"), null, 150,
                    view.scope("form/open")?.action(ControlAction.CLICK) { view.form = true; view.ui?.invalidate() }))
                for(field in view.fields.filter{it.node.s("source")=="catalog"}) {
                    val node=field.node;val state=view.state(field.path)
                    val pagination=editorItemPage(node,state,catalog).pagination
                    val page=pagination.index;val pages=pagination.pages
                    for((label,delta) in listOf("Previous" to -1,"Next" to 1)) {
                        val enabled=node.b("enabled") && page+delta in 0 until pages
                        actions+=ActionButton.create(Component.text("${node.s("label")}: $label (${page+1}/$pages)"),null,200,
                            if(enabled)view.scope("${field.path}/${node.s("id")}/page-$delta")?.action(ControlAction.CLICK){
                                action(view,if(delta<0) "previous" else "next",node.s("pageBind"),field.path,it.player)
                            } else null)
                    }
                }
                type=DialogType.multiAction(actions,null,2)
            }
        }
        val inspected=view.inspected
        if(inspected!=null) {
            val (node,path,id)=inspected;val gate=SubmissionGate()
            return gui.buildDialog(Component.text(id)) {
                afterAction=DialogBase.DialogAfterAction.NONE
                type=DialogType.multiAction(listOf(
                    ActionButton.create(Component.text("Back"),null,120,view.scope("inspect/back")?.action(ControlAction.CANCEL){gate.run{view.inspected=null;view.ui?.invalidate()}}),
                    ActionButton.create(Component.text("Filter to item"),null,150,view.scope("inspect/filter")?.action(ControlAction.CLICK){gate.run{
                        view.change(path,node.s("queryBind"),id);view.change(path,node.s("pageBind"),0.0);view.inspected=null
                    }})
                ),null,2)
                body { plainMessage(Component.text("Item ID: $id"),300) }
            }
        }
        return if (view.form && view.fields.isNotEmpty()) form(view) else gridDialog
    }

    private fun form(view: View): Dialog {
        val gate = SubmissionGate()
        val fields = view.fields.distinctBy { it.path + "/" + it.bind }
        val inputs = fields.mapNotNull { field ->
            val n = field.node
            when (n.s("kind")) {
                "range" -> RangeControl(field.key, n.s("label"), n.f("min"), n.f("max"), n.f("step")).input((field.value as Number).toFloat(), n.b("enabled"))
                "select" -> SelectControl(field.key, n.s("label"), n.strings("options").map { SelectOption(it, it) }).input(field.value.toString(), n.b("enabled"))
                else -> TextControl(field.key, n.s("label", "Search")).input(field.value.toString(), n.b("enabled"))
            }
        }
        val apply = view.scope("form/apply")?.submit(ControlAction.VALUE_COMMIT, read = { response ->
            val values = mutableMapOf<Field, Any>()
            for (field in fields) {
                val n = field.node
                val value: Any = when (n.s("kind")) {
                    "range" -> RangeControl(field.key, n.s("label"), n.f("min"), n.f("max"), n.f("step")).read(response, (field.value as Number).toFloat(), n.b("enabled"))
                    "select" -> SelectControl(field.key, n.s("label"), n.strings("options").map { SelectOption(it,it) }).read(response, field.value.toString(), n.b("enabled"))
                    else -> TextControl(field.key, n.s("label", "Search")).read(response, field.value.toString(), n.b("enabled"))
                } ?: return@submit null
                values[field] = value
            }
            values
        }) { event -> gate.run { view.ui?.batch {
            event.value.forEach { (field, value) ->
                view.change(field.path, field.bind, value)
                if (field.node.s("source") == "catalog") view.change(field.path, field.node.s("pageBind"), 0.0)
            }
            view.form = false; view.ui.invalidate()
        } } }
        val cancel = view.scope("form/cancel")?.action(ControlAction.CANCEL) { gate.run { view.form = false; view.ui?.invalidate() } }
        return gui.buildDialog(Component.text("Edit values")) {
            afterAction = DialogBase.DialogAfterAction.NONE
            type = DialogType.confirmation(ActionButton.create(Component.text("Apply"), null, 150, apply), ActionButton.create(Component.text("Cancel"), null, 150, cancel))
            body { plainMessage(Component.text("Apply commits these values. Cancel keeps the previous values."), 300) }
            inputs.forEach { input(it) }
        }
    }

    private fun screen(grid: GridBuilder, view: View, sid: String, path: String) {
        val nodes = plan.nodes(sid); val state = view.state(path)
        legacy(grid, view, sid, path, nodes.filter { it.s("sourceLayer").isNotEmpty() }.map { it.s("sourceLayer") }.toSet())
        for (node in nodes) {
            if (!node.b("visible")) continue
            val np = "$path/${node.s("id")}"; val kind = node.s("kind")
            if (kind in listOf("range","text","select")) { view.fields += Field(path, node.s("bind"), "field_${view.fields.size}", node, state.getValue(node.s("bind"))); continue }
            if (kind == "items" && node.s("source") == "catalog") view.fields += Field(path, node.s("queryBind"), "field_${view.fields.size}", node, state.getValue(node.s("queryBind")))
            when (kind) {
                "component" -> grid.include(view.instances.instance(np), x=node.n("x"), y=node.n("y"), zIndex=node.n("z"), instanceId=node.s("id"))
                "button", "toggle" -> grid.include(view.controls.getValue(np), x=node.n("x"), y=node.n("y"), zIndex=node.n("z"), instanceId=node.s("id"))
                "items" -> grid.include(gridComponent("editor:items") { items(this, view, node, path, np, state) },
                    x=node.n("x"), y=node.n("y"), zIndex=node.n("z"), instanceId=node.s("id"))
            }
        }
    }

    private fun buttonInstance(node: JsonObject, view: View): GuiInstance<ButtonState> {
        val normal = node.s("asset").ifEmpty { "editor:builtin_button" }
        val style = ButtonStyle(UiAssetStyle(normal,
            selected=node.s("selectedAsset").ifEmpty { normal }, disabled=node.s("disabledAsset").ifEmpty { normal }), padding=4)
        val button = ButtonComponent("editor:button", node.s("label"), node.n("width"), node.n("height"), style,
            node.s("tooltip").ifEmpty { node.s("label") })
        return button.definition(assets, fonts) { id ->
            val asset = view.warmAsset?.takeIf { it in listOf(node.s("asset"),node.s("selectedAsset"),node.s("disabledAsset")) } ?: id
            if(asset=="editor:builtin_button") main.getTile(0) else assets.texture(asset)
        }.instantiate()
    }

    private fun buttonState(node: JsonObject, path: String, view: View): ButtonState {
        val state = view.state(path)
        val value = state[node.s("bind")]
        val shown = if(value is Number && value.toDouble()==value.toLong().toDouble()) value.toLong().toString() else value.toString()
        return ButtonState(label=node.s("label") + if(node.s("bind").isNotEmpty()) ": $shown" else "",
            enabled=node.b("enabled") && view.previewVariant!=2, visible=node.b("visible"),
            selected=view.previewVariant==1 || node.s("kind")=="toggle" && value==true,
            onClick={ event ->
                if(node.s("kind")=="toggle") view.change(path,node.s("bind"),view.state(path)[node.s("bind")]!=true)
                else action(view,node.s("action"),node.s("target"),path,event.event.player)
            })
    }

    private fun items(grid: GridBuilder, view: View, node: JsonObject, path: String, np: String, state: Map<String,Any>) {
        val columns=node.n("columns"); val rows=node.n("rows"); val size=columns*rows
        val inventory=view.inventory?.read() ?: PlayerInventorySnapshot.FONT_WARMUP
        val data: List<PlayerInventorySnapshot.Slot?> = when(node.s("source")) {
            "armor" -> inventory.armor; "offhand" -> inventory.offhand; "storage" -> inventory.storage; "hotbar" -> inventory.hotbar
            else -> {
                editorItemPage(node,state,catalog).items.map { PlayerInventorySnapshot.Slot(it,1) }
            }
        }
        require(data.size<=size) { "Inventory binding ${node.s("source")} needs ${data.size} slots" }
        val live=node.s("source") in listOf("armor","offhand","storage","hotbar")
        val model=view.instances.instance(path).remember("items-${node.s("id")}") { SmartItems(np,columns,rows) { context: ItemContext<PlayerInventorySnapshot.Slot> ->
            val selected=context.selected
            var asset=if(!context.enabled) node.s("disabledAsset") else if(selected) node.s("selectedAsset") else node.s("asset")
            if(asset.isEmpty())asset=node.s("asset")
            if(node.s("rule")=="edge"&&!selected) asset=(if(context.index==0)node.s("leftAsset") else if(context.index==context.parent.itemCount-1)node.s("rightAsset") else node.s("middleAsset")).ifEmpty { asset }
            view.warmAsset?.takeIf{it in listOf("asset","selectedAsset","disabledAsset","leftAsset","middleAsset","rightAsset").map{key->node.s(key)}}?.let{asset=it}
            ItemAppearance(context.data.itemId, if(asset.isEmpty()) null else ItemSprite.Texture(asset),
                if(selected)0x8bdf9b else if(node.s("rule")=="order" && context.index%2==1)0xa8c7ff else 0xffffff,
                Component.text(node.s("tooltip").ifEmpty { "${context.data.itemId}\n${context.data.amount} items" }))
        } }
        val resolved=model.resolve(data.mapIndexed { i, item -> item?.let { GuiItem("slot-$i", it,
                selected=view.previewVariant == 1 || state[node.s("bind")] == it.itemId,enabled=!live&&node.b("enabled")&&view.previewVariant != 2, onClick={ event ->
                if(node.s("bind").isNotEmpty())view.change(path,node.s("bind"),event.context.data.itemId)
                if(node.s("action")=="inspect") {view.inspected=Triple(node,path,event.context.data.itemId);view.ui?.invalidate()}
                else action(view,node.s("action"),node.s("target"),path,event.event.player)
            }) } })
        if(node.s("rule")=="neighbors" && node.s("asset").isEmpty()) grid.layer {
            defaultCharWidth=18;rowHeight=18;renderWidth=18;renderHeight=18
            structure(*Array(rows){r->String(CharArray(columns){c->if(resolved.getOrNull(r*columns+c)!=null)'M' else ' '})});autoTile('M',main)
        }
        grid.smartItemBackgrounds(0,0,resolved,assets)
        grid.widgets(fonts) {
            smartItemGrid(0,0,columns,rows,resolved,icons,onClick={item->model.click(item.context.id,view.scope("$np/${item.context.id}"))},
                iconAtRow=if(icons is VanillaItemIcons) { id,row->icons.forShift(row*18+1).icon(id) } else null)
            data.forEachIndexed { i,item->if(item!=null&&item.amount>1)label(i%columns*18+4,i/columns*18+8,14,item.amount.toString(),height=14,align=GridAlignment.RIGHT,shadow=true) }
        }
    }

    private fun action(view: View, kind: String, target: String, path: String, player: Player) {
        val state=view.state(path)
        when(kind) {
            "increment" -> view.change(path,target,(state.getValue(target) as Number).toDouble()+1)
            "next", "previous" -> {
                val browser=plan.nodes(view.instances.paths.getValue(path)).firstOrNull{it.s("source")=="catalog" && it.s("pageBind")==target}
                val next=if(browser!=null){val page=editorItemPage(browser,state,catalog).pagination;if(kind=="next")page.next().index.toDouble() else page.previous().index.toDouble()}
                    else maxOf(0.0,(state.getValue(target) as Number).toDouble()+if(kind=="next")1 else -1)
                view.change(path,target,next)
            }
            "toggle" -> view.change(path,target,state[target]!=true)
            "clear" -> {
                view.change(path,target,"")
                plan.nodes(view.instances.paths.getValue(path)).filter{it.s("source")=="catalog" && it.s("queryBind")==target}.forEach{view.change(path,it.s("pageBind"),0.0)}
            }
            "search" -> {view.form=true;view.ui?.invalidate()}
            "navigate" -> {view.root=target;view.form=false;view.ui?.invalidate()}
            "callback" -> onAction.getValue(target)(EditorAction(player,target,path,state.toMap()) { key,value -> view.change(path,key,value) })
        }
    }

    private fun legacy(grid: GridBuilder, view: View, sid: String, path: String, bound: Set<String>) {
        val data=plan.screens.getValue(sid).getAsJsonObject("data")
        val itemDefs=data.objects("itemDefs").associateBy { it.s("char") }
        val state=view.state(path)
        val browser=plan.nodes(sid).firstOrNull{it.s("source")=="catalog"}
        val query=state[browser?.s("queryBind")]?.toString().orEmpty()
        val pagination=browser?.let{editorItemPage(it,state,catalog).pagination} ?: PaginationState()
        val page=pagination.index;val pages=pagination.pages
        for ((index, layer) in data.objects(if(data.has("renderLayers")) "renderLayers" else "layers").withIndex()) {
            if(!layer.b("visible") || layer.s("name") in bound)continue
            val rows=layer.getAsJsonArray("grid")?.map { row->if(row.isJsonArray)row.asJsonArray.joinToString(""){it.asString}else row.asString } ?: continue
            grid.layer {
                id="source-$index";offsetX=layer.f("offsetX");offsetY=layer.f("offsetY")
                defaultCharWidth=layer.n("cellW",18);rowHeight=layer.n("cellH",18);renderWidth=layer.n("renderW",18);renderHeight=layer.n("renderH",18)
                structure(*rows.toTypedArray());autoTile('M',main);autoTile('S',sub);ingredient('m',main.getTile(0));ingredient('s',sub.getTile(0))
                for(ch in rows.flatMap{it.toList()}.distinct()) {
                    val brush=plan.brushes[ch.toString()]
                    val item=itemDefs[ch.toString()]
                    if(brush!=null && brush.s("type")=="texture")ingredient(ch,assets.texture(brush.s("assetId")))
                    else if(item!=null)icons.icon(item.s("id"))?.let { ingredient(ch,it) }
                }
            }
        }
        for((index,layer) in data.objects("layers").withIndex()) {
            if(!layer.b("visible") || layer.s("name") in bound)continue
            for((bi,button) in layer.objects("buttons").withIndex()) {
                val action=button.getAsJsonObject("action") ?: JsonObject()
                val click=view.scope("$path/legacy-$index-$bi")?.click(ControlAction.CLICK) { event ->
                    val key=action.s("key")
                    when(key){
                        "jei_next","jei_prev"->if(browser!=null)action(view,if(key=="jei_next")"next" else "previous",browser.s("pageBind"),path,event.player)
                        "jei_clear"->if(browser!=null)action(view,"clear",browser.s("queryBind"),path,event.player)
                        "jei_search"->{view.form=true;view.ui?.invalidate()}
                        else->if(key in onAction)action(view,"callback",key,path,event.player)
                    }
                }
                val enabled=when(action.s("key")){"jei_prev"->page>0;"jei_next"->page<pages-1;"jei_clear"->query.isNotEmpty();else->button.s("state")!="disabled"}
                grid.hitRegion("legacy-$index-$bi",layer.f("offsetX")+button.n("x")*layer.n("cellW",18),layer.f("offsetY")+button.n("y")*layer.n("cellH",18),button.n("w",1)*layer.n("cellW",18),button.n("h",1)*layer.n("cellH",18),enabled=enabled,click=click)
            }
        }
        grid.widgets(fonts) { for(label in data.objects("labels")) {
            val text=label.s("text")
            val shown=if(browser!=null&&text.matches(Regex("\\d+/\\d+"))) "${page+1}/$pages" else if(text=="Search..." && browser!=null)query.ifEmpty{"Search..."} else text
            labelAt(label.n("x"),label.n("y"),label.n("maxW").takeIf{it>0} ?: maxOf(1,shown.length*6),shown,
                when(label.s("align")){"center"->GridAlignment.CENTER;"right"->GridAlignment.RIGHT;else->GridAlignment.LEFT},
                TextColor.fromHexString(label.s("color","#ffffff")) ?: TextColor.color(0xffffff))
        } }
    }

    companion object {
        internal fun create(plan: EditorProjectPlan, gui: DialoGui, assets: UiAssets, fonts: WidgetFonts, icons: IconProvider,
                            plugin: Plugin, catalog: List<String>, runtime: PlayerUiRuntime? = null) =
            EditorProjectRuntime(plan,gui,assets,fonts,icons,plugin,catalog.toList(),runtime)

        fun load(bundle: File, gui: DialoGui, assets: UiAssets, fonts: WidgetFonts, icons: IconProvider,
                 plugin: Plugin, catalog: List<String>, runtime: PlayerUiRuntime? = null): EditorProjectRuntime =
            EditorProjectRuntime(EditorProjectPlan.read(bundle), gui, assets, fonts, icons, plugin, catalog.toList(), runtime)

        fun load(bundleBytes: ByteArray, gui: DialoGui, assets: UiAssets, fonts: WidgetFonts, icons: IconProvider,
                 plugin: Plugin, catalog: List<String>, runtime: PlayerUiRuntime? = null): EditorProjectRuntime =
            EditorProjectRuntime(EditorProjectPlan.read(bundleBytes), gui, assets, fonts, icons, plugin, catalog.toList(), runtime)

        fun load(bundleBytes: ByteArray, pack: DialoGuiPack, plugin: Plugin,
                 icons: IconProvider = IconProvider { null }, catalog: List<String> = emptyList(),
                 runtime: PlayerUiRuntime? = null): EditorProjectRuntime =
            EditorProjectRuntime(EditorProjectPlan.read(bundleBytes), pack.gui, pack.assets, pack.fonts, icons, plugin, catalog.toList(), runtime)

        fun loadResource(owner: Class<*>, resourcePath: String, pack: DialoGuiPack, plugin: Plugin,
                         icons: IconProvider = IconProvider { null }, catalog: List<String> = emptyList(),
                         runtime: PlayerUiRuntime? = null): EditorProjectRuntime {
            val normalized = if (resourcePath.startsWith("/")) resourcePath else "/$resourcePath"
            val bytes = (owner.getResourceAsStream(normalized)
                ?: error("Missing DialoGui bundle resource: $normalized")).use { it.readBytes() }
            UiAssetBundle.readIfPresent(bytes)?.let { pack.assets.mergeFrom(it, skipIdentical = true) }
            return load(bytes, pack, plugin, icons, catalog, runtime)
        }
    }
}
