package io.terslenk.dialoGui.editor

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import io.terslenk.dialoGui.assets.UiAssetBundle
import java.io.File
import java.io.InputStream
import java.util.zip.ZipFile

internal fun JsonObject.s(key: String, default: String = "") = get(key)?.takeUnless { it.isJsonNull }?.asString ?: default
internal fun JsonObject.n(key: String, default: Int = 0) = get(key)?.takeUnless { it.isJsonNull }?.asInt ?: default
internal fun JsonObject.f(key: String, default: Float = 0f) = get(key)?.takeUnless { it.isJsonNull }?.asFloat ?: default
internal fun JsonObject.b(key: String, default: Boolean = true) = get(key)?.takeUnless { it.isJsonNull }?.asBoolean ?: default
internal fun JsonObject.objects(key: String): List<JsonObject> = getAsJsonArray(key)?.map { it.asJsonObject } ?: emptyList()
internal fun JsonObject.strings(key: String): List<String> = getAsJsonArray(key)?.map { it.asString } ?: emptyList()

/** Validated editor graph, shared by the runtime and generated-project verification. */
class EditorProjectPlan(val json: JsonObject) {
    internal val studio = requireNotNull(json.getAsJsonObject("studio"))
    internal val screens = json.objects("screens").associateBy { it.s("id") }
    internal val components = studio.objects("components").associate { it.s("id") to it.s("screenId") }
    internal val layouts = requireNotNull(studio.getAsJsonObject("layouts"))
    internal val variables = requireNotNull(studio.getAsJsonObject("variables"))
    val callbacks = studio.strings("callbacks")
    val initialScreen = json.s("active")
    internal val brushes = json.objects("brushes").associateBy { it.s("char") }
    internal fun nodes(screen: String) = layouts.getAsJsonArray(screen)?.map { it.asJsonObject } ?: emptyList()
    internal fun defaults(screen: String): Map<String, Any> = variables.getAsJsonObject(screen)?.entrySet()?.associate { (key, value) ->
        key to when { value.asJsonPrimitive.isBoolean -> value.asBoolean; value.asJsonPrimitive.isNumber -> value.asDouble; else -> value.asString }
    } ?: emptyMap()
    init {
        require(json.n("version") == 1 && studio.n("version") == 1) { "Unsupported component project version" }
        require(screens.isNotEmpty() && screens.size <= 64 && screens.size == json.objects("screens").size && initialScreen in screens)
        require(components.size <= 64 && callbacks.size <= 128)
        require(components.size == studio.objects("components").size && components.values.all { it in screens })
        require(callbacks.distinct().size == callbacks.size && callbacks.all { it.matches(Regex("[A-Za-z][A-Za-z0-9_-]{0,63}")) })
        val assetIds = brushes.values.filter { it.s("type") == "texture" }.map { it.s("assetId") }.toSet()
        for ((sid, _) in layouts.entrySet()) require(sid in screens) { "Unknown layout screen $sid" }
        for ((sid, _) in variables.entrySet()) require(sid in screens) { "Unknown state owner $sid" }
        for ((sid, source) in screens) {
            val nodes = nodes(sid); val vars = defaults(sid)
            require(nodes.size <= 256 && nodes.map { it.s("id") }.distinct().size == nodes.size)
            require(vars.size <= 128 && vars.keys.all { it.matches(Regex("[A-Za-z][A-Za-z0-9_-]{0,63}")) })
            require(vars.values.all { it !is Number || it.toDouble().isFinite() })
            for (node in nodes) {
                require(node.s("id").matches(Regex("[A-Za-z][A-Za-z0-9_-]{0,63}")))
                require(node.s("kind") in listOf("component","button","toggle","range","text","select","items"))
                for (key in listOf("x","y","width","height","z")) require(node.get(key)?.asDouble?.let { it.isFinite() && it == it.toInt().toDouble() } == true)
                require(node.n("x") >= 0 && node.n("y") >= 0 && node.n("width") >= 12 && node.n("height") >= 16 &&
                    node.n("x").toLong()+node.n("width") <= 1016 && node.n("y").toLong()+node.n("height") <= 2048 && kotlin.math.abs(node.n("z")) <= 1000)
                for (key in listOf("asset","selectedAsset","disabledAsset","leftAsset","middleAsset","rightAsset")) require(node.s(key).isEmpty() || node.s(key) in assetIds) { "Unknown asset ${node.s(key)}" }
                require(node.s("rule") in listOf("normal","selected","edge","neighbors","order"))
                if (node.s("bind").isNotEmpty()) require(node.s("bind") in vars)
                when (node.s("kind")) {
                    "button", "toggle" -> {
                        require(node.n("width")<=512 && node.n("height")<=128 && (node.s("label").isNotBlank() || node.s("tooltip").isNotBlank()))
                        if(node.s("kind")=="toggle")require(vars[node.s("bind")] is Boolean)
                    }
                    "component" -> require(node.s("component") in components)
                    "range" -> {
                        val range = io.terslenk.dialoGui.controls.RangeControl("value", node.s("label"), node.f("min"), node.f("max"), node.f("step"))
                        require(vars[node.s("bind")] is Number && range.validate((vars.getValue(node.s("bind")) as Number).toFloat()) != null)
                    }
                    "text" -> require(vars[node.s("bind")] is String)
                    "select" -> require(node.strings("options").isNotEmpty() && node.strings("options").distinct().size == node.strings("options").size && vars[node.s("bind")] in node.strings("options"))
                    "items" -> {
                        require(node.n("columns") > 0 && node.n("rows") > 0 && node.n("columns").toLong()*node.n("rows") <= 256)
                        require(node.n("width") == node.n("columns")*18 && node.n("height") == node.n("rows")*18)
                        require((mapOf("armor" to 4,"offhand" to 1,"storage" to 27,"hotbar" to 9)[node.s("source")] ?: 0) <= node.n("columns")*node.n("rows"))
                        require(node.s("source") in listOf("static","catalog","armor","offhand","storage","hotbar"))
                        require(node.strings("items").size <= 4096 && node.strings("items").all { it.matches(Regex("[a-z0-9_.-]+:[a-z0-9/._-]+")) })
                        if (node.s("source") == "catalog") require(vars[node.s("queryBind")] is String && vars[node.s("pageBind")] is Number)
                    }
                }
                when (node.s("action")) {
                    "none" -> Unit
                    "inspect" -> require(node.s("kind")=="items" && node.s("source")=="catalog")
                    "increment","next","previous" -> require(vars[node.s("target")] is Number)
                    "toggle" -> require(vars[node.s("target")] is Boolean)
                    "clear","search" -> require(vars[node.s("target")] is String)
                    "navigate" -> require(node.s("target") in screens)
                    "callback" -> require(node.s("target") in callbacks)
                    else -> error("Unknown action ${node.s("action")}")
                }
            }
            val data = requireNotNull(source.getAsJsonObject("data"))
            require(data.n("gridWidth") in 1..128 && data.n("gridHeight") in 1..128 && data.objects("layers").size <= 128)
            require(data.objects("itemBodies").isEmpty()) { "Use item controls for linked projects" }
            require(data.getAsJsonObject("dialog")?.objects("inputs").orEmpty().isEmpty()) { "Migrate native fields to component controls" }
            require(data.objects("labels").all { it.n("size",8)==8 && '\n' !in it.s("text") && it.objects("spans").isEmpty() && it.getAsJsonObject("interactive")?.b("enabled",false)!=true }) { "Unsupported legacy label" }
            val bound=nodes.map{it.s("sourceLayer")}.toSet()
            val itemChars=data.objects("itemDefs").map{it.s("char")}.toSet()
            for(layer in data.objects("layers")) {
                if(layer.s("name") !in bound)require(layer.getAsJsonArray("grid").none{row->row.asJsonArray.any{it.asString in itemChars}}) { "Bind item layers before linked export" }
                for(button in layer.objects("buttons")) {
                    val action=button.getAsJsonObject("action") ?: continue
                    require(action.s("type") in listOf("none","callback")) { "Migrate legacy button actions" }
                    if(action.s("type")=="callback")require(action.s("key") in callbacks || action.s("key") in listOf("jei_prev","jei_next","jei_search","jei_clear"))
                }
            }

        }
        var visits = 0
        fun visit(sid: String, path: Set<String>) {
            require(++visits <= 4096 && path.size <= 32 && sid !in path) { "Cyclic or excessively expanded components" }
            nodes(sid).filter { it.s("kind") == "component" }.forEach { visit(components.getValue(it.s("component")), path+sid) }
        }
        screens.keys.forEach { visit(it, emptySet()) }
    }
    companion object {
        fun read(bundle: File): EditorProjectPlan = ZipFile(bundle).use { zip ->
            val entry = requireNotNull(zip.getEntry("ui-project.json")) { "No ui-project.json in bundle; use component workspace export" }
            zip.getInputStream(entry).use { input ->
                val bytes = input.readNBytes(20*1024*1024+1)
                require(bytes.size <= 20*1024*1024) { "Project is too large" }
                EditorProjectPlan(JsonParser.parseString(bytes.toString(Charsets.UTF_8)).asJsonObject)
            }
        }

        fun read(bundleBytes: ByteArray): EditorProjectPlan {
            val entries = UiAssetBundle.readZipEntries(bundleBytes)
            val bytes = requireNotNull(entries["ui-project.json"]) {
                "No ui-project.json in bundle; use component workspace export"
            }
            require(bytes.size <= 20 * 1024 * 1024) { "Project is too large" }
            return EditorProjectPlan(JsonParser.parseString(bytes.toString(Charsets.UTF_8)).asJsonObject)
        }

        fun read(input: InputStream): EditorProjectPlan = read(input.use { it.readBytes() })

        fun readResource(owner: Class<*>, resourcePath: String): EditorProjectPlan {
            val normalized = if (resourcePath.startsWith("/")) resourcePath else "/$resourcePath"
            val stream = owner.getResourceAsStream(normalized)
                ?: error("Missing DialoGui bundle resource: $normalized")
            return read(stream)
        }
    }
}
