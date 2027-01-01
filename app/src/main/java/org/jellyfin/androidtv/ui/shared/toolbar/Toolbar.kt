package org.jellyfin.androidtv.ui.shared.toolbar

import androidx.compose.foundation.Image
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.ui.base.JellyfinTheme
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.composable.modifier.overscan
import org.jellyfin.androidtv.ui.composable.rememberCurrentTime
import org.jellyfin.androidtv.util.isHandheldDevice

@Composable
fun Logo(modifier: Modifier = Modifier) {
	Image(
		painter = painterResource(R.drawable.app_logo),
		contentDescription = stringResource(R.string.app_name),
		modifier = modifier,
	)
}

@Composable
fun Toolbar(
	modifier: Modifier = Modifier,
    balanced: Boolean = true,
	start: @Composable () -> Unit = { Logo() },
	center: @Composable () -> Unit = {},
	end: @Composable () -> Unit = { ToolbarClock() },
) {
	val handheld = LocalContext.current.isHandheldDevice()
	ToolbarLayout(
		modifier = modifier.then(
			when {
                !balanced && handheld -> Modifier.height(48.dp).padding(horizontal = 8.dp)
                !balanced -> Modifier.height(52.dp).padding(horizontal = 24.dp, vertical = 4.dp)
                handheld -> Modifier.height(64.dp).padding(horizontal = 8.dp)
                else -> Modifier.height(95.dp).overscan()
            }
		),
		balanced = balanced,
		start = start,
		center = center,
		end = end,
	)
}

@Composable
fun ToolbarClock(
	modifier: Modifier = Modifier,
) {
	// The system status bar already shows the time on phones.
	if (LocalContext.current.isHandheldDevice()) return
	val currentTime by rememberCurrentTime()
	Text(
		text = currentTime,
		fontSize = 20.sp,
		color = Color.White,
		modifier = modifier,
	)
}

@Composable
fun ToolbarLayout(
	modifier: Modifier = Modifier,
    balanced: Boolean = true,
	start: @Composable () -> Unit = {},
	center: @Composable () -> Unit = {},
	end: @Composable () -> Unit = {},
) = SubcomposeLayout(modifier = modifier) { constraints ->
	val sideConstraints = constraints.copy(minWidth = 0, maxWidth = if (balanced) constraints.maxWidth / 3 else constraints.maxWidth / 2, minHeight = 0)
	val startPlaceables = subcompose("start", content = start).map { it.measure(sideConstraints) }
	val endPlaceables = subcompose("end", content = end).map { it.measure(sideConstraints) }

	val sideWidth = maxOf(
		startPlaceables.maxOfOrNull { it.width } ?: 0,
		endPlaceables.maxOfOrNull { it.width } ?: 0,
	)

	val startWidth = startPlaceables.maxOfOrNull { it.width } ?: 0
    val endWidth = endPlaceables.maxOfOrNull { it.width } ?: 0
    val gap = if (!balanced && endWidth > 0) 8.dp.roundToPx() else 0
    val centerWidth = (constraints.maxWidth - if (balanced) 2 * sideWidth else startWidth + endWidth + gap).coerceAtLeast(0)
	val centerPlaceables = subcompose("center", content = center)
		.map { it.measure(constraints.copy(minWidth = 0, maxWidth = centerWidth)) }

	val height = listOf(
		startPlaceables.maxOfOrNull { it.height } ?: 0,
		centerPlaceables.maxOfOrNull { it.height } ?: 0,
		endPlaceables.maxOfOrNull { it.height } ?: 0
	).maxOrNull() ?: 0

	layout(constraints.maxWidth, height) {
		startPlaceables.forEach { it.placeRelative(0, (height - it.height) / 2) }
		centerPlaceables.forEach { it.place(if (balanced) (constraints.maxWidth - it.width) / 2 else ((constraints.maxWidth - it.width) / 2).coerceIn(startWidth, (constraints.maxWidth - endWidth - gap - it.width).coerceAtLeast(startWidth)), (height - it.height) / 2) }
		endPlaceables.forEach { it.placeRelative(constraints.maxWidth - it.width, (height - it.height) / 2) }
	}
}

@Composable
fun ToolbarButtons(
	modifier: Modifier = Modifier,
	spacing: androidx.compose.ui.unit.Dp = 8.dp,
	content: @Composable RowScope.() -> Unit,
) {
	Row(
		modifier = modifier
			.focusRestorer()
			.focusGroup(),
		horizontalArrangement = Arrangement.spacedBy(spacing),
		verticalAlignment = Alignment.CenterVertically,
	) {
		JellyfinTheme(
			colorScheme = JellyfinTheme.colorScheme.copy(
				button = Color.Transparent
			)
		) {
			content()
		}
	}
}
