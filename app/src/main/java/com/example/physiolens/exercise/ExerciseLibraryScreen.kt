package com.example.physiolens.exercise

import android.content.Intent
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.EaseOut
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Reply
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.ChatBubble
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.FitnessCenter
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import com.example.physiolens.community.ReportReason
import com.example.physiolens.core.AnimatedEmptyState
import com.example.physiolens.core.LocalFloatingBarState
import com.example.physiolens.core.SharedPlayerView
import com.example.physiolens.core.rememberFeedPlayerFactory
import com.example.physiolens.core.share.ShareLinks
import com.example.physiolens.ui.theme.PhysioLensTheme
import com.example.physiolens.ui.theme.PillShape
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * The exercise library (T107, FR-010, FR-011) as a full-screen vertical feed: swipe up for the next
 * exercise's demonstration video, like, comment or share it, and open it to read the precautions
 * and start. Three drop-downs at the top narrow the feed by body area, goal and difficulty. The
 * education cards (T110) are the last page of the feed.
 *
 * [startId] is the exercise the person was on before opening one, so coming back lands there.
 */
@OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class)
@Composable
fun ExerciseLibraryScreen(
    state: ExerciseListState,
    audioOn: Boolean,
    onAudio: (Boolean) -> Unit,
    onRetry: () -> Unit,
    onOpen: (Exercise) -> Unit,
    filter: LibraryFilter = LibraryFilter(),
    onArea: (String?) -> Unit = {},
    onGoal: (String?) -> Unit = {},
    onDifficulty: (Int?) -> Unit = {},
    startId: String? = null,
    demoUrls: Map<String, String> = emptyMap(),
    onNeedDemo: (Exercise) -> Unit = {},
    social: SocialState = SocialState(),
    myUid: String = "",
    onBind: (Exercise) -> Unit = {},
    onLike: () -> Unit = {},
    onDraft: (String) -> Unit = {},
    onSend: () -> Unit = {},
    onDelete: (String) -> Unit = {},
    onReport: (String?, ReportReason, String) -> Unit = { _, _, _ -> }
) {
    val shown = remember(state.exercises, filter) { ExerciseBrowse.filter(state.exercises, filter) }
    val context = LocalContext.current

    Box(modifier = Modifier.fillMaxSize().background(Color.Black).testTag("exerciseList")) {
        when {
            state.loading -> CircularProgressIndicator(
                color = PhysioLensTheme.colors.accent,
                modifier = Modifier.align(Alignment.Center)
            )

            state.loadFailed && state.exercises.isEmpty() -> Column(
                modifier = Modifier.fillMaxSize().padding(24.dp).testTag("exerciseLoadError"),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    "Exercises could not be loaded. Check your connection and try again.",
                    style = MaterialTheme.typography.bodyLarge,
                    color = Color.White,
                    textAlign = TextAlign.Center
                )
                OutlinedButton(onClick = onRetry, modifier = Modifier.padding(top = 16.dp).heightIn(min = 48.dp)) {
                    Text("Try again")
                }
            }

            state.exercises.isEmpty() -> AnimatedEmptyState(
                icon = Icons.Outlined.FitnessCenter,
                title = "No exercises yet",
                message = "No physiotherapist has published exercises yet. Check back later.",
                contentColor = Color.White,
                modifier = Modifier.align(Alignment.Center).padding(24.dp)
            )

            shown.isEmpty() -> AnimatedEmptyState(
                icon = Icons.Filled.Search,
                title = "No exercises match",
                message = "Try a different body area, goal or difficulty.",
                contentColor = Color.White,
                modifier = Modifier.align(Alignment.Center).padding(24.dp).testTag("libraryNoMatch")
            )

            else -> {
                var commentsFor by remember { mutableStateOf<Exercise?>(null) }
                ExerciseFeed(
                    shown = shown,
                    startId = startId,
                    filter = filter,
                    demoUrls = demoUrls,
                    social = social,
                    onNeedDemo = onNeedDemo,
                    onBind = onBind,
                    onLike = onLike,
                    onOpen = onOpen,
                    onComments = { commentsFor = it },
                    onShare = { ex ->
                        val send = Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_SUBJECT, ex.title)
                            putExtra(Intent.EXTRA_TEXT, "${ex.title}: ${ShareLinks.exerciseLink(ex.id)}")
                        }
                        context.startActivity(Intent.createChooser(send, "Share exercise"))
                    }
                )
                commentsFor?.let { ex ->
                    ModalBottomSheet(
                        onDismissRequest = { commentsFor = null },
                        containerColor = MaterialTheme.colorScheme.surface
                    ) {
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .heightIn(max = 520.dp)
                                .verticalScroll(rememberScrollState())
                                .padding(horizontal = 16.dp)
                                .navigationBarsPadding()
                                .imePadding()
                        ) {
                            Text(ex.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                            ExerciseSocialSection(
                                state = social,
                                myUid = myUid,
                                onLike = onLike,
                                onDraft = onDraft,
                                onSend = onSend,
                                onDelete = onDelete,
                                onReport = onReport,
                                modifier = Modifier.padding(top = 8.dp, bottom = 16.dp)
                            )
                        }
                    }
                }
            }
        }

        if (state.exercises.isNotEmpty()) {
            FilterBar(
                exercises = state.exercises,
                filter = filter,
                onArea = onArea,
                onGoal = onGoal,
                onDifficulty = onDifficulty,
                audioOn = audioOn,
                onAudio = onAudio,
                modifier = Modifier.align(Alignment.TopCenter)
            )
        }
    }
}

/** The vertical pager of exercise videos plus the education page at the end. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ExerciseFeed(
    shown: List<Exercise>,
    startId: String?,
    filter: LibraryFilter,
    demoUrls: Map<String, String>,
    social: SocialState,
    onNeedDemo: (Exercise) -> Unit,
    onBind: (Exercise) -> Unit,
    onLike: () -> Unit,
    onOpen: (Exercise) -> Unit,
    onComments: (Exercise) -> Unit,
    onShare: (Exercise) -> Unit
) {
    val pagerState = rememberPagerState(
        initialPage = shown.indexOfFirst { it.id == startId }.coerceAtLeast(0),
        pageCount = { shown.size + 1 }
    )

    // Tuck the floating bottom bar away while swiping between exercises.
    val floatingBar = LocalFloatingBarState.current
    LaunchedEffect(pagerState) {
        snapshotFlow { pagerState.isScrollInProgress }.collect { floatingBar.hidden = it }
    }
    DisposableEffect(floatingBar) { onDispose { floatingBar.hidden = false } }

    // A new filter starts the feed from its first exercise.
    var lastFilter by remember { mutableStateOf(filter) }
    LaunchedEffect(filter) {
        if (filter != lastFilter) {
            lastFilter = filter
            if (pagerState.currentPage != 0) pagerState.scrollToPage(0)
        }
    }

    val page = pagerState.currentPage
    val active = shown.getOrNull(page)

    LaunchedEffect(page, shown) {
        for (i in page..page + 2) shown.getOrNull(i)?.let(onNeedDemo)
    }
    LaunchedEffect(active?.id) { active?.let(onBind) }

    val factory = rememberFeedPlayerFactory()
    val mainPlayer = remember { factory.create(repeat = true) }
    val preloadPlayer = remember { factory.create(repeat = false).apply { volume = 0f; playWhenReady = false } }
    DisposableEffect(mainPlayer, preloadPlayer) {
        onDispose { mainPlayer.release(); preloadPlayer.release() }
    }

    val activeUrl = active?.let { demoUrls[it.id] }
    LaunchedEffect(activeUrl) {
        if (activeUrl == null) {
            mainPlayer.pause()
            return@LaunchedEffect
        }
        val loaded = mainPlayer.currentMediaItem?.localConfiguration?.uri?.toString()
        if (loaded != activeUrl) {
            mainPlayer.setMediaItem(MediaItem.fromUri(activeUrl.toUri()))
            mainPlayer.prepare()
        }
        mainPlayer.playWhenReady = true
        mainPlayer.play()
    }
    val nextUrl = shown.getOrNull(page + 1)?.let { demoUrls[it.id] }
    LaunchedEffect(nextUrl) {
        if (nextUrl == null) {
            preloadPlayer.stop()
            preloadPlayer.clearMediaItems()
        } else if (preloadPlayer.currentMediaItem?.localConfiguration?.uri?.toString() != nextUrl) {
            preloadPlayer.setMediaItem(MediaItem.fromUri(nextUrl.toUri()))
            preloadPlayer.prepare()
        }
    }

    VerticalPager(state = pagerState, modifier = Modifier.fillMaxSize().testTag("exercisePager")) { index ->
        val ex = shown.getOrNull(index)
        if (ex == null) {
            EducationPage()
        } else {
            ExercisePage(
                ex = ex,
                isActive = pagerState.currentPage == index,
                player = mainPlayer,
                hasUrl = demoUrls[ex.id] != null,
                likeCount = if (pagerState.currentPage == index) social.likeCount else ex.likeCount,
                commentCount = if (pagerState.currentPage == index) social.comments.size else ex.commentCount,
                liked = pagerState.currentPage == index && social.liked,
                onLike = onLike,
                onOpen = { onOpen(ex) },
                onComments = { onComments(ex) },
                onShare = { onShare(ex) }
            )
        }
    }
}

/** One full-screen page: the demo video, a right rail and the exercise's details. */
@Composable
private fun ExercisePage(
    ex: Exercise,
    isActive: Boolean,
    player: ExoPlayer,
    hasUrl: Boolean,
    likeCount: Int,
    commentCount: Int,
    liked: Boolean,
    onLike: () -> Unit,
    onOpen: () -> Unit,
    onComments: () -> Unit,
    onShare: () -> Unit
) {
    val scope = rememberCoroutineScope()
    var burst by remember { mutableStateOf<Offset?>(null) }

    Box(Modifier.fillMaxSize().testTag("exercise_${ex.id}")) {
        Box(
            Modifier
                .fillMaxSize()
                .pointerInput(isActive, liked) {
                    detectTapGestures(
                        onTap = { if (isActive) player.playWhenReady = !player.playWhenReady },
                        onDoubleTap = { offset ->
                            if (isActive && !liked) onLike()
                            burst = offset
                            scope.launch { delay(900); burst = null }
                        }
                    )
                },
            contentAlignment = Alignment.Center
        ) {
            when {
                ex.demoVideoPath.isNullOrBlank() -> Text(
                    "No demonstration video for this exercise yet.",
                    color = Color.White.copy(alpha = 0.7f),
                    style = MaterialTheme.typography.bodyMedium,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(32.dp).testTag("noDemo")
                )
                !hasUrl -> CircularProgressIndicator(color = Color.White.copy(alpha = 0.6f), modifier = Modifier.size(32.dp))
                isActive -> SharedPlayerView(exoPlayer = player, modifier = Modifier.fillMaxSize())
            }
        }

        burst?.let { HeartBurst(it) }

        Box(
            Modifier
                .fillMaxWidth()
                .height(320.dp)
                .align(Alignment.BottomCenter)
                .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.7f))))
        )

        Column(
            modifier = Modifier.align(Alignment.BottomEnd).padding(end = 10.dp, bottom = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            AuthorAvatar(ex.authorUsername)
            RailAction(
                icon = if (liked) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                label = if (likeCount > 0) formatCount(likeCount) else "Like",
                tint = if (liked) PhysioLensTheme.colors.like else Color.White,
                onClick = onLike,
                tag = "likeButton"
            )
            RailAction(
                icon = Icons.Filled.ChatBubble,
                label = if (commentCount > 0) formatCount(commentCount) else "Comment",
                tint = Color.White,
                onClick = onComments,
                tag = "commentButton"
            )
            RailAction(
                icon = Icons.AutoMirrored.Filled.Reply,
                label = "Share",
                tint = Color.White,
                onClick = onShare,
                tag = "shareButton",
                mirror = true
            )
        }

        ExerciseInfo(
            ex = ex,
            onOpen = onOpen,
            modifier = Modifier.align(Alignment.BottomStart).padding(start = 16.dp, end = 84.dp, bottom = 28.dp)
        )

        if (hasUrl) {
            VideoScrubber(player = player, playing = isActive, modifier = Modifier.align(Alignment.BottomCenter))
        }
    }
}

@Composable
private fun ExerciseInfo(ex: Exercise, onOpen: () -> Unit, modifier: Modifier = Modifier) {
    var expanded by rememberSaveable(ex.id) { mutableStateOf(false) }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (ex.authorUsername.isNotBlank()) {
            Text("by ${ex.authorUsername}", style = MaterialTheme.typography.titleSmall, color = Color.White)
        }
        Text(
            ex.title,
            style = MaterialTheme.typography.titleLarge,
            color = Color.White,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        if (ex.purpose.isNotBlank()) {
            Text(
                ex.purpose,
                style = MaterialTheme.typography.bodyMedium,
                color = Color.White.copy(alpha = 0.85f),
                maxLines = if (expanded) 8 else 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.animateContentSize().clickable { expanded = !expanded }.testTag("exercisePurpose")
            )
        }
        val chips = listOfNotNull(
            ex.bodyArea.takeIf { it.isNotBlank() }?.let { ExerciseBrowse.bodyAreaLabel(it) },
            ex.goal.takeIf { it.isNotBlank() },
            ExerciseBrowse.difficultyLabel(ex.difficulty),
            if (ex.feedbackMode == FeedbackMode.LIVE) "Live feedback" else "Timer only"
        )
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            chips.take(3).forEach { OverlayChip(it) }
        }
        Spacer(Modifier.height(2.dp))
        val colors = PhysioLensTheme.colors
        Row(
            modifier = Modifier
                .height(48.dp)
                .clip(PillShape)
                .background(colors.brandGradient)
                .clickable(role = Role.Button, onClickLabel = "Open ${ex.title}", onClick = onOpen)
                .padding(horizontal = 20.dp)
                .testTag("openExercise_${ex.id}"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(Icons.Filled.PlayArrow, contentDescription = null, tint = colors.onGradient, modifier = Modifier.size(20.dp))
            Text("Open exercise", style = MaterialTheme.typography.labelLarge, color = colors.onGradient)
        }
    }
}

/** The last page of the feed: the education cards, with the footer that says this is not medical advice. */
@Composable
private fun EducationPage() {
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(start = 16.dp, end = 16.dp, top = 88.dp, bottom = 24.dp)
        ) {
            EducationCardsSection()
        }
    }
}

/** Three drop-downs side by side, and the spoken-cues switch, over a dark fade at the top. */
@Composable
private fun FilterBar(
    exercises: List<Exercise>,
    filter: LibraryFilter,
    onArea: (String?) -> Unit,
    onGoal: (String?) -> Unit,
    onDifficulty: (Int?) -> Unit,
    audioOn: Boolean,
    onAudio: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.7f), Color.Transparent)))
            .padding(start = 8.dp, end = 0.dp, top = 8.dp, bottom = 16.dp)
            .testTag("libraryFilters"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        FilterDropdown(
            title = "Body area",
            allLabel = "All body areas",
            options = ExerciseBrowse.bodyAreas(exercises),
            selected = filter.bodyArea?.let { ExerciseBrowse.areaKey(it) },
            label = { ExerciseBrowse.bodyAreaLabel(it) },
            tag = "area",
            onPick = onArea,
            modifier = Modifier.weight(1f)
        )
        FilterDropdown(
            title = "Goal",
            allLabel = "All goals",
            options = ExerciseBrowse.goals(exercises),
            selected = filter.goal?.let { g -> ExerciseBrowse.goals(exercises).firstOrNull { ExerciseBrowse.goalKey(it) == ExerciseBrowse.goalKey(g) } ?: g },
            label = { it.replaceFirstChar { c -> c.titlecase() } },
            tag = "goal",
            onPick = onGoal,
            modifier = Modifier.weight(1f)
        )
        FilterDropdown(
            title = "Difficulty",
            allLabel = "All levels",
            options = ExerciseBrowse.difficulties(exercises),
            selected = filter.difficulty,
            label = { ExerciseBrowse.difficultyLabel(it) },
            tag = "difficulty",
            onPick = onDifficulty,
            modifier = Modifier.weight(1f)
        )
        IconButton(
            onClick = { onAudio(!audioOn) },
            modifier = Modifier
                .size(48.dp)
                .semantics {
                    contentDescription = "Spoken cues"
                    stateDescription = if (audioOn) "On" else "Off"
                }
                .testTag("audioCuesSwitch")
        ) {
            Icon(
                if (audioOn) Icons.AutoMirrored.Filled.VolumeUp else Icons.AutoMirrored.Filled.VolumeOff,
                contentDescription = null,
                tint = Color.White
            )
        }
    }
}

/** A drop-down that shows its title until something is chosen; the first entry clears it. */
@Composable
private fun <T> FilterDropdown(
    title: String,
    allLabel: String,
    options: List<T>,
    selected: T?,
    label: (T) -> String,
    tag: String,
    onPick: (T?) -> Unit,
    modifier: Modifier = Modifier
) {
    var open by remember { mutableStateOf(false) }
    val accent = PhysioLensTheme.colors.accent
    Box(modifier) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .clip(PillShape)
                .background(Color.Black.copy(alpha = 0.45f))
                .border(1.dp, if (selected != null) accent else Color.White.copy(alpha = 0.3f), PillShape)
                .clickable(enabled = options.isNotEmpty() || selected != null, role = Role.DropdownList) { open = true }
                .padding(start = 10.dp, end = 2.dp)
                .testTag("${tag}Dropdown"),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                if (selected == null) title else label(selected),
                style = MaterialTheme.typography.labelMedium,
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Icon(Icons.Filled.ArrowDropDown, contentDescription = null, tint = Color.White, modifier = Modifier.size(20.dp))
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(
                text = { Text(allLabel) },
                onClick = { onPick(null); open = false },
                modifier = Modifier.testTag("${tag}Option_all")
            )
            options.forEach { option ->
                DropdownMenuItem(
                    text = { Text(label(option)) },
                    onClick = { onPick(option); open = false },
                    modifier = Modifier.testTag("${tag}Option_$option")
                )
            }
        }
    }
}

private fun formatCount(count: Int): String = when {
    count >= 1_000_000 -> String.format(java.util.Locale.US, "%.1fM", count / 1_000_000f).replace(".0M", "M")
    count >= 1_000 -> String.format(java.util.Locale.US, "%.1fK", count / 1_000f).replace(".0K", "K")
    else -> count.toString()
}

/** The author's initial on the brand gradient ring. */
@Composable
private fun AuthorAvatar(name: String) {
    Box(
        modifier = Modifier
            .size(48.dp)
            .clip(CircleShape)
            .background(PhysioLensTheme.colors.brandGradient)
            .padding(2.dp)
            .clip(CircleShape)
            .background(Color.Black.copy(alpha = 0.6f)),
        contentAlignment = Alignment.Center
    ) {
        Text(
            name.trim().take(1).uppercase().ifEmpty { "P" },
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = Color.White
        )
    }
}

/** One right-rail action: a large icon with its count underneath. */
@Composable
private fun RailAction(
    icon: ImageVector,
    label: String,
    tint: Color,
    onClick: () -> Unit,
    tag: String,
    mirror: Boolean = false
) {
    val pop = remember { Animatable(1f) }
    var settled by remember { mutableStateOf(false) }
    LaunchedEffect(icon) {
        if (settled) {
            pop.snapTo(1.35f)
            pop.animateTo(1f, spring(dampingRatio = 0.4f, stiffness = Spring.StiffnessMedium))
        }
        settled = true
    }
    Column(
        modifier = Modifier
            .clip(RoundedCornerShape(16.dp))
            .clickable(role = Role.Button, onClick = onClick)
            .heightIn(min = 48.dp)
            .padding(horizontal = 6.dp, vertical = 4.dp)
            .testTag(tag),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Icon(
            icon,
            contentDescription = label,
            tint = tint,
            modifier = Modifier.size(32.dp).graphicsLayer {
                scaleX = pop.value * (if (mirror) -1f else 1f)
                scaleY = pop.value
            }
        )
        Text(label, style = MaterialTheme.typography.labelMedium, color = Color.White)
    }
}

@Composable
private fun OverlayChip(label: String) {
    Text(
        label,
        style = MaterialTheme.typography.labelMedium,
        color = Color.White,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier
            .clip(PillShape)
            .background(Color.White.copy(alpha = 0.18f))
            .padding(horizontal = 10.dp, vertical = 4.dp)
    )
}

/** Thin playback progress bar; tap or drag to seek, thicker while dragging. */
@Composable
private fun VideoScrubber(player: ExoPlayer, playing: Boolean, modifier: Modifier = Modifier) {
    var progress by remember { mutableStateOf(0f) }
    var dragging by remember { mutableStateOf(false) }

    LaunchedEffect(playing) {
        while (playing) {
            val duration = player.duration
            if (!dragging && duration > 0) progress = (player.currentPosition.toFloat() / duration).coerceIn(0f, 1f)
            delay(100)
        }
    }

    fun seekTo(fraction: Float) {
        val duration = player.duration
        if (duration > 0) player.seekTo((duration * fraction.coerceIn(0f, 1f)).toLong())
    }

    val accent = PhysioLensTheme.colors.accent
    val trackHeight by animateDpAsState(if (dragging) 6.dp else 2.dp, label = "scrubberHeight")
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(24.dp)
            .testTag("videoScrubber")
            .pointerInput(playing) {
                if (!playing) return@pointerInput
                detectTapGestures { offset -> seekTo(offset.x / size.width) }
            }
            .pointerInput(playing) {
                if (!playing) return@pointerInput
                detectHorizontalDragGestures(
                    onDragStart = { dragging = true },
                    onDragEnd = { seekTo(progress); dragging = false },
                    onDragCancel = { dragging = false },
                    onHorizontalDrag = { change, _ -> progress = (change.position.x / size.width).coerceIn(0f, 1f) }
                )
            },
        contentAlignment = Alignment.BottomStart
    ) {
        Box(Modifier.fillMaxWidth().height(trackHeight).background(Color.White.copy(alpha = 0.25f)))
        Box(Modifier.fillMaxWidth(progress).height(trackHeight).background(accent))
    }
}

/** A heart that floats up from the double-tap position and fades out. */
@Composable
private fun HeartBurst(at: Offset) {
    val alpha = remember { Animatable(0f) }
    val rise = remember { Animatable(0f) }
    val scale = remember { Animatable(0.5f) }
    LaunchedEffect(at) {
        launch { alpha.animateTo(1f, tween(150)); delay(400); alpha.animateTo(0f, tween(350)) }
        launch { rise.animateTo(-120f, tween(900, easing = EaseOut)) }
        launch { scale.animateTo(1.4f, spring(dampingRatio = Spring.DampingRatioMediumBouncy)) }
    }
    Box(Modifier.fillMaxSize()) {
        Icon(
            Icons.Filled.Favorite,
            contentDescription = null,
            tint = PhysioLensTheme.colors.like.copy(alpha = alpha.value),
            modifier = Modifier
                .size(72.dp)
                .offset { IntOffset((at.x - 36.dp.toPx()).roundToInt(), (at.y - 36.dp.toPx() + rise.value).roundToInt()) }
                .scale(scale.value)
        )
    }
}
