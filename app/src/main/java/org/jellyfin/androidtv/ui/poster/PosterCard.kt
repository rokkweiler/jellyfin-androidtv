package org.jellyfin.androidtv.ui.poster

import android.graphics.Bitmap
import android.util.LruCache
import androidx.compose.animation.core.State
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.ui.base.JellyfinTheme
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.util.isHandheldDevice
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * The look of every poster in the app. Library, Discover, Downloads, Search and the home rows all use it, so a change here changes them
 * all. The size of an enlarged poster is the `card_scale_focus` value in dimens.xml.
 */
object PosterStyle {
	/** How much darker posters are until they're highlighted. */
	const val DIM = 0.10f

	/** Time a poster needs to be selected before it enlarges, so posters passed while scrolling fast don't animate. */
	const val HIGHLIGHT_DELAY_MS = 120L
	const val HIGHLIGHT_IN_MS = 180
	const val HIGHLIGHT_OUT_MS = 110

	/** Standard shadow, just around the poster. */
	val ShadowBlur = 7.dp
	val ShadowOffset = 5.dp
	const val SHADOW_ALPHA = 0.9f

	/** Large faint shadow over the neighbouring posters. Reach is relative to the width of the poster. */
	const val GLOW_REACH = 0.5f
	const val GLOW_ALPHA = 0.7f

	val PanelColor = Color(0xFF202127)
	val PanelPaddingHorizontal = 10.dp
	val PanelPaddingVertical = 9.dp
	const val PANEL_MAX_HEIGHT = 0.78f
	val TitleSize = 13.sp
}

@Composable
fun posterZoom(): Float {
	val context = LocalContext.current
	return remember(context) { context.resources.getFraction(R.fraction.card_scale_focus, 1, 1) }
}

/** Progress from 0 to 1 of the highlight, which starts after the poster has been selected for a moment. */
@Composable
fun rememberPosterHighlight(focused: Boolean): State<Float> {
	var highlighted by remember { mutableStateOf(false) }
	LaunchedEffect(focused) {
		if (focused) delay(PosterStyle.HIGHLIGHT_DELAY_MS)
		highlighted = focused
	}
	val active = highlighted && focused
	return animateFloatAsState(
		targetValue = if (active) 1f else 0f,
		animationSpec = tween(if (active) PosterStyle.HIGHLIGHT_IN_MS else PosterStyle.HIGHLIGHT_OUT_MS),
		label = "posterHighlight",
	)
}

@Composable
fun Modifier.posterHighlight(highlight: State<Float>): Modifier {
	// Phones have no room between the posters to enlarge them
	val zoom = if (LocalContext.current.isHandheldDevice()) 0f else posterZoom() - 1f
	return graphicsLayer {
		val scale = 1f + zoom * highlight.value
		scaleX = scale
		scaleY = scale
	}
}

/**
 * A single poster: dimmed until selected, then enlarged with shadows while its [details] slide up over the image.
 *
 * @param size Size of the poster itself, without the [footer].
 * @param details Content of the panel that slides up, null to not use a panel.
 * @param footer Content below the poster that enlarges with it.
 */
@Composable
fun PosterCard(
	focused: Boolean,
	size: DpSize,
	modifier: Modifier = Modifier,
	detailsMaxHeight: Float = PosterStyle.PANEL_MAX_HEIGHT,
	overlay: (@Composable BoxScope.() -> Unit)? = null,
	details: (@Composable ColumnScope.() -> Unit)? = null,
	footer: (@Composable () -> Unit)? = null,
	image: @Composable BoxScope.() -> Unit,
) {
	val highlight = rememberPosterHighlight(focused)
	val showDetails by remember(highlight) { derivedStateOf { highlight.value > 0f } }
	val shape = JellyfinTheme.shapes.medium

	Column(modifier = modifier.width(size.width).posterHighlight(highlight)) {
		Box(modifier = Modifier.size(size).drawBehind { drawPosterShadows(highlight.value) }) {
			Box(modifier = Modifier.fillMaxSize().clip(shape).background(JellyfinTheme.colorScheme.surface)) {
				image()
				if (!focused) Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = PosterStyle.DIM)))
				overlay?.invoke(this)

				if (details != null && showDetails) Column(
					verticalArrangement = Arrangement.spacedBy(3.dp),
					modifier = Modifier
						.align(Alignment.BottomCenter)
						.fillMaxWidth()
						.heightIn(max = size.height * detailsMaxHeight)
						.graphicsLayer { translationY = this.size.height * (1f - highlight.value) }
						.background(PosterStyle.PanelColor)
						.padding(horizontal = PosterStyle.PanelPaddingHorizontal, vertical = PosterStyle.PanelPaddingVertical),
					content = details,
				)
			}
		}
		footer?.invoke()
	}
}

@Composable
fun PosterTitle(title: String, maxLines: Int = 2) = Text(
	text = title,
	color = Color.White,
	fontSize = PosterStyle.TitleSize,
	fontWeight = FontWeight.SemiBold,
	maxLines = maxLines,
	overflow = TextOverflow.Ellipsis,
)

private fun DrawScope.drawPosterShadows(progress: Float) {
	if (progress <= 0f) return
	// A blurred edge has practically faded out at twice its sigma
	drawPosterShadow(sigma = size.width * PosterStyle.GLOW_REACH / 2f, offsetY = 0f, alpha = PosterStyle.GLOW_ALPHA * progress)
	drawPosterShadow(PosterStyle.ShadowBlur.toPx(), PosterStyle.ShadowOffset.toPx(), PosterStyle.SHADOW_ALPHA * progress)
}

private fun DrawScope.drawPosterShadow(sigma: Float, offsetY: Float, alpha: Float) {
	val reach = ceil(sigma * SHADOW_SIGMAS).toInt()
	val width = size.width.roundToInt()
	val height = size.height.roundToInt()
	drawImage(
		image = posterShadow(width, height, sigma, reach),
		dstOffset = IntOffset(-reach, offsetY.roundToInt() - reach),
		dstSize = IntSize(width + reach * 2, height + reach * 2),
		alpha = alpha,
		filterQuality = FilterQuality.Low,
	)
}

private const val SHADOW_SIGMAS = 2.6f
private val shadowCache = LruCache<List<Int>, ImageBitmap>(12)

/**
 * Blurring on the fly is too slow for a TV. A blurred shadow has no fine detail, so calculate it once per poster size on a tiny bitmap
 * and let the GPU stretch it.
 */
private fun posterShadow(width: Int, height: Int, sigma: Float, reach: Int): ImageBitmap {
	val key = listOf(width, height, reach)
	shadowCache.get(key)?.let { return it }

	val step = (sigma / 4f).coerceAtLeast(1f)
	val columns = blurredEdge(width, reach, sigma, step)
	val rows = blurredEdge(height, reach, sigma, step)
	val pixels = IntArray(columns.size * rows.size) { index ->
		val opacity = columns[index % columns.size] * rows[index / columns.size]
		(opacity * 255f).roundToInt().coerceIn(0, 255) shl 24
	}
	return Bitmap.createBitmap(pixels, columns.size, rows.size, Bitmap.Config.ARGB_8888).asImageBitmap()
		.also { shadowCache.put(key, it) }
}

/** Opacity along one axis of a box of [length] blurred with a gaussian. */
private fun blurredEdge(length: Int, reach: Int, sigma: Float, step: Float): FloatArray {
	val total = length + reach * 2
	val count = ceil(total / step).toInt().coerceAtLeast(2)
	return FloatArray(count) { index ->
		val position = (index + 0.5f) * total / count - reach
		0.5f * (erf(position / (sigma * sqrt(2f))) - erf((position - length) / (sigma * sqrt(2f))))
	}
}

@Suppress("MagicNumber")
private fun erf(x: Float): Float {
	val t = 1f / (1f + 0.3275911f * abs(x))
	val y = 1f - ((((1.061405429f * t - 1.453152027f) * t + 1.421413741f) * t - 0.284496736f) * t + 0.254829592f) * t * exp(-x * x)
	return if (x < 0f) -y else y
}
