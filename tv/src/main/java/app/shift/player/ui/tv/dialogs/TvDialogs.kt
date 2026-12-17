package app.shift.player.ui.tv.dialogs

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.view.KeyEvent
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.shift.player.BuildConfig
import app.shift.player.data.lyrics.LyricsSource
import app.shift.player.data.settings.AppSettings
import app.shift.player.data.settings.TvPinThrottle
import app.shift.player.data.settings.TvSettings
import kotlin.math.ceil
import kotlinx.coroutines.delay
import app.shift.player.ui.tv.TvAppMark
import app.shift.player.ui.tv.components.TvButton
import app.shift.player.ui.tv.components.TvDialog
import app.shift.player.ui.tv.components.TvDialogButton
import app.shift.player.ui.tv.components.TvListRow
import app.shift.player.ui.tv.components.TvTextField
import app.shift.player.ui.tv.components.tvClick
import app.shift.player.ui.tv.components.tvInitialFocus
import app.shift.player.ui.tv.components.tvLift
import app.shift.player.ui.tv.components.tvPlatter
import app.shift.player.ui.tv.display.TvRefreshRateController
import app.shift.player.ui.tv.display.TvRefreshRatePreference
import app.shift.player.ui.tv.personalization.AppThemeOption
import app.shift.player.ui.tv.theme.TvGlass
import app.shift.player.ui.tv.theme.TvType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

/**
 * Asks for the PIN before the app shows anything, when App Lock is on. Back and
 * Exit leave the app; nothing gets past it without the PIN.
 */
@Composable
fun TvAppUnlockDialog(onUnlocked: () -> Unit) {
    val context = LocalContext.current
    TvPinDialog(
        title = "Enter 4-Digit PIN",
        message = "Shift is locked on this TV.",
        throttleKey = TvSettings.APP_LOCK_ID,
        dismissLabel = "Exit",
        onPinEntered = { entered ->
            val correct = withContext(Dispatchers.Default) { TvSettings.verifyAppPin(entered) }
            if (correct) onUnlocked()
            correct
        },
        onDismiss = { context.findActivity()?.finish() },
    )
}

private enum class PinStep { Set, Confirm }

/** Turns App Lock on by choosing a PIN twice, or off by entering the current one. */
@Composable
fun TvAppLockDialog(locked: Boolean, onDismiss: () -> Unit) {
    var step by remember { mutableStateOf(PinStep.Set) }
    var chosen by remember { mutableStateOf("") }
    var mismatch by remember { mutableStateOf<String?>(null) }

    if (locked) {
        TvPinDialog(
            title = "Turn Off App Lock",
            message = "Enter your current 4-digit PIN.",
            throttleKey = TvSettings.APP_LOCK_ID,
            onPinEntered = { entered ->
                val correct = withContext(Dispatchers.Default) { TvSettings.verifyAppPin(entered) }
                if (correct) {
                    TvSettings.wipeAllPins()
                    onDismiss()
                }
                correct
            },
            onDismiss = onDismiss,
        )
        return
    }
    when (step) {
        PinStep.Set -> TvPinDialog(
            title = "Set 4-Digit PIN",
            message = "Shift asks for it each time it opens on this TV.",
            errorMessage = mismatch,
            onPinEntered = { entered ->
                chosen = entered
                mismatch = null
                step = PinStep.Confirm
                true
            },
            onDismiss = onDismiss,
        )
        PinStep.Confirm -> TvPinDialog(
            title = "Confirm 4-Digit PIN",
            message = "Re-enter your 4-digit PIN.",
            onPinEntered = { entered ->
                if (entered == chosen) {
                    withContext(Dispatchers.Default) { TvSettings.setAppPin(entered) }
                    onDismiss()
                } else {
                    mismatch = "PINs did not match. Try again."
                    step = PinStep.Set
                }
                true
            },
            onDismiss = onDismiss,
        )
    }
}

/**
 * Four digits, from the keypad on screen or a remote's number keys. [onPinEntered]
 * answers whether they were accepted. With a [throttleKey], wrong entries are
 * counted and slowed down by [TvPinThrottle].
 */
@Composable
private fun TvPinDialog(
    title: String,
    message: String,
    errorMessage: String? = null,
    throttleKey: String? = null,
    dismissLabel: String = "Cancel",
    onPinEntered: suspend (String) -> Boolean,
    onDismiss: () -> Unit,
) {
    var pin by remember { mutableStateOf("") }
    var localError by remember { mutableStateOf(errorMessage) }
    var throttleText by remember { mutableStateOf<String?>(null) }
    var cooldownTrigger by remember { mutableLongStateOf(0L) }
    var isInputBlocked by remember { mutableStateOf(false) }
    var isChecking by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    val cancelFocusRequester = remember { FocusRequester() }
    val firstKeyFocusRequester = remember { FocusRequester() }

    val keypadAlpha by animateFloatAsState(
        targetValue = if (isInputBlocked) 0.35f else 1f,
        animationSpec = tween(250),
        label = "keypadAlpha",
    )

    LaunchedEffect(isInputBlocked) {
        if (isInputBlocked) {
            runCatching { cancelFocusRequester.requestFocus() }
        } else {
            runCatching { firstKeyFocusRequester.requestFocus() }
        }
    }

    LaunchedEffect(errorMessage) {
        if (!errorMessage.isNullOrBlank()) {
            localError = errorMessage
        }
    }

    LaunchedEffect(throttleKey, cooldownTrigger) {
        val remainingMs = throttleKey?.let { TvPinThrottle.getDelayRemainingMs(it) } ?: 0L

        if (remainingMs > 0L) {
            isInputBlocked = true
            val sec = ceil(remainingMs / 1000.0).toInt()
            val timeStr = TvPinThrottle.formatDuration(sec)
            throttleText = "Try again in $timeStr"
            delay(remainingMs)
            isInputBlocked = false
            throttleText = null
            localError = null
        } else {
            isInputBlocked = false
            throttleText = null
        }
    }

    val submitPin: (String) -> Unit = { candidate ->
        if (!isInputBlocked && !isChecking && candidate.length == 4) {
            isChecking = true
            scope.launch {
                // Counted before it is checked, so leaving during the check is not a free guess.
                val delayMs = throttleKey?.let { TvPinThrottle.recordFailure(it) } ?: 0L
                val accepted = onPinEntered(candidate)
                isChecking = false
                if (accepted) {
                    throttleKey?.let { TvPinThrottle.recordSuccess(it) }
                } else {
                    pin = ""
                    localError = "Incorrect PIN. Try again."
                    if (delayMs > 0L) {
                        val sec = ceil(delayMs / 1000.0).toInt()
                        throttleText = "Try again in ${TvPinThrottle.formatDuration(sec)}"
                        isInputBlocked = true
                        cooldownTrigger = System.currentTimeMillis()
                    }
                }
            }
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            dismissOnBackPress = true,
            dismissOnClickOutside = false,
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        BackHandler { onDismiss() }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xF2111113))
                .onPreviewKeyEvent { event ->
                    if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false

                    val digit = when (event.nativeKeyEvent.keyCode) {
                        KeyEvent.KEYCODE_0, KeyEvent.KEYCODE_NUMPAD_0 -> '0'
                        KeyEvent.KEYCODE_1, KeyEvent.KEYCODE_NUMPAD_1 -> '1'
                        KeyEvent.KEYCODE_2, KeyEvent.KEYCODE_NUMPAD_2 -> '2'
                        KeyEvent.KEYCODE_3, KeyEvent.KEYCODE_NUMPAD_3 -> '3'
                        KeyEvent.KEYCODE_4, KeyEvent.KEYCODE_NUMPAD_4 -> '4'
                        KeyEvent.KEYCODE_5, KeyEvent.KEYCODE_NUMPAD_5 -> '5'
                        KeyEvent.KEYCODE_6, KeyEvent.KEYCODE_NUMPAD_6 -> '6'
                        KeyEvent.KEYCODE_7, KeyEvent.KEYCODE_NUMPAD_7 -> '7'
                        KeyEvent.KEYCODE_8, KeyEvent.KEYCODE_NUMPAD_8 -> '8'
                        KeyEvent.KEYCODE_9, KeyEvent.KEYCODE_NUMPAD_9 -> '9'
                        else -> null
                    }
                    if (digit != null) {
                        if (isInputBlocked) return@onPreviewKeyEvent true
                        if (pin.length < 4) {
                            localError = null
                            val next = pin + digit
                            pin = next
                            if (next.length == 4) {
                                submitPin(next)
                            }
                            return@onPreviewKeyEvent true
                        }
                        return@onPreviewKeyEvent true
                    } else if (event.nativeKeyEvent.keyCode == KeyEvent.KEYCODE_DEL) {
                        if (isInputBlocked) return@onPreviewKeyEvent true
                        if (pin.isNotEmpty()) {
                            pin = pin.dropLast(1)
                            localError = null
                            return@onPreviewKeyEvent true
                        }
                        return@onPreviewKeyEvent false
                    }
                    false
                },
            contentAlignment = Alignment.Center,
        ) {
            Column(
                modifier = Modifier
                    .width(420.dp)
                    .padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = title,
                    style = TvType.Title.copy(fontSize = 24.sp, fontWeight = FontWeight.Bold),
                    color = TvGlass.TextPrimary,
                    textAlign = TextAlign.Center,
                )

                Spacer(modifier = Modifier.height(8.dp))

                Text(
                    text = message,
                    style = TvType.Callout,
                    color = TvGlass.TextSecondary,
                    textAlign = TextAlign.Center,
                )

                Spacer(modifier = Modifier.height(24.dp))

                Row(
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    repeat(4) { index ->
                        val filled = index < pin.length
                        Box(
                            modifier = Modifier
                                .size(width = 54.dp, height = 62.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(
                                    if (filled) Color.White.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.08f)
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = if (filled) "●" else "",
                                style = TvType.Title.copy(fontSize = 22.sp),
                                color = TvGlass.TextPrimary,
                            )
                        }
                    }
                }

                val displayError = when {
                    throttleText != null -> {
                        val base = localError
                            ?.removeSuffix(".")
                            ?.replace(Regex("\\.?\\s*Try again\\.?$", RegexOption.IGNORE_CASE), "")
                            ?.trim()
                        if (!base.isNullOrBlank()) "$base. $throttleText" else throttleText
                    }
                    !localError.isNullOrBlank() -> localError
                    else -> null
                }

                if (!displayError.isNullOrBlank()) {
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = displayError,
                        style = TvType.Caption.copy(fontWeight = FontWeight.SemiBold),
                        color = TvGlass.Destructive,
                        textAlign = TextAlign.Center,
                    )
                }

                Spacer(modifier = Modifier.height(28.dp))

                val keys = listOf(
                    listOf("1", "2", "3"),
                    listOf("4", "5", "6"),
                    listOf("7", "8", "9"),
                    listOf("C", "0", "⌫"),
                )

                Column(
                    modifier = Modifier.graphicsLayer { alpha = keypadAlpha },
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    keys.forEachIndexed { rowIndex, row ->
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            row.forEach { label ->
                                val interaction = remember { MutableInteractionSource() }
                                val focused by interaction.collectIsFocusedAsState()

                                Box(
                                    modifier = Modifier
                                        .size(width = 68.dp, height = 44.dp)
                                        .tvLift(
                                            interaction,
                                            RoundedCornerShape(10.dp),
                                            focusedScale = if (isInputBlocked) 1f else 1.1f,
                                            elevation = if (isInputBlocked) 0.dp else 8.dp,
                                        )
                                        .tvPlatter(
                                            interaction,
                                            resting = TvGlass.Fill,
                                            focused = if (isInputBlocked) TvGlass.Fill else TvGlass.Platter,
                                        )
                                        .tvClick(interaction, enabled = !isInputBlocked) {
                                            if (isInputBlocked) return@tvClick
                                            when (label) {
                                                "C" -> {
                                                    pin = ""
                                                    localError = null
                                                }
                                                "⌫" -> {
                                                    if (pin.isNotEmpty()) {
                                                        pin = pin.dropLast(1)
                                                        localError = null
                                                    }
                                                }
                                                else -> {
                                                    if (pin.length < 4) {
                                                        localError = null
                                                        val next = pin + label
                                                        pin = next
                                                        if (next.length == 4) {
                                                            submitPin(next)
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                        .then(
                                            if (rowIndex == 0 && label == "1") {
                                                Modifier
                                                    .focusRequester(firstKeyFocusRequester)
                                                    .tvInitialFocus()
                                            } else Modifier
                                        ),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        text = label,
                                        style = TvType.Body.copy(fontWeight = FontWeight.Bold, fontSize = 16.sp),
                                        color = if (isInputBlocked) TvGlass.TextSecondary.copy(alpha = 0.5f)
                                                else if (focused) TvGlass.OnPlatter else TvGlass.TextPrimary,
                                    )
                                }
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(24.dp))

                TvButton(
                    text = dismissLabel,
                    onClick = onDismiss,
                    modifier = Modifier.focusRequester(cancelFocusRequester),
                )
            }
        }
    }
}

@Composable
fun TvDiscordDialog(onDismiss: () -> Unit) {
    val enabled by AppSettings.discordRpcEnabled.collectAsState()
    val savedToken by AppSettings.discordToken.collectAsState()
    var token by remember { mutableStateOf(savedToken) }

    TvDialog(
        title = "Discord",
        message = "Show what you're listening to in your Discord status.",
        onDismissRequest = onDismiss,
    ) {
        TvTextField(
            value = token,
            onValueChange = { token = it },
            placeholder = "Discord Token",
            modifier = Modifier.tvInitialFocus(),
        )
        Spacer(modifier = Modifier.height(16.dp))
        TvDialogButton(
            text = if (enabled) "Turn Off" else "Turn On",
            enabled = enabled || token.isNotBlank(),
            onClick = {
                AppSettings.setDiscordToken(token)
                AppSettings.setDiscordRpcEnabled(!enabled)
                onDismiss()
            },
        )
        Spacer(modifier = Modifier.height(6.dp))
        TvDialogButton(text = "Cancel", onClick = onDismiss)
    }
}

@Composable
fun TvScrobbleDialog(onDismiss: () -> Unit) {
    val listenBrainzEnabled by AppSettings.listenBrainzEnabled.collectAsState()
    val listenBrainzToken by AppSettings.listenBrainzToken.collectAsState()

    TvDialog(
        title = "Scrobbling",
        message = "Connect these on the Shift phone app; the TV uses the same accounts.",
        onDismissRequest = onDismiss,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
            TvListRow(
                title = "ListenBrainz",
                value = if (listenBrainzEnabled && listenBrainzToken.isNotBlank()) "Connected" else "Not Connected",
                enabled = false,
                onClick = {},
            )
        }
        Spacer(modifier = Modifier.height(16.dp))
        TvDialogButton(text = "OK", onClick = onDismiss, initialFocus = true)
    }
}

@Composable
fun TvAboutDialog(onDismiss: () -> Unit) {
    TvDialog(title = "Shift", message = "Version ${BuildConfig.VERSION_NAME}", onDismissRequest = onDismiss) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState()),
            ) {
                TvAppMark(size = 56.dp, modifier = Modifier.padding(bottom = 14.dp))
                Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    TvListRow(title = "BitChord", value = "Kushagra Singh", enabled = false, onClick = {})
                    TvListRow(title = "TV App", value = "Nithyanantha", enabled = false, onClick = {})
                    TvListRow(title = "ReChord", value = "@dabestakoh", enabled = false, onClick = {})
                    TvListRow(title = "Shift", value = "@isaiahscape", enabled = false, onClick = {})
                }
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = "Free software under GNU GPL-3.0 (no warranty). Credits: Mochy Music, Auris, Cider. Not affiliated with YouTube or Google.",
                    style = TvType.Caption,
                    color = TvGlass.TextTertiary,
                    textAlign = TextAlign.Center,
                )
            }
            Spacer(modifier = Modifier.height(14.dp))
            TvDialogButton(text = "OK", onClick = onDismiss, initialFocus = true)
        }
    }
}

@Composable
fun TvRefreshRateDialog(onDismiss: () -> Unit) {
    val activity = androidx.compose.ui.platform.LocalContext.current as? android.app.Activity
    val capabilities by TvRefreshRateController.capabilities.collectAsState()
    val current by TvRefreshRateController.preference.collectAsState()

    TvDialog(
        title = "Refresh Rate",
        message = "Now ${capabilities.currentPhysicalWidth} × ${capabilities.currentPhysicalHeight} at " +
            String.format(java.util.Locale.US, "%.0f Hz", capabilities.actualRefreshRateHz),
        onDismissRequest = onDismiss,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
            TvRefreshRatePreference.entries.forEach { preference ->
                val supported = preference != TvRefreshRatePreference.SMOOTH_60 || capabilities.is60HzSupported
                TvListRow(
                    title = preference.label,
                    subtitle = preference.description,
                    trailingIcon = if (preference == current) Icons.Rounded.Check else null,
                    enabled = supported,
                    modifier = if (preference == current) Modifier.tvInitialFocus() else Modifier,
                    onClick = {
                        activity?.let { TvRefreshRateController.setPreference(it, preference) }
                        onDismiss()
                    },
                )
            }
        }
    }
}

@Composable
fun TvThemeDialog(onDismiss: () -> Unit) {
    val currentId by TvSettings.tvTheme.collectAsState()
    val current = AppThemeOption.fromId(currentId)

    TvDialog(title = "Appearance", onDismissRequest = onDismiss) {
        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
            AppThemeOption.entries.forEach { theme ->
                TvListRow(
                    title = theme.title,
                    subtitle = theme.description,
                    trailingIcon = if (theme == current) Icons.Rounded.Check else null,
                    modifier = if (theme == current) Modifier.tvInitialFocus() else Modifier,
                    onClick = {
                        TvSettings.setTvTheme(theme.id)
                        onDismiss()
                    },
                )
            }
        }
    }
}

/**
 * Which lyric databases the player may ask, and in what order. Select turns a
 * source on or off; Left and Right move the focused one up or down the list,
 * since a remote has no way to drag. The last source left on can't be turned off.
 */
@Composable
fun TvLyricsSourcesDialog(onDismiss: () -> Unit) {
    val selected by AppSettings.lyricsSources.collectAsState()
    val savedOrder by AppSettings.lyricsSourceOrder.collectAsState()
    val order = remember(savedOrder) { LyricsSource.ordered(savedOrder) }

    TvDialog(
        title = "Lyrics Sources",
        message = "Select to turn a source on or off. Press Left or Right to change its priority for equally suitable lyrics.",
        width = 512.dp,
        onDismissRequest = onDismiss,
    ) {
        LazyColumn(
            modifier = Modifier.heightIn(max = 304.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            itemsIndexed(order, key = { _, source -> source.name }) { index, source ->
                val checked = source in selected
                TvListRow(
                    title = source.label,
                    subtitle = source.detail,
                    value = "${index + 1}",
                    leadingIcon = if (checked) Icons.Rounded.Check else null,
                    modifier = Modifier
                        .tvInitialFocus(enabled = index == 0)
                        .onKeyEvent { event ->
                            if (event.type != KeyEventType.KeyDown) return@onKeyEvent false
                            val target = when (event.nativeKeyEvent.keyCode) {
                                KeyEvent.KEYCODE_DPAD_LEFT -> index - 1
                                KeyEvent.KEYCODE_DPAD_RIGHT -> index + 1
                                else -> return@onKeyEvent false
                            }
                            if (target in order.indices) {
                                AppSettings.setLyricsSourceOrder(
                                    order.toMutableList().apply { add(target, removeAt(index)) },
                                )
                            }
                            true
                        },
                    onClick = {
                        if (checked && selected.size <= 1) return@TvListRow
                        AppSettings.setLyricsSources(if (checked) selected - source else selected + source)
                    },
                )
            }
        }
        Spacer(modifier = Modifier.height(14.dp))
        TvDialogButton(text = "Reset to Default", onClick = AppSettings::resetLyricsSourceSettings)
        Spacer(modifier = Modifier.height(6.dp))
        TvDialogButton(text = "Done", onClick = onDismiss)
    }
}
