package org.jellyfin.androidtv.ui.settings.composable

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import org.jellyfin.androidtv.util.isHandheldDevice
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import org.jellyfin.androidtv.ui.base.dialog.DialogBase

@Composable
fun SettingsDialog(
	visible: Boolean,
	onDismissRequest: () -> Unit,
	modifier: Modifier = Modifier,
	screen: @Composable BoxScope.() -> Unit,
) {
	val duration = 400
	val handheld = LocalContext.current.isHandheldDevice()
	val threshold = with(LocalDensity.current) { 36.dp.toPx() }
	DialogBase(
		visible = visible,
		onDismissRequest = onDismissRequest,
		modifier = modifier,
		contentAlignment = Alignment.TopEnd,
		dismissOnScrimTap = handheld,
		enterTransition = slideInHorizontally(
			initialOffsetX = { it },
			animationSpec = tween(duration, easing = FastOutSlowInEasing)
		) + fadeIn(
			animationSpec = tween(duration)
		),
		exitTransition = slideOutHorizontally(
			targetOffsetX = { it },
			animationSpec = tween(duration, easing = FastOutSlowInEasing)
		) + fadeOut(
			animationSpec = tween(duration)
		),
	) {
		SettingsLayout(modifier = if (handheld) Modifier.pointerInput(onDismissRequest, threshold) {
			var drag = 0f
			detectHorizontalDragGestures(
				onDragStart = { drag = 0f },
				onHorizontalDrag = { change, amount -> change.consume(); drag += amount },
				onDragEnd = { if (drag > threshold) onDismissRequest() },
				onDragCancel = { drag = 0f },
			)
		} else Modifier) {
			screen()
		}
	}
}
