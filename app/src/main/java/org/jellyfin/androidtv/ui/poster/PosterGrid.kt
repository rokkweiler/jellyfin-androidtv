package org.jellyfin.androidtv.ui.poster

import android.content.Context
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridItemScope
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyHorizontalGrid
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import org.jellyfin.androidtv.util.isHandheldDevice

/** Direction of the grid and the number of rows, or columns when it scrolls vertically. */
data class PosterGridLayout(val vertical: Boolean = false, val lines: Int = 3) {
	companion object {
		private const val PREFERENCES = "poster_grid"

		/** The layout chosen in the film library, which the other poster pages follow. */
		fun load(context: Context): PosterGridLayout = context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
			.run { PosterGridLayout(getBoolean("vertical", false), getInt("lines", 3).coerceIn(1, 15)) }

		@JvmStatic
		fun save(context: Context, vertical: Boolean, lines: Int) = context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
			.edit().putBoolean("vertical", vertical).putInt("lines", lines).apply()
	}
}

/** Keep this in the fragment: it then still has the selected poster when returning from another page. */
@Stable
class PosterGridState {
	var grid = LazyGridState()
	var selected by mutableIntStateOf(0)
	internal var focusRequest by mutableIntStateOf(0)
	internal var wantsFocus = true

	/** Highlighted by touch, phones have no focus. */
	var touched by mutableStateOf<Int?>(null)

	@JvmOverloads
	fun focus(index: Int = selected) {
		selected = index
		wantsFocus = true
		focusRequest++
	}
}

private class PosterGridMetrics(val poster: DpSize, val gapX: Dp, val gapY: Dp, val paddingX: Dp, val paddingY: Dp)

private const val GAP_FACTOR = 1.18f
private const val SINGLE_ROW_POSTERS = 5.5f
private const val HANDHELD_POSTER_WIDTH = 140
private val minimumMargin = 14.dp

/** Fit the lines exactly, with room for an enlarged poster at the edges. */
private fun PosterGridLayout.measure(width: Dp, height: Dp, aspect: Float, footer: Dp, zoom: Float): PosterGridMetrics {
	val gap = zoom / 2f * GAP_FACTOR
	val parts = lines + (lines - 1) * gap + zoom
	return if (vertical) {
		val posterWidth = (width - minimumMargin * 2) / parts
		val poster = DpSize(posterWidth, posterWidth / aspect)
		val gapX = poster.width * gap
		PosterGridMetrics(
			poster, gapX, poster.height * gap,
			paddingX = ((width - poster.width * lines - gapX * (lines - 1)) / 2).coerceAtLeast(0.dp),
			paddingY = poster.height * (zoom / 2f),
		)
	} else {
		var posterHeight = (height - footer * lines) / parts
		if (lines == 1) posterHeight = minOf(posterHeight, width / SINGLE_ROW_POSTERS / aspect)
		val poster = DpSize(posterHeight * aspect, posterHeight)
		val gapY = poster.height * gap
		PosterGridMetrics(
			poster, poster.width * gap, gapY,
			paddingX = maxOf(minimumMargin, poster.width * (zoom / 2f)),
			paddingY = ((height - (poster.height + footer) * lines - gapY * (lines - 1)) / 2).coerceAtLeast(0.dp),
		)
	}
}

/** Keep the selected poster in the middle of the screen. */
@OptIn(ExperimentalFoundationApi::class)
private val centered = object : BringIntoViewSpec {
	override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float =
		offset - (containerSize - size) / 2f
}

/**
 * The page of posters used by the library, Discover and Downloads.
 *
 * @param footerHeight Height of the content below each poster, if any.
 * @param onSelect Called when a poster is selected, and again when the item at the selected position changes.
 * @param onKey Handle a key before the grid moves to another poster.
 * @param poster Show the item with a [PosterCard] of the given size.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun <T : Any> PosterGrid(
	items: List<T>,
	state: PosterGridState,
	layout: PosterGridLayout,
	modifier: Modifier = Modifier,
	aspectRatio: Float = 2f / 3f,
	footerHeight: Dp = 0.dp,
	key: ((T) -> Any)? = null,
	onSelect: (T) -> Unit = {},
	onClick: (T) -> Unit,
	onLongClick: ((T) -> Unit)? = null,
	onKey: ((T, KeyEvent) -> Boolean)? = null,
	poster: @Composable (item: T, focused: Boolean, size: DpSize) -> Unit,
) {
	val handheld = LocalContext.current.isHandheldDevice()
	val zoom = posterZoom() - 1f
	val requester = remember { FocusRequester() }
	var hasFocus by remember { mutableStateOf(false) }
	val currentItems by rememberUpdatedState(items)

	val variant = remember { runCatching { Runtime.getRuntime().exec(arrayOf("getprop", "debug.pg")).inputStream.bufferedReader().readText().trim().toInt() }.getOrDefault(0) }
	remember(state) {
		if (variant == 1) state.grid = LazyGridState(state.grid.firstVisibleItemIndex, state.grid.firstVisibleItemScrollOffset)
		state.wantsFocus = true; state }
	val dbgView = androidx.compose.ui.platform.LocalView.current
	androidx.compose.runtime.DisposableEffect(dbgView) {
		fun l(m: String) = android.util.Log.e("PGDBG", "v$variant ${System.identityHashCode(dbgView)} $m attached=${dbgView.isAttachedToWindow} viewfocus=${dbgView.hasFocus()}")
		l("enter")
		val li = object : android.view.View.OnAttachStateChangeListener {
			override fun onViewAttachedToWindow(v: android.view.View) = l("ATTACH").let {}
			override fun onViewDetachedFromWindow(v: android.view.View) = l("DETACH " + android.util.Log.getStackTraceString(Throwable()).lines().drop(1).take(14).joinToString(" < ") { it.trim().removePrefix("at ").substringBefore("(") }).let {}
		}
		dbgView.addOnAttachStateChangeListener(li)
		onDispose { l("dispose") }
	}
	LaunchedEffect(state, state.focusRequest, items.isNotEmpty()) {
		if (handheld || !state.wantsFocus || currentItems.isEmpty()) return@LaunchedEffect
		state.selected = state.selected.coerceIn(currentItems.indices)
		if (state.grid.layoutInfo.visibleItemsInfo.none { it.index == state.selected }) state.grid.scrollToItem(state.selected)
		if (variant == 3) kotlinx.coroutines.delay(600)
		repeat(20) { n ->
			withFrameNanos {}
			if (variant == 2 && state.grid.layoutInfo.visibleItemsInfo.none { it.index == state.selected }) return@repeat
			runCatching { requester.requestFocus() }.exceptionOrNull()?.let { android.util.Log.e("PGDBG", "v$variant try $n threw $it") }
			android.util.Log.e("PGDBG", "v$variant try $n hasFocus=$hasFocus view=${dbgView.hasFocus()}")
			if (hasFocus) {
				state.wantsFocus = false
				return@LaunchedEffect
			}
		}
	}

	BoxWithConstraints(
		modifier = modifier
			.fillMaxSize()
			.onFocusChanged { hasFocus = it.hasFocus }
			.focusProperties {
				onEnter = {
					// Return to the selected poster when coming from the tabs
					if (requestedFocusDirection == FocusDirection.Down || requestedFocusDirection == FocusDirection.Up)
						runCatching { requester.requestFocus() }
				}
			}
			.focusGroup()
	) {
		val actualLayout = if (handheld) PosterGridLayout(vertical = true, lines = (maxWidth.value / HANDHELD_POSTER_WIDTH).toInt().coerceAtLeast(2)) else layout
		val metrics = remember(maxWidth, maxHeight, actualLayout, aspectRatio, footerHeight, zoom) {
			actualLayout.measure(maxWidth, maxHeight, aspectRatio, footerHeight, zoom)
		}

		val tile: @Composable LazyGridItemScope.(Int) -> Unit = { index ->
			items.getOrNull(index)?.let { item ->
				val interaction = remember { MutableInteractionSource() }
				val focused by interaction.collectIsFocusedAsState()
				val highlighted = focused || (handheld && state.touched == index)
				LaunchedEffect(focused, item, index) {
					if (focused) {
						state.selected = index
						onSelect(item)
					}
				}
				Box(
					modifier = Modifier
						// The shadow falls over all neighbours
						.zIndex(if (highlighted) 1f else 0f)
						.then(if (index == state.selected) Modifier.focusRequester(requester) else Modifier)
						.then(if (onKey != null) Modifier.onPreviewKeyEvent { onKey(item, it) } else Modifier)
						.combinedClickable(
							interactionSource = interaction,
							indication = null,
							onClick = { onClick(item) },
							onLongClick = when {
								onLongClick != null -> ({ onLongClick(item) })
								handheld -> ({ state.touched = if (state.touched == index) null else index })
								else -> null
							},
						)
				) {
					poster(item, highlighted, metrics.poster)
				}
			}
		}

		CompositionLocalProvider(LocalBringIntoViewSpec provides centered) {
			val padding = PaddingValues(horizontal = metrics.paddingX, vertical = metrics.paddingY)
			val itemKey = key?.let { { index: Int -> it(items[index]) } }
			if (actualLayout.vertical) LazyVerticalGrid(
				columns = GridCells.Fixed(actualLayout.lines),
				state = state.grid,
				contentPadding = padding,
				horizontalArrangement = Arrangement.spacedBy(metrics.gapX),
				verticalArrangement = Arrangement.spacedBy(metrics.gapY),
				modifier = Modifier.fillMaxSize(),
			) { items(count = items.size, key = itemKey, itemContent = tile) }
			else LazyHorizontalGrid(
				rows = GridCells.Fixed(actualLayout.lines),
				state = state.grid,
				contentPadding = padding,
				horizontalArrangement = Arrangement.spacedBy(metrics.gapX),
				verticalArrangement = Arrangement.spacedBy(metrics.gapY),
				modifier = Modifier.fillMaxSize(),
			) { items(count = items.size, key = itemKey, itemContent = tile) }
		}
	}
}
