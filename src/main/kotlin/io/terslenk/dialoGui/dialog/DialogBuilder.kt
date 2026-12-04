package io.terslenk.dialoGui.dialog

import io.papermc.paper.dialog.Dialog
import io.papermc.paper.registry.data.dialog.DialogBase
import io.papermc.paper.registry.data.dialog.DialogBase.DialogAfterAction
import io.papermc.paper.registry.data.dialog.body.DialogBody
import io.papermc.paper.registry.data.dialog.body.ItemDialogBody
import io.papermc.paper.registry.data.dialog.input.DialogInput
import io.papermc.paper.registry.data.dialog.type.DialogType
import io.terslenk.dialoGui.core.DialoGuiContext
import io.terslenk.dialoGui.layout.GridBuilder
import net.kyori.adventure.text.Component
import org.bukkit.inventory.ItemStack
import java.io.File


@DslMarker
annotation class DialogDsl

@DialogDsl
class DialogBuilder(private val context: DialoGuiContext, private val title: Component) {
    var externalTitle: Component? = null
    var canCloseWithEscape: Boolean = true
    var pause: Boolean = false
    var afterAction: DialogAfterAction = DialogAfterAction.CLOSE
    var type: DialogType = DialogType.notice()

    private val bodies = mutableListOf<DialogBody>()
    private val inputs = mutableListOf<DialogInput>()

    fun body(body: DialogBody) {
        bodies.add(body)
    }

    fun body(builder: BodyListBuilder.() -> Unit) {
        bodies.addAll(BodyListBuilder(context).apply(builder).build())
    }

    fun input(input: DialogInput) {
        inputs.add(input)
    }

    fun build(): Dialog {
        return Dialog.create { factory ->
            val builder = factory.empty()
            builder.base(
                DialogBase.builder(title)
                    .externalTitle(externalTitle)
                    .canCloseWithEscape(canCloseWithEscape)
                    .pause(pause)
                    .afterAction(afterAction)
                    .body(bodies)
                    .inputs(inputs)
                    .build()
            )
            builder.type(type)
        }
    }
}

@DialogDsl
class BodyListBuilder(private val context: DialoGuiContext) {
    private val bodies = mutableListOf<DialogBody>()

    fun add(body: DialogBody) {
        bodies.add(body)
    }

    fun plainMessage(message: Component, width: Int = 0) {
        if (width > 0) {
            bodies.add(DialogBody.plainMessage(message, width))
        } else {
            bodies.add(DialogBody.plainMessage(message))
        }
    }

    fun item(itemStack: ItemStack, x: Int = 0, y: Int = 0, builder: ItemDialogBody.Builder.() -> Unit = {}) {
        // X and Y properties are supported in the DialoGui builder for future translation,
        // but ItemDialogBody natively relies on sequential layouts.
        bodies.add(DialogBody.item(itemStack).apply(builder).build())
    }

    fun grid(builder: GridBuilder.() -> Unit) {
        val grid = GridBuilder(context).apply(builder).build()
        plainMessage(grid.component, grid.bodyWidth)
    }

    fun grid(dialogFile: File) {
        val grid = DialogParser.parseToGrid(context, dialogFile)
        plainMessage(grid.component, grid.bodyWidth)
    }

    internal fun build(): List<DialogBody> {
        // Custom logic: always make item bodies stay on top (Z-index) by pushing them to the end of the dialog rendering order.
        return bodies.sortedBy { it is ItemDialogBody }
    }
}

/**
 * Legacy top-level method. Not recommended, but provided if a plugin implements DialoGuiContext globally.
 */
fun buildDialog(context: DialoGuiContext, title: Component, builder: DialogBuilder.() -> Unit): Dialog {
    return DialogBuilder(context, title).apply(builder).build()
}
