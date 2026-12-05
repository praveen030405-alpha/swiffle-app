package com.swiffle.app.ui.canvas

import android.graphics.Rect
import android.view.ActionMode
import android.view.Menu
import android.view.MenuItem
import android.view.View
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalView

internal data class PdfSelectionMenuAction(val id: Int, val label: CharSequence, val invoke: () -> Unit)

internal const val ASK_SWIFFLE_SELECTION_ID = 0x535701

/**
 * Use Android's floating text ActionMode, not a replica of its toolbar. Selection
 * is positioned in the host view's local coordinates, even in the edge-to-edge reader.
 */
internal class PdfAndroidSelectionMode(
    private val host: View,
    initialBounds: Rect,
    initialActions: List<PdfSelectionMenuAction>,
    private var dismissed: () -> Unit,
) : ActionMode.Callback2() {
    private var mode: ActionMode? = null
    private var bounds = Rect(initialBounds)
    private var actions = initialActions
    private var disposed = false

    fun attach() {
        mode = host.startActionMode(this, ActionMode.TYPE_FLOATING)
    }

    fun update(rect: Rect, items: List<PdfSelectionMenuAction>, onDismissed: () -> Unit) {
        val menuChanged = actions.size != items.size || actions.zip(items).any { (old, new) ->
            old.id != new.id || old.label != new.label
        }
        actions = items
        dismissed = onDismissed
        if (bounds != rect) {
            bounds.set(rect)
            mode?.invalidateContentRect()
        }
        if (menuChanged) mode?.invalidate()
    }

    fun detach() {
        disposed = true
        mode?.finish()
        mode = null
    }

    override fun onCreateActionMode(mode: ActionMode, menu: Menu): Boolean {
        populate(menu)
        return true
    }

    override fun onPrepareActionMode(mode: ActionMode, menu: Menu): Boolean {
        // The framework can prepare on position changes; avoid replacing items
        // unless their labels or availability actually changed.
        if (menu.size() == actions.size && actions.all { menu.findItem(it.id)?.title == it.label }) return false
        populate(menu)
        return true
    }

    private fun populate(menu: Menu) {
        menu.clear()
        actions.forEachIndexed { index, item ->
            menu.add(Menu.NONE, item.id, index, item.label).setShowAsAction(MenuItem.SHOW_AS_ACTION_IF_ROOM)
        }
    }

    override fun onActionItemClicked(mode: ActionMode, item: MenuItem): Boolean {
        val action = actions.firstOrNull { it.id == item.itemId } ?: return false
        action.invoke()
        // Keep Select all open so the user can take an action on the new range.
        if (item.itemId != android.R.id.selectAll) detach()
        return true
    }

    override fun onDestroyActionMode(mode: ActionMode) {
        this.mode = null
        if (!disposed) dismissed()
    }

    override fun onGetContentRect(mode: ActionMode, view: View, outRect: Rect) {
        outRect.set(bounds)
    }
}

@Composable
internal fun PdfAndroidSelectionToolbar(
    bounds: Rect,
    actions: List<PdfSelectionMenuAction>,
    onDismissed: () -> Unit,
) {
    val view = LocalView.current
    val controller = remember(view) { PdfAndroidSelectionMode(view, bounds, actions, onDismissed) }
    SideEffect { controller.update(bounds, actions, onDismissed) }
    DisposableEffect(controller) {
        controller.attach()
        onDispose(controller::detach)
    }
}
