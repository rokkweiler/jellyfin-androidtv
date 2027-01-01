package org.jellyfin.androidtv.ui.shared.toolbar

import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.focusGroup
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

enum class MainToolbarActiveButton {
	User,
	Home,
	Films,
	Discover,
	Downloads,
	Search,

	None,
}

@Composable
fun MainToolbar(
	activeButton: MainToolbarActiveButton = MainToolbarActiveButton.None,
) {
	val userRepository = koinInject<UserRepository>()
	val api = koinInject<ApiClient>()

	// Prevent user image to disappear when signing out by skipping null values
	val currentUser by remember { userRepository.currentUser.filterNotNull() }.collectAsState(null)
	val userImage = remember(currentUser) { currentUser?.primaryImage?.getUrl(api) }

	MainToolbar(
		userImage = userImage,
		activeButton = activeButton,
	)
}

@Composable
private fun MainToolbar(
	userImage: String? = null,
	activeButton: MainToolbarActiveButton,
) {
	val focusRequester = remember { FocusRequester() }
    val tabState = LocalMainTabState.current
	val navigationRepository = koinInject<NavigationRepository>()
	val mediaManager = koinInject<MediaManager>()
	val sessionRepository = koinInject<SessionRepository>()
	val settingsViewModel = koinActivityViewModel<SettingsViewModel>()
	val activity = LocalActivity.current
	val context = LocalContext.current
	val handheld = context.isHandheldDevice()
	val session by sessionRepository.currentSession.collectAsState()
	val starrRevision by StarrClient.revision.collectAsState()
	val showDiscover = remember(context, session, starrRevision) { StarrClient.hasConnection(context, session) }
	val touchTarget = if (handheld) Modifier.sizeIn(minWidth = if (showDiscover) 42.dp else 48.dp, minHeight = 48.dp) else Modifier
	val activeButtonColors = ButtonDefaults.colors(
		containerColor = JellyfinTheme.colorScheme.buttonActive,
		contentColor = JellyfinTheme.colorScheme.onButtonActive,
	)

	Toolbar(
		modifier = Modifier
			.focusRestorer(focusRequester)
			.focusGroup(),
		start = {
			ToolbarButtons {
				val userImagePainter = rememberAsyncImagePainter(userImage)
				val userImageState by userImagePainter.state.collectAsState()
				val userImageVisible = userImageState is AsyncImagePainter.State.Success

				IconButton(
					onClick = {
						if (activeButton != MainToolbarActiveButton.User) {
							mediaManager.clearAudioQueue()
							sessionRepository.destroyCurrentSession()

							// Open login activity
							activity?.startActivity(ActivityDestinations.startup(activity))
							activity?.finishAfterTransition()
						}
					},
					modifier = touchTarget,
					colors = if (activeButton == MainToolbarActiveButton.User) activeButtonColors else ButtonDefaults.colors(),
					contentPadding = if (userImageVisible) PaddingValues(3.dp) else IconButtonDefaults.ContentPadding,
				) {
					ProfilePicture(
						url = userImage,
						contentDescription = stringResource(R.string.lbl_switch_user),
						modifier = Modifier
							.aspectRatio(1f)
							.clip(IconButtonDefaults.Shape)
					)
				}

				if (!handheld) NowPlayingComposable(
					onFocusableChange = {},
				)
			}
		},
        center = {
            val tabs = listOf(
                Triple(MainToolbarActiveButton.Home, stringResource(R.string.lbl_home), R.drawable.ic_house),
                Triple(MainToolbarActiveButton.Films, "Films", R.drawable.ic_movie),
            ) + (if (showDiscover) listOf(
                Triple(MainToolbarActiveButton.Discover, "Discover", R.drawable.ic_starr_sparkles),
                Triple(MainToolbarActiveButton.Downloads, "Downloads", R.drawable.ic_starr_download),
            ) else emptyList()) + listOf(
                Triple(MainToolbarActiveButton.Search, stringResource(R.string.lbl_search), R.drawable.ic_search),
            )
            ToolbarButtons(modifier = Modifier.focusRequester(focusRequester), spacing = if (handheld) 3.dp else 8.dp) {
                tabs.forEach { (tab, title, icon) ->
                    val active = tab == activeButton
                    val modifier = if (active && tabState != null)
                        Modifier.focusRequester(tabState.activeRequester).onFocusChanged { tabState.activeFocused = it.isFocused }
                    else Modifier
                    val click: () -> Unit = {
                        if (!active) {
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
			ToolbarButtons {
				IconButton(
					onClick = { settingsViewModel.show() },
					modifier = touchTarget,
				) {
					Icon(
						imageVector = ImageVector.vectorResource(R.drawable.ic_settings),
						contentDescription = stringResource(R.string.lbl_settings),
					)
				}

				ToolbarClock()
			}
		}
	)
}
