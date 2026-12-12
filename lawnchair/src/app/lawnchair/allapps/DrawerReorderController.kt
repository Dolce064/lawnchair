package app.lawnchair.allapps

import android.view.View
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.RecyclerView
import com.android.launcher3.allapps.AllAppsRecyclerView

/** An explicit drawer edit session: ordinary long presses still drag apps to the home screen. */
internal class DrawerReorderController(
    val recycler: AllAppsRecyclerView,
    private val apps: LawnchairAlphabeticalAppsList<*>,
) {
    private var activeDrag = false
    private val helper = ItemTouchHelper(object : ItemTouchHelper.SimpleCallback(
        ItemTouchHelper.UP or ItemTouchHelper.DOWN or ItemTouchHelper.LEFT or ItemTouchHelper.RIGHT,
        0,
    ) {
        override fun isLongPressDragEnabled() = false
        override fun isItemViewSwipeEnabled() = false

        override fun getDragDirs(recyclerView: RecyclerView, viewHolder: RecyclerView.ViewHolder): Int =
            if (apps.canMovePosition(viewHolder.bindingAdapterPosition)) super.getDragDirs(recyclerView, viewHolder) else 0

        override fun canDropOver(
            recyclerView: RecyclerView,
            current: RecyclerView.ViewHolder,
            target: RecyclerView.ViewHolder,
        ) = apps.canMovePosition(target.bindingAdapterPosition)

        override fun onSelectedChanged(viewHolder: RecyclerView.ViewHolder?, actionState: Int) {
            if (actionState == ItemTouchHelper.ACTION_STATE_DRAG && viewHolder != null) {
                activeDrag = true
                apps.beginManualDrag()
            }
            super.onSelectedChanged(viewHolder, actionState)
        }

        override fun onMove(
            recyclerView: RecyclerView,
            viewHolder: RecyclerView.ViewHolder,
            target: RecyclerView.ViewHolder,
        ): Boolean {
            val from = viewHolder.bindingAdapterPosition
            val to = target.bindingAdapterPosition
            if (!apps.moveManualEntry(from, to)) return false
            recyclerView.adapter?.notifyItemMoved(from, to)
            return true
        }

        override fun onSwiped(viewHolder: RecyclerView.ViewHolder, direction: Int) = Unit

        override fun clearView(recyclerView: RecyclerView, viewHolder: RecyclerView.ViewHolder) {
            super.clearView(recyclerView, viewHolder)
            finishDrag()
        }
    })

    init {
        helper.attachToRecyclerView(recycler)
    }

    fun startDrag(view: View): Boolean {
        val holder = recycler.findContainingViewHolder(view) ?: return false
        if (activeDrag || !apps.canMovePosition(holder.bindingAdapterPosition)) return false
        view.cancelLongPress()
        helper.startDrag(holder)
        return true
    }

    fun stop() {
        helper.attachToRecyclerView(null)
        finishDrag()
    }

    private fun finishDrag() {
        if (!activeDrag) return
        activeDrag = false
        apps.finishManualDrag()
    }
}
