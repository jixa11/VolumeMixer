package io.github.volumemixer.overlay

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import io.github.volumemixer.R
import io.github.volumemixer.audio.MixerEngine
import io.github.volumemixer.ui.AppIcon
import kotlin.math.roundToInt

private val PILL_WIDTH = 54.dp
private val COLUMN_WIDTH = 64.dp
private val COLUMN_GAP = 8.dp

@Composable
fun PanelContent(panel: VolumePanel) {
    val visible by panel.visible
    val expanded by panel.expanded
    val fullWindow by panel.fullWindow
    val apps by MixerEngine.apps.collectAsState()
    val playing = apps.filter { it.running }
    val textDirection = LocalLayoutDirection.current

    val appear = remember { MutableTransitionState(false) }
    appear.targetState = visible

    // Sliders are laid out left-to-right so they grow away from the volume keys on the right.
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Box(if (fullWindow) Modifier.fillMaxSize() else Modifier) {
            if (fullWindow) {
                val scrim by animateFloatAsState(
                    if (visible && expanded) 0.35f else 0f, tween(260), label = "scrim"
                )
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = scrim))
                        .pointerInput(Unit) { detectTapGestures(onPress = { panel.hide() }) }
                )
            }
            AnimatedVisibility(
                visibleState = appear,
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .padding(start = 12.dp, end = 10.dp, top = 16.dp, bottom = 16.dp),
                enter = slideInHorizontally(spring(dampingRatio = 0.82f, stiffness = 520f)) { it / 3 } +
                    fadeIn(tween(140)),
                exit = slideOutHorizontally(tween(200)) { it / 3 } + fadeOut(tween(170)),
            ) {
                PanelCard(panel, expanded, playing, textDirection)
            }
        }
    }
}

@Composable
private fun PanelCard(
    panel: VolumePanel,
    expanded: Boolean,
    apps: List<MixerEngine.AppAudio>,
    textDirection: LayoutDirection,
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        shape = RoundedCornerShape(32.dp),
        color = colors.surfaceContainer,
        shadowElevation = 14.dp,
        border = BorderStroke(1.dp, colors.outlineVariant.copy(alpha = 0.35f)),
    ) {
        AnimatedContent(
            targetState = expanded,
            contentAlignment = Alignment.CenterEnd,
            transitionSpec = {
                (fadeIn(tween(200, delayMillis = 80)) + scaleIn(
                    initialScale = 0.96f, transformOrigin = TransformOrigin(1f, 0.5f)
                )) togetherWith (fadeOut(tween(90)) + scaleOut(targetScale = 0.98f)) using
                    SizeTransform(clip = true) { _, _ -> spring(dampingRatio = 0.86f, stiffness = 380f) }
            },
            label = "panel",
        ) { isExpanded ->
            if (isExpanded) ExpandedContent(panel, apps, textDirection) else CompactContent(panel, apps.size)
        }
    }
}

@Composable
private fun CompactContent(panel: VolumePanel, playingCount: Int) {
    val colors = MaterialTheme.colorScheme
    Column(
        Modifier.padding(7.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        MediaPill(panel, height = 210.dp)
        Box(
            Modifier
                .size(PILL_WIDTH, 46.dp)
                .clip(RoundedCornerShape(23.dp))
                .background(colors.secondaryContainer)
                .clickable { panel.setExpanded(true) },
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painterResource(R.drawable.ic_apps),
                contentDescription = stringResource(R.string.panel_more),
                tint = colors.onSecondaryContainer,
                modifier = Modifier.size(22.dp),
            )
            if (playingCount > 0) {
                Box(
                    Modifier
                        .align(Alignment.TopEnd)
                        .padding(top = 6.dp, end = 8.dp)
                        .size(16.dp)
                        .clip(CircleShape)
                        .background(colors.primary),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        "$playingCount",
                        color = colors.onPrimary,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
        }
    }
}

@Composable
private fun ExpandedContent(panel: VolumePanel, apps: List<MixerEngine.AppAudio>, textDirection: LayoutDirection) {
    val colors = MaterialTheme.colorScheme
    val screenWidth = LocalConfiguration.current.screenWidthDp.dp
    val columns = apps.size + 1
    val rowWidth = COLUMN_WIDTH * columns + COLUMN_GAP * (columns - 1) + if (apps.isEmpty()) 172.dp else 0.dp
    val width = maxOf(rowWidth, 260.dp).coerceAtMost(screenWidth - 60.dp)

    Column(Modifier.padding(horizontal = 16.dp, vertical = 14.dp).width(width)) {
        // Header in the UI language's own direction (right-to-left for Persian).
        CompositionLocalProvider(LocalLayoutDirection provides textDirection) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.app_name), style = MaterialTheme.typography.titleMedium)
                    Text(
                        if (apps.isEmpty()) stringResource(R.string.panel_nothing_playing)
                        else pluralStringResource(R.plurals.panel_playing_count, apps.size, apps.size),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant,
                    )
                }
                IconButton(onClick = panel::openApp) {
                    Icon(painterResource(R.drawable.ic_tune), stringResource(R.string.panel_open_app))
                }
                IconButton(onClick = { panel.setExpanded(false) }) {
                    Icon(painterResource(R.drawable.ic_close), stringResource(R.string.panel_less))
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
            Row(
                Modifier.horizontalScroll(rememberScrollState(), reverseScrolling = true),
                horizontalArrangement = Arrangement.spacedBy(COLUMN_GAP),
                verticalAlignment = Alignment.Top,
            ) {
                if (apps.isEmpty()) EmptyHint(textDirection)
                apps.asReversed().forEach { app -> AppChannel(panel, app) }
                MediaChannel(panel)
            }
        }
    }
}

@Composable
private fun EmptyHint(textDirection: LayoutDirection) {
    val colors = MaterialTheme.colorScheme
    CompositionLocalProvider(LocalLayoutDirection provides textDirection) {
        Column(
            Modifier
                .width(164.dp)
                .height(200.dp)
                .clip(RoundedCornerShape(22.dp))
                .background(colors.surfaceContainerHigh)
                .padding(14.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Icon(painterResource(R.drawable.ic_music), null, tint = colors.primary, modifier = Modifier.size(28.dp))
            Spacer(Modifier.height(8.dp))
            Text(
                stringResource(R.string.panel_empty),
                style = MaterialTheme.typography.bodySmall,
                textAlign = TextAlign.Center,
                color = colors.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun MediaChannel(panel: VolumePanel) {
    val colors = MaterialTheme.colorScheme
    Channel(label = stringResource(R.string.panel_media), badge = {
        Box(
            Modifier
                .size(28.dp)
                .clip(CircleShape)
                .background(colors.primaryContainer),
            contentAlignment = Alignment.Center,
        ) {
            Icon(painterResource(R.drawable.ic_game), null, tint = colors.onPrimaryContainer, modifier = Modifier.size(17.dp))
        }
    }) {
        MediaPill(panel, height = 200.dp)
    }
}

@Composable
private fun MediaPill(panel: VolumePanel, height: Dp) {
    val level by panel.mediaLevel
    val muted by panel.mediaMuted
    val fraction = if (muted) 0f else level / panel.mediaMax.toFloat()
    PillSlider(
        value = fraction,
        steps = panel.mediaMax,
        onValueChange = { panel.setMediaLevel((it * panel.mediaMax).roundToInt()) },
        onIconClick = panel::toggleMediaMute,
        height = height,
        muted = muted,
    )
}

@Composable
private fun AppChannel(panel: VolumePanel, app: MixerEngine.AppAudio) {
    val percent = if (app.muted) 0 else app.volume
    Channel(label = app.label, badge = {
        Box(Modifier.alpha(if (app.unsupported) 0.5f else 1f)) { AppIcon(app.packageName, size = 28.dp) }
    }) {
        PillSlider(
            value = percent / 100f,
            steps = 20,
            onValueChange = {
                MixerEngine.setVolume(app.packageName, (it * 100).roundToInt())
                panel.keepAlive()
            },
            onIconClick = {
                MixerEngine.setMuted(app.packageName, !app.muted)
                panel.keepAlive()
            },
            height = 200.dp,
            muted = app.muted,
            enabled = !app.unsupported,
        )
    }
}

@Composable
private fun Channel(label: String, badge: @Composable () -> Unit, slider: @Composable () -> Unit) {
    Column(
        Modifier.width(COLUMN_WIDTH),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        slider()
        Spacer(Modifier.height(8.dp))
        badge()
        Spacer(Modifier.height(4.dp))
        Text(
            label,
            style = MaterialTheme.typography.labelSmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

/**
 * A tall rounded slider filled from the bottom, with the level written at the top and a
 * mute button at the bottom. Drag or tap anywhere to set the level.
 */
@Composable
fun PillSlider(
    value: Float,
    steps: Int,
    onValueChange: (Float) -> Unit,
    onIconClick: () -> Unit,
    height: Dp,
    muted: Boolean = false,
    enabled: Boolean = true,
) {
    val colors = MaterialTheme.colorScheme
    val haptics = LocalHapticFeedback.current
    val level by animateFloatAsState(
        value.coerceIn(0f, 1f),
        animationSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMediumLow),
        label = "level",
    )
    val onChange by rememberUpdatedState(onValueChange)
    val current by rememberUpdatedState(value)
    val stepCount by rememberUpdatedState(steps.coerceAtLeast(1))

    fun set(y: Float, h: Float) {
        val v = (1f - y / h).coerceIn(0f, 1f)
        // A light tick each time the level crosses a step, like a real knob.
        if ((v * stepCount).roundToInt() != (current * stepCount).roundToInt()) {
            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        }
        onChange(v)
    }

    val fill = if (muted || !enabled) {
        Brush.verticalGradient(listOf(colors.outline, colors.outline))
    } else {
        Brush.verticalGradient(listOf(colors.primary.copy(alpha = 0.82f), colors.primary))
    }
    val onFill = if (muted || !enabled) colors.surface else colors.onPrimary
    val percent = (value * 100).roundToInt()

    Box(
        Modifier
            .size(PILL_WIDTH, height)
            .clip(RoundedCornerShape(PILL_WIDTH / 2))
            .background(colors.surfaceContainerHighest)
            .then(
                if (!enabled) Modifier else Modifier
                    .pointerInput(Unit) {
                        detectTapGestures { o -> set(o.y, size.height.toFloat()) }
                    }
                    .pointerInput(Unit) {
                        detectVerticalDragGestures(
                            onDragStart = { o -> set(o.y, size.height.toFloat()) },
                        ) { change, _ ->
                            change.consume()
                            set(change.position.y, size.height.toFloat())
                        }
                    }
            )
    ) {
        Box(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .fillMaxHeight(level)
                .background(fill)
        )
        Text(
            if (enabled) "$percent" else "–",
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 14.dp),
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold,
            color = if (level > 0.9f) onFill else colors.onSurfaceVariant,
        )
        Box(
            Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 9.dp)
                .size(36.dp)
                .clip(CircleShape)
                .clickable(enabled = enabled, onClick = onIconClick),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painterResource(
                    when {
                        !enabled -> R.drawable.ic_warning
                        muted || percent == 0 -> R.drawable.ic_volume_off
                        else -> R.drawable.ic_volume_up
                    }
                ),
                contentDescription = stringResource(if (muted) R.string.unmute else R.string.mute),
                tint = if (level > 0.16f) onFill else colors.onSurfaceVariant,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}
