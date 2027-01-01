package org.jellyfin.androidtv.ui.browsing

import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import androidx.leanback.app.RowsSupportFragment
import org.jellyfin.androidtv.util.isHandheldDevice

/** Keep Leanback's remote focus navigation on TVs, but do not re-center rows after touch scrolling. */
open class TouchRowsFragment : RowsSupportFragment() {
    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        if (requireContext().isHandheldDevice()) {
            verticalGridView.apply {
                setFocusSearchDisabled(true)
                isFocusable = false
                descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
                preserveFocusAfterLayout = false
                setPaddingRelative(0, paddingTop, 0, paddingBottom)
            }
        }
    }
}
