package org.jellyfin.androidtv.ui.shared.toolbar

import android.view.KeyEvent as AndroidKeyEvent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import org.jellyfin.androidtv.auth.repository.SessionRepository
import org.jellyfin.androidtv.integration.starr.StarrClient
import org.jellyfin.androidtv.ui.browsing.MainActivity
import org.jellyfin.androidtv.ui.navigation.Destinations
import org.jellyfin.androidtv.ui.navigation.NavigationRepository
import org.jellyfin.androidtv.util.isHandheldDevice
import org.koin.compose.koinInject

internal fun MainToolbarActiveButton.destination() = when (this) {
    MainToolbarActiveButton.Films -> Destinations.films
    MainToolbarActiveButton.Discover -> Destinations.starrDiscover
    MainToolbarActiveButton.Downloads -> Destinations.starrDownloads()
    MainToolbarActiveButton.Search -> Destinations.search()
    else -> Destinations.home
}

internal class MainTabState(val active: MainToolbarActiveButton, private val navigation: NavigationRepository) {
    val activeRequester = FocusRequester()
    var activeFocused by mutableStateOf(false)
    var tabs: List<MainToolbarActiveButton> = emptyList()
    private var switching = false

    fun open(tab: MainToolbarActiveButton): Boolean {
        if (tab == active || switching) return false
        switching = true
        navigation.navigate(tab.destination(), replace = true)
        return true
    }

    fun shift(direction: Int): Boolean {
        val index = tabs.indexOf(active)
        if (index < 0) return false
        return tabs.getOrNull(index + direction)?.let { open(it) } ?: false
    }
}

internal val LocalMainTabState = staticCompositionLocalOf<MainTabState?> { null }

@Composable
fun MainTabPage(active: MainToolbarActiveButton, content: @Composable ColumnScope.() -> Unit) {
    val context = LocalContext.current
    val handheld = context.isHandheldDevice()
    val navigation = koinInject<NavigationRepository>()
    val session by koinInject<SessionRepository>().currentSession.collectAsState()
    val revision by StarrClient.revision.collectAsState()
    val showStarr = remember(context, session, revision) { StarrClient.hasConnection(context, session) }
    val state = remember(active, navigation) { MainTabState(active, navigation) }
    state.tabs = listOf(MainToolbarActiveButton.Home, MainToolbarActiveButton.Films) +
        (if (showStarr) listOf(MainToolbarActiveButton.Discover, MainToolbarActiveButton.Downloads) else emptyList()) +
        MainToolbarActiveButton.Search
    val focusManager = LocalFocusManager.current
    val activity = LocalActivity.current as? MainActivity
    DisposableEffect(activity, state, handheld) {
        val edge: (Int) -> Boolean = { state.shift(it) }
        if (!handheld) activity?.mainTabEdge = edge
        onDispose { if (activity != null && activity.mainTabEdge === edge) activity.mainTabEdge = null }
    }
    BackHandler(enabled = !handheld && !state.activeFocused) {
        // Clear the native Leanback/Compose focus first, including focus on lower rows.
        focusManager.clearFocus(force = true)
        runCatching { state.activeRequester.requestFocus() }
    }
    CompositionLocalProvider(LocalMainTabState provides state) {
        Column(Modifier.fillMaxSize()) {
            MainToolbar(active)
            val modifier = if (handheld) Modifier else Modifier
                .onKeyEvent { event ->
                    val key = event.nativeKeyEvent
                    val dir = when (key.keyCode) {
                        AndroidKeyEvent.KEYCODE_DPAD_LEFT -> -1
                        AndroidKeyEvent.KEYCODE_DPAD_RIGHT -> 1
                        else -> 0
                    }
                    if (dir == 0 || key.action != AndroidKeyEvent.ACTION_DOWN) false
                    else {
                        val moved = focusManager.moveFocus(if (dir < 0) FocusDirection.Left else FocusDirection.Right)
                        moved || (key.repeatCount == 0 && state.shift(dir))
                    }
                }
                .focusProperties {
                    onExit = {
                        when (requestedFocusDirection) {
                            FocusDirection.Left -> { state.shift(-1); cancelFocusChange() }
                            FocusDirection.Right -> { state.shift(1); cancelFocusChange() }
                            else -> Unit
                        }
                    }
                }
                .focusGroup()
            Column(modifier.weight(1f).fillMaxWidth(), content = content)
        }
    }
}
