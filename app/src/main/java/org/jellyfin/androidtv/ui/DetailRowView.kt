package org.jellyfin.androidtv.ui

import android.content.Context
import android.content.res.Configuration
import android.util.AttributeSet
import android.view.LayoutInflater
import android.view.Gravity
import android.view.View
import android.view.View.OnFocusChangeListener
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.constraintlayout.widget.ConstraintLayout
import androidx.core.view.isVisible
import androidx.core.view.updateLayoutParams
import org.jellyfin.androidtv.util.isHandheldDevice
import org.jellyfin.androidtv.databinding.ViewRowDetailsBinding

class DetailRowView @JvmOverloads constructor(
	context: Context,
	attrs: AttributeSet? = null,
	defStyleAttr: Int = 0,
	defStyleRes: Int = 0,
) : FrameLayout(context, attrs, defStyleAttr, defStyleRes) {
	val binding = ViewRowDetailsBinding.inflate(LayoutInflater.from(context), this, true)

	/**
	 * Keeps track of the last selected button and reselect it when navigating back to the buttons row.
	 */
	private val buttonsHierarchyChangeListener = object : OnHierarchyChangeListener {

		private var lastFocusedButton: View? = null

		private val focusChangeListener = OnFocusChangeListener { view, hasFocus ->
			// Restore last focused button when navigating back to button row
			if (hasFocus && lastFocusedButton != null) {
				lastFocusedButton?.requestFocus()
				lastFocusedButton = null
			}
			view.post {
				// Store last focused button when navigating away from button row
				if (binding.fdButtonRow.focusedChild == null) {
					lastFocusedButton = view
				}
			}
		}

		override fun onChildViewAdded(parent: View?, child: View?) {
			child?.onFocusChangeListener = focusChangeListener
		}

		override fun onChildViewRemoved(parent: View?, child: View?) {
			child?.onFocusChangeListener = null
		}
	}

	private data class OriginalPosition(val view: View, val parent: ViewGroup, val index: Int, val params: ViewGroup.LayoutParams)
	private val originalPositions = mutableListOf<OriginalPosition>()
	private val metadataRows = mutableListOf<Pair<LinearLayout, TextView>>()
	private var handheldLayout: LinearLayout? = null
	private val originalImageMaxHeight = binding.mainImage.maxHeight
	private val originalImageMaxWidth = binding.mainImage.maxWidth

	init {
		if (!context.isHandheldDevice()) binding.fdButtonRow.setOnHierarchyChangeListener(buttonsHierarchyChangeListener)
		binding.mainImage.clipToOutline = true
		updateHandheldLayout()
	}


	/** Film pages: everything directly below each other at the top, without the column with facts on the left. */
	fun showFilmLayout() {
		if (context.isHandheldDevice()) return

		fun View.below(anchor: View?, margin: Int) = updateLayoutParams<ConstraintLayout.LayoutParams> {
			bottomToTop = ConstraintLayout.LayoutParams.UNSET
			if (anchor == null) topToTop = ConstraintLayout.LayoutParams.PARENT_ID
			else topToBottom = anchor.id
			topMargin = dp(margin)
		}
		binding.fdTitle.below(null, 14)
		binding.fdMainInfoRow.below(binding.fdTitle, 6)
		binding.fdGenreRow.below(binding.fdMainInfoRow, 8)
		binding.fdSummaryText.below(binding.fdGenreRow, 6)
		binding.fdButtonRow.below(binding.fdSummaryText, 16)
		listOf(binding.infoTitle1, binding.infoValue1, binding.infoTitle2, binding.infoValue2, binding.infoTitle3, binding.infoValue3)
			.forEach { it.isVisible = false }

		val imageFrame = binding.mainImage.parent as View
		imageFrame.updateLayoutParams<ConstraintLayout.LayoutParams> {
			topToTop = ConstraintLayout.LayoutParams.PARENT_ID
			bottomToBottom = ConstraintLayout.LayoutParams.PARENT_ID
			topMargin = dp(14)
		}
		binding.mainImage.maxHeight = dp(FILM_HEIGHT)
		(imageFrame.parent as ConstraintLayout).apply {
			minHeight = dp(FILM_HEIGHT)
			setPadding(0, 0, 0, dp(12))
		}
		binding.fdButtonRow.showDividers = LinearLayout.SHOW_DIVIDER_MIDDLE
	}

	private companion object {
		private const val FILM_HEIGHT = 200
	}

	private fun dp(value: Int) = (value * resources.displayMetrics.density + .5f).toInt()

	override fun onConfigurationChanged(newConfig: Configuration) {
		super.onConfigurationChanged(newConfig)
		updateHandheldLayout()
	}

	private fun updateHandheldLayout() {
		if (!context.isHandheldDevice()) return
		val config = resources.configuration
		val compact = config.orientation == Configuration.ORIENTATION_PORTRAIT || config.screenWidthDp < 600
		if (compact && handheldLayout == null) buildHandheldLayout()
		else if (!compact && handheldLayout != null) restoreWideLayout()
	}

	// Move the actual bound views, so existing presenter actions and updates are
	// preserved. The original TV hierarchy is reattached in wide landscape.
	private fun buildHandheldLayout() {
		val views = listOf(binding.fdTitle, binding.fdMainInfoRow, binding.fdGenreRow,
			binding.mainImage, binding.fdSummaryText, binding.fdButtonRow,
			binding.infoTitle1, binding.infoValue1, binding.infoTitle2, binding.infoValue2,
			binding.infoTitle3, binding.infoValue3)
		originalPositions.clear()
		views.forEach { view ->
			val parent = view.parent as ViewGroup
			originalPositions.add(OriginalPosition(view, parent, parent.indexOfChild(view), view.layoutParams))
		}
		originalPositions.forEach { it.parent.removeView(it.view) }

		val column = LinearLayout(context).apply {
			orientation = LinearLayout.VERTICAL
			setPadding(dp(14), dp(54), dp(14), dp(12))
		}
		fun add(view: View, top: Int = 0, bottom: Int = 0) {
			column.addView(view, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
				topMargin = dp(top)
				bottomMargin = dp(bottom)
			})
		}
		fun scrollRow(view: LinearLayout, top: Int) {
			val scroll = HorizontalScrollView(context).apply {
				isFillViewport = true
				isHorizontalScrollBarEnabled = false
				addView(view, FrameLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
			}
			add(scroll, top)
		}

		add(binding.fdTitle)
		add(binding.fdMainInfoRow, 4)
		add(binding.fdGenreRow, 4)
		binding.mainImage.maxHeight = dp(100)
		binding.mainImage.maxWidth = dp(240)
		column.addView(binding.mainImage, LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
			topMargin = dp(8)
			bottomMargin = dp(8)
			gravity = Gravity.CENTER_HORIZONTAL
		})
		add(binding.fdSummaryText, 6)
		scrollRow(binding.fdButtonRow, 12)

		fun metadata(label: TextView, value: TextView) {
			val row = LinearLayout(context).apply {
				orientation = LinearLayout.HORIZONTAL
				gravity = Gravity.TOP
			}
			label.textAlignment = View.TEXT_ALIGNMENT_VIEW_START
			value.textAlignment = View.TEXT_ALIGNMENT_VIEW_START
			row.addView(label, LinearLayout.LayoutParams(dp(100), LayoutParams.WRAP_CONTENT))
			row.addView(value, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
			add(row, 5)
			metadataRows.add(row to label)
		}
		metadata(binding.infoTitle1, binding.infoValue1)
		metadata(binding.infoTitle2, binding.infoValue2)
		metadata(binding.infoTitle3, binding.infoValue3)
		binding.root.visibility = View.GONE
		column.isFocusable = false
		addView(column, FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
		handheldLayout = column
		refreshHandheldMetadata()
		requestLayout()
	}

	private fun restoreWideLayout() {
		// Restore siblings in their original order, with their original constraint params.
		originalPositions.forEach { (view, _, _, _) ->
			(view.parent as? ViewGroup)?.removeView(view)
		}
		originalPositions.groupBy { it.parent }.values.forEach { positions ->
			positions.sortedBy { it.index }.forEach {
				it.parent.addView(it.view, it.index.coerceAtMost(it.parent.childCount), it.params)
			}
		}
		handheldLayout?.let(::removeView)
		handheldLayout = null
		originalPositions.clear()
		metadataRows.clear()
		listOf(binding.infoTitle1, binding.infoValue1, binding.infoTitle2, binding.infoValue2,
			binding.infoTitle3, binding.infoValue3).forEach { it.textAlignment = View.TEXT_ALIGNMENT_VIEW_END }
		binding.mainImage.maxHeight = originalImageMaxHeight
		binding.mainImage.maxWidth = originalImageMaxWidth
		binding.root.visibility = View.VISIBLE
		requestLayout()
	}

	fun refreshHandheldMetadata() {
		metadataRows.forEach { (row, label) ->
			row.visibility = if (label.text.isNullOrBlank()) View.GONE else View.VISIBLE
		}
	}
}
