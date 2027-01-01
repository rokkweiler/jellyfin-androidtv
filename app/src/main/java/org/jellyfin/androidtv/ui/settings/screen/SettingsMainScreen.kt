package org.jellyfin.androidtv.ui.settings.screen

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.activity.compose.LocalActivity
import org.koin.compose.koinInject
import org.koin.compose.viewmodel.koinActivityViewModel
import org.jellyfin.androidtv.ui.settings.compat.SettingsViewModel
import org.jellyfin.androidtv.auth.repository.SessionRepository
import org.jellyfin.androidtv.ui.playback.MediaManager
import org.jellyfin.androidtv.ui.navigation.ActivityDestinations
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.ui.base.Icon
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.base.list.ListButton
import org.jellyfin.androidtv.ui.base.list.ListSection
import org.jellyfin.androidtv.ui.navigation.LocalRouter
import org.jellyfin.androidtv.ui.navigation.focus.focusKey
import org.jellyfin.androidtv.ui.settings.Routes
import org.jellyfin.androidtv.ui.settings.composable.SettingsColumn

@Composable
fun SettingsMainScreen() {
	val router = LocalRouter.current
    val viewModel = koinActivityViewModel<SettingsViewModel>()
    val library by viewModel.library.collectAsState()
    val activity = LocalActivity.current
    val sessions = koinInject<SessionRepository>()
    val mediaManager = koinInject<MediaManager>()

	SettingsColumn {
		item {
			ListSection(
				overlineContent = { Text(stringResource(R.string.app_name).uppercase()) },
				headingContent = { Text(stringResource(R.string.settings)) },
				captionContent = { Text(stringResource(R.string.settings_description)) },
			)
		}

        item {
            ListButton(
                leadingContent = { Icon(painterResource(R.drawable.ic_users), contentDescription = null) },
                headingContent = { Text(stringResource(R.string.lbl_switch_user)) },
                onClick = {
                    viewModel.hide()
                    mediaManager.clearAudioQueue()
                    sessions.destroyCurrentSession()
                    activity?.startActivity(ActivityDestinations.startup(activity))
                    activity?.finishAfterTransition()
                },
                modifier = Modifier.focusKey("switch_user")
            )
        }
        library?.let { current ->
            current.preferencesId?.let { prefs ->
                item {
                    ListSection(headingContent = { Text(current.title) })
                }
                item {
                    ListButton(
                        leadingContent = { Icon(painterResource(R.drawable.ic_settings), contentDescription = null) },
                        headingContent = { Text("Library settings") },
                        onClick = { router.push(Routes.LIBRARIES_DISPLAY, mapOf("itemId" to current.id, "displayPreferencesId" to prefs)) },
                        modifier = Modifier.focusKey("current_library_settings")
                    )
                }
            }
        }
		item {
			ListButton(
				leadingContent = { Icon(painterResource(R.drawable.ic_users), contentDescription = null) },
				headingContent = { Text(stringResource(R.string.pref_login)) },
				onClick = { router.push(Routes.AUTHENTICATION) },
				modifier = Modifier.focusKey(Routes.AUTHENTICATION),
			)
		}

		item {
			ListButton(
				leadingContent = { Icon(painterResource(R.drawable.ic_adjust), contentDescription = null) },
				headingContent = { Text(stringResource(R.string.pref_customization)) },
				onClick = { router.push(Routes.CUSTOMIZATION) },
				modifier = Modifier.focusKey(Routes.CUSTOMIZATION),
			)
		}

		// TODO: Temporarily added to root - should be accessed via customization screen instead
		item {
			ListButton(
				leadingContent = { Icon(painterResource(R.drawable.ic_photos), contentDescription = null) },
				headingContent = { Text(stringResource(R.string.pref_screensaver)) },
				onClick = { router.push(Routes.CUSTOMIZATION_SCREENSAVER) },
				modifier = Modifier.focusKey(Routes.CUSTOMIZATION_SCREENSAVER),
			)
		}

		item {
			ListButton(
				leadingContent = { Icon(painterResource(R.drawable.ic_next), contentDescription = null) },
				headingContent = { Text(stringResource(R.string.pref_playback)) },
				onClick = { router.push(Routes.PLAYBACK) },
				modifier = Modifier.focusKey(Routes.PLAYBACK),
			)
		}

		item {
			ListButton(
				leadingContent = { Icon(painterResource(R.drawable.ic_error), contentDescription = null) },
				headingContent = { Text(stringResource(R.string.pref_telemetry_category)) },
				onClick = { router.push(Routes.TELEMETRY) },
				modifier = Modifier.focusKey(Routes.TELEMETRY),
			)

		}

		item {
			ListButton(
				leadingContent = { Icon(painterResource(R.drawable.ic_star), contentDescription = null) },
				headingContent = { Text("Starr") },
				captionContent = { Text("Personal ratings and predictions") },
				onClick = { router.push(Routes.STARR) },
				modifier = Modifier.focusKey(Routes.STARR),
			)
		}

		item {
			AudioSyncUpdateButton()
		}

		item {
			AudioSyncAutoUpdateButton()
		}

		item {
			ListButton(
				leadingContent = { Icon(painterResource(R.drawable.ic_jellyfin), contentDescription = null) },
				headingContent = { Text(stringResource(R.string.pref_about_title)) },
				onClick = { router.push(Routes.ABOUT) },
				modifier = Modifier.focusKey(Routes.ABOUT),
			)
		}
	}
}
