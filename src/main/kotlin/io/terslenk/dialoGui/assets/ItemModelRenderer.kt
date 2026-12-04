package io.terslenk.dialoGui.assets

import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.awt.image.BufferedImage
import java.util.zip.ZipFile
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Software renderer for vanilla inventory icons, built from the client jar's own data:
 *
 *  - item definitions (assets/minecraft/items/<name>.json, 1.21.4+) pick the model and tints
 *  - model JSON is resolved through its parent chain (textures, elements, display.gui, gui_light)
 *  - flat items (builtin/generated) are drawn layer by layer, like the inventory does
 *  - element models are rasterised with the model's own gui transform, a z-buffer and vanilla's GUI lighting
 *  - inventory item definitions are respected, including flat door sprites
 *
 * Output is an ARGB image of [size] x [size] pixels, where size = 16 * resolution. Internally everything is drawn
 * at [antialias] times that size and box-filtered down, which smooths the silhouette edges.
 *
 * Not supported: builtin/entity models (chests, banners, beds, heads, shields...), data-component dependent
 * models (potions use their default tint), enchantment glint, counts, durability.
 */
internal class ItemModelRenderer(
    zip: ZipFile,
    resolution: Int = 4,
    private val antialias: Int = 2,
    resourcePacks: List<ZipFile> = emptyList()
) {
    private val assets = PackAssets(listOf(zip) + resourcePacks)

    /** Edge length of a rendered icon in pixels. */
    val size = 16 * resolution

    /** Edge length of the internal (supersampled) canvas. */
    private val cs = size * antialias

    private class Display(val rotation: DoubleArray, val translation: DoubleArray, val scale: DoubleArray)

    private class ResolvedModel(
        val textures: Map<String, String>,
        val elements: JsonArray?,
        val gui: Display,
        val guiLight: String,
        val generated: Boolean,
        val chain: List<String>,
        /** False when the chain had no display.gui and the default block transform was substituted. */
        val hasGui: Boolean
    )

    /** A model picked by an item definition. [offset] is the entry's `transformation.translation` in blocks. */
    private class ItemModel(val model: String, val tints: List<Int>, val offset: DoubleArray)

    /** One model placed in the icon, [offset] blocks away from the origin. */
    private class Part(val model: ResolvedModel, val elements: JsonArray, val tints: List<Int>, val offset: DoubleArray)

    private class FaceGeom(
        val origin: DoubleArray, val u: DoubleArray, val v: DoubleArray,
        val uv: DoubleArray, val normal: DoubleArray
    )

    private class Fragment(val index: Int, val z: Double, val argb: Int)

    private val jsonCache = HashMap<String, JsonObject?>()
    private val textureCache = HashMap<String, BufferedImage?>()
    private val modelCache = HashMap<String, ResolvedModel?>()

    /** Why the last [render] call returned null, for diagnostics. */
    var lastFailure: String? = null
        private set

    // ------------------------------------------------------------------------------------
    // Public API

    /** Direct textures are exact only for a single, untinted generated layer with an identity GUI transform. */
    fun flatIcon(name: String): BufferedImage? {
        val definition = json(PackAssets.path(name, "items", "json"))
        val root = definition?.obj("model")
        if (definition != null && root?.str("type")?.removePrefix("minecraft:") != "model") return null
        if (root?.has("transformation") == true) return null
        val item = itemModels(name).singleOrNull() ?: return null
        if (item.tints.isNotEmpty() || item.offset.any { it != 0.0 }) return null
        val model = resolveModel(item.model) ?: return null
        if (!model.generated || model.elements != null ||
            model.textures.keys.filter { it.startsWith("layer") } != listOf("layer0") ||
            model.gui.rotation.any { it != 0.0 } || model.gui.translation.any { it != 0.0 } ||
            model.gui.scale.any { it != 1.0 }) return null
        return textureOf(model.textures, "#layer0")
    }

    /** Don't use a stock vanilla preview if the active packs change its definition, models, or textures. */
    fun hasPackOverrides(name: String): Boolean {
        if (assets.isOverridden(PackAssets.path(name, "items", "json"))) return true
        return itemModels(name).any { item ->
            val model = resolveModel(item.model)
            assets.isOverridden(PackAssets.path(item.model, "models", "json")) ||
                model?.chain?.any { assets.isOverridden(PackAssets.path(it, "models", "json")) } == true ||
                model?.textures?.values?.filterNot { it.startsWith("#") }
                    ?.any { assets.isOverridden(PackAssets.path(it, "textures", "png")) } == true ||
                (item.tints.isNotEmpty() && assets.isOverridden("assets/minecraft/textures/colormap/grass.png"))
        }
    }

    /** Renders the inventory icon for an item name like "stone" or "diamond_sword". Null if it can't be drawn. */
    fun render(name: String): BufferedImage? {
        lastFailure = null

        val models = itemModels(name)
        if (models.isEmpty()) {
            lastFailure = "no static model in the item definition"
            return null
        }

        val canvas = BufferedImage(cs, cs, BufferedImage.TYPE_INT_ARGB)
        var drew = false

        // Element models of a composite share one scene (one z-buffer, one fit), so multi-block items such as
        // beds (head + foot offset by a block) come out whole. Flat layers are drawn in order around them.
        val pending = ArrayList<Part>()
        fun flush() {
            if (pending.isEmpty()) return
            val fit = pending.any { p -> p.offset.any { it != 0.0 } }
            if (render3d(pending.toList(), fit, canvas)) drew = true
            pending.clear()
        }

        for (item in models) {
            val model = resolveModel(item.model)
            if (model == null) {
                lastFailure = "model ${item.model} missing or builtin/entity"
                continue
            }
            val elements = model.elements
            when {
                elements != null && elements.size() > 0 -> pending += Part(model, elements, item.tints, item.offset)
                model.generated -> {
                    flush()
                    if (renderLayers(model, item.tints, canvas)) drew = true
                }
                else -> if (lastFailure == null) lastFailure = "model ${item.model} has no elements and is not flat"
            }
        }
        flush()

        if (!drew && lastFailure == null) lastFailure = "drew nothing (missing textures?)"
        return if (drew) downsample(canvas) else null
    }

    /** Human-readable dump of how an item resolves, for debugging icons that look wrong. */
    fun describe(name: String): String {
        val sb = StringBuilder()
        val def = json("assets/minecraft/items/$name.json")
        sb.appendLine("item definition: ${def ?: "none (pre-1.21.4 layout)"}")
        for (m in itemModels(name)) {
            val r = resolveModel(m.model)
            if (r == null) {
                sb.appendLine("model ${m.model}: unresolved (missing or builtin/entity), tints=${m.tints}")
            } else {
                sb.appendLine(
                    "model ${m.model}: chain=${r.chain}, elements=${r.elements?.size() ?: 0}, " +
                            "generated=${r.generated}, gui_light=${r.guiLight}, tints=${m.tints}, textures=${r.textures}"
                )
                sb.appendLine(describeGui(r))
            }
        }
        return sb.toString()
    }

    private fun describeGui(r: ResolvedModel): String {
        val d = r.gui
        val src = if (r.hasGui) "from model" else "DEFAULT (no display.gui in chain)"
        return "  gui $src: rotation=${d.rotation.toList()}, translation=${d.translation.toList()}, scale=${d.scale.toList()}"
    }

    // ------------------------------------------------------------------------------------
    // Assets

    private fun json(path: String): JsonObject? {
        if (jsonCache.containsKey(path)) return jsonCache[path]
        val parsed = assets.open(path)?.use { JsonParser.parseReader(it.reader()).asJsonObject }
        jsonCache[path] = parsed
        return parsed
    }

    private fun texture(path: String): BufferedImage? {
        if (textureCache.containsKey(path)) return textureCache[path]
        val image = assets.open(PackAssets.path(path, "textures", "png"))?.use(::readMinecraftTexture)
            ?.let { if (it.height > it.width) it.getSubimage(0, 0, it.width, it.width) else it } // animated: frame 1
        textureCache[path] = image
        return image
    }

    private fun textureOf(textures: Map<String, String>, ref: String?): BufferedImage? {
        var r = ref ?: return null
        var hops = 0
        while (r.startsWith("#") && hops++ < 16) r = textures[r.substring(1)] ?: return null
        if (r.startsWith("#")) return null
        return texture(r.removePrefix("minecraft:"))
    }

    /** Texture entries are a plain string, or {"sprite": "...", ...} in newer versions. */
    private fun textureName(e: JsonElement): String? = when {
        e.isJsonPrimitive -> e.asString
        e.isJsonObject -> e.asJsonObject.str("sprite")
        else -> null
    }

    // ------------------------------------------------------------------------------------
    // Item definition -> models + tints

    private fun itemModels(name: String): List<ItemModel> {
        val def = json(PackAssets.path(name, "items", "json"))
            ?: return listOf(ItemModel("${name.substringBefore(':', "minecraft")}:item/${name.substringAfter(':')}", emptyList(), ORIGIN))
        val root = def.obj("model") ?: return emptyList()
        return collect(root)
    }

    private fun collect(n: JsonObject): List<ItemModel> {
        return when (n.str("type")?.removePrefix("minecraft:")) {
            "model" -> {
                val model = n.str("model") ?: return emptyList()
                listOf(ItemModel(model, tints(n), offsetOf(n)))
            }
            "composite" -> n.getAsJsonArray("models")?.flatMap { collect(it.asJsonObject) } ?: emptyList()
            "condition" -> n.obj("on_false")?.let { collect(it) } ?: emptyList()
            "select" -> selectCase(n)
            "range_dispatch" -> {
                val next = n.obj("fallback")
                    ?: n.getAsJsonArray("entries")?.firstOrNull()?.asJsonObject?.obj("model")
                next?.let { collect(it) } ?: emptyList()
            }
            "special" -> n.str("base")?.let { listOf(ItemModel(it, tints(n), ORIGIN)) } ?: emptyList()
            else -> emptyList()
        }
    }

    /**
     * Translation (in blocks) of a model entry's `transformation`, e.g. the bed foot's [0, 0, 1].
     * Only the translation is applied: rotation and scale in `transformation` are not supported (vanilla's beds
     * use identity there). The matrix form of `transformation` is ignored too.
     */
    private fun offsetOf(n: JsonObject): DoubleArray {
        val t = n.obj("transformation")?.get("translation")?.takeIf { it.isJsonArray }?.asJsonArray
            ?: return ORIGIN
        return DoubleArray(3) { t[it].asDouble }
    }

    private fun selectCase(n: JsonObject): List<ItemModel> {
        val cases = n.getAsJsonArray("cases")
        if (n.str("property")?.removePrefix("minecraft:") == "display_context") {
            cases?.forEach { c ->
                val co = c.asJsonObject
                val w = co.get("when")
                val isGui = w != null &&
                        (if (w.isJsonArray) w.asJsonArray.any { it.asString == "gui" } else w.asString == "gui")
                if (isGui) co.obj("model")?.let { return collect(it) }
            }
        }
        n.obj("fallback")?.let { return collect(it) }
        cases?.firstOrNull()?.asJsonObject?.obj("model")?.let { return collect(it) }
        return emptyList()
    }

    private fun tints(n: JsonObject): List<Int> =
        n.getAsJsonArray("tints")?.map { tint(it.asJsonObject) } ?: emptyList()

    private fun tint(t: JsonObject): Int {
        t.get("value")?.let { return color(it) }
        if (t.str("type")?.removePrefix("minecraft:") == "grass") {
            return grass(t.get("temperature")?.asDouble ?: 1.0, t.get("downfall")?.asDouble ?: 1.0)
        }
        t.get("default")?.let { return color(it) }
        return 0xFFFFFF
    }

    private fun color(e: JsonElement): Int {
        if (e.isJsonArray) {
            val a = e.asJsonArray
            val r = (a[0].asFloat * 255).roundToInt().coerceIn(0, 255)
            val g = (a[1].asFloat * 255).roundToInt().coerceIn(0, 255)
            val b = (a[2].asFloat * 255).roundToInt().coerceIn(0, 255)
            return (r shl 16) or (g shl 8) or b
        }
        return e.asInt and 0xFFFFFF
    }

    private fun grass(temperature: Double, downfall: Double): Int {
        val map = texture("colormap/grass") ?: return 0x79C05A
        val t = temperature.coerceIn(0.0, 1.0)
        val d = downfall.coerceIn(0.0, 1.0) * t
        val x = ((1 - t) * 255).toInt().coerceIn(0, map.width - 1)
        val y = ((1 - d) * 255).toInt().coerceIn(0, map.height - 1)
        return map.getRGB(x, y) and 0xFFFFFF
    }

    // ------------------------------------------------------------------------------------
    // Model resolution

    private fun resolveModel(id: String): ResolvedModel? {
        if (modelCache.containsKey(id)) return modelCache[id]
        val result = buildModel(id)
        modelCache[id] = result
        return result
    }

    private fun buildModel(startId: String): ResolvedModel? {
        val textures = LinkedHashMap<String, String>()
        val chain = ArrayList<String>()
        var elements: JsonArray? = null
        var gui: JsonObject? = null
        var guiLight: String? = null
        var generated = false
        var found = false
        var id: String? = startId
        var depth = 0
        while (id != null && depth++ < 16) {
            val path = id.removePrefix("minecraft:")
            chain += path
            if (path == "builtin/generated") {
                generated = true
                break
            }
            if (path.startsWith("builtin/")) break // builtin/entity, builtin/missing: not drawable here
            val model = json(PackAssets.path(id, "models", "json")) ?: break
            found = true
            model.getAsJsonObject("textures")?.entrySet()?.forEach { (k, v) ->
                textureName(v)?.let { textures.putIfAbsent(k, it) } // child overrides parent
            }
            if (elements == null) elements = model.getAsJsonArray("elements")
            if (gui == null) gui = model.obj("display")?.obj("gui")
            if (guiLight == null) guiLight = model.str("gui_light")
            id = model.str("parent")
        }
        if (!found) return null
        // An element model with no display.gui in its whole chain would be drawn straight from the front, which
        // makes thin models (doors) edge-on. Use vanilla's standard block transform instead.
        val display = if (gui == null && elements != null) {
            Display(doubleArrayOf(30.0, 225.0, 0.0), doubleArrayOf(0.0, 0.0, 0.0), doubleArrayOf(0.625, 0.625, 0.625))
        } else {
            Display(vec(gui, "rotation", 0.0), vec(gui, "translation", 0.0), vec(gui, "scale", 1.0))
        }
        return ResolvedModel(textures, elements, display, guiLight ?: "side", generated, chain, gui != null)
    }

    private fun vec(o: JsonObject?, key: String, def: Double): DoubleArray {
        val a = o?.get(key)?.takeIf { it.isJsonArray }?.asJsonArray ?: return doubleArrayOf(def, def, def)
        return DoubleArray(3) { a[it].asDouble }
    }

    // ------------------------------------------------------------------------------------
    // Flat items (builtin/generated): layer0, layer1, ... drawn in order, tinted by layer index

    private fun renderLayers(m: ResolvedModel, tints: List<Int>, out: BufferedImage): Boolean {
        var drew = false
        var layer = 0
        while (true) {
            val ref = m.textures["layer$layer"] ?: break
            val tex = textureOf(m.textures, ref)
            if (tex != null) {
                val tint = tints.getOrNull(layer)
                for (y in 0 until cs) {
                    for (x in 0 until cs) {
                        val argb = tex.getRGB(x * tex.width / cs, y * tex.height / cs)
                        if (argb ushr 24 == 0) continue
                        out.setRGB(x, y, over(out.getRGB(x, y), tinted(argb, tint)))
                    }
                }
                drew = true
            }
            layer++
        }
        return drew
    }

    // ------------------------------------------------------------------------------------
    // Element models

    private fun render3d(parts: List<Part>, fit: Boolean, out: BufferedImage): Boolean {
        val d = parts[0].model.gui
        val rot = displayMatrix(d.rotation)
        val sc = DoubleArray(3) { d.scale[it].coerceIn(-4.0, 4.0) }
        val tr = DoubleArray(3) { d.translation[it].coerceIn(-80.0, 80.0) / 16.0 }
        val half = cs / 2.0

        val depth = DoubleArray(cs * cs) { Double.NEGATIVE_INFINITY }
        val colors = IntArray(cs * cs)
        val fragments = ArrayList<Fragment>()

        // Model space (blocks) -> GUI space (unit = one block, +x right, +y up, +z toward the viewer).
        // Vanilla: translate(T), rotate(R), scale(S), then the model is shifted by -0.5.
        fun rawGui(p: DoubleArray): DoubleArray {
            val v = doubleArrayOf((p[0] - 0.5) * sc[0], (p[1] - 0.5) * sc[1], (p[2] - 0.5) * sc[2])
            val r = mul(rot, v)
            return doubleArrayOf(r[0] + tr[0], r[1] + tr[1], r[2] + tr[2])
        }

        // Optional auto-fit (tall or wide multi-block models): scale and centre the projected bounds in the icon.
        var fitK = 1.0
        var fitCx = 0.0
        var fitCy = 0.0
        if (fit) {
            var minX = Double.MAX_VALUE; var maxX = -Double.MAX_VALUE
            var minY = Double.MAX_VALUE; var maxY = -Double.MAX_VALUE
            for (part in parts) {
                for (e in part.elements) {
                    val el = e.asJsonObject
                    val from = el.getAsJsonArray("from") ?: continue
                    val to = el.getAsJsonArray("to") ?: continue
                    for (cx in 0..1) for (cy in 0..1) for (cz in 0..1) {
                        val g = rawGui(doubleArrayOf(
                            (if (cx == 0) from[0].asDouble else to[0].asDouble) / 16 + part.offset[0],
                            (if (cy == 0) from[1].asDouble else to[1].asDouble) / 16 + part.offset[1],
                            (if (cz == 0) from[2].asDouble else to[2].asDouble) / 16 + part.offset[2]
                        ))
                        minX = min(minX, g[0]); maxX = max(maxX, g[0])
                        minY = min(minY, g[1]); maxY = max(maxY, g[1])
                    }
                }
            }
            if (maxX > minX && maxY > minY) {
                fitK = FIT_FILL / max(maxX - minX, maxY - minY)
                fitCx = (minX + maxX) / 2
                fitCy = (minY + maxY) / 2
            }
        }

        fun toGui(p: DoubleArray): DoubleArray {
            val r = rawGui(p)
            return doubleArrayOf((r[0] - fitCx) * fitK, (r[1] - fitCy) * fitK, r[2] * fitK)
        }

        for (part in parts) {
            val m = part.model
            val off = part.offset

            for (elementJson in part.elements) {
                val el = elementJson.asJsonObject
                val from = el.getAsJsonArray("from") ?: continue
                val to = el.getAsJsonArray("to") ?: continue
                val f = DoubleArray(3) { from[it].asDouble }
                val t = DoubleArray(3) { to[it].asDouble }
                val faces = el.obj("faces") ?: continue

                // Element rotation (axis/angle around an origin, optional rescale).
                val rotation = el.obj("rotation")
                val ro = rotation?.get("origin")?.takeIf { it.isJsonArray }?.asJsonArray
                    ?.let { doubleArrayOf(it[0].asDouble / 16, it[1].asDouble / 16, it[2].asDouble / 16) }
                    ?: doubleArrayOf(0.5, 0.5, 0.5)
                val axis = rotation?.str("axis")
                val angle = Math.toRadians(rotation?.get("angle")?.asDouble ?: 0.0)
                val cosA = cos(angle)
                val sinA = sin(angle)
                val k = if (rotation?.get("rescale")?.asBoolean == true && abs(cosA) > 1e-6) 1.0 / abs(cosA) else 1.0

                fun rotateVec(v: DoubleArray): DoubleArray = when (axis) {
                    "x" -> doubleArrayOf(v[0], v[1] * cosA - v[2] * sinA, v[1] * sinA + v[2] * cosA)
                    "y" -> doubleArrayOf(v[0] * cosA + v[2] * sinA, v[1], -v[0] * sinA + v[2] * cosA)
                    "z" -> doubleArrayOf(v[0] * cosA - v[1] * sinA, v[0] * sinA + v[1] * cosA, v[2])
                    else -> v
                }

                fun rescaleVec(v: DoubleArray): DoubleArray = when (axis) {
                    "x" -> doubleArrayOf(v[0], v[1] * k, v[2] * k)
                    "y" -> doubleArrayOf(v[0] * k, v[1], v[2] * k)
                    "z" -> doubleArrayOf(v[0] * k, v[1] * k, v[2])
                    else -> v
                }

                fun place(p: DoubleArray): DoubleArray {
                    val r = rescaleVec(rotateVec(doubleArrayOf(p[0] - ro[0], p[1] - ro[1], p[2] - ro[2])))
                    return toGui(doubleArrayOf(r[0] + ro[0] + off[0], r[1] + ro[1] + off[1], r[2] + ro[2] + off[2]))
                }

                for ((dir, faceElement) in faces.entrySet()) {
                    val face = faceElement.asJsonObject
                    val geom = faceGeometry(dir, f, t) ?: continue
                    val tex = textureOf(m.textures, face.str("texture")) ?: continue

                    val uv = face.get("uv")?.takeIf { it.isJsonArray }?.asJsonArray
                        ?.let { a -> DoubleArray(4) { a[it].asDouble } } ?: geom.uv
                    val faceRot = (((face.get("rotation")?.asInt ?: 0) % 360) + 360) % 360
                    val tintIndex = face.get("tintindex")?.asInt ?: -1
                    val tint = if (tintIndex >= 0) part.tints.getOrNull(tintIndex) else null

                    // Face corner and edge vectors in GUI space.
                    val p0 = place(geom.origin)
                    val p1 = place(doubleArrayOf(
                        geom.origin[0] + geom.u[0], geom.origin[1] + geom.u[1], geom.origin[2] + geom.u[2]))
                    val p2 = place(doubleArrayOf(
                        geom.origin[0] + geom.v[0], geom.origin[1] + geom.v[1], geom.origin[2] + geom.v[2]))

                    // Normal for lighting: element rotation, then R * (n / S).
                    val ne = rotateVec(geom.normal)
                    val nv = normalize(mul(rot, doubleArrayOf(
                        ne[0] / nonZero(sc[0]), ne[1] / nonZero(sc[1]), ne[2] / nonZero(sc[2]))))
                    val shade = shadeFactor(nv, m.guiLight)

                    // Screen space: x right, y down, unit = `cs` pixels. Depth: larger z = nearer.
                    val sx0 = half + p0[0] * cs
                    val sy0 = half - p0[1] * cs
                    val z0 = p0[2]
                    val ax = (p1[0] - p0[0]) * cs
                    val ay = -(p1[1] - p0[1]) * cs
                    val az = p1[2] - p0[2]
                    val bx = (p2[0] - p0[0]) * cs
                    val by = -(p2[1] - p0[1]) * cs
                    val bz = p2[2] - p0[2]
                    val det = ax * by - ay * bx
                    if (abs(det) < 1e-9) continue // edge-on

                    val xs = doubleArrayOf(sx0, sx0 + ax, sx0 + bx, sx0 + ax + bx)
                    val ys = doubleArrayOf(sy0, sy0 + ay, sy0 + by, sy0 + ay + by)
                    val minX = max(0, floor(xs.min()).toInt())
                    val maxX = min(cs - 1, ceil(xs.max()).toInt())
                    val minY = max(0, floor(ys.min()).toInt())
                    val maxY = min(cs - 1, ceil(ys.max()).toInt())

                    for (py in minY..maxY) {
                        for (px in minX..maxX) {
                            val dx = px + 0.5 - sx0
                            val dy = py + 0.5 - sy0
                            val s = (dx * by - dy * bx) / det
                            val tt = (ax * dy - ay * dx) / det
                            if (s < -EPS || s > 1 + EPS || tt < -EPS || tt > 1 + EPS) continue
                            val sc1 = s.coerceIn(0.0, 0.999999)
                            val tc1 = tt.coerceIn(0.0, 0.999999)

                            // Texture rotation (clockwise), then UV region -> texel.
                            val a = when (faceRot) { 90 -> tc1; 180 -> 1 - sc1; 270 -> 1 - tc1; else -> sc1 }
                            val b = when (faceRot) { 90 -> 1 - sc1; 180 -> 1 - tc1; 270 -> sc1; else -> tc1 }
                            val u = uv[0] + a * (uv[2] - uv[0])
                            val v = uv[1] + b * (uv[3] - uv[1])
                            val tx = floor(u / 16.0 * tex.width).toInt().coerceIn(0, tex.width - 1)
                            val ty = floor(v / 16.0 * tex.height).toInt().coerceIn(0, tex.height - 1)

                            val argb = tex.getRGB(tx, ty)
                            val alpha = argb ushr 24
                            if (alpha == 0) continue
                            val z = z0 + s * az + tt * bz
                            val shaded = shadePixel(tinted(argb, tint), shade)
                            val i = py * cs + px
                            if (alpha == 255) {
                                // LEQUAL depth test: later elements win ties (e.g. grass overlay on the same plane).
                                if (z >= depth[i] - 1e-7) {
                                    depth[i] = z
                                    colors[i] = shaded
                                }
                            } else {
                                fragments += Fragment(i, z, shaded)
                            }
                        }
                    }
                }
            }
        }

        // Translucent texels (glass, ice, ...): far to near, only if not behind an opaque pixel.
        fragments.sortBy { it.z }
        for (fr in fragments) {
            if (fr.z >= depth[fr.index] - 1e-7) colors[fr.index] = over(colors[fr.index], fr.argb)
        }

        var drew = false
        for (i in colors.indices) {
            if (colors[i] ushr 24 == 0) continue
            val x = i % cs
            val y = i / cs
            out.setRGB(x, y, over(out.getRGB(x, y), colors[i]))
            drew = true
        }
        return drew
    }

    /**
     * Origin/edge vectors (in block units) and default UVs (0..16) of one face, following vanilla's vertex order so
     * that texture u runs along [FaceGeom.u] and v along [FaceGeom.v].
     */
    private fun faceGeometry(dir: String, f: DoubleArray, t: DoubleArray): FaceGeom? {
        val x0 = f[0] / 16; val y0 = f[1] / 16; val z0 = f[2] / 16
        val x1 = t[0] / 16; val y1 = t[1] / 16; val z1 = t[2] / 16
        val dx = x1 - x0; val dy = y1 - y0; val dz = z1 - z0
        return when (dir) {
            "down" -> FaceGeom(
                doubleArrayOf(x0, y0, z1), doubleArrayOf(dx, 0.0, 0.0), doubleArrayOf(0.0, 0.0, -dz),
                doubleArrayOf(f[0], 16 - t[2], t[0], 16 - f[2]), doubleArrayOf(0.0, -1.0, 0.0)
            )
            "up" -> FaceGeom(
                doubleArrayOf(x0, y1, z0), doubleArrayOf(dx, 0.0, 0.0), doubleArrayOf(0.0, 0.0, dz),
                doubleArrayOf(f[0], f[2], t[0], t[2]), doubleArrayOf(0.0, 1.0, 0.0)
            )
            "north" -> FaceGeom(
                doubleArrayOf(x1, y1, z0), doubleArrayOf(-dx, 0.0, 0.0), doubleArrayOf(0.0, -dy, 0.0),
                doubleArrayOf(16 - t[0], 16 - t[1], 16 - f[0], 16 - f[1]), doubleArrayOf(0.0, 0.0, -1.0)
            )
            "south" -> FaceGeom(
                doubleArrayOf(x0, y1, z1), doubleArrayOf(dx, 0.0, 0.0), doubleArrayOf(0.0, -dy, 0.0),
                doubleArrayOf(f[0], 16 - t[1], t[0], 16 - f[1]), doubleArrayOf(0.0, 0.0, 1.0)
            )
            "west" -> FaceGeom(
                doubleArrayOf(x0, y1, z0), doubleArrayOf(0.0, 0.0, dz), doubleArrayOf(0.0, -dy, 0.0),
                doubleArrayOf(f[2], 16 - t[1], t[2], 16 - f[1]), doubleArrayOf(-1.0, 0.0, 0.0)
            )
            "east" -> FaceGeom(
                doubleArrayOf(x1, y1, z1), doubleArrayOf(0.0, 0.0, -dz), doubleArrayOf(0.0, -dy, 0.0),
                doubleArrayOf(16 - t[2], 16 - t[1], 16 - f[2], 16 - f[1]), doubleArrayOf(1.0, 0.0, 0.0)
            )
            else -> null
        }
    }

    // ------------------------------------------------------------------------------------
    // Pixels

    /** JOML rotationXYZ: matrix = Rx * Ry * Rz (so Y is applied before X for the usual [30, 225, 0]). */
    private fun displayMatrix(deg: DoubleArray): DoubleArray =
        matMul(rotX(deg[0]), matMul(rotY(deg[1] * YAW_SIGN), rotZ(deg[2])))

    /**
     * Vanilla GUI lighting: min(1, AMBIENT + DIFFUSE * (max(0, n.L0) + max(0, n.L1))).
     * "front" (flat) lighting is used by gui_light: front models, "side" by block-like models.
     */
    private fun shadeFactor(n: DoubleArray, guiLight: String): Double {
        val lights = if (guiLight == "front") FLAT_LIGHTS else SIDE_LIGHTS
        var sum = 0.0
        for (l in lights) sum += max(0.0, n[0] * l[0] + n[1] * l[1] + n[2] * l[2])
        return min(1.0, AMBIENT + DIFFUSE * sum)
    }

    private fun shadePixel(argb: Int, shade: Double): Int {
        if (shade >= 0.9999) return argb
        val a = argb ushr 24
        val r = (((argb shr 16) and 0xFF) * shade).toInt()
        val g = (((argb shr 8) and 0xFF) * shade).toInt()
        val b = ((argb and 0xFF) * shade).toInt()
        return (a shl 24) or (r shl 16) or (g shl 8) or b
    }

    private fun tinted(argb: Int, tint: Int?): Int {
        if (tint == null || (tint and 0xFFFFFF) == 0xFFFFFF) return argb
        val a = argb ushr 24
        val r = ((argb shr 16) and 0xFF) * ((tint shr 16) and 0xFF) / 255
        val g = ((argb shr 8) and 0xFF) * ((tint shr 8) and 0xFF) / 255
        val b = (argb and 0xFF) * (tint and 0xFF) / 255
        return (a shl 24) or (r shl 16) or (g shl 8) or b
    }

    /** Standard "source over" alpha compositing on non-premultiplied ARGB. */
    private fun over(dst: Int, src: Int): Int {
        val sa = (src ushr 24) / 255f
        if (sa <= 0f) return dst
        val da = (dst ushr 24) / 255f
        val oa = sa + da * (1 - sa)
        fun ch(shift: Int): Int {
            val sc = (src shr shift) and 0xFF
            val dc = (dst shr shift) and 0xFF
            return ((sc * sa + dc * da * (1 - sa)) / oa).roundToInt().coerceIn(0, 255)
        }
        return ((oa * 255).roundToInt() shl 24) or (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
    }

    /** Alpha-weighted box filter from the supersampled canvas to the final icon size. */
    private fun downsample(src: BufferedImage): BufferedImage {
        if (antialias <= 1) return src
        val out = BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB)
        val n = antialias * antialias
        for (y in 0 until size) {
            for (x in 0 until size) {
                var a = 0
                var r = 0
                var g = 0
                var b = 0
                for (dy in 0 until antialias) {
                    for (dx in 0 until antialias) {
                        val p = src.getRGB(x * antialias + dx, y * antialias + dy)
                        val pa = p ushr 24
                        a += pa
                        r += ((p shr 16) and 0xFF) * pa
                        g += ((p shr 8) and 0xFF) * pa
                        b += (p and 0xFF) * pa
                    }
                }
                if (a == 0) continue
                out.setRGB(x, y, ((a / n) shl 24) or ((r / a) shl 16) or ((g / a) shl 8) or (b / a))
            }
        }
        return out
    }

    companion object {
        private const val EPS = 1e-7

        /** Fraction of the icon a fitted multi-block model fills. */
        private const val FIT_FILL = 0.94

        /** Set to -1.0 if the left/right side faces of block icons come out mirrored. */
        private const val YAW_SIGN = 1.0

        /** GUI lighting: brightness = AMBIENT + DIFFUSE * (diffuse from the two inventory lights). Raise AMBIENT to brighten sides. */
        const val AMBIENT = 0.4
        const val DIFFUSE = 0.6

        private val ORIGIN = doubleArrayOf(0.0, 0.0, 0.0)

        /**
         * The classic inventory lights: directions (0.2, 1, -0.7) and (-0.2, 1, 0.7), rotated into eye space by
         * rotate(-30, Y) then rotate(165, X), as RenderHelper.enableGUIStandardItemLighting did. Eye space has y
         * down while this renderer's normals have y up, so y is flipped.
         * For a plain cube this gives top 1.0, left about 0.64, right about 0.44.
         */
        private val SIDE_LIGHTS: Array<DoubleArray> = run {
            val m = matMul(rotY(-30.0), rotX(165.0))
            arrayOf(unit(0.2, 1.0, -0.7), unit(-0.2, 1.0, 0.7)).map { l ->
                val e = mul(m, l)
                doubleArrayOf(e[0], -e[1], e[2])
            }.toTypedArray()
        }

        /** Flat lighting: both lights in front, so a face turned toward the viewer is fully lit. */
        private val FLAT_LIGHTS = arrayOf(unit(-0.2, 1.0, 0.7), unit(0.2, 1.0, 0.7))
    }
}

private fun JsonObject.str(key: String): String? = get(key)?.takeIf { it.isJsonPrimitive }?.asString

private fun JsonObject.obj(key: String): JsonObject? = get(key)?.takeIf { it.isJsonObject }?.asJsonObject

private fun rotX(deg: Double): DoubleArray {
    val a = Math.toRadians(deg); val c = cos(a); val s = sin(a)
    return doubleArrayOf(1.0, 0.0, 0.0, 0.0, c, -s, 0.0, s, c)
}

private fun rotY(deg: Double): DoubleArray {
    val a = Math.toRadians(deg); val c = cos(a); val s = sin(a)
    return doubleArrayOf(c, 0.0, s, 0.0, 1.0, 0.0, -s, 0.0, c)
}

private fun rotZ(deg: Double): DoubleArray {
    val a = Math.toRadians(deg); val c = cos(a); val s = sin(a)
    return doubleArrayOf(c, -s, 0.0, s, c, 0.0, 0.0, 0.0, 1.0)
}

private fun matMul(a: DoubleArray, b: DoubleArray): DoubleArray {
    val r = DoubleArray(9)
    for (i in 0 until 3) for (j in 0 until 3) {
        r[i * 3 + j] = a[i * 3] * b[j] + a[i * 3 + 1] * b[3 + j] + a[i * 3 + 2] * b[6 + j]
    }
    return r
}

private fun mul(m: DoubleArray, v: DoubleArray) = doubleArrayOf(
    m[0] * v[0] + m[1] * v[1] + m[2] * v[2],
    m[3] * v[0] + m[4] * v[1] + m[5] * v[2],
    m[6] * v[0] + m[7] * v[1] + m[8] * v[2]
)

private fun unit(x: Double, y: Double, z: Double): DoubleArray {
    val len = sqrt(x * x + y * y + z * z)
    return doubleArrayOf(x / len, y / len, z / len)
}

private fun normalize(v: DoubleArray): DoubleArray {
    val len = sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2])
    return if (len < 1e-9) v else doubleArrayOf(v[0] / len, v[1] / len, v[2] / len)
}

private fun nonZero(v: Double) = if (abs(v) < 1e-6) 1e-6 else v
