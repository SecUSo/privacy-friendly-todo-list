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
package org.secuso.privacyfriendlytodolist.view

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.util.Log
import android.view.ContextMenu
import android.view.ContextMenu.ContextMenuInfo
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.view.animation.AlphaAnimation
import android.view.animation.Animation
import android.widget.AdapterView
import android.widget.Button
import android.widget.ExpandableListView
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.TextView
import android.widget.Toast
import androidx.activity.addCallback
import androidx.activity.result.ActivityResult
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.result.contract.ActivityResultContracts.RequestPermission
import androidx.appcompat.app.ActionBarDrawerToggle
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.view.ContextThemeWrapper
import androidx.appcompat.widget.SearchView
import androidx.appcompat.widget.Toolbar
import androidx.core.content.edit
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.core.view.GravityCompat
import androidx.core.view.get
import androidx.core.view.size
import androidx.drawerlayout.widget.DrawerLayout
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModelProvider
import androidx.preference.PreferenceManager
import com.google.android.flexbox.FlexboxLayout
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.floatingactionbutton.FloatingActionButton
import com.google.android.material.navigation.NavigationView
import com.google.android.material.snackbar.Snackbar
import org.secuso.privacyfriendlytodolist.R
import org.secuso.privacyfriendlytodolist.model.Model
import org.secuso.privacyfriendlytodolist.model.ModelObserver
import org.secuso.privacyfriendlytodolist.model.ModelServices
import org.secuso.privacyfriendlytodolist.model.TodoSubtask
import org.secuso.privacyfriendlytodolist.model.TodoTask
import org.secuso.privacyfriendlytodolist.observer.PreferenceObserver
import org.secuso.privacyfriendlytodolist.observer.PreferenceObserver.OnPreferenceChangeListener
import org.secuso.privacyfriendlytodolist.util.AlarmMgr
import org.secuso.privacyfriendlytodolist.util.Helper
import org.secuso.privacyfriendlytodolist.util.LogTag
import org.secuso.privacyfriendlytodolist.util.MarkdownBuilder
import org.secuso.privacyfriendlytodolist.util.NotificationMgr
import org.secuso.privacyfriendlytodolist.util.PinUtil
import org.secuso.privacyfriendlytodolist.util.PreferenceMgr
import org.secuso.privacyfriendlytodolist.util.TaskFilter
import org.secuso.privacyfriendlytodolist.util.TaskFilterSorter
import org.secuso.privacyfriendlytodolist.util.Timestamp
import org.secuso.privacyfriendlytodolist.view.calendar.CalendarActivity
import org.secuso.privacyfriendlytodolist.view.dialog.DuplicateTodoListDialog
import org.secuso.privacyfriendlytodolist.view.dialog.PinCallback
import org.secuso.privacyfriendlytodolist.view.dialog.PinDialog
import org.secuso.privacyfriendlytodolist.view.dialog.ProcessTodoListDialog
import org.secuso.privacyfriendlytodolist.view.dialog.ProcessTodoSubtaskDialog
import org.secuso.privacyfriendlytodolist.view.dialog.ProcessTodoTaskDialog
import org.secuso.privacyfriendlytodolist.view.widget.TodoListWidget
import org.secuso.privacyfriendlytodolist.viewmodel.LifecycleViewModel
import java.io.StringWriter

enum class ContentHome {
    ALL_TASKS, TASKS_NOT_IN_LIST;

    companion object {
        /** Number of enumeration entries. */
        @JvmField
        val LENGTH = entries.size

        /**
         * Provides the enumeration value that matches the given ordinal number.
         *
         * @param ordinal The ordinal number of the requested enumeration value.
         * @return The requested enumeration value if the given ordinal is valid. Otherwise null.
         */
        fun fromOrdinal(ordinal: Int, defaultValue: ContentHome?): ContentHome? {
            return if (ordinal in 0..<LENGTH) entries[ordinal] else defaultValue
        }
    }
}

/**
 * Created by Sebastian Lutz on 12.03.2018.
 *
 * This Activity handles the navigation and operation on lists and tasks.
 */
@Suppress("UNUSED_ANONYMOUS_PARAMETER")
class MainActivity : AppCompatActivity(), NavigationView.OnNavigationItemSelectedListener, ModelObserver, OnPreferenceChangeListener {
    // TodoTask administration
    private lateinit var model: ModelServices
    private lateinit var exLv: ExpandableListView
    private lateinit var moveOverlayContainer: FrameLayout
    private var taskMoveMode: TaskMoveMode? = null
    private lateinit var emptyView: TextView
    private lateinit var initialAlert: TextView
    private lateinit var secondAlert: TextView
    private lateinit var fabNewTodoTask: FloatingActionButton
    private lateinit var mPref: SharedPreferences
    private lateinit var requestPermissionLauncher: ActivityResultLauncher<String>
    private var expandableTodoTaskAdapter: ExpandableTodoTaskAdapter? = null
    private var contextMenuTodoTask: TodoTask? = null
    private var contextMenuTodoSubtask: TodoSubtask? = null

    // TodoList administration
    private var activeListId: Int? = null
    private var selectedTodoListId: Int = -1

    // GUI
    private lateinit var navigationView: NavigationView
    private lateinit var listQuickAccess: FlexboxLayout
    private lateinit var listQuickAccessButtonTheme: ContextThemeWrapper
    private lateinit var toolbar: Toolbar
    private lateinit var drawer: DrawerLayout
    private lateinit var exportTasksLauncher: ActivityResultLauncher<Intent>
    private lateinit var importTasksLauncher: ActivityResultLauncher<Intent>

    // Export / Import
    private var exportListId: Int? = null
    private var deleteAllDataBeforeImport = false

    // Others
    private var isTodoDataLoaded = false
    private var isUnlocked = false
    private var unlockUntil: Long = -1L

    //Pomodoro
    private var pomodoroInstalled = false

    override fun onCreate(savedInstanceState: Bundle?) {
        Log.d(TAG, "onCreate() action: ${intent?.action}, savedInstanceState: ${null != savedInstanceState}, extras: ${Helper.bundleToString(intent?.extras)}")

        // Must be called before super.onCreate():
        installSplashScreen()

        super.onCreate(savedInstanceState)
        val viewModel = ViewModelProvider(this)[LifecycleViewModel::class.java]
        model = viewModel.model
        if (PreferenceMgr.isFirstTimeLaunch(this)) {
            PreferenceMgr.loadDefaultValues(this)
            startTut()
            finish()
        }
        if (savedInstanceState != null) {
            restore(savedInstanceState)
        } else {
            isUnlocked = false
            unlockUntil = -1L
        }
        setContentView(R.layout.activity_main)
        exLv = findViewById(R.id.exlv_tasks)
        moveOverlayContainer = findViewById(R.id.fl_move_overlay)
        emptyView = findViewById(R.id.tv_empty_view_no_tasks)
        fabNewTodoTask = findViewById(R.id.fab_new_task)
        initialAlert = findViewById(R.id.initial_alert)
        secondAlert = findViewById(R.id.second_alert)
        showHints()
        mPref = PreferenceManager.getDefaultSharedPreferences(this)
        requestPermissionLauncher = registerForActivityResult(RequestPermission()) { isGranted: Boolean ->
            Log.d(TAG, "Permission for sending notifications is ${if (isGranted) "granted" else "denied"}.")
        }

        // toolbar setup
        toolbar = findViewById(R.id.toolbar_main)
        setSupportActionBar(toolbar)

        // side menu setup
        drawer = findViewById(R.id.drawer_layout)
        val drawerToggle = ActionBarDrawerToggle(this, drawer, toolbar,
            R.string.navigation_drawer_open, R.string.navigation_drawer_close)
        drawer.addDrawerListener(drawerToggle)
        drawerToggle.syncState()

        navigationView = findViewById(R.id.nav_view)
        navigationView.setNavigationItemSelectedListener(this)

        listQuickAccess = findViewById(R.id.fbl_list_quick_access)
        listQuickAccessButtonTheme = ContextThemeWrapper(this, R.style.AppFlexBoxButtonStyle)

        val navMenu = navigationView.menu
        val btnMenuHome = navMenu.findItem(R.id.menu_home)
        btnMenuHome.setActionView(R.layout.nav_action_view)
        if (PreferenceMgr.getContentHome(this) == ContentHome.ALL_TASKS) {
            btnMenuHome.setTitle(R.string.all_tasks)
        } else {
            btnMenuHome.setTitle(R.string.tasks)
        }
        val actionButton: ImageButton = btnMenuHome.actionView!!.findViewById(R.id.action_button)
        actionButton.tag = ACT_BTN_HOME
        actionButton.setOnClickListener {
            registerForContextMenu(actionButton)
            openContextMenu(actionButton)
            unregisterForContextMenu(actionButton)
        }

        exLv.setOnGroupClickListener { _: ExpandableListView?, _: View?, _: Int, _: Long ->
            // In move mode, a tap on a task finishes move mode.
            val moveMode = taskMoveMode
            if (moveMode?.isActive == true) {
                moveMode.stop()
                return@setOnGroupClickListener true
            }
            return@setOnGroupClickListener false
        }

        exLv.setOnChildClickListener { _: AdapterView<*>?, _: View?, groupPosition: Int, position: Int, _: Long ->
            expandableTodoTaskAdapter?.onClickSubtask(groupPosition, position)
            return@setOnChildClickListener false
        }

        onBackPressedDispatcher.addCallback(this) {
            val moveMode = taskMoveMode
            if (moveMode?.isActive == true) {
                moveMode.stop()
            } else if (drawer.isDrawerOpen(GravityCompat.START)) {
                drawer.closeDrawer(GravityCompat.START)
            } else if (null != activeListId) {
                showAllTasks()
            } else {
                finish()
            }
        }

        fabNewTodoTask.setOnClickListener {
            val pt = ProcessTodoTaskDialog(this@MainActivity, activeListId)
            pt.setDialogCallback { todoTask ->
                model.saveTodoTaskInDb(todoTask) {
                    showHints()
                    showTasksOfListOrAllTasks(todoTask.getListId())
                    if (todoTask.hasReminderTime()) {
                        AlarmMgr.checkForPermissions(this)
                        NotificationMgr.checkForPermissions(this) { permission ->
                            requestPermissionLauncher.launch(permission)
                        }
                    }
                }
            }
            pt.show()
        }

        exportTasksLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result: ActivityResult ->
            if (result.resultCode == RESULT_OK) {
                val uri = result.data?.data
                if (null != uri) {
                    doExport(uri)
                } else {
                    Log.e(TAG, "CSV export failed: Uri is null.")
                    Toast.makeText(baseContext, getString(R.string.export_failed), Toast.LENGTH_SHORT).show()
                }
            } else {
                Log.i(TAG, "CSV export aborted by user. Result: ${result.resultCode}")
            }
        }
        importTasksLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result: ActivityResult ->
            if (result.resultCode == RESULT_OK) {
                val uri = result.data?.data
                if (null != uri) {
                    doImport(uri)
                } else {
                    Log.e(TAG, "CSV import failed: Uri is null.")
                    Toast.makeText(baseContext, getString(R.string.import_failed), Toast.LENGTH_SHORT).show()
                }
            } else {
                Log.i(TAG, "CSV import aborted by user. Result: ${result.resultCode}")
            }
        }

        if (intent.getIntExtra(COMMAND, -1) == COMMAND_UPDATE) {
            updateTodoFromPomodoro()
        }

        addTodoListsToView()

        Model.registerModelObserver(this)
        PreferenceObserver.registerPreferenceChangeListener(this)
    }

    public override fun onSaveInstanceState(outState: Bundle) {
        Log.d(TAG, "onSaveInstanceState()")
        super.onSaveInstanceState(outState)
        outState.putBoolean(KEY_IS_UNLOCKED, isUnlocked)
        outState.putLong(KEY_UNLOCK_UNTIL, unlockUntil)
        if (activeListId != null) {
            outState.putByte(KEY_ACTIVE_LIST_IS_DUMMY, 0.toByte())
            outState.putInt(KEY_ACTIVE_LIST_ID, activeListId!!)
        } else {
            outState.putByte(KEY_ACTIVE_LIST_IS_DUMMY, 1.toByte())
        }
        isUnlocked = false
    }

    override fun onRestoreInstanceState(savedInstanceState: Bundle) {
        super.onRestoreInstanceState(savedInstanceState)
        restore(savedInstanceState)
    }

    private fun restore(savedInstanceState: Bundle) {
        isUnlocked = savedInstanceState.getBoolean(KEY_IS_UNLOCKED)
        unlockUntil = savedInstanceState.getLong(KEY_UNLOCK_UNTIL)
        activeListId = if (savedInstanceState.getByte(KEY_ACTIVE_LIST_IS_DUMMY).toInt() != 0)
            null else savedInstanceState.getInt(KEY_ACTIVE_LIST_ID)
    }

    private fun authAndLoadTodoData() {
        if (PinUtil.hasPin(this) && !isUnlocked && (unlockUntil == -1L || System.currentTimeMillis() > unlockUntil)) {
            clearTodoData()
            isUnlocked = false
            unlockUntil = -1L
            val dialog = PinDialog(this, true)
            dialog.setDialogCallback(object : PinCallback {
                override fun accepted() {
                    isUnlocked = true
                    unlockUntil = System.currentTimeMillis() + UNLOCK_PERIOD
                    loadTodoData()
                }

                override fun declined() {
                    finishAffinity()
                }

                override fun resetApp() {
                    PreferenceManager.getDefaultSharedPreferences(this@MainActivity).edit {
                        clear()
                    }
                    model.deleteAllData { _ ->
                        dialog.dismiss()
                        val intent = Intent(this@MainActivity, MainActivity::class.java)
                        startActivity(intent)
                    }
                }
            })
            dialog.show()
        } else {
            loadTodoData()
        }
    }

    override fun onPreferenceChange(sharedPreferences: SharedPreferences, key: String?) {
        when (key) {
            PreferenceMgr.P_LIST_QUICK_ACCESS.name -> {
                // Ensure that quick access for To-Do lists gets shown or hidden when setting changes.
                addTodoListsToView()
            }

            PreferenceMgr.P_CONTENT_HOME.name -> {
                val btnMenuHome = navigationView.menu.findItem(R.id.menu_home)
                if (PreferenceMgr.getContentHome(this) == ContentHome.ALL_TASKS) {
                    btnMenuHome.setTitle(R.string.all_tasks)
                } else {
                    btnMenuHome.setTitle(R.string.tasks)
                }
                showTasksOfListOrAllTasks(activeListId)
                addTodoListsToView()
            }
        }
    }

    private fun loadTodoData() {
        var isTodoDataLoadedByExtras = false
        val extras = intent.extras
        if (extras != null) {
            isTodoDataLoadedByExtras = processExtras(extras)
        }

        // Load data only if it is not already loaded. This is faster and avoids flickering.
        if (!isTodoDataLoaded && !isTodoDataLoadedByExtras) {
            showTasksOfListOrAllTasks(activeListId)
        }

        isTodoDataLoaded = true
    }

    private fun clearTodoData() {
        Log.d(TAG, "Clearing todo data.")
        if (PreferenceMgr.getContentHome(this) == ContentHome.ALL_TASKS) {
            toolbar.setTitle(R.string.all_tasks)
        } else {
            toolbar.setTitle(R.string.tasks)
        }
        stopTaskMoveMode()
        exLv.setAdapter(ExpandableTodoTaskAdapter(
            this, model, ArrayList(0), false))

        isTodoDataLoaded = false
    }

    private fun processExtras(extras: Bundle): Boolean {
        var todoDataLoaded = false

        // check if app was started by clicking on a reminding notification
        if (extras.containsKey(NotificationMgr.EXTRA_NOTIFICATION_TASK_ID)) {
            todoDataLoaded = true
            val notificationTaskId = extras.getInt(NotificationMgr.EXTRA_NOTIFICATION_TASK_ID)
            // Remove entry to avoid to process it more than once. Sometimes extras get processed more than once.
            extras.remove(NotificationMgr.EXTRA_NOTIFICATION_TASK_ID)
            model.getTaskById(notificationTaskId) { dueTask ->
                var listId: Int? = null
                if (null != dueTask) {
                    listId = dueTask.getListId()
                    Log.d(TAG, "Reminding notification started MainActivity for task $dueTask and its list $listId.")
                } else {
                    Log.w(TAG, "Task with ID $notificationTaskId not found after click on reminding notification.")
                }
                showTasksOfListOrAllTasks(listId)
            }
        }

        val listIdFromWidget = extras.getString(TodoListWidget.EXTRA_TODO_WIDGET_LIST_ID, null)
        if (null != listIdFromWidget) {
            // Remove entry to avoid to process it more than once. Sometimes extras get processed more than once.
            extras.remove(TodoListWidget.EXTRA_TODO_WIDGET_LIST_ID)
            todoDataLoaded = true
            Log.d(TAG, "Widget started MainActivity to show tasks of list $listIdFromWidget.")
            val listId = if (listIdFromWidget != "null") listIdFromWidget.toInt() else null
            showTasksOfListOrAllTasks(listId)
        }

        return todoDataLoaded
    }

    override fun onPause() {
        Log.d(TAG, "onPause()")
        super.onPause()
        stopTaskMoveMode()

        if (PinUtil.hasPin(this)) {
            // Clear task list view so that tasks are not visible before the right pin was entered.
            clearTodoData()
        }
    }

    override fun onNewIntent(newIntent: Intent?) {
        Log.d(TAG, "onNewIntent() action: ${newIntent?.action}, extras: ${Helper.bundleToString(newIntent?.extras)}")
        super.onNewIntent(newIntent)
        // Store intent to process it via onResume() and authAndLoadTodoData().
        intent = newIntent
    }

    override fun onResume() {
        Log.d(TAG, "onResume() action: ${intent?.action}, extras: ${Helper.bundleToString(intent?.extras)}")
        super.onResume()

        // Check if Pomodoro is installed
        pomodoroInstalled = checkIfPomodoroInstalled()

        // isUnlocked might be false when returning from another activity. See onUserLeaveHint().
        // Set to true if the unlock period was not expired:
        if (!isUnlocked && unlockUntil != -1L && System.currentTimeMillis() <= unlockUntil) {
            isUnlocked = true
        }
        unlockUntil = -1L

        authAndLoadTodoData()
    }

    override fun onStop() {
        Log.d(TAG, "onStop()")
        // Call order if API level < 28: 1. onSaveInstanceState(), 2. onStop()
        // Beginning with API level 28 this call order was reversed.
        // To not reset the flag before saving it, 'isUnlocked = false' gets done at the end of onSaveInstanceState()
        // for all API levels. Here too, if API level is < 28 (to keep old behavior (don't know if necessary)).
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) {
            isUnlocked = false
        }
        super.onStop()
    }

    override fun onDestroy() {
        Log.d(TAG, "onDestroy()")
        super.onDestroy()
        PreferenceObserver.unregisterPreferenceChangeListener(this)
        Model.unregisterModelObserver(this)
    }

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menuInflater.inflate(R.menu.main, menu)
        menuInflater.inflate(R.menu.search, menu)
        menuInflater.inflate(R.menu.add_list, menu)
        val searchItem = menu.findItem(R.id.ac_search)
        val searchView = searchItem.actionView as SearchView
        searchView.setOnQueryTextListener(object : SearchView.OnQueryTextListener {
            override fun onQueryTextSubmit(query: String): Boolean {
                collapseAll()
                val tempExpTodoTaskAdapter = expandableTodoTaskAdapter
                if (null != tempExpTodoTaskAdapter) {
                    tempExpTodoTaskAdapter.taskFilterSorter.queryString = query
                    tempExpTodoTaskAdapter.notifyDataSetChanged()
                }
                return false
            }

            override fun onQueryTextChange(query: String): Boolean {
                collapseAll()
                val tempExpTodoTaskAdapter = expandableTodoTaskAdapter
                if (null != tempExpTodoTaskAdapter) {
                    tempExpTodoTaskAdapter.taskFilterSorter.queryString = query
                    tempExpTodoTaskAdapter.notifyDataSetChanged()
                }
                return false
            }
        })
        var item: MenuItem
        val taskFilterString = mPref.getString(PreferenceMgr.P_TASK_FILTER.name, null)
        val taskFilter = TaskFilter.fromString(taskFilterString)
        item = when (taskFilter) {
            TaskFilter.ALL_TASKS -> menu.findItem(R.id.ac_show_all_tasks)
            TaskFilter.OPEN_TASKS -> menu.findItem(R.id.ac_show_open_tasks)
            TaskFilter.COMPLETED_TASKS -> menu.findItem(R.id.ac_show_completed_tasks)
        }
        item.isChecked = true
        item = menu.findItem(R.id.ac_group_by_prio)
        item.isChecked = mPref.getBoolean(PreferenceMgr.P_GROUP_BY_PRIORITY.name, false)
        item = menu.findItem(R.id.ac_sort_by_deadline)
        item.isChecked = mPref.getBoolean(PreferenceMgr.P_SORT_BY_DEADLINE.name, false)
        item = menu.findItem(R.id.ac_sort_by_name_asc)
        item.isChecked = mPref.getBoolean(PreferenceMgr.P_SORT_BY_NAME_ASC.name, false)
        return super.onCreateOptionsMenu(menu)
    }

    private fun collapseAll() {
        // collapse all elements on view change.
        // the expandable list view keeps the expanded indices, so other items
        // get expanded, when they get the old expanded index
        val groupCount = expandableTodoTaskAdapter?.groupCount ?: 0
        for (i in 0 until groupCount) {
            exLv.collapseGroup(i)
        }
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        collapseAll()
        val expTaskAdapter = expandableTodoTaskAdapter ?: return super.onOptionsItemSelected(item)
        when (item.itemId) {
            R.id.ac_add -> {
                startAddListDialog()
            }

            R.id.ac_show_all_tasks -> {
                item.isChecked = true
                expTaskAdapter.taskFilterSorter.taskFilter = TaskFilter.ALL_TASKS
                expTaskAdapter.notifyDataSetChanged()
                mPref.edit { putString(PreferenceMgr.P_TASK_FILTER.name,
                    expTaskAdapter.taskFilterSorter.taskFilter.name) }
                return true
            }

            R.id.ac_show_open_tasks -> {
                item.isChecked = true
                expTaskAdapter.taskFilterSorter.taskFilter = TaskFilter.OPEN_TASKS
                expTaskAdapter.notifyDataSetChanged()
                mPref.edit { putString(PreferenceMgr.P_TASK_FILTER.name,
                    expTaskAdapter.taskFilterSorter.taskFilter.name) }
                return true
            }

            R.id.ac_show_completed_tasks -> {
                item.isChecked = true
                expTaskAdapter.taskFilterSorter.taskFilter = TaskFilter.COMPLETED_TASKS
                expTaskAdapter.notifyDataSetChanged()
                mPref.edit { putString(PreferenceMgr.P_TASK_FILTER.name,
                    expTaskAdapter.taskFilterSorter.taskFilter.name) }
                return true
            }

            R.id.ac_group_by_prio -> {
                item.isChecked = !item.isChecked
                expTaskAdapter.taskFilterSorter.isGroupingByPriority = item.isChecked
                mPref.edit { putBoolean(PreferenceMgr.P_GROUP_BY_PRIORITY.name, item.isChecked) }
            }

            R.id.ac_sort_by_deadline -> {
                item.isChecked = !item.isChecked
                expTaskAdapter.taskFilterSorter.isSortingByDeadline = item.isChecked
                mPref.edit { putBoolean(PreferenceMgr.P_SORT_BY_DEADLINE.name, item.isChecked) }
            }

            R.id.ac_sort_by_name_asc -> {
                item.isChecked = !item.isChecked
                expTaskAdapter.taskFilterSorter.isSortingByNameAsc = item.isChecked
                mPref.edit{ putBoolean(PreferenceMgr.P_SORT_BY_NAME_ASC.name, item.isChecked) }
            }

            else -> return super.onOptionsItemSelected(item)
        }
        expTaskAdapter.notifyDataSetChanged()
        return true
    }

    private fun uncheckNavigationEntries() {
        // uncheck all navigation entries
        val size = navigationView.menu.size
        for (i in 0 until size) {
            navigationView.menu[i].isChecked = false
        }
    }

    override fun onNavigationItemSelected(item: MenuItem): Boolean {
        // Handle navigation view item clicks here.
        when (item.itemId) {
            R.id.menu_home -> {
                showAllTasks()
            }
            R.id.menu_calendar_view -> {
                uncheckNavigationEntries()
                val intent = Intent(this, CalendarActivity::class.java)
                unlockUntil = System.currentTimeMillis() + UNLOCK_PERIOD
                startActivity(intent)
            }
            R.id.nav_recycle_bin -> {
                uncheckNavigationEntries()
                val intent = Intent(this, RecyclerActivity::class.java)
                unlockUntil = System.currentTimeMillis() + UNLOCK_PERIOD
                startActivity(intent)
            }
            R.id.nav_settings -> {
                uncheckNavigationEntries()
                val intent = Intent(this, SettingsActivity::class.java)
                unlockUntil = System.currentTimeMillis() + UNLOCK_PERIOD
                startActivity(intent)
            }
            R.id.nav_share -> {
                shareAllTasks()
            }
            R.id.nav_export -> {
                initiateTaskExport()
            }
            R.id.nav_import -> {
                val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE)
                    type = "text/comma-separated-values"
                }
                MaterialAlertDialogBuilder(this).apply {
                    setTitle(R.string.import_question_title)
                    setMessage(R.string.import_question_text)
                    setPositiveButton(R.string.delete_existing_data) { _, _ ->
                        deleteAllDataBeforeImport = true
                        importTasksLauncher.launch(intent)
                    }
                    setNegativeButton(R.string.keep_existing_data) { _, _ ->
                        deleteAllDataBeforeImport = false
                        importTasksLauncher.launch(intent)
                    }
                    setNeutralButton(R.string.cancel) { _, _ ->
                    }
                    show()
                }
            }
            R.id.nav_tutorial -> {
                uncheckNavigationEntries()
                val intent = Intent(this, TutorialActivity::class.java)
                unlockUntil = System.currentTimeMillis() + UNLOCK_PERIOD
                startActivity(intent)
            }
            R.id.nav_help -> {
                uncheckNavigationEntries()
                val intent = Intent(this, HelpActivity::class.java)
                unlockUntil = System.currentTimeMillis() + UNLOCK_PERIOD
                startActivity(intent)
            }
            R.id.nav_about -> {
                uncheckNavigationEntries()
                val intent = Intent(this, AboutActivity::class.java)
                unlockUntil = System.currentTimeMillis() + UNLOCK_PERIOD
                startActivity(intent)
            }
            else -> {
                if (item.groupId == R.id.menu_group_todo_lists) {
                    showTasksOfList(item.itemId)
                } else {
                    Log.e(TAG, "Unknown item with group id ${item.groupId} and id ${item.itemId}.")
                }
            }
        }
        drawer.closeDrawer(GravityCompat.START)
        return true
    }

    override fun onTodoDataChangedViaAppUI(context: Context, changedLists: Int, changedTasks: Int, changedSubtasks: Int) {
        if (lifecycle.currentState != Lifecycle.State.RESUMED) {
            Log.i(TAG, "Todo data was changed via app UI while this activity isn't visible. Discarding todo data.")
            isTodoDataLoaded = false
        }
    }

    override fun onTodoDataChangedOutsideAppUI(context: Context, changedLists: Int, changedTasks: Int, changedSubtasks: Int) {
        if (lifecycle.currentState != Lifecycle.State.RESUMED) {
            Log.i(TAG, "Todo data changed from outside while this activity isn't visible. Discarding todo data.")
            isTodoDataLoaded = false
        } else {
            Log.i(TAG, "Todo data changed from outside while this activity is visible. Refreshing task list view.")
            showTasksOfListOrAllTasks(activeListId)
        }
    }

    override fun onUserLeaveHint() {
        // prevents unlocking the app by rotating while the app is inactive and then returning
        isUnlocked = false
    }

    private fun addTodoListsToView() {
        model.getAllToDoListNames { allTodoListNames ->
            // Prepare navigation-drawer for To-Do lists
            val navMenu = navigationView.menu
            for (i in 0 until navigationView.menu.size) {
                val item = navigationView.menu[i]
                if (item.groupId == R.id.menu_group_todo_lists) {
                    // Workaround for the issue that when the user deletes the last list, its action
                    // view 'jumps' to the next menu item, which is the settings menu item:
                    // Setting the action view to invisible before the menu items gets removed.
                    // It will 'jump' anyway but will be invisible...
                    item.actionView?.visibility = View.GONE
                }
            }
            navMenu.removeGroup(R.id.menu_group_todo_lists)
            // Prepare quick access for To-Do lists
            listQuickAccess.removeAllViews()
            // Show quick access only if there are lists and the feature is activated.
            val isListQuickAccess = allTodoListNames.isNotEmpty()
                    && mPref.getBoolean(PreferenceMgr.P_LIST_QUICK_ACCESS.name, true)
            if (isListQuickAccess) {
                val button = Button(listQuickAccessButtonTheme)
                if (PreferenceMgr.getContentHome(this) == ContentHome.ALL_TASKS) {
                    button.text = getString(R.string.all_tasks)
                } else {
                    button.text = getString(R.string.tasks)
                }
                button.setOnClickListener {
                    showAllTasks()
                }
                listQuickAccess.addView(button)
                listQuickAccess.visibility = View.VISIBLE
            } else {
                listQuickAccess.visibility = View.INVISIBLE
            }
            for (entry in allTodoListNames.entries) {
                // Adds To-Do lists to the navigation-drawer
                val item = navMenu.add(R.id.menu_group_todo_lists, entry.key, 1, entry.value)
                item.isCheckable = true
                item.setIcon(R.drawable.ic_label_black_24dp)
                item.setActionView(R.layout.nav_action_view)
                val actionButton: ImageButton = item.actionView!!.findViewById(R.id.action_button)
                actionButton.tag = entry.key
                actionButton.setOnClickListener {
                    registerForContextMenu(actionButton)
                    openContextMenu(actionButton)
                    unregisterForContextMenu(actionButton)
                }
                if (isListQuickAccess) {
                    // Adds To-Do lists to the quick access
                    val button = Button(listQuickAccessButtonTheme)
                    button.id = entry.key
                    button.text = entry.value
                    button.setOnClickListener { buttonView ->
                        showTasksOfList(buttonView.id)
                    }
                    listQuickAccess.addView(button)
                }
            }
        }
    }

    // Method to add a new To do-List
    private fun startAddListDialog() {
        val pl = ProcessTodoListDialog(this)
        pl.setDialogCallback { todoList ->
            model.saveTodoListInDb(todoList) {
                showHints()
                addTodoListsToView()
                Log.i(TAG, "List '${todoList.getName()}' with ID ${todoList.getId()} added.")
            }
        }
        pl.show()
    }

    // Method to change an existing To do-List
    private fun startEditListDialog() {
        model.getToDoListById(selectedTodoListId) { existingTodoList ->
            if (null == existingTodoList) {
                Log.e(TAG, "Todo list with ID $selectedTodoListId not found.")
                return@getToDoListById
            }
            val pl = ProcessTodoListDialog(this, existingTodoList)
            pl.setDialogCallback { todoList ->
                todoList.setChanged()
                model.saveTodoListInDb(todoList) { counter ->
                    showHints()
                    addTodoListsToView()
                    expandableTodoTaskAdapter?.notifyDataSetChanged()
                    if (activeListId == todoList.getId()) {
                        // In case of changed list name:
                        toolbar.setTitle(todoList.getName())
                    }
                    if (counter > 0) {
                        Log.i(TAG, "List '${todoList.getName()}' with ID ${todoList.getId()} changed.")
                    } else {
                        Log.e(TAG, "Failed to save list with ID ${todoList.getId()}.")
                    }
                }
            }
            pl.show()
        }
    }

    // Method to duplicate an To do-List
    private fun startDuplicateListDialog() {
        model.getToDoListById(selectedTodoListId) { existingTodoList ->
            if (null == existingTodoList) {
                Log.e(TAG, "Todo list with ID $selectedTodoListId not found.")
                return@getToDoListById
            }
            val pl = DuplicateTodoListDialog(this, existingTodoList)
            pl.setDialogCallback { newTodoList ->
                model.saveTodoListAndTasksAndSubtasksInDb(newTodoList) { counter ->
                    if (counter.first == 1) {
                        showHints()
                        addTodoListsToView()
                        showTasksOfListOrAllTasks(newTodoList.getId())
                        Log.i(TAG, "Duplicated list '${existingTodoList.getName()}' to '${newTodoList.getName()}': "
                            + "ID ${newTodoList.getId()}, tasks ${counter.second}, subtasks ${counter.third}")
                    } else {
                        Log.e(TAG, "Failed to save duplicated list.")
                    }
                }
            }
            pl.show()
        }
    }

    // Method starting tutorial
    private fun startTut() {
        val intent = Intent(this@MainActivity, TutorialActivity::class.java)
        intent.flags = Intent.FLAG_ACTIVITY_CLEAR_TOP
        startActivity(intent)
    }

    private fun showTasksOfListOrAllTasks(listId: Int? = null) {
        if (null != listId) {
            showTasksOfList(listId)
        } else {
            showAllTasks()
        }
    }

    private fun showAllTasks() {
        activeListId = null
        uncheckNavigationEntries()
        val homeMenuEntry = navigationView.menu[0]
        homeMenuEntry.isCheckable = true
        homeMenuEntry.isChecked = true
        if (PreferenceMgr.getContentHome(this) == ContentHome.ALL_TASKS) {
            toolbar.setTitle(R.string.all_tasks)
            model.getAllToDoTasks { todoTasks ->
                createExpandableTodoTaskAdapter(todoTasks, true)
                showHints()
            }
        } else {
            toolbar.setTitle(R.string.tasks)
            model.getAllToDoTasksNotInList { todoTasks ->
                createExpandableTodoTaskAdapter(todoTasks, true)
                showHints()
            }
        }
    }

    private fun showTasksOfList(listId: Int) {
        activeListId = listId
        for (i in 0 until navigationView.menu.size) {
            val item = navigationView.menu[i]
            item.isChecked = item.groupId == R.id.menu_group_todo_lists && item.itemId == listId
        }
        model.getToDoListById(listId) { todoList ->
            if (null != todoList) {
                toolbar.setTitle(todoList.getName())
                createExpandableTodoTaskAdapter(todoList.getTasks(), false)
            } else {
                Log.e(TAG, "Todo list with id $listId not found. Showing all tasks instead.")
                showAllTasks()
            }
        }
    }

    private fun stopTaskMoveMode() {
        taskMoveMode?.stop()
        taskMoveMode = null
    }

    private fun createExpandableTodoTaskAdapter(todoTasks: MutableList<TodoTask>, showListNames: Boolean) {
        stopTaskMoveMode()
        val expTaskAdapter = ExpandableTodoTaskAdapter(this, model, todoTasks, showListNames)
        val moveMode = TaskMoveMode(exLv, moveOverlayContainer, expTaskAdapter)
        taskMoveMode = moveMode
        expTaskAdapter.setOnMoveTaskClickListener { todoTask: TodoTask, groupPosition: Int ->
            moveMode.toggle(todoTask, groupPosition)
        }
        if (mPref.getBoolean(PreferenceMgr.P_EXPAND_TASKS_WITH_SUBTASKS.name, false)) {
            expTaskAdapter.setOnDataInitiallyLoadedListener{ groupCount: Int ->
                for (groupPos in 0 ..< groupCount) {
                    val subtasksCount = expTaskAdapter.getTaskByPosition(groupPos)?.getSubtasks()?.size ?: 0
                    if (subtasksCount > 0) {
                        exLv.expandGroup(groupPos, false)
                    }
                }
            }
        }
        expTaskAdapter.setOnTasksSwappedListener { groupPositionA: Int, groupPositionB: Int ->
            val isGroupAExpanded = exLv.isGroupExpanded(groupPositionA)
            val isGroupBExpanded = exLv.isGroupExpanded(groupPositionB)
            if (isGroupAExpanded != isGroupBExpanded) {
                if (isGroupAExpanded) {
                    exLv.collapseGroup(groupPositionA)
                    exLv.expandGroup(groupPositionB, false)
                } else {
                    exLv.expandGroup(groupPositionA, false)
                    exLv.collapseGroup(groupPositionB)
                }
            }
        }
        expTaskAdapter.setOnTaskMenuClickListener { todoTask: TodoTask ->
            contextMenuTodoTask = todoTask
            contextMenuTodoSubtask = null
            registerForContextMenu(exLv)
            exLv.isLongClickable = false
            openContextMenu(exLv)
        }
        expTaskAdapter.setOnSubtaskMenuClickListener { todoTask: TodoTask, todoSubtask: TodoSubtask ->
            contextMenuTodoTask = todoTask
            contextMenuTodoSubtask = todoSubtask
            registerForContextMenu(exLv)
            exLv.isLongClickable = false
            openContextMenu(exLv)
        }
        expandableTodoTaskAdapter = expTaskAdapter
        exLv.setAdapter(expTaskAdapter)
        exLv.emptyView = emptyView
    }

    override fun onCreateContextMenu(menu: ContextMenu, v: View, menuInfo: ContextMenuInfo?) {
        // Check for to-do tasks in expandable list view.
        if (v is ExpandableListView) {
            val menuHeader = Helper.getMenuHeader(layoutInflater, v, R.string.select_option)
            menu.setHeaderView(menuHeader)
            val workItemId: Int = if (null == contextMenuTodoSubtask) {
                // context menu for task
                menuInflater.inflate(R.menu.todo_task_context, menu)
                R.id.work_task
            } else {
                // context menu for subtask
                menuInflater.inflate(R.menu.todo_subtask_context, menu)
                R.id.work_subtask
            }
            if (pomodoroInstalled) {
                menu.findItem(workItemId).isVisible = true
            }
        } else if (v.tag == ACT_BTN_HOME) {
            val menuHeader = Helper.getMenuHeader(layoutInflater, v.rootView, R.string.select_option)
            menu.setHeaderView(menuHeader)
            menuInflater.inflate(R.menu.all_tasks_context, menu)
        // Check for to-do lists in main menu.
        } else if (v.tag is Int) {
            selectedTodoListId = v.tag as Int
            val menuHeader = Helper.getMenuHeader(layoutInflater, v.rootView, R.string.select_option)
            menu.setHeaderView(menuHeader)
            menuInflater.inflate(R.menu.todo_list_context, menu)
        } else {
            Log.w(TAG, "Unhandled context menu owner: ${v.javaClass.simpleName}")
        }
    }

    override fun onContextItemSelected(item: MenuItem): Boolean {
        when (item.itemId) {
            R.id.remove_all_done_tasks -> {
                MaterialAlertDialogBuilder(this).apply {
                    setMessage(R.string.alert_done_tasks_remove)
                    setCancelable(true)
                    setPositiveButton(R.string.yes) { _, _ ->
                        model.setAllDoneTasksInRecycleBin { counters ->
                            val msg = getString(R.string.tasks_removed, counters.first, counters.second)
                            Toast.makeText(baseContext, msg, Toast.LENGTH_SHORT).show()
                            if (counters.first > 0) {
                                showTasksOfListOrAllTasks(activeListId)
                            }
                        }
                    }
                    setNegativeButton(R.string.cancel) { dialog, _ ->
                        dialog.cancel()
                    }
                    show()
                }
            }

            R.id.move_up_list -> {
                moveList(true)
            }

            R.id.move_down_list -> {
                moveList(false)
            }

            R.id.edit_list -> {
                startEditListDialog()
            }

            R.id.duplicate_list -> {
                startDuplicateListDialog()
            }

            R.id.share_list -> {
                shareList()
            }

            R.id.export_list -> {
                initiateTaskExport(selectedTodoListId)
            }

            R.id.delete_list -> {
                deleteList()
            }

            R.id.edit_task -> {
                val todoTask = contextMenuTodoTask
                if (null != todoTask) {
                    val editTaskDialog = ProcessTodoTaskDialog(this, todoTask)
                    editTaskDialog.setDialogCallback { changedTodoTask: TodoTask ->
                        model.saveTodoTaskInDb(changedTodoTask) { _ ->
                            expandableTodoTaskAdapter?.notifyDataSetChanged()
                            showTasksOfListOrAllTasks(activeListId)
                        }
                    }
                    editTaskDialog.show()
                }
            }

            R.id.share_task -> {
                val todoTask = contextMenuTodoTask
                if (null != todoTask) {
                    shareTask(todoTask)
                }
            }

            R.id.remove_task -> {
                val todoTask = contextMenuTodoTask
                if (null != todoTask) {
                    val snackBar = Snackbar.make(fabNewTodoTask, R.string.task_removed, Snackbar.LENGTH_LONG)
                    snackBar.setAction(R.string.snack_undo) {
                        model.setTaskAndSubtasksInRecycleBin(todoTask, false) { counter ->
                            if (counter.first > 0) {
                                showTasksOfListOrAllTasks(activeListId)
                                showHints()
                            } else {
                                Log.e(TAG, "Task was not restored from recycle bin.")
                            }
                        }
                    }
                    model.setTaskAndSubtasksInRecycleBin(todoTask, true) { counter ->
                        if (counter.first > 0) {
                            AlarmMgr.cancelAlarmForTask(this, todoTask.getId())
                            showTasksOfListOrAllTasks(activeListId)
                            showHints()
                            snackBar.show()
                        } else {
                            Log.e(TAG, "Task was not moved to recycle bin.")
                        }
                    }
                }
            }

            R.id.work_task -> {
                val todoTask = contextMenuTodoTask
                if (null != todoTask) {
                    Log.i(TAG, "START TASK")
                    sendToPomodoro(todoTask)
                }
            }

            R.id.edit_subtask -> {
                val todoSubtask = contextMenuTodoSubtask
                if (null != todoSubtask) {
                    val dialog = ProcessTodoSubtaskDialog(this, todoSubtask)
                    dialog.setDialogCallback { todoSubtask2: TodoSubtask? ->
                        model.saveTodoSubtaskInDb(todoSubtask2!!) { _ ->
                            expandableTodoTaskAdapter?.notifyDataSetChanged()
                            Log.i(TAG, "Subtask altered")
                        }
                    }
                    dialog.show()
                }
            }

            R.id.delete_subtask -> {
                val todoTask = contextMenuTodoTask
                val todoSubtask = contextMenuTodoSubtask
                if (null != todoTask && null != todoSubtask) {
                    model.deleteTodoSubtask(todoSubtask) { counter ->
                        todoTask.getSubtasks().remove(todoSubtask)
                        if (counter > 0) {
                            Toast.makeText(baseContext, getString(R.string.subtask_removed), Toast.LENGTH_SHORT).show()
                        } else {
                            Log.d(TAG, "Subtask was not removed from the database. Maybe it was not added beforehand (then this is no error)?")
                        }
                        expandableTodoTaskAdapter?.notifyDataSetChanged()
                    }
                }
            }

            R.id.work_subtask -> {
                val todoSubtask = contextMenuTodoSubtask
                if (null != todoSubtask) {
                    Log.i(TAG, "START SUBTASK")
                    sendToPomodoro(todoSubtask)
                }
            }

            else -> Log.e(TAG, "Unhandled context menu item ID: ${item.itemId}")
        }
        return super.onContextItemSelected(item)
    }

    private fun moveList(moveUp: Boolean) {
        model.getAllToDoListIds { allTodoListIds ->
            if (allTodoListIds.size < 2) {
                return@getAllToDoListIds
            }
            val oldIndex = allTodoListIds.indexOf(selectedTodoListId)
            if (oldIndex < 0) {
                Log.e(TAG, "Selected todo list ID $selectedTodoListId not found in list IDs: $allTodoListIds.")
                return@getAllToDoListIds
            }
            val newIndex = oldIndex + if (moveUp) -1 else 1
            if (newIndex < 0) {
                // Shift all one up.
                val lastIndex = allTodoListIds.size - 1
                for (index in lastIndex - 1 downTo 0) {
                    swapListIds(allTodoListIds, lastIndex, index)
                }
            } else if (newIndex >= allTodoListIds.size) {
                // Shift all one down.
                for (index in 1..<allTodoListIds.size) {
                    swapListIds(allTodoListIds, 0, index)
                }
            } else {
                swapListIds(allTodoListIds, oldIndex, newIndex)
            }
            // Save changes
            model.saveTodoListsSortOrderInDb(allTodoListIds) {
                // Notify view
                addTodoListsToView()
            }
        }
    }

    private fun swapListIds(listIds: MutableList<Int>, indexA: Int, indexB: Int) {
        val listIdA = listIds[indexA]
        listIds[indexA] = listIds[indexB]
        listIds[indexB] = listIdA
    }

    private fun shareList() {
        model.getToDoListById(selectedTodoListId) { todoList ->
            if (null == todoList) {
                Log.e(TAG, "Todo list with ID $selectedTodoListId not found.")
                return@getToDoListById
            }
            // Apply current filtering and sorting settings to shared tasks.
            val taskFilterSorter = TaskFilterSorter(this)
            val fiSoTasks = taskFilterSorter.filterAndSortTasks(todoList.getTasks())
            val text = StringWriter()
            val builder = MarkdownBuilder(text, getString(R.string.deadline))
            builder.addList(todoList.getName(), fiSoTasks)
            shareMarkdownText(text.toString())
        }
    }

    private fun deleteList() {
        model.getToDoListById(selectedTodoListId) { todoList ->
            if (null == todoList) {
                Log.e(TAG, "Todo list with ID $selectedTodoListId not found.")
                return@getToDoListById
            }
            MaterialAlertDialogBuilder(this).apply {
                setMessage(R.string.alert_list_delete)
                setCancelable(true)
                setPositiveButton(R.string.yes) { dialog, _ ->
                    model.deleteTodoList(todoList.getId()) { counter ->
                        if (counter.first > 0) {
                            Log.i(TAG, "List '${todoList.getName()}' with ID ${todoList.getId()} deleted.")
                            val text = getString(R.string.delete_list_feedback, todoList.getName())
                            Toast.makeText(baseContext, text, Toast.LENGTH_SHORT).show()
                        } else {
                            Log.e(TAG, "Failed to delete list with ID ${todoList.getId()}.")
                        }
                        showHints()
                        addTodoListsToView()
                        if (activeListId == todoList.getId()) {
                            // Currently active list was deleted
                            activeListId = null
                        }
                        showTasksOfListOrAllTasks(activeListId)
                        dialog.cancel()
                    }
                }
                setNegativeButton(R.string.cancel) { dialog, _ ->
                    dialog.cancel()
                }
                show()
            }
        }
    }

    private fun shareTask(todoTask: TodoTask) {
        val text = StringWriter()
        val builder = MarkdownBuilder(text, getString(R.string.deadline))
        builder.addTask(todoTask)
        shareMarkdownText(text.toString())
    }

    private fun shareAllTasks() {
        model.getAllToDoTasks { todoTasks ->
            // Apply current filtering and sorting settings to shared tasks.
            val taskFilterSorter = TaskFilterSorter(this)
            val fiSoTasks = taskFilterSorter.filterAndSortTasks(todoTasks)
            val text = StringWriter()
            val builder = MarkdownBuilder(text, getString(R.string.deadline))
            for (todoTask in fiSoTasks) {
                builder.addTask(todoTask)
            }
            shareMarkdownText(text.toString())
        }
    }

    private fun shareMarkdownText(text: String) {
        val intent = Intent().apply {
            action = Intent.ACTION_SEND
            putExtra(Intent.EXTRA_TEXT, text)
            type = "text/markdown"
        }

        val shareIntent = Intent.createChooser(intent, null)
        startActivity(shareIntent)
    }

    private fun initiateTaskExport(listId: Int? = null) {
        exportListId = listId
        val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "text/comma-separated-values"
            putExtra(Intent.EXTRA_TITLE, if (null == listId) "ToDo Data.csv" else "ToDo List.csv")
        }
        exportTasksLauncher.launch(intent)
    }

    private fun doExport(uri: Uri) {
        Log.i(TAG, "CSV export to $uri starts. List ID: $exportListId.")
        val prefs: SharedPreferences = PreferenceManager.getDefaultSharedPreferences(this)
        val hasAutoProgress = prefs.getBoolean(PreferenceMgr.P_IS_AUTO_PROGRESS.name, false)
        model.exportCSVData(exportListId, hasAutoProgress, uri) { errorMessage ->
            val id = if (null == errorMessage) {
                R.string.export_succeeded
            } else {
                Log.e(TAG, "CSV export failed: $errorMessage")
                R.string.export_failed
            }
            Toast.makeText(baseContext, getString(id), Toast.LENGTH_SHORT).show()
        }
    }

    private fun doImport(uri: Uri) {
        Log.i(TAG, "CSV import from $uri starts. Delete existing data: $deleteAllDataBeforeImport")
        model.importCSVData(deleteAllDataBeforeImport, uri, Timestamp.createCurrent()) { errorMessage ->
            addTodoListsToView()
            showAllTasks()
            showHints()

            if (null == errorMessage) {
                Toast.makeText(baseContext, getString(R.string.import_succeeded), Toast.LENGTH_SHORT).show()
            } else {
                Log.e(TAG, "CSV import failed: $errorMessage")
                MaterialAlertDialogBuilder(this).apply {
                    setTitle(R.string.import_failed)
                    setMessage(errorMessage)
                    setPositiveButton(R.string.ok) { _, _ -> }
                    show()
                }
            }
        }
    }

    private fun sendToPomodoro(task: TodoTask) {
        val pomodoro = Intent(POMODORO_ACTION)
        pomodoro.putExtra("todo_id", task.getId())
            .putExtra("todo_name", task.getName())
            .putExtra("todo_description", task.getDescription())
            .putExtra("todo_progress", task.getProgress())
        sendToPomodoro(pomodoro)
    }

    private fun sendToPomodoro(subtask: TodoSubtask) {
        val pomodoro = Intent(POMODORO_ACTION)
        pomodoro.putExtra("todo_id", subtask.getId())
            .putExtra("todo_name", subtask.getName())
            .putExtra("todo_description", "")
            .putExtra("todo_progress", -1)
        sendToPomodoro(pomodoro)
    }

    private fun sendToPomodoro(pomodoro: Intent) {
        pomodoro.setPackage("org.secuso.privacyfriendlyproductivitytimer")
                .flags = Intent.FLAG_INCLUDE_STOPPED_PACKAGES
        sendBroadcast(pomodoro, "org.secuso.privacyfriendlytodolist.TODO_PERMISSION")
        finish()
    }

    private fun updateTodoFromPomodoro() {
        val todoRe = Model.createNewTodoTask()
        todoRe.setChangedFromPomodoro()
        //todoRe.setPriority(TodoTask.Priority.HIGH);
        todoRe.setName(intent.getStringExtra("todo_name")!!)
        todoRe.setId(intent.getIntExtra("todo_id", -1))
        todoRe.setProgress(intent.getIntExtra("todo_progress", -1))
        val progress = todoRe.getProgress()
        if (progress == 100) {
            // Set task as done
            todoRe.setDone(true)
        }
        if (progress != -1) {
            // Update the existing entry, if no subtask
            model.saveTodoTaskInDb(todoRe)
        }
    }

    private fun showHints() {
        model.getNumberOfAllListsAndTasks { tuple: Pair<Int, Int> ->
            val numberOfLists = tuple.first
            val numberOfTasksNotInRecycleBin = tuple.second
            val anim: Animation = AlphaAnimation(0.0f, 1.0f)
            if (numberOfLists == 0 && numberOfTasksNotInRecycleBin == 0) {
                initialAlert.visibility = View.VISIBLE
                anim.duration = 1500
                anim.startOffset = 20
                anim.repeatMode = Animation.REVERSE
                anim.repeatCount = Animation.INFINITE
                initialAlert.startAnimation(anim)
            } else  /* if numberOfLists != 0 || numberOfTasksNotInRecycleBin != 0 */ {
                initialAlert.visibility = View.GONE
                initialAlert.clearAnimation()
            }
            if (numberOfTasksNotInRecycleBin == 0) {
                secondAlert.visibility = View.VISIBLE
                anim.duration = 1500
                anim.startOffset = 20
                anim.repeatMode = Animation.REVERSE
                anim.repeatCount = Animation.INFINITE
                secondAlert.startAnimation(anim)
            } else  /* if numberOfTasksNotInRecycleBin != 0 */ {
                secondAlert.visibility = View.GONE
                secondAlert.clearAnimation()
            }
        }
    }

    private fun checkIfPomodoroInstalled(): Boolean {
        return Helper.isPackageAvailable(packageManager, "org.secuso.privacyfriendlyproductivitytimer")
    }

    companion object {
        private val TAG = LogTag.create(this::class.java.declaringClass)
        const val COMMAND = "command"
        //const val COMMAND_RUN_TODO = 2
        const val COMMAND_UPDATE = 3
        const val ACT_BTN_HOME = "ACT_BTN_HOME"

        // Keys
        private const val KEY_IS_UNLOCKED = "restore_is_unlocked_key_with_savedinstancestate"
        private const val KEY_UNLOCK_UNTIL = "restore_unlock_until_key_with_savedinstancestate"
        private const val KEY_ACTIVE_LIST_IS_DUMMY = "KEY_ACTIVE_LIST_IS_DUMMY"
        private const val KEY_ACTIVE_LIST_ID = "KEY_ACTIVE_LIST_ID"
        private const val POMODORO_ACTION = "org.secuso.privacyfriendlytodolist.TODO_ACTION"
        /** keep the app unlocked for 30 seconds after switching to another activity (settings/help/about) */
        private const val UNLOCK_PERIOD: Long = 30000
    }
}
