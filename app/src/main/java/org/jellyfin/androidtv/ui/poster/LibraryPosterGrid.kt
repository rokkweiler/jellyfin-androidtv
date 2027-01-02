package org.jellyfin.androidtv.ui.poster

import android.content.Context
import android.view.KeyEvent
import android.view.ViewGroup
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ComposeView
import androidx.core.view.doOnAttach
import androidx.leanback.widget.ObjectAdapter
import org.jellyfin.androidtv.constant.ImageType
import org.jellyfin.androidtv.ui.itemhandling.BaseRowItem
import org.jellyfin.androidtv.ui.itemhandling.ItemRowAdapter
import org.jellyfin.androidtv.util.getActivity
import org.jellyfin.androidtv.util.isHandheldDevice
import java.util.function.Consumer

/** Shows the items of an [ItemRowAdapter], which does the loading, filtering and sorting of a library, in a [PosterGrid]. */
class LibraryPosterGrid(
	context: Context,
	private val state: PosterGridState,
	private val layout: PosterGridLayout,
	private val imageType: ImageType,
	private val aspectRatio: Float,
	private val onSelect: Consumer<BaseRowItem>,
	private val onClick: Consumer<BaseRowItem>,
) {
	private var items by mutableStateOf<List<BaseRowItem>>(emptyList())
	private var adapter: ItemRowAdapter? = null
	private val update = Runnable { items = adapter?.filterIsInstance<BaseRowItem>().orEmpty() }
	private val observer = object : ObjectAdapter.DataObserver() {
		override fun onChanged() = scheduleUpdate()
		override fun onItemRangeChanged(positionStart: Int, itemCount: Int) = scheduleUpdate()
		override fun onItemRangeInserted(positionStart: Int, itemCount: Int) = scheduleUpdate()
		override fun onItemRangeRemoved(positionStart: Int, itemCount: Int) = scheduleUpdate()
		override fun onItemMoved(fromPosition: Int, toPosition: Int) = scheduleUpdate()
	}

	val view = ComposeView(context).apply {
		// Without this the views around the grid cut off enlarged posters and their shadow at the tabs
		doOnAttach { view ->
			if (!context.isHandheldDevice()) generateSequence(view.parent) { it.parent }
				.filterIsInstance<ViewGroup>()
				.forEach { it.clipChildren = false }
		}
		setContent {
			PosterGrid(
				items = items,
				state = state,
				layout = layout,
				aspectRatio = aspectRatio,
				onSelect = { onSelect.accept(it) },
				onClick = { onClick.accept(it) },
				// Opens the menu of the selected item
				onLongClick = { context.getActivity()?.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_MENU)) },
			) { item, focused, size ->
				ItemPosterCard(item = item, focused = focused, size = size, imageType = imageType)
			}
		}
	}

	// A single change of the list is reported in many small steps
	private fun scheduleUpdate() {
		view.removeCallbacks(update)
		view.post(update)
	}

	fun setAdapter(value: ItemRowAdapter?) {
		adapter?.unregisterObserver(observer)
		adapter = value
		value?.registerObserver(observer)
		update.run()
	}
}
