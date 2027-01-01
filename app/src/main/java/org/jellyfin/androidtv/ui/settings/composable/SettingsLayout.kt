package org.jellyfin.androidtv.ui.settings.composable

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalConfiguration
import org.jellyfin.androidtv.util.isHandheldDevice
import org.jellyfin.androidtv.ui.base.JellyfinTheme
import org.jellyfin.androidtv.ui.base.LocalShapes
import org.jellyfin.design.Tokens

@Composable
fun SettingsLayout(
	modifier: Modifier = Modifier,
	content: @Composable BoxScope.() -> Unit,
) {
	val compact = LocalContext.current.isHandheldDevice() && LocalConfiguration.current.screenWidthDp < 600
	Box(
		modifier = modifier
			.padding(if (compact) 4.dp else Tokens.Space.spaceMd)
			.clip(LocalShapes.current.large)
			.background(JellyfinTheme.colorScheme.surface)
			.width(if (compact) (LocalConfiguration.current.screenWidthDp * .75f).dp.coerceAtMost(300.dp) else 350.dp)
			.fillMaxHeight()
			.focusRestorer(),
		content = content
	)
}
