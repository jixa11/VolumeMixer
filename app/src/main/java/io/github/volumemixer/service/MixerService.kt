package io.github.volumemixer.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.media.AudioManager
import android.media.AudioPlaybackConfiguration
import android.media.audiofx.AudioEffect
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import io.github.volumemixer.R
import io.github.volumemixer.audio.DumpsysScanner
import io.github.volumemixer.audio.MixerEngine
import io.github.volumemixer.helper.HelperClient
import io.github.volumemixer.ui.AppLocale
import io.github.volumemixer.ui.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Keeps the volume effects alive while other apps play. It:
 *  1. listens for the audio-session broadcasts music players send for equalizer apps, and
 *  2. if the DUMP permission was granted, scans `dumpsys audio` whenever playback changes,
 *     so games and every other app can be controlled too.
 */
class MixerService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val rescan = Channel<Unit>(Channel.CONFLATED)
    private lateinit var audioManager: AudioManager

    private val sessionReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val session = intent.getIntExtra(AudioEffect.EXTRA_AUDIO_SESSION, 0)
            val pkg = intent.getStringExtra(AudioEffect.EXTRA_PACKAGE_NAME) ?: return
            when (intent.action) {
                AudioEffect.ACTION_OPEN_AUDIO_EFFECT_CONTROL_SESSION ->
                    MixerEngine.onSessionOpened(pkg, session, MixerEngine.Source.BROADCAST)
                AudioEffect.ACTION_CLOSE_AUDIO_EFFECT_CONTROL_SESSION ->
                    MixerEngine.onSessionClosed(session)
            }
        }
    }

    private val playbackCallback = object : AudioManager.AudioPlaybackCallback() {
        override fun onPlaybackConfigChanged(configs: MutableList<AudioPlaybackConfiguration>?) {
            rescan.trySend(Unit)
        }
    }

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(AppLocale.wrap(newBase)) // notification text in the app's language
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        MixerEngine.init(this)
        if (!goForeground()) {
            stopSelf()
            return
        }
        audioManager = getSystemService(AudioManager::class.java)
        ContextCompat.registerReceiver(
            this,
            sessionReceiver,
            IntentFilter().apply {
                addAction(AudioEffect.ACTION_OPEN_AUDIO_EFFECT_CONTROL_SESSION)
                addAction(AudioEffect.ACTION_CLOSE_AUDIO_EFFECT_CONTROL_SESSION)
            },
            ContextCompat.RECEIVER_EXPORTED, // sent by other apps
        )
        audioManager.registerAudioPlaybackCallback(playbackCallback, Handler(Looper.getMainLooper()))
        scope.launch { scanLoop() }
        _running.value = true
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            MixerEngine.store.serviceEnabled = false
            stopSelf()
            return START_NOT_STICKY
        }
        return START_STICKY
    }

    override fun onDestroy() {
        if (_running.value) {
            unregisterReceiver(sessionReceiver)
            audioManager.unregisterAudioPlaybackCallback(playbackCallback)
        }
        scope.cancel()
        MixerEngine.releaseAll()
        _running.value = false
        super.onDestroy()
    }

    private suspend fun scanLoop() {
        withContext(Dispatchers.IO) { HelperClient.writeScript(this@MixerService) }
        while (scope.isActive) {
            val helper = withContext(Dispatchers.IO) {
                val status = HelperClient.status()
                status to if (status?.perAppVolume == true) HelperClient.runningUids() else null
            }
            helper.first?.let { HelperClient.rememberSupport(this, it.perAppVolume) }
            MixerEngine.onHelperState(helper.first?.perAppVolume == true, helper.second)
            if (DumpsysScanner.isGranted(this)) {
                val players = withContext(Dispatchers.IO) {
                    try {
                        DumpsysScanner.scan()
                    } catch (e: Exception) {
                        Log.w(TAG, "dumpsys failed", e)
                        null
                    }
                }
                MixerEngine.syncScanned(players)
            } else {
                MixerEngine.markScanNotGranted()
            }
            // Wake up early when playback starts/stops, otherwise poll slowly.
            withTimeoutOrNull(SCAN_INTERVAL_MS) { rescan.receive() }
            delay(150) // let a burst of playback changes settle
        }
    }

    private fun goForeground(): Boolean {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, getString(R.string.notif_channel), NotificationManager.IMPORTANCE_LOW)
        )
        val type = if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0
        return try {
            ServiceCompat.startForeground(this, NOTIFICATION_ID, buildNotification(), type)
            true
        } catch (e: Exception) {
            // e.g. ForegroundServiceStartNotAllowedException when restarted from the background
            Log.w(TAG, "Could not start in foreground", e)
            false
        }
    }

    private fun buildNotification(): Notification {
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE
        )
        val stop = PendingIntent.getService(
            this, 1, Intent(this, MixerService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_tune)
            .setContentTitle(getString(R.string.notif_title))
            .setContentText(getString(R.string.notif_text))
            .setContentIntent(open)
            .addAction(0, getString(R.string.notif_stop), stop)
            .setOngoing(true)
            .setSilent(true)
            .build()
    }

    companion object {
        private const val TAG = "MixerService"
        private const val CHANNEL_ID = "mixer"
        private const val NOTIFICATION_ID = 1
        private const val ACTION_STOP = "io.github.volumemixer.STOP"
        private const val SCAN_INTERVAL_MS = 5_000L

        private val _running = MutableStateFlow(false)
        val running: StateFlow<Boolean> = _running.asStateFlow()

        fun start(context: Context) {
            ContextCompat.startForegroundService(context, Intent(context, MixerService::class.java))
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, MixerService::class.java))
        }
    }
}
