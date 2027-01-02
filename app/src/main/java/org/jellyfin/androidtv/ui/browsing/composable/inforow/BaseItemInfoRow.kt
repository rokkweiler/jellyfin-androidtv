package org.jellyfin.androidtv.ui.browsing.composable.inforow

import android.content.Context
import android.util.AttributeSet
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import org.jellyfin.androidtv.util.isHandheldDevice
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay
import kotlinx.coroutines.CancellationException
import org.jellyfin.androidtv.auth.repository.SessionRepository
import org.jellyfin.androidtv.integration.starr.StarrClient
import org.jellyfin.androidtv.integration.starr.StarrRatings
import java.util.Locale
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.em
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.AbstractComposeView
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.MutableStateFlow
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.preference.UserPreferences
import org.jellyfin.androidtv.ui.base.LocalTextStyle
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.composable.getResolutionName
import org.jellyfin.androidtv.util.sdk.getProgramSubText
import org.jellyfin.androidtv.util.sdk.getSeasonEpisodeName
import org.jellyfin.androidtv.util.sdk.isNew
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.MediaSourceInfo
import org.jellyfin.sdk.model.api.MediaStream
import org.jellyfin.sdk.model.api.MediaStreamType
import org.jellyfin.sdk.model.api.SeriesStatus
import org.jellyfin.sdk.model.api.VideoRangeType
import org.jellyfin.sdk.model.api.Video3dFormat
import org.jellyfin.sdk.model.extensions.ticks
import org.koin.compose.koinInject
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.temporal.ChronoUnit
import kotlin.time.Duration

@Composable
fun InfoRowDate(
	item: BaseItemDto,
	pill: Boolean = false,
) {
	val date = when (item.type) {
		BaseItemKind.PERSON -> {
			val birthDate = item.premiereDate

			if (birthDate != null) {
				val age = ChronoUnit.YEARS.between(birthDate, item.endDate ?: LocalDateTime.now())
				val birthDateStr = birthDate.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM))
				stringResource(R.string.person_birthday_and_age, birthDateStr, age)
			} else null
		}

		BaseItemKind.PROGRAM, BaseItemKind.TV_CHANNEL -> when {
			item.startDate != null && item.endDate != null -> buildString {
				// Format: 20:00 - 21:30
				append(item.startDate?.format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT)))
				append(" - ")
				append(item.endDate?.format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT)))
			}

			else -> null
		}

		BaseItemKind.MOVIE, BaseItemKind.SERIES -> (item.productionYear ?: item.premiereDate?.year)?.toString()

		else -> when {
			item.premiereDate != null -> item.premiereDate?.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM))
			item.productionYear != null -> item.productionYear?.toString()
			else -> null
		}
	}

	if (date != null) {
		InfoRowItem(contentDescription = null, colors = if (pill) InfoRowColors.Default else InfoRowColors.Transparent, pill = pill) {
			Text(date)
		}
	}
}

@Composable
fun InfoRowSeriesStatus(
	item: BaseItemDto,
) {
	val seriesStatus = item.status?.let(SeriesStatus::fromNameOrNull)

	if (seriesStatus != null) {
		when (seriesStatus) {
			SeriesStatus.CONTINUING -> InfoRowItem(
				contentDescription = stringResource(R.string.lbl__continuing),
				colors = InfoRowColors.Green,
			) {
				Text(stringResource(R.string.lbl__continuing))
			}

			SeriesStatus.ENDED -> InfoRowItem(
				contentDescription = stringResource(R.string.lbl_ended),
				colors = InfoRowColors.Red,
			) {
				Text(stringResource(R.string.lbl_ended))
			}

			SeriesStatus.UNRELEASED -> InfoRowItem(
				contentDescription = stringResource(R.string.unreleased),
				colors = InfoRowColors.Default,
			) {
				Text(stringResource(R.string.unreleased))
			}
		}
	}
}

/** Hours and minutes with the units smaller and fainter than the numbers. */
private fun formatRuntime(runTime: Duration, unitColor: Color) = buildAnnotatedString {
	val total = kotlin.math.ceil(runTime.inWholeMilliseconds.coerceAtLeast(0L) / 60000.0).toInt()
	fun part(value: Int, unit: String) {
		append(value.toString())
		// Relative to the size of the text around it
		withStyle(SpanStyle(color = unitColor, fontSize = 0.8.em, fontWeight = FontWeight.Normal)) { append(unit) }
	}
	if (total >= 60) {
		part(total / 60, "h")
		append(" ")
	}
	part(total % 60, "m")
}

@Composable
fun BaseItemInfoRowRuntime(
	runTime: Duration,
	pill: Boolean = false,
) {
	InfoRowItem(
		icon = ImageVector.vectorResource(id = R.drawable.ic_time),
		contentDescription = null,
		colors = if (!pill) InfoRowColors.Transparent else if (LocalCompactInfoRow.current) InfoRowColors.Neutral else InfoRowColors.Default,
		pill = pill,
	) {
		Text(formatRuntime(runTime, LocalTextStyle.current.color.copy(alpha = 0.6f)))
	}
}

@Composable
fun InfoRowSeasonEpisode(item: BaseItemDto) {
	val context = LocalContext.current
	val displayName = item.getSeasonEpisodeName(context)

	if (displayName.isNotBlank()) {
		InfoRowItem(contentDescription = null) {
			Text(displayName)
		}
	}
}

private fun List<MediaStream>.getDefault(type: MediaStreamType, defaultIndex: Int? = null): MediaStream? {
	if (defaultIndex != null) {
		val byIndex = getOrNull(defaultIndex)
		if (byIndex?.type == type) return byIndex
	}

	return firstOrNull { it.type == type }
}

@Composable
fun InfoRowMediaDetails(mediaSource: MediaSourceInfo) {
	val videoStream = mediaSource.mediaStreams?.getDefault(MediaStreamType.VIDEO)
	// Video resolution
	if (videoStream?.width != null && videoStream.height != null) {
		val resolution = getResolutionName(
			width = videoStream.width ?: 0,
			height = videoStream.height ?: 0,
			interlaced = videoStream.isInterlaced,
		)

		InfoRowItem(
			contentDescription = null,
			colors = InfoRowColors.Default,
		) {
			Text(resolution)
		}
	}

}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BaseItemInfoRow(
	item: BaseItemDto,
	mediaSource: MediaSourceInfo?,
	includeRuntime: Boolean,
	detailPills: Boolean = false,
    compact: Boolean = false,
) {
	val userPreferences = koinInject<UserPreferences>()

	val context = LocalContext.current
	val session by koinInject<SessionRepository>().currentSession.collectAsState()
	val profile = StarrClient.profile(session)
	val revision by StarrClient.revision.collectAsState()
	val isDiscover = item.providerIds?.containsKey("StarrDiscover") == true ||
		item.providerIds?.containsKey("StarrDiscoverPrediction") == true
	val tmdb = if (item.type == BaseItemKind.MOVIE && !isDiscover)
		item.providerIds?.entries?.firstOrNull { it.key.equals("Tmdb", ignoreCase = true) }?.value?.toLongOrNull()
	else null
	val cacheRevision by StarrClient.ratingsRevision.collectAsState()
    val cached = remember(context, profile, revision, tmdb, cacheRevision) {
        if (profile != null && tmdb != null) StarrClient.cachedRatings(context, profile, tmdb) else null
    }
    var fetched by remember(profile, revision, tmdb) { mutableStateOf<StarrRatings?>(null) }
    val starr = cached ?: fetched
	LaunchedEffect(profile, revision, tmdb) {
		if (profile == null || tmdb == null || tmdb <= 0) return@LaunchedEffect
		val connection = StarrClient.load(context, profile) ?: return@LaunchedEffect
		if (StarrClient.cachedRatings(context, profile, tmdb) != null) return@LaunchedEffect
        delay(100) // Briefly debounce uncached selections only.
        try { fetched = StarrClient.ratings(connection, profile, tmdb) }
		catch (e: CancellationException) { throw e }
		catch (_: Exception) { /* An unavailable optional integration must not break browsing. */ }
	}
	val ratingPills = detailPills || compact
	val ratings: @Composable () -> Unit = {
		(item.providerIds?.get("StarrDiscoverPrediction")?.toDoubleOrNull() ?: starr?.predicted)?.let { score ->
			InfoRowItem(
				icon = ImageVector.vectorResource(R.drawable.ic_starr_sparkles),
				iconTint = Color(0xFFB39DFF),
				contentDescription = "Starr predicted rating",
				colors = if (ratingPills) InfoRowColors.Starr else InfoRowColors.Transparent,
				pill = ratingPills,
			) { Text(String.format(Locale.US, "%.1f", score)) }
		}
		if (!isDiscover) {
			item.communityRating?.let { InfoRowCommunityRating(it / 10f, ratingPills) }
			item.criticRating?.let { InfoRowCriticRating(it / 100f, ratingPills) }
			starr?.personal?.let { score ->
				InfoRowItem(
					icon = if (ratingPills) ImageVector.vectorResource(R.drawable.ic_user) else null,
					iconTint = Color(0xFF8CC8FF),
					contentDescription = "Your Starr rating",
					colors = if (ratingPills) InfoRowColors.Personal else InfoRowColors.Transparent,
					pill = ratingPills,
				) { Text(String.format(Locale.US, if (ratingPills) "%.1f" else "You %.1f", score)) }
			}
		}
	}
	val content: @Composable () -> Unit = {
		if (!compact) ratings()

		when (item.type) {
			BaseItemKind.EPISODE -> {
				InfoRowSeasonEpisode(item)
				InfoRowDate(item, detailPills)
				if (includeRuntime) item.runTimeTicks?.ticks?.let { BaseItemInfoRowRuntime(it, detailPills || compact) }
				mediaSource?.let { InfoRowMediaDetails(it) }
			}

			BaseItemKind.BOX_SET -> {
				val countText = when {
					item.movieCount != null -> pluralStringResource(R.plurals.items, item.movieCount!!, item.movieCount!!)
					item.seriesCount != null -> pluralStringResource(R.plurals.items, item.seriesCount!!, item.seriesCount!!)
					item.childCount != null -> pluralStringResource(R.plurals.items, item.childCount!!, item.childCount!!)
					else -> null
				}
				if (countText != null) {
					InfoRowItem(contentDescription = null) {
						Text(countText)
					}
				}
				val runtime = item.cumulativeRunTimeTicks ?: item.runTimeTicks
				if (includeRuntime) runtime?.ticks?.let { BaseItemInfoRowRuntime(it, detailPills) }
				mediaSource?.let { InfoRowMediaDetails(it) }
			}

			BaseItemKind.SERIES -> {
				InfoRowDate(item, detailPills)
				if (includeRuntime) item.runTimeTicks?.ticks?.let { BaseItemInfoRowRuntime(it, detailPills || compact) }
				InfoRowSeriesStatus(item)
				mediaSource?.let { InfoRowMediaDetails(it) }
			}

			BaseItemKind.PROGRAM -> {
				val context = LocalContext.current
				InfoRowItem(contentDescription = null) {
					Text(item.getProgramSubText(context))
				}

				if (item.isNew()) {
					InfoRowItem(
						contentDescription = null,
						colors = InfoRowColors.Green,
					) {
						Text(stringResource(R.string.lbl_new))
					}
				}

				if (item.isSeries == true && item.isNews != true) {
					InfoRowItem(
						contentDescription = null,
						colors = InfoRowColors.Default,
					) {
						Text(stringResource(R.string.lbl_repeat))
					}
				}

				if (item.isLive == true) {
					InfoRowItem(
						contentDescription = null,
						colors = InfoRowColors.Default,
					) {
						Text(stringResource(R.string.lbl_live))
					}
				}

				if (includeRuntime) item.runTimeTicks?.ticks?.let { BaseItemInfoRowRuntime(it, detailPills || compact) }
				mediaSource?.let { InfoRowMediaDetails(it) }
			}

			BaseItemKind.MUSIC_ARTIST -> {
				// TODO: Appears to always be null? Maybe an API issue?
				val albums = item.albumCount ?: item.childCount ?: 0
				if (albums > 0) {
					InfoRowItem(contentDescription = null) {
						Text(pluralStringResource(R.plurals.albums, albums, albums))
					}
				}
			}

			BaseItemKind.MUSIC_ALBUM -> {
				val artist = item.albumArtist ?: item.albumArtists?.joinToString(", ")
				if (artist != null) {
					InfoRowItem(contentDescription = null) {
						Text(artist)
					}
				}
				InfoRowDate(item, detailPills)
				val songs = item.songCount ?: item.childCount ?: 0
				if (songs > 0) {
					InfoRowItem(contentDescription = null) {
						Text(pluralStringResource(R.plurals.songs, songs, songs))
					}
				}
			}

			BaseItemKind.PLAYLIST -> {
				val items = item.childCount ?: 0
				if (items > 0) {
					InfoRowItem(contentDescription = null) {
						Text(pluralStringResource(R.plurals.items, items, items))
					}
				}

				val runtime = item.cumulativeRunTimeTicks ?: item.runTimeTicks
				if (includeRuntime) runtime?.ticks?.let { BaseItemInfoRowRuntime(it, detailPills) }
				mediaSource?.let { InfoRowMediaDetails(it) }
			}

			else -> {
				InfoRowDate(item, detailPills)
				if (includeRuntime) item.runTimeTicks?.ticks?.let { BaseItemInfoRowRuntime(it, detailPills || compact) }
				mediaSource?.let { InfoRowMediaDetails(it) }
			}
		}
	}
	if (compact) {
        CompositionLocalProvider(LocalCompactInfoRow provides true) {
            // Posters are narrow: one line of ratings, one line of everything else
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                SingleLineRow { ratings() }
                SingleLineRow { content() }
            }
        }
    } else if (LocalContext.current.isHandheldDevice()) {
		FlowRow(
			horizontalArrangement = Arrangement.spacedBy(6.dp),
			verticalArrangement = Arrangement.spacedBy(2.dp),
			itemVerticalAlignment = Alignment.CenterVertically,
		) { content() }
	} else {
		Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) { content() }
	}
}

/** Keeps its content on a single line, making it smaller when there is not enough room. */
@Composable
private fun SingleLineRow(content: @Composable () -> Unit) = Layout(content = content) { measurables, constraints ->
	val gap = 3.dp.toPx()
	val placeables = measurables.map { it.measure(Constraints()) }
	val width = placeables.sumOf { it.width } + gap * (placeables.size - 1).coerceAtLeast(0)
	val height = placeables.maxOfOrNull { it.height } ?: 0
	val scale = if (width > constraints.maxWidth) constraints.maxWidth / width else 1f
	layout((width * scale).toInt(), (height * scale).toInt()) {
		var x = 0f
		for (placeable in placeables) {
			placeable.placeWithLayer((x * scale).toInt(), ((height - placeable.height) / 2f * scale).toInt()) {
				scaleX = scale
				scaleY = scale
				transformOrigin = TransformOrigin(0f, 0f)
			}
			x += placeable.width + gap
		}
	}
}

/**
 * Exposes the [BaseItemInfoRow] composable as Android view.
 */
class BaseItemInfoRowView @JvmOverloads constructor(
	context: Context,
	attrs: AttributeSet? = null,
) : AbstractComposeView(context, attrs) {
	private val _item = MutableStateFlow<BaseItemDto?>(null)
	private val _mediaSource = MutableStateFlow<MediaSourceInfo?>(null)
	private val _includeRuntime = MutableStateFlow(false)
	private val _detailPills = MutableStateFlow(false)
	var detailPills: Boolean
		get() = _detailPills.value
		set(value) { _detailPills.value = value }

	var item: BaseItemDto?
		get() = _item.value
		set(value) {
			_item.value = value
		}

	var mediaSource: MediaSourceInfo?
		get() = _mediaSource.value
		set(value) {
			_mediaSource.value = value
		}

	var includeRuntime: Boolean
		get() = _includeRuntime.value
		set(value) {
			_includeRuntime.value = value
		}

	init {
		isFocusable = false
		descendantFocusability = FOCUS_BLOCK_DESCENDANTS
	}

	@Composable
	override fun Content() {
		val item by _item.collectAsState()
		val mediaSource by _mediaSource.collectAsState()
		val includeRuntime by _includeRuntime.collectAsState()

		val detailPills by _detailPills.collectAsState()
		item?.let { BaseItemInfoRow(it, mediaSource, includeRuntime, detailPills) }
	}
}
