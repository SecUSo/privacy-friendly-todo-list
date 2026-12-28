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
import android.util.AttributeSet
import android.view.MotionEvent
import android.widget.FrameLayout

/**
 * Container for the overlay of [TaskMoveMode]. It lies on top of the task list.
 *
 * If [touchHandler] is set, all touch events within the container go to it, wherever they start:
 * on the overlay, on a task or on the empty space below the last task. Otherwise the container
 * is transparent for touch events.
 */
class MoveOverlayLayout @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null,
                                                  defStyleAttr: Int = 0) : FrameLayout(context, attrs, defStyleAttr) {

    var touchHandler: ((MotionEvent) -> Unit)? = null

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        return touchHandler != null
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        val handler = touchHandler ?: return false
        handler(event)
        return true
    }
}
