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

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Rect
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.widget.OverScroller
import kotlin.math.abs

/**
 * View of the move mode: Shows the moved row ("moving view") fixed at the center while the other
 * rows scroll around it. The rows "flow around" the moving view: A row which passes it jumps over
 * it, i.e. it moves faster for a moment and is drawn behind it.
 *
 * The view doesn't know anything about tasks. It works with row indexes only. The rows are created
 * by a [RowFactory] and recycled while scrolling. After the user lifted the finger, the rows snap
 * so that the moving view doesn't cover any row. [insertIndex] is the number of rows above the
 * moving view, i.e. the new index of the moved row.
 *
 * Touch events go to this view, except those on [passThroughViewId] in the moving view (the move
 * button which ends move mode).
 */
class TaskMoveView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null,
                                             defStyleAttr: Int = 0) : ViewGroup(context, attrs, defStyleAttr) {

    fun interface RowFactory {
        /** Like Adapter.getView(): Binds row [index] to [convertView] if possible or creates a new view. */
        fun getView(index: Int, convertView: View?, parent: ViewGroup): View
    }

    private var movingView: View? = null
    private var rowFactory: RowFactory? = null
    /** Height of each row. */
    private var rowHeights = IntArray(0)
    /** rowTops[i] is the position of row i in the content without the moving view. rowTops[n] is the total height. */
    private var rowTops = IntArray(1)
    /** Position in the content which is at the top of the moving view. Range: 0 to total height. */
    private var scrollPos = 0
    private val activeRows = HashMap<Int, View>()
    private val scrapRows = ArrayList<View>()

    var passThroughViewId = NO_ID

    private val scroller = OverScroller(context)
    private var isSnapPending = false
    private var velocityTracker: VelocityTracker? = null
    private var downY = 0f
    private var lastY = 0f
    private val touchSlop: Int
    private val minFlingVelocity: Int
    private val maxFlingVelocity: Int

    init {
        val config = ViewConfiguration.get(context)
        touchSlop = config.scaledTouchSlop
        minFlingVelocity = config.scaledMinimumFlingVelocity
        maxFlingVelocity = config.scaledMaximumFlingVelocity
    }

    /** Number of rows above the moving view when the rows snap into place. */
    val insertIndex: Int
        get() = getNearestBoundary(scrollPos)

    /** Top of the moving view within this view. */
    val movingViewTop: Int
        get() = ((height - (movingView?.measuredHeight ?: 0)) / 2).coerceAtLeast(0)

    /**
     * Shows [movingView] in the center and [rowCount] other rows around it. Initially, [insertIndex]
     * rows are above the moving view. This view must have been laid out (it may be invisible).
     */
    fun start(movingView: View, rowCount: Int, rowFactory: RowFactory, insertIndex: Int) {
        clear()
        this.movingView = movingView
        this.rowFactory = rowFactory
        movingView.layoutParams = movingView.layoutParams ?: generateDefaultLayoutParams()
        measureRow(movingView)

        // The rows have different heights. Measure all of them once to know where they are.
        rowHeights = IntArray(rowCount)
        rowTops = IntArray(rowCount + 1)
        var scrap: View? = null
        for (index in 0 until rowCount) {
            val row = rowFactory.getView(index, scrap, this)
            measureRow(row)
            rowHeights[index] = row.measuredHeight
            rowTops[index + 1] = rowTops[index] + row.measuredHeight
            scrap = row
        }
        scrap?.let { scrapRows.add(it) }
        scrollPos = rowTops[insertIndex.coerceIn(0, rowCount)]

        // Added last: drawn on top of the rows that pass it.
        addView(movingView)
        requestLayout()
        invalidate()
    }

    /** Removes all rows. */
    fun clear() {
        scroller.forceFinished(true)
        isSnapPending = false
        removeAllViews()
        activeRows.clear()
        scrapRows.clear()
        movingView = null
        rowFactory = null
        rowHeights = IntArray(0)
        rowTops = IntArray(1)
        scrollPos = 0
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(getDefaultSize(suggestedMinimumWidth, widthMeasureSpec),
            getDefaultSize(suggestedMinimumHeight, heightMeasureSpec))
        for (index in 0 until childCount) {
            measureRow(getChildAt(index))
        }
    }

    private fun measureRow(child: View) {
        child.measure(MeasureSpec.makeMeasureSpec(width.takeIf { it > 0 } ?: measuredWidth, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED))
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        layoutRows()
    }

    /**
     * Positions the moving view and the rows according to [scrollPos]. Adds the rows which became
     * visible and recycles the others.
     */
    private fun layoutRows() {
        val moving = movingView ?: return
        val factory = rowFactory ?: return
        val anchorTop = movingViewTop
        val movingHeight = moving.measuredHeight
        moving.layout(0, anchorTop, width, anchorTop + movingHeight)

        val visibleRows = HashMap<Int, Int>()
        for (index in rowHeights.indices) {
            val top = getRowTop(index, anchorTop, movingHeight)
            if (top < height && top + rowHeights[index] > 0) {
                visibleRows[index] = top
            }
        }
        val iterator = activeRows.entries.iterator()
        while (iterator.hasNext()) {
            val (index, row) = iterator.next()
            if (!visibleRows.containsKey(index)) {
                removeViewInLayout(row)
                scrapRows.add(row)
                iterator.remove()
            }
        }
        for ((index, top) in visibleRows) {
            val row = activeRows[index] ?: run {
                val convertView = scrapRows.removeLastOrNull()
                val newRow = factory.getView(index, convertView, this)
                // Index 0: Behind the moving view.
                addViewInLayout(newRow, 0, newRow.layoutParams ?: generateDefaultLayoutParams(), true)
                measureRow(newRow)
                activeRows[index] = newRow
                newRow
            }
            row.layout(0, top, width, top + row.measuredHeight)
        }
    }

    /**
     * Rows above [scrollPos] lie above the moving view, rows below it lie below the moving view.
     * The row at [scrollPos] is in transition: It moves over the moving view while the content
     * scrolls by its own height.
     */
    private fun getRowTop(index: Int, anchorTop: Int, movingHeight: Int): Int {
        val rowTop = rowTops[index]
        val rowHeight = rowHeights[index]
        val y = anchorTop + rowTop - scrollPos
        return when {
            scrollPos <= rowTop -> y + movingHeight
            scrollPos >= rowTop + rowHeight -> y
            else -> y + movingHeight * (rowTop + rowHeight - scrollPos) / rowHeight
        }
    }

    private fun setScrollPos(newScrollPos: Int) {
        val clamped = newScrollPos.coerceIn(0, rowTops.last())
        if (clamped != scrollPos) {
            scrollPos = clamped
            layoutRows()
            invalidate()
        }
    }

    /** @return The index of the row boundary next to [position]. */
    private fun getNearestBoundary(position: Int): Int {
        var index = rowTops.binarySearch(position)
        if (index >= 0) {
            return index
        }
        index = -index - 1 // First boundary above position
        if (index >= rowTops.size) {
            return rowTops.size - 1
        }
        if (index > 0 && position - rowTops[index - 1] < rowTops[index] - position) {
            return index - 1
        }
        return index
    }

    private fun snap() {
        val target = rowTops[getNearestBoundary(scrollPos)]
        if (target != scrollPos) {
            scroller.startScroll(0, scrollPos, 0, target - scrollPos, SNAP_DURATION_MS)
            postInvalidateOnAnimation()
        }
    }

    override fun computeScroll() {
        if (scroller.computeScrollOffset()) {
            setScrollPos(scroller.currY)
            postInvalidateOnAnimation()
        } else if (isSnapPending) {
            isSnapPending = false
            snap()
        }
    }

    private fun isOnPassThroughView(event: MotionEvent): Boolean {
        val view = movingView?.findViewById<View>(passThroughViewId) ?: return false
        if (view.visibility != VISIBLE) {
            return false
        }
        val rect = Rect()
        view.getDrawingRect(rect)
        offsetDescendantRectToMyCoords(view, rect)
        return rect.contains(event.x.toInt(), event.y.toInt())
    }

    override fun onInterceptTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                scroller.forceFinished(true)
                isSnapPending = false
                downY = event.y
                lastY = event.y
                velocityTracker?.recycle()
                velocityTracker = VelocityTracker.obtain().apply { addMovement(event) }
                return !isOnPassThroughView(event)
            }
            MotionEvent.ACTION_MOVE -> {
                velocityTracker?.addMovement(event)
                if (abs(event.y - downY) > touchSlop) {
                    lastY = event.y
                    return true
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> endDrag(false)
        }
        return false
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked != MotionEvent.ACTION_DOWN) {
            // ACTION_DOWN was already added in onInterceptTouchEvent()
            velocityTracker?.addMovement(event)
        }
        when (event.actionMasked) {
            MotionEvent.ACTION_MOVE -> {
                setScrollPos(scrollPos + (lastY - event.y).toInt())
                lastY = event.y
            }
            MotionEvent.ACTION_UP -> endDrag(true)
            MotionEvent.ACTION_CANCEL -> endDrag(false)
        }
        return true
    }

    private fun endDrag(allowFling: Boolean) {
        val tracker = velocityTracker
        velocityTracker = null
        var velocity = 0
        if (tracker != null) {
            tracker.computeCurrentVelocity(1000, maxFlingVelocity.toFloat())
            velocity = tracker.yVelocity.toInt()
            tracker.recycle()
        }
        if (allowFling && abs(velocity) > minFlingVelocity) {
            scroller.fling(0, scrollPos, 0, -velocity, 0, 0, 0, rowTops.last())
            isSnapPending = true
            postInvalidateOnAnimation()
        } else {
            snap()
        }
    }

    private companion object {
        const val SNAP_DURATION_MS = 200
    }
}
