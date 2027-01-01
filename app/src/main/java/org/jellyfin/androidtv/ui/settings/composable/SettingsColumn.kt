package org.jellyfin.androidtv.ui.settings.composable

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import org.jellyfin.design.Tokens
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import org.jellyfin.androidtv.util.isHandheldDevice

@Composable
fun SettingsColumn(content: LazyListScope.() -> Unit) = LazyColumn(
	modifier = Modifier
		.padding(if (LocalContext.current.isHandheldDevice()) 8.dp else Tokens.Space.spaceSm),
	verticalArrangement = Arrangement.spacedBy(if (LocalContext.current.isHandheldDevice()) 4.dp else Tokens.Space.spaceXs),
	content = content,
)
