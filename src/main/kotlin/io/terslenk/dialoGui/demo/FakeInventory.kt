package io.terslenk.dialoGui.demo

import io.papermc.paper.registry.data.dialog.DialogBase.DialogAfterAction
import io.papermc.paper.registry.data.dialog.type.DialogType
import io.terslenk.dialoGui.core.DialoGui
import io.terslenk.dialoGui.dialog.DialoGuiDialogs
import net.kyori.adventure.text.Component

class FakeInventory(guiBuilder: DialoGui) {

    val dialog = guiBuilder.buildDialog(Component.text("")) {
        type = DialogType.notice()
        canCloseWithEscape = true
        pause = false
        afterAction = DialogAfterAction.CLOSE
    }

    init {
        DialoGuiDialogs.register("dialo_gui:inventory", dialog)
    }

}
