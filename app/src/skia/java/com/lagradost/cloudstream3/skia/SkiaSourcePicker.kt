package com.lagradost.cloudstream3.skia

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lagradost.cloudstream3.R
import com.lagradost.cloudstream3.plugins.Plugin
import com.lagradost.cloudstream3.plugins.PluginManager
import com.lagradost.cloudstream3.ui.settings.SettingsFragmentScreen
import com.lagradost.cloudstream3.ui.settings.SettingsProvidersScreen.toStringRes
import com.lagradost.cloudstream3.ui.settings.extensions.ExtensionsScreen.contentTypes
import com.lagradost.cloudstream3.utils.SubtitleHelper.getFlagFromIso
import com.lagradost.cloudstream4.compose.PHONE
import com.lagradost.cloudstream4.compose.isLayout
import com.lagradost.cloudstream4.generated.resources.Res
import com.lagradost.cloudstream4.generated.resources.no_results_found
import com.lagradost.cloudstream4.viewmodels.HomeAction
import com.lagradost.cloudstream4.viewmodels.ImmutableAPI
import com.lagradost.cloudstream4.viewmodels.SelectAPIDialog
import kotlinx.coroutines.launch
import kotlin.math.absoluteValue

/**
 * The source picker on phones: a sheet like "See all", with the search field and the type
 * filter staying in place while the list scrolls. Same actions as upstream's dialog: a tap
 * selects (or clears the one in use), a long press pins.
 */
object SkiaSourcePicker {
    /** Draws the picker and returns true; other layouts keep the upstream dialog. */
    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    fun show(dialog: SelectAPIDialog, active: String?, onAction: (HomeAction) -> Unit): Boolean {
        if (!isLayout(PHONE)) return false
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        val scope = rememberCoroutineScope()
        fun close(then: HomeAction? = null) {
            scope.launch { sheetState.hide() }.invokeOnCompletion {
                then?.let(onAction)
                onAction(HomeAction.DismissDialog)
            }
        }

        ModalBottomSheet(
            onDismissRequest = { onAction(HomeAction.DismissDialog) },
            sheetState = sheetState,
            shape = SkiaSheet.shape(CircleShape),
            containerColor = SkiaAmbient.sheet(),
            contentColor = MaterialTheme.colorScheme.onBackground,
            scrimColor = SkiaSheet.scrim(Color.Black),
            dragHandle = { SkiaSheet.Handle() },
            properties = SkiaSheet.properties(),
        ) {
            // A fixed height, so the sheet does not jump while the list is filtered.
            Column(Modifier.fillMaxHeight(0.92f)) {
                SkiaSheet.header(stringResource(R.string.home_source)) { close() }

                val query = rememberTextFieldState()
                LaunchedEffect(query.text) {
                    onAction(HomeAction.SearchApi(query.text.toString()))
                }
                // The field's own fill is the neutral surface, which clashes with a tinted sheet.
                val colors = MaterialTheme.colorScheme
                val field = colors.onBackground.copy(alpha = 0.08f)
                MaterialTheme(colors.copy(surfaceVariant = field)) {
                    SettingsFragmentScreen.SettingsSearch(query)
                }
                Filters(dialog, onAction)

                if (dialog.data.sorted.isEmpty()) {
                    Text(
                        text = org.jetbrains.compose.resources.stringResource(Res.string.no_results_found),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(32.dp)
                    )
                    return@Column
                }

                val first = remember {
                    dialog.data.sorted.indexOfFirst { dialog.data[it]?.name == active }
                }
                // One row above the source in use, so it is clear that the list goes on.
                val listState = rememberLazyListState((first - 1).coerceAtLeast(0))
                LaunchedEffect(query.text.toString()) {
                    if (query.text.isNotEmpty()) listState.scrollToItem(0)
                }
                LazyColumn(
                    state = listState,
                    contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    items(dialog.data.sorted, key = { it }) { uuid ->
                        val api = dialog.data[uuid] ?: return@items
                        val selected = api.name == active
                        SourceRow(
                            api = api,
                            selected = selected,
                            onPin = {
                                onAction(
                                    if (api.isPinned) HomeAction.RemovePin(api.name)
                                    else HomeAction.AddPin(api.name)
                                )
                            },
                            onClick = {
                                close(HomeAction.SelectApi(if (selected) "None" else api.name))
                            },
                            modifier = Modifier.animateItem()
                        )
                    }
                }
            }
        }
        return true
    }

    @Composable
    private fun Filters(dialog: SelectAPIDialog, onAction: (HomeAction) -> Unit) {
        val filter = dialog.filter.tvTypes
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = PaddingValues(horizontal = 20.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 12.dp)
        ) {
            for ((text, types) in contentTypes) {
                if (types.none(dialog.data.state::containsType)) continue
                item(key = text) {
                    val on = filter.contains(types[0])
                    FilterChip(stringResource(text), on) {
                        onAction(
                            HomeAction.FilterByTypes(
                                if (on) filter.removingAll(types) else filter.addingAll(types)
                            )
                        )
                    }
                }
            }
        }
    }

    /** Most types are on most of the time, so "on" is quiet and "off" steps back. */
    @Composable
    private fun FilterChip(label: String, on: Boolean, onClick: () -> Unit) {
        val content = MaterialTheme.colorScheme.onBackground
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .height(36.dp)
                .clip(CircleShape)
                .background(content.copy(alpha = if (on) 0.14f else 0.04f))
                .clickable(role = Role.Checkbox, onClick = onClick)
                .semantics { selected = on }
                .padding(start = if (on) 10.dp else 14.dp, end = 14.dp)
        ) {
            if (on) {
                Icon(
                    painter = painterResource(R.drawable.ic_baseline_check_24),
                    contentDescription = null,
                    tint = content,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(Modifier.width(6.dp))
            }
            Text(
                text = label,
                color = if (on) content else MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
            )
        }
    }

    @Composable
    private fun SourceRow(
        api: ImmutableAPI,
        selected: Boolean,
        onPin: () -> Unit,
        onClick: () -> Unit,
        modifier: Modifier = Modifier,
    ) {
        val content = MaterialTheme.colorScheme.onBackground
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = modifier
                .fillMaxWidth()
                .height(64.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(if (selected) content.copy(alpha = 0.08f) else Color.Transparent)
                .combinedClickable(
                    role = Role.RadioButton,
                    onLongClick = onPin,
                    onClick = onClick
                )
                .semantics { this.selected = selected }
                .padding(start = 8.dp, end = 4.dp)
        ) {
            Monogram(api.name)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = api.name,
                    color = content,
                    fontSize = 16.sp,
                    lineHeight = 20.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val detail = detail(api)
                if (detail.isNotBlank()) {
                    Text(
                        text = detail,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = 12.sp,
                        lineHeight = 16.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            val settings =
                (api.sourcePlugin?.let { PluginManager.plugins[it] } as? Plugin)?.openSettings
            if (settings != null) {
                val context = LocalContext.current
                RowIcon(R.drawable.tune, stringResource(R.string.title_settings)) {
                    settings(context)
                }
            }
            if (api.isPinned) {
                RowIcon(R.drawable.keep, stringResource(R.string.favorite), onPin)
            }
            if (selected) {
                Icon(
                    painter = painterResource(R.drawable.ic_baseline_check_24),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                        .padding(horizontal = 12.dp)
                        .size(24.dp)
                )
            }
        }
    }

    @Composable
    private fun RowIcon(icon: Int, label: String, onClick: () -> Unit) {
        IconButton(onClick = onClick) {
            Icon(
                painter = painterResource(icon),
                contentDescription = label,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp)
            )
        }
    }

    /** Sources bring no icon of their own here; a letter in a steady color tells them apart. */
    @Composable
    private fun Monogram(name: String) {
        val light = MaterialTheme.colorScheme.background.luminance() > 0.5f
        val hue = (name.hashCode().absoluteValue % 24) * 15f
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(44.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(if (light) Color.hsl(hue, 0.5f, 0.88f) else Color.hsl(hue, 0.32f, 0.22f))
        ) {
            Text(
                text = (name.firstOrNull { it.isLetterOrDigit() } ?: '?').uppercase(),
                color = if (light) Color.hsl(hue, 0.6f, 0.28f) else Color.hsl(hue, 0.6f, 0.82f),
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
            )
        }
    }

    /** Flag of the language and what the source carries. */
    @Composable
    private fun detail(api: ImmutableAPI): String {
        val types = api.supportedTypes.sortedBy { it.ordinal }
            .map { stringResource(it.toStringRes()) }
            .distinct()
            .joinToString(", ")
        return listOfNotNull(getFlagFromIso(api.language), types)
            .filter { it.isNotBlank() }
            .joinToString("  ")
    }
}
