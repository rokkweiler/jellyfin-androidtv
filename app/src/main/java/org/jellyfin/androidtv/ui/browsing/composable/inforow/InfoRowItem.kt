package org.jellyfin.androidtv.ui.browsing.composable.inforow

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.platform.LocalContext
import org.jellyfin.androidtv.util.isHandheldDevice
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.jellyfin.androidtv.ui.base.Icon
import org.jellyfin.androidtv.ui.base.LocalTextStyle
import org.jellyfin.androidtv.ui.base.ProvideTextStyle

internal val LocalCompactInfoRow = staticCompositionLocalOf { false }

/**
 * A single item in the [BaseItemInfoRow].
 */
@Composable
fun InfoRowItem(
	// Icon options
	icon: ImageVector? = null,
	iconTint: Color? = null,
	contentDescription: String?,
	// Styling
	colors: Pair<Color, Color> = InfoRowColors.Transparent,
	pill: Boolean = false,
	// Content
	content: @Composable RowScope.() -> Unit,
) {
	val (backgroundColor, foregroundColor) = colors
    val compact = LocalCompactInfoRow.current

	val modifier = when {
		compact && backgroundColor.alpha > 0f -> Modifier
			.background(backgroundColor, RoundedCornerShape(50))
			.padding(horizontal = 3.dp)

		backgroundColor.alpha > 0f -> Modifier
			.background(backgroundColor, if (pill) RoundedCornerShape(50) else RoundedCornerShape(3.dp))
			.padding(horizontal = if (pill) 7.dp else 5.dp)

		else -> Modifier
	}

	ProvideTextStyle(
		value = TextStyle(
			color = foregroundColor,
			fontSize = if (compact) 8.5.sp else if (backgroundColor.alpha > 0f) 10.sp else 16.sp,
			fontWeight = if (compact) FontWeight.Normal else if (backgroundColor.alpha > 0f) FontWeight.W600 else FontWeight.W500,
		)
	) {
		Row(
			horizontalArrangement = Arrangement.spacedBy(if (compact) 1.5.dp else 3.dp),
			verticalAlignment = Alignment.CenterVertically,
			modifier = if (compact) modifier.heightIn(min = 12.dp) else if (LocalContext.current.isHandheldDevice()) modifier.heightIn(min = 20.dp) else modifier.fillMaxHeight(),
		) {
			if (icon != null) {
				Icon(
					imageVector = icon,
					contentDescription = contentDescription,
					modifier = Modifier.size(if (compact) 7.5.dp else if (backgroundColor.alpha > 0f) 16.dp else 18.dp),
					tint = iconTint ?: LocalTextStyle.current.color,
				)
			}

			content()
		}
	}
}
