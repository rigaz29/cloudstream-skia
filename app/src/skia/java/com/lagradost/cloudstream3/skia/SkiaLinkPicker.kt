package com.lagradost.cloudstream3.skia

import android.app.Activity
import android.os.SystemClock
import android.view.ViewGroup
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lagradost.cloudstream3.R
import com.lagradost.cloudstream3.TvType
import com.lagradost.cloudstream3.actions.VideoClickAction
import com.lagradost.cloudstream3.actions.VideoClickActionHolder
import com.lagradost.cloudstream3.actions.temp.PlayMirrorAction
import com.lagradost.cloudstream3.mvvm.logError
import com.lagradost.cloudstream3.ui.player.GeneratorState
import com.lagradost.cloudstream3.ui.player.LOADTYPE_INAPP
import com.lagradost.cloudstream3.ui.player.RepoLinkGenerator
import com.lagradost.cloudstream3.ui.player.VideoLink
import com.lagradost.cloudstream3.ui.player.VideoState
import com.lagradost.cloudstream3.ui.result.ACTION_PLAY_EPISODE_IN_PLAYER
import com.lagradost.cloudstream3.ui.result.ResultEpisode
import com.lagradost.cloudstream3.ui.settings.Globals.PHONE
import com.lagradost.cloudstream3.ui.settings.Globals.isLayout
import com.lagradost.cloudstream3.utils.AppContextUtils.getNameFull
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.Qualities
import com.lagradost.cloudstream3.utils.UiText
import com.lagradost.cloudstream4.compose.CloudStreamThemeAppSettings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Choose the link before playing. Takes the place of upstream's "Play mirror" on phones, which
 * waits for every link, lists them as plain text and then plays the chosen one on its own.
 * Here the links show up as the source answers, and the normal player starts on the chosen one,
 * so it still has the other links to fall back on and the next episode.
 *
 * Both load through [RepoLinkGenerator], whose cache the player reads: nothing is asked twice.
 */
object SkiaLinkPicker {
    private class Choice(val episode: Int, val link: ExtractorLink) {
        private val time = SystemClock.elapsedRealtime()
        private var player: GeneratorState? = null

        /**
         * Whether this is the player the choice was made for: the first one that opens the
         * episode right after. The next one, from the plain play button, picks for itself.
         */
        fun isFor(state: VideoState): Boolean {
            val opened = state.generatorState
            if (opened?.id != episode) return false
            if (player == null && SystemClock.elapsedRealtime() - time < 30_000) player = opened
            return player === opened
        }
    }

    @Volatile
    private var choice: Choice? = null

    /** The action's id in upstream's menus. */
    val actionId: Int? get() = VideoClickActionHolder.uniqueIdToId(PlayMirrorAction.uniqueId())

    /** In the long press menu, right below "Play in app" instead of after the other apps. */
    fun moveUp(options: MutableList<Pair<UiText, Int>>) {
        if (!isLayout(PHONE)) return
        val id = actionId ?: return
        val option = options.firstOrNull { it.second == id } ?: return
        options.remove(option)
        options.add(options.indexOfFirst { it.second == ACTION_PLAY_EPISODE_IN_PLAYER } + 1, option)
    }

    /** Opens the sheet and returns true; other actions and layouts stay with upstream. */
    fun show(
        action: VideoClickAction,
        activity: Activity?,
        episode: ResultEpisode,
        play: () -> Unit,
    ): Boolean {
        if (action !== PlayMirrorAction || activity == null || !isLayout(PHONE)) return false
        if (episode.tvType == TvType.CustomMedia) return false
        val root = activity.findViewById<ViewGroup>(android.R.id.content) ?: return false
        choice = null
        val host = ComposeView(activity)
        host.setContent {
            CloudStreamThemeAppSettings {
                Sheet(episode) { link ->
                    root.removeView(host)
                    if (link != null) {
                        choice = Choice(episode.id, link)
                        play()
                    }
                }
            }
        }
        root.addView(host, ViewGroup.LayoutParams(0, 0)) // the sheet has a window of its own
        return true
    }

    private fun choiceFor(state: VideoState): Choice? = choice?.takeIf { it.isFor(state) }

    private fun Choice.findIn(state: VideoState): VideoLink? =
        state.links.firstOrNull { it.first?.url == link.url }

    /**
     * New links in the player. Returns true while a choice is open: the player starts as soon as
     * the chosen link is there, and not earlier on another one that is good enough.
     */
    fun onLinks(state: VideoState, start: () -> Unit): Boolean {
        val choice = choiceFor(state) ?: return false
        if (choice.findIn(state) != null) start()
        return true
    }

    /** The link to start with. The player asks again when it restarts while still loading. */
    fun startLink(state: VideoState): VideoLink? = choiceFor(state)?.findIn(state)

    /** Best picture first; links that do not say come last. */
    private val order = compareByDescending<ExtractorLink> {
        if (it.quality == Qualities.Unknown.value) -1 else it.quality
    }

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    private fun Sheet(episode: ResultEpisode, onDone: (ExtractorLink?) -> Unit) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        val scope = rememberCoroutineScope()
        fun close(link: ExtractorLink? = null) {
            scope.launch { sheetState.hide() }.invokeOnCompletion { onDone(link) }
        }

        val found = remember { MutableStateFlow(emptyList<ExtractorLink>()) }
        val links by found.collectAsState()
        var loading by remember { mutableStateOf(true) }
        var attempt by remember { mutableIntStateOf(0) }
        LaunchedEffect(attempt) {
            loading = true
            found.value = emptyList()
            try {
                withContext(Dispatchers.IO) {
                    RepoLinkGenerator(listOf(episode)).generateLinks(
                        clearCache = attempt > 0,
                        sourceTypes = LOADTYPE_INAPP,
                        callback = { (link, _) ->
                            if (link != null) found.update { (it + link).sortedWith(order) }
                        },
                        subtitleCallback = {},
                        offset = 0,
                        isCasting = false,
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                logError(e)
            }
            loading = false
        }

        val title by SkiaTitleColor.current.collectAsState()
        ModalBottomSheet(
            onDismissRequest = { onDone(null) },
            sheetState = sheetState,
            shape = SkiaSheet.shape(CircleShape),
            containerColor = SkiaAmbient.sheet(title?.hsl),
            contentColor = MaterialTheme.colorScheme.onBackground,
            scrimColor = SkiaSheet.scrim(Color.Black),
            dragHandle = { SkiaSheet.Handle() },
            properties = SkiaSheet.properties(),
        ) {
            val context = LocalContext.current
            val accent = SkiaTitleColor.onPage(context, title)?.let(::Color)
                ?: MaterialTheme.colorScheme.primary
            // A fixed height, so the sheet does not grow under the finger as links come in.
            Column(Modifier.fillMaxHeight(0.72f)) {
                SkiaSheet.header(stringResource(R.string.skia_choose_link)) { close() }
                Status(episode, links.size, loading, accent)

                if (links.isEmpty() && !loading) {
                    Nothing { attempt++ }
                    return@Column
                }

                val listState = rememberLazyListState()
                var scrolled by remember { mutableStateOf(false) }
                LaunchedEffect(listState) {
                    snapshotFlow { listState.isScrollInProgress }.collect { moving ->
                        if (!moving) scrolled = listState.canScrollBackward
                    }
                }
                // A better link lands above the first row, which the list would hold on to.
                LaunchedEffect(links) { if (!scrolled) listState.requestScrollToItem(0) }
                LazyColumn(
                    state = listState,
                    contentPadding = PaddingValues(
                        start = 12.dp, end = 12.dp, top = 8.dp, bottom = 24.dp
                    ),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    items(links, key = { it.url }) { link ->
                        LinkRow(link, accent, Modifier.animateItem()) { close(link) }
                    }
                }
            }
        }
    }

    /** Which episode this is for, and how far the search is. */
    @Composable
    private fun Status(episode: ResultEpisode, count: Int, loading: Boolean, accent: Color) {
        val context = LocalContext.current
        // A film is episode 0 and would only repeat the title of the page.
        val name = if (episode.episode <= 0) null else {
            context.getNameFull(episode.name, episode.episode, episode.season)
        }
        val progress = when {
            count > 0 -> pluralStringResource(
                if (loading) R.plurals.skia_links_so_far else R.plurals.skia_links_found,
                count, count
            )

            loading -> stringResource(R.string.skia_links_searching)
            else -> null
        }
        Text(
            text = listOfNotNull(progress, name).joinToString(" · "),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = 13.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 20.dp)
        )
        Box(
            Modifier
                .padding(start = 20.dp, end = 20.dp, top = 12.dp)
                .fillMaxWidth()
                .height(3.dp)
        ) {
            if (loading) {
                LinearProgressIndicator(
                    color = accent,
                    trackColor = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.08f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(3.dp)
                        .clip(CircleShape)
                )
            }
        }
    }

    @Composable
    private fun Nothing(onRetry: () -> Unit) {
        val content = MaterialTheme.colorScheme.onBackground
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .fillMaxWidth()
                .padding(32.dp)
        ) {
            Text(
                text = stringResource(R.string.no_links_found_toast),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 14.sp,
            )
            Spacer(Modifier.height(16.dp))
            Text(
                text = stringResource(R.string.skia_try_again),
                color = content,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier
                    .clip(CircleShape)
                    .background(content.copy(alpha = 0.1f))
                    .clickable(role = Role.Button, onClick = onRetry)
                    .padding(horizontal = 22.dp, vertical = 14.dp)
            )
        }
    }

    @Composable
    private fun LinkRow(
        link: ExtractorLink,
        accent: Color,
        modifier: Modifier = Modifier,
        onClick: () -> Unit,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = modifier
                .fillMaxWidth()
                .heightIn(min = 64.dp)
                .clip(RoundedCornerShape(16.dp))
                .clickable(role = Role.Button, onClick = onClick)
                .padding(horizontal = 8.dp, vertical = 8.dp)
        ) {
            val quality = Qualities.getStringByInt(link.quality)
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .width(60.dp)
                    .height(32.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(
                        if (quality.isBlank()) {
                            MaterialTheme.colorScheme.onBackground.copy(alpha = 0.06f)
                        } else {
                            accent.copy(alpha = 0.16f)
                        }
                    )
            ) {
                Text(
                    text = quality.ifBlank { "–" },
                    color = if (quality.isBlank()) {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    } else {
                        accent
                    },
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                )
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = link.name,
                    color = MaterialTheme.colorScheme.onBackground,
                    fontSize = 15.sp,
                    lineHeight = 20.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = SkiaSourceAdapter.meta(LocalContext.current, link, link.name),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 12.sp,
                    lineHeight = 16.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
