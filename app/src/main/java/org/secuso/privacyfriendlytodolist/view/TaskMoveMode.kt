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
import android.widget.ExpandableListView
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.ContextCompat
import org.secuso.privacyfriendlytodolist.R
import org.secuso.privacyfriendlytodolist.model.TodoTask
import org.secuso.privacyfriendlytodolist.view.operation.MoveTask

/**
 * Move mode for to-do tasks.
 *
 * While move mode is active, [moveView] replaces the task list [exLv]: It shows the moved task in
 * the center and the other visible tasks around it. Neither the list nor the database change while
 * moving. When move mode ends via the move button, the task is moved to its new position, the new
 * order is saved and the list is scrolled so that the task stays where it was on the screen.
 */
class TaskMoveMode(private val exLv: ExpandableListView, private val moveView: TaskMoveView,
                   private val adapter: ExpandableTodoTaskAdapter) {

    private var movingTask: TodoTask? = null

    val isActive: Boolean
        get() = movingTask != null

    /**
     * Starts move mode for [todoTask] or ends it and applies the new position if it is active.
     */
    fun toggle(todoTask: TodoTask, groupPosition: Int) {
        if (isActive) {
            stop(apply = true)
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
        val taskIndex = adapter.getTaskIndex(todoTask)
        if (taskIndex < 0) {
            return
        }

        // A new view which looks like the row in the list, with highlighted move button.
        val isExpanded = exLv.isGroupExpanded(groupPosition)
        val movingView = adapter.getGroupView(groupPosition, isExpanded, null, moveView) ?: return
        movingView.findViewById<TextView>(R.id.bt_task_move)?.let {
            it.visibility = View.VISIBLE
            it.setTextColor(ContextCompat.getColor(context, R.color.colorAccent))
        }
        val typedValue = TypedValue()
        context.theme.resolveAttribute(android.R.attr.colorBackground, typedValue, true)
        movingView.setBackgroundColor(typedValue.data)
        movingView.elevation = 8 * context.resources.displayMetrics.density

        // Rows of the other visible tasks, always collapsed.
        val rowCount = adapter.taskCount - 1
        val rowFactory = TaskMoveView.RowFactory { index, convertView, parent ->
            val otherTaskIndex = if (index < taskIndex) index else index + 1
            adapter.getGroupView(adapter.getPositionByTask(otherTaskIndex), false, convertView, parent)!!
        }

        movingTask = todoTask
        moveView.passThroughViewId = R.id.bt_task_move
        moveView.start(movingView, rowCount, rowFactory, taskIndex)
        moveView.visibility = View.VISIBLE
        exLv.visibility = View.INVISIBLE
        Toast.makeText(context, R.string.move_mode_hint, Toast.LENGTH_SHORT).show()
    }

    /**
     * Ends move mode. If [apply] is true, the task is moved to its new position and the new order
     * of the tasks is saved. Otherwise, nothing changes.
     */
    fun stop(apply: Boolean) {
        val todoTask = movingTask ?: return
        movingTask = null
        val newIndex = moveView.insertIndex
        val top = moveView.movingViewTop
        moveView.clear()
        moveView.visibility = View.INVISIBLE
        exLv.visibility = View.VISIBLE
        if (!apply) {
            return
        }

        when (val result = adapter.moveTaskTo(todoTask, newIndex)) {
            MoveTask.Result.Nop -> {}
            is MoveTask.Result.Error -> {
                val context = exLv.context
                Toast.makeText(context, context.getString(result.messageId), Toast.LENGTH_SHORT).show()
                return
            }
            MoveTask.Result.Success -> adapter.saveSortOrder()
        }

        // Keep the task where it was shown in move mode.
        val taskIndex = adapter.getTaskIndex(todoTask)
        if (taskIndex >= 0) {
            val flatPosition = exLv.getFlatListPosition(
                ExpandableListView.getPackedPositionForGroup(adapter.getPositionByTask(taskIndex)))
            exLv.setSelectionFromTop(flatPosition, top - exLv.paddingTop)
        }
    }
}
