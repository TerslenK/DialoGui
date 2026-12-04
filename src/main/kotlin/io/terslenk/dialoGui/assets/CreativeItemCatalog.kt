package io.terslenk.dialoGui.assets

import io.papermc.paper.adventure.PaperAdventure
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.server.MinecraftServer
import net.minecraft.world.item.CreativeModeTab
import net.minecraft.world.item.CreativeModeTabs

/** Version-specific bridge; call on the server thread after registries have loaded. */
internal object CreativeItemCatalog {
    fun load(availableItems: List<String>): ItemCatalog {
        val server = MinecraftServer.getServer()
        CreativeModeTabs.tryRebuildTabContents(server.worldData.enabledFeatures(), false, server.registryAccess())
        val categories = CreativeModeTabs.allTabs()
            .filter { it.type == CreativeModeTab.Type.CATEGORY }
            .map { tab ->
                ItemCategory(
                    requireNotNull(BuiltInRegistries.CREATIVE_MODE_TAB.getKey(tab)).toString(),
                    PaperAdventure.asAdventure(tab.displayName),
                    tab.displayItems.map { BuiltInRegistries.ITEM.getKey(it.item).toString() }
                )
            }
        return ItemCatalog(availableItems, categories)
    }
}
