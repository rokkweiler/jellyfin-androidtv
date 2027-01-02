package org.jellyfin.androidtv.ui.itemdetail

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.sp
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.base.button.Button
import org.jellyfin.androidtv.ui.base.button.ButtonDefaults
import org.jellyfin.androidtv.ui.browsing.FilmsFragment
import org.jellyfin.androidtv.ui.home.HomeFragment
import org.jellyfin.androidtv.ui.navigation.Destination
import org.jellyfin.androidtv.ui.navigation.NavigationRepository
import org.jellyfin.androidtv.ui.search.SearchFragment
import org.jellyfin.androidtv.ui.shared.toolbar.LibraryTabCatalog
import org.jellyfin.androidtv.ui.shared.toolbar.MainToolbar
import org.jellyfin.androidtv.ui.shared.toolbar.MainToolbarActiveButton
import org.jellyfin.androidtv.ui.shared.toolbar.destination
import org.jellyfin.androidtv.ui.starr.StarrDiscoverFragment
import org.jellyfin.androidtv.ui.starr.StarrDownloadsFragment
import org.koin.compose.koinInject

/** Key in the arguments of a details page with the name to use in the breadcrumb of pages opened from it. */
const val DETAILS_TITLE = "DetailsTitle"

private val Destination.Fragment.tab: MainToolbarActiveButton?
	get() = when (fragment) {
		HomeFragment::class -> MainToolbarActiveButton.Home
		FilmsFragment::class -> arguments.getString("libraryId").let { id ->
			if (id == null) MainToolbarActiveButton.Films
			else MainToolbarActiveButton.Library(id, LibraryTabCatalog.titleOf(id) ?: "Films")
		}

		StarrDiscoverFragment::class -> MainToolbarActiveButton.Discover
		StarrDownloadsFragment::class -> MainToolbarActiveButton.Downloads
		SearchFragment::class -> MainToolbarActiveButton.Search
		else -> null
	}

private val Destination.Fragment.title: String
	get() = when (val tab = tab) {
		MainToolbarActiveButton.Home -> "Home"
		MainToolbarActiveButton.Films -> "Films"
		MainToolbarActiveButton.Discover -> "Discover"
		MainToolbarActiveButton.Downloads -> "Downloads"
		MainToolbarActiveButton.Search -> "Search"
		is MainToolbarActiveButton.Library -> tab.title
		else -> arguments.getString(DETAILS_TITLE) ?: "Back"
	}

/** The tab bar, with a breadcrumb that shows where the back button leads to. */
@Composable
private fun DetailsToolbar() {
	val navigation = koinInject<NavigationRepository>()
	val previous = remember { navigation.previousDestinations }

	MainToolbar(
		activeButton = previous.asReversed().firstNotNullOfOrNull { it.tab } ?: MainToolbarActiveButton.None,
		start = {
			Button(onClick = { navigation.goBack() }, colors = ButtonDefaults.colors()) {
				Text("‹  ${previous.last().title}", fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
			}
		},
		// Start over from the tab instead of adding it on top of this page
		onOpen = { tab -> navigation.reset(tab.destination() as? Destination.Fragment, true) },
	)
}

fun ComposeView.showDetailsToolbar() = setContent { DetailsToolbar() }
