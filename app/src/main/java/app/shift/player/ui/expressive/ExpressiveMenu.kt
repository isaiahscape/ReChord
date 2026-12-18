package app.shift.player.ui.expressive

import android.content.Context
import android.provider.Settings
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.snap
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import app.shift.player.R
import app.shift.player.data.settings.AppSettings
import app.shift.player.ui.graphics.rememberCompactArtworkRequest
import app.shift.player.ui.haptics.Haptic
import app.shift.player.ui.haptics.rememberHaptics
import app.shift.player.ui.player.PlayerBackHandler
import app.shift.player.ui.theme.CoverColors
import app.shift.player.ui.theme.ExpressiveTheme
import app.shift.player.ui.theme.coverColors
import app.shift.player.ui.utils.containSheetGestures
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * The colours of the menu being drawn, for every row on it. A state, so that a
 * cover still being read recolours the rows without composing them again.
 */
private val LocalMenuColors = staticCompositionLocalOf<State<CoverColors>?> { null }

/**
 * Whether the menu says what it is about at its top. Not when it hangs under a
 * lifted row or card, which says it already.
 */
internal val LocalMenuHasHeader = staticCompositionLocalOf { false }

/**
 * Closes the whole menu, whatever page it is on: the ✕ at the end of a page's
 * header. Null where the menu has no way to close itself from inside.
 */
internal val LocalMenuDismiss = staticCompositionLocalOf<(() -> Unit)?> { null }

/** The menu's colours, or the app's own for a row drawn away from a menu. */
@Composable
internal fun menuColors(): State<CoverColors> {
    val scheme = MaterialTheme.colorScheme
    return LocalMenuColors.current ?: remember(scheme) { mutableStateOf(coverColors(scheme)) }
}

/**
 * A menu's springs, the same over a page and over the player, whose own theme
 * moves on fixed timings.
 */
internal val MenuMotion: MotionScheme = MotionScheme.expressive()

private val MenuPadding = 12.dp

/** The panel's corner runs parallel to the group's inside it. */
private val MenuPanelCorner = GroupOuter + MenuPadding
internal val MenuPanelShape: Shape = RoundedCornerShape(MenuPanelCorner)

private val MenuMaxWidth = 420.dp

/** A panel off a button never stands taller than this share of the window: a long menu scrolls. */
internal const val MENU_MAX_HEIGHT_FRACTION = 0.62f
private val MenuGutter = 16.dp
private val WIDE_WINDOW = 600.dp

/** Deep enough to lift a panel with no edge and no shadow off a busy page. */
private const val MENU_SCRIM = 0.45f

/** Whether motion is off, in the app or for the whole phone: then a menu fades and nothing moves. */
@Composable
internal fun rememberMenuStill(): Boolean {
    val context = LocalContext.current
    val reduceAnimation by AppSettings.reduceAnimation.collectAsStateWithLifecycle()
    val systemOff = remember(context) { animatorsOff(context) }
    return reduceAnimation || systemOff
}

private fun animatorsOff(context: Context): Boolean = runCatching {
    Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
}.getOrDefault(false)

/**
 * The slab a menu is drawn on, in the colours of what it is about, with the rows
 * of [content] scrolling inside it as one piece.
 *
 * Always in the app's own theme, over the player too: the song menu is the one
 * thing Now Playing opens that looks the same there as everywhere else.
 */
@Composable
internal fun MenuPanel(
    colors: @Composable () -> State<CoverColors>,
    header: Boolean,
    modifier: Modifier = Modifier,
    /** The caller cuts the slab to shape: it is then filled past its own edges, for the box it grows from. */
    cutByCaller: Boolean = false,
    /** On the rows alone, not the slab under them. */
    rowsModifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val dark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val still = rememberMenuStill()
    ExpressiveTheme(dark) {
        val painted = colors()
        CompositionLocalProvider(
            LocalMenuColors provides painted,
            LocalMenuHasHeader provides header,
        ) {
            Box(
                modifier
                    // Taps between rows land on the panel, not the scrim under it.
                    .pointerInput(Unit) {}
                    .then(if (cutByCaller) Modifier else Modifier.clip(MenuPanelShape))
                    .drawBehind {
                        if (cutByCaller) {
                            drawRect(painted.value.container, Offset(-FILL_REACH, -FILL_REACH), Size(FILL_REACH * 3, FILL_REACH * 3))
                        } else {
                            drawRect(painted.value.container)
                        }
                    },
                propagateMinConstraints = true,
            ) {
                Column(
                    rowsModifier
                        .verticalScroll(rememberScrollState())
                        // A page of the menu taking the place of its rows, or a
                        // row coming or going, rather than the panel jumping: the
                        // card's height springs to its new content. A page's own
                        // AnimatedContent snaps its size and leaves the motion here,
                        // so the two never pull against each other.
                        .animateContentSize(if (still) snap() else MenuMotion.defaultSpatialSpec())
                        .padding(MenuPadding),
                ) {
                    content()
                }
            }
        }
    }
}

/** Further than any window goes, so that a slab cut elsewhere is never short of fill. */
private const val FILL_REACH = 10_000f

/**
 * A menu hung off a button: every ⋮ and ⋯ in the app opens its menu this way. A
 * panel nearly as wide as the screen, resting at its bottom, that [anchor] itself
 * grows into and that shrinks back to it: see [MenuGrowth]. With no anchor it
 * grows from the middle of the bottom edge.
 *
 * Drawn in place, over whatever it is composed on top of: the player puts it
 * inside its own sheet. "Reduce animation", or the system's animators off, makes
 * it a short fade.
 *
 * [item] is non-null while the menu is wanted. The last one is kept so the panel
 * can play its way out after the caller has already let go of it.
 */
@Composable
internal fun <T : Any> ExpressiveMenuPopover(
    item: T?,
    anchor: Rect?,
    onDismiss: () -> Unit,
    colors: @Composable (T) -> State<CoverColors>,
    content: @Composable (T) -> Unit,
) {
    var last by remember { mutableStateOf<Pair<T, Rect?>?>(null) }
    val requested = item?.let { it to anchor }
    if (requested != null && requested.first != last?.first) {
        SideEffect { last = requested }
    }
    val shown = requested ?: last ?: return
    val (menuItem, menuAnchor) = shown
    val open = item != null
    val still = rememberMenuStill()

    val progress = remember { Animatable(0f).apply { updateBounds(lowerBound = 0f) } }
    val rows = remember { Animatable(0f) }
    val growth = remember { MenuGrowth() }
    LaunchedEffect(open) {
        if (open) {
            // The opening frame composes and measures every row. Grown from that
            // frame, a spring, which runs on the clock, would jump across it; so
            // the panel waits, unseen, until it is done. Not when it is coming
            // back from part-way out.
            if (progress.value == 0f) {
                withFrameNanos { }
                withFrameNanos { }
            }
            if (still) {
                rows.snapTo(1f)
                progress.animateTo(1f, tween(120, easing = LinearEasing))
            } else {
                launch { rows.animateTo(1f, tween(MENU_ROWS_IN_MS, MENU_ROWS_IN_DELAY_MS, LinearEasing)) }
                progress.animateTo(1f, MenuGrowthSpec)
            }
        } else {
            if (still) {
                progress.animateTo(0f, tween(100, easing = LinearEasing))
            } else {
                launch { rows.animateTo(0f, tween(MENU_ROWS_OUT_MS, easing = LinearEasing)) }
                progress.animateTo(0f, MenuGrowthSpec)
            }
            rows.snapTo(0f)
            last = null
        }
    }

    // Not a plain BackHandler: inside the player's sheet that loses to the
    // sheet's own dismiss, and back would take the player down under the menu.
    PlayerBackHandler(enabled = open, onBack = onDismiss)

    val insets = WindowInsets.safeDrawing
    var overlayOffset by remember { mutableStateOf(Offset.Zero) }
    Layout(
        modifier = Modifier
            .fillMaxSize()
            .onGloballyPositioned { overlayOffset = it.positionInWindow() }
            // Nothing under the menu moves while it is up: a drag the rows didn't
            // take would reach the player's sheet and pull it down.
            .containSheetGestures()
            // On its way out nothing on it answers: a second tap would run twice.
            .then(if (open) Modifier else Modifier.swallowTouches()),
        content = {
            Box(
                Modifier
                    .fillMaxSize()
                    .graphicsLayer { alpha = progress.value.coerceIn(0f, 1f) }
                    .background(Color.Black.copy(alpha = MENU_SCRIM))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        enabled = open,
                        onClick = onDismiss,
                    ),
            )
            CompositionLocalProvider(LocalMenuDismiss provides onDismiss) {
                MenuPanel(
                    colors = { colors(menuItem) },
                    header = true,
                    cutByCaller = true,
                    rowsModifier = Modifier.graphicsLayer {
                        alpha = rows.value
                        if (!still) {
                            val offset = growth.rowsOffset(progress.value)
                            translationX = offset.x
                            translationY = offset.y
                        }
                    },
                ) { content(menuItem) }
            }
        },
    ) { measurables, constraints ->
        val width = constraints.maxWidth
        val height = constraints.maxHeight
        val start = insets.getLeft(this, layoutDirection) + MenuGutter.roundToPx()
        val end = width - insets.getRight(this, layoutDirection) - MenuGutter.roundToPx()
        val top = insets.getTop(this) + 8.dp.roundToPx()
        val bottom = height - insets.getBottom(this) - 12.dp.roundToPx()

        val scrim = measurables[0].measure(Constraints.fixed(width, height))
        val panelWidth = (end - start).coerceIn(0, MenuMaxWidth.roundToPx())
        // Capped short of the whole window, as the recordings' menu card is: a
        // long menu scrolls inside it rather than reaching the status bar.
        val panelMaxHeight = minOf(bottom - top, (height * MENU_MAX_HEIGHT_FRACTION).roundToInt()).coerceAtLeast(0)
        val panel = measurables[1].measure(
            Constraints(minWidth = panelWidth, maxWidth = panelWidth, maxHeight = panelMaxHeight),
        )
        val anchorBounds = menuAnchor?.translate(-overlayOffset)
        val anchorCentre = anchorBounds?.center
        // Across the bottom of a phone; on a wide window, where the bottom may be
        // a long way off, over the button that opened it.
        val lowest = (bottom - panel.height).coerceAtLeast(top)
        val panelX = ((anchorCentre?.x ?: (width / 2f)) - panel.width / 2f).roundToInt()
            .coerceIn(start, (end - panel.width).coerceAtLeast(start))
        val panelY = if (anchorBounds != null && width > WIDE_WINDOW.roundToPx()) {
            anchorBounds.top.roundToInt().coerceIn(top, lowest)
        } else {
            lowest
        }
        growth.panel = Rect(
            Offset(panelX.toFloat(), panelY.toFloat()),
            Size(panel.width.toFloat(), panel.height.toFloat()),
        )
        growth.panelCorner = MenuPanelCorner.toPx()
        growth.button = anchorBounds ?: Rect(
            center = Offset(growth.panel.center.x, growth.panel.bottom - NO_ANCHOR_SIZE.toPx() / 2f),
            radius = NO_ANCHOR_SIZE.toPx() / 2f,
        )
        layout(width, height) {
            scrim.place(0, 0)
            panel.placeWithLayer(panelX, panelY) {
                val p = progress.value
                clip = true
                shape = growth.shape(if (still) 1f else p)
                alpha = if (still) p.coerceIn(0f, 1f) else menuBoxAlpha(p)
                // Not through a buffer: that is the panel's own size, and the box
                // starts outside it whenever the button does.
                compositingStrategy = CompositingStrategy.ModulateAlpha
            }
        }
    }
}

/** What a menu with no button grows from. */
private val NO_ANCHOR_SIZE = 48.dp

/** Takes every touch before whatever is inside can. */
internal fun Modifier.swallowTouches(): Modifier = pointerInput(Unit) {
    awaitPointerEventScope {
        while (true) {
            awaitPointerEvent(PointerEventPass.Initial)
                .changes.forEach { it.consume() }
        }
    }
}

/**
 * What the menu is about: its cover, its name and whose it is, with [trailing]
 * at the far end for what can be said about it in one glyph.
 */
@Composable
internal fun MenuHeader(
    artworkUrl: String?,
    subtitle: String,
    modifier: Modifier = Modifier,
    artworkShape: Shape = RoundedCornerShape(18.dp),
    trailing: @Composable () -> Unit = {},
    title: @Composable (CoverColors) -> Unit,
) {
    val colors = menuColors()
    val now = colors.value
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = 4.dp, end = 4.dp, top = 4.dp, bottom = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(HEADER_ART)
                .clip(artworkShape)
                .drawBehind { drawRect(colors.value.raised) },
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Rounded.MusicNote,
                contentDescription = null,
                tint = now.contentDim,
                modifier = Modifier.size(26.dp),
            )
            AsyncImage(
                model = rememberCompactArtworkRequest(artworkUrl, HEADER_ART_PX),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            title(now)
            if (subtitle.isNotBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = now.contentDim,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        trailing()
    }
}

private val HEADER_ART = 60.dp
private const val HEADER_ART_PX = 240

/** In the header: kept on this phone. Says so and does nothing. */
@Composable
internal fun MenuSavedMark() {
    val colors = menuColors()
    Box(Modifier.size(width = 36.dp, height = 48.dp), contentAlignment = Alignment.Center) {
        Icon(
            painter = rememberVectorPainter(Icons.Rounded.CheckCircle),
            tint = { colors.value.contentDim },
            contentDescription = stringResource(R.string.saved_to_downloads),
            modifier = Modifier.size(24.dp),
        )
    }
}

/** In the header: the rating, filled once given. */
@Composable
internal fun MenuStar(liked: Boolean, onToggle: () -> Unit) {
    val colors = menuColors()
    val haptics = rememberHaptics()
    val interaction = remember { MutableInteractionSource() }
    val label = stringResource(R.string.like)
    Box(
        modifier = Modifier
            .size(48.dp)
            .clip(pressShape(interaction, resting = 24.dp, pressed = 14.dp))
            .drawBehind { if (liked) drawRect(colors.value.pill) }
            .clickable(
                interactionSource = interaction,
                indication = ripple(),
                role = Role.Switch,
                onClick = {
                    haptics.play(Haptic.Select)
                    onToggle()
                },
            )
            .semantics {
                contentDescription = label
                toggleableState = ToggleableState(liked)
            },
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painter = rememberVectorPainter(if (liked) Icons.Rounded.Star else Icons.Rounded.StarBorder),
            tint = { if (liked) colors.value.onPill else colors.value.content },
            contentDescription = null,
            modifier = Modifier.size(26.dp),
        )
    }
}

/** Rows that belong together: large corners round the lot, thin gaps and small corners between them. */
@Composable
internal fun MenuGroup(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(GroupOuter)),
        verticalArrangement = Arrangement.spacedBy(GroupGap),
        content = content,
    )
}

/**
 * One line of a menu: the glyph in a fixed column so the labels line up whether
 * a row has one or not, the label with an optional quieter line under it, and an
 * optional [value] at the far end. Rounds off under a finger.
 */
@Composable
internal fun MenuRow(
    label: String,
    icon: ImageVector?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    description: String? = null,
    value: String? = null,
    /** For a row whose glyph says something is wrong. */
    iconTint: Color? = null,
    enabled: Boolean = true,
    minHeight: Dp = 58.dp,
) {
    val colors = menuColors()
    val interaction = remember { MutableInteractionSource() }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(pressShape(interaction, resting = GroupInner, pressed = 24.dp))
            .drawBehind { drawRect(colors.value.raised) }
            .clickable(
                interactionSource = interaction,
                indication = ripple(),
                enabled = enabled,
                role = Role.Button,
                onClick = onClick,
            )
            .heightIn(min = minHeight)
            .padding(horizontal = 18.dp, vertical = 10.dp)
            .alpha(if (enabled) 1f else 0.4f),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.width(24.dp), contentAlignment = Alignment.Center) {
            if (icon != null) {
                Icon(
                    painter = rememberVectorPainter(icon),
                    tint = { iconTint ?: colors.value.content },
                    contentDescription = null,
                    modifier = Modifier.size(24.dp),
                )
            }
        }
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text(
                text = label,
                color = { colors.value.content },
                style = MaterialTheme.typography.titleMedium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (description != null) {
                Text(
                    text = description,
                    color = { colors.value.contentDim },
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (value != null) {
            Spacer(Modifier.width(12.dp))
            Text(
                text = value,
                color = { colors.value.progress },
                style = MaterialTheme.typography.labelLarge,
                maxLines = 1,
            )
        }
    }
}

/** The top of a page inside a menu: the way back, what it is, a line about it, and ✕ to close the menu. */
@Composable
internal fun MenuPageHeader(
    title: String,
    subtitle: String?,
    onBack: () -> Unit,
    onClose: (() -> Unit)? = LocalMenuDismiss.current,
    trailing: @Composable () -> Unit = {},
) {
    val colors = menuColors()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 4.dp, end = 4.dp, top = 4.dp, bottom = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        MenuRoundButton(MenuIcons.Back, stringResource(R.string.back), onBack)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = title,
                color = { colors.value.content },
                style = MaterialTheme.typography.titleLargeEmphasized,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.semantics { heading() },
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    color = { colors.value.contentDim },
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        trailing()
        if (onClose != null) {
            Spacer(Modifier.width(8.dp))
            MenuRoundButton(MenuIcons.Close, stringResource(R.string.close), onClose)
        }
    }
}

/** A 48 dp round glyph button on a menu: back, close. */
@Composable
internal fun MenuRoundButton(icon: ImageVector, description: String, onClick: () -> Unit) {
    val colors = menuColors()
    val interaction = remember { MutableInteractionSource() }
    Box(
        modifier = Modifier
            .size(48.dp)
            .clip(pressShape(interaction, resting = 24.dp, pressed = 14.dp))
            .drawBehind { drawRect(colors.value.raised) }
            .clickable(
                interactionSource = interaction,
                indication = ripple(),
                role = Role.Button,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painter = rememberVectorPainter(icon),
            tint = { colors.value.content },
            contentDescription = description,
            modifier = Modifier.size(24.dp),
        )
    }
}

/**
 * One page of a menu taking the place of another, in the same card: the old
 * one gone in 90 ms, the new one in over 220 ms after a 90 ms wait. The card's
 * height is [MenuPanel]'s to spring, so the size here snaps. [growFrom] is where
 * on the card a page grows out of, as a fraction of its height: the row that
 * opened it. "Reduce animation" makes it a plain 120 ms fade.
 */
internal fun <S> AnimatedContentTransitionScope<S>.menuPageTransform(
    still: Boolean,
    growFrom: Float? = null,
    shrinkTo: Float? = null,
): ContentTransform {
    if (still) {
        return fadeIn(tween(120)) togetherWith fadeOut(tween(120)) using SizeTransform(clip = false) { _, _ -> snap() }
    }
    val enter = fadeIn(tween(MENU_PAGE_IN_MS, MENU_PAGE_OUT_MS)).let { fade ->
        if (growFrom == null) fade else fade + scaleIn(
            animationSpec = MenuMotion.defaultSpatialSpec(),
            initialScale = 0.6f,
            transformOrigin = TransformOrigin(0.5f, growFrom.coerceIn(0f, 1f)),
        )
    }
    val exit = fadeOut(tween(MENU_PAGE_OUT_MS)).let { fade ->
        if (shrinkTo == null) fade else fade + scaleOut(
            animationSpec = MenuMotion.defaultSpatialSpec(),
            targetScale = 0.6f,
            transformOrigin = TransformOrigin(0.5f, shrinkTo.coerceIn(0f, 1f)),
        )
    }
    return enter togetherWith exit using SizeTransform(clip = false) { _, _ -> snap() }
}

private const val MENU_PAGE_IN_MS = 220
private const val MENU_PAGE_OUT_MS = 90

/**
 * Material's morphing spinner, for a page whose content is still loading. Only
 * shows once loading has taken longer than 150 ms, so a quick local read never
 * flashes it.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun MenuLoading(modifier: Modifier = Modifier) {
    val colors = menuColors()
    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay(150)
        shown = true
    }
    Box(modifier.fillMaxWidth().heightIn(min = 96.dp), contentAlignment = Alignment.Center) {
        if (shown) LoadingIndicator(color = colors.value.progress)
    }
}

/** The small upper-case title over a group of a page's rows, like "PERFORMING ARTISTS". */
@Composable
internal fun MenuSectionLabel(text: String, modifier: Modifier = Modifier) {
    val colors = menuColors()
    Text(
        text = text.uppercase(java.util.Locale.getDefault()),
        color = { colors.value.contentDim },
        style = MaterialTheme.typography.labelMedium,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier
            .fillMaxWidth()
            .padding(start = 8.dp, end = 8.dp, top = 14.dp, bottom = 8.dp)
            .semantics { heading() },
    )
}

/**
 * A fact on an information page: its glyph in a 40 dp round well, the value,
 * and a small label naming what the value is. Credits-style.
 */
@Composable
internal fun MenuInfoRow(
    icon: ImageVector,
    value: String,
    label: String,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
) {
    val colors = menuColors()
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(GroupInner))
            .drawBehind { drawRect(colors.value.raised) }
            .then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier)
            .heightIn(min = 58.dp)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(40.dp)
                .clip(CircleShape)
                .drawBehind { drawRect(colors.value.container) },
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painter = rememberVectorPainter(icon),
                tint = { colors.value.content },
                contentDescription = null,
                modifier = Modifier.size(20.dp),
            )
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text(
                text = value,
                color = { colors.value.content },
                style = MaterialTheme.typography.titleMedium,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = label,
                color = { colors.value.contentDim },
                style = MaterialTheme.typography.bodySmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
