package org.jellyfin.androidtv.ui.browsing

import android.content.Context
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.widget.FrameLayout
import kotlin.math.abs

/**
 * Leanback permits panning on its secondary axis to support TV focus alignment.
 * For touch scrolling, only forward motion on the configured grid axis.
 * A cross-axis swipe cancels the child's pending tap instead of opening a film.
 */
class AxisLockedGridFrame(context: Context, private val horizontal: Boolean) : FrameLayout(context) {
	private val slop = ViewConfiguration.get(context).scaledTouchSlop
	private var downX = 0f
	private var downY = 0f
	private var scrolling = false
	private var cancelled = false

	override fun dispatchTouchEvent(event: MotionEvent): Boolean {
		when (event.actionMasked) {
			MotionEvent.ACTION_DOWN -> {
				downX = event.x
				downY = event.y
				scrolling = false
				cancelled = false
			}
			MotionEvent.ACTION_POINTER_DOWN -> {
				if (!cancelled) cancelChild(event)
				cancelled = true
				return true
			}
			MotionEvent.ACTION_MOVE -> {
				if (cancelled) return true
				if (!scrolling) {
					val primary = abs(if (horizontal) event.x - downX else event.y - downY)
					val secondary = abs(if (horizontal) event.y - downY else event.x - downX)
					if (secondary > slop && secondary > primary) {
						cancelChild(event)
						cancelled = true
						return true
					}
					if (primary > slop) scrolling = true
				}
			}
		}
		if (cancelled) return true
		if (!scrolling) return super.dispatchTouchEvent(event)
		val projected = MotionEvent.obtainNoHistory(event)
		try {
			projected.offsetLocation(
				if (horizontal) 0f else downX - event.x,
				if (horizontal) downY - event.y else 0f,
			)
			return super.dispatchTouchEvent(projected)
		} finally {
			projected.recycle()
		}
	}

	private fun cancelChild(event: MotionEvent) {
		val cancel = MotionEvent.obtain(event)
		try {
			cancel.action = MotionEvent.ACTION_CANCEL
			super.dispatchTouchEvent(cancel)
		} finally {
			cancel.recycle()
		}
	}
}
