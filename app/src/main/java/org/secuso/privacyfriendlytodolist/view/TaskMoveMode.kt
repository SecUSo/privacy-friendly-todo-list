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
import android.view.GestureDetector
import android.view.MotionEvent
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
import kotlin.math.roundToInt
import kotlin.math.sign

/**
 * Move mode for to-do tasks: The moved task stays at a fixed place on the screen while the rest of
 * the list scrolls around it.
 *
 * The task is drawn by an overlay view in [overlayContainer]. Its row in the list is invisible
 * (a gap). Whenever the list scrolls, the task is reordered so that the gap stays under the overlay.
 * To allow moving the task to the very first or last position, the list gets extra padding while
 * move mode is active.
 *
 * While move mode is active, [overlayContainer] takes all touch events of the list area and scrolls
 * the list like a ratchet: Dragging doesn't scroll continuously. Once the drag exceeds a part of
 * the height of the neighboring task, the list quickly scrolls by the full height of that task.
 * So the list only rests in states where the overlay doesn't hide any task. When the finger is
 * lifted, the rest of the drag is discarded and the list snaps to the closest such state.
 *
 * A tap anywhere ends move mode and saves the new order.
 */
class TaskMoveMode(private val exLv: ExpandableListView, private val overlayContainer: MoveOverlayLayout,
                   private val adapter: ExpandableTodoTaskAdapter) {

    private var overlayView: View? = null
    private var anchorY = 0
    private var overlayHeight = 0
    private var originalPaddingTop = 0
    private var originalPaddingBottom = 0
    private var hasMoved = false
    private var isRepositionPending = false

    /** Pixels the list still has to scroll. Positive: content moves up, i.e. the task moves down. */
    private var remainingScroll = 0
    /** Drag distance which didn't lead to a step yet. Same sign convention as [remainingScroll]. */
    private var pendingDrag = 0f
    /** Index the task will have when [remainingScroll] is done. */
    private var targetIndex = 0
    private var isFingerDown = false
    private var needsSnap = false
    private var isFrameScheduled = false
    private val frameRunnable = Runnable { onFrame() }

    private val gestureDetector = GestureDetector(exLv.context, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent): Boolean = true

        override fun onScroll(e1: MotionEvent?, e2: MotionEvent, distanceX: Float, distanceY: Float): Boolean {
            addDrag(distanceY)
            return true
        }

        override fun onFling(e1: MotionEvent?, e2: MotionEvent, velocityX: Float, velocityY: Float): Boolean {
            addDrag(-velocityY * FLING_FACTOR)
            return true
        }

        override fun onSingleTapUp(e: MotionEvent): Boolean {
            stop()
            return true
        }
    })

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
        // The overlay doesn't react on touches. overlayContainer gets all of them.
        overlay.findViewById<View>(R.id.cb_task_done).isEnabled = false
        overlay.findViewById<View>(R.id.bt_task_menu).isEnabled = false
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
        remainingScroll = 0
        pendingDrag = 0f
        needsSnap = false
        isFingerDown = false
        overlayContainer.touchHandler = ::onTouch
        Toast.makeText(context, R.string.move_mode_hint, Toast.LENGTH_SHORT).show()
    }

    /**
     * Ends move mode and saves the new order of the tasks if [save] is true.
     */
    fun stop(save: Boolean = true) {
        val todoTask = adapter.movingTask ?: return
        overlayContainer.touchHandler = null
        remainingScroll = 0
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

    private fun onTouch(event: MotionEvent) {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            isFingerDown = true
            needsSnap = false
            pendingDrag = 0f
            if (remainingScroll == 0) {
                adapter.movingTask?.let { targetIndex = adapter.getTaskIndex(it) }
            }
        }
        gestureDetector.onTouchEvent(event)
        if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL) {
            // Ratchet: A partial step is discarded. Snap to the closest state without overlap.
            isFingerDown = false
            pendingDrag = 0f
            needsSnap = true
            scheduleFrame()
        }
    }

    /**
     * Adds a drag [distance] and converts it into whole steps, i.e. scrolling by the height of the
     * tasks the moved task passes.
     */
    private fun addDrag(distance: Float) {
        val todoTask = adapter.movingTask ?: return
        // The other visible tasks in their current order. The moved task is placed before others[targetIndex].
        val others = (0 until adapter.taskCount)
            .mapNotNull { adapter.getTaskByPosition(adapter.getPositionByTask(it)) }
            .filter { it != todoTask }
        pendingDrag += distance
        while (pendingDrag != 0f) {
            if (pendingDrag > 0) {
                if (targetIndex >= others.size) {
                    pendingDrag = 0f
                    break
                }
                val height = getBlockHeight(others[targetIndex])
                if (pendingDrag < height * STEP_THRESHOLD) {
                    break
                }
                // pendingDrag is now relative to the new state, i.e. negative. Since the threshold
                // is above 0.5, it doesn't trigger a step back (hysteresis). On average, the list
                // moves as far as the finger.
                pendingDrag -= height
                remainingScroll += height
                ++targetIndex
            } else {
                if (targetIndex <= 0) {
                    pendingDrag = 0f
                    break
                }
                val height = getBlockHeight(others[targetIndex - 1])
                if (-pendingDrag < height * STEP_THRESHOLD) {
                    break
                }
                pendingDrag += height
                remainingScroll -= height
                --targetIndex
            }
        }
        scheduleFrame()
    }

    private fun scheduleFrame() {
        if (!isFrameScheduled) {
            isFrameScheduled = true
            exLv.postOnAnimation(frameRunnable)
        }
    }

    /**
     * Animation: Scrolls a part of [remainingScroll] each frame, so steps happen quickly but are
     * still visible. When done and the finger was lifted, the gap gets aligned with the overlay.
     */
    private fun onFrame() {
        isFrameScheduled = false
        if (!isActive) {
            return
        }
        if (remainingScroll != 0) {
            var delta = (remainingScroll * SCROLL_SPEED).roundToInt()
            if (delta == 0) {
                delta = remainingScroll.sign
            }
            exLv.scrollListBy(delta)
            remainingScroll -= delta
            scheduleFrame()
            return
        }
        if (needsSnap && !isFingerDown) {
            if (isRepositionPending || exLv.isLayoutRequested) {
                // Wait until the task was moved and the list is laid out.
                scheduleFrame()
                return
            }
            needsSnap = false
            val todoTask = adapter.movingTask ?: return
            val taskIndex = adapter.getTaskIndex(todoTask)
            if (taskIndex < 0) {
                return
            }
            val gapView = exLv.getChildAt(getFlatPositionByTask(taskIndex) - exLv.firstVisiblePosition) ?: return
            val offset = gapView.top - anchorY
            if (offset != 0) {
                remainingScroll = offset
                scheduleFrame()
            }
        }
    }

    /**
     * @return The height of [todoTask] including its subtasks, if expanded. If the task isn't on the
     * screen, the height of the overlay is used as estimate.
     */
    private fun getBlockHeight(todoTask: TodoTask): Int {
        val taskIndex = adapter.getTaskIndex(todoTask)
        val start = getFlatPositionByTask(taskIndex)
        if (null == exLv.getChildAt(start - exLv.firstVisiblePosition)) {
            return overlayHeight
        }
        val end = if (taskIndex + 1 < adapter.taskCount) getFlatPositionByTask(taskIndex + 1) else exLv.count
        return getHeight(start, end)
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

    private companion object {
        /**
         * Part of the neighbor's height the drag has to exceed for a step. Must be above 0.5:
         * The difference to 0.5 is the hysteresis which prevents jumping back and forth.
         */
        const val STEP_THRESHOLD = 0.6f
        /** Part of the remaining scroll distance done per frame. */
        const val SCROLL_SPEED = 0.35f
        /** Converts the fling velocity (pixels per second) into a drag distance. */
        const val FLING_FACTOR = 0.2f
    }
}
