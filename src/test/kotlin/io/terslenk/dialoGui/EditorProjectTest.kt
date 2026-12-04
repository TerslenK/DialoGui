package io.terslenk.dialoGui

import com.google.gson.JsonArray
import com.google.gson.JsonParser
import io.terslenk.dialoGui.assets.IconProvider
import io.terslenk.dialoGui.assets.UiAssets
import io.terslenk.dialoGui.core.DialoGui
import io.terslenk.dialoGui.core.DialoGuiContext
import io.terslenk.dialoGui.editor.editorItemPage
import io.terslenk.dialoGui.editor.EditorInstances
import io.terslenk.dialoGui.dialog.*
import java.util.UUID
import io.terslenk.dialoGui.editor.EditorProjectPlan
import io.terslenk.dialoGui.editor.EditorProjectRuntime
import io.terslenk.dialoGui.layout.WidgetFonts
import io.terslenk.dialoGui.layout.buildScene
import net.kyori.adventure.text.Component
import org.bukkit.plugin.Plugin
import java.io.File
import java.lang.reflect.Proxy
import kotlin.test.*

class EditorProjectTest {
    private val bundle=File("tests/fixtures/component_project.dialog")
    private fun json()=JsonParser.parseString(File("tests/fixtures/component_project.json").readText()).asJsonObject
    private val plugin=Proxy.newProxyInstance(Plugin::class.java.classLoader,arrayOf(Plugin::class.java)){_,method,_->error("Unexpected plugin access: ${method.name}")} as Plugin
    private val context=object:DialoGuiContext {
        override fun measureWidth(component:Component,lang:String)=17f
        override fun move(pixels:Float)=Component.empty()
        override fun renderTile(component:Component,width:Int?,height:Int?,offsetY:Float)=component
    }
    @Test fun realEditorBundleLoadsWithoutDroppingLinkedDefinitions() {
        val plan=EditorProjectPlan.read(bundle)
        assertEquals(json(),plan.json)
        assertEquals("s1",plan.initialScreen)
        assertEquals("s2",plan.components["counter"])
        assertEquals(5,plan.nodes("s1").size)
        assertEquals(0.0,plan.defaults("s2")["count"])
        assertTrue(plan.callbacks.isEmpty())
    }
    @Test fun runtimeLayoutMatchesLinkedEditorOffsetsAndCatalogSlotCount() {
        val assets=UiAssets.fromBundle(bundle.toPath())
        val icons=object:IconProvider {
            override fun icon(id:String)=Component.text(id)
            override fun translate(icon:Component,pixels:Int)=icon
        }
        val project=EditorProjectRuntime.load(bundle,DialoGui(assets.context(context)),assets,WidgetFonts(8),icons,plugin,List(20){"minecraft:item_$it"})
        val grid=project.previewGrid()
        val scene=grid.buildScene(context)
        val buttons=grid.hitRegions.filter{it.id.endsWith("control")}
        assertEquals(listOf(12f,168f,12f),buttons.map{it.x})
        assertEquals(listOf(12f,12f,60f),buttons.map{it.y})
        assertEquals(16,grid.hitRegions.size-buttons.size)
        assertTrue(scene.commands.any{it.x==12f&&it.y==12f&&it.width==132f&&it.height==28f})
        assertTrue(scene.commands.any{it.x==168f&&it.y==12f&&it.width==132f&&it.height==28f})
    }
    @Test fun inventoryExportPreservesOversizedLayersAndAll167SlotPositions() {
        val bundle=File("tests/fixtures/component_inventory.dialog")
        val plan=EditorProjectPlan.read(bundle)
        assertEquals(17,plan.screens.getValue(plan.initialScreen).getAsJsonObject("data").getAsJsonArray("layers").size())
        val assets=UiAssets.fromBundle(bundle.toPath())
        val icons=object:IconProvider {
            override fun icon(id:String)=Component.text(id)
            override fun translate(icon:Component,pixels:Int)=icon
        }
        val project=EditorProjectRuntime.load(bundle,DialoGui(assets.context(context)),assets,WidgetFonts(8),icons,plugin,List(140){"minecraft:item_$it"})
        val grid=project.previewGrid()
        val scene=grid.buildScene(context)
        val itemRegions=grid.hitRegions.filter{it.id.substringAfterLast('/').startsWith("item-")}
        assertEquals(167,itemRegions.size)
        assertEquals(126,itemRegions.count{it.x>=206f})
        assertTrue(itemRegions.filter{it.x<206f}.all{it.click==null},"Inventory tooltip regions must never have item actions")
        assertTrue(itemRegions.any{it.x==206f&&it.y==24f})
        assertTrue(scene.commands.any{it.width==52f&&it.height==72f},"Player background must keep its original size")
    }
    @Test fun linkedInventoryFixtureRendersAtTheSamePositionsAsTheFlatImport() {
        fun project(file:File):EditorProjectRuntime {
            val assets=UiAssets.fromBundle(file.toPath())
            val icons=object:IconProvider {
                override fun icon(id:String)=Component.text(id)
                override fun translate(icon:Component,pixels:Int)=icon
            }
            return EditorProjectRuntime.load(file,DialoGui(assets.context(context)),assets,WidgetFonts(8),icons,plugin,List(140){"minecraft:item_$it"})
        }
        val linked=project(File("tests/fixtures/component_inventory_linked.dialog"))
        assertEquals(2,linked.plan.components.size)
        assertEquals(listOf(13,4),linked.plan.components.values.map{linked.plan.screens.getValue(it).getAsJsonObject("data").getAsJsonArray("layers").size()})
        val original=project(File("tests/fixtures/component_inventory.dialog"))
        fun geometry(runtime:EditorProjectRuntime)=runtime.previewGrid().buildScene(context).commands.map{listOf(it.x,it.y,it.width,it.height)}.sortedBy{it.toString()}
        assertEquals(geometry(original),geometry(linked))
        fun hits(runtime:EditorProjectRuntime)=runtime.previewGrid().hitRegions.map{listOf(it.x,it.y,it.width,it.height)}.sortedBy{it.toString()}
        assertEquals(hits(original),hits(linked))
    }

    @Test fun exportedInstancesUseSharedOwnershipIsolationAndBatchedInvalidation() {
        val jobs=mutableListOf<()->Unit>()
        val scheduler=object:UiScheduler {
            override fun checkThread() {}
            override fun nextTick(task:()->Unit,retired:()->Unit):UiTask {jobs+=task;return UiTask{jobs.remove(task)}}
        }
        val frames=mutableListOf<Double>()
        val ui=UiSession(UUID.randomUUID(),DialogSessions(),scheduler,frames::add)
        val graph=EditorInstances(EditorProjectPlan.read(bundle),ui){_,_,_->}
        val other=EditorInstances<Any>(EditorProjectPlan.read(bundle),null){_,_,_->}
        assertSame(graph.instance("s1/left").definition,graph.instance("s1/right").definition)
        assertNotEquals(graph.instance("s1/left").id,graph.instance("s1/right").id)
        val scopes=mutableListOf<DialogCallbackScope>()
        ui.start {scopes+=graph.instance("s1/left").scope("click")!!;graph.state("s1/left").getValue("count") as Double}
        graph.change("s1/left","count",1.0);graph.change("s1/left","count",2.0)
        assertEquals(1,jobs.size)
        jobs.removeAt(0).invoke()
        assertEquals(listOf(0.0,2.0),frames)
        assertEquals(0.0,graph.state("s1/right")["count"])
        assertEquals(0.0,other.state("s1/left")["count"])
        assertFalse(scopes.first().session.accepts(ui.playerId))
        assertTrue(scopes.last().session.accepts(ui.playerId))
        graph.change("s1/left","count",2.0);assertTrue(jobs.isEmpty())
        assertFailsWith<IllegalArgumentException>{graph.change("s1/left","count","wrong type")}
        assertFailsWith<NoSuchElementException>{graph.change("s1/left","missing",1)}
        ui.close();assertFailsWith<IllegalStateException>{graph.change("s1/left","count",3.0)}
    }
    @Test fun catalogQueryAndPageUseDeclaredBindingsAndSharedPaginationLimits() {
        val node=json().getAsJsonObject("studio").getAsJsonObject("layouts").getAsJsonArray("s1")[4].asJsonObject
        node.addProperty("queryBind","filter");node.addProperty("pageBind","cursor")
        val catalog=List(33){"minecraft:diamond_$it"}+"minecraft:stone"
        val page=editorItemPage(node,mapOf("filter" to "diamond", "cursor" to 999),catalog)
        assertEquals(2,page.pagination.index)
        assertEquals(listOf("minecraft:diamond_32"),page.items)
        assertEquals(page.pagination,page.pagination.next())
        val empty=editorItemPage(node,mapOf("filter" to "no matches", "cursor" to 12),catalog)
        assertEquals(0,empty.pagination.index);assertEquals(1,empty.pagination.pages);assertTrue(empty.items.isEmpty())
    }

    @Test fun cycleAndMissingComponentsFailBeforeRendering() {
        val cyclic=json();val layouts=cyclic.getAsJsonObject("studio").getAsJsonObject("layouts")
        layouts.add("s2",JsonArray().apply{add(layouts.getAsJsonArray("s1")[0].deepCopy())})
        assertFailsWith<IllegalArgumentException>{EditorProjectPlan(cyclic)}
        val missing=json();missing.getAsJsonObject("studio").getAsJsonArray("components")[0].asJsonObject.addProperty("screenId","absent")
        assertFailsWith<IllegalArgumentException>{EditorProjectPlan(missing)}
    }
    @Test fun malformedStateAssetsAndRoutesAreRejected() {
        val badRange=json();badRange.getAsJsonObject("studio").getAsJsonObject("layouts").getAsJsonArray("s1")[3].asJsonObject.addProperty("step",0)
        assertFailsWith<IllegalArgumentException>{EditorProjectPlan(badRange)}
        val badAsset=json();badAsset.getAsJsonObject("studio").getAsJsonObject("layouts").getAsJsonArray("s1")[2].asJsonObject.addProperty("asset","missing:asset")
        assertFailsWith<IllegalArgumentException>{EditorProjectPlan(badAsset)}
        val badRoute=json();val button=badRoute.getAsJsonObject("studio").getAsJsonObject("layouts").getAsJsonArray("s2")[0].asJsonObject
        button.addProperty("action","navigate");button.addProperty("target","missing")
        assertFailsWith<IllegalArgumentException>{EditorProjectPlan(badRoute)}
        val wrongType=json();wrongType.getAsJsonObject("studio").getAsJsonObject("variables").getAsJsonObject("s1").addProperty("volume","fifty")
        assertFailsWith<IllegalArgumentException>{EditorProjectPlan(wrongType)}
    }
}
