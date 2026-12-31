/*
Privacy Friendly To-Do List
Copyright (C) 2018-2026  Sebastian Lutz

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
package org.secuso.privacyfriendlytodolist.view.operation

import android.util.Log
import androidx.annotation.StringRes
import org.secuso.privacyfriendlytodolist.R
import org.secuso.privacyfriendlytodolist.model.TodoTask
import org.secuso.privacyfriendlytodolist.util.LogTag
import org.secuso.privacyfriendlytodolist.util.TaskFilterSorter
import org.secuso.privacyfriendlytodolist.view.ExpandableTodoTaskAdapter.OnTasksSwappedListener

/**
 * Moves a to-do task to another position within its list. Used by the move mode of the task list.
 *
 * If filtering is active (query string or task filter), positions refer to the visible tasks
 * ([filteredTasks]). The task is placed directly before / after the visible task at the target
 * position. Hidden tasks keep their relative order. Example: "Apple Juice", "Apples", "Orange Juice"
 * filtered by "Juice": moving "Apple Juice" to index 1 gives "Apples", "Orange Juice", "Apple Juice".
 *
 * @param todoTasks Data from database in original order. Gets reordered by this operation.
 * @param filteredTasks To-do tasks after filtering and sorting.
 * @param getPositionByTask Maps an index of [filteredTasks] to the group position in the view.
 */
class MoveTask(private val todoTasks: MutableList<TodoTask>,
    private val filteredTasks: List<TodoTask>, private val taskFilterSorter: TaskFilterSorter,
    private val onTasksSwappedListener: OnTasksSwappedListener?,
    private val getPositionByTask: (taskIndex: Int) -> Int) {

    sealed interface Result {
        /** Nothing was moved. */
        data object Nop : Result
        /** Task can't be moved. [messageId] explains why. */
        data class Error(@StringRes val messageId: Int) : Result
        /** Task was moved. The new sort order of [todoTasks] has to be saved. */
        data object Success : Result
    }

    /**
     * Checks if tasks can be moved at all in the current view.
     *
     * @return [Result.Success] if tasks can be moved, otherwise [Result.Nop] or [Result.Error].
     */
    fun check(): Result {
        if (filteredTasks.size < 2) {
            return Result.Nop
        }

        // Can't move task if different lists are shown.
        var isFirst = true
        var otherListId: Int? = null
        for (filteredTask in filteredTasks) {
            val currentListId = filteredTask.getListId()
            if (!isFirst && currentListId != otherListId) {
                return Result.Error(R.string.cant_move_task_if_diff_lists)
            }
            isFirst = false
            otherListId = currentListId
        }

        // Can't move task if grouping or sorting is active.
        // Filtering (query string, task filter) is fine: it only hides tasks but keeps the order
        // of the visible ones.
        if (   taskFilterSorter.isGroupingByPriority
            || taskFilterSorter.isSortingByDeadline
            || taskFilterSorter.isSortingByNameAsc) {
            return Result.Error(R.string.cant_move_task_if_group_sort)
        }
        return Result.Success
    }

    /**
     * Moves [todoTask] so that it ends up at [newIndex] within [filteredTasks].
     * There is no wrap-around: [newIndex] gets clamped to the valid range.
     */
    fun moveTo(todoTask: TodoTask, newIndex: Int): Result {
        val checkResult = check()
        if (checkResult != Result.Success) {
            return checkResult
        }

        val oldIndex = filteredTasks.indexOf(todoTask)
        if (oldIndex < 0 || !todoTasks.contains(todoTask)) {
            Log.e(TAG, "Task $todoTask not found.")
            return Result.Nop
        }
        val targetIndex = newIndex.coerceIn(0, filteredTasks.size - 1)
        if (targetIndex == oldIndex) {
            return Result.Nop
        }
        val moveDown = targetIndex > oldIndex
        moveNextTo(todoTask, filteredTasks[targetIndex], after = moveDown)
        // UI: Swap the moved task step by step with its neighbors so that the view state of each
        // group (expanded / collapsed) moves along with its task.
        if (moveDown) {
            for (index in oldIndex until targetIndex) {
                notifySwapped(getPositionByTask(index), getPositionByTask(index + 1))
            }
        } else {
            for (index in oldIndex downTo targetIndex + 1) {
                notifySwapped(getPositionByTask(index), getPositionByTask(index - 1))
            }
        }
        return Result.Success
    }

    /**
     * Removes [todoTask] from [todoTasks] and inserts it directly before or [after] [anchor].
     * All other tasks keep their relative order.
     *
     * The sort order of all tasks gets updated in memory, because sorting the tasks for the view
     * falls back to it. Saving the sort order in the DB is up to the caller.
     */
    private fun moveNextTo(todoTask: TodoTask, anchor: TodoTask, after: Boolean) {
        todoTasks.remove(todoTask)
        val anchorIndex = todoTasks.indexOf(anchor)
        todoTasks.add(if (after) anchorIndex + 1 else anchorIndex, todoTask)
        for ((sortOrder, task) in todoTasks.withIndex()) {
            task.setSortOrder(sortOrder)
        }
    }

    private fun notifySwapped(positionA: Int, positionB: Int) {
        onTasksSwappedListener?.onTasksSwapped(positionA, positionB)
    }

    companion object {
        private val TAG = LogTag.create(this::class.java.declaringClass)
    }
}
