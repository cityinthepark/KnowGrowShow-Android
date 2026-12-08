package com.stoneofhope.stoneofhope.ui.sermon

import com.stoneofhope.stoneofhope.data.sermon.SermonOutlineItem
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import com.stoneofhope.stoneofhope.data.sermon.SermonOutline
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Headphones
import androidx.compose.material.icons.outlined.Sell
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.stoneofhope.stoneofhope.R
import com.stoneofhope.stoneofhope.data.bible.BibleBooks
import com.stoneofhope.stoneofhope.data.bible.BibleVersions
import com.stoneofhope.stoneofhope.data.bible.BookChapter
import com.stoneofhope.stoneofhope.data.image.NoteImageStore
import com.stoneofhope.stoneofhope.data.image.SavedImage
import com.stoneofhope.stoneofhope.data.image.TextRecognizing
import com.stoneofhope.stoneofhope.data.local.AppDatabase
import com.stoneofhope.stoneofhope.data.local.entity.NoteEntity
import com.stoneofhope.stoneofhope.data.local.entity.SermonEntity
import com.stoneofhope.stoneofhope.data.local.entity.YouTubeVideoEntity
import com.stoneofhope.stoneofhope.data.repository.NoteActionRepository
import com.stoneofhope.stoneofhope.data.repository.NoteInputSaveResult
import com.stoneofhope.stoneofhope.data.repository.NoteRepository
import com.stoneofhope.stoneofhope.data.sermon.ScriptCapturePreferences
import com.stoneofhope.stoneofhope.data.sermon.SermonRepository
import com.stoneofhope.stoneofhope.data.sermon.SermonRules
import com.stoneofhope.stoneofhope.data.sermon.TranscriptSegment
import com.stoneofhope.stoneofhope.data.sermon.TranscriptSnippet
import com.stoneofhope.stoneofhope.data.sermon.VideoRepository
import com.stoneofhope.stoneofhope.data.sermon.YouTubeVideoTitleParser
import com.stoneofhope.stoneofhope.data.sermon.YouTubeWeb
import com.stoneofhope.stoneofhope.data.settings.BibleVersionPreferences
import com.stoneofhope.stoneofhope.data.sync.NetworkMonitor
import com.stoneofhope.stoneofhope.ui.bible.BibleRefLanguages
import com.stoneofhope.stoneofhope.ui.notes.NoteAction
import com.stoneofhope.stoneofhope.ui.notes.NoteActionDispatcher
import com.stoneofhope.stoneofhope.ui.notes.TagPickerSheet
import com.stoneofhope.stoneofhope.ui.notes.TagPill
import com.stoneofhope.stoneofhope.ui.notes.textStyle
import com.stoneofhope.stoneofhope.ui.theme.AppTheme
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.Clock
import java.time.ZoneId
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** A row read from Room: [loaded] is false until the first emission, so "not found" never flashes. */
data class Loaded<T>(val loaded: Boolean = false, val value: T? = null)

/** How the sermon page treats its video when opened (iOS `SermonNoteVideoEntry`). */
enum class VideoEntry { Default, Autoplay, Suppressed }

/** Shared by the sermon and video pages: languages, the Script window and its transcript cache. */
abstract class ContainerViewModel(
    private val web: YouTubeWeb,
    private val scriptPrefs: ScriptCapturePreferences,
    bibleVersions: BibleVersionPreferences,
    private val network: NetworkMonitor,
    protected val noteRepository: NoteRepository,
    private val imageStore: NoteImageStore,
    private val textRecognizer: TextRecognizing,
) : ViewModel() {
    protected val zone: ZoneId get() = ZoneId.systemDefault()
    protected val selected = bibleVersions.selectedVersions()

    val bibleRefLanguages = BibleRefLanguages(
        matching = BibleVersions.bookMatchingLanguages(selected),
        display = BibleVersions.primaryBookDisplayLanguage(selected),
        secondary = BibleVersions.secondaryBookDisplayLanguage(selected),
    )

    /** iOS `selectedBibleVersionsBracketed`: "[KJV] [CUV]". */
    val versionsLabel: String = selected.joinToString(" ") { "[" + BibleVersions.toDisplay(it) + "]" }

    val scriptSeconds: StateFlow<Int> = scriptPrefs.secondsFlow

    fun setScriptSeconds(value: Int) {
        scriptPrefs.seconds = value
    }

    private var transcript: List<TranscriptSegment>? = null
    private var transcriptFetched = false

    /** Rows missing verse text fetch it again when this turns true (iOS `NoteCellView.task(id: isOnline)`). */
    val isOnline: StateFlow<Boolean> = network.isOnline

    private val _verseNotices = MutableSharedFlow<VerseTextNotice>(extraBufferCapacity = 1)

    /** iOS `verseTextUnavailable`: a verse was saved without its text; the page shows why. */
    val verseNotices: SharedFlow<VerseTextNotice> = _verseNotices.asSharedFlow()

    protected fun noticeIfTextMissing(result: NoteInputSaveResult?) {
        if ((result as? NoteInputSaveResult.Verse)?.result?.textMissing != true) return
        _verseNotices.tryEmit(if (network.isOnline.value) VerseTextNotice.Unavailable else VerseTextNotice.Offline)
    }

    private val _imageErrors = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    /** A photo that could not be read or saved: the page says so. */
    val imageErrors: SharedFlow<Unit> = _imageErrors.asSharedFlow()

    protected abstract suspend fun addImageNote(saved: SavedImage)

    /** The words found in a photo become a note of their own, like a Script (iOS `addOCRNoteIfNeeded`). */
    protected abstract suspend fun addRecognizedText(text: String)

    /**
     * iOS `processImages` / `processImage`: each photo is saved as an Image note, then the words read from it,
     * if any, as a note after it.
     */
    fun addImages(uris: List<Uri>) {
        viewModelScope.launch {
            for (uri in uris) {
                val image = imageStore.import(uri)
                if (image == null) {
                    _imageErrors.tryEmit(Unit)
                    continue
                }
                addImageNote(image.saved)
                val text = textRecognizer.recognize(image.bitmap)
                image.bitmap.recycle()
                if (text.isNotBlank()) addRecognizedText(text)
            }
        }
    }

    /** iOS `backfillMissingVerseText`: fill an anchor's missing versions (no-op when nothing can be fetched). */
    fun backfillVerse(noteId: String) {
        viewModelScope.launch { noteRepository.ensureUserVerses(noteId) }
    }

    /** iOS Script button: the captions before the playhead, saved as a note, or nothing when there are none. */
    protected suspend fun scriptText(videoID: String, time: Double?): String? {
        if (time == null) return null
        if (!transcriptFetched) {
            transcript = web.transcript(videoID)
            transcriptFetched = transcript != null
        }
        val segments = transcript ?: return null
        return TranscriptSnippet.noteText(time, segments, scriptSeconds.value)
    }
}

@HiltViewModel
class SermonViewModel @Inject constructor(
    savedState: SavedStateHandle,
    db: AppDatabase,
    private val sermons: SermonRepository,
    private val actions: NoteActionRepository,
    private val audio: SermonAudioPlayer,
    web: YouTubeWeb,
    scriptPrefs: ScriptCapturePreferences,
    bibleVersions: BibleVersionPreferences,
    private val clock: Clock,
    network: NetworkMonitor,
    noteRepository: NoteRepository,
    imageStore: NoteImageStore,
    textRecognizer: TextRecognizing,
) : ContainerViewModel(web, scriptPrefs, bibleVersions, network, noteRepository, imageStore, textRecognizer) {

    val sermonId: String = checkNotNull(savedState[ARG_ID])
    val entry: VideoEntry = VideoEntry.entries[savedState.get<Int>(ARG_ENTRY) ?: 0]
    val notice: SermonNotice = SermonNotice.entries[savedState.get<Int>(ARG_NOTICE) ?: 0]

    /** The chapter the page was opened from (iOS `defaultBookChapter`). */
    private val fromChapter: BookChapter? = run {
        val b = savedState.get<Int>(ARG_BOOK) ?: -1
        val c = savedState.get<Int>(ARG_CHAPTER) ?: -1
        if (b > 0 && c > 0) BookChapter(b, c) else null
    }

    /** A deleted sermon reads as missing. */
    val sermonState: StateFlow<Loaded<SermonEntity>> = db.sermonDao().observeById(sermonId)
        .map { Loaded(true, it?.takeIf { s -> s.deletedAt == null }) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), Loaded())

    private val sermon get() = sermonState.value

    val notes: StateFlow<ContainerNotesState> = containerNotes(db, db.noteDao().observeForSermons(listOf(sermonId)), zone, selected)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ContainerNotesState())

    /** iOS `anchorChapter`: the chapter the page came from, else the sermon's first. */
    fun anchorChapter(s: SermonEntity): BookChapter? =
        fromChapter ?: s.bookOrd?.let { b -> s.chapters.firstOrNull()?.let { BookChapter(b, it) } }

    fun saveNote(content: String, chapterNote: Boolean) {
        val s = sermon.value ?: return
        viewModelScope.launch {
            val result = sermons.saveNote(sermonId, content, anchorChapter(s), chapterNote, zone)
            noticeIfTextMissing(result)
            val verse = (result as? NoteInputSaveResult.Verse)?.result
            if (verse != null && verse.alreadyThere && verse.reflection == null) _existingVerse.tryEmit(verse.anchor.id)
        }
    }

    private val _existingVerse = MutableSharedFlow<String>(extraBufferCapacity = 1)

    /** iOS `verseAlreadyInSermon`: the typed verses are already in the sermon's notes. */
    val existingVerse: SharedFlow<String> = _existingVerse.asSharedFlow()

    private val _capturedOutline = MutableStateFlow<String?>(null)

    /** Text just read from a picture that looks like the outline slide, waiting for a yes or no. */
    val capturedOutline: StateFlow<String?> = _capturedOutline.asStateFlow()

    fun outlineItems(text: String) = SermonOutline.items(text, bibleRefLanguages.matching)

    fun createOutline() {
        val text = _capturedOutline.value ?: return
        _capturedOutline.value = null
        viewModelScope.launch { sermons.addOutline(sermonId, text, zone) }
    }

    fun dismissOutline() {
        _capturedOutline.value = null
    }

    fun setSectionTitle(noteId: String, title: String) {
        viewModelScope.launch { noteRepository.setSectionTitle(noteId, title) }
    }

    override suspend fun addImageNote(saved: SavedImage) {
        noteRepository.addImageNote(saved, sermonId = sermonId)
    }

    override suspend fun addRecognizedText(text: String) {
        if (sermon.value == null) return
        sermons.saveScriptText(sermonId, text)
        // One matching line can be chance; an outline has at least two points.
        if (outlineItems(text).size >= 2) _capturedOutline.value = text
    }

    fun onAction(note: NoteEntity, action: NoteAction) {
        viewModelScope.launch { NoteActionDispatcher.dispatch(actions, note, action, zone = zone) }
    }

    fun playAudio() {
        val s = sermon.value ?: return
        val url = s.audioUrl?.trim()?.ifEmpty { null } ?: return
        audio.play(url, s.title, s.chapterRange?.trim()?.ifEmpty { null }, s.preacher, s.id)
    }

    suspend fun captureScript(time: Double?): ScriptResult {
        val s = sermon.value ?: return ScriptResult.NoTranscript
        val videoID = SermonRules.youTubeID(s) ?: return ScriptResult.NoTranscript
        val text = scriptText(videoID, time) ?: return ScriptResult.NoTranscript
        sermons.saveScriptText(sermonId, text)
        return ScriptResult.Saved
    }

    fun today() = clock.instant().atZone(zone).toLocalDate()

    companion object {
        const val ARG_ID = "sermonId"
        const val ARG_BOOK = "book"
        const val ARG_CHAPTER = "chapter"
        const val ARG_ENTRY = "entry"
        const val ARG_NOTICE = "notice"
    }
}

/** iOS `SermonNoteView`. */
@Composable
fun SermonScreen(
    onBack: () -> Unit,
    onEdit: (String) -> Unit,
    onOpenVersions: () -> Unit,
    viewModel: SermonViewModel = hiltViewModel(),
) {
    val sermonState by viewModel.sermonState.collectAsStateWithLifecycle()
    val notes by viewModel.notes.collectAsStateWithLifecycle()
    val isOnline by viewModel.isOnline.collectAsStateWithLifecycle()
    val scriptSeconds by viewModel.scriptSeconds.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val context = LocalContext.current
    NoticeEffect(viewModel.notice, snackbar)
    val capturedOutline by viewModel.capturedOutline.collectAsStateWithLifecycle()
    capturedOutline?.let { OutlineDialog(viewModel.outlineItems(it), viewModel::createOutline, viewModel::dismissOutline) }

    val s = sermonState.value
    if (s == null) {
        MissingPage(stringResource(R.string.sermon_not_found), loaded = sermonState.loaded, onBack = onBack)
        return
    }
    val c = AppTheme.colors
    ContainerPage(
        title = s.title.ifBlank { stringResource(R.string.sermon_untitled) },
        notes = notes,
        videoID = SermonRules.youTubeID(s).takeIf { viewModel.entry != VideoEntry.Suppressed },
        thumbnailUrl = null,
        autoplay = viewModel.entry == VideoEntry.Autoplay,
        sectionDay = SermonRules.day(s.preachedOn) ?: viewModel.today(),
        bibleRefLanguages = viewModel.bibleRefLanguages,
        scriptSeconds = scriptSeconds,
        onScriptSeconds = viewModel::setScriptSeconds,
        onScript = viewModel::captureScript,
        onBack = onBack,
        onAction = viewModel::onAction,
        onSaveNote = viewModel::saveNote,
        isOnline = isOnline,
        onBackfillVerse = viewModel::backfillVerse,
        verseNotices = viewModel.verseNotices,
        onAddImages = viewModel::addImages,
        imageErrors = viewModel.imageErrors,
        snackbar = snackbar,
        existingVerse = viewModel.existingVerse,
        onSectionTitle = viewModel::setSectionTitle,
        actions = {
            if (s.isUserData) TextButton(onClick = { onEdit(s.id) }, modifier = Modifier.testTag("sermonEdit")) { Text(stringResource(R.string.action_edit)) }
        },
        infoBar = {
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    s.chapterRange?.trim()?.takeIf { it.isNotEmpty() }?.let { ReferenceChip(it) }
                    Spacer(Modifier.weight(1f))
                    // iOS opens the Bible versions page from here (`goToAvailableBibleVersions`).
                    Text(
                        viewModel.versionsLabel, style = textStyle(12, weight = FontWeight.SemiBold), color = c.blue80,
                        modifier = Modifier.clickable(onClick = onOpenVersions).padding(vertical = 8.dp).testTag("sermonVersions"),
                    )
                }
                val audio = s.audioUrl?.trim()?.ifEmpty { null }
                val pdf = s.pdfUrl?.trim()?.ifEmpty { null }
                if (audio != null || pdf != null) {
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        if (audio != null) {
                            IconButton(onClick = viewModel::playAudio, modifier = Modifier.testTag("sermonAudio")) {
                                Icon(Icons.Outlined.Headphones, stringResource(R.string.sermon_play_audio), tint = c.blue80)
                            }
                        }
                        if (pdf != null) {
                            IconButton(onClick = { openUrl(context, pdf) }, modifier = Modifier.testTag("sermonPdf")) {
                                Icon(Icons.Outlined.Description, stringResource(R.string.sermon_open_pdf), tint = c.blue80)
                            }
                        }
                    }
                }
            }
        },
    )
}

/** iOS asks once before building the sections of a captured outline. */
@Composable
private fun OutlineDialog(items: List<SermonOutlineItem>, onCreate: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.outline_found, items.size)) },
        text = {
            Text(
                items.joinToString("\n") { "${it.title}  (${it.verseLabel})" },
                modifier = Modifier.verticalScroll(rememberScrollState()).testTag("outlineList"),
            )
        },
        confirmButton = { TextButton(onClick = onCreate, modifier = Modifier.testTag("outlineCreate")) { Text(stringResource(R.string.action_create)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
fun ReferenceChip(text: String) {
    val c = AppTheme.colors
    Surface(shape = RoundedCornerShape(50), color = c.bibleVerseChip.background, contentColor = c.bibleVerseChip.foreground) {
        Text("✝️ $text", style = textStyle(13, weight = FontWeight.SemiBold), modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp))
    }
}

/** The duplicate notice iOS meant to show (D3), once per page. */
@Composable
internal fun NoticeEffect(notice: SermonNotice, snackbar: SnackbarHostState) {
    var shown by rememberSaveable { mutableStateOf(false) }
    val message = when (notice) {
        SermonNotice.None -> null
        SermonNotice.SermonExists -> stringResource(R.string.notice_sermon_exists)
        SermonNotice.VideoExists -> stringResource(R.string.notice_video_exists)
        SermonNotice.LinkIsVideo -> stringResource(R.string.notice_link_is_video)
        SermonNotice.LinkIsSermon -> stringResource(R.string.notice_link_is_sermon)
    }
    LaunchedEffect(notice) {
        if (shown || message == null) return@LaunchedEffect
        shown = true
        snackbar.showSnackbar(message)
    }
}

@Composable
internal fun MissingPage(message: String, loaded: Boolean, onBack: () -> Unit) {
    Box(Modifier.fillMaxSize().safeDrawingPadding()) {
        IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, stringResource(R.string.back)) }
        if (loaded) Text(message, color = AppTheme.colors.neutral90, modifier = Modifier.align(Alignment.Center))
    }
}

// MARK: - Video page

@HiltViewModel
class VideoViewModel @Inject constructor(
    savedState: SavedStateHandle,
    db: AppDatabase,
    private val videos: VideoRepository,
    private val actions: NoteActionRepository,
    web: YouTubeWeb,
    scriptPrefs: ScriptCapturePreferences,
    bibleVersions: BibleVersionPreferences,
    private val clock: Clock,
    network: NetworkMonitor,
    noteRepository: NoteRepository,
    imageStore: NoteImageStore,
    textRecognizer: TextRecognizing,
) : ContainerViewModel(web, scriptPrefs, bibleVersions, network, noteRepository, imageStore, textRecognizer) {

    val youtubeID: String = checkNotNull(savedState[ARG_ID])
    val notice: SermonNotice = SermonNotice.entries[savedState.get<Int>(SermonViewModel.ARG_NOTICE) ?: 0]

    /** Personal rows only; a sermon's index row is not a video (iOS `personalYouTubeVideo`). */
    val videoState: StateFlow<Loaded<YouTubeVideoEntity>> = db.youTubeVideoDao().observeById(youtubeID)
        .map { Loaded(true, it?.takeIf { v -> v.deletedAt == null && v.sermonId == null }) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), Loaded())

    private val video get() = videoState.value

    val notes: StateFlow<ContainerNotesState> = containerNotes(db, db.noteDao().observeForVideos(listOf(youtubeID)), zone, selected)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ContainerNotesState())

    fun anchorChapter(v: YouTubeVideoEntity): BookChapter? =
        v.bookOrd?.let { b -> v.chapterOrd?.let { BookChapter(b, it) } }

    /**
     * iOS `displayBibleReferenceText`: "Genesis 3", or "Genesis 3:9" when the title's verse is in the
     * same book and chapter as the stored anchor.
     */
    fun referenceLabel(v: YouTubeVideoEntity): String? {
        val chapter = anchorChapter(v) ?: return null
        val name = BibleBooks.name(chapter.bookOrd, bibleRefLanguages.display)
        val fromTitle = YouTubeVideoTitleParser.anchor(v.title, bibleRefLanguages.matching)
        val start = fromTitle.verseStart
        if (fromTitle.bookOrd != chapter.bookOrd || fromTitle.chapterOrd != chapter.chapterOrd || start == null) return "$name ${chapter.chapterOrd}"
        val end = fromTitle.verseEnd
        return if (end != null && end != start) "$name ${chapter.chapterOrd}:$start-$end" else "$name ${chapter.chapterOrd}:$start"
    }

    fun saveNote(content: String, chapterNote: Boolean) {
        val v = video.value ?: return
        viewModelScope.launch { noticeIfTextMissing(videos.saveNote(youtubeID, content, anchorChapter(v), chapterNote, zone)) }
    }

    override suspend fun addImageNote(saved: SavedImage) {
        noteRepository.addImageNote(saved, youtubeID = youtubeID)
    }

    override suspend fun addRecognizedText(text: String) {
        if (video.value == null) return
        videos.saveScriptText(youtubeID, text)
    }

    fun onAction(note: NoteEntity, action: NoteAction) {
        viewModelScope.launch { NoteActionDispatcher.dispatch(actions, note, action, zone = zone) }
    }

    fun addTag(name: String) { viewModelScope.launch { videos.addTag(youtubeID, name) } }

    fun removeTag(tagId: String) { viewModelScope.launch { videos.removeTag(youtubeID, tagId) } }

    fun delete(onDone: () -> Unit) {
        viewModelScope.launch { videos.delete(youtubeID); onDone() }
    }

    suspend fun captureScript(time: Double?): ScriptResult {
        val v = video.value ?: return ScriptResult.NoTranscript
        val text = scriptText(youtubeID, time) ?: return ScriptResult.NoTranscript
        videos.saveScriptText(youtubeID, text)
        return ScriptResult.Saved
    }

    fun today() = clock.instant().atZone(zone).toLocalDate()

    companion object {
        const val ARG_ID = "youtubeID"
    }
}

/** iOS `YouTubeVideoNoteView`. */
@Composable
fun VideoScreen(onBack: () -> Unit, viewModel: VideoViewModel = hiltViewModel()) {
    val videoState by viewModel.videoState.collectAsStateWithLifecycle()
    val notes by viewModel.notes.collectAsStateWithLifecycle()
    val isOnline by viewModel.isOnline.collectAsStateWithLifecycle()
    val scriptSeconds by viewModel.scriptSeconds.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    var confirmDelete by rememberSaveable { mutableStateOf(false) }
    var tagsOpen by rememberSaveable { mutableStateOf(false) }
    NoticeEffect(viewModel.notice, snackbar)

    val v = videoState.value
    if (v == null) {
        MissingPage(stringResource(R.string.video_not_found), loaded = videoState.loaded, onBack = onBack)
        return
    }
    val c = AppTheme.colors
    val tagNames = notes.allTags.filter { it.id in v.tagIds }.map { it.name }
    ContainerPage(
        title = v.title,
        notes = notes,
        videoID = v.youtubeID,
        thumbnailUrl = v.thumbnailUrl,
        autoplay = false,
        sectionDay = v.createdAt.atZone(ZoneId.systemDefault()).toLocalDate(),
        bibleRefLanguages = viewModel.bibleRefLanguages,
        scriptSeconds = scriptSeconds,
        onScriptSeconds = viewModel::setScriptSeconds,
        onScript = viewModel::captureScript,
        onBack = onBack,
        onAction = viewModel::onAction,
        onSaveNote = viewModel::saveNote,
        isOnline = isOnline,
        onBackfillVerse = viewModel::backfillVerse,
        verseNotices = viewModel.verseNotices,
        onAddImages = viewModel::addImages,
        imageErrors = viewModel.imageErrors,
        snackbar = snackbar,
        actions = {
            IconButton(onClick = { confirmDelete = true }, modifier = Modifier.testTag("videoDelete")) {
                Icon(Icons.Outlined.Delete, stringResource(R.string.action_delete))
            }
        },
        infoBar = {
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(v.channelName.orEmpty(), style = textStyle(14, weight = FontWeight.SemiBold), color = c.neutral90, modifier = Modifier.weight(1f))
                    viewModel.referenceLabel(v)?.let { ReferenceChip(it) }
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Surface(
                        onClick = { tagsOpen = true }, shape = RoundedCornerShape(50), color = c.surface0,
                        border = BorderStroke(1.dp, c.neutral20), modifier = Modifier.testTag("videoTags"),
                    ) {
                        Row(Modifier.padding(horizontal = 10.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Outlined.Sell, null, modifier = Modifier.size(14.dp), tint = c.blue80)
                            Spacer(Modifier.width(4.dp))
                            Text(stringResource(if (tagNames.isEmpty()) R.string.tags_add else R.string.action_tags), style = textStyle(12), color = c.blue80)
                        }
                    }
                    tagNames.forEach { TagPill(it, compact = true) }
                }
            }
        },
    )

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text(stringResource(R.string.video_delete_title)) },
            confirmButton = {
                TextButton(onClick = { confirmDelete = false; viewModel.delete(onBack) }, modifier = Modifier.testTag("confirmDeleteVideo")) {
                    Text(stringResource(R.string.video_delete), color = c.red80)
                }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
    if (tagsOpen) {
        TagPickerSheet(notes.allTags, v.tagIds.toSet(), onAdd = viewModel::addTag, onRemove = viewModel::removeTag, onDismiss = { tagsOpen = false })
    }
}
