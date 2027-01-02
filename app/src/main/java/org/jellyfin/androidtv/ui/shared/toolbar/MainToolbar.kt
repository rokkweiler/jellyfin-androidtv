package org.jellyfin.androidtv.ui.shared.toolbar

import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImagePainter
import coil3.compose.rememberAsyncImagePainter
import kotlinx.coroutines.flow.filterNotNull
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.auth.repository.SessionRepository
import org.jellyfin.androidtv.auth.repository.UserRepository
import org.jellyfin.androidtv.integration.starr.StarrClient
import org.jellyfin.androidtv.ui.NowPlayingComposable
import org.jellyfin.androidtv.ui.base.Icon
import org.jellyfin.androidtv.ui.base.JellyfinTheme
import org.jellyfin.androidtv.ui.base.ProfilePicture
import org.jellyfin.androidtv.ui.base.ProvideTextStyle
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.base.button.Button
import org.jellyfin.androidtv.ui.base.button.ButtonDefaults
import org.jellyfin.androidtv.ui.base.button.IconButton
import org.jellyfin.androidtv.ui.base.button.IconButtonDefaults
import org.jellyfin.androidtv.ui.navigation.ActivityDestinations
import org.jellyfin.androidtv.ui.navigation.Destinations
import org.jellyfin.androidtv.ui.navigation.NavigationRepository
import org.jellyfin.androidtv.ui.playback.MediaManager
import org.jellyfin.androidtv.ui.settings.compat.SettingsViewModel
import org.jellyfin.androidtv.util.apiclient.getUrl
import org.jellyfin.androidtv.util.apiclient.primaryImage
import org.jellyfin.androidtv.util.isHandheldDevice
import org.jellyfin.sdk.api.client.ApiClient
import org.koin.compose.koinInject
import org.koin.compose.viewmodel.koinActivityViewModel

sealed interface MainToolbarActiveButton {
    data object User : MainToolbarActiveButton
    data object Home : MainToolbarActiveButton
    data object Films : MainToolbarActiveButton
    data class Library(val id: String, val title: String) : MainToolbarActiveButton
    data object Discover : MainToolbarActiveButton
    data object Downloads : MainToolbarActiveButton
    data object Search : MainToolbarActiveButton
    data object None : MainToolbarActiveButton
}

@Composable
fun MainToolbar(
	activeButton: MainToolbarActiveButton = MainToolbarActiveButton.None,
	actions: @Composable () -> Unit = {},
	start: @Composable () -> Unit = {},
	onOpen: ((MainToolbarActiveButton) -> Unit)? = null,
) {
	val userRepository = koinInject<UserRepository>()
	val api = koinInject<ApiClient>()

	// Prevent user image to disappear when signing out by skipping null values
	val currentUser by remember { userRepository.currentUser.filterNotNull() }.collectAsState(null)
	val userImage = remember(currentUser) { currentUser?.primaryImage?.getUrl(api) }

	MainToolbar(
		userImage = userImage,
		activeButton = activeButton,
		actions = actions,
		start = start,
		onOpen = onOpen,
	)
}

@Composable
private fun MainToolbar(
	userImage: String? = null,
	activeButton: MainToolbarActiveButton,
	actions: @Composable () -> Unit,
	start: @Composable () -> Unit,
	onOpen: ((MainToolbarActiveButton) -> Unit)?,
) {
	val focusRequester = remember { FocusRequester() }
    val tabState = LocalMainTabState.current
	val navigationRepository = koinInject<NavigationRepository>()
	val mediaManager = koinInject<MediaManager>()
	val sessionRepository = koinInject<SessionRepository>()
	val settingsViewModel = koinActivityViewModel<SettingsViewModel>()
    val library by settingsViewModel.library.collectAsState()
    val controls = library?.takeIf { activeButton is MainToolbarActiveButton.Library && it.id == activeButton.id }
	val activity = LocalActivity.current
	val context = LocalContext.current
	val handheld = context.isHandheldDevice()
	val session by sessionRepository.currentSession.collectAsState()
	val starrRevision by StarrClient.revision.collectAsState()
	val showDiscover = remember(context, session, starrRevision) { StarrClient.hasConnection(context, session) }
	val touchTarget = if (handheld) Modifier.sizeIn(minWidth = 40.dp, minHeight = 44.dp) else Modifier
	val activeButtonColors = ButtonDefaults.colors(
		containerColor = JellyfinTheme.colorScheme.buttonActive,
		contentColor = JellyfinTheme.colorScheme.onButtonActive,
	)

	Toolbar(
		modifier = Modifier
			.focusRestorer(focusRequester)
			.focusGroup(),
		start = start,
        balanced = false,
        center = {
            val libraries = if (tabState == null) rememberLibraryTabs() else emptyList()
            val tabList = tabState?.tabs ?: (listOf(MainToolbarActiveButton.Home) + libraries +
                (if (showDiscover) listOf(MainToolbarActiveButton.Discover, MainToolbarActiveButton.Downloads) else emptyList()) +
                MainToolbarActiveButton.Search)
            val tabs = tabList.map { tab ->
                when (tab) {
                    MainToolbarActiveButton.Home -> Triple(tab, stringResource(R.string.lbl_home), R.drawable.ic_house)
                    is MainToolbarActiveButton.Library -> Triple(tab, tab.title, R.drawable.ic_movie)
                    MainToolbarActiveButton.Films -> Triple(tab, "Films", R.drawable.ic_movie)
                    MainToolbarActiveButton.Discover -> Triple(tab, "Discover", R.drawable.ic_starr_sparkles)
                    MainToolbarActiveButton.Downloads -> Triple(tab, "Downloads", R.drawable.ic_starr_download)
                    else -> Triple(tab, stringResource(R.string.lbl_search), R.drawable.ic_search)
                }
            }
            ToolbarButtons(modifier = Modifier.horizontalScroll(rememberScrollState()).focusRequester(focusRequester), spacing = if (handheld) 3.dp else 4.dp) {
                tabs.forEach { (tab, title, icon) ->
                    val active = tab == activeButton || (tab is MainToolbarActiveButton.Library &&
                        activeButton is MainToolbarActiveButton.Library && tab.id == activeButton.id)
                    val modifier = if (active && tabState != null)
                        Modifier.focusRequester(tabState.activeRequester).onFocusChanged { tabState.activeFocused = it.isFocused }
                    else Modifier
                    val click: () -> Unit = {
                        if (onOpen != null) onOpen(tab)
                        else if (!active) {
                            if (tabState != null) tabState.open(tab)
                            else navigationRepository.navigate(tab.destination(), replace = true)
                        }
                    }
                    val colors = if (active) activeButtonColors else ButtonDefaults.colors()
                    if (handheld) IconButton(
                        onClick = click, modifier = modifier.sizeIn(minWidth = 36.dp, minHeight = 44.dp),
                        contentPadding = PaddingValues(6.dp), colors = colors,
                    ) {
                        Icon(ImageVector.vectorResource(icon), contentDescription = title)
                    } else ProvideTextStyle(JellyfinTheme.typography.default.copy(fontWeight = FontWeight.Bold)) {
                        Button(onClick = click, modifier = modifier, colors = colors) { Text(title) }
                    }
                }
            }
        },
		end = {
			ToolbarButtons(spacing = if (handheld) 0.dp else 3.dp) {
                actions()
                controls?.let { current ->
                    IconButton(onClick = { current.fragment.showSharedSort() }, modifier = Modifier.sizeIn(minWidth = 32.dp)) {
                        Icon(ImageVector.vectorResource(R.drawable.ic_sort), contentDescription = stringResource(R.string.lbl_sort_by))
                    }
                    if (current.supportsUnwatched) IconButton(onClick = { current.fragment.toggleSharedUnwatched() },
                        colors = if (current.unwatched) activeButtonColors else ButtonDefaults.colors(),
                        modifier = Modifier.sizeIn(minWidth = 32.dp)) {
                        Icon(ImageVector.vectorResource(R.drawable.ic_unwatch), contentDescription = stringResource(R.string.lbl_unwatched))
                    }
                    IconButton(onClick = { current.fragment.toggleSharedFavorite() },
                        colors = if (current.favorite) activeButtonColors else ButtonDefaults.colors(),
                        modifier = Modifier.sizeIn(minWidth = 32.dp)) {
                        Icon(ImageVector.vectorResource(R.drawable.ic_heart), contentDescription = stringResource(R.string.lbl_favorite))
                    }
                }
				IconButton(
					onClick = { settingsViewModel.show() },
					modifier = touchTarget,
				) {
					Icon(
						imageVector = ImageVector.vectorResource(R.drawable.ic_settings),
						contentDescription = stringResource(R.string.lbl_settings),
					)
				}

			}
		}
	)
}
