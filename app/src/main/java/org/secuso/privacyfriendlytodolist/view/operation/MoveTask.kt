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
import org.secuso.privacyfriendlytodolist.util.TaskFilter
import org.secuso.privacyfriendlytodolist.util.TaskFilterSorter
import org.secuso.privacyfriendlytodolist.view.ExpandableTodoTaskAdapter.OnTasksSwappedListener

/**
 * Moves a to-do task one position up or down within its list.
 *
 * If a query string is active, only the visible tasks ([filteredTasks]) take part in the move:
 * the task swaps places with the previous / next visible task, hidden tasks keep their position.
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

    fun execute(todoTask: TodoTask, groupPosition: Int, moveUp: Boolean): Result {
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

        // Can't move task if filtering, grouping or sorting is active.
        // A query string is fine: it only hides tasks but keeps the order of the visible ones.
        if (   taskFilterSorter.taskFilter != TaskFilter.ALL_TASKS
            || taskFilterSorter.isGroupingByPriority
            || taskFilterSorter.isSortingByDeadline
            || taskFilterSorter.isSortingByNameAsc) {
            return Result.Error(R.string.cant_move_task_if_filter_group_sort)
        }

        // For each visible task, its index in todoTasks. Since no sorting is active, the
        // visible tasks are in the same order as in todoTasks, so this list is ascending.
        // Moving swaps the contents of these slots; hidden tasks are not touched.
        val slots = filteredTasks.map { todoTasks.indexOf(it) }
        if (slots.any { it < 0 }) {
            Log.e(TAG, "Visible tasks not found in data model.")
            return Result.Nop
        }
        val oldIndex = filteredTasks.indexOf(todoTask)
        if (oldIndex < 0) {
            Log.e(TAG, "Task $todoTask not found.")
            return Result.Nop
        }
        val newIndex = oldIndex + if (moveUp) -1 else 1
        if (newIndex < 0) {
            // Shift all one up.
            val lastIndex = slots.size - 1
            for (index in lastIndex - 1 downTo 0) {
                swapTasks(slots, lastIndex, index)
            }
        } else if (newIndex >= slots.size) {
            // Shift all one down.
            for (index in 1..<slots.size) {
                swapTasks(slots, 0, index)
            }
        } else {
            swapTasks(slots, oldIndex, newIndex, groupPosition, getPositionByTask(newIndex))
        }
        return Result.Success
    }

    /** [indexA] and [indexB] are indices of [filteredTasks] / [slots]. */
    private fun swapTasks(slots: List<Int>, indexA: Int, indexB: Int) {
        swapTasks(slots, indexA, indexB, getPositionByTask(indexA), getPositionByTask(indexB))
    }

    private fun swapTasks(slots: List<Int>, indexA: Int, indexB: Int, positionA: Int, positionB: Int) {
        // Swap tasks in data model
        val slotA = slots[indexA]
        val slotB = slots[indexB]
        val taskA = todoTasks[slotA]
        todoTasks[slotA] = todoTasks[slotB]
        todoTasks[slotB] = taskA
        // Swap tasks on UI
        onTasksSwappedListener?.onTasksSwapped(positionA, positionB)
    }

    companion object {
        private val TAG = LogTag.create(this::class.java.declaringClass)
    }
}
