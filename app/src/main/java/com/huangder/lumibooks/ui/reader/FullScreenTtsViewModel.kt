package com.huangder.lumibooks.ui.reader

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.huangder.lumibooks.data.local.DataStoreManager
import com.huangder.lumibooks.domain.model.Book
import com.huangder.lumibooks.domain.repository.BookRepository
import com.huangder.lumibooks.tts.*
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

data class ListeningSentence(val chapter: Int, val segment: TtsTextSegment) {
    val id: String get() = "$chapter:${segment.startCharacterOffset}"
}

data class ListeningText(
    val chapter: Int = 0, val chapterCount: Int = 0,
    val sentences: List<ListeningSentence> = emptyList(), val focus: Int = 0,
    val progress: Float = 0f
)

internal fun listeningText(chapter: TtsChapterSnapshot?, page: TtsPageContent?, utterance: TtsTextSegment?): ListeningText {
    val index = page?.location?.chapterIndex ?: return ListeningText()
    val snapshot = chapter?.takeIf { it.index == index }
    val extractor = TtsTextExtractor()
    val segments = if (snapshot != null) extractor.splitIntoSegments(snapshot.text)
        else {
            val local = extractor.splitIntoSegments(page.text, page.startCharacterOffset)
            // The fallback page can be only the first fragment of the audible utterance.
            if (utterance != null && utterance.endCharacterOffset > page.endCharacterOffset) {
                local.takeWhile { it.endCharacterOffset <= utterance.startCharacterOffset } + utterance
            } else local
        }
    val rows = segments.flatMap { extractor.splitIntoClauses(it) }
        .filter { extractor.hasSpeakableContent(it.text) }.map { ListeningSentence(index, it) }
    val offset = utterance?.startCharacterOffset ?: page.startCharacterOffset
    val focus = rows.indexOfLast { it.segment.startCharacterOffset <= offset }.coerceAtLeast(0)
    val length = snapshot?.text?.length ?: maxOf(page.endCharacterOffset, utterance?.endCharacterOffset ?: 0)
    return ListeningText(index, snapshot?.count ?: 0, rows, focus,
        if (length > 0) (offset.toFloat() / length).coerceIn(0f, 1f) else 0f)
}

internal fun ListeningText.withRangeProgress(frame: TtsListeningFrame, range: TtsTextSegment?): ListeningText {
    val utterance = frame.utterance ?: return this
    val offset = (frame.spokenOffset ?: range?.startCharacterOffset)?.takeIf {
        it in utterance.startCharacterOffset until utterance.endCharacterOffset
    } ?: return this
    val length = frame.chapter?.takeIf { it.index == chapter }?.text?.length
        ?: frame.page?.let { maxOf(it.endCharacterOffset, utterance.endCharacterOffset) } ?: return this
    val focus = sentences.indexOfLast { it.segment.startCharacterOffset <= offset }.coerceAtLeast(0)
    return copy(focus = focus, progress = if (length > 0) (offset.toFloat() / length).coerceIn(0f, 1f) else progress)
}

internal fun ListeningText.withSpokenClause(clause: TtsTextSegment, length: Int): ListeningText {
    val offset = clause.startCharacterOffset
    val index = sentences.indexOfLast { it.segment.startCharacterOffset <= offset }
    val row = sentences.getOrNull(index)
    // A seek or a sentence carried over a page boundary can start inside a chapter row.
    val rows = if (row != null && offset < row.segment.endCharacterOffset) {
        if (row.segment.text == clause.text) sentences
        else sentences.toMutableList().apply { this[index] = ListeningSentence(chapter, clause) }
    } else {
        sentences.toMutableList().apply { add(index + 1, ListeningSentence(chapter, clause)) }
    }
    val focusIndex = if (row == null || offset >= row.segment.endCharacterOffset) index + 1 else index
    return copy(sentences = rows, focus = focusIndex,
        progress = if (length > 0) (offset.toFloat() / length).coerceIn(0f, 1f) else progress)
}

@HiltViewModel
class FullScreenTtsViewModel @Inject constructor(
    private val savedState: SavedStateHandle,
    val controller: TtsController,
    repository: BookRepository,
    engine: TtsEngine,
    val settings: DataStoreManager
) : ViewModel() {
    val bookId: String = savedState[FullScreenTtsActivity.BOOK_ID] ?: ""
    val sessionId: Long = savedState[FullScreenTtsActivity.SESSION_ID] ?: -1L
    val book = MutableStateFlow<Book?>(null)
    private val displayMode = ListeningDisplayMode(savedState)
    val subtitleMode = displayMode.subtitles
    var entered: Boolean
        get() = savedState["entered"] ?: false
        set(value) { savedState["entered"] = value }
    val chapterBusy = MutableStateFlow(false)
    val engineBusy = MutableStateFlow(false)
    val engineError = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val engines = engine.getInstalledEngines()
    // A progress tick changes only focus, not the chapter-sized list of lyric rows.
    val text = flow {
        var rowsKey: Triple<TtsChapterSnapshot?, TtsPageContent?, TtsTextSegment?>? = null
        var rows = ListeningText()
        controller.listeningFrame.collect { frame ->
            val page = frame.page
            val chapter = frame.chapter?.takeIf { it.index == page?.location?.chapterIndex }
            val key = if (chapter != null) Triple(chapter, null, null)
                else Triple(null, page, frame.utterance?.takeIf { it.endCharacterOffset > (page?.endCharacterOffset ?: 0) })
            if (key != rowsKey) {
                rowsKey = key
                rows = listeningText(chapter, page, frame.utterance)
            }
            emit(rows.withRangeProgress(frame, frame.utterance))
        }
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.Eagerly, ListeningText())

    init {
        if (isCurrentSession()) controller.setFullscreenVisible(sessionId, true)
        viewModelScope.launch { book.value = repository.getBookById(bookId) }
        viewModelScope.launch { controller.engineSwitchFailures.collect { engineError.emit(Unit) } }
        viewModelScope.launch {
            settings.listeningPageSettings.map { it.defaultDisplayStyle }.distinctUntilChanged().collect { style ->
                displayMode.applyDefault(style)
            }
        }
    }
    fun isCurrentSession() = controller.activeBookId.value == bookId && controller.currentSessionId == sessionId
    fun toggleMode() = displayMode.toggle()
    fun togglePlayback() {
        if (controller.playbackState.value == TtsPlaybackState.PLAYING) controller.pause() else controller.resume()
    }
    fun seek(sentence: ListeningSentence) {
        if (isCurrentSession()) controller.seekTo(sentence.chapter, sentence.segment.startCharacterOffset, resumeIfPaused = false)
    }
    fun seekProgress(progress: Float) {
        val rows = text.value.sentences
        val frame = controller.listeningFrame.value
        val length = frame.chapter?.text?.length
            ?: frame.page?.let { maxOf(it.endCharacterOffset, frame.utterance?.endCharacterOffset ?: 0) } ?: return
        rows.lastOrNull { it.segment.startCharacterOffset <= progress * length }?.let(::seek)
            ?: rows.firstOrNull()?.let(::seek)
    }
    fun chapter(forward: Boolean) {
        if (chapterBusy.value || !isCurrentSession()) return
        chapterBusy.value = true
        viewModelScope.launch { try { controller.skipChapter(forward) } finally { chapterBusy.value = false } }
    }
    fun rate(value: Float) { viewModelScope.launch { controller.setSpeechRate(value) } }
    fun pitch(value: Float) { viewModelScope.launch { controller.setPitch(value) } }
    fun rateMode(mode: TtsProsodyMode) { viewModelScope.launch { controller.setSpeechRateMode(mode) } }
    fun pitchMode(mode: TtsProsodyMode) { viewModelScope.launch { controller.setPitchMode(mode) } }
    fun engine(selection: TtsProviderSelection) {
        if (engineBusy.value || !isCurrentSession()) return
        engineBusy.value = true
        viewModelScope.launch {
            try { if (controller.switchSessionEngine(selection).isFailure) engineError.emit(Unit) }
            finally { engineBusy.value = false }
        }
    }
    override fun onCleared() {
        controller.setFullscreenVisible(sessionId, false)
        super.onCleared()
    }
}
