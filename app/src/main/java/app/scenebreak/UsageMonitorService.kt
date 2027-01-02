package app.scenebreak

import android.app.AppOpsManager
import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.Process
import android.os.SystemClock
import android.provider.Settings
import app.scenebreak.application.MonitorUseCase
import app.scenebreak.domain.FreeTime
import app.scenebreak.domain.YOUTUBE
import app.scenebreak.infrastructure.pauseYouTubePlayback
import app.scenebreak.infrastructure.playingYouTubeTitle
import app.scenebreak.infrastructure.PausePreferences
import app.scenebreak.infrastructure.UsageEventReader
import app.scenebreak.presentation.BreakOverlayController
import java.time.Instant
import java.time.ZoneId

class UsageMonitorService : Service() {
    private val handler = Handler(Looper.getMainLooper())
    private val overlay by lazy { BreakOverlayController(this, preferences.focusMode) }
    private val monitor by lazy {
        MonitorUseCase(overlay) { app ->
            if (app == YOUTUBE) pauseYouTubePlayback()
        }
    }
    private lateinit var reader: UsageEventReader
    private val poll = Runnable { pollForegroundApp() }
    private lateinit var preferences: PausePreferences
    private var freeTime: FreeTime? = null
    private var unrestricted = false
    private var running = false

    private val changed = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == PausePreferences.BREAK_MINUTES) return@OnSharedPreferenceChangeListener
        if (key == PausePreferences.YOUTUBE_ENABLED || key == PausePreferences.YOUTUBE_WORDS) {
            return@OnSharedPreferenceChangeListener
        }
        if (key == PausePreferences.FOCUS_MODE || key == PausePreferences.FOCUS_SELECTED_ONLY ||
            key == PausePreferences.FOCUS_APPS
        ) {
            updateFocusMode()
            return@OnSharedPreferenceChangeListener
        }
        restartPolling()
        if (!preferences.enabled || preferences.activeLimits.isEmpty()) stopSelf()
    }

    private val screenState = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == Intent.ACTION_SCREEN_OFF) {
                handler.removeCallbacks(poll)
                resetForLock()
            } else if (running && !handler.hasCallbacks(poll)) {
                handler.post(poll)
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        preferences = PausePreferences(this)
        reader = UsageEventReader(this)
        preferences.storage.registerOnSharedPreferenceChangeListener(changed)
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_USER_PRESENT)
        }
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(screenState, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            registerReceiver(screenState, filter)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!preferences.enabled || preferences.activeLimits.isEmpty() || !hasMonitoringPermissions()) {
            stopSelf(startId)
            return START_NOT_STICKY
        }
        if (!running) {
            startForeground(NOTIFICATION_ID, monitoringNotification())
            running = true
            restartPolling()
        }
        return START_STICKY
    }

    override fun onDestroy() {
        running = false
        restartPolling()
        unregisterReceiver(screenState)
        preferences.storage.unregisterOnSharedPreferenceChangeListener(changed)
        stopForeground(STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }

    private fun restartPolling() {
        handler.removeCallbacks(poll)
        reader.restart()
        freeTime = preferences.freeTime
        configureLimits(isFreeTime())
        if (running) handler.post(poll)
    }

    private fun isFreeTime(): Boolean {
        val window = freeTime ?: return false
        return Instant.ofEpochMilli(System.currentTimeMillis()).atZone(ZoneId.systemDefault()).toLocalTime() in window
    }

    private fun configureLimits(free: Boolean) {
        unrestricted = free
        // Dropping all targets also clears pending breaks, including focus mode.
        monitor.configure(if (free) emptyMap() else preferences.activeLimits)
    }

    private fun resetForLock() {
        // Don't restore an activity from before the screen was locked.
        reader.restart(since = System.currentTimeMillis())
        monitor.reset()
    }

    private fun pollForegroundApp() {
        if (!running) return
        if (!getSystemService(PowerManager::class.java).isInteractive) {
            resetForLock()
            return
        }
        if (!preferences.enabled || !hasMonitoringPermissions()) {
            monitor.reset()
            stopSelf()
            return
        }
        val free = isFreeTime()
        if (free != unrestricted) {
            configureLimits(free)
            // First read restores the foreground app without charging historical time.
            reader.restart()
        }
        if (free) {
            handler.postDelayed(poll, POLL_MILLIS)
            return
        }
        // A screen-on or unlock broadcast can precede the actual keyguard release.
        if (getSystemService(KeyguardManager::class.java).isKeyguardLocked) {
            resetForLock()
        } else {
            val now = SystemClock.elapsedRealtime()
            val observedAt = reader.read(System.currentTimeMillis(), now, monitor::onEvent)
            // Don't block another app while the foreground is unknown.
            if (observedAt == null) {
                overlay.hide()
            } else {
                updateFocusMode()
                monitor.tick(observedAt, now, excludedByTitle(), preferences.breakDuration)
            }
        }
        handler.postDelayed(poll, POLL_MILLIS)
    }

    private fun updateFocusMode() {
        val enabled = preferences.focusEnabledFor(monitor.target)
        if (overlay.focusMode != enabled) overlay.focusMode = enabled
    }

    private fun excludedByTitle(): Boolean {
        if (monitor.activeApp != YOUTUBE) return false
        val rule = preferences.youtubeRule
        if (!rule.enabled) return false
        val title = runCatching { playingYouTubeTitle() }.getOrNull()
        return rule.matches(title)
    }

    private fun monitoringNotification(): Notification {
        val channel = NotificationChannel(
            CHANNEL_ID, getString(R.string.monitoring), NotificationManager.IMPORTANCE_LOW
        )
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        val openSettings = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(getString(R.string.monitoring_active))
            .setContentIntent(openSettings)
            .setOngoing(true)
            .build()
    }

    private companion object {
        const val NOTIFICATION_ID = 1
        const val CHANNEL_ID = "app-monitor"
        const val POLL_MILLIS = 1_000L
    }
}

internal fun Context.hasUsageAccess(): Boolean =
    getSystemService(AppOpsManager::class.java)
        .checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), packageName) ==
        AppOpsManager.MODE_ALLOWED

internal fun Context.hasMonitoringPermissions(): Boolean =
    hasUsageAccess() && Settings.canDrawOverlays(this)
