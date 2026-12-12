package app.lawnchair.allapps

import android.graphics.Canvas
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import kotlin.math.abs
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.RecyclerView
import com.android.launcher3.allapps.AllAppsRecyclerView

/** Direct drawer drag; stationary long presses retain the existing app/folder popup. */
internal class DrawerReorderController(
    val recycler: AllAppsRecyclerView,
    private val apps: LawnchairAlphabeticalAppsList<*>,
    private val onLongPressReleased: (View) -> Unit,
) {
    private var activeDrag = false
    private var moved = false
    private var released = false
    private var stopping = false
    private val touchSlop = ViewConfiguration.get(recycler.context).scaledTouchSlop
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
                moved = false
                released = false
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
            moved = true
            recyclerView.adapter?.notifyItemMoved(from, to)
            return true
        }

        override fun onChildDraw(
            c: Canvas,
            recyclerView: RecyclerView,
            viewHolder: RecyclerView.ViewHolder,
            dX: Float,
            dY: Float,
            actionState: Int,
            isCurrentlyActive: Boolean,
        ) {
            if (isCurrentlyActive && actionState == ItemTouchHelper.ACTION_STATE_DRAG &&
                (abs(dX) > touchSlop || abs(dY) > touchSlop)) moved = true
            super.onChildDraw(c, recyclerView, viewHolder, dX, dY, actionState, isCurrentlyActive)
        }

        override fun onSwiped(viewHolder: RecyclerView.ViewHolder, direction: Int) = Unit

        override fun clearView(recyclerView: RecyclerView, viewHolder: RecyclerView.ViewHolder) {
            super.clearView(recyclerView, viewHolder)
            val showPopup = activeDrag && released && !moved && !stopping
            finishDrag()
            if (showPopup && viewHolder.itemView.isAttachedToWindow) {
                onLongPressReleased(viewHolder.itemView)
            }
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

    fun noteTouch(action: Int) {
        if (action == MotionEvent.ACTION_UP) released = true
        if (action == MotionEvent.ACTION_CANCEL || action == MotionEvent.ACTION_DOWN) released = false
    }

    fun stop() {
        stopping = true
        helper.attachToRecyclerView(null)
        finishDrag()
    }

    private fun finishDrag() {
        if (!activeDrag) return
        activeDrag = false
        apps.finishManualDrag()
    }
}
