package org.jellyfin.androidtv.ui.starr

import android.app.AlertDialog
import android.content.Context
import android.os.Bundle
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.ViewGroup
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.fragment.app.Fragment
import androidx.fragment.compose.content
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.data.service.BackgroundService
import org.jellyfin.androidtv.integration.starr.StarrDownload
import org.jellyfin.androidtv.integration.starr.StarrDownloadQueue
import org.jellyfin.androidtv.integration.starr.StarrDownloads
import org.jellyfin.androidtv.ui.base.Icon
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.browsing.composable.inforow.InfoRowColors
import org.jellyfin.androidtv.ui.browsing.composable.inforow.InfoRowItem
import org.jellyfin.androidtv.ui.browsing.composable.inforow.LocalCompactInfoRow
import org.jellyfin.androidtv.ui.navigation.Destinations
import org.jellyfin.androidtv.ui.navigation.NavigationRepository
import org.jellyfin.androidtv.ui.poster.PosterCard
import org.jellyfin.androidtv.ui.poster.PosterGrid
import org.jellyfin.androidtv.ui.poster.PosterGridLayout
import org.jellyfin.androidtv.ui.poster.PosterGridState
import org.jellyfin.androidtv.ui.poster.PosterImage
import org.jellyfin.androidtv.ui.poster.PosterTitle
import org.jellyfin.androidtv.ui.shared.toolbar.MainTabPage
import org.jellyfin.androidtv.ui.shared.toolbar.MainToolbarActiveButton
import org.koin.android.ext.android.inject
import java.util.Locale

private const val ACTION_INFO = 0
private const val ACTION_POWER = 1
private const val ACTION_DELETE = 2
private val progressHeight = 16.dp

class StarrDownloadsFragment : Fragment() {
    private val navigation by inject<NavigationRepository>()
    private val background by inject<BackgroundService>()

    // Kept while a film is opened
    private val gridState = PosterGridState()
    private var queue by mutableStateOf<StarrDownloadQueue?>(null)
    private var targetShown = false

    private var error by mutableStateOf<String?>(null)
    private var actionError by mutableStateOf<String?>(null)
    private var pending by mutableStateOf<String?>(null)
    private val selectedVariants = mutableStateMapOf<String, String>()
    private var selectedGroup: String? = null
    private var selectedAction by mutableIntStateOf(ACTION_INFO)

    override fun onResume() {
        super.onResume()
        background.clearBackgrounds()
    }

    private fun List<StarrDownload>.shown(): StarrDownload = firstOrNull { it.hash == selectedVariants[first().groupKey()] } ?: first()

    private suspend fun refresh(context: Context) {
        queue = stableQueue(queue, StarrDownloads.snapshot(context))
        error = null
        if (targetShown) return

        // Opened for a specific download
        val targetId = arguments?.getLong("movieId") ?: 0
        val targetHash = arguments?.getString("hash")
        val groups = downloadGroups(queue?.items.orEmpty())
        val target = groups.indexOfFirst { group -> group.any {
            it.hash == targetHash || (targetId > 0 && it.film?.id == targetId)
        } }
        if (target >= 0) {
            val group = groups[target]
            targetHash?.let { hash -> if (group.any { it.hash == hash }) selectedVariants[group.first().groupKey()] = hash }
            targetShown = true
            gridState.focus(target)
        }
    }

    private fun openInfo(group: List<StarrDownload>) {
        val film = group.firstNotNullOfOrNull { it.film }
        if (film != null) navigation.navigate(Destinations.starrDetails(film.json))
        else Toast.makeText(requireContext(), "No film page for this download", Toast.LENGTH_SHORT).show()
    }

    private fun chooseCopy(group: List<StarrDownload>) {
        if (group.size < 2) return
        val names = group.mapIndexed { index, copy ->
            "${if (index == 0) "Current" else "Earlier $index"} · ${(copy.progress * 100).toInt()}% · ${copy.status}"
        }.toTypedArray()
        AlertDialog.Builder(requireContext()).setTitle("Download copies")
            .setSingleChoiceItems(names, group.indexOf(group.shown())) { dialog, index ->
                selectedVariants[group.first().groupKey()] = group[index].hash
                dialog.dismiss()
            }.setNegativeButton("Cancel", null).show()
    }

    private fun power(item: StarrDownload) {
        val context = requireContext()
        if (pending != null || error != null || queue?.controls != true) return
        pending = item.hash
        actionError = null
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                StarrDownloads.power(context, item.hash, item.paused)
                queue = stableQueue(queue, StarrDownloads.snapshot(context))
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { actionError = e.message ?: "Could not change download." }
            finally { pending = null }
        }
    }

    private fun delete(item: StarrDownload) {
        val context = requireContext()
        val scope = viewLifecycleOwner.lifecycleScope
        if (queue?.deletion != true) {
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
                                            queue = stableQueue(queue, StarrDownloads.snapshot(context))
                                            gridState.focus()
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
    }

    private fun activate(group: List<StarrDownload>, action: Int) = when (action) {
        ACTION_POWER -> power(group.shown())
        ACTION_DELETE -> delete(group.shown())
        else -> openInfo(group)
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?) = content {
        val context = LocalContext.current
        val layout = remember { PosterGridLayout.load(context) }

        LaunchedEffect(Unit) {
            while (true) {
                try { refresh(context) }
                catch (e: CancellationException) { throw e }
                catch (e: Exception) { error = e.message ?: "Could not load downloads." }
                delay(4000)
            }
        }

        MainTabPage(MainToolbarActiveButton.Downloads) {
            val data = queue
            val groups = remember(data) { downloadGroups(data?.items.orEmpty()) }

            Box(Modifier.weight(1f).fillMaxWidth()) {
                if (groups.isEmpty()) Text(
                    text = if (data != null) "No downloads" else error ?: "Loading downloads…",
                    color = Color.White,
                    modifier = Modifier.align(Alignment.Center),
                ) else PosterGrid(
                    items = groups,
                    state = gridState,
                    layout = layout,
                    footerHeight = progressHeight,
                    key = { it.first().groupKey() },
                    onSelect = { group ->
                        val key = group.first().groupKey()
                        if (selectedGroup != key) selectedAction = ACTION_INFO
                        selectedGroup = key
                    },
                    onClick = { activate(it, selectedAction) },
                    onLongClick = ::chooseCopy,
                    onKey = { _, event ->
                        // Step through the buttons before moving to the next poster. Holding the key skips them.
                        val key = event.nativeKeyEvent
                        val step = when (key.keyCode) {
                            KeyEvent.KEYCODE_DPAD_LEFT -> -1
                            KeyEvent.KEYCODE_DPAD_RIGHT -> 1
                            else -> 0
                        }
                        val next = selectedAction + step
                        if (step != 0 && key.action == KeyEvent.ACTION_DOWN && key.repeatCount == 0 && next in ACTION_INFO..ACTION_DELETE) {
                            selectedAction = next
                            true
                        } else false
                    },
                ) { group, focused, size ->
                    val item = group.shown()
                    PosterCard(
                        focused = focused,
                        size = size,
                        detailsMaxHeight = 1f,
                        details = {
                            DownloadDetails(
                                item = item,
                                title = group.first().title,
                                selectedAction = selectedAction,
                                busy = pending == item.hash,
                                onAction = { activate(group, it) },
                            )
                        },
                        footer = { DownloadProgress(group.first()) },
                    ) {
                        PosterImage(
                            url = group.firstNotNullOfOrNull { it.cardPosterUrl },
                            title = group.first().title,
                        )
                    }
                }
            }

            val message = actionError ?: error?.takeIf { data != null }?.let { "Updates unavailable • last known progress" }
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                if (message != null) Text(message, color = Color.White, fontSize = 13.sp)
                else {
                    Text("${formatBytes(data?.speed)}/s", color = Color.White, fontSize = 13.sp)
                    Text("${formatBytes(data?.free)} free", color = Color.White, fontSize = 13.sp)
                    Text(data?.let { "${groups.size} films · ${it.count} downloads" }.orEmpty(), color = Color.White, fontSize = 13.sp)
                }
            }
        }
    }
}

private val StarrDownload.statusColor
    get() = when {
        paused || status.lowercase() in setOf("stopped", "error", "replaced") -> Color(0xFFE5757D)
        status.lowercase() in setOf("waiting", "queued", "deferred", "busy") -> Color(0xFFFFB366)
        else -> Color(0xFFB39DFF)
    }

@Composable
private fun DownloadProgress(item: StarrDownload) {
    val color = item.statusColor
    Row(Modifier.fillMaxWidth().height(progressHeight), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f).height(4.dp).clip(RoundedCornerShape(2.dp)).background(color.copy(alpha = .3f))) {
            Box(Modifier.fillMaxWidth(item.progress).fillMaxHeight().background(color))
        }
        Text("${(item.progress * 100).toInt()}%", color = color, fontSize = 10.sp, modifier = Modifier.padding(start = 4.dp))
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ColumnScope.DownloadDetails(
    item: StarrDownload,
    title: String,
    selectedAction: Int,
    busy: Boolean,
    onAction: (Int) -> Unit,
) {
    PosterTitle(title)
    // Same text style as the film info on other posters
    CompositionLocalProvider(LocalCompactInfoRow provides true) {
        FlowRow(
            modifier = Modifier.weight(1f, fill = false),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(1.dp),
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            InfoRowItem(contentDescription = "Size") { Text(formatBytes(item.size)) }
            InfoRowItem(contentDescription = "Speed") { Text("${formatBytes(item.speed)}/s") }
            InfoRowItem(contentDescription = "Left") { Text("${formatBytes(item.left)} left") }
            if (item.quality.isNotBlank()) InfoRowItem(contentDescription = "Quality", colors = InfoRowColors.Default) { Text(item.quality) }
        }
    }
    Row(Modifier.fillMaxWidth().padding(top = 2.dp), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        for (action in ACTION_INFO..ACTION_DELETE) Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .weight(1f)
                .height(20.dp)
                .clip(RoundedCornerShape(5.dp))
                .background(if (selectedAction == action) Color(0xFF6650A4) else Color(0xFF45454B))
                .focusProperties { canFocus = false }
                .clickable(enabled = !busy) { onAction(action) },
        ) {
            when (action) {
                ACTION_INFO -> Text("Info", color = Color.White, fontSize = 9.sp)
                ACTION_POWER -> Text(if (busy) "…" else if (item.paused) "Start" else "Stop", color = Color.White, fontSize = 9.sp)
                else -> Icon(
                    imageVector = ImageVector.vectorResource(R.drawable.ic_trash),
                    contentDescription = "Delete download",
                    modifier = Modifier.size(12.dp),
                    tint = Color.White,
                )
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
