package com.liquidos.launcher.core

import android.app.Notification
import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.view.KeyEvent
import android.media.AudioManager
import java.util.concurrent.CopyOnWriteArraySet

/**
 * Feeds the iOS Notification Center (lock screen cover) and the Control Center "Now Playing" card.
 * Requires the user to grant Notification access once (Settings ▸ Notification access).
 */
class LauncherNotificationService : NotificationListenerService() {

    override fun onListenerConnected() {
        instance = this
        refresh()
        try {
            val msm = getSystemService(Context.MEDIA_SESSION_SERVICE) as MediaSessionManager
            msm.addOnActiveSessionsChangedListener({ updateMedia(it) }, ComponentName(this, LauncherNotificationService::class.java))
            updateMedia(msm.getActiveSessions(ComponentName(this, LauncherNotificationService::class.java)))
        } catch (_: SecurityException) { }
    }

    override fun onListenerDisconnected() { instance = null }
    override fun onNotificationPosted(sbn: StatusBarNotification) = refresh()
    override fun onNotificationRemoved(sbn: StatusBarNotification) = refresh()

    private fun refresh() {
        val list = try { activeNotifications?.toList() ?: emptyList() } catch (_: Exception) { emptyList() }
        val items = list.filter { sbn ->
            val n = sbn.notification
            (n.flags and Notification.FLAG_ONGOING_EVENT) == 0 && (n.flags and Notification.FLAG_GROUP_SUMMARY) == 0 &&
                n.extras.getCharSequence(Notification.EXTRA_TITLE) != null
        }.sortedByDescending { it.postTime }.map { sbn ->
            val e = sbn.notification.extras
            val n = sbn.notification
            val importance = try { val r = android.service.notification.NotificationListenerService.Ranking(); if (currentRanking.getRanking(sbn.key, r)) r.importance else 3 } catch (_: Exception) { 3 }
            val cat = n.category
            val level = when {
                cat == Notification.CATEGORY_ALARM || cat == Notification.CATEGORY_CALL || n.fullScreenIntent != null || importance >= 5 -> 2
                cat == Notification.CATEGORY_REMINDER || cat == Notification.CATEGORY_EVENT || importance >= 4 -> 1
                else -> 0
            }
            Item(
                key = sbn.key,
                pkg = sbn.packageName,
                title = e.getCharSequence(Notification.EXTRA_TITLE)?.toString() ?: "",
                text = (e.getCharSequence(Notification.EXTRA_BIG_TEXT) ?: e.getCharSequence(Notification.EXTRA_TEXT))?.toString() ?: "",
                time = sbn.postTime,
                contentIntent = sbn.notification.contentIntent,
                clearable = sbn.isClearable,
                level = level
            )
        }
        main.post { notifications = items; fire() }
    }

    private fun updateMedia(controllers: List<MediaController>?) {
        controller?.unregisterCallback(mediaCallback)
        controller = controllers?.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING } ?: controllers?.firstOrNull()
        controller?.registerCallback(mediaCallback, main)
        main.post { fire() }
    }

    private val mediaCallback = object : MediaController.Callback() {
        override fun onPlaybackStateChanged(state: PlaybackState?) = fire()
        override fun onMetadataChanged(metadata: MediaMetadata?) = fire()
        override fun onSessionDestroyed() { controller = null; fire() }
    }

    /** [level]: 0 normal, 1 Time Sensitive (delivered at once, can pass a Focus), 2 Critical (alarms and calls: always shown). */
    data class Item(
        val key: String, val pkg: String, val title: String, val text: String, val time: Long,
        val contentIntent: android.app.PendingIntent?, val clearable: Boolean, val level: Int = 0
    )

    companion object {
        private val main = Handler(Looper.getMainLooper())
        @Volatile private var instance: LauncherNotificationService? = null
        private var controller: MediaController? = null
        var notifications: List<Item> = emptyList(); private set
        private val listeners = CopyOnWriteArraySet<() -> Unit>()

        fun add(l: () -> Unit) { listeners.add(l) }
        fun remove(l: () -> Unit) { listeners.remove(l) }
        private fun fire() = listeners.forEach { it() }

        fun isEnabled(ctx: Context): Boolean {
            val flat = Settings.Secure.getString(ctx.contentResolver, "enabled_notification_listeners") ?: return false
            return flat.contains(ctx.packageName)
        }

        /**
         * Badge count per package for icons: honours the badge style, the per-app switches in Settings → Notifications
         * and the active Focus (silenced apps get no badge).
         */
        fun badgeCounts(): Map<String, Int> {
            if (Prefs.badgeStyle == 2) return emptyMap()
            val off = Prefs.badgeOffApps
            val out = HashMap<String, Int>()
            for (n in notifications) {
                if (n.pkg in off || !FocusManager.allows(n.pkg)) continue
                out[n.pkg] = (out[n.pkg] ?: 0) + 1
            }
            return out
        }

        fun dismiss(item: Item) { try { instance?.cancelNotification(item.key) } catch (_: Exception) { } }
        fun dismissAll() { try { instance?.cancelAllNotifications() } catch (_: Exception) { } }

        // ---------- Now Playing ----------
        val mediaTitle: String? get() = controller?.metadata?.getString(MediaMetadata.METADATA_KEY_TITLE)
        val mediaArtist: String? get() = controller?.metadata?.let {
            it.getString(MediaMetadata.METADATA_KEY_ARTIST) ?: it.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST)
        }
        val mediaArt: Bitmap? get() = controller?.metadata?.let {
            it.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART) ?: it.getBitmap(MediaMetadata.METADATA_KEY_ART)
        }
        val isPlaying: Boolean get() = controller?.playbackState?.state == PlaybackState.STATE_PLAYING
        /** Track length in ms, or 0 for streams that don't report one. */
        val mediaDuration: Long get() = controller?.metadata?.getLong(MediaMetadata.METADATA_KEY_DURATION) ?: 0L
        /** Current position in ms, extrapolated from the last playback-state update while playing. */
        val mediaPosition: Long get() {
            val s = controller?.playbackState ?: return 0L
            if (s.state != PlaybackState.STATE_PLAYING) return s.position
            return (s.position + (android.os.SystemClock.elapsedRealtime() - s.lastPositionUpdateTime) * s.playbackSpeed).toLong()
        }
        fun seekTo(pos: Long) { controller?.transportControls?.seekTo(pos.coerceAtLeast(0L)) }

        /** Works even without notification access, via media key events. */
        fun playPause(ctx: Context) {
            val c = controller
            if (c != null) { if (isPlaying) c.transportControls.pause() else c.transportControls.play() }
            else sendKey(ctx, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)
        }
        fun next(ctx: Context) { controller?.transportControls?.skipToNext() ?: sendKey(ctx, KeyEvent.KEYCODE_MEDIA_NEXT) }
        fun previous(ctx: Context) { controller?.transportControls?.skipToPrevious() ?: sendKey(ctx, KeyEvent.KEYCODE_MEDIA_PREVIOUS) }

        private fun sendKey(ctx: Context, code: Int) {
            val am = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
            am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
        }
    }
}
