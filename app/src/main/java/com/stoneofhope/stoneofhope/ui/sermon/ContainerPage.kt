package com.stoneofhope.stoneofhope.ui.sermon

import com.stoneofhope.stoneofhope.ui.notes.SectionTitle
import com.stoneofhope.stoneofhope.data.sermon.SermonOutline
import com.stoneofhope.stoneofhope.data.model.NoteType
import kotlinx.coroutines.flow.emptyFlow
import androidx.compose.runtime.rememberUpdatedState
import android.app.Activity
import android.content.ContextWrapper
import android.content.res.Configuration
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.Surface
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.stoneofhope.stoneofhope.ui.common.AllowLandscape
import kotlinx.coroutines.delay
import com.stoneofhope.stoneofhope.ui.notes.NoteActionTarget
import com.stoneofhope.stoneofhope.data.notes.CompactSummary
import com.stoneofhope.stoneofhope.ui.notes.Sub
import android.content.ActivityNotFoundException
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material3.SmallFloatingActionButton
import androidx.core.content.FileProvider
import java.io.File
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Subtitles
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import com.stoneofhope.stoneofhope.R
import com.stoneofhope.stoneofhope.data.local.AppDatabase
import com.stoneofhope.stoneofhope.data.local.entity.NoteEntity
import com.stoneofhope.stoneofhope.data.local.entity.TagEntity
import com.stoneofhope.stoneofhope.data.notes.NoteRelations
import com.stoneofhope.stoneofhope.data.notes.NoteThread
import com.stoneofhope.stoneofhope.data.notes.ThreadItem
import com.stoneofhope.stoneofhope.data.notes.threadItem
import com.stoneofhope.stoneofhope.data.notes.VerseMarks
import com.stoneofhope.stoneofhope.data.sermon.ScriptCaptureDuration
import com.stoneofhope.stoneofhope.data.sermon.YouTubeLinkParser
import com.stoneofhope.stoneofhope.ui.bible.BibleRefLanguages
import com.stoneofhope.stoneofhope.ui.notes.NoteAction
import com.stoneofhope.stoneofhope.ui.notes.NoteActionsHost
import com.stoneofhope.stoneofhope.ui.notes.NoteCardUi
import com.stoneofhope.stoneofhope.ui.notes.NoteCards
import com.stoneofhope.stoneofhope.ui.notes.NoteListCard
import com.stoneofhope.stoneofhope.ui.notes.VerseAnchorCard
import com.stoneofhope.stoneofhope.ui.notes.VerseBackfillEffect
import com.stoneofhope.stoneofhope.ui.notes.rememberNoteActionsState
import com.stoneofhope.stoneofhope.ui.notes.textStyle
import com.stoneofhope.stoneofhope.ui.theme.AppTheme
import com.stoneofhope.stoneofhope.ui.today.ContainerNoteSheet
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.roundToInt
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** The notes of one sermon or video, as cards, oldest first (iOS `NoteListViewModel(filter: .forSermon)`). */
data class ContainerNotesState(
    val cards: List<NoteCardUi> = emptyList(),
    val allTags: List<TagEntity> = emptyList(),
    val loaded: Boolean = false,
    /** The reflections drawn under the anchors, by note id: each has a note's own actions. */
    val reflectionTargets: Map<String, NoteActionTarget> = emptyMap(),
) {
    fun actionTarget(noteId: String) = cards.firstOrNull { it.note.id == noteId }?.actionTarget() ?: reflectionTargets[noteId]
}

/** Cards for [notes] (the container's active notes); reflections stay under their anchor. */
@OptIn(ExperimentalCoroutinesApi::class)
internal fun containerNotes(db: AppDatabase, notes: Flow<List<NoteEntity>>, zone: ZoneId, selectedVersions: List<String>): Flow<ContainerNotesState> {
    val comments = notes.flatMapLatest { list ->
        if (list.isEmpty()) flowOf(emptyList()) else db.noteCommentDao().observeActiveForNotes(list.map { it.id })
    }
    return combine(
        notes, comments, db.tagDao().observeActiveByCreation(), db.userVerseDao().observeAll(),
        combine(db.indexedTextDao().observeActiveVerseMarks(), db.sermonDao().observeActiveIds(), ::Pair),
    ) { list, c, tags, verses, (markRows, sermonIds) ->
        val tagNames = tags.associate { it.id to it.name }
        val versesById = verses.associateBy { it.id }
        val marks = VerseMarks.byVerseId(markRows)
        val targets = mutableMapOf<String, NoteActionTarget>()
        fun commentsOf(noteId: String) = c.filter { it.noteId == noteId }.map { it.threadItem(tagNames) }
        val sections = list.filter { it.noteType == NoteType.OutlineSection }
        val headings = SermonOutline.headings(sections, list.filter { it.noteType == NoteType.BibleVerse })
        val topLevel = list.filter { it.noteType != NoteType.OutlineSection && !NoteRelations.isHiddenFromTopLevel(it, list, zone) }
            .sortedBy { it.createdAt }
        // Only a sermon has sections; without any the order is by time alone.
        val cards = SermonOutline.ordered(topLevel, sections)
            .map { note ->
                val card = NoteCards.card(note, list, c, tagNames, sermonIds.toSet(), versesById, zone, marks, selectedVersions)
                val own = commentsOf(note.id)
                if (!card.isAnchor) return@map card.copy(inline = NoteThread.inline(emptyList(), own))
                // Only those this anchor is the parent of: a verse saved on two days shows each reflection once.
                val reflections = NoteRelations.reflections(note, list, zone)
                    .filter { NoteRelations.parentAnchor(it, list, zone)?.id == note.id }
                    .map { r ->
                        val names = r.tagIds.mapNotNull(tagNames::get)
                        targets[r.id] = NoteActionTarget(r, r.content, null, names)
                        ThreadItem(
                            r.id, r.content, false, r.createdAt, r.starLevel, r.tagIds, names, isReflection = true,
                            isPinned = r.isPinned == true, replies = NoteThread.inline(emptyList(), commentsOf(r.id)),
                        )
                    }
                val ownCount = own.count { !it.isAnsweredMarker }
                card.copy(
                    sectionHeading = headings[note.id]?.content,
                    inline = NoteThread.inline(reflections, own),
                    thread = if (ownCount == 0) CompactSummary.Notes(reflections.size) else CompactSummary.Comments(ownCount + reflections.size),
                )
            }
        ContainerNotesState(cards, tags, loaded = true, reflectionTargets = targets)
    }
}

/** The photo picker's limit per pick; a few pages of notes fit in one go. */
private const val MAX_PHOTOS_AT_ONCE = 20

/** A fresh file in the cache's `camera` folder for the camera app to write to; earlier ones are cleared. */
private fun newCameraFile(context: Context): File {
    val dir = File(context.cacheDir, "camera").also { it.mkdirs() }
    dir.listFiles()?.forEach { it.delete() }
    return File(dir, "capture-${System.currentTimeMillis()}.jpg")
}

/** What the Script button reports. */
enum class ScriptResult { Saved, NoTranscript }

/** A phone turned sideways on a page with a video shows just the video; tablets keep the page. */
fun isVideoFullScreen(hasVideo: Boolean, smallestWidthDp: Int, landscape: Boolean): Boolean =
    hasVideo && smallestWidthDp < 600 && landscape

/** Lets the app drop its own bars (the audio bar) while a video fills the screen. */
object VideoFullScreenState {
    var active by mutableStateOf(false)
}

private const val FULL_SCREEN_BUTTONS_MILLIS = 5_000L
private const val FULL_SCREEN_BANNER_MILLIS = 2_000L
private const val EXISTING_VERSE_MILLIS = 600L

/** iOS `verseTextUnavailable` (userInfo "offline"): why a just-saved verse has no text yet. */
enum class VerseTextNotice { Offline, Unavailable }

/** iOS shows the verse-text notice for 6 seconds. */
private const val VERSE_NOTICE_MILLIS = 6_000L

/**
 * iOS `ContainerNoteListView`, shared by the sermon and video pages: the inline video (full screen when
 * the phone is turned), the page's info bar, the notes, and "＋" for a new note. iOS also has frame
 * capture over the video.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ContainerPage(
    title: String,
    notes: ContainerNotesState,
    videoID: String?,
    thumbnailUrl: String?,
    autoplay: Boolean,
    sectionDay: LocalDate?,
    bibleRefLanguages: BibleRefLanguages,
    scriptSeconds: Int,
    onScriptSeconds: (Int) -> Unit,
    onScript: suspend (time: Double?) -> ScriptResult,
    onBack: () -> Unit,
    onAction: (NoteEntity, NoteAction) -> Unit,
    onSaveNote: (content: String, chapterNote: Boolean) -> Unit,
    isOnline: Boolean,
    onBackfillVerse: (noteId: String) -> Unit,
    verseNotices: Flow<VerseTextNotice>,
    onAddImages: (List<Uri>) -> Unit,
    imageErrors: Flow<Unit>,
    snackbar: SnackbarHostState,
    /** A verse typed again into a sermon: the page goes to its note and opens the comment sheet. */
    existingVerse: Flow<String> = emptyFlow(),
    onSectionTitle: (noteId: String, title: String) -> Unit = { _, _ -> },
    actions: @Composable () -> Unit,
    infoBar: @Composable () -> Unit,
) {
    val c = AppTheme.colors
    val context = LocalContext.current
    val player = videoID?.let { rememberYouTubePlayerState(it, autoplay) }
    var sheetOpen by rememberSaveable { mutableStateOf(false) }
    var durationOpen by rememberSaveable { mutableStateOf(false) }
    val noteActions = rememberNoteActionsState()
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    var knownIds by remember { mutableStateOf<Set<String>?>(null) }
    val cards by rememberUpdatedState(notes.cards)
    val scriptSaved = stringResource(R.string.script_saved)
    val scriptNone = stringResource(R.string.script_none)
    val verseOffline = stringResource(R.string.verse_text_offline)
    val verseUnavailable = stringResource(R.string.verse_text_unavailable)
    val imageFailed = stringResource(R.string.image_add_failed)
    val noCamera = stringResource(R.string.camera_unavailable)
    val scriptCaptured = stringResource(R.string.script_captured)

    val configuration = LocalConfiguration.current
    val fullScreen = isVideoFullScreen(
        hasVideo = player != null,
        smallestWidthDp = configuration.smallestScreenWidthDp,
        landscape = configuration.orientation == Configuration.ORIENTATION_LANDSCAPE,
    )
    // Rotation is held in portrait while something is being typed or picked.
    if (player != null && !sheetOpen && !durationOpen && noteActions.noteId == null && !WindowInsets.isImeVisible) AllowLandscape()
    var banner by remember { mutableStateOf<String?>(null) }
    var showNewest by remember { mutableStateOf(false) }
    LaunchedEffect(banner) {
        if (banner != null) {
            delay(FULL_SCREEN_BANNER_MILLIS)
            banner = null
        }
    }
    LaunchedEffect(fullScreen, showNewest) {
        // A note captured in full screen is shown when the list comes back.
        if (!fullScreen && showNewest) {
            listState.scrollToItem(notes.cards.size)
            showNewest = false
        }
    }
    if (fullScreen) FullScreenEffect()

    // Photos: the picker needs no permission; the camera app writes into a file we hand it (no permission either).
    val pickPhotos = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(MAX_PHOTOS_AT_ONCE)) { uris ->
        if (uris.isNotEmpty()) onAddImages(uris)
    }
    var cameraFile by rememberSaveable { mutableStateOf<String?>(null) }
    val takePhoto = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { taken ->
        val path = cameraFile
        cameraFile = null
        if (taken && path != null) onAddImages(listOf(Uri.fromFile(File(path))))
    }
    LaunchedEffect(imageErrors) { imageErrors.collect { snackbar.showSnackbar(imageFailed) } }

    LaunchedEffect(verseNotices) {
        verseNotices.collectLatest { notice ->
            val message = if (notice == VerseTextNotice.Offline) verseOffline else verseUnavailable
            // Leaving the timeout dismisses it.
            withTimeoutOrNull(VERSE_NOTICE_MILLIS) { snackbar.showSnackbar(message, duration = SnackbarDuration.Indefinite) }
        }
    }

    // iOS scrolls to what was just added. Outline sections sit above older notes, so it is not always at the bottom.
    val ids = notes.cards.map { it.note.id }
    LaunchedEffect(ids, notes.loaded) {
        if (!notes.loaded) return@LaunchedEffect
        val known = knownIds
        knownIds = ids.toSet()
        if (known == null) return@LaunchedEffect
        val added = ids.indexOfFirst { it !in known }
        if (added >= 0) listState.animateScrollToItem(added)
    }
    LaunchedEffect(existingVerse) {
        existingVerse.collectLatest { id ->
            val index = cards.indexOfFirst { it.note.id == id }
            if (index < 0) return@collectLatest
            listState.animateScrollToItem(index)
            delay(EXISTING_VERSE_MILLIS)
            noteActions.openSub(id, Sub.Comment)
        }
    }

    Box(Modifier.fillMaxSize().background(c.pageBackground)) {
        Column(if (fullScreen) Modifier.fillMaxSize().background(Color.Black) else Modifier.fillMaxSize().safeDrawingPadding()) {
            if (!fullScreen) TopAppBar(
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f, fill = false))
                        if (player != null) {
                            IconButton(onClick = { durationOpen = true }, modifier = Modifier.size(32.dp).testTag("scriptDuration")) {
                                Icon(Icons.Outlined.Settings, stringResource(R.string.script_duration_title), tint = c.neutral90, modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, stringResource(R.string.back)) } },
                actions = { actions() },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = c.pageBackground),
                windowInsets = androidx.compose.foundation.layout.WindowInsets(0),
            )
            if (player != null) {
                // One call for both layouts, so rotating keeps the same player and position.
                YouTubePlayerView(player, thumbnailUrl, if (fullScreen) Modifier.fillMaxSize().displayCutoutPadding() else Modifier.videoAspect())
                if (!fullScreen) {
                    VideoToolsRow(
                        videoID = player.videoID,
                        onScript = {
                            val result = onScript(player.currentTime())
                            scope.launch { snackbar.showSnackbar(if (result == ScriptResult.Saved) scriptSaved else scriptNone) }
                        },
                    )
                }
            }
            if (!fullScreen) {
                infoBar()
                HorizontalDivider(color = c.neutral20)
                LazyColumn(
                    state = listState,
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 96.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f).fillMaxWidth().testTag("containerNotes"),
                ) {
                    items(notes.cards, key = { it.note.id }) { card ->
                        VerseBackfillEffect(card, isOnline, onBackfillVerse)
                        val onComment = { noteActions.openSub(card.note.id, Sub.Comment) }
                        if (card.isAnchor) {
                            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                card.sectionHeading?.let { heading -> SectionTitle(card.note.id, heading) { onSectionTitle(card.note.id, it) } }
                                VerseAnchorCard(
                                    card, sectionDay, onOpen = null, onMenu = { noteActions.open(card.note.id) },
                                    onReflectionMenu = noteActions::open,
                                    onReflectionEdit = { noteActions.openSub(it, Sub.Edit) },
                                    onComment = onComment,
                                )
                            }
                        } else {
                            NoteListCard(
                                card = card, sectionDay = sectionDay, maxLines = Int.MAX_VALUE, verseExpanded = false, verseBlocks = emptyList(),
                                onOpen = null, onMenu = { noteActions.open(card.note.id) },
                                onToggleVerse = {},
                                onComment = onComment,
                            )
                        }
                    }
                    if (notes.loaded && notes.cards.isEmpty()) {
                        item(key = "empty") {
                            Text(
                                stringResource(R.string.sermon_notes_empty), style = textStyle(15), color = c.neutral90,
                                modifier = Modifier.fillMaxWidth().padding(top = 32.dp).testTag("containerEmpty"),
                            )
                        }
                    }
                }
            }
        }
        if (fullScreen && player != null) {
            FullScreenVideoTools(
                player = player,
                onScript = {
                    val saved = onScript(player.currentTime()) == ScriptResult.Saved
                    if (saved) showNewest = true
                    banner = if (saved) scriptCaptured else scriptNone
                },
            )
            banner?.let {
                Surface(
                    shape = RoundedCornerShape(50), color = Color.Black.copy(alpha = 0.7f), contentColor = Color.White,
                    modifier = Modifier.align(Alignment.TopCenter).padding(top = 16.dp).testTag("fullScreenBanner"),
                ) { Text(it, Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) }
            }
        }
        if (!fullScreen) {
            FloatingActionButton(
                onClick = { sheetOpen = true },
                modifier = Modifier.align(Alignment.BottomEnd).navigationBarsPadding().padding(20.dp).testTag("containerAddNote"),
            ) { Icon(Icons.Filled.Add, stringResource(R.string.new_note)) }
            Row(
                Modifier.align(Alignment.BottomStart).navigationBarsPadding().padding(20.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                SmallFloatingActionButton(
                    onClick = {
                        val file = newCameraFile(context)
                        cameraFile = file.path
                        try {
                            takePhoto.launch(FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file))
                        } catch (_: ActivityNotFoundException) {
                            cameraFile = null
                            scope.launch { snackbar.showSnackbar(noCamera) }
                        }
                    },
                    modifier = Modifier.testTag("containerCamera"),
                ) { Icon(Icons.Outlined.PhotoCamera, stringResource(R.string.take_photo)) }
                SmallFloatingActionButton(
                    onClick = { pickPhotos.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                    modifier = Modifier.testTag("containerGallery"),
                ) { Icon(Icons.Outlined.PhotoLibrary, stringResource(R.string.choose_photos)) }
            }
            SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 80.dp))
        }
    }

    if (sheetOpen) {
        ContainerNoteSheet(
            bibleRefLanguages = bibleRefLanguages,
            onDismiss = { sheetOpen = false },
            onSave = { content, chapterNote -> sheetOpen = false; onSaveNote(content, chapterNote) },
        )
    }
    if (durationOpen) ScriptDurationDialog(scriptSeconds, onScriptSeconds) { durationOpen = false }
    NoteActionsHost(state = noteActions, target = noteActions.noteId?.let(notes::actionTarget), allTags = notes.allTags, onAction = onAction)
}

/** Under the video: Script and open in YouTube (iOS draws these over the video). */
@Composable
private fun VideoToolsRow(videoID: String, onScript: suspend () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        AssistChip(
            onClick = {
                if (!busy) scope.launch { busy = true; try { onScript() } finally { busy = false } }
            },
            label = { Text(stringResource(R.string.script_capture)) },
            leadingIcon = {
                if (busy) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                else Icon(Icons.Outlined.Subtitles, null, modifier = Modifier.size(18.dp))
            },
            modifier = Modifier.padding(start = 8.dp).testTag("scriptCapture"),
        )
        Spacer(Modifier.weight(1f))
        IconButton(onClick = { openUrl(context, YouTubeLinkParser.watchUrl(videoID)) }) {
            Icon(Icons.AutoMirrored.Outlined.OpenInNew, stringResource(R.string.open_in_youtube))
        }
    }
}

/** Hides the system bars while the video fills the screen. */
@Composable
private fun FullScreenEffect() {
    val view = LocalView.current
    DisposableEffect(view) {
        val window = view.context.findActivity()?.window
        val controller = window?.let { WindowCompat.getInsetsController(it, view) }
        controller?.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller?.hide(WindowInsetsCompat.Type.systemBars())
        VideoFullScreenState.active = true
        onDispose {
            controller?.show(WindowInsetsCompat.Type.systemBars())
            VideoFullScreenState.active = false
        }
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

/**
 * Script and open in YouTube on the full-screen video: shown for a few seconds after each touch, at the
 * right edge where the YouTube player has no controls of its own.
 */
@Composable
private fun BoxScope.FullScreenVideoTools(player: YouTubePlayerState, onScript: suspend () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var touches by remember { mutableIntStateOf(0) }
    var visible by remember { mutableStateOf(true) }
    DisposableEffect(player) {
        player.onTouched = { touches++ }
        onDispose { player.onTouched = {} }
    }
    LaunchedEffect(touches, busy) {
        visible = true
        if (!busy) {
            delay(FULL_SCREEN_BUTTONS_MILLIS)
            visible = false
        }
    }
    if (!visible) return
    val colors = IconButtonDefaults.iconButtonColors(containerColor = Color.Black.copy(alpha = 0.55f), contentColor = Color.White)
    Column(
        Modifier.align(Alignment.CenterEnd).displayCutoutPadding().padding(end = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        IconButton(
            onClick = { if (!busy) scope.launch { busy = true; try { onScript() } finally { busy = false } } },
            colors = colors,
            modifier = Modifier.testTag("fullScreenScript"),
        ) {
            if (busy) CircularProgressIndicator(Modifier.size(18.dp), color = Color.White, strokeWidth = 2.dp)
            else Icon(Icons.Outlined.Subtitles, stringResource(R.string.script_capture))
        }
        IconButton(onClick = { openUrl(context, YouTubeLinkParser.watchUrl(player.videoID)) }, colors = colors) {
            Icon(Icons.AutoMirrored.Outlined.OpenInNew, stringResource(R.string.open_in_youtube))
        }
    }
}

/** iOS `scriptDurationQuickSettingsSheet`: 1–30 seconds, default 10. */
@Composable
private fun ScriptDurationDialog(seconds: Int, onChange: (Int) -> Unit, onDismiss: () -> Unit) {
    var value by remember { mutableFloatStateOf(seconds.toFloat()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.script_duration_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val n = value.roundToInt()
                Text(pluralStringResource(R.plurals.script_duration_value, n, n), style = MaterialTheme.typography.titleMedium)
                Slider(
                    value = value, onValueChange = { value = it },
                    valueRange = ScriptCaptureDuration.MIN.toFloat()..ScriptCaptureDuration.MAX.toFloat(),
                    steps = ScriptCaptureDuration.MAX - ScriptCaptureDuration.MIN - 1,
                )
                Text(stringResource(R.string.script_duration_footer), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        confirmButton = { TextButton(onClick = { onChange(value.roundToInt()); onDismiss() }) { Text(stringResource(R.string.bible_ref_done)) } },
    )
}

/** PDFs and non-YouTube links go to the browser, as on iOS. */
fun openUrl(context: Context, url: String) {
    val trimmed = url.trim()
    val uri = (if (trimmed.contains("://")) trimmed else "https://$trimmed").toUri()
    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, uri)) }
        .onFailure { Toast.makeText(context, R.string.link_open_failed, Toast.LENGTH_SHORT).show() }
}
