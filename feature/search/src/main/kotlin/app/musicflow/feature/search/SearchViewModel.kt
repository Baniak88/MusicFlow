package app.musicflow.feature.search

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.musicflow.core.model.MediaItemSummary
import app.musicflow.core.model.SearchFilter
import app.musicflow.core.model.Track
import app.musicflow.data.repositories.SearchRepository
import app.musicflow.playback.engine.PlaybackEngine
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.ensureActive
import javax.inject.Inject

data class ResultsState(
    val query: String = "",
    val filter: SearchFilter = SearchFilter.ALL,
    val items: List<MediaItemSummary> = emptyList(),
    val loading: Boolean = false,
    val loadingMore: Boolean = false,
    val pageError: Throwable? = null,
    val error: Throwable? = null,
    val nextPageToken: String? = null,
    val correctedQuery: String? = null,
    /** Provider id searched (e.g. `yt`, `sc`); null = main catalogue. */
    val source: String? = null,
)

@OptIn(FlowPreview::class, kotlinx.coroutines.ExperimentalCoroutinesApi::class)
@HiltViewModel
class SearchViewModel @Inject constructor(
    private val repo: SearchRepository,
    private val playback: PlaybackEngine,
) : ViewModel() {
    val input = MutableStateFlow("")

    /** Selectable online sources (shown as chips when there is more than one). */
    val sources: List<app.musicflow.data.repositories.SearchSource> get() = repo.sources()
    val submitted = MutableStateFlow(false)

    val history: StateFlow<List<String>> = repo.history.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _results = MutableStateFlow(ResultsState())
    val results: StateFlow<ResultsState> = _results
    private var searchJob: Job? = null
    private var pageJob: Job? = null
    private val loadedTokens = mutableSetOf<String>()

    // Immediately hide the previous prefix. Delay only the new lookup, never cancellation.
    val suggestions = combine(input, submitted, results.map { it.source }.distinctUntilChanged()) { text, sent, source ->
        (if (sent) "" else text.trim()) to source
    }.distinctUntilChanged().flatMapLatest { (prefix, source) ->
        kotlinx.coroutines.flow.flow {
            emit(emptyList<String>())
            if (prefix.length >= 2) {
                kotlinx.coroutines.delay(300)
                emit(app.musicflow.core.common.runCatchingCancellable { repo.suggestions(prefix, source) }.getOrDefault(emptyList()))
            }
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000, 0), emptyList())

    private fun cancelRequests() {
        searchJob?.cancel()
        pageJob?.cancel()
        loadedTokens.clear()
    }

    fun onInput(text: String) {
        input.value = text
        if (submitted.value && text != _results.value.query) {
            cancelRequests()
            submitted.value = false
        }
    }

    fun submit(query: String = input.value, filter: SearchFilter = _results.value.filter, source: String? = _results.value.source) {
        val q = query.trim()
        if (q.isEmpty()) return
        input.value = q
        submitted.value = true
        cancelRequests()
        _results.value = ResultsState(query = q, filter = filter, loading = true, source = source)
        searchJob = viewModelScope.launch {
            repo.recordQuery(q)
            val result = app.musicflow.core.common.runCatchingCancellable { repo.search(q, filter, sourceId = source) }
            coroutineContext.ensureActive() // a newer search replaced this one: never show stale results
            result.getOrNull()?.items?.filterIsInstance<MediaItemSummary.TrackItem>()?.map { it.track }?.let(playback::prefetch)
            _results.value = result.fold(
                onSuccess = { ResultsState(q, filter, SearchRepository.dedupe(emptyList(), it.items), nextPageToken = it.nextPageToken, correctedQuery = it.correctedQuery, source = source) },
                onFailure = { ResultsState(q, filter, error = it, source = source) },
            )
            if (result.getOrNull()?.continues == true) loadMore()
        }
    }

    fun setFilter(filter: SearchFilter) { if (filter != _results.value.filter) submit(_results.value.query, filter) }

    fun setSource(source: String) {
        val current = _results.value.source ?: sources.firstOrNull()?.id
        if (source != current) submit(_results.value.query, _results.value.filter, source)
    }

    /** Loads the next page; duplicate items across pages are dropped. Guarded against double calls. */
    fun loadMore() {
        val s = _results.value
        val token = s.nextPageToken ?: return
        if (s.loading || s.loadingMore) return
        _results.value = s.copy(loadingMore = true, pageError = null)
        pageJob = viewModelScope.launch {
            val result = app.musicflow.core.common.runCatchingCancellable { repo.search(s.query, s.filter, token, s.source) }
            coroutineContext.ensureActive()
            _results.value = result.fold(
                onSuccess = { page ->
                    loadedTokens.add(token)
                    s.copy(
                        items = s.items + SearchRepository.dedupe(s.items, page.items),
                        nextPageToken = page.nextPageToken?.takeUnless { it.isBlank() || it in loadedTokens },
                        pageError = null,
                    )
                },
                onFailure = { s.copy(pageError = it) },
            )
        }
    }

    fun clear() {
        cancelRequests()
        input.value = ""
        submitted.value = false
        _results.value = ResultsState(source = _results.value.source)
    }
    fun deleteHistory(q: String) = viewModelScope.launch { repo.deleteQuery(q) }
    fun clearHistory() = viewModelScope.launch { repo.clearHistory() }

    fun playTrack(track: Track) {
        // Play the tapped song, followed by the other songs in the results.
        val tracks = _results.value.items.filterIsInstance<MediaItemSummary.TrackItem>().map { it.track }
        val idx = tracks.indexOfFirst { it.id == track.id }.coerceAtLeast(0)
        playback.play(if (tracks.isEmpty()) listOf(track) else tracks, idx, source = "“${_results.value.query}”")
    }
}
