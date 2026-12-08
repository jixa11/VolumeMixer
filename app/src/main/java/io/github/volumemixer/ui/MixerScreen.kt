package io.github.volumemixer.ui

import android.content.Intent
import android.database.ContentObserver
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.volumemixer.R
import io.github.volumemixer.audio.DumpsysScanner
import io.github.volumemixer.helper.HelperClient
import io.github.volumemixer.audio.MixerEngine
import io.github.volumemixer.service.MixerService
import io.github.volumemixer.service.VolumeKeyService
import kotlin.math.roundToInt

private val Green = Color(0xFF2E9E6A)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MixerScreen(onLanguageChange: (String) -> Unit) {
    val context = LocalContext.current
    val running by MixerService.running.collectAsStateWithLifecycle()
    val apps by MixerEngine.apps.collectAsStateWithLifecycle()
    val scanState by MixerEngine.scanState.collectAsStateWithLifecycle()
    val helperActive by MixerEngine.helperActive.collectAsStateWithLifecycle()

    // Re-checked every time the user comes back from system settings.
    var popupReady by remember { mutableStateOf(VolumeKeyService.isEnabled(context)) }
    var dumpGranted by remember { mutableStateOf(DumpsysScanner.isGranted(context)) }
    var recheck by remember { mutableStateOf(0) }
    // Full control = apps are found (DUMP) and, where the phone has it, the system per-app volume is in use.
    val helperSupport = remember(recheck, helperActive) { HelperClient.knownSupport(context) }
    val gamesReady = dumpGranted && (helperActive || helperSupport == false)
    val needsRestartCommand = dumpGranted && !helperActive && helperSupport == true
    LifecycleResumeEffect(Unit) {
        popupReady = VolumeKeyService.isEnabled(context)
        dumpGranted = DumpsysScanner.isGranted(context)
        recheck++
        onPauseOrDispose { }
    }

    val scroll = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    Scaffold(
        modifier = Modifier.nestedScroll(scroll.nestedScrollConnection),
        topBar = {
            LargeTopAppBar(
                title = { Text(stringResource(R.string.app_name)) },
                actions = {
                    val lang = AppLocale.current(context)
                    TextButton(onClick = {
                        onLanguageChange(if (lang == AppLocale.PERSIAN) AppLocale.ENGLISH else AppLocale.PERSIAN)
                    }) { Text(stringResource(R.string.lang_switch)) }
                },
                scrollBehavior = scroll,
            )
        },
    ) { padding ->
        LazyColumn(
            contentPadding = PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = padding.calculateTopPadding(),
                bottom = padding.calculateBottomPadding() + 32.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item { PowerRow(running) }
            if (!popupReady || !gamesReady) {
                item { SetupCard(popupReady, gamesReady, needsRestartCommand, scanState) {
                    dumpGranted = DumpsysScanner.isGranted(context)
                    recheck++
                } }
            }
            item { MixerCard(apps, enabled = running) }
            if (popupReady) item { PopupToggleCard() }
            if (gamesReady && scanState == MixerEngine.ScanState.BLOCKED) {
                item { NoteCard(R.drawable.ic_warning, stringResource(R.string.games_blocked)) }
            }
        }
    }
}

// ---------------------------------------------------------------- power

@Composable
private fun PowerRow(running: Boolean) {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    Surface(
        shape = RoundedCornerShape(24.dp),
        color = if (running) colors.primaryContainer else colors.surfaceContainerHigh,
    ) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            IconCircle(
                R.drawable.ic_power,
                if (running) colors.primary else colors.outline,
                if (running) colors.onPrimary else colors.surface,
            )
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    stringResource(if (running) R.string.status_on else R.string.status_off),
                    style = MaterialTheme.typography.titleMedium,
                )
                Text(
                    stringResource(if (running) R.string.status_on_desc else R.string.status_off_desc),
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            Switch(checked = running, onCheckedChange = { on ->
                MixerEngine.store.serviceEnabled = on
                if (on) MixerService.start(context) else MixerService.stop(context)
            })
        }
    }
}

// ---------------------------------------------------------------- setup

@Composable
private fun SetupCard(
    popupReady: Boolean,
    gamesReady: Boolean,
    needsRestartCommand: Boolean,
    scanState: MixerEngine.ScanState,
    onRecheck: () -> Unit,
) {
    val done = listOf(popupReady, gamesReady).count { it }
    SectionCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(R.string.setup_title),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.weight(1f),
            )
            Text(
                stringResource(R.string.setup_progress, done, 2),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
            )
        }
        Spacer(Modifier.height(12.dp))
        PopupStep(popupReady)
        HorizontalDivider(Modifier.padding(vertical = 12.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
        GamesStep(gamesReady, needsRestartCommand, scanState, onRecheck)
    }
}

@Composable
private fun PopupStep(ready: Boolean) {
    val context = LocalContext.current
    var showWhy by remember { mutableStateOf(false) }
    Step(
        number = 1,
        done = ready,
        icon = R.drawable.ic_accessibility,
        title = stringResource(R.string.step_popup_title),
        description = stringResource(if (ready) R.string.step_done else R.string.step_popup_desc),
    ) {
        if (!ready) {
            Button(onClick = {
                context.startActivity(
                    Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            }) { Text(stringResource(R.string.step_popup_button)) }
            Spacer(Modifier.height(8.dp))
            Hint(stringResource(R.string.step_popup_where))
            TextButton(onClick = { showWhy = !showWhy }, contentPadding = PaddingValues(0.dp)) {
                Text(stringResource(R.string.step_popup_why))
            }
            AnimatedVisibility(showWhy) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Hint(stringResource(R.string.step_popup_disclosure))
                    Hint(stringResource(R.string.step_popup_restricted))
                }
            }
        }
    }
}

@Composable
private fun GamesStep(ready: Boolean, needsRestartCommand: Boolean, scanState: MixerEngine.ScanState, onRecheck: () -> Unit) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    var open by remember { mutableStateOf(needsRestartCommand) }
    val command = remember { HelperClient.writeScript(context); HelperClient.startCommand(context) }
    val localCommand = remember { HelperClient.localCommand(context) }
    val copied = stringResource(R.string.copied)

    Step(
        number = 2,
        done = ready,
        icon = R.drawable.ic_game,
        title = stringResource(R.string.step_games_title),
        badge = stringResource(R.string.optional),
        description = stringResource(
            when {
                ready && scanState == MixerEngine.ScanState.BLOCKED -> R.string.games_blocked
                ready -> R.string.step_done
                needsRestartCommand -> R.string.step_games_restart
                else -> R.string.step_games_desc
            }
        ),
    ) {
        if (!ready) {
            OutlinedButton(onClick = { open = !open }) {
                Text(stringResource(if (open) R.string.hide_steps else R.string.step_games_how))
            }
            AnimatedVisibility(open) {
                Column(Modifier.padding(top = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    val commandBox: @Composable (String) -> Unit = { text ->
                        SelectionContainer {
                            Text(
                                text,
                                fontFamily = FontFamily.Monospace,
                                style = MaterialTheme.typography.bodySmall.copy(textDirection = TextDirection.Ltr),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                                    .clickable {
                                        clipboard.setText(AnnotatedString(text))
                                        Toast.makeText(context, copied, Toast.LENGTH_SHORT).show()
                                    }
                                    .padding(12.dp),
                            )
                        }
                    }
                    Hint(stringResource(R.string.step_games_pc))
                    commandBox(command)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilledTonalButton(onClick = {
                            clipboard.setText(AnnotatedString(command))
                            Toast.makeText(context, copied, Toast.LENGTH_SHORT).show()
                        }) { Text(stringResource(R.string.copy)) }
                        OutlinedButton(onClick = onRecheck) { Text(stringResource(R.string.check_again)) }
                    }
                    Hint(stringResource(R.string.step_games_phone))
                    commandBox(localCommand)
                }
            }
        }
    }
}

@Composable
private fun Step(
    number: Int,
    done: Boolean,
    icon: Int,
    title: String,
    description: String,
    badge: String? = null,
    content: @Composable () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Row {
        Box(
            Modifier
                .size(36.dp)
                .clip(CircleShape)
                .background(if (done) Green else colors.secondaryContainer),
            contentAlignment = Alignment.Center,
        ) {
            if (done) {
                Icon(painterResource(R.drawable.ic_check), null, tint = Color.White, modifier = Modifier.size(20.dp))
            } else {
                Icon(painterResource(icon), null, tint = colors.onSecondaryContainer, modifier = Modifier.size(20.dp))
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f).animateContentSize()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("$number. $title", style = MaterialTheme.typography.titleSmall)
                if (badge != null) {
                    Spacer(Modifier.width(6.dp))
                    Text(
                        badge,
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.onTertiaryContainer,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(colors.tertiaryContainer)
                            .padding(horizontal = 6.dp, vertical = 1.dp),
                    )
                }
            }
            Text(
                description,
                style = MaterialTheme.typography.bodySmall,
                color = if (done) Green else colors.onSurfaceVariant,
            )
            Spacer(Modifier.height(8.dp))
            content()
        }
    }
}

// ---------------------------------------------------------------- mixer

@Composable
private fun MixerCard(apps: List<MixerEngine.AppAudio>, enabled: Boolean) {
    SectionCard {
        Text(stringResource(R.string.mixer_title), style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(12.dp))
        MediaRow()
        HorizontalDivider(Modifier.padding(vertical = 10.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
        if (apps.isEmpty()) {
            EmptyApps()
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                apps.forEach { AppRow(it, enabled) }
            }
        }
    }
}

@Composable
private fun MediaRow() {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    val am = remember { context.getSystemService(AudioManager::class.java) }
    val max = remember { am.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1) }
    var value by remember { mutableFloatStateOf(am.getStreamVolume(AudioManager.STREAM_MUSIC) / max.toFloat()) }

    // Follow the hardware volume keys while this screen is open.
    DisposableEffect(Unit) {
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                value = am.getStreamVolume(AudioManager.STREAM_MUSIC) / max.toFloat()
            }
        }
        context.contentResolver.registerContentObserver(Settings.System.CONTENT_URI, true, observer)
        onDispose { context.contentResolver.unregisterContentObserver(observer) }
    }

    ChannelRow(
        icon = { IconCircle(R.drawable.ic_game, colors.primaryContainer, colors.onPrimaryContainer) },
        title = stringResource(R.string.media_title),
        subtitle = stringResource(R.string.media_desc),
        subtitleColor = colors.onSurfaceVariant,
        percent = (value * 100).roundToInt(),
        muted = false,
        onMute = null,
    ) {
        Slider(
            value = value,
            onValueChange = {
                value = it
                try {
                    am.setStreamVolume(AudioManager.STREAM_MUSIC, (it * max).roundToInt(), 0)
                } catch (_: SecurityException) {
                }
            },
            onValueChangeFinished = { value = am.getStreamVolume(AudioManager.STREAM_MUSIC) / max.toFloat() },
        )
    }
}

@Composable
private fun AppRow(app: MixerEngine.AppAudio, enabled: Boolean) {
    val colors = MaterialTheme.colorScheme
    var slider by remember(app.packageName) { mutableFloatStateOf(app.volume / 100f) }
    LaunchedEffect(app.volume) { slider = app.volume / 100f }
    var showDetails by remember { mutableStateOf(false) }

    val (subtitle, subtitleColor) = when {
        app.unsupported -> stringResource(R.string.app_unsupported) to colors.error
        app.limited -> stringResource(R.string.app_limited) to colors.tertiary
        app.activeSessions > 0 -> stringResource(R.string.app_playing) to Green
        app.running -> stringResource(R.string.app_idle) to colors.onSurfaceVariant
        else -> stringResource(R.string.app_saved) to colors.onSurfaceVariant
    }

    Column(Modifier.animateContentSize()) {
        ChannelRow(
            icon = { Box(Modifier.alpha(if (app.unsupported) 0.5f else 1f)) { AppIcon(app.packageName) } },
            title = app.label,
            subtitle = subtitle,
            subtitleColor = subtitleColor,
            percent = if (app.muted) 0 else (slider * 100).roundToInt(),
            muted = app.muted,
            onMute = if (app.unsupported) null else ({ MixerEngine.setMuted(app.packageName, !app.muted) }),
        ) {
            if (!app.unsupported) {
                Slider(
                    value = if (app.muted) 0f else slider,
                    onValueChange = {
                        slider = it
                        MixerEngine.setVolume(app.packageName, (it * 100).roundToInt())
                    },
                    enabled = enabled,
                )
            }
        }
        if (app.error != null && (app.unsupported || app.limited)) {
            Text(
                stringResource(if (showDetails) R.string.hide_details else R.string.details),
                style = MaterialTheme.typography.labelMedium,
                color = colors.primary,
                modifier = Modifier
                    .padding(start = 52.dp)
                    .clickable { showDetails = !showDetails }
                    .padding(vertical = 4.dp),
            )
            AnimatedVisibility(showDetails) {
                SelectionContainer {
                    Text(
                        app.error,
                        style = MaterialTheme.typography.bodySmall.copy(textDirection = TextDirection.Ltr),
                        fontFamily = FontFamily.Monospace,
                        color = colors.onSurfaceVariant,
                        modifier = Modifier
                            .padding(start = 52.dp, top = 4.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(colors.surfaceContainerHighest)
                            .padding(10.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun ChannelRow(
    icon: @Composable () -> Unit,
    title: String,
    subtitle: String,
    subtitleColor: Color,
    percent: Int,
    muted: Boolean,
    onMute: (() -> Unit)?,
    slider: @Composable () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            icon()
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 1)
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = subtitleColor)
            }
            Text(
                stringResource(R.string.percent, percent),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
            )
            if (onMute != null) {
                IconButton(onClick = onMute) {
                    Icon(
                        painterResource(if (muted) R.drawable.ic_volume_off else R.drawable.ic_volume_up),
                        contentDescription = stringResource(if (muted) R.string.unmute else R.string.mute),
                        tint = if (muted) colors.error else colors.primary,
                    )
                }
            } else {
                Spacer(Modifier.width(12.dp))
            }
        }
        Box(Modifier.padding(start = 40.dp)) { slider() }
    }
}

@Composable
private fun EmptyApps() {
    val colors = MaterialTheme.colorScheme
    Column(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        IconCircle(R.drawable.ic_music, colors.secondaryContainer, colors.onSecondaryContainer, size = 52.dp)
        Spacer(Modifier.height(10.dp))
        Text(stringResource(R.string.empty_title), style = MaterialTheme.typography.titleSmall)
        Text(
            stringResource(R.string.empty_desc),
            style = MaterialTheme.typography.bodySmall,
            color = colors.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 12.dp),
        )
    }
}

@Composable
private fun PopupToggleCard() {
    var on by remember { mutableStateOf(MixerEngine.store.popupEnabled) }
    SectionCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconCircle(R.drawable.ic_apps, MaterialTheme.colorScheme.secondaryContainer, MaterialTheme.colorScheme.onSecondaryContainer)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.popup_toggle_title), style = MaterialTheme.typography.titleSmall)
                Text(
                    stringResource(R.string.popup_toggle_desc),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(checked = on, onCheckedChange = {
                on = it
                MixerEngine.store.popupEnabled = it
            })
        }
    }
}

@Composable
private fun NoteCard(icon: Int, text: String) {
    SectionCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(painterResource(icon), null, tint = MaterialTheme.colorScheme.error)
            Spacer(Modifier.width(12.dp))
            Text(text, style = MaterialTheme.typography.bodySmall)
        }
    }
}

// ---------------------------------------------------------------- shared bits

@Composable
private fun SectionCard(content: @Composable () -> Unit) {
    Surface(shape = RoundedCornerShape(28.dp), color = MaterialTheme.colorScheme.surfaceContainerLow) {
        Column(Modifier.fillMaxWidth().padding(18.dp)) { content() }
    }
}

@Composable
private fun Hint(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun IconCircle(icon: Int, background: Color, tint: Color, size: Dp = 40.dp) {
    Box(
        Modifier
            .size(size)
            .clip(CircleShape)
            .background(background),
        contentAlignment = Alignment.Center,
    ) {
        Icon(painterResource(icon), null, tint = tint, modifier = Modifier.size(size * 0.5f))
    }
}

@Composable
fun AppIcon(pkg: String, size: Dp = 40.dp) {
    val context = LocalContext.current
    val bitmap = remember(pkg) {
        try {
            context.packageManager.getApplicationIcon(pkg).toBitmap(128, 128).asImageBitmap()
        } catch (_: Exception) {
            null
        }
    }
    if (bitmap != null) {
        Image(bitmap, contentDescription = null, modifier = Modifier.size(size))
    } else {
        Box(
            Modifier
                .size(size)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.surfaceVariant)
        )
    }
}

