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
 * If a query string is active, the task moves past the previous / next visible task
 * ([filteredTasks]) and is placed directly before / after it. Hidden tasks between them keep their
 * relative order. Example: "Apple Juice", "Apples", "Orange Juice" filtered by "Juice": moving
 * "Apple Juice" down gives "Apples", "Orange Juice", "Apple Juice".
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

        val oldIndex = filteredTasks.indexOf(todoTask)
        if (oldIndex < 0 || !todoTasks.contains(todoTask)) {
            Log.e(TAG, "Task $todoTask not found.")
            return Result.Nop
        }
        val lastIndex = filteredTasks.size - 1
        val newIndex = oldIndex + if (moveUp) -1 else 1
        if (newIndex < 0) {
            // Wrap around: Place the task after the last visible task.
            moveNextTo(todoTask, filteredTasks[lastIndex], after = true)
            // UI: Shift all one up.
            for (index in lastIndex - 1 downTo 0) {
                notifySwapped(getPositionByTask(lastIndex), getPositionByTask(index))
            }
        } else if (newIndex > lastIndex) {
            // Wrap around: Place the task before the first visible task.
            moveNextTo(todoTask, filteredTasks[0], after = false)
            // UI: Shift all one down.
            for (index in 1..lastIndex) {
                notifySwapped(getPositionByTask(0), getPositionByTask(index))
            }
        } else {
            moveNextTo(todoTask, filteredTasks[newIndex], after = !moveUp)
            notifySwapped(groupPosition, getPositionByTask(newIndex))
        }
        return Result.Success
    }

    /**
     * Removes [todoTask] from [todoTasks] and inserts it directly before or [after] [anchor].
     * All other tasks keep their relative order.
     */
    private fun moveNextTo(todoTask: TodoTask, anchor: TodoTask, after: Boolean) {
        todoTasks.remove(todoTask)
        val anchorIndex = todoTasks.indexOf(anchor)
        todoTasks.add(if (after) anchorIndex + 1 else anchorIndex, todoTask)
    }

    private fun notifySwapped(positionA: Int, positionB: Int) {
        onTasksSwappedListener?.onTasksSwapped(positionA, positionB)
    }

    companion object {
        private val TAG = LogTag.create(this::class.java.declaringClass)
    }
}
