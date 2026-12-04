package io.terslenk.dialoGui.demo

import com.sun.net.httpserver.HttpServer
import io.papermc.paper.dialog.Dialog
import io.papermc.paper.plugin.lifecycle.event.types.LifecycleEvents
import net.kyori.adventure.key.Key
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.event.HoverEvent
import net.kyori.adventure.text.format.ShadowColor
import net.kyori.adventure.text.format.TextColor
import org.bukkit.entity.Player
import org.bukkit.event.EventHandler
import org.bukkit.event.Listener
import org.bukkit.event.player.PlayerQuitEvent
import org.bukkit.event.player.PlayerResourcePackStatusEvent
import org.bukkit.Registry
import org.bukkit.inventory.ItemType
import io.papermc.paper.datacomponent.DataComponentTypes
import io.terslenk.dialoGui.layout.BlobTileset
import io.terslenk.dialoGui.core.FirstUseBuild
import io.terslenk.dialoGui.assets.ItemCatalog
import io.terslenk.dialoGui.assets.ItemModelRenderer
import io.terslenk.dialoGui.assets.NovaAssets
import io.terslenk.dialoGui.assets.VanillaItemIcons
import io.terslenk.dialoGui.layout.WidgetFonts
import io.terslenk.dialoGui.layout.GridInteractionMode
import io.terslenk.dialoGui.assets.BundledItemAssets
import io.terslenk.dialoGui.assets.CreativeItemCatalog
import io.terslenk.dialoGui.assets.DemoFontContext
import io.terslenk.dialoGui.assets.DemoPackResources
import io.terslenk.dialoGui.core.DialoGui
import io.terslenk.dialoGui.dialog.DialogSessions
import io.terslenk.dialoGui.dialog.PlayerUiRuntime
import io.terslenk.dialoGui.assets.UiAssets
import io.terslenk.dialoGui.viewport.PlayerViewport
import io.terslenk.dialoGui.viewport.PlayerViewportStore
import io.terslenk.dialoGui.viewport.ViewportCalibration
import io.terslenk.dialoGui.viewport.ViewportCalibrationDialog
import net.kyori.adventure.resource.ResourcePackInfo
import net.kyori.adventure.resource.ResourcePackRequest
import java.net.URI
import java.util.UUID
import java.util.concurrent.CompletableFuture
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import org.bukkit.plugin.java.JavaPlugin
import org.bukkit.scheduler.BukkitTask
import java.net.InetSocketAddress
import java.nio.file.Files
import java.nio.file.Path
import java.io.File
import java.security.MessageDigest
import java.util.HexFormat
import java.util.logging.Level
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

class DialoGuiTestPlugin : JavaPlugin(), Listener {

    private lateinit var guiBuilder: DialoGui
    private lateinit var testDialog: Dialog
    private lateinit var layerProofDialog: Dialog
    private lateinit var hitProofDialog: Dialog
    private lateinit var assetProofDialog: Dialog
    private lateinit var guiProof: GuiProofDialog
    private lateinit var controlsProof: ControlsProofDialog
    private lateinit var smartProof: SmartProofDialog
    private lateinit var editorInventory: io.terslenk.dialoGui.editor.EditorProjectRuntime
    private lateinit var editorProof: io.terslenk.dialoGui.editor.EditorProjectRuntime
    private lateinit var jeiHitDemo: JeiDemoDialog
    private lateinit var jeiDemo: JeiDemoDialog
    private lateinit var viewportCalibration: ViewportCalibrationDialog
    private val dialogSessions = DialogSessions()
    private val uiRuntime = PlayerUiRuntime(this, dialogSessions)
    private val viewportStore by lazy { PlayerViewportStore(this) }
    private lateinit var widgetFonts: WidgetFonts
    private lateinit var icons: VanillaItemIcons
    private var httpServer: HttpServer? = null
    private var devBridge: DevPreviewBridge? = null
    private val devSubscribers = mutableSetOf<UUID>()
    private var activePackDirectory: Path? = null
    private var activeFontContext: DemoFontContext? = null
    private var activeNamedAssets: UiAssets? = null
    private var packHash: ByteArray = ByteArray(0)
    private var activePackId: UUID = UUID.nameUUIDFromBytes("dialo_gui:ui".toByteArray())

    private val firstBuild = FirstUseBuild<Unit>()
    private val assetWorker = Executors.newSingleThreadExecutor { task ->
        Thread(task, "DialoGui-assets").apply { isDaemon = true }
    }
    private var ready = false
    private val loadedPlayers = mutableSetOf<UUID>()
    private val requestedPlayers = mutableSetOf<UUID>()
    private val pendingOpens = mutableMapOf<UUID, (Player) -> Unit>()
    private val packTimeouts = mutableMapOf<UUID, BukkitTask>()
    private var browserItemIds: List<String> = emptyList()

    override fun onEnable() {

        this.lifecycleManager.registerEventHandler(LifecycleEvents.COMMANDS) { event ->
            event.registrar().register("testgui") { source, _ ->
                val sender = source.sender
                if (sender is Player) {
                    requestOpen(sender) { it.showDialog(testDialog) }
                }
            }
            event.registrar().register("layerproof") { source, _ ->
                val sender = source.sender
                if (sender is Player) {
                    requestOpen(sender) { it.showDialog(layerProofDialog) }
                }
            }
            event.registrar().register("iconinfo") { source, args ->
                val name = args.firstOrNull()?.removePrefix("minecraft:") ?: return@register
                val assets = BundledItemAssets.modelAssets(server.minecraftVersion, dataFolder.toPath().resolve("asset-cache"))
                val text = ZipFile(assets.toFile()).use { ItemModelRenderer(it, 1, 1).describe(name) }
                logger.info("iconinfo $name:\n$text")
                source.sender.sendMessage(Component.text("iconinfo for $name printed to the console"))
            }
            event.registrar().register("hitproof") { source, _ ->
                val sender = source.sender
                if (sender is Player) requestOpen(sender) { it.showDialog(hitProofDialog) }
            }
            event.registrar().register("assetproof") { source, _ ->
                val sender = source.sender
                if (sender is Player) requestOpen(sender) { it.showDialog(assetProofDialog) }
            }
            event.registrar().register("guiproof") { source, _ ->
                val sender = source.sender
                if (sender is Player) requestOpen(sender) { guiProof.open(it) }
            }
            event.registrar().register("controlsproof") { source, _ ->
                val sender = source.sender
                if (sender is Player) requestOpen(sender) { controlsProof.open(it) }
            }
            event.registrar().register("smartproof") { source, _ ->
                val sender = source.sender
                if (sender is Player) requestOpen(sender) { smartProof.open(it) }
            }
            event.registrar().register("editorproof") { source, args ->
                val sender=source.sender
                if(sender is Player)requestOpen(sender){if(args.firstOrNull()=="inventory")editorInventory.open(it) else editorProof.open(it)}
            }
            event.registrar().register("uirefresh") { source, _ ->
                val sender = source.sender
                if (sender is Player && !uiRuntime.refresh(sender)) {
                    sender.sendMessage(Component.text("Open /jeihit, /guiproof, /controlsproof, /smartproof or /editorproof first."))
                }
            }
            event.registrar().register("jeihit") { source, args ->
                val sender = source.sender
                if (sender is Player) requestOpen(sender) { jeiHitDemo.open(it, args.joinToString(" ")) }
            }
            event.registrar().register("jei") { source, args ->
                val sender = source.sender
                if (sender is Player) {
                    requestOpen(sender) { jeiDemo.open(it, args.joinToString(" ")) }
                }
            }
            event.registrar().register("guiscale") { source, args ->
                val sender = source.sender
                if (sender !is Player) return@register
                val arg = args.firstOrNull()?.trim()?.lowercase()
                when {
                    arg == null -> requestOpen(sender) { viewportCalibration.open(it) }
                    arg == "reset" -> {
                        val reset = viewportStore.clear(sender)
                        sender.sendMessage(Component.text("Dialog width reset to default (${reset.width}px)."))
                    }
                    arg == "status" || arg == "info" -> {
                        val vp = viewportStore.get(sender)
                        val plan = JeiDemoDialog.JeiLayoutPlan.forViewport(vp)
                        val state = if (vp.calibrated) "calibrated" else "default"
                        val mode = if (plan.tabbed) "tabbed" else "${plan.jeiColumns} JEI cols, ${plan.totalWidth}px total"
                        sender.sendMessage(Component.text("Dialog width: ${vp.width}px ($state, ${vp.tier.name.lowercase()}) -> $mode"))
                    }
                    else -> {
                        val parsed = arg.toIntOrNull()
                        if (parsed == null || parsed !in PlayerViewport.MIN_SUPPORTED_WIDTH..PlayerViewport.MAX_SUPPORTED_WIDTH) {
                            sender.sendMessage(Component.text("Usage: /guiscale [reset|status|${PlayerViewport.MIN_SUPPORTED_WIDTH}..${PlayerViewport.MAX_SUPPORTED_WIDTH}]"))
                        } else {
                            val updated = viewportStore.set(sender, parsed)
                            sender.sendMessage(Component.text("Dialog width set to ${updated.width}px (${updated.tier.name.lowercase()})."))
                        }
                    }
                }
            }
            event.registrar().register("devbridge") { source, args ->
                val sender = source.sender
                val action = args.firstOrNull()?.lowercase() ?: if (devBridge?.isRunning == true) "status" else "start"
                when (action) {
                    "stop" -> {
                        stopDevBridge()
                        devSubscribers.clear()
                        sender.sendMessage(Component.text("DialoGui live dev bridge stopped."))
                    }
                    "status" -> {
                        val bridge = devBridge
                        if (bridge?.isRunning == true) {
                            if (sender is Player) devSubscribers.add(sender.uniqueId)
                            sender.sendMessage(Component.text("DialoGui live dev bridge is running on http://127.0.0.1:${bridge.actualPort} (run /devbridge stop to disable)."))
                        } else {
                            sender.sendMessage(Component.text("DialoGui live dev bridge is stopped. Run /devbridge start to enable."))
                        }
                    }
                    else -> {
                        if (sender is Player) devSubscribers.add(sender.uniqueId)
                        val port = startDevBridge()
                        sender.sendMessage(Component.text("DialoGui live dev bridge listening on http://127.0.0.1:$port. Click 'Send to local server' in the web editor to preview live!"))
                    }
                }
            }
        }

        server.pluginManager.registerEvents(this, this)
        if (System.getProperty("dialogui.devBridge")?.equals("true", ignoreCase = true) == true) {
            val port = startDevBridge()
            logger.info("DialoGui live dev bridge enabled on http://127.0.0.1:$port (-Ddialogui.devBridge=true)")
        }

        logger.info("DialoGui ready. Assets will be built on the first /jei, /testgui or /layerproof request.")
    }

    override fun onDisable() {
        uiRuntime.clear()
        dialogSessions.clear()
        assetWorker.shutdownNow()
        stopDevBridge()
        devSubscribers.clear()
        httpServer?.stop(0)
        pendingOpens.clear()
    }

    private fun requestOpen(player: Player, open: (Player) -> Unit) {
        uiRuntime.close(player.uniqueId)
        dialogSessions.close(player.uniqueId)
        pendingOpens[player.uniqueId] = open
        if (!ready) player.sendMessage(Component.text("Preparing item browser assets..."))
        firstBuild.getOrStart(::buildOnFirstUse).whenComplete { _, error ->
            if (!isEnabled || !player.isOnline) return@whenComplete
            if (error != null) {
                pendingOpens.remove(player.uniqueId)
                val cause = error.cause ?: error
                player.sendMessage(Component.text("Could not prepare the browser: ${cause.message}. You can retry /jei."))
                logger.log(Level.SEVERE, "Browser asset build failed", cause)
            } else if (player.uniqueId in loadedPlayers) {
                pendingOpens.remove(player.uniqueId)?.invoke(player)
            } else if (requestedPlayers.add(player.uniqueId)) {
                val packUrl = System.getProperty("dialogui.packUrl", "http://localhost:8080/resourcepack.zip")
                val packHost = runCatching { URI(packUrl).host?.lowercase() }.getOrNull()
                if (packHost in setOf("localhost", "127.0.0.1", "::1")) {
                    if (player.address?.address?.isLoopbackAddress != true) {
                        logger.warning("The demo resource pack URL '$packUrl' is only reachable from the server computer. " +
                            "Remote players need -Ddialogui.packUrl=https://your-host/resourcepack.zip and a public pack host.")
                        player.sendMessage(Component.text("The JEI pack URL uses localhost. For remote clients, configure -Ddialogui.packUrl to a reachable resource-pack URL."))
                        requestedPlayers.remove(player.uniqueId)
                        pendingOpens.remove(player.uniqueId)
                        return@whenComplete
                    }
                }
                val info = ResourcePackInfo.resourcePackInfo(activePackId,
                    URI(packUrl),
                    HexFormat.of().formatHex(packHash))
                player.sendResourcePacks(ResourcePackRequest.resourcePackRequest()
                    .replace(false).packs(info).required(false)
                    .prompt(Component.text("Load the item browser icons")).build())
                packTimeouts.remove(player.uniqueId)?.cancel()
                packTimeouts[player.uniqueId] = server.scheduler.runTaskLater(this, Runnable {
                    packTimeouts.remove(player.uniqueId)
                    if (requestedPlayers.remove(player.uniqueId)) {
                        pendingOpens.remove(player.uniqueId)
                        if (player.isOnline) player.sendMessage(Component.text("Browser pack loading timed out. Retry /jei."))
                    }
                }, 2400L)
            }
        }
    }

    /** Snapshot registries on the server thread, render/download off-thread, publish once on the server thread. */
    private fun buildOnFirstUse(): CompletableFuture<Unit> {
        val result = CompletableFuture<Unit>()
        val registeredItems = Registry.ITEM.filter { it != ItemType.AIR }
        val nova = server.pluginManager.getPlugin("Nova")
        val novaPack = nova?.let(NovaAssets::packInfo)
        val itemTypes = nova?.let { NovaAssets.visibleItems(it, registeredItems) } ?: registeredItems
        // Registry iteration is not a display order. Keep Minecraft's curated creative order.
        val itemIds = CreativeItemCatalog.load(itemTypes.map { it.key().asString() })
            .category(ItemCatalog.ALL).items
        val models = itemTypes.associate { it.key().asString() to
            (it.getDefaultData(DataComponentTypes.ITEM_MODEL)?.asString() ?: it.key().asString()) }
        // The JEI pages are creative-ordered, but a real player may carry a
        // command-only or otherwise non-creative item. Bake ALL registered item
        // types so the inventory overlay can still show their default icons.
        val iconItemIds = (itemIds + itemTypes.map { it.key().asString() }).distinct()
        val version = server.minecraftVersion
        // The demo's fonts/textures are embedded in the JAR. Only an explicitly configured
        // external pack overrides them; no source checkout is required next to the server.
        val packDirectory = System.getProperty("dialogui.packDirectory")?.takeIf { it.isNotBlank() }
            ?.let { Path.of(it).toAbsolutePath().normalize().also { dir ->
                require(Files.isRegularFile(dir.resolve("assets/dialo_gui/font/default.json"))) {
                    "Configured dialogui.packDirectory lacks assets/dialo_gui/font/default.json: $dir"
                }
            } } ?: DemoPackResources.install(dataFolder.toPath().resolve("demo-pack"))
        CompletableFuture.supplyAsync({
            val context = DemoFontContext(packDirectory)
            val assetCache = dataFolder.toPath().resolve("asset-cache")
            val iconDiskCache = dataFolder.toPath().resolve("icon-cache")
            val novaPacks = novaPack?.let { listOf(NovaAssets.download(it, assetCache).toFile()) }
                ?: emptyList()
            val extraPacks = discoverExtraPacks(dataFolder.toPath())
            val packs = novaPacks + extraPacks
            val allowList = System.getProperty("dialogui.itemAllowList")
                ?.split(',')
                ?.map { it.trim() }
                ?.filter { it.isNotEmpty() }
                ?.toSet()
                ?.takeIf { it.isNotEmpty() }
            val rendererMode = System.getProperty("dialogui.iconRenderer", "tessera").trim().lowercase()
            val iconStartMs = System.currentTimeMillis()
            val generatedIcons = if (rendererMode != "builtin") {
                try {
                    VanillaItemIcons.bundledWithTessera(
                        minecraftVersion = version,
                        cacheDirectory = assetCache,
                        itemIds = iconItemIds,
                        baseAscent = context.ascentOf('\uE100'),
                        shift = JeiDemoDialog.importedItemIconShift(),
                        resourcePacks = packs,
                        itemModels = models,
                        includeItems = allowList,
                        diskCache = iconDiskCache
                    )
                } catch (t: Throwable) {
                    logger.log(Level.WARNING, "Tessera icon renderer unavailable (${t.message}); falling back to built-in renderer.", t)
                    VanillaItemIcons.bundled(
                        version, assetCache, iconItemIds, context.ascentOf('\uE100'),
                        JeiDemoDialog.importedItemIconShift(), resourcePacks = packs,
                        itemModels = models, includeItems = allowList, diskCache = iconDiskCache
                    )
                }
            } else {
                VanillaItemIcons.bundled(
                    version, assetCache, iconItemIds, context.ascentOf('\uE100'),
                    JeiDemoDialog.importedItemIconShift(), resourcePacks = packs,
                    itemModels = models, includeItems = allowList, diskCache = iconDiskCache
                )
            }
            val iconElapsedMs = System.currentTimeMillis() - iconStartMs
            logger.info(
                (if (generatedIcons.fromCache) "Loaded" else "Baked") +
                    " ${generatedIcons.iconCount} item icons in ${iconElapsedMs} ms" +
                    " (renderer=$rendererMode, atlases=${generatedIcons.atlasCount}, extraPacks=${extraPacks.size}" +
                    (if (generatedIcons.fromCache) ", cache=HIT)" else ", cache=MISS)")
            )
            context to generatedIcons
        }, assetWorker).whenComplete { assets, error ->
            if (!isEnabled) { result.cancel(false); return@whenComplete }
            server.scheduler.runTask(this, Runnable {
                if (error != null) result.completeExceptionally(error)
                else try {
                    icons = assets.second
                    browserItemIds = itemIds
                    val namedAssets = UiAssets()
                    AssetProofDialog.register(namedAssets, packDirectory)
                    ControlsProofDialog.register(namedAssets, packDirectory)
                    guiBuilder = DialoGui(namedAssets.context(assets.first))
                    finishResourcePack(packDirectory, assets.first, namedAssets)
                    ready = true
                    logger.info("Browser ready: ${icons.iconCount} icons, ${itemIds.count { !it.startsWith("minecraft:") }} custom item types")
                    logger.info("Excluded ${registeredItems.size - itemTypes.size} hidden Nova item types")
                    logger.info("Icon sources: ${icons.nativeCount} native vanilla, ${icons.suppliedCount} supplied, ${icons.textureCount} direct textures, ${icons.renderedCount} rendered")
                    icons.failureReport.take(40).forEach { logger.warning("Icon fallback: $it") }
                    result.complete(Unit)
                } catch (e: Exception) {
                    httpServer?.stop(0)
                    httpServer = null
                    result.completeExceptionally(e)
                }
            })
        }
        return result
    }

    private fun finishResourcePack(resourcePackDir: Path, fontContext: DemoFontContext, namedAssets: UiAssets) {
        // Build every dialog BEFORE the pack is zipped: fonts are generated while building.
        testDialog = buildTestDialog()
        layerProofDialog = LayerProofDialog.create(guiBuilder, icons)
        hitProofDialog = HitProofDialog.create(guiBuilder)
        assetProofDialog = AssetProofDialog.create(guiBuilder, namedAssets)
        val tileAscent = fontContext.ascentOf('\uE000')
        widgetFonts = WidgetFonts(tileAscent)
        guiProof = GuiProofDialog(guiBuilder, widgetFonts, icons, uiRuntime)
        guiProof.prepareResources()
        controlsProof = ControlsProofDialog(guiBuilder, namedAssets, widgetFonts, uiRuntime)
        controlsProof.prepareResources()
        smartProof = SmartProofDialog(guiBuilder, namedAssets, widgetFonts, icons, uiRuntime)
        smartProof.prepareResources()
        val editorPlan=requireNotNull(getResource("dialo_gui/demo-layout/component_project.json")).bufferedReader().use {
            io.terslenk.dialoGui.editor.EditorProjectPlan(com.google.gson.JsonParser.parseReader(it).asJsonObject)
        }
        editorProof=io.terslenk.dialoGui.editor.EditorProjectRuntime.create(editorPlan,guiBuilder,namedAssets,widgetFonts,icons,this,browserItemIds,uiRuntime)
        editorProof.prepareResources()
        // Exercise the actual editor bundle, including its named assets and linked definitions.
        val editorBundle=dataFolder.toPath().resolve("component_inventory_linked.dialog")
        Files.createDirectories(editorBundle.parent)
        requireNotNull(getResource("dialo_gui/demo-layout/component_inventory_linked.dialog")).use { input ->
            Files.copy(input,editorBundle,java.nio.file.StandardCopyOption.REPLACE_EXISTING)
        }
        namedAssets.importBundle(editorBundle)
        editorInventory=io.terslenk.dialoGui.editor.EditorProjectRuntime.load(editorBundle.toFile(),
            guiBuilder,namedAssets,widgetFonts,icons,this,browserItemIds,uiRuntime)
        editorInventory.prepareResources()
        viewportCalibration = ViewportCalibrationDialog(guiBuilder, viewportStore, dialogSessions)
        val openCalibrationFromJei: (Player, () -> Unit) -> Unit = { player, reopen ->
            uiRuntime.close(player.uniqueId)
            viewportCalibration.open(player) { _, _ -> reopen() }
        }
        jeiDemo = JeiDemoDialog(guiBuilder, widgetFonts, icons, sourceItems = browserItemIds,
            sessions = dialogSessions, suppliedRuntime = uiRuntime,
            viewports = viewportStore, onCalibrate = openCalibrationFromJei)
        jeiDemo.prepareResources()
        jeiHitDemo = JeiDemoDialog(guiBuilder, widgetFonts, icons, sourceItems = browserItemIds,
            interactions = GridInteractionMode.REGIONS, sessions = dialogSessions, suppliedRuntime = uiRuntime,
            viewports = viewportStore, onCalibrate = openCalibrationFromJei)
        jeiHitDemo.prepareResources()

        activePackDirectory = resourcePackDir
        activeFontContext = fontContext
        activeNamedAssets = namedAssets
        val zipFile = writeCombinedResourcePack(resourcePackDir, fontContext, namedAssets, overlayDir = null)
        val hashString = packHash.joinToString("") { "%02x".format(it) }
        logger.info("Resource pack zipped with SHA-1: $hashString")

        httpServer = HttpServer.create(InetSocketAddress(8080), 0)
        httpServer?.createContext("/resourcepack.zip") { exchange ->
            if (exchange.requestMethod.equals("GET", ignoreCase = true)) {
                exchange.responseHeaders.add("Content-Type", "application/zip")
                val fileBytes = Files.readAllBytes(zipFile)
                exchange.sendResponseHeaders(200, fileBytes.size.toLong())
                exchange.responseBody.use { os ->
                    os.write(fileBytes)
                }
            } else {
                exchange.sendResponseHeaders(405, -1)
            }
        }
        httpServer?.start()
        logger.info("Resource pack server started on http://localhost:8080/resourcepack.zip")
    }

    private fun writeCombinedResourcePack(
        resourcePackDir: Path,
        fontContext: DemoFontContext,
        namedAssets: UiAssets,
        overlayDir: Path?
    ): Path {
        val zipFile = dataFolder.toPath().resolve("resourcepack.zip")
        Files.createDirectories(dataFolder.toPath())
        val writtenEntries = mutableSetOf<String>()
        val tmpZip = Files.createTempFile(dataFolder.toPath(), "resourcepack-", ".tmp")
        try {
            ZipOutputStream(Files.newOutputStream(tmpZip)).use { zos ->
                fun copyTree(root: Path, filterObsolete: Boolean) {
                    if (!Files.isDirectory(root)) return
                    Files.walk(root).use { paths ->
                        paths.filter { Files.isRegularFile(it) }.sorted().forEach { path ->
                            val rel = root.relativize(path).toString().replace("\\", "/")
                            if (filterObsolete && DemoPackResources.isObsoletePath(rel)) return@forEach
                            if (!writtenEntries.add(rel)) return@forEach
                            zos.putNextEntry(ZipEntry(rel))
                            Files.copy(path, zos)
                            zos.closeEntry()
                        }
                    }
                }
                // Live dev preview assets take precedence over base pack entries.
                if (overlayDir != null) copyTree(overlayDir, filterObsolete = false)
                copyTree(resourcePackDir, filterObsolete = true)
                fontContext.writeResources(zos)
                widgetFonts.writeResources(zos)
                icons.writeResources(zos)
                namedAssets.writeResources(zos)
                if (writtenEntries.add(ViewportCalibration.TEXT_VERTEX_SHADER_PATH)) {
                    ViewportCalibration.writeResources(zos)
                }
            }
            Files.move(tmpZip, zipFile, java.nio.file.StandardCopyOption.REPLACE_EXISTING)
        } finally {
            Files.deleteIfExists(tmpZip)
        }
        val md = MessageDigest.getInstance("SHA-1")
        packHash = md.digest(Files.readAllBytes(zipFile))
        activePackId = UUID.nameUUIDFromBytes("dialo_gui:ui:".toByteArray() + packHash)
        return zipFile
    }

    private fun startDevBridge(): Int {
        devBridge?.takeIf { it.isRunning }?.let { return it.actualPort }
        val configuredPort = System.getProperty("dialogui.devBridgePort")?.toIntOrNull()
            ?.takeIf { it in 1024..65535 } ?: DevPreviewBridge.DEFAULT_PORT
        val bridge = DevPreviewBridge(
            port = configuredPort,
            stagingDir = dataFolder.toPath().resolve("dev-preview"),
            onlinePlayers = { targetPreviewPlayers().size },
            onPreviewBundle = ::handleLivePreviewBundle
        )
        bridge.start()
        devBridge = bridge
        return bridge.actualPort
    }

    private fun stopDevBridge() {
        devBridge?.stop()
        devBridge = null
    }

    private fun targetPreviewPlayers(): List<Player> {
        val subscribed = devSubscribers.mapNotNull { server.getPlayer(it) }.filter { it.isOnline }
        return subscribed.ifEmpty { server.onlinePlayers.toList() }
    }

    private fun handleLivePreviewBundle(bundle: File): DevPreviewBridge.PreviewResponse {
        if (!ready) {
            val boot = CompletableFuture<Unit>()
            server.scheduler.runTask(this, Runnable {
                firstBuild.getOrStart(::buildOnFirstUse).whenComplete { _, err ->
                    if (err != null) boot.completeExceptionally(err) else boot.complete(Unit)
                }
            })
            boot.get(60, TimeUnit.SECONDS)
        }
        val resultFuture = CompletableFuture<DevPreviewBridge.PreviewResponse>()
        server.scheduler.runTask(this, Runnable {
            try {
                val packDir = requireNotNull(activePackDirectory)
                val fontContext = requireNotNull(activeFontContext)
                val namedAssets = requireNotNull(activeNamedAssets)

                val overlayRoot = dataFolder.toPath().resolve("dev-preview/overlay")
                if (Files.exists(overlayRoot)) {
                    Files.walk(overlayRoot).sorted(Comparator.reverseOrder()).forEach { Files.deleteIfExists(it) }
                }
                Files.createDirectories(overlayRoot)

                val prevHash = packHash.copyOf()
                val previewPack = io.terslenk.dialoGui.assets.DialoGuiPack.fromContext(fontContext)
                val previewBundle = io.terslenk.dialoGui.editor.DialoGuiBundle.load(
                    file = bundle,
                    pack = previewPack,
                    plugin = this,
                    icons = icons,
                    catalog = browserItemIds,
                    runtime = uiRuntime
                ).onAnyAction { event ->
                    event.player.sendMessage(
                        Component.text("[Live Preview] Callback '${event.key}' on '${event.screenId}'", net.kyori.adventure.text.format.NamedTextColor.AQUA)
                    )
                }
                previewBundle.prepareResources()
                val screenName = previewBundle.initialScreen
                val openAction: (Player) -> Unit = { player -> previewBundle.open(player) }

                val overlayEntries = previewPack.collectOverlayResources()
                for ((rel, bytes) in overlayEntries) {
                    val dest = overlayRoot.resolve(rel)
                    dest.parent?.let { Files.createDirectories(it) }
                    Files.write(dest, bytes)
                }
                writeCombinedResourcePack(packDir, fontContext, namedAssets, overlayRoot.takeIf { overlayEntries.isNotEmpty() })
                val assetsUpdated = !packHash.contentEquals(prevHash)
                if (assetsUpdated) {
                    loadedPlayers.clear()
                    requestedPlayers.clear()
                }

                val targets = targetPreviewPlayers()
                targets.forEach { player -> requestOpen(player, openAction) }
                resultFuture.complete(DevPreviewBridge.PreviewResponse(
                    ok = true,
                    screen = screenName,
                    players = targets.size,
                    assetsUpdated = assetsUpdated
                ))
            } catch (e: Exception) {
                logger.log(Level.WARNING, "Live preview reload failed", e)
                resultFuture.complete(DevPreviewBridge.PreviewResponse(ok = false, error = e.message ?: e.javaClass.simpleName))
            }
        })
        return resultFuture.get(15, TimeUnit.SECONDS)
    }

    /**
     * Discovers custom resource pack overlays from `<dataFolder>/extra-packs/` (zip files or
     * directories containing `assets/`, sorted alphabetically) plus `-Ddialogui.extraPacks=...`.
     */
    internal fun discoverExtraPacks(dataDir: Path): List<File> {
        val found = mutableListOf<File>()
        val folder = dataDir.resolve("extra-packs")
        if (Files.isDirectory(folder)) {
            Files.list(folder).use { entries ->
                entries.sorted(compareBy { it.fileName.toString().lowercase() }).forEach { entry ->
                    val file = entry.toFile()
                    if ((file.isFile && file.name.endsWith(".zip", ignoreCase = true)) ||
                        (file.isDirectory && Files.isDirectory(entry.resolve("assets")))
                    ) {
                        found += file
                    }
                }
            }
        }
        System.getProperty("dialogui.extraPacks")
            ?.split(File.pathSeparator)
            ?.map { it.trim() }
            ?.filter { it.isNotEmpty() }
            ?.forEach { raw ->
                val file = Path.of(raw).toAbsolutePath().normalize().toFile()
                if (file.exists()) found += file
                else logger.warning("Configured dialogui.extraPacks entry does not exist: $file")
            }
        return found
    }

    @EventHandler
    fun onResourcePackStatus(event: PlayerResourcePackStatusEvent) {
        if (event.id != activePackId) return
        when (event.status) {
            PlayerResourcePackStatusEvent.Status.SUCCESSFULLY_LOADED -> {
                packTimeouts.remove(event.player.uniqueId)?.cancel()
                requestedPlayers.remove(event.player.uniqueId)
                loadedPlayers.add(event.player.uniqueId)
                pendingOpens.remove(event.player.uniqueId)?.invoke(event.player)
            }
            PlayerResourcePackStatusEvent.Status.ACCEPTED,
            PlayerResourcePackStatusEvent.Status.DOWNLOADED -> Unit
            else -> {
                packTimeouts.remove(event.player.uniqueId)?.cancel()
                requestedPlayers.remove(event.player.uniqueId)
                loadedPlayers.remove(event.player.uniqueId)
                pendingOpens.remove(event.player.uniqueId)
                event.player.sendMessage(Component.text("The browser pack wasn't loaded (${event.status}). Retry /jei to load it."))
            }
        }
    }

    @EventHandler
    fun onPlayerQuit(event: PlayerQuitEvent) {
        uiRuntime.close(event.player.uniqueId)
        dialogSessions.close(event.player.uniqueId)
        viewportStore.evict(event.player.uniqueId)
        packTimeouts.remove(event.player.uniqueId)?.cancel()
        loadedPlayers.remove(event.player.uniqueId)
        requestedPlayers.remove(event.player.uniqueId)
        pendingOpens.remove(event.player.uniqueId)
        devSubscribers.remove(event.player.uniqueId)
    }

    private fun buildTestDialog(): Dialog {
        val fontKey = Key.key("dialo_gui:default")
        fun tileset(start: Char) = BlobTileset(BlobTileset.fromUnicodeBlock(start, fontKey).tiles.map {
            it.shadowColor(ShadowColor.none())
        }.toTypedArray())
        val mainFieldTileset = tileset('\uE000')
        val subFieldTileset = tileset('\uE100')

        // Your three first, then the rest of the registry, up to 9 x 16 = 144 slots.
        val ids = (listOf("minecraft:barrier", "minecraft:diamond", "minecraft:iron_sword") +
                JeiDemoDialog.allItemIds())
            .distinct()
            .take(9 * 16)

        return guiBuilder.buildDialog(Component.text("Test GUI")) {
            body {
                grid {
                    rowHeight = 18

                    // Hover / click styles
                    val style0: (Component) -> Component = { c ->
                        c.hoverEvent(
                            HoverEvent.showText(
                                Component.text(
                                    "Placeholder - Change in the future",
                                    TextColor.color(0xFF0000)
                                )
                            )
                        )
                    }

                    // Layer: Background
                    layer {
                        renderWidth = 18
                        renderHeight = 18
                        structure(
                            "MMMM",
                            "MMMM",
                            "MMMM",
                            "MMMM",
                            "MMMMMMMMM",
                            "MMMMMMMMM",
                            "MMMMMMMMM",
                            "MMMMMMMMM",
                            "MMMMMMMMM"
                        )
                    }

                    // Layer: Armor Slots
                    layer {
                        offsetX = 4
                        offsetY = 4
                        renderWidth = 16
                        renderHeight = 16
                        measureWidth = { c -> icons.advance(c) }
                        structure(
                            "A",
                            "A",
                            "A",
                            "A"
                        )
                    }

                    // Layer: Player Model
                    layer {
                        offsetX = 22
                        offsetY = 4
                        renderWidth = 18
                        renderHeight = 18
                        structure(
                            "SS",
                            "SS",
                            "SS",
                            "SS"
                        )
                    }

                    // Layer: Inventory
                    layer {
                        offsetX = 8
                        offsetY = 8
                        defaultCharWidth = 16
                        rowHeight = 16
                        renderWidth = 16
                        renderHeight = 16
                        measureWidth = { c -> icons.advance(c) }
                        structure(
                            "",
                            "",
                            "",
                            "",
                            "",
                            "AAAAAAAAA",
                            "AAAAAAAAA",
                            "AAAAAAAAA"
                        )
                    }

                    // Layer: Hotbar
                    layer {
                        offsetX = 8
                        offsetY = -4
                        defaultCharWidth = 16
                        rowHeight = 16
                        renderWidth = 16
                        renderHeight = 16
                        measureWidth = { c -> icons.advance(c) }
                        structure(
                            "",
                            "",
                            "",
                            "",
                            "",
                            "",
                            "",
                            "",
                            "",
                            "AAAAAAAAA"
                        )
                    }

                    autoTile('M', mainFieldTileset)
                    autoTile('S', subFieldTileset)
                    // Item icon for minecraft:barrier: icons is your IconProvider (bitmap font glyph); "?" is shown if it has none.
                    // Item cell: minecraft:barrier
                    ingredient('A', style0(icons.icon("minecraft:barrier") ?: Component.text("?")))

                    // Hitboxes: hover/click binds to text lines, so these cover the extra line(s) of each interactive row.
                    hitbox(0, 4, 18, style0)
                    hitbox(1, 4, 18, style0)
                    hitbox(2, 4, 18, style0)
                    hitbox(3, 4, 18, style0)
                    hitbox(5, 8, 144, style0)
                    hitbox(6, 8, 144, style0)
                    hitbox(7, 8, 144, style0)
                    hitbox(9, 8, 144, style0)
                    // End editor label
                }

            }
        }
    }
}
