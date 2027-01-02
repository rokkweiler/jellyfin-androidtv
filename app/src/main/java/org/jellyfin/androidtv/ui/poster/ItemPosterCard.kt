package org.jellyfin.androidtv.ui.poster

import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.ImageLoader
import coil3.compose.AsyncImage
import kotlinx.coroutines.CancellationException
import org.jellyfin.androidtv.constant.ImageType
import org.jellyfin.androidtv.integration.starr.StarrDiscover
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.browsing.composable.inforow.BaseItemInfoRow
import org.jellyfin.androidtv.ui.composable.item.ItemCardBaseItemOverlay
import org.jellyfin.androidtv.ui.home.HomePreviewItem
import org.jellyfin.androidtv.ui.itemhandling.BaseRowItem
import org.jellyfin.androidtv.util.apiclient.getUrl
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.model.api.BaseItemKind
import org.koin.compose.koinInject

/** Kinds that are shown as poster everywhere. Others, like live TV and people, keep their name below the image. */
private val posterKinds = setOf(
	BaseItemKind.MOVIE,
	BaseItemKind.SERIES,
	BaseItemKind.SEASON,
	BaseItemKind.EPISODE,
	BaseItemKind.VIDEO,
	BaseItemKind.MUSIC_VIDEO,
	BaseItemKind.TRAILER,
	BaseItemKind.BOX_SET,
)

val BaseRowItem.isPoster: Boolean get() = baseItem?.type in posterKinds

/** A [PosterCard] for a film or series from Jellyfin or Starr. */
@Composable
fun ItemPosterCard(
	item: BaseRowItem,
	focused: Boolean,
	size: DpSize,
	modifier: Modifier = Modifier,
	imageType: ImageType = ImageType.POSTER,
) {
	val context = LocalContext.current
	val baseItem = item.baseItem
	val title = remember(item, context) { item.getCardName(context).orEmpty() }
	val subtitle = remember(item, context) {
		if (baseItem?.type == BaseItemKind.EPISODE || baseItem?.type == BaseItemKind.SEASON) item.getSubText(context) else null
	}

	// Card at the end of a home row that opens the full page
	if (item is HomePreviewItem && item.film == null) {
		PosterCard(focused = focused, size = size, modifier = modifier) {
			Text("More  ›", color = Color.White, modifier = Modifier.align(Alignment.Center), textAlign = TextAlign.Center)
		}
		return
	}

	PosterCard(
		focused = focused,
		size = size,
		modifier = modifier,
		overlay = { if (baseItem != null) ItemCardBaseItemOverlay(item = baseItem) },
		details = {
			PosterTitle(title)
			if (!subtitle.isNullOrBlank()) Text(subtitle, color = Color.White, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
			if (baseItem != null) BaseItemInfoRow(baseItem, baseItem.mediaSources?.firstOrNull(), includeRuntime = true, compact = true)
		},
	) {
		ItemPosterImage(item, title, size, imageType)
	}
}

@Composable
private fun BoxScope.ItemPosterImage(
	item: BaseRowItem,
	title: String,
	size: DpSize,
	imageType: ImageType,
) {
	val api = koinInject<ApiClient>()
	val context = LocalContext.current
	val density = LocalDensity.current
	val primary = remember(item, size, imageType, density) {
		if (item is HomePreviewItem) item.film?.cardPosterUrl
		else with(density) {
			item.getImage(imageType)?.getUrl(api, maxWidth = size.width.roundToPx(), maxHeight = size.height.roundToPx())
		}
	}
	val tmdb = remember(item) {
		item.baseItem?.takeIf { it.type == BaseItemKind.MOVIE && item !is HomePreviewItem }
			?.providerIds?.entries?.firstOrNull { it.key.equals("Tmdb", true) }?.value?.toLongOrNull()
	}
	var failed by remember(item, primary) { mutableStateOf(primary == null) }
	var backup by remember(item, primary) { mutableStateOf<String?>(null) }
	LaunchedEffect(item, primary, failed) {
		if (failed && tmdb != null) backup = try {
			StarrDiscover.poster(context.applicationContext, tmdb)
		} catch (e: CancellationException) {
			throw e
		} catch (_: Exception) {
			null
		}
	}

	PosterImage(url = if (failed) backup else primary, title = title, onError = { failed = true })
}

/** The image of a poster, or the title when there is none. */
@Composable
fun BoxScope.PosterImage(
	url: String?,
	title: String,
	onError: () -> Unit = {},
) {
	var failed by remember(url) { mutableStateOf(false) }
	if (url == null || failed) Text(
		text = title,
		color = Color.White,
		textAlign = TextAlign.Center,
		maxLines = 5,
		overflow = TextOverflow.Ellipsis,
		modifier = Modifier.align(Alignment.Center).padding(10.dp),
	) else key(url) { // A reused card must never show the previous poster
		AsyncImage(
			model = url,
			imageLoader = koinInject<ImageLoader>(),
			contentDescription = title,
			contentScale = ContentScale.Crop,
			onError = {
				failed = true
				onError()
			},
			modifier = Modifier.fillMaxSize(),
		)
	}
}
