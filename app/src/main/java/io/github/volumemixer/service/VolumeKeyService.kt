package io.github.volumemixer.service

import android.accessibilityservice.AccessibilityService
import android.content.ComponentName
import android.content.Context
import android.media.AudioManager
import android.os.PowerManager
import android.provider.Settings
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent
import io.github.volumemixer.audio.MixerEngine
import io.github.volumemixer.overlay.VolumePanel

/**
 * Takes over the volume keys: changes media volume and shows our mixer popup instead of
 * the system volume panel. Calls and ringing are left to the system.
 * Uses only key events; it never reads screen content.
 */
class VolumeKeyService : AccessibilityService() {

    private lateinit var audioManager: AudioManager
    private lateinit var powerManager: PowerManager
    private var panel: VolumePanel? = null

    override fun onServiceConnected() {
        super.onServiceConnected()
        audioManager = getSystemService(AudioManager::class.java)
        powerManager = getSystemService(PowerManager::class.java)
        MixerEngine.init(this)
        panel = VolumePanel(this)
        current = this
        // Accessibility services start at boot, so this also brings the mixer back after a restart.
        if (MixerEngine.store.serviceEnabled) {
            try {
                MixerService.start(this)
            } catch (_: Exception) {
            }
        }
    }

    override fun onKeyEvent(event: KeyEvent): Boolean {
        val up = event.keyCode == KeyEvent.KEYCODE_VOLUME_UP
        val down = event.keyCode == KeyEvent.KEYCODE_VOLUME_DOWN
        if (!up && !down) return false
        if (!MixerEngine.store.popupEnabled) return false
        when (audioManager.mode) {
            AudioManager.MODE_IN_CALL,
            AudioManager.MODE_IN_COMMUNICATION,
            AudioManager.MODE_RINGTONE -> return false // let the system handle calls
        }
        if (event.action == KeyEvent.ACTION_DOWN) {
            audioManager.adjustStreamVolume(
                AudioManager.STREAM_MUSIC,
                if (up) AudioManager.ADJUST_RAISE else AudioManager.ADJUST_LOWER,
                0, // no system UI
            )
            if (powerManager.isInteractive) panel?.onVolumeKey()
        }
        return true
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit

    override fun onInterrupt() = Unit

    override fun onUnbind(intent: android.content.Intent?): Boolean {
        panel?.destroy()
        panel = null
        if (current === this) current = null
        return super.onUnbind(intent)
    }

    /** Shows the popup as a volume key would (used by the debug build to take screenshots). */
    fun showPanel() = panel?.onVolumeKey()

    companion object {
        /** The running service, if the user turned it on. */
        @Volatile
        var current: VolumeKeyService? = null
            private set

        fun isEnabled(context: Context): Boolean {
            val enabled = Settings.Secure.getString(
                context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
            ) ?: return false
            val me = ComponentName(context, VolumeKeyService::class.java)
            return enabled.split(':').any { ComponentName.unflattenFromString(it) == me }
        }
    }
}
