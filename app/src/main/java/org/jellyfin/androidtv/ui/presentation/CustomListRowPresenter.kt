package org.jellyfin.androidtv.ui.presentation

import android.view.View
import android.view.ViewGroup
import org.jellyfin.androidtv.util.isHandheldDevice
import androidx.core.view.isVisible
import androidx.leanback.widget.ListRow
import androidx.leanback.widget.ListRowPresenter
import androidx.leanback.widget.RowPresenter

open class CustomListRowPresenter @JvmOverloads constructor(
	private val topPadding: Int? = null
) : ListRowPresenter() {
	init {
		headerPresenter = CustomRowHeaderPresenter()

		// Both put a clipping layer around each card, which cuts off the shadow of posters
		selectEffectEnabled = false
		enableChildRoundedCorners(false)
	}

	override fun isUsingDefaultShadow() = false

	override fun onSelectLevelChanged(holder: RowPresenter.ViewHolder) = Unit

	override fun onBindRowViewHolder(holder: RowPresenter.ViewHolder, item: Any) {
		super.onBindRowViewHolder(holder, item)

		val view = holder.view.parent as? View
		if (topPadding != null && view != null) view.setPadding(view.paddingLeft, topPadding, view.paddingRight, view.paddingBottom)

		if (holder.view.context.isHandheldDevice() && holder is ViewHolder) {
			val grid = holder.gridView
			grid.setFocusSearchDisabled(true)
			grid.isFocusable = false
			grid.descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
			grid.preserveFocusAfterLayout = false
			val inset = (8 * grid.resources.displayMetrics.density).toInt()
			grid.setPaddingRelative(inset, grid.paddingTop, inset, grid.paddingBottom)
			view?.let { it.setPaddingRelative(0, it.paddingTop, 0, it.paddingBottom) }
			val header = holder.headerViewHolder.view
			header.setPaddingRelative(inset, header.paddingTop, inset, header.paddingBottom)
		}

		// Hide header view when the item doesn't have one
		holder.headerViewHolder.view.isVisible = !(item is ListRow && item.headerItem == null)
	}
}
