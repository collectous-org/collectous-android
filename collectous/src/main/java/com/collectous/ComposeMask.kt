package com.collectous

import android.graphics.RectF
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.node.GlobalPositionAwareModifierNode
import androidx.compose.ui.node.ModifierNodeElement

/**
 * Hide this composable from Collectous screenshots (it stays visible to the user).
 *
 * ```kotlin
 * Text(text = cardNumber, modifier = Modifier.collectousMask())
 * ```
 *
 * Built on the Modifier.Node API, so the SDK needs no Compose compiler plugin and apps
 * without Compose never load this class.
 */
fun Modifier.collectousMask(): Modifier = this then CollectousMaskElement

private object CollectousMaskElement : ModifierNodeElement<CollectousMaskNode>() {
    override fun create() = CollectousMaskNode()
    override fun update(node: CollectousMaskNode) {}
    override fun hashCode() = 7
    override fun equals(other: Any?) = other === this
}

private class CollectousMaskNode : Modifier.Node(), GlobalPositionAwareModifierNode {
    private val key = Any()
    override fun onGloballyPositioned(coordinates: LayoutCoordinates) {
        val b = coordinates.boundsInWindow()
        Mask.rects[key] = RectF(b.left, b.top, b.right, b.bottom)
    }
    override fun onDetach() { Mask.rects.remove(key) }
}
