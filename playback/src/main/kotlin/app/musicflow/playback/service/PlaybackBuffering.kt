package app.musicflow.playback.service

import app.musicflow.core.model.AudioQuality
import app.musicflow.core.model.BufferProfile
import app.musicflow.core.model.MediaId
import app.musicflow.core.model.NetworkStatus
import app.musicflow.core.model.ProviderIds

internal object PlaybackBuffering {
    fun startupMs(profile: BufferProfile) = when (profile) {
        BufferProfile.LOW -> 350
        BufferProfile.BALANCED -> 500
        BufferProfile.LARGE -> 1_000
    }

    // A radio item may be live even if the server advertises a finite HLS window.
    fun canPrepare(current: MediaId, next: MediaId): Boolean =
        current != next && current.providerId != ProviderIds.RADIO &&
            next.providerId != ProviderIds.RADIO && next.providerId != ProviderIds.DIRECT_URL

    // Let Media3 schedule audio reads behind playback. Metered networks only warm URLs.
    fun preloadUs(network: NetworkStatus, quality: AudioQuality, profile: BufferProfile): Long {
        if (!network.isConnected || !network.isValidated || network.isMetered ||
            quality == AudioQuality.DATA_SAVER || profile == BufferProfile.LOW
        ) return 0
        return 5_000_000L
    }
}
