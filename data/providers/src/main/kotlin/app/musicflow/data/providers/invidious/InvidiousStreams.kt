package app.musicflow.data.providers.invidious

import app.musicflow.core.common.DiagnosticsLog
import app.musicflow.core.common.defaultClassify
import app.musicflow.core.model.AudioQuality
import app.musicflow.core.model.MediaId
import app.musicflow.core.model.ProviderError
import app.musicflow.core.model.ResolvedStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Plays a YouTube video through an [Invidious](https://invidious.io) server the user chose,
 * for when YouTube refuses the phone's own address (bot check). The server fetches the audio
 * from YouTube with its own address and passes it on (`local=true`), so YouTube never sees the
 * phone. The server's operator does see which videos are played: the feature is off until the
 * user enters a server in Settings.
 *
 * Only `GET /api/v1/videos/<id>` is used; no account, no cookies.
 */
@Singleton
class InvidiousStreams @Inject constructor(
    private val client: OkHttpClient,
    private val diagnostics: DiagnosticsLog,
) {
    suspend fun resolve(origin: String, mediaId: MediaId, videoId: String, quality: AudioQuality): ResolvedStream = withContext(Dispatchers.IO) {
        val base = origin.toHttpUrlOrNull()?.takeIf { it.scheme == "https" }
            ?: throw ProviderError.NotSupported("Invidious server address is not HTTPS")
        val url = base.newBuilder()
            .addPathSegments("api/v1/videos").addPathSegment(videoId)
            .addQueryParameter("local", "true")
            .addQueryParameter("fields", "adaptiveFormats,lengthSeconds,error")
            .build()
        val text = try {
            client.newCall(Request.Builder().url(url).header("Accept", "application/json").build()).execute().use { r ->
                val body = r.body?.string().orEmpty()
                if (!r.isSuccessful) throw InvidiousParser.error(r.code, body)
                body
            }
        } catch (e: ProviderError) {
            throw e
        } catch (c: kotlinx.coroutines.CancellationException) {
            throw c
        } catch (t: Throwable) {
            throw defaultClassify(t)
        }
        val formats = InvidiousParser.audioFormats(text, base)
        val chosen = InvidiousParser.choose(formats, quality)
            ?: throw ProviderError.Unavailable("Invidious lists no audio for this video")
        diagnostics.d("invidious", "$videoId via ${base.host}: ${chosen.codec} ${chosen.bitrateKbps} kbps")
        ResolvedStream(
            mediaId = mediaId,
            url = chosen.url,
            mimeType = chosen.mimeType,
            codec = chosen.codec,
            bitrateKbps = chosen.bitrateKbps,
            sampleRateHz = chosen.sampleRateHz,
            channels = chosen.channels,
            expiresAtMillis = chosen.expiresAtMillis,
            contentLength = chosen.contentLength,
            cacheKey = "inv:$videoId:${chosen.itag}",
        )
    }
}

/** Invidious `/api/v1/videos` responses; pure, so it is unit-tested. */
object InvidiousParser {
    data class AudioFormat(
        val url: String,
        val itag: String,
        val mimeType: String?,
        val codec: String?,
        val bitrateKbps: Int?,
        val sampleRateHz: Int?,
        val channels: Int?,
        val contentLength: Long?,
        val expiresAtMillis: Long?,
    )

    private val json = Json { ignoreUnknownKeys = true }
    private fun JsonObject.str(key: String) = (this[key] as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
    private fun JsonObject.int(key: String) = (this[key] as? JsonPrimitive)?.let { it.intOrNull ?: it.contentOrNull?.toIntOrNull() }

    /** Audio-only formats with a usable HTTPS address; relative addresses are resolved against [base]. */
    fun audioFormats(text: String, base: HttpUrl): List<AudioFormat> {
        val root = runCatching { json.parseToJsonElement(text).jsonObject }.getOrNull()
            ?: throw ProviderError.Parsing("Invidious returned something other than JSON")
        root.str("error")?.let { throw classify(it) }
        return (root["adaptiveFormats"] as? JsonArray).orEmpty().mapNotNull { e ->
            val o = e as? JsonObject ?: return@mapNotNull null
            val type = o.str("type") ?: return@mapNotNull null
            if (!type.startsWith("audio/")) return@mapNotNull null
            val raw = o.str("url") ?: return@mapNotNull null
            val url = base.resolve(raw)?.takeIf { it.scheme == "https" } ?: return@mapNotNull null
            AudioFormat(
                url = url.toString(),
                itag = o.str("itag") ?: "?",
                mimeType = type.substringBefore(';').trim(),
                codec = o.str("encoding") ?: Regex("""codecs="([^".]+)""").find(type)?.groupValues?.get(1),
                bitrateKbps = o.int("bitrate")?.takeIf { it > 0 }?.let { (it + 500) / 1000 },
                sampleRateHz = o.int("audioSampleRate")?.takeIf { it > 0 },
                channels = o.int("audioChannels")?.takeIf { it > 0 },
                contentLength = o.str("clen")?.toLongOrNull(),
                expiresAtMillis = url.queryParameter("expire")?.toLongOrNull()?.times(1000),
            )
        }
    }

    /** The highest bitrate within the quality's cap, else the lowest available. */
    fun choose(formats: List<AudioFormat>, quality: AudioQuality): AudioFormat? {
        val cap = quality.maxBitrateKbps
        val ranked = formats.sortedWith(compareByDescending<AudioFormat> { it.bitrateKbps ?: 0 }.thenByDescending { it.channels ?: 0 })
        return ranked.firstOrNull { cap == null || (it.bitrateKbps ?: 0) <= cap } ?: ranked.lastOrNull()
    }

    fun error(code: Int, body: String): ProviderError {
        val message = runCatching { json.parseToJsonElement(body).jsonObject.str("error") }.getOrNull()
        return when {
            message != null -> classify(message)
            code == 429 -> ProviderError.RateLimited("Invidious server rate limit")
            code == 404 -> ProviderError.Unavailable("Not found on the Invidious server")
            code in 500..599 -> ProviderError.Network("Invidious server error (HTTP $code)")
            else -> ProviderError.Unknown("Invidious HTTP $code")
        }
    }

    /** The server passes YouTube's own refusal on: same taxonomy as the YouTube provider. */
    fun classify(message: String): ProviderError = when {
        message.contains("not a bot", ignoreCase = true) || message.contains("Sign in to confirm you", ignoreCase = true) ->
            ProviderError.RateLimited("YouTube also blocked the Invidious server", botCheck = true)
        Regex("""age[- ]restrict|confirm your age|inappropriate""", RegexOption.IGNORE_CASE).containsMatchIn(message) ->
            ProviderError.Restricted(ProviderError.Restricted.Reason.AGE, "Age-restricted (Invidious cannot play it either)")
        message.contains("country", ignoreCase = true) ->
            ProviderError.Restricted(ProviderError.Restricted.Reason.GEOGRAPHIC, "Not available in the Invidious server's country")
        else -> ProviderError.Unavailable("Invidious: ${message.take(200)}")
    }
}
