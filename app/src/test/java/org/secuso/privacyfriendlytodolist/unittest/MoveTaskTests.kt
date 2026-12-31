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
package org.secuso.privacyfriendlytodolist.unittest

import android.content.ContextWrapper
import android.content.SharedPreferences
import junit.framework.TestCase.assertEquals
import org.junit.Test
import org.secuso.privacyfriendlytodolist.R
import org.secuso.privacyfriendlytodolist.model.Model
import org.secuso.privacyfriendlytodolist.model.TodoTask
import org.secuso.privacyfriendlytodolist.util.TaskFilter
import org.secuso.privacyfriendlytodolist.util.TaskFilterSorter
import org.secuso.privacyfriendlytodolist.view.operation.MoveTask
import java.lang.reflect.Proxy

class MoveTaskTests {

    /** Records the group positions passed to the swap listener. */
    private val swaps = mutableListOf<Pair<Int, Int>>()

    /** Maps a task index to a distinguishable group position. */
    private val getPositionByTask: (Int) -> Int = { it * 10 }

    private fun createTask(name: String, listId: Int? = 1): TodoTask {
        val task = Model.createNewTodoTask()
        task.setName(name)
        task.setListId(listId)
        return task
    }

    private fun createTasks(vararg names: String): MutableList<TodoTask> =
        names.map { createTask(it) }.toMutableList()

    private fun names(tasks: List<TodoTask>) = tasks.map { it.getName() }

    /** Creates a [TaskFilterSorter] backed by empty preferences, i.e. no filter, grouping or sorting. */
    private fun createTaskFilterSorter(): TaskFilterSorter {
        val prefs = Proxy.newProxyInstance(
            SharedPreferences::class.java.classLoader,
            arrayOf(SharedPreferences::class.java)) { _, method, args ->
            when (method.name) {
                // Return the default value.
                "getString", "getBoolean" -> args[1]
                else -> throw UnsupportedOperationException(method.name)
            }
        } as SharedPreferences
        val context = object : ContextWrapper(null) {
            override fun getPackageName() = "test"
            override fun getSharedPreferences(name: String?, mode: Int) = prefs
        }
        return TaskFilterSorter(context)
    }

    private fun createMoveTask(todoTasks: MutableList<TodoTask>,
                               filteredTasks: List<TodoTask> = todoTasks,
                               taskFilterSorter: TaskFilterSorter = createTaskFilterSorter()) =
        MoveTask(todoTasks, filteredTasks, taskFilterSorter,
            { a, b -> swaps.add(a to b) }, getPositionByTask)

    @Test
    fun emptyListIsNop() {
        val tasks = mutableListOf<TodoTask>()
        val result = createMoveTask(tasks).moveTo(createTask("A"), 0)
        assertEquals(MoveTask.Result.Nop, result)
        assertEquals(emptyList<Pair<Int, Int>>(), swaps)
    }

    @Test
    fun singleTaskIsNop() {
        val tasks = createTasks("A")
        assertEquals(MoveTask.Result.Nop, createMoveTask(tasks).check())
        val result = createMoveTask(tasks).moveTo(tasks[0], 1)
        assertEquals(MoveTask.Result.Nop, result)
        assertEquals(listOf("A"), names(tasks))
        assertEquals(emptyList<Pair<Int, Int>>(), swaps)
    }

    @Test
    fun differentListsIsError() {
        val tasks = mutableListOf(createTask("A", 1), createTask("B", 2))
        assertEquals(MoveTask.Result.Error(R.string.cant_move_task_if_diff_lists), createMoveTask(tasks).check())
        val result = createMoveTask(tasks).moveTo(tasks[0], 1)
        assertEquals(MoveTask.Result.Error(R.string.cant_move_task_if_diff_lists), result)
        assertEquals(listOf("A", "B"), names(tasks))
        assertEquals(emptyList<Pair<Int, Int>>(), swaps)
    }

    @Test
    fun noListAndListIsError() {
        val tasks = mutableListOf(createTask("A", null), createTask("B", 1))
        val result = createMoveTask(tasks).moveTo(tasks[0], 1)
        assertEquals(MoveTask.Result.Error(R.string.cant_move_task_if_diff_lists), result)
    }

    @Test
    fun allTasksWithoutListCanBeMoved() {
        val tasks = mutableListOf(createTask("A", null), createTask("B", null))
        assertEquals(MoveTask.Result.Success, createMoveTask(tasks).check())
        val result = createMoveTask(tasks).moveTo(tasks[0], 1)
        assertEquals(MoveTask.Result.Success, result)
        assertEquals(listOf("B", "A"), names(tasks))
    }

    private fun assertFilterSortError(configure: TaskFilterSorter.() -> Unit) {
        val tasks = createTasks("A", "B")
        val taskFilterSorter = createTaskFilterSorter().apply(configure)
        val result = createMoveTask(tasks, taskFilterSorter = taskFilterSorter)
            .moveTo(tasks[0], 1)
        assertEquals(MoveTask.Result.Error(R.string.cant_move_task_if_group_sort), result)
        assertEquals(listOf("A", "B"), names(tasks))
        assertEquals(emptyList<Pair<Int, Int>>(), swaps)
    }

    private fun createFilteredMoveTask(todoTasks: MutableList<TodoTask>,
                                       configure: TaskFilterSorter.() -> Unit): MoveTask {
        val taskFilterSorter = createTaskFilterSorter().apply(configure)
        return createMoveTask(todoTasks, taskFilterSorter.filterAndSortTasks(todoTasks), taskFilterSorter)
    }

    private fun createMoveTaskWithQuery(todoTasks: MutableList<TodoTask>, query: String) =
        createFilteredMoveTask(todoTasks) { queryString = query }

    /** Creates tasks; names starting with "done" are marked as done. */
    private fun createTasksWithDone(vararg names: String): MutableList<TodoTask> =
        createTasks(*names).onEach { it.setDone(it.getName().startsWith("done")) }

    @Test
    fun emptyQueryStringCanBeMoved() {
        val tasks = createTasks("A", "B")
        val result = createMoveTaskWithQuery(tasks, "").moveTo(tasks[0], 1)
        assertEquals(MoveTask.Result.Success, result)
        assertEquals(listOf("B", "A"), names(tasks))
    }

    @Test
    fun queryMoveDownPlacesTaskAfterNextVisibleTask() {
        val tasks = createTasks("Apple Juice", "Apples", "Orange Juice")
        val result = createMoveTaskWithQuery(tasks, "Juice").moveTo(tasks[0], 1)
        assertEquals(MoveTask.Result.Success, result)
        assertEquals(listOf("Apples", "Orange Juice", "Apple Juice"), names(tasks))
        // Positions are those of the visible tasks.
        assertEquals(listOf(0 to 10), swaps)
    }

    @Test
    fun queryMoveUpPlacesTaskBeforePreviousVisibleTask() {
        val tasks = createTasks("Apple Juice", "Apples", "Orange Juice")
        val result = createMoveTaskWithQuery(tasks, "Juice").moveTo(tasks[2], 0)
        assertEquals(MoveTask.Result.Success, result)
        assertEquals(listOf("Orange Juice", "Apple Juice", "Apples"), names(tasks))
        assertEquals(listOf(10 to 0), swaps)
    }

    @Test
    fun queryMoveKeepsOrderOfHiddenTasks() {
        val tasks = createTasks("x1", "a", "b", "x2", "c")
        val result = createMoveTaskWithQuery(tasks, "x").moveTo(tasks[0], 1)
        assertEquals(MoveTask.Result.Success, result)
        assertEquals(listOf("a", "b", "x2", "x1", "c"), names(tasks))
    }

    @Test
    fun queryMoveFirstToLastPlacesTaskAfterLastVisibleTask() {
        val tasks = createTasks("a", "x1", "b", "x2", "x3", "c")
        val result = createMoveTaskWithQuery(tasks, "x").moveTo(tasks[1], 2)
        assertEquals(MoveTask.Result.Success, result)
        assertEquals(listOf("a", "b", "x2", "x3", "x1", "c"), names(tasks))
        assertEquals(listOf(0 to 10, 10 to 20), swaps)
    }

    @Test
    fun queryMoveLastToFirstPlacesTaskBeforeFirstVisibleTask() {
        val tasks = createTasks("a", "x1", "b", "x2", "x3", "c")
        val result = createMoveTaskWithQuery(tasks, "x").moveTo(tasks[4], 0)
        assertEquals(MoveTask.Result.Success, result)
        assertEquals(listOf("a", "x3", "x1", "b", "x2", "c"), names(tasks))
        assertEquals(listOf(20 to 10, 10 to 0), swaps)
    }

    @Test
    fun queryWithSingleMatchIsNop() {
        val tasks = createTasks("a", "x1", "b")
        val result = createMoveTaskWithQuery(tasks, "x").moveTo(tasks[1], 1)
        assertEquals(MoveTask.Result.Nop, result)
        assertEquals(listOf("a", "x1", "b"), names(tasks))
    }

    @Test
    fun openTasksFilterMoveDownPlacesTaskAfterNextVisibleTask() {
        val tasks = createTasksWithDone("a", "done1", "done2", "b", "c")
        val result = createFilteredMoveTask(tasks) { taskFilter = TaskFilter.OPEN_TASKS }
            .moveTo(tasks[0], 1)
        assertEquals(MoveTask.Result.Success, result)
        assertEquals(listOf("done1", "done2", "b", "a", "c"), names(tasks))
        assertEquals(listOf(0 to 10), swaps)
    }

    @Test
    fun openTasksFilterMoveUpPlacesTaskBeforePreviousVisibleTask() {
        val tasks = createTasksWithDone("a", "done1", "b")
        val result = createFilteredMoveTask(tasks) { taskFilter = TaskFilter.OPEN_TASKS }
            .moveTo(tasks[2], 0)
        assertEquals(MoveTask.Result.Success, result)
        assertEquals(listOf("b", "a", "done1"), names(tasks))
        assertEquals(listOf(10 to 0), swaps)
    }

    @Test
    fun completedTasksFilterMoveDownPlacesTaskAfterNextVisibleTask() {
        val tasks = createTasksWithDone("done1", "a", "b", "done2")
        val result = createFilteredMoveTask(tasks) { taskFilter = TaskFilter.COMPLETED_TASKS }
            .moveTo(tasks[0], 1)
        assertEquals(MoveTask.Result.Success, result)
        assertEquals(listOf("a", "b", "done2", "done1"), names(tasks))
    }

    @Test
    fun queryAndTaskFilterCombined() {
        val tasks = createTasksWithDone("x1", "done x2", "a", "x3")
        val result = createFilteredMoveTask(tasks) {
            queryString = "x"
            taskFilter = TaskFilter.OPEN_TASKS
        }.moveTo(tasks[0], 1)
        assertEquals(MoveTask.Result.Success, result)
        assertEquals(listOf("done x2", "a", "x3", "x1"), names(tasks))
    }

    @Test
    fun groupingByPriorityIsError() = assertFilterSortError { isGroupingByPriority = true }

    @Test
    fun sortingByDeadlineIsError() = assertFilterSortError { isSortingByDeadline = true }

    @Test
    fun sortingByNameIsError() = assertFilterSortError { isSortingByNameAsc = true }

    @Test
    fun moveDown() {
        val tasks = createTasks("A", "B", "C")
        val result = createMoveTask(tasks).moveTo(tasks[0], 1)
        assertEquals(MoveTask.Result.Success, result)
        assertEquals(listOf("B", "A", "C"), names(tasks))
        assertEquals(listOf(0 to 10), swaps)
    }

    @Test
    fun moveUp() {
        val tasks = createTasks("A", "B", "C")
        val result = createMoveTask(tasks).moveTo(tasks[2], 1)
        assertEquals(MoveTask.Result.Success, result)
        assertEquals(listOf("A", "C", "B"), names(tasks))
        assertEquals(listOf(20 to 10), swaps)
    }

    @Test
    fun moveSeveralStepsDown() {
        val tasks = createTasks("A", "B", "C", "D")
        val result = createMoveTask(tasks).moveTo(tasks[0], 3)
        assertEquals(MoveTask.Result.Success, result)
        assertEquals(listOf("B", "C", "D", "A"), names(tasks))
        // One swap per step, so expansion states move along with their tasks.
        assertEquals(listOf(0 to 10, 10 to 20, 20 to 30), swaps)
    }

    @Test
    fun moveSeveralStepsUp() {
        val tasks = createTasks("A", "B", "C", "D")
        val result = createMoveTask(tasks).moveTo(tasks[3], 0)
        assertEquals(MoveTask.Result.Success, result)
        assertEquals(listOf("D", "A", "B", "C"), names(tasks))
        assertEquals(listOf(30 to 20, 20 to 10, 10 to 0), swaps)
    }

    @Test
    fun moveUpdatesSortOrder() {
        // The view sorts by sort order, so it has to match the new order before it is saved.
        val tasks = createTasks("A", "B", "C")
        tasks.forEachIndexed { index, task -> task.setSortOrder(index) }
        createMoveTask(tasks).moveTo(tasks[0], 2)
        assertEquals(listOf("B", "C", "A"), names(tasks))
        assertEquals(listOf(0, 1, 2), tasks.map { it.getSortOrder() })
        assertEquals(listOf("B", "C", "A"), names(createTaskFilterSorter().filterAndSortTasks(tasks)))
    }

    @Test
    fun moveToSamePositionIsNop() {
        val tasks = createTasks("A", "B", "C")
        val result = createMoveTask(tasks).moveTo(tasks[1], 1)
        assertEquals(MoveTask.Result.Nop, result)
        assertEquals(listOf("A", "B", "C"), names(tasks))
        assertEquals(emptyList<Pair<Int, Int>>(), swaps)
    }

    @Test
    fun moveFirstUpDoesNotWrap() {
        val tasks = createTasks("A", "B", "C")
        val result = createMoveTask(tasks).moveTo(tasks[0], -1)
        assertEquals(MoveTask.Result.Nop, result)
        assertEquals(listOf("A", "B", "C"), names(tasks))
    }

    @Test
    fun moveLastDownDoesNotWrap() {
        val tasks = createTasks("A", "B", "C")
        val result = createMoveTask(tasks).moveTo(tasks[2], 3)
        assertEquals(MoveTask.Result.Nop, result)
        assertEquals(listOf("A", "B", "C"), names(tasks))
    }

    @Test
    fun targetIndexIsClamped() {
        val tasks = createTasks("A", "B", "C")
        val result = createMoveTask(tasks).moveTo(tasks[0], 99)
        assertEquals(MoveTask.Result.Success, result)
        assertEquals(listOf("B", "C", "A"), names(tasks))
    }

    @Test
    fun withoutListenerStillReorders() {
        val tasks = createTasks("A", "B", "C")
        val result = MoveTask(tasks, tasks, createTaskFilterSorter(), null, getPositionByTask)
            .moveTo(tasks[0], 1)
        assertEquals(MoveTask.Result.Success, result)
        assertEquals(listOf("B", "A", "C"), names(tasks))
    }

    @Test
    fun onlyFilteredTasksAreCheckedForListId() {
        // todoTasks contains a task of another list, but only filteredTasks matter for the check.
        val a = createTask("A", 1)
        val b = createTask("B", 1)
        val other = createTask("X", 2)
        val tasks = mutableListOf(a, b, other)
        val result = createMoveTask(tasks, filteredTasks = listOf(a, b)).moveTo(a, 1)
        assertEquals(MoveTask.Result.Success, result)
        assertEquals(listOf("B", "A", "X"), names(tasks))
    }
}
