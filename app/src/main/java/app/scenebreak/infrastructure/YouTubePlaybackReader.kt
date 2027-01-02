package app.scenebreak.infrastructure

import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.service.notification.NotificationListenerService
import app.scenebreak.domain.YOUTUBE

private fun Context.listenerName() = ComponentName(this, PlaybackListener::class.java)

internal fun Context.hasPlaybackAccess(): Boolean =
    getSystemService(NotificationManager::class.java).isNotificationListenerAccessGranted(listenerName())

// Android requires an enabled notification listener for getActiveSessions.
class PlaybackListener : NotificationListenerService()

private fun Context.playingYouTubeSession(): MediaController? {
    if (!hasPlaybackAccess()) return null
    return getSystemService(MediaSessionManager::class.java)
        .getActiveSessions(listenerName())
        .firstOrNull { it.packageName == YOUTUBE && it.playbackState?.state == PlaybackState.STATE_PLAYING }
}

internal fun Context.pauseYouTubePlayback() {
    try {
        playingYouTubeSession()?.transportControls?.pause()
    } catch (_: RuntimeException) {
        // Access can be revoked or the media session can disappear. Keep showing the break.
    }
}

internal fun Context.playingYouTubeTitle(): String? {
    val metadata = playingYouTubeSession()?.metadata ?: return null
    return metadata.getString(MediaMetadata.METADATA_KEY_TITLE)?.takeIf { it.isNotBlank() }
        ?: metadata.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE)
}
