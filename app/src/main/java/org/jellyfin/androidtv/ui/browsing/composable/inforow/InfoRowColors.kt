package org.jellyfin.androidtv.ui.browsing.composable.inforow

import androidx.compose.ui.graphics.Color

/**
 * Colors used in the [BaseItemInfoRow].
 */
object InfoRowColors {
	val Transparent = Color.Transparent to Color.White
	val Default = Color(0xB3FFFFFF) to Color.Black
	val Green = Color(0xB3089562) to Color.White
	val Red = Color(0xB3F2364D) to Color.White

	// Ratings, with a darker shade of the icon as background
	val Starr = Color(0xFF362B57) to Color.White
	val Community = Color(0xFF57481A) to Color.White
	val Fresh = Color(0xFF5E2118) to Color.White
	val Rotten = Color(0xFF2C4A1E) to Color.White
	val Personal = Color(0xFF1F4060) to Color.White
	val Neutral = Color(0xFF3F4350) to Color.White
}
