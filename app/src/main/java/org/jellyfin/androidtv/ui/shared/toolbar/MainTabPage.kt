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
import org.jellyfin.androidtv.data.repository.UserViewsRepository
import org.jellyfin.androidtv.preference.LibraryPreferences
import org.jellyfin.androidtv.preference.PreferencesRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import org.jellyfin.sdk.model.api.CollectionType
import org.jellyfin.androidtv.integration.starr.StarrClient
import org.jellyfin.androidtv.ui.browsing.MainActivity
import org.jellyfin.androidtv.ui.navigation.Destinations
import org.jellyfin.androidtv.ui.navigation.NavigationRepository
import org.jellyfin.androidtv.util.isHandheldDevice
import org.koin.compose.koinInject

internal fun MainToolbarActiveButton.destination() = when (this) {
    MainToolbarActiveButton.Films -> Destinations.films
    is MainToolbarActiveButton.Library -> Destinations.libraryTab(id)
    MainToolbarActiveButton.Discover -> Destinations.starrDiscover
    MainToolbarActiveButton.Downloads -> Destinations.starrDownloads()
    MainToolbarActiveButton.Search -> Destinations.search()
    else -> Destinations.home
}

internal class MainTabState(val active: MainToolbarActiveButton, private val navigation: NavigationRepository) {
    val activeRequester = FocusRequester()
    var activeFocused by mutableStateOf(false)
    var tabs by mutableStateOf<List<MainToolbarActiveButton>>(emptyList())
    private var switching = false

    fun open(tab: MainToolbarActiveButton): Boolean {
        if (tab == active || switching) return false
        switching = true
        navigation.navigate(tab.destination(), replace = true)
        return true
    }

    fun shift(direction: Int): Boolean {
        val index = tabs.indexOfFirst { it == active || (it is MainToolbarActiveButton.Library && active is MainToolbarActiveButton.Library && it.id == active.id) }
        if (index < 0) return false
        return tabs.getOrNull(index + direction)?.let { open(it) } ?: false
    }
}

// A tab change replaces the fragment. Keep the last good catalog for this
// server/user so the next fragment can render every library immediately.
private object LibraryTabCatalog {
    private var profile: String? = null
    private var tabs: List<MainToolbarActiveButton.Library> = emptyList()

    fun read(key: String?): List<MainToolbarActiveButton.Library> {
        if (profile != key || key == null) { profile = key; tabs = emptyList() }
        return tabs
    }

    fun store(key: String?, value: List<MainToolbarActiveButton.Library>) {
        if (key != null && key == profile) tabs = value
    }
}

@Composable
internal fun rememberLibraryTabs(): List<MainToolbarActiveButton.Library> {
    val session by koinInject<SessionRepository>().currentSession.collectAsState()
    val views = koinInject<UserViewsRepository>()
    val preferences = koinInject<PreferencesRepository>()
    val revision by LibraryPreferences.tabRevision.collectAsState()
    val profile = StarrClient.profile(session)
    var tabs by remember(profile) { mutableStateOf(LibraryTabCatalog.read(profile)) }
    LaunchedEffect(profile, revision) {
        if (profile == null) return@LaunchedEffect
        try {
            tabs = views.views.first().filter { folder ->
                folder.displayPreferencesId?.let { id ->
                    try { preferences.loadLibraryPreferences(id)[LibraryPreferences.showInTabBar] }
                    catch (e: CancellationException) { throw e }
                    catch (_: Exception) { true }
                } ?: true
            }.map { folder -> MainToolbarActiveButton.Library(folder.id.toString(), libraryTabTitle(folder.name, folder.collectionType)) }
            LibraryTabCatalog.store(profile, tabs)
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { /* Keep the last known tabs. */ }
    }
    return tabs
}

internal fun libraryTabTitle(name: String?, type: CollectionType?): String =
    if (type == CollectionType.MOVIES && name.equals("Movies", true)) "Films" else name.orEmpty().ifBlank { "Library" }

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
    val libraries = rememberLibraryTabs()
    state.tabs = listOf(MainToolbarActiveButton.Home) + libraries +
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
