package app.shift.player.ui.player

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.shift.player.data.model.QueueTier
import app.shift.player.data.model.ROW_ART_PX
import app.shift.player.data.model.Song
import app.shift.player.data.model.artworkAt
import app.shift.player.sharedui.resources.*
import app.shift.player.ui.graphics.rememberCompactArtworkRequest
import app.shift.player.ui.haptics.Haptic
import app.shift.player.ui.haptics.rememberHaptics
import app.shift.player.ui.icons.ShiftIcons
import coil3.compose.AsyncImage
import org.jetbrains.compose.resources.stringResource

/** The song after the playing one, and where it comes from. */
@Immutable
internal data class UpNext(val song: Song?, val tier: QueueTier? = null, val source: String? = null)

/** The list a song was started from, or its album; null when it has neither. */
internal fun queueSourceOf(song: Song?): String? =
    song?.playbackSource?.takeIf { it.isNotBlank() } ?: song?.albumName?.takeIf { it.isNotBlank() }

internal fun upNextOf(queue: List<Song>, currentIndex: Int): UpNext {
    val song = if (currentIndex < 0) null else queue.getOrNull(currentIndex + 1)
    return UpNext(song = song, tier = song?.queueTier, source = queueSourceOf(song))
}

/**
 * The next song at the start of the player's bottom row, which opens the queue.
 * Nothing is drawn behind it: the row lies on the player itself.
 */
@Composable
internal fun UpNextSlot(
    upNext: UpNext,
    coverOnly: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptics = rememberHaptics()
    val reduceAnimation by PlayerSettings.reduceAnimation.collectAsStateWithLifecycle()
    val heading = stringResource(Res.string.up_next)
    val spoken = upNext.song?.let { "$heading: ${it.title}, ${it.artist}" } ?: stringResource(Res.string.queue)
    val open = {
        haptics.play(Haptic.Expand)
        onClick()
    }
    Box(
        modifier = modifier
            .height(UP_NEXT_HEIGHT)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = open,
            )
            .clearAndSetSemantics {
                contentDescription = spoken
                role = Role.Button
                this.onClick {
                    open()
                    true
                }
            },
        contentAlignment = Alignment.CenterStart,
    ) {
        Crossfade(
            targetState = upNext,
            animationSpec = if (reduceAnimation) snap() else tween(durationMillis = 220),
            label = "upNext",
        ) { shown ->
            UpNextContent(shown, coverOnly)
        }
    }
}

@Composable
private fun UpNextContent(upNext: UpNext, coverOnly: Boolean) {
    val ink = LocalPlayerAccent.current
    val song = upNext.song
    // Two lines of enlarged text are taller than the row: the name is the one to keep.
    val twoLines = LocalDensity.current.fontScale <= TWO_LINE_FONT_SCALE
    Row(
        modifier = if (coverOnly) Modifier else Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(UP_NEXT_HEIGHT)
                .clip(RoundedCornerShape(12.dp))
                .background(ink.copy(alpha = 0.12f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = if (song == null) ShiftIcons.Queue else ShiftIcons.MusicNote,
                contentDescription = null,
                tint = ink.copy(alpha = 0.75f),
                modifier = Modifier.size(22.dp),
            )
            if (song != null) {
                AsyncImage(
                    model = rememberCompactArtworkRequest(
                        rememberRemoteArtworkUrl(song)?.artworkAt(ROW_ART_PX),
                        ROW_ART_PX,
                    ),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.matchParentSize(),
                )
            }
        }
        if (!coverOnly) {
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                if (song != null && twoLines) {
                    Text(
                        text = when {
                            upNext.tier == QueueTier.AUTOPLAY ->
                                stringResource(Res.string.next_from, stringResource(Res.string.autoplay))
                            upNext.tier == QueueTier.USER_QUEUE || upNext.source == null ->
                                stringResource(Res.string.next_in_queue)
                            else -> stringResource(Res.string.next_from, upNext.source)
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = ink.copy(alpha = 0.7f),
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Text(
                    text = song?.title ?: stringResource(Res.string.queue),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = ink,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

private val UP_NEXT_HEIGHT = 44.dp
private const val TWO_LINE_FONT_SCALE = 1.16f
