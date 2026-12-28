/*
Privacy Friendly To-Do List
Copyright (C) 2026  Aaron Digulla

This program is free software: you can redistribute it and/or modify
it under the terms of the GNU General Public License as published by
the Free Software Foundation, either version 3 of the License, or
(at your option) any later version.

This program is distributed in the hope that it will be useful,
but WITHOUT ANY WARRANTY; without even the implied warranty of
MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
GNU General Public License for more details.

You should have received a copy of the GNU General Public License
along with this program.  If not, see <https://www.gnu.org/licenses/>.
*/
package org.secuso.privacyfriendlytodolist.view

import android.util.TypedValue
import android.view.View
import android.widget.AbsListView
import android.widget.AdapterView
import android.widget.ExpandableListView
import android.widget.FrameLayout
import android.widget.Toast
import org.secuso.privacyfriendlytodolist.R
import org.secuso.privacyfriendlytodolist.model.TodoTask
import org.secuso.privacyfriendlytodolist.view.operation.MoveTask
import kotlin.math.abs

/**
 * Move mode for to-do tasks: The moved task stays at a fixed place on the screen while the rest of
 * the list scrolls around it.
 *
 * The task is drawn by an overlay view in [overlayContainer]. Its row in the list is invisible
 * (a gap). Whenever the list scrolls, the task is reordered so that the gap stays under the overlay.
 * To allow moving the task to the very first or last position, the list gets extra padding while
 * move mode is active.
 *
 * Tapping the overlay, the move button or another task ends move mode and saves the new order.
 */
class TaskMoveMode(private val exLv: ExpandableListView, private val overlayContainer: FrameLayout,
                   private val adapter: ExpandableTodoTaskAdapter) {

    private var overlayView: View? = null
    private var anchorY = 0
    private var overlayHeight = 0
    private var originalPaddingTop = 0
    private var originalPaddingBottom = 0
    private var hasMoved = false
    private var isRepositionPending = false

    val isActive: Boolean
        get() = adapter.movingTask != null

    init {
        exLv.setOnScrollListener(object : AbsListView.OnScrollListener {
            override fun onScrollStateChanged(view: AbsListView?, scrollState: Int) {}

            override fun onScroll(view: AbsListView?, firstVisibleItem: Int, visibleItemCount: Int,
                                  totalItemCount: Int) {
                scheduleReposition()
            }
        })
    }

    /**
     * Starts move mode for [todoTask] or stops it if it is active.
     */
    fun toggle(todoTask: TodoTask, groupPosition: Int) {
        if (isActive) {
            stop()
        } else {
            start(todoTask, groupPosition)
        }
    }

    private fun start(todoTask: TodoTask, groupPosition: Int) {
        val context = exLv.context
        when (val result = adapter.checkCanMoveTasks()) {
            MoveTask.Result.Nop -> return
            is MoveTask.Result.Error -> {
                Toast.makeText(context, context.getString(result.messageId), Toast.LENGTH_SHORT).show()
                return
            }
            MoveTask.Result.Success -> {}
        }
        val rowView = getGroupView(groupPosition) ?: return

        // Moving a collapsed task is much easier: Its subtasks don't have to be taken into account.
        exLv.collapseGroup(groupPosition)
        adapter.movingTask = todoTask

        val overlay = adapter.createMoveOverlayView(groupPosition, overlayContainer) ?: run {
            adapter.movingTask = null
            return
        }
        overlay.measure(
            View.MeasureSpec.makeMeasureSpec(overlayContainer.width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        overlayHeight = overlay.measuredHeight
        anchorY = rowView.top.coerceIn(0, (exLv.height - overlayHeight).coerceAtLeast(0))

        val typedValue = TypedValue()
        context.theme.resolveAttribute(android.R.attr.colorBackground, typedValue, true)
        overlay.setBackgroundColor(typedValue.data)
        overlay.elevation = 8 * context.resources.displayMetrics.density
        overlay.translationY = anchorY.toFloat()
        // The overlay only reacts on taps: they finish move mode.
        overlay.findViewById<View>(R.id.cb_task_done).isEnabled = false
        overlay.findViewById<View>(R.id.bt_task_menu).isEnabled = false
        overlay.isClickable = true
        overlay.setOnClickListener { stop() }
        overlayContainer.addView(overlay, FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT))
        overlayView = overlay

        // Extra padding, so that every task can be scrolled to the anchor position.
        originalPaddingTop = exLv.paddingTop
        originalPaddingBottom = exLv.paddingBottom
        exLv.setPadding(exLv.paddingLeft, anchorY, exLv.paddingRight,
            maxOf(originalPaddingBottom, exLv.height - anchorY - overlayHeight))
        exLv.setSelectionFromTop(exLv.getFlatListPosition(
            ExpandableListView.getPackedPositionForGroup(groupPosition)), 0)

        hasMoved = false
        Toast.makeText(context, R.string.move_mode_hint, Toast.LENGTH_SHORT).show()
    }

    /**
     * Ends move mode and saves the new order of the tasks if [save] is true.
     */
    fun stop(save: Boolean = true) {
        val todoTask = adapter.movingTask ?: return
        overlayView?.let { overlayContainer.removeView(it) }
        overlayView = null

        val taskIndex = adapter.getTaskIndex(todoTask)
        val groupPosition = if (taskIndex >= 0) adapter.getPositionByTask(taskIndex) else -1
        val flatPosition = if (groupPosition >= 0) exLv.getFlatListPosition(
            ExpandableListView.getPackedPositionForGroup(groupPosition)) else -1
        val top = if (flatPosition >= 0) exLv.getChildAt(flatPosition - exLv.firstVisiblePosition)?.top else null

        exLv.setPadding(exLv.paddingLeft, originalPaddingTop, exLv.paddingRight, originalPaddingBottom)
        adapter.movingTask = null
        if (groupPosition >= 0) {
            // The task was expanded when move mode was started (move button is only visible then).
            exLv.expandGroup(groupPosition, false)
            // Keep the task where it is on the screen.
            exLv.setSelectionFromTop(flatPosition, (top ?: anchorY) - originalPaddingTop)
        }
        if (save && hasMoved) {
            adapter.saveSortOrder()
        }
        hasMoved = false
    }

    private fun scheduleReposition() {
        if (!isActive || isRepositionPending) {
            return
        }
        isRepositionPending = true
        // Don't change the data while the list view does its layout.
        exLv.post {
            isRepositionPending = false
            reposition()
        }
    }

    /**
     * Moves the task one step towards the anchor if that brings its gap closer to the anchor.
     * Each move triggers a new layout which in turn calls [reposition] again, until the gap is as
     * close to the anchor as possible.
     */
    private fun reposition() {
        val todoTask = adapter.movingTask ?: return
        val taskIndex = adapter.getTaskIndex(todoTask)
        if (taskIndex < 0) {
            // Task is not visible anymore, e.g. because of a changed filter.
            stop()
            return
        }
        val gapFlatPosition = getFlatPositionByTask(taskIndex)
        val gapView = exLv.getChildAt(gapFlatPosition - exLv.firstVisiblePosition)
        if (null == gapView) {
            // Gap was scrolled out of sight (fast fling): Jump to the task under the overlay.
            val flatPosition = exLv.pointToPosition(exLv.width / 2, anchorY + overlayHeight / 2)
            if (flatPosition == AdapterView.INVALID_POSITION) {
                return
            }
            val groupPosition = ExpandableListView.getPackedPositionGroup(
                exLv.getExpandableListPosition(flatPosition))
            val targetIndex = adapter.getTaskIndexByPosition(groupPosition) ?: return
            moveTo(todoTask, targetIndex)
            return
        }

        val gapTop = gapView.top
        val distance = abs(gapTop - anchorY)
        if (gapTop < anchorY && taskIndex + 1 < adapter.taskCount) {
            // Gap is above anchor: Move task down past the next task (and its subtasks).
            val nextEnd = if (taskIndex + 2 < adapter.taskCount) getFlatPositionByTask(taskIndex + 2) else exLv.count
            val blockHeight = getHeight(gapFlatPosition + 1, nextEnd)
            if (blockHeight > 0 && abs(gapTop + blockHeight - anchorY) < distance) {
                moveTo(todoTask, taskIndex + 1)
            }
        } else if (gapTop > anchorY && taskIndex > 0) {
            // Gap is below anchor: Move task up past the previous task (and its subtasks).
            val blockHeight = getHeight(getFlatPositionByTask(taskIndex - 1), gapFlatPosition)
            if (blockHeight > 0 && abs(gapTop - blockHeight - anchorY) < distance) {
                moveTo(todoTask, taskIndex - 1)
            }
        }
    }

    private fun moveTo(todoTask: TodoTask, newIndex: Int) {
        when (val result = adapter.moveTaskTo(todoTask, newIndex)) {
            MoveTask.Result.Nop -> {}
            is MoveTask.Result.Error -> {
                val context = exLv.context
                Toast.makeText(context, context.getString(result.messageId), Toast.LENGTH_SHORT).show()
                stop()
            }
            MoveTask.Result.Success -> hasMoved = true
        }
    }

    private fun getFlatPositionByTask(taskIndex: Int): Int {
        return exLv.getFlatListPosition(
            ExpandableListView.getPackedPositionForGroup(adapter.getPositionByTask(taskIndex)))
    }

    private fun getGroupView(groupPosition: Int): View? {
        val flatPosition = exLv.getFlatListPosition(ExpandableListView.getPackedPositionForGroup(groupPosition))
        return exLv.getChildAt(flatPosition - exLv.firstVisiblePosition)
    }

    /**
     * @return The summed height of the rows from flat position [from] (inclusive) to [to] (exclusive).
     * Rows which are not on screen count as 0.
     */
    private fun getHeight(from: Int, to: Int): Int {
        var height = 0
        for (flatPosition in from until to) {
            height += exLv.getChildAt(flatPosition - exLv.firstVisiblePosition)?.height ?: 0
        }
        return height
    }
}
