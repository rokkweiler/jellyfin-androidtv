package org.jellyfin.androidtv.ui.starr

import android.os.Bundle
import android.app.AlertDialog
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.vectorResource
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.ui.base.Icon
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.clickable
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.input.key.onPreviewKeyEvent
import android.view.KeyEvent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.fragment.app.Fragment
import androidx.fragment.compose.content
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.jellyfin.androidtv.data.service.BackgroundService
import org.jellyfin.androidtv.integration.starr.StarrDownload
import org.jellyfin.androidtv.integration.starr.StarrDownloadQueue
import org.jellyfin.androidtv.integration.starr.StarrDownloads
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.navigation.Destinations
import org.jellyfin.androidtv.ui.navigation.NavigationRepository
import org.jellyfin.androidtv.ui.shared.toolbar.MainTabPage
import org.jellyfin.androidtv.ui.shared.toolbar.MainToolbarActiveButton
import org.jellyfin.androidtv.util.isHandheldDevice
import org.koin.android.ext.android.inject
import java.util.Locale

class StarrDownloadsFragment : Fragment() {
    private val navigation by inject<NavigationRepository>()
    private val background by inject<BackgroundService>()

    override fun onResume() {
        super.onResume()
        background.clearBackgrounds()
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?) = content {
        val context = LocalContext.current
        val handheld = context.isHandheldDevice()
        val scope = rememberCoroutineScope()
        val grid = rememberLazyGridState()
        var queue by remember { mutableStateOf<StarrDownloadQueue?>(null) }
        var error by remember { mutableStateOf<String?>(null) }
        var actionError by remember { mutableStateOf<String?>(null) }
        var pending by remember { mutableStateOf<String?>(null) }
        var flipped by rememberSaveable { mutableStateOf<String?>(null) }
        val selectedVariants = remember { mutableStateMapOf<String, String>() }
        var targetShown by rememberSaveable { mutableStateOf(false) }
        val imageLoader = org.koin.compose.koinInject<coil3.ImageLoader>()
        val targetId = arguments?.getLong("movieId") ?: 0
        val targetHash = arguments?.getString("hash")

        LaunchedEffect(Unit) {
            while (true) {
                try {
                    queue = stableQueue(queue, StarrDownloads.snapshot(context))
                    error = null
                    if (!targetShown) {
                        val groups = downloadGroups(queue?.items.orEmpty())
                        val target = groups.indexOfFirst { group -> group.any {
                            it.hash == targetHash || (targetId > 0 && it.film?.id == targetId)
                        } }
                        if (target >= 0) {
                            val group = groups[target]
                            flipped = group.first().groupKey()
                            targetHash?.let { hash -> if (group.any { it.hash == hash }) selectedVariants[group.first().groupKey()] = hash }
                            grid.scrollToItem(target)
                            targetShown = true
                        }
                    }
                } catch (e: CancellationException) { throw e }
                catch (e: Exception) {
                    error = e.message ?: "Could not load downloads."
                }
                delay(4000)
            }
        }

        MainTabPage(MainToolbarActiveButton.Downloads) {
            BackHandler(enabled = flipped != null) { flipped = null }
            Column(Modifier.fillMaxSize().padding(horizontal = if (handheld) 8.dp else 24.dp)) {
                val data = queue
                val groups = downloadGroups(data?.items.orEmpty())
                Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("${formatBytes(data?.speed)}/s", color = Color.White, fontSize = if (handheld) 15.sp else 20.sp)
                    Text("${formatBytes(data?.free)} free", color = Color.White, fontSize = if (handheld) 15.sp else 20.sp)
                    Text(data?.let { "${groups.size} films · ${it.count} downloads" } ?: "Downloads", color = Color.White,
                        fontSize = if (handheld) 15.sp else 20.sp)
                }
                error?.let { Text(if (data == null) it else "Updates unavailable • last known progress", color = Color.White) }
                actionError?.let { Text(it, color = Color.White) }
                if (data == null && error == null) Text("Loading downloads…", color = Color.White)
                if (data != null && data.items.isEmpty()) Text("No downloads", color = Color.White)
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(if (handheld) 130.dp else 112.dp),
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    state = grid,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(top = 6.dp, bottom = 12.dp),
                ) {
                    items(groups, key = { it.first().groupKey() }, span = { group ->
                        GridItemSpan(if (flipped == group.first().groupKey()) minOf(2, maxLineSpan) else 1)
                    }) { group ->
                        val main = group.first()
                        val key = main.groupKey()
                        val item = if (flipped == key) group.firstOrNull { it.hash == selectedVariants[key] } ?: main else main
                        DownloadPoster(
                            item = item,
                            imageLoader = imageLoader,
                            flipped = flipped == key,
                            variants = group,
                            current = main,
                            onVariant = { selectedVariants[key] = it.hash },
                            onFlip = { flipped = if (flipped == key) null else key },
                            onOpen = { flipped = if (flipped == key) null else key },
                            onInfo = { group.firstNotNullOfOrNull { it.film }?.let { navigation.navigate(Destinations.starrDetails(it.json)) } },
                            enabled = data?.controls == true && error == null && pending == null,
                            busy = pending == item.hash,
                            onDelete = {
                                if (data?.deletion != true) {
                                    AlertDialog.Builder(context).setTitle("Delete downloads")
                                        .setMessage("Enable Jellyfin deletion in Starr Settings first.")
                                        .setPositiveButton("OK", null).show()
                                } else if (pending == null && error == null) {
                                    pending = item.hash
                                    actionError = null
                                    scope.launch {
                                        try {
                                            val choices = StarrDownloads.deletePlan(context, item.hash)
                                            if (choices.isEmpty()) throw IllegalStateException("No safe deletion choices.")
                                            val labels = choices.map { option ->
                                                val manager = option.manager.replaceFirstChar { it.uppercase() }
                                                when (option.action) {
                                                    "all" -> "Remove from $manager + delete all ${option.count} downloads"
                                                    "remove" -> "Remove from $manager + delete this download"
                                                    else -> "Delete this download"
                                                }
                                            }.toTypedArray()
                                            AlertDialog.Builder(context).setTitle(item.title)
                                                .setItems(labels) { _, index ->
                                                    val choice = choices[index]
                                                    val message = if (choice.action == "files") "Permanently delete this download and its files?"
                                                    else if (choice.manager == "sonarr") "Remove the entire series from Sonarr and delete ${choice.count} download(s)? Imported library files are kept."
                                                    else "Remove the film from Radarr and delete ${choice.count} download(s)? Imported library files are kept."
                                                    AlertDialog.Builder(context).setTitle("Confirm deletion")
                                                        .setMessage(message).setNegativeButton("Cancel", null)
                                                        .setPositiveButton("Delete") { _, _ ->
                                                            if (pending != null) return@setPositiveButton
                                                            pending = item.hash
                                                            scope.launch {
                                                                try {
                                                                    StarrDownloads.delete(context, choice.token)
                                                                    flipped = null
                                                                    queue = stableQueue(queue, StarrDownloads.snapshot(context))
                                                                } catch (e: CancellationException) { throw e }
                                                                catch (_: Exception) { actionError = "Deletion not fully confirmed. Check Starr before retrying." }
                                                                finally { pending = null }
                                                            }
                                                        }.show()
                                                }.setNegativeButton("Cancel", null).show()
                                        } catch (e: CancellationException) { throw e }
                                        catch (_: Exception) { actionError = "Could not prepare safe deletion. Refresh the queue." }
                                        finally { pending = null }
                                    }
                                }
                            },
                            onPower = {
                                if (pending == null && error == null && data?.controls == true) {
                                    pending = item.hash
                                    actionError = null
                                    scope.launch {
                                        try {
                                            StarrDownloads.power(context, item.hash, item.paused)
                                            queue = stableQueue(queue, StarrDownloads.snapshot(context))
                                        } catch (e: CancellationException) { throw e }
                                        catch (e: Exception) { actionError = e.message ?: "Could not change download." }
                                        finally { pending = null }
                                    }
                                }
                            },
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DownloadPoster(
    item: StarrDownload,
    imageLoader: coil3.ImageLoader,
    flipped: Boolean,
    variants: List<StarrDownload>,
    current: StarrDownload,
    onVariant: (StarrDownload) -> Unit,
    onFlip: () -> Unit,
    onOpen: () -> Unit,
    onInfo: () -> Unit,
    enabled: Boolean,
    busy: Boolean,
    onPower: () -> Unit,
    onDelete: () -> Unit,
) {
    val shape = RoundedCornerShape(7.dp)
    var focused by remember { mutableStateOf(false) }
    var okDown by remember { mutableStateOf(false) }
    var selectedAction by remember(flipped) { mutableIntStateOf(0) }
    val statusColor = when {
        item.paused || item.status.lowercase() in setOf("stopped", "error", "replaced") -> Color(0xFFE5757D)
        item.status.lowercase() in setOf("waiting", "queued", "deferred", "busy") -> Color(0xFFFFB366)
        else -> Color(0xFFB39DFF)
    }
    val trackColor = when (statusColor) {
        Color(0xFFE5757D) -> Color(0xFF682C36)
        Color(0xFFFFB366) -> Color(0xFF74471D)
        else -> Color(0xFF41305E)
    }
    val actions = (if (variants.any { it.film != null }) listOf("Info") else emptyList()) +
        (if (variants.size > 1) listOf("Copies") else emptyList()) + listOf(if (item.paused) "Start" else "Stop", "Delete")
    val context = LocalContext.current
    fun chooseCopy() {
        val names = variants.mapIndexed { index, copy ->
            val label = if (index == 0) "Current" else "Earlier $index"
            "$label · ${(copy.progress * 100).toInt()}% · ${copy.status}\n${copy.name}"
        }.toTypedArray()
        AlertDialog.Builder(context).setTitle("Download copies")
            .setSingleChoiceItems(names, variants.indexOfFirst { it.hash == item.hash }) { dialog, index ->
                onVariant(variants[index])
                dialog.dismiss()
            }.setNegativeButton("Cancel", null).show()
    }
    fun activate() {
        if (!flipped) onOpen()
        else when (actions.getOrNull(selectedAction)) {
            "Info" -> onInfo()
            "Copies" -> chooseCopy()
            "Delete" -> if (!busy) onDelete()
            else -> if (enabled) onPower()
        }
    }
    val reveal by animateFloatAsState(if (flipped) 1f else 0f, tween(220), label = "downloadDetails")
    Column(Modifier
        .onFocusChanged { focused = it.hasFocus; if (!focused) okDown = false }
        .onPreviewKeyEvent { event ->
            val key = event.nativeKeyEvent
            if (flipped && key.action == KeyEvent.ACTION_DOWN &&
                key.keyCode in setOf(KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT)) {
                val next = selectedAction + if (key.keyCode == KeyEvent.KEYCODE_DPAD_LEFT) -1 else 1
                if (next in actions.indices) { selectedAction = next; true } else false
            } else if (key.keyCode !in setOf(KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER)) false
            else {
                if (key.action == KeyEvent.ACTION_DOWN && key.repeatCount == 0) okDown = true
                if (key.action == KeyEvent.ACTION_UP) {
                    val press = okDown && !key.isCanceled
                    okDown = false
                    if (press) {
                        if (key.eventTime - key.downTime >= 450L) onFlip() else activate()
                    }
                }
                true
            }
        }
        .border(2.dp, if (focused) Color.White else Color.Transparent, shape)
        .combinedClickable(onClick = onOpen, onLongClick = onFlip)) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val sideBySide = flipped && maxWidth >= 210.dp
            val posterWidth = if (sideBySide) (maxWidth - 8.dp) / 2 else maxWidth
            Column {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(Modifier.width(posterWidth).aspectRatio(2f / 3f).clip(shape).background(Color(0xFF25282D))) {
                        Text(current.title, color = Color.White, modifier = Modifier.align(Alignment.Center).padding(8.dp),
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                        (current.posterUrl ?: variants.firstNotNullOfOrNull { it.posterUrl })?.let {
                            coil3.compose.AsyncImage(model = it, imageLoader = imageLoader, contentDescription = item.title,
                                contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                        }
                    }
                    if (sideBySide) DownloadInfo(item, variants, actions, selectedAction, focused, enabled, busy, statusColor,
                        Modifier.weight(1f).height(posterWidth * 1.5f).graphicsLayer { alpha = reveal },
                        onInfo, ::chooseCopy, onPower, onDelete)
                }
                if (flipped && !sideBySide) DownloadInfo(item, variants, actions, selectedAction, focused, enabled, busy, statusColor,
                    Modifier.fillMaxWidth().heightIn(min = 150.dp).graphicsLayer { alpha = reveal }, onInfo, ::chooseCopy, onPower, onDelete)
                Row(Modifier.width(posterWidth).padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f).height(4.dp).clip(RoundedCornerShape(2.dp)).background(trackColor)) {
                        Box(Modifier.fillMaxWidth(item.progress).fillMaxHeight().background(statusColor))
                    }
                    Text("${(item.progress * 100).toInt()}%", color = statusColor, fontSize = 10.sp, modifier = Modifier.padding(start = 4.dp))
                }
            }
        }
    }
}

@Composable
private fun DownloadInfo(
    item: StarrDownload, variants: List<StarrDownload>, actions: List<String>, selected: Int, focused: Boolean,
    enabled: Boolean, busy: Boolean, statusColor: Color, modifier: Modifier,
    onInfo: () -> Unit, onCopies: () -> Unit, onPower: () -> Unit, onDelete: () -> Unit,
) {
    Column(modifier.clip(RoundedCornerShape(7.dp)).background(Color(0xFF25282D)).padding(7.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(item.title, color = Color.White, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (variants.size > 1) {
            Text(if (variants.first().hash == item.hash) "Current download" else "Earlier download ${variants.indexOfFirst { it.hash == item.hash }}",
                color = Color.White, fontSize = 9.sp)
            Text(variants.joinToString(" · ") { (if (it.hash == item.hash) "›" else "") +
                "${(it.progress * 100).toInt()}% ${it.status}" }, color = Color.White.copy(alpha = .7f), fontSize = 9.sp, maxLines = 2)
        }
        Text(item.status.replaceFirstChar { it.uppercase() }, color = statusColor, fontSize = 10.sp)
        Text("${formatBytes(item.speed)}/s", color = Color.White, fontSize = 14.sp)
        Text("${formatBytes(item.size)} · ${formatBytes(item.left)} left", color = Color.White, fontSize = 10.sp)
        if (item.quality.isNotBlank()) Text(item.quality, color = Color.White, fontSize = 10.sp)
        if (item.eta != null) Text("ETA ${item.eta / 3600}h ${item.eta / 60 % 60}m", color = Color.White, fontSize = 10.sp)
        Text(item.name, color = Color.White.copy(alpha = .65f), fontSize = 9.sp, modifier = Modifier.weight(1f), overflow = TextOverflow.Ellipsis)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            actions.forEachIndexed { index, action ->
                val allowed = !busy && (action == "Info" || action == "Delete" || action == "Copies" || enabled)
                Box(Modifier.weight(1f).height(29.dp).clip(RoundedCornerShape(5.dp))
                    .background(if (focused && selected == index) Color(0xFF6650A4) else Color(0xFF45454B))
                    .focusProperties { canFocus = false }.clickable(enabled = allowed) {
                        when (action) { "Info" -> onInfo(); "Copies" -> onCopies(); "Delete" -> onDelete(); else -> onPower() }
                    }, contentAlignment = Alignment.Center) {
                    if (action == "Delete") Icon(ImageVector.vectorResource(R.drawable.ic_trash), contentDescription = "Delete download",
                        modifier = Modifier.size(16.dp), tint = Color.White)
                    else Text(action, fontSize = 10.sp, color = Color.White)
                }
            }
        }
    }
}

private fun StarrDownload.groupKey() = film?.id?.let { "film:$it" } ?: group

private fun downloadGroups(items: List<StarrDownload>): List<List<StarrDownload>> {
    // Starr's exact replacement grouping also covers records without a poster.
    val byGroup = items.groupBy { it.group }
    val linked = byGroup.values.flatMap { members ->
        val id = members.mapNotNull { it.film?.id }.distinct().singleOrNull()
        members.map { (id?.let { "film:$it" } ?: it.groupKey()) to it }
    }
    return linked.groupBy({ it.first }, { it.second }).values.map { group ->
        group.sortedWith(compareByDescending<StarrDownload> { it.status != "replaced" }
            .thenByDescending { it.hash == it.group }.thenByDescending { it.progress })
    }
}

private fun stableQueue(previous: StarrDownloadQueue?, latest: StarrDownloadQueue): StarrDownloadQueue {
    if (previous == null) return latest
    val fresh = latest.items.associateBy { it.hash }
    val existing = previous.items.mapNotNull { fresh[it.hash] }
    val old = existing.map { it.hash }.toSet()
    return latest.copy(items = existing + latest.items.filterNot { it.hash in old })
}

private fun formatBytes(bytes: Long?): String {
    if (bytes == null || bytes < 0) return "—"
    var value = bytes.toDouble()
    val units = listOf("B", "KB", "MB", "GB", "TB")
    var index = 0
    while (value >= 1024 && index < units.lastIndex) { value /= 1024; index++ }
    return String.format(Locale.UK, if (index == 0) "%.0f %s" else "%.1f %s", value, units[index])
}
