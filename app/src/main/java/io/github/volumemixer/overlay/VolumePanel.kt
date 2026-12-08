package io.github.volumemixer.overlay

import android.content.Context
import android.content.Intent
import android.database.ContentObserver
import android.graphics.PixelFormat
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.ComposeView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import io.github.volumemixer.ui.AppLocale
import io.github.volumemixer.ui.MainActivity
import io.github.volumemixer.ui.MixerTheme

/**
 * The popup shown when a volume key is pressed, drawn as an accessibility overlay (no
 * "draw over other apps" permission needed).
 *
 * The window is full-screen and transparent and never changes size: all motion (slide in,
 * expanding into the full mixer) is animated inside Compose. Resizing a window every frame
 * is what made the first version shake.
 */
class VolumePanel(private val service: Context) {

    private val windowManager = service.getSystemService(WindowManager::class.java)
    private val audioManager = service.getSystemService(AudioManager::class.java)
    private val handler = Handler(Looper.getMainLooper())
    private val owner = OverlayOwner()
    private val hideRunnable = Runnable { hide() }
    private val removeRunnable = Runnable { detach() }
    private var root: FrameLayout? = null
    private var rootLanguage: String? = null
    private var attached = false

    // State read by the Compose UI.
    val visible = mutableStateOf(false)
    val expanded = mutableStateOf(false)
    val fullWindow = mutableStateOf(false)
    val mediaLevel = mutableIntStateOf(0)
    val mediaMuted = mutableStateOf(false)
    val mediaMax: Int = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)

    private val volumeObserver = object : ContentObserver(handler) {
        override fun onChange(selfChange: Boolean) = refreshMedia()
    }

    init {
        owner.start()
        service.contentResolver.registerContentObserver(Settings.System.CONTENT_URI, true, volumeObserver)
        refreshMedia()
    }

    fun onVolumeKey() {
        refreshMedia()
        show()
    }

    fun setExpanded(value: Boolean) {
        handler.removeCallbacks(shrinkRunnable)
        if (value) {
            setFullWindow(true) // one resize, then the card animates inside a still window
            expanded.value = true
        } else {
            expanded.value = false
            handler.postDelayed(shrinkRunnable, COLLAPSE_ANIMATION_MS)
        }
        keepAlive()
    }

    private val shrinkRunnable = Runnable { if (!expanded.value) setFullWindow(false) }

    private fun setFullWindow(full: Boolean) {
        if (fullWindow.value == full) return
        fullWindow.value = full
        if (attached) {
            try {
                windowManager.updateViewLayout(root, layoutParams(full))
            } catch (_: Exception) {
            }
        }
    }

    /**
     * Compact: the window is only as big as the slider, and touches elsewhere go straight to
     * the game. Expanded: full screen with a dimmed background; tapping outside closes it.
     */
    private fun layoutParams(full: Boolean) = WindowManager.LayoutParams(
        if (full) WindowManager.LayoutParams.MATCH_PARENT else WindowManager.LayoutParams.WRAP_CONTENT,
        if (full) WindowManager.LayoutParams.MATCH_PARENT else WindowManager.LayoutParams.WRAP_CONTENT,
        WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
        if (full) {
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
        } else {
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH
        },
        PixelFormat.TRANSLUCENT,
    ).apply {
        gravity = Gravity.RIGHT or Gravity.CENTER_VERTICAL
        layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
    }

    fun setMediaLevel(level: Int) {
        val clamped = level.coerceIn(0, mediaMax)
        if (clamped != mediaLevel.intValue || mediaMuted.value) {
            try {
                audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, clamped, 0)
            } catch (_: SecurityException) {
            }
            refreshMedia()
        }
        keepAlive()
    }

    fun toggleMediaMute() {
        audioManager.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_TOGGLE_MUTE, 0)
        refreshMedia()
        keepAlive()
    }

    fun openApp() {
        service.startActivity(
            Intent(service, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
        hide()
    }

    /** Push the auto-hide back; called on every touch. */
    fun keepAlive() {
        handler.removeCallbacks(hideRunnable)
        handler.postDelayed(hideRunnable, if (expanded.value) EXPANDED_TIMEOUT_MS else COMPACT_TIMEOUT_MS)
    }

    /** Animate out, then take the window away. */
    fun hide() {
        handler.removeCallbacks(hideRunnable)
        if (!visible.value) return
        visible.value = false
        handler.postDelayed(removeRunnable, EXIT_ANIMATION_MS)
    }

    fun destroy() {
        detach()
        service.contentResolver.unregisterContentObserver(volumeObserver)
        owner.destroy()
    }

    private fun refreshMedia() {
        mediaLevel.intValue = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
        mediaMuted.value = audioManager.isStreamMute(AudioManager.STREAM_MUSIC)
    }

    private fun show() {
        handler.removeCallbacks(removeRunnable)
        if (!attached) {
            val language = AppLocale.current(service)
            if (root == null || rootLanguage != language) {
                root = createRoot()
                rootLanguage = language
            }
            fullWindow.value = false
            try {
                windowManager.addView(root, layoutParams(false))
                attached = true
            } catch (_: Exception) {
                return
            }
        }
        visible.value = true
        keepAlive()
    }

    private fun detach() {
        handler.removeCallbacks(hideRunnable)
        handler.removeCallbacks(removeRunnable)
        handler.removeCallbacks(shrinkRunnable)
        visible.value = false
        expanded.value = false
        fullWindow.value = false
        if (attached) {
            try {
                windowManager.removeView(root)
            } catch (_: Exception) {
            }
            attached = false
        }
    }

    private fun createRoot(): FrameLayout {
        val context = AppLocale.wrap(service)
        val frame = object : FrameLayout(context) {
            override fun dispatchTouchEvent(event: MotionEvent): Boolean {
                if (event.actionMasked == MotionEvent.ACTION_OUTSIDE) {
                    hide() // compact mode: the touch still reaches the app underneath
                    return false
                }
                if (event.actionMasked == MotionEvent.ACTION_DOWN) keepAlive()
                return super.dispatchTouchEvent(event)
            }
        }
        frame.setViewTreeLifecycleOwner(owner)
        frame.setViewTreeSavedStateRegistryOwner(owner)
        frame.setViewTreeViewModelStoreOwner(owner)
        frame.addView(ComposeView(context).apply {
            setContent { MixerTheme { PanelContent(this@VolumePanel) } }
        })
        return frame
    }

    /** Compose needs these owners; a service window has no Activity to provide them. */
    private class OverlayOwner : LifecycleOwner, SavedStateRegistryOwner, ViewModelStoreOwner {
        private val registry = LifecycleRegistry(this)
        private val savedState = SavedStateRegistryController.create(this)
        override val lifecycle: Lifecycle get() = registry
        override val savedStateRegistry: SavedStateRegistry get() = savedState.savedStateRegistry
        override val viewModelStore = ViewModelStore()

        fun start() {
            savedState.performRestore(null)
            registry.currentState = Lifecycle.State.RESUMED
        }

        fun destroy() {
            registry.currentState = Lifecycle.State.DESTROYED
            viewModelStore.clear()
        }
    }

    companion object {
        private const val COMPACT_TIMEOUT_MS = 2_500L
        private const val EXPANDED_TIMEOUT_MS = 6_000L
        const val EXIT_ANIMATION_MS = 220L
        const val COLLAPSE_ANIMATION_MS = 380L
    }
}
