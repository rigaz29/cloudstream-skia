package com.lagradost.cloudstream3.skia

import android.content.res.Configuration
import android.graphics.Bitmap
import android.os.Build
import android.util.LruCache
import androidx.activity.compose.LocalActivity
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.scale
import androidx.palette.graphics.Palette
import coil3.compose.AsyncImage
import coil3.toBitmap
import com.lagradost.cloudstream3.R
import com.lagradost.cloudstream3.ui.home.HomeScreen
import com.lagradost.cloudstream3.ui.quicksearch.QuickSearchFragment
import com.lagradost.cloudstream3.ui.settings.SettingsFragmentScreen
import com.lagradost.cloudstream3.ui.settings.SettingsProvidersScreen.toStringRes
import com.lagradost.cloudstream3.utils.AppContextUtils.isNetworkAvailable
import com.lagradost.cloudstream4.compose.ImmutableSearchResponse
import com.lagradost.cloudstream4.compose.ImmutableWatchEpisode
import com.lagradost.cloudstream4.compose.PHONE
import com.lagradost.cloudstream4.compose.SearchResponseAction
import com.lagradost.cloudstream4.compose.SearchResponseOperation
import com.lagradost.cloudstream4.compose.isLayout
import com.lagradost.cloudstream4.compose.loading
import com.lagradost.cloudstream4.rememberAccountData
import com.lagradost.cloudstream4.rememberAppSettings
import com.lagradost.cloudstream4.viewmodels.HomeAction
import com.lagradost.cloudstream4.viewmodels.HomeState
import com.lagradost.cloudstream4.viewmodels.ImmutableHero
import com.mihon.presentation.settings.collectAsState
import kotlin.math.absoluteValue
import kotlin.math.ceil
import kotlin.math.min
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.withContext

/**
 * Skia look for the phone layout of upstream's Compose Home (HomeScreen.Content): an immersive
 * hero under the status bar with three icons on it (source menu, search, account), genre chips
 * and one Play pill in a color taken from the artwork, page dots, a status bar scrim once Home
 * scrolls, large row titles with a "See all" pill, and continue-watching cards with episode,
 * time left and an accent progress line.
 * Called from one-line hooks in HomeScreen.kt; the TV layout is not touched.
 */
object SkiaHome {
    private const val ADVANCE_MS = 8_000L

    /** Auto paging stays on the first pages, so it never pages in more heroes. */
    private const val ADVANCE_LIMIT = 10
    private const val MAX_DOTS = 7

    private val reselected = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    /** The Home tab was tapped while Home is open: go back to the top. */
    fun reselect() {
        reselected.tryEmit(Unit)
    }

    private val chipGlass = Color(0x8C0B0A0A)
    private val chipLine = Color(0x2EFFFFFF)

    /** Page margin of the phone Home and the gap between posters in a row. */
    private val pageMargin = 20.dp
    private val posterSpace = 12.dp

    /** The phone Home draws its own hero in the header item (see [Top]). */
    @Composable
    fun phoneHero(): Boolean = isLayout(PHONE)

    /** Phone: no top padding, the hero runs under the status bar. */
    @Composable
    fun listPadding(padding: PaddingValues): PaddingValues {
        if (!isLayout(PHONE)) return padding
        val direction = LocalLayoutDirection.current
        return PaddingValues(
            start = padding.calculateStartPadding(direction),
            end = padding.calculateEndPadding(direction),
            bottom = padding.calculateBottomPadding(),
        )
    }

    /** Rows that finished loading empty show only a header upstream; hide them. */
    fun hideRow(isLoading: Boolean, isEmpty: Boolean): Boolean = !isLoading && isEmpty

    @Composable
    private fun hasHero(state: HomeState): Boolean {
        val settings = rememberAccountData()
        val heroEnabled by settings.home.heroEnabled.collectAsState()
        return heroEnabled && (state.isLoading || state.hero.sorted.isNotEmpty())
    }

    /** Header item of the phone Home: hero with the header on it, or the header alone. */
    @Composable
    fun Top(state: HomeState, onAction: (HomeAction) -> Unit, listState: LazyListState) {
        if (!hasHero(state)) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.statusBarsPadding()
            ) {
                Header(state, onAction, onArtwork = false)
                if (isBlank(state)) BlankNotice(onRetry = { onAction(HomeAction.Reload) })
            }
            return
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(heroHeight())
                .clipToBounds()
        ) {
            if (state.isLoading || state.hero.sorted.isEmpty()) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.background)
                        .loading()
                )
                BottomFade()
            } else {
                HeroPager(
                    state = state,
                    listState = listState,
                    onAction = onAction
                )
            }

            // Keeps the status bar and the header readable on bright artwork.
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(140.dp)
                    .background(
                        Brush.verticalGradient(
                            0f to Color(0x990B0A0A),
                            0.6f to Color(0x330B0A0A),
                            1f to Color.Transparent
                        )
                    )
            )
            Box(Modifier.statusBarsPadding()) {
                Header(state, onAction, onArtwork = true)
            }
        }
    }

    /** The source answered without any content, or did not answer at all. */
    private fun isBlank(state: HomeState): Boolean =
        !state.isLoading && state.activeApi != null && state.hero.sorted.isEmpty() &&
                state.rows.data.values.all { !it.isLoading && it.items.isEmpty() }

    @Composable
    private fun BlankNotice(onRetry: () -> Unit) {
        val online = LocalContext.current.isNetworkAvailable()
        val source = remember { MutableInteractionSource() }
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 32.dp, vertical = 24.dp)
        ) {
            Text(
                text = stringResource(
                    if (online) R.string.skia_home_blank else R.string.skia_home_offline
                ),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(16.dp))
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .scale(pressScale(source))
                    .height(48.dp)
                    .clip(RoundedCornerShape(24.dp))
                    .background(MaterialTheme.colorScheme.onBackground)
                    .clickable(interactionSource = source, indication = null, role = Role.Button) {
                        onRetry()
                    }
                    .padding(horizontal = 28.dp)
            ) {
                Text(
                    text = stringResource(R.string.skia_try_again),
                    color = MaterialTheme.colorScheme.background,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
    }

    @Composable
    private fun heroHeight() = LocalConfiguration.current.let { config ->
        if (config.orientation == Configuration.ORIENTATION_LANDSCAPE) {
            (config.screenHeightDp * 0.95f).dp
        } else {
            (config.screenHeightDp * 0.56f).coerceIn(400f, 520f).dp
        }
    }

    @Composable
    private fun BottomFade() {
        val page = MaterialTheme.colorScheme.background
        Box(Modifier.fillMaxSize()) {
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .fillMaxHeight(0.6f)
                    .background(
                        Brush.verticalGradient(
                            0f to page.copy(alpha = 0f),
                            0.35f to page.copy(alpha = 0.65f),
                            0.7f to page.copy(alpha = 0.92f),
                            1f to page
                        )
                    )
            )
        }
    }

    @Composable
    private fun HeroPager(
        state: HomeState,
        listState: LazyListState,
        onAction: (HomeAction) -> Unit,
    ) {
        val row = state.hero
        val pagerState = rememberPagerState(initialPage = 0) { row.sorted.size }

        // Heroes load lazily: ask for the current one and its neighbours (as upstream does).
        LaunchedEffect(pagerState.currentPage, row.sorted) {
            for (index in pagerState.currentPage - 1..pagerState.currentPage + 1) {
                val uuid = row.sorted.getOrNull(index) ?: continue
                onAction(HomeAction.SelectHero(uuid))
            }
        }

        // Stays put while Home is scrolled, and behind any sheet or dialog: those are windows
        // of their own and take the focus.
        val focused = LocalWindowInfo.current.isWindowFocused
        LaunchedEffect(pagerState, focused) {
            if (!focused) return@LaunchedEffect
            while (true) {
                delay(ADVANCE_MS)
                val count = min(pagerState.pageCount, ADVANCE_LIMIT)
                val atTop = listState.firstVisibleItemIndex == 0 &&
                        listState.firstVisibleItemScrollOffset == 0
                if (count > 1 && atTop && !pagerState.isScrollInProgress) {
                    pagerState.animateScrollToPage((pagerState.currentPage + 1) % count)
                }
            }
        }

        Box(Modifier.fillMaxSize()) {
            HorizontalPager(state = pagerState, modifier = Modifier.fillMaxSize()) { page ->
                val hero = row.sorted.getOrNull(page)?.let { row[it] } ?: return@HorizontalPager
                HeroPage(hero, page, pagerState, listState, onAction)
            }
            Dots(
                current = pagerState.currentPage,
                total = pagerState.pageCount,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 12.dp)
            )
        }
    }

    @Composable
    private fun HeroPage(
        hero: ImmutableHero,
        page: Int,
        pagerState: PagerState,
        listState: LazyListState,
        onAction: (HomeAction) -> Unit,
    ) {
        val response = hero.response
        var artwork by remember(response.url) { mutableStateOf<Bitmap?>(null) }
        fun act(operation: SearchResponseOperation) = onAction(
            HomeAction.ResultAction(SearchResponseAction(response = response, operation = operation))
        )

        Box(Modifier.fillMaxSize().clipToBounds()) {
            AsyncImage(
                model = if (hero.isLoading) null else response.backgroundImageRequest(),
                contentDescription = response.name,
                contentScale = ContentScale.Crop,
                alignment = Alignment.TopCenter,
                onSuccess = { artwork = it.result.image.toBitmap() },
                modifier = Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.surfaceVariant)
                    .let { if (hero.isLoading) it.loading() else it }
                    .graphicsLayer {
                        // Parallax while paging: the picture moves slower than the page.
                        val offset = (pagerState.currentPage - page) +
                                pagerState.currentPageOffsetFraction
                        translationX = offset * size.width * 0.35f
                        // And while Home scrolls. Read here, in the draw phase, so scrolling
                        // does not recompose the hero.
                        if (listState.firstVisibleItemIndex == 0) {
                            translationY = listState.firstVisibleItemScrollOffset * 0.35f
                        }
                    }
                    .combinedClickable(
                        role = Role.Image,
                        onClickLabel = stringResource(R.string.home_more_info),
                        onLongClick = { act(SearchResponseOperation.Metadata) },
                        onClick = { act(SearchResponseOperation.Open) }
                    )
            )
            BottomFade()

            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(start = 24.dp, end = 24.dp, bottom = 36.dp)
            ) {
                if (!hero.isLoading) {
                    Title(response)
                    Chips(response)
                    Spacer(Modifier.height(16.dp))
                }
                PlayPill(rememberArtworkColor(response.url, artwork)) {
                    act(SearchResponseOperation.Play)
                }
            }
        }
    }

    @Composable
    private fun Title(response: ImmutableSearchResponse) {
        var logoFailed by remember(response.logoUrl) { mutableStateOf(false) }
        val logo = response.logoImageRequest()
        if (logo != null && !logoFailed) {
            AsyncImage(
                model = logo,
                contentDescription = response.name,
                contentScale = ContentScale.Fit,
                onError = { logoFailed = true },
                modifier = Modifier
                    .height(96.dp)
                    .widthIn(max = 250.dp)
            )
        } else {
            Text(
                text = response.name,
                style = TextStyle(
                    fontSize = 28.sp,
                    lineHeight = 32.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = (-0.4).sp,
                    shadow = Shadow(
                        color = MaterialTheme.colorScheme.background.copy(alpha = 0.6f),
                        blurRadius = 16f
                    )
                ),
                fontFamily = MaterialTheme.typography.titleLarge.fontFamily,
                color = MaterialTheme.colorScheme.onBackground,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }

    /** Up to three genres; a source without genres gets type, year and score instead. */
    @Composable
    private fun Chips(response: ImmutableSearchResponse) {
        val labels = response.tags.filter { it.isNotBlank() }.take(3).ifEmpty {
            buildList {
                response.type?.let { add(stringResource(it.toStringRes())) }
                response.year?.let { add(it.toString()) }
                response.score?.toStringNull(minScore = 0.1, maxScore = 10)?.let { add("★ $it") }
            }
        }
        if (labels.isEmpty()) return
        val light = MaterialTheme.colorScheme.background.luminance() > 0.5f
        val shape = RoundedCornerShape(12.dp)
        // One line: a chip that does not fit whole is left out.
        FlowRow(
            maxLines = 1,
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
            modifier = Modifier.padding(top = 12.dp)
        ) {
            for (label in labels) {
                Text(
                    text = label,
                    color = MaterialTheme.colorScheme.onBackground,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .clip(shape)
                        .background(if (light) Color(0xB3FFFFFF) else chipGlass)
                        .border(1.dp, if (light) Color(0x1F000000) else chipLine, shape)
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                )
            }
        }
    }

    private val artworkHues = LruCache<String, FloatArray>(64)

    /**
     * Button color from the artwork: its strongest hue, with the lightness fixed by the theme so
     * the label always stays readable. Artwork without color keeps the plain text color.
     */
    @Composable
    private fun rememberArtworkColor(key: String, artwork: Bitmap?): Color {
        val plain = MaterialTheme.colorScheme.onBackground
        val light = MaterialTheme.colorScheme.background.luminance() > 0.5f
        val hsl by produceState(artworkHues[key], key, artwork) {
            if (value == null && artwork != null) {
                value = withContext(Dispatchers.Default) { strongestHue(artwork) }
                    ?.also { artworkHues.put(key, it) }
            }
        }
        val target = hsl?.takeIf { it[1] >= 0.12f }?.let {
            Color.hsl(
                hue = it[0].coerceIn(0f, 360f),
                saturation = it[1].coerceAtMost(0.6f),
                lightness = if (light) 0.32f else 0.84f
            )
        } ?: plain
        val color by animateColorAsState(target, label = "artwork")
        return color
    }

    private fun strongestHue(artwork: Bitmap): FloatArray? = runCatching {
        val small = artwork.scale(64, 64)
        // Hardware bitmaps cannot be read pixel by pixel.
        val readable = if (
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && small.config == Bitmap.Config.HARDWARE
        ) {
            small.copy(Bitmap.Config.ARGB_8888, false)
        } else {
            small
        }
        val palette = Palette.from(readable).generate()
        (palette.vibrantSwatch ?: palette.lightVibrantSwatch ?: palette.darkVibrantSwatch
        ?: palette.dominantSwatch)?.hsl
    }.getOrNull()

    @Composable
    private fun pressScale(source: MutableInteractionSource): Float {
        val pressed by source.collectIsPressedAsState()
        val scale by animateFloatAsState(if (pressed) 0.96f else 1f, label = "press")
        return scale
    }

    /** The one hero action; details and the library are a tap and a long press on the artwork. */
    @Composable
    private fun PlayPill(color: Color, onClick: () -> Unit) {
        val source = remember { MutableInteractionSource() }
        val content = if (color.luminance() > 0.4f) Color(0xFF0B0A0A) else Color.White
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
            modifier = Modifier
                .scale(pressScale(source))
                .height(52.dp)
                .widthIn(min = 148.dp)
                .clip(RoundedCornerShape(26.dp))
                .background(color)
                .clickable(interactionSource = source, indication = null, role = Role.Button) {
                    onClick()
                }
                .padding(start = 26.dp, end = 30.dp)
        ) {
            Icon(
                painter = painterResource(R.drawable.skia_ic_play),
                contentDescription = null,
                tint = content,
                modifier = Modifier.size(22.dp)
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = stringResource(R.string.home_play),
                color = content,
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
            )
        }
    }

    /** Source menu, search in the source, account. Without artwork the source name is shown too. */
    @Composable
    private fun Header(state: HomeState, onAction: (HomeAction) -> Unit, onArtwork: Boolean) {
        val activity = LocalActivity.current
        val api = state.activeApi
        val tint = if (onArtwork) Color.White else MaterialTheme.colorScheme.onBackground
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .height(56.dp)
                .padding(start = pageMargin - 12.dp, end = pageMargin)
        ) {
            SourceMenu(state, onAction, tint)
            Text(
                text = if (onArtwork) "" else api ?: stringResource(R.string.home_source),
                color = tint,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 4.dp)
            )
            HeaderIcon(R.drawable.search_icon, stringResource(R.string.search), tint) {
                QuickSearchFragment.pushSearch(
                    activity = activity,
                    providers = api?.let { arrayOf(it) }
                )
            }
            Spacer(Modifier.width(8.dp))
            SettingsFragmentScreen.AccountPin(34.dp)
        }
    }

    @Composable
    private fun HeaderIcon(
        icon: Int,
        label: String,
        tint: Color,
        onLongClick: (() -> Unit)? = null,
        onClick: () -> Unit,
    ) {
        val source = remember { MutableInteractionSource() }
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .scale(pressScale(source))
                .size(48.dp)
                .clip(CircleShape)
                .combinedClickable(
                    interactionSource = source,
                    indication = null,
                    role = Role.Button,
                    onLongClick = onLongClick,
                    onClick = onClick
                )
        ) {
            Icon(
                painter = painterResource(icon),
                contentDescription = label,
                tint = tint,
                modifier = Modifier.size(26.dp)
            )
        }
    }

    /** Change source, edit Home, reload. A long press on the icon opens the source picker. */
    @Composable
    private fun SourceMenu(state: HomeState, onAction: (HomeAction) -> Unit, tint: Color) {
        var open by remember { mutableStateOf(false) }
        var editing by remember { mutableStateOf(false) }
        if (editing) {
            HomeScreen.EditMenu(
                state = state,
                onAction = onAction,
                onDismissRequest = { editing = false }
            )
        }
        Box {
            HeaderIcon(
                icon = R.drawable.ic_baseline_filter_list_24,
                label = listOfNotNull(stringResource(R.string.home_source), state.activeApi)
                    .joinToString(": "),
                tint = tint,
                onLongClick = { onAction(HomeAction.OpenApiDialog) },
            ) { open = true }
            DropdownMenu(
                expanded = open,
                onDismissRequest = { open = false },
                shape = RoundedCornerShape(16.dp),
                containerColor = MaterialTheme.colorScheme.surfaceVariant,
                shadowElevation = 8.dp,
                modifier = Modifier.widthIn(min = 220.dp, max = 300.dp)
            ) {
                MenuEntry(
                    icon = R.drawable.ic_baseline_filter_list_24,
                    text = stringResource(R.string.home_change_provider_img_des),
                    detail = state.activeApi
                ) {
                    open = false
                    onAction(HomeAction.OpenApiDialog)
                }
                MenuEntry(R.drawable.page_info, stringResource(R.string.skia_edit_home)) {
                    open = false
                    editing = true
                }
                if (state.activeApi != null) {
                    MenuEntry(R.drawable.refresh, stringResource(R.string.reload_provider)) {
                        open = false
                        onAction(HomeAction.Reload)
                    }
                }
            }
        }
    }

    @Composable
    private fun MenuEntry(icon: Int, text: String, detail: String? = null, onClick: () -> Unit) {
        DropdownMenuItem(
            leadingIcon = {
                Icon(
                    painter = painterResource(icon),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(22.dp)
                )
            },
            text = {
                Column {
                    Text(
                        text = text,
                        color = MaterialTheme.colorScheme.onBackground,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                    if (detail != null) {
                        Text(
                            text = detail,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontSize = 13.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            },
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
            onClick = onClick,
        )
    }

    /** Draws the phone row header and returns true; other layouts keep the upstream one. */
    @Composable
    fun rowHeader(name: String, onClick: () -> Unit): Boolean {
        if (!isLayout(PHONE)) return false
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = pageMargin, end = pageMargin, top = 20.dp, bottom = 12.dp)
        ) {
            Text(
                text = name,
                color = MaterialTheme.colorScheme.onBackground,
                fontSize = 21.sp,
                lineHeight = 26.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = (-0.3).sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Spacer(Modifier.width(12.dp))
            SeeAllPill(onClick)
        }
        return true
    }

    /** The pill alone, for the bookmark row, whose title is a tab strip. */
    @Composable
    fun seeAll(onClick: () -> Unit): Boolean {
        if (!isLayout(PHONE)) return false
        // Upstream ends this row at 16 dp; line up with the other pills.
        Box(Modifier.padding(end = pageMargin - 16.dp)) { SeeAllPill(onClick) }
        return true
    }

    @Composable
    private fun SeeAllPill(onClick: () -> Unit) {
        val source = remember { MutableInteractionSource() }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .minimumInteractiveComponentSize()
                .scale(pressScale(source))
                .height(36.dp)
                .clip(RoundedCornerShape(18.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant)
                .clickable(interactionSource = source, indication = null, role = Role.Button) {
                    onClick()
                }
                .padding(start = 14.dp, end = 8.dp)
        ) {
            Text(
                text = stringResource(R.string.skia_see_all),
                color = MaterialTheme.colorScheme.onBackground,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
            )
            Icon(
                painter = painterResource(R.drawable.chevron_right),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.size(18.dp)
            )
        }
    }

    @Composable
    fun posterGap(upstream: Dp): Dp = if (isLayout(PHONE)) posterSpace else upstream

    @Composable
    fun rowMargin(upstream: Dp): Dp = if (isLayout(PHONE)) pageMargin else upstream

    @Composable
    private fun Dots(current: Int, total: Int, modifier: Modifier = Modifier) {
        if (total <= 1) return
        val shown = min(total, MAX_DOTS)
        val first = (current - shown / 2).coerceIn(0, total - shown)
        val color = MaterialTheme.colorScheme.onBackground
        Row(
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            verticalAlignment = Alignment.CenterVertically,
            modifier = modifier
        ) {
            for (index in first until first + shown) {
                val active = index == current
                val width by animateDpAsState(if (active) 22.dp else 6.dp, label = "dot")
                Box(
                    Modifier
                        .width(width)
                        .height(6.dp)
                        .clip(RoundedCornerShape(3.dp))
                        .background(color.copy(alpha = if (active) 0.92f else 0.35f))
                )
            }
        }
    }

    /**
     * Fades the page color in behind the status bar as Home scrolls, with a soft lower edge so
     * it does not cut a hard band into the hero.
     */
    @Composable
    fun StatusBarScrim(listState: LazyListState, state: HomeState) {
        if (!isLayout(PHONE)) return
        val page = MaterialTheme.colorScheme.background
        val hasHero = hasHero(state)
        val overPage by remember(listState, hasHero) {
            derivedStateOf {
                !hasHero || listState.firstVisibleItemIndex > 0 ||
                        listState.firstVisibleItemScrollOffset > 200
            }
        }
        LaunchedEffect(listState) {
            reselected.collect { listState.animateScrollToItem(0) }
        }
        StatusBarIcons(overPage = overPage, lightPage = page.luminance() > 0.5f)
        Column(
            Modifier
                .fillMaxWidth()
                .graphicsLayer {
                    alpha = if (listState.firstVisibleItemIndex > 0) {
                        1f
                    } else {
                        (listState.firstVisibleItemScrollOffset / 400f).coerceIn(0f, 1f)
                    }
                }
        ) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .windowInsetsTopHeight(WindowInsets.statusBars)
                    .background(
                        Brush.verticalGradient(
                            0f to page.copy(alpha = 0.95f),
                            1f to page.copy(alpha = 0.75f)
                        )
                    )
            )
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(28.dp)
                    .background(
                        Brush.verticalGradient(
                            0f to page.copy(alpha = 0.75f),
                            1f to page.copy(alpha = 0f)
                        )
                    )
            )
        }
    }

    /** Dark status bar icons over a light page, light ones over the hero artwork. */
    @Composable
    private fun StatusBarIcons(overPage: Boolean, lightPage: Boolean) {
        val window = LocalActivity.current?.window ?: return
        val owner = remember { Any() }
        LaunchedEffect(window, overPage, lightPage) {
            SkiaStatusIcons.set(window, owner, dark = overPage && lightPage)
        }
        DisposableEffect(window, lightPage) {
            onDispose { SkiaStatusIcons.release(window, owner, lightPage) }
        }
    }

    /** Phone FAB: only the random button stays; the source picker is in the header. */
    @Composable
    fun Fab(state: HomeState, onAction: (HomeAction) -> Unit) {
        val settings = rememberAppSettings()
        val randomEnabled by settings.ui.randomButtonEnabled.collectAsState()
        if (!randomEnabled || state.hero.data.isEmpty()) return
        SmallFloatingActionButton(
            containerColor = MaterialTheme.colorScheme.surfaceVariant,
            contentColor = MaterialTheme.colorScheme.onBackground,
            elevation = FloatingActionButtonDefaults.elevation(0.dp, 0.dp, 0.dp, 0.dp),
            onClick = {
                state.hero.data.values.randomOrNull()?.let { hero ->
                    onAction(
                        HomeAction.ResultAction(
                            SearchResponseAction(
                                response = hero.response,
                                operation = SearchResponseOperation.Open
                            )
                        )
                    )
                }
            }
        ) {
            Icon(
                painter = painterResource(R.drawable.shuffle_24px),
                contentDescription = stringResource(R.string.random_button_settings)
            )
        }
    }

    /** Continue watching card footer: episode and time left over an accent progress line. */
    @Composable
    fun ResumeText(response: ImmutableSearchResponse, watchEpisode: ImmutableWatchEpisode) {
        val episode = HomeScreen.seasonName(episode = watchEpisode.episode, season = watchEpisode.season)
        val position = response.watchPosition
        val progress = position?.let {
            if (it.duration.isPositive()) (it.position / it.duration).toFloat() else null
        }
        val leftMinutes = position?.let {
            val left = (it.duration - it.position).inWholeSeconds
            if (left > 0) ceil(left / 60.0).toInt() else null
        }
        val left = leftMinutes?.let { minutes ->
            if (minutes >= 60) {
                stringResource(R.string.skia_time_left_hours, minutes / 60, minutes % 60)
            } else {
                stringResource(R.string.skia_time_left_minutes, minutes)
            }
        }
        val white = Color.White
        Column(
            Modifier
                .fillMaxWidth()
                // Upstream's own shade is too light for small text on busy posters.
                // The card pads this content, so draw past it to the poster's edges.
                .drawBehind {
                    val pad = 4.dp.toPx()
                    drawRect(
                        brush = Brush.verticalGradient(
                            listOf(Color.Transparent, Color(0xCC000000))
                        ),
                        topLeft = Offset(-pad, 0f),
                        size = Size(size.width + 2 * pad, size.height)
                    )
                }
                .padding(top = 20.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp)
            ) {
                if (episode != null) {
                    Text(
                        text = episode,
                        color = white,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                    )
                }
                Spacer(Modifier.weight(1f))
                if (left != null) {
                    Text(
                        text = left,
                        color = white,
                        fontSize = 11.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            LinearProgressIndicator(
                progress = { progress?.absoluteValue ?: 0f },
                color = MaterialTheme.colorScheme.primary,
                trackColor = white.copy(alpha = 0.3f),
                gapSize = 0.dp,
                drawStopIndicator = {},
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 8.dp, end = 8.dp, top = 6.dp, bottom = 8.dp)
                    .height(3.dp)
                    .clip(RoundedCornerShape(2.dp))
            )
        }
    }
}
