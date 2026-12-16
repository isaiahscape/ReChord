package com.music.bitchord.ui.expressive

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/** How much a tile stands out: the one to reach for first, or one of the rest. */
enum class TileTone { PRIMARY, SECONDARY, TERTIARY, PLAIN }

/** A doorway to somewhere else: a glyph, a name and what is behind it, as one piece of a group. */
@Composable
fun ExpressiveTile(
    icon: ImageVector,
    title: String,
    subtitle: String,
    corners: Corners,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tone: TileTone = TileTone.PLAIN,
    compact: Boolean = false,
) {
    val scheme = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val loud = tone == TileTone.PRIMARY
    val (badge, onBadge) = when (tone) {
        TileTone.PRIMARY -> scheme.primary to scheme.onPrimary
        TileTone.SECONDARY -> scheme.secondaryContainer to scheme.onSecondaryContainer
        TileTone.TERTIARY -> scheme.tertiaryContainer to scheme.onTertiaryContainer
        TileTone.PLAIN -> scheme.surfaceContainerHighest to scheme.onSurfaceVariant
    }
    val titleColor = if (loud) scheme.onPrimaryContainer else scheme.onSurface
    val detail: Color = if (loud) scheme.onPrimaryContainer.copy(alpha = 0.8f) else scheme.onSurfaceVariant
    Column(
        modifier = modifier
            .clip(pressShape(interaction, corners, pressed = 36.dp))
            .background(if (loud) scheme.primaryContainer else scheme.surfaceContainerHigh)
            .clickable(
                interactionSource = interaction,
                indication = ripple(),
                role = Role.Button,
                onClick = onClick,
            )
            .padding(
                horizontal = if (compact) 14.dp else 16.dp,
                vertical = if (compact) 12.dp else 16.dp,
            ),
    ) {
        Box(
            modifier = Modifier
                .size(if (compact) 36.dp else 42.dp)
                .clip(CircleShape)
                .background(badge),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = onBadge,
                modifier = Modifier.size(22.dp),
            )
        }
        Spacer(Modifier.height(if (compact) 10.dp else 14.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.titleMediumEmphasized,
            color = titleColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodySmall,
            color = detail,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
