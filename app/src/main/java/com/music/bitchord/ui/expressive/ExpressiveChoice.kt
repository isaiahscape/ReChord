package com.music.bitchord.ui.expressive

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import com.music.bitchord.ui.haptics.Haptic
import com.music.bitchord.ui.haptics.rememberHaptics

/**
 * One of a few, as joined buttons: the chosen one fills with the accent and
 * rounds off into a pill, and whichever is under a finger squares up. One under
 * the other where they would be too narrow for their names.
 */
@Composable
fun ExpressiveChoice(
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val stacked = maxWidth / options.size < NARROWEST * LocalDensity.current.fontScale
        if (stacked) {
            Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(GroupGap)) {
                options.forEachIndexed { index, option ->
                    Choice(
                        option = option,
                        selected = index == selectedIndex,
                        corners = gridCorners(index, options.size, columns = 1, outer = CHOICE_OUTER),
                        onSelect = { onSelect(index) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        } else {
            Row(
                modifier = Modifier
                    .height(IntrinsicSize.Min)
                    .selectableGroup(),
                horizontalArrangement = Arrangement.spacedBy(GroupGap),
            ) {
                options.forEachIndexed { index, option ->
                    Choice(
                        option = option,
                        selected = index == selectedIndex,
                        corners = rowCorners(index, options.size, outer = CHOICE_OUTER),
                        onSelect = { onSelect(index) },
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                    )
                }
            }
        }
    }
}

private val CHOICE_OUTER = 24.dp
private val NARROWEST = 88.dp

@Composable
private fun Choice(
    option: String,
    selected: Boolean,
    corners: Corners,
    onSelect: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptics = rememberHaptics()
    val scheme = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val round by animateFloatAsState(
        targetValue = if (selected) 1f else 0f,
        animationSpec = MaterialTheme.motionScheme.defaultSpatialSpec(),
        label = "choiceRound",
    )
    val fill by animateColorAsState(
        targetValue = if (selected) scheme.primary else scheme.surfaceContainerHighest,
        animationSpec = MaterialTheme.motionScheme.defaultEffectsSpec(),
        label = "choiceFill",
    )
    // An overshooting spring can pass zero, which is not a corner.
    val shown = round.coerceIn(0f, 1f)
    val shape = pressShape(
        interaction = interaction,
        resting = Corners(
            topStart = lerp(corners.topStart, CHOICE_OUTER, shown),
            topEnd = lerp(corners.topEnd, CHOICE_OUTER, shown),
            bottomEnd = lerp(corners.bottomEnd, CHOICE_OUTER, shown),
            bottomStart = lerp(corners.bottomStart, CHOICE_OUTER, shown),
        ),
        pressed = 6.dp,
    )
    Box(
        modifier = modifier
            .heightIn(min = 48.dp)
            .clip(shape)
            .background(fill)
            .selectable(
                selected = selected,
                interactionSource = interaction,
                indication = ripple(),
                role = Role.RadioButton,
                onClick = {
                    if (!selected) haptics.play(Haptic.Select)
                    onSelect()
                },
            )
            .padding(horizontal = 8.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = option,
            style = MaterialTheme.typography.labelLarge,
            color = if (selected) scheme.onPrimary else scheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
