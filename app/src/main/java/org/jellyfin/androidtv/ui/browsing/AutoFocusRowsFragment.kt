package org.jellyfin.androidtv.ui.browsing

import android.os.Bundle
import android.view.View
import org.jellyfin.androidtv.util.isHandheldDevice

open class AutoFocusRowsFragment : TouchRowsFragment() {
	override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
		super.onViewCreated(view, savedInstanceState)

		if (!requireContext().isHandheldDevice()) verticalGridView.requestFocus()
	}
}
