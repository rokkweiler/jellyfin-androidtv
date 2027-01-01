package org.jellyfin.androidtv.ui.settings.compat

import androidx.lifecycle.ViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

data class LibraryToolbarContext(
    val fragment: org.jellyfin.androidtv.ui.browsing.BrowseGridFragment,
    val id: String,
    val title: String,
    val preferencesId: String?,
    val supportsUnwatched: Boolean,
    val unwatched: Boolean,
    val favorite: Boolean,
)

class SettingsViewModel : ViewModel() {
	private val _visible = MutableStateFlow(false)
	val visible get() = _visible.asStateFlow()

	private val _library = MutableStateFlow<LibraryToolbarContext?>(null)
    val library = _library.asStateFlow()

    fun setLibrary(context: LibraryToolbarContext) { _library.value = context }
    fun clearLibrary(fragment: org.jellyfin.androidtv.ui.browsing.BrowseGridFragment) {
        if (_library.value?.fragment === fragment) _library.value = null
    }

    fun show() {
		_visible.value = true
	}

	fun hide() {
		_visible.value = false
	}
}
