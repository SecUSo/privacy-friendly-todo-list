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

import android.content.Context
import android.util.Log
import android.widget.Toast
import org.secuso.privacyfriendlytodolist.R
import org.secuso.privacyfriendlytodolist.model.ModelServices
import org.secuso.privacyfriendlytodolist.model.TodoTask
import org.secuso.privacyfriendlytodolist.util.LogTag
import org.secuso.privacyfriendlytodolist.util.TaskFilter
import org.secuso.privacyfriendlytodolist.util.TaskFilterSorter
import org.secuso.privacyfriendlytodolist.view.ExpandableTodoTaskAdapter.OnTasksSwappedListener

/**
 * Moves a to-do task one position up or down within its list and saves the new sort order.
 *
 * @param todoTasks Data from database in original order. Gets reordered by this operation.
 * @param filteredTasks To-do tasks after filtering and sorting.
 * @param getPositionByTask Maps an index of [todoTasks] to the group position in the view.
 * @param onSaved Called after the new sort order was saved.
 */
class MoveTask(private val context: Context, private val model: ModelServices,
    private val todoTasks: MutableList<TodoTask>, private val filteredTasks: List<TodoTask>,
    private val taskFilterSorter: TaskFilterSorter,
    private val onTasksSwappedListener: OnTasksSwappedListener?,
    private val getPositionByTask: (taskIndex: Int) -> Int,
    private val onSaved: () -> Unit) {

    fun execute(todoTask: TodoTask, groupPosition: Int, moveUp: Boolean) {
        if (filteredTasks.size < 2) {
            return
        }

        // Can't move task if different lists are shown.
        var isFirst = true
        var otherListId: Int? = null
        for (filteredTask in filteredTasks) {
            val currentListId = filteredTask.getListId()
            if (!isFirst && currentListId != otherListId) {
                Toast.makeText(context, context.getString(R.string.cant_move_task_if_diff_lists),
                    Toast.LENGTH_SHORT).show()
                return
            }
            isFirst = false
            otherListId = currentListId
        }

        // Can't move task if filtering, grouping or sorting is active.
        if (   null != taskFilterSorter.queryString
            || taskFilterSorter.taskFilter != TaskFilter.ALL_TASKS
            || taskFilterSorter.isGroupingByPriority
            || taskFilterSorter.isSortingByDeadline
            || taskFilterSorter.isSortingByNameAsc) {
            Toast.makeText(context, context.getString(R.string.cant_move_task_if_filter_group_sort),
                Toast.LENGTH_SHORT).show()
            return
        }

        val oldIndex = todoTasks.indexOf(todoTask)
        if (oldIndex < 0) {
            Log.e(TAG, "Task $todoTask not found.")
            return
        }
        val newIndex = oldIndex + if (moveUp) -1 else 1
        if (newIndex < 0) {
            // Shift all one up.
            val lastIndex = todoTasks.size - 1
            for (index in lastIndex - 1 downTo 0) {
                swapTasks(lastIndex, index)
            }
        } else if (newIndex >= todoTasks.size) {
            // Shift all one down.
            for (index in 1..<todoTasks.size) {
                swapTasks(0, index)
            }
        } else {
            swapTasks(oldIndex, newIndex, groupPosition, getPositionByTask(newIndex))
        }
        // Save changes
        model.saveTodoTasksSortOrderInDb(todoTasks) {
            onSaved()
        }
    }

    private fun swapTasks(indexA: Int, indexB: Int) {
        swapTasks(indexA, indexB, getPositionByTask(indexA), getPositionByTask(indexB))
    }

    private fun swapTasks(indexA: Int, indexB: Int, positionA: Int, positionB: Int) {
        // Swap tasks in data model
        val taskA = todoTasks[indexA]
        todoTasks[indexA] = todoTasks[indexB]
        todoTasks[indexB] = taskA
        // Swap tasks on UI
        onTasksSwappedListener?.onTasksSwapped(positionA, positionB)
    }

    companion object {
        private val TAG = LogTag.create(this::class.java.declaringClass)
    }
}
