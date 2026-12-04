package io.terslenk.dialoGui.demo

import io.terslenk.dialoGui.assets.UiAssets
import io.terslenk.dialoGui.assets.UiAssetKind
import io.terslenk.dialoGui.core.DialoGui
import io.terslenk.dialoGui.layout.GridRenderOrder
import net.kyori.adventure.text.Component
import java.nio.file.Files
import java.nio.file.Path

/** Named source PNGs and independent layers; every glyph/font/metric is compiler-owned. */
internal object AssetProofDialog {
    fun register(assets: UiAssets, pack: Path) {
        fun png(name: String) = Files.readAllBytes(pack.resolve("assets/dialo_gui/textures/$name.png"))
        assets.importPng("gui:panel", png("main_field_tileset"), UiAssetKind.BLOB, 8, 6, width = 18, height = 18)
        assets.importPng("inventory:slot", png("inventory/item_slot"))
        assets.importPng("inventory:player_background", png("inventory/player_background"))
        assets.importPng("inventory:arrow", png("inventory/right_arrow"))
    }

    fun create(gui: DialoGui, assets: UiAssets) = gui.buildDialog(Component.text("Named asset preview")) {
        body {
            plainMessage(Component.text("Panel, player background, slots and arrow loaded by asset ID."), 310)
            grid {
                renderOrder = GridRenderOrder.LAYER_MAJOR
                layer {
                    structure("MMMMMMMMMM", "MMMMMMMMMM", "MMMMMMMMMM", "MMMMMMMMMM", "MMMMMMMMMM", "MMMMMMMMMM")
                    autoTile('M', assets.tileset("gui:panel"))
                }
                layer {
                    offsetX = 18; offsetY = 18
                    defaultCharWidth = 52; rowHeight = 72
                    structure("P")
                    ingredient('P', assets.texture("inventory:player_background"))
                }
                layer {
                    offsetX = 90; offsetY = 18
                    structure("III", "III", "III")
                    ingredient('I', assets.texture("inventory:slot"))
                }
                layer {
                    offsetX = 144; offsetY = 72
                    structure("R")
                    ingredient('R', assets.texture("inventory:arrow"))
                }
            }
        }
    }
}
