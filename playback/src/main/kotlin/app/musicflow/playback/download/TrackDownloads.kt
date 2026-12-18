package app.musicflow.playback.download

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSpec
import app.musicflow.core.common.ApplicationScope
import app.musicflow.core.common.DiagnosticsLog
import app.musicflow.core.common.defaultClassify
import app.musicflow.core.model.AudioQuality
import app.musicflow.core.model.MediaId
import app.musicflow.core.model.ProviderError
import app.musicflow.core.model.ProviderIds
import app.musicflow.core.model.ResolvedStream
import app.musicflow.core.model.Track
import app.musicflow.data.providers.registry.ProviderRegistry
import app.musicflow.data.repositories.SettingsRepository
import app.musicflow.playback.stream.PlaybackDataSources
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.security.MessageDigest
import javax.inject.Inject
import javax.inject.Singleton

/** A track saved for offline playback, with what its source reported about the audio. */
@Serializable
data class DownloadedTrack(
    val track: Track,
    val file: String,
    val bytes: Long,
    val mimeType: String? = null,
    val codec: String? = null,
    val bitrateKbps: Int? = null,
    val sampleRateHz: Int? = null,
    val loudnessLufs: Float? = null,
    val artworkFile: String? = null,
    val addedAt: Long,
)

sealed interface DownloadProgress {
    data object Queued : DownloadProgress
    /** "Download over Wi-Fi only" is on and the phone is on mobile data. */
    data object WaitingForWifi : DownloadProgress
    /** [fraction] is null while the size is unknown. */
    data class Running(val fraction: Float?) : DownloadProgress
    data class Failed(val error: ProviderError) : DownloadProgress
}

data class DownloadsState(
    /** Finished downloads by MediaId value, newest first when listed via [TrackDownloads.tracks]. */
    val done: Map<String, DownloadedTrack> = emptyMap(),
    /** Queued, running and failed downloads by MediaId value. */
    val pending: Map<String, DownloadProgress> = emptyMap(),
) {
    val usedBytes: Long get() = done.values.sumOf { it.bytes }
}

/**
 * Offline downloads: the whole audio file of a track is saved in the app's private storage
 * (`files/downloads`, removed with the app; no storage permission). Playback looks here first
 * ([localStream]), so downloaded tracks play without a network from any list, the queue or
 * Android Auto.
 *
 * Downloads run one at a time while the app process is alive. The audio is fetched through the
 * same transport as playback (YouTube's chunked requests included), as the source serves it: no
 * re-encoding, and the format shown is what the source reported.
 *
 * Not downloadable: live radio, SoundCloud (HLS segments only), on-device music (already local).
 */
@Singleton
@OptIn(UnstableApi::class)
class TrackDownloads internal constructor(
    private val dir: File,
    private val client: OkHttpClient,
    private val resolve: suspend (MediaId, AudioQuality) -> ResolvedStream,
    private val quality: suspend () -> AudioQuality,
    private val diagnostics: DiagnosticsLog,
    private val scope: CoroutineScope,
    private val openSource: (ResolvedStream) -> androidx.media3.datasource.DataSource,
    private val clock: () -> Long = System::currentTimeMillis,
    /** The same recording elsewhere when the track's own source refuses it (single-file sources only). */
    private val alternative: suspend (Track, ProviderError, AudioQuality) -> ResolvedStream? = { _, _, _ -> null },
    /** Returns once downloading is allowed (Wi-Fi-only setting); [onWait] is called first if it must wait. */
    private val awaitNetwork: suspend (onWait: () -> Unit) -> Unit = { },
    /** Called when there is work to do: keeps the app alive in the background (download service). */
    private val onWork: () -> Unit = { },
    private val limitBytes: suspend () -> Long = { 0L },
) {
    @Inject constructor(
        @ApplicationContext context: Context,
        client: OkHttpClient,
        registry: ProviderRegistry,
        settings: SettingsRepository,
        diagnostics: DiagnosticsLog,
        @ApplicationScope scope: CoroutineScope,
        alternatives: app.musicflow.playback.stream.AlternativeSources,
        connectivity: app.musicflow.core.network.ConnectivityMonitor,
    ) : this(
        dir = File(context.filesDir, "downloads"),
        client = client,
        resolve = { id, q -> alternatives.remembered(id, q, singleFile = true) ?: registry.callFor(id, "download") { p -> p.streams?.resolve(id, q) ?: throw ProviderError.NotSupported() } },
        quality = { settings.current().qualityWifi },
        diagnostics = diagnostics,
        scope = scope,
        openSource = { PlaybackDataSources.factory(context, client, cache = null, streams = NoStreams).createDataSource() },
        alternative = { t, e, q -> alternatives.find(t, e, q, singleFile = true) },
        awaitNetwork = { onWait ->
            val wifiOnly = settings.current().downloadWifiOnly
            val ok = { s: app.musicflow.core.model.NetworkStatus -> s.isConnected && (!wifiOnly || !s.isMetered) }
            if (!ok(connectivity.status.value)) {
                onWait()
                kotlinx.coroutines.flow.combine(connectivity.status, settings.settings) { net, prefs ->
                    net.isConnected && (!prefs.downloadWifiOnly || !net.isMetered)
                }.first { it }
            }
        },
        onWork = { DownloadService.start(context) },
        limitBytes = { settings.downloadLimitGiB.first() * 1_073_741_824L },
    )

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = false }
    private val index = File(dir, "index.json")
    private val lock = Mutex()
    private val _state = MutableStateFlow(DownloadsState(done = load()))
    val state: StateFlow<DownloadsState> = _state.asStateFlow()
    private val order = ArrayDeque<Track>()
    private var worker: Job? = null
    private var activeId: String? = null
    private val pendingTracks = java.util.concurrent.ConcurrentHashMap<String, Track>()

    /** The track behind a queued, running or failed download. */
    fun pendingTrack(id: String): Track? = pendingTracks[id]

    /** Downloaded tracks, newest first, with their saved artwork when there is one. */
    fun tracks(s: DownloadsState = state.value): List<Track> = s.done.values.sortedByDescending { it.addedAt }.map { d ->
        d.artworkFile?.let { a -> File(dir, a).takeIf(File::exists)?.let { d.track.copy(artworkUrl = Uri.fromFile(it).toString()) } } ?: d.track
    }

    fun isDownloaded(id: MediaId) = state.value.done.containsKey(id.value)

    /** The saved file as a playable stream, or null when the track is not downloaded. */
    fun localStream(id: MediaId): ResolvedStream? {
        val d = state.value.done[id.value] ?: return null
        val f = File(dir, d.file)
        if (f.length() != d.bytes) return null
        return ResolvedStream(
            mediaId = id, url = Uri.fromFile(f).toString(), mimeType = d.mimeType, codec = d.codec,
            bitrateKbps = d.bitrateKbps, sampleRateHz = d.sampleRateHz, expiresAtMillis = null,
            contentLength = d.bytes, isLossless = false, cacheKey = "download:${id.value}", loudnessLufs = d.loudnessLufs,
        )
    }

    /** Adds tracks to the download queue (already downloaded or queued ones are skipped). */
    fun download(tracks: List<Track>): Int = synchronized(order) {
        val s = state.value
        val todo = tracks.distinctBy { it.id }.filter { canDownload(it) && it.id.value !in s.done && s.pending[it.id.value].let { p -> p == null || p is DownloadProgress.Failed } }
        if (todo.isEmpty()) return 0
        todo.forEach { pendingTracks[it.id.value] = it }
        order.addAll(todo)
        _state.update { st -> st.copy(pending = st.pending + todo.associate { it.id.value to DownloadProgress.Queued }) }
        if (!isBusy(s)) onWork()
        startNext()
        todo.size
    }

    /** Stops a queued or running download, or forgets a failed one. */
    fun cancel(id: MediaId) = synchronized(order) {
        order.removeAll { it.id == id }
        pendingTracks.remove(id.value)
        _state.update { it.copy(pending = it.pending - id.value) }
        if (activeId == id.value) worker?.cancel()
        Unit
    }

    fun cancelAll() = synchronized(order) {
        order.clear()
        pendingTracks.clear()
        _state.update { it.copy(pending = emptyMap()) }
        worker?.cancel()
        Unit
    }

    suspend fun delete(id: MediaId) = lock.withLock {
        cancel(id)
        val d = _state.value.done[id.value] ?: return@withLock
        withContext(Dispatchers.IO) {
            File(dir, d.file).delete()
            d.artworkFile?.let { File(dir, it).delete() }
        }
        save(_state.value.done - id.value)
        _state.update { it.copy(done = it.done - id.value) }
    }

    suspend fun deleteAll() = lock.withLock {
        cancelAll()
        val saved = state.value.done.values
        withContext(Dispatchers.IO) {
            saved.forEach { d ->
                File(dir, d.file).delete()
                d.artworkFile?.let { File(dir, it).delete() }
            }
        }
        save(emptyMap())
        _state.update { it.copy(done = emptyMap()) }
    }

    /** Downloads are queued or running (the download service stays up while this is true). */
    fun isBusy(s: DownloadsState = state.value) = s.pending.values.any { it is DownloadProgress.Queued || it is DownloadProgress.Running }

    // Called under the queue monitor. A cancelled request finishes cleaning its files
    // before a replacement with the same ID can start.
    private fun startNext() {
        if (worker != null || order.isEmpty() || !scope.isActive) return
        val next = order.removeFirst()
        val id = next.id.value
        activeId = id
        val job = scope.launch(Dispatchers.IO, start = CoroutineStart.LAZY) {
            try {
                var waited = false
                awaitNetwork {
                    waited = true
                    _state.update { st -> st.copy(pending = st.pending.mapValues { (_, p) ->
                        if (p is DownloadProgress.Queued) DownloadProgress.WaitingForWifi else p
                    }) }
                }
                ensureActive()
                _state.update { st -> st.copy(pending = st.pending.mapValues { (_, p) ->
                    if (p is DownloadProgress.WaitingForWifi) DownloadProgress.Queued else p
                }) }
                if (waited) onWork()
                downloadOne(next)
            } catch (e: Exception) {
                ensureActive()
                val error = when (e) {
                    is DownloadQuotaExceeded -> ProviderError.Unknown("Download limit", e)
                    is ProviderError -> e
                    else -> defaultClassify(e)
                }
                diagnostics.w("download", "Failed $id: ${error.message}")
                report(id, DownloadProgress.Failed(error))
            }
        }
        worker = job
        job.invokeOnCompletion {
            synchronized(order) {
                activeId = null
                worker = null
                if (id !in state.value.pending) pendingTracks.remove(id)
                startNext()
            }
        }
        job.start()
    }

    private suspend fun report(id: String, progress: DownloadProgress) {
        val context = kotlin.coroutines.coroutineContext
        synchronized(order) {
            context.ensureActive()
            _state.update { it.copy(pending = it.pending + (id to progress)) }
        }
    }

    private suspend fun downloadOne(track: Track) {
        val id = track.id
        report(id.value, DownloadProgress.Running(null))
        val limit = limitBytes()
        val remaining = if (limit == 0L) Long.MAX_VALUE else limit - state.value.usedBytes
        if (remaining <= 0) throw DownloadQuotaExceeded()
        val q = quality()
        val stream = try {
            resolve(id, q).also { if (it.isLive || it.isHls) throw ProviderError.NotSupported("This track is streamed in segments and cannot be saved") }
        } catch (e: ProviderError) {
            // E.g. an age-restricted music video: save the same song from another upload instead.
            if (!app.musicflow.playback.stream.StreamRepository.canFallBack(e)) throw e
            alternative(track, e, q) ?: throw e
        }
        dir.mkdirs()
        val name = fileName(id)
        val part = File(dir, "$name.part")
        val source = openSource(stream)
        var written = 0L
        try {
            val spec = PlaybackDataSources.resolvedSpec(DataSpec(Uri.parse(stream.url)), stream)
            val length = source.open(spec).takeIf { it != C.LENGTH_UNSET.toLong() } ?: stream.contentLength
            if (length != null && length > remaining) throw DownloadQuotaExceeded()
            part.outputStream().buffered(256 * 1024).use { out ->
                val buf = ByteArray(64 * 1024)
                var lastReport = 0L
                while (true) {
                    kotlin.coroutines.coroutineContext.ensureActive()
                    val n = source.read(buf, 0, buf.size)
                    if (n == C.RESULT_END_OF_INPUT) break
                    if (written + n > remaining) throw DownloadQuotaExceeded()
                    out.write(buf, 0, n)
                    written += n
                    if (written - lastReport > 256 * 1024) {
                        lastReport = written
                        val fraction = length?.takeIf { it > 0 }?.let { (written.toFloat() / it).coerceIn(0f, 1f) }
                        report(id.value, DownloadProgress.Running(fraction))
                    }
                }
            }
            kotlin.coroutines.coroutineContext.ensureActive()
            if (written == 0L) throw ProviderError.Unavailable("The source sent no audio")
            if (length != null && length > 0 && written < length) throw ProviderError.Network("Download interrupted ($written of $length bytes)")
        } catch (t: Throwable) {
            part.delete()
            throw t
        } finally {
            runCatching { source.close() }
        }
        // The source's MIME type when given, else the file's own signature (Audius states none).
        val ext = extension(stream).takeIf { it != "audio" } ?: sniffExtension(part)
        val file = File(dir, "$name.$ext")
        if (!part.renameTo(file)) { part.delete(); throw ProviderError.Unknown("Could not save the file") }
        val artwork = runCatching { saveArtwork(track, name) }.getOrNull()
        val record = DownloadedTrack(
            track = track, file = file.name, bytes = written, mimeType = stream.mimeType, codec = stream.codec,
            bitrateKbps = stream.bitrateKbps, sampleRateHz = stream.sampleRateHz, loudnessLufs = stream.loudnessLufs,
            artworkFile = artwork, addedAt = clock(),
        )
        val context = kotlin.coroutines.coroutineContext
        var committed = false
        try {
            withContext(NonCancellable) {
                lock.withLock {
                    context.ensureActive()
                    val old = state.value.done
                    save(old + (id.value to record))
                    synchronized(order) {
                        if (context.isActive) {
                            committed = true
                            _state.update { it.copy(done = it.done + (id.value to record), pending = it.pending - id.value) }
                        }
                    }
                    if (!committed) save(old)
                }
            }
        } finally {
            if (!committed) {
                file.delete()
                artwork?.let { File(dir, it).delete() }
            }
        }
        diagnostics.i("download", "Saved ${track.title} (${id}) · ${stream.describe()} · ${written / 1024} KB")
    }

    /** Artwork for offline lists and the notification (HTTPS only, at most 2 MB). */
    private fun saveArtwork(track: Track, name: String): String? {
        val url = track.artworkUrl?.takeIf { it.startsWith("https://") } ?: return null
        client.newCall(Request.Builder().url(url).build()).execute().use { r ->
            if (!r.isSuccessful) return null
            val body = r.body ?: return null
            val limit = 2 * 1024 * 1024L
            if (body.contentLength() > limit) return null
            val source = body.source()
            if (source.request(limit + 1)) return null
            val bytes = source.readByteArray()
            if (bytes.isEmpty()) return null
            val f = File(dir, "$name.art")
            f.writeBytes(bytes)
            return f.name
        }
    }

    private fun load(): Map<String, DownloadedTrack> = runCatching {
        if (!index.exists()) return emptyMap()
        json.decodeFromString(ListSerializer(DownloadedTrack.serializer()), index.readText())
            .filter { it.bytes > 0 && File(dir, it.file).length() == it.bytes }
            .associateBy { it.track.id.value }
    }.onFailure { diagnostics.w("download", "Download list unreadable: ${it.message}") }.getOrDefault(emptyMap())

    private suspend fun save(done: Map<String, DownloadedTrack>) = withContext(Dispatchers.IO) {
        dir.mkdirs()
        val tmp = File(dir, "index.json.tmp")
        tmp.writeText(json.encodeToString(ListSerializer(DownloadedTrack.serializer()), done.values.toList()))
        if (!tmp.renameTo(index)) throw ProviderError.Unknown("Could not save the download list")
    }

    companion object {
        /** Sources whose audio is a single file that can be saved. */
        private val DOWNLOADABLE = setOf(ProviderIds.YOUTUBE_MUSIC, ProviderIds.MUSICBRAINZ, ProviderIds.AUDIUS)

        fun canDownload(track: Track) = track.id.providerId in DOWNLOADABLE ||
            (track.id.providerId == ProviderIds.DIRECT_URL && !track.id.key.substringBefore('?').endsWith(".m3u8", ignoreCase = true))

        internal fun fileName(id: MediaId): String =
            MessageDigest.getInstance("SHA-256").digest(id.value.toByteArray()).take(16).joinToString("") { "%02x".format(it) }

        internal fun extension(s: ResolvedStream): String = when {
            s.mimeType?.contains("webm") == true -> "webm"
            s.mimeType?.contains("mp4") == true || s.mimeType?.contains("m4a") == true -> "m4a"
            s.mimeType?.contains("mpeg") == true -> "mp3"
            s.mimeType?.contains("ogg") == true -> "ogg"
            s.mimeType?.contains("flac") == true -> "flac"
            else -> "audio"
        }

        internal fun sniffExtension(f: File): String {
            val b = ByteArray(12)
            val n = f.inputStream().use { it.read(b) }
            if (n < 12) return "audio"
            val ascii = String(b, Charsets.ISO_8859_1)
            return when {
                b[0] == 0x1A.toByte() && b[1] == 0x45.toByte() && b[2] == 0xDF.toByte() && b[3] == 0xA3.toByte() -> "webm"
                ascii.substring(4, 8) == "ftyp" -> "m4a"
                ascii.startsWith("ID3") || ((b[0].toInt() and 0xFF) == 0xFF && (b[1].toInt() and 0xE6) == 0xE2) -> "mp3"
                ascii.startsWith("OggS") -> "ogg"
                ascii.startsWith("fLaC") -> "flac"
                else -> "audio"
            }
        }

        /** Downloads never go through the resolver: the stream is resolved before. */
        private val NoStreams = app.musicflow.playback.stream.StreamRepository(
            resolveRemote = { _, _ -> throw ProviderError.NotSupported() },
            quality = { AudioQuality.HIGH },
            diagnostics = DiagnosticsLog(),
        )
    }
}

class DownloadQuotaExceeded : Exception()
