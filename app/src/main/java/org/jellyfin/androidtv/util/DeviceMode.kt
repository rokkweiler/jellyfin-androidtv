package org.jellyfin.androidtv.util

import android.content.Context
import android.content.pm.PackageManager

/**
 * Keep the normal Leanback layout and remote controls on TVs, regardless of
 * their screen orientation. Touchscreen phones/tablets use compact controls.
 */
fun Context.isHandheldDevice(): Boolean =
	!packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK) &&
		packageManager.hasSystemFeature(PackageManager.FEATURE_TOUCHSCREEN)
