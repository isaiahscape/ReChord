/*
 * Copyright 2023 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.music.bitchord.ui.player.sheet

import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Stable
import androidx.compose.runtime.saveable.Saver
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp

/** Where the player sheet can stand. */
enum class PlayerSheetValue { Hidden, Expanded }

/**
 * State of [PlayerSheet]: material3 1.3.1's `SheetState`, without the half-open
 * position the player never had. See [PlayerSheet] for why it is kept.
 *
 * @param confirmValueChange asked before the sheet comes to rest anywhere new;
 * false sends it back to where it was.
 */
@Stable
class PlayerSheetState(
    density: Density,
    initialValue: PlayerSheetValue = PlayerSheetValue.Hidden,
    confirmValueChange: (PlayerSheetValue) -> Boolean = { true },
) {
    val currentValue: PlayerSheetValue
        get() = draggable.currentValue

    val targetValue: PlayerSheetValue
        get() = draggable.targetValue

    val isVisible: Boolean
        get() = draggable.currentValue != PlayerSheetValue.Hidden

    internal val hasExpandedState: Boolean
        get() = draggable.anchors.hasAnchorFor(PlayerSheetValue.Expanded)

    /** The sheet's offset in pixels. Throws until it has been laid out once. */
    fun requireOffset(): Float = draggable.requireOffset()

    suspend fun show() = animateTo(PlayerSheetValue.Expanded)

    suspend fun hide() = animateTo(PlayerSheetValue.Hidden)

    private suspend fun animateTo(value: PlayerSheetValue) =
        draggable.animateTo(value, draggable.lastVelocity)

    internal suspend fun settle(velocity: Float) = draggable.settle(velocity)

    internal val draggable = AnchoredDraggableState(
        initialValue = initialValue,
        animationSpec = SheetAnimationSpec,
        confirmValueChange = confirmValueChange,
        positionalThreshold = { with(density) { 56.dp.toPx() } },
        velocityThreshold = { with(density) { 125.dp.toPx() } },
    )

    companion object {
        fun saver(
            density: Density,
            confirmValueChange: (PlayerSheetValue) -> Boolean,
        ): Saver<PlayerSheetState, PlayerSheetValue> = Saver(
            save = { it.currentValue },
            restore = { PlayerSheetState(density, it, confirmValueChange) },
        )
    }
}

private val SheetAnimationSpec: AnimationSpec<Float> =
    tween(durationMillis = 300, easing = FastOutSlowInEasing)

/** Hands the sheet whatever a list inside it cannot use. */
internal fun playerSheetNestedScroll(
    state: PlayerSheetState,
    onFling: (velocity: Float) -> Unit,
): NestedScrollConnection = object : NestedScrollConnection {
    override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
        val delta = available.y
        return if (delta < 0 && source == NestedScrollSource.UserInput) {
            Offset(0f, state.draggable.dispatchRawDelta(delta))
        } else {
            Offset.Zero
        }
    }

    override fun onPostScroll(
        consumed: Offset,
        available: Offset,
        source: NestedScrollSource,
    ): Offset = if (source == NestedScrollSource.UserInput) {
        Offset(0f, state.draggable.dispatchRawDelta(available.y))
    } else {
        Offset.Zero
    }

    override suspend fun onPreFling(available: Velocity): Velocity {
        val toFling = available.y
        return if (toFling < 0 && state.requireOffset() > state.draggable.anchors.minAnchor()) {
            onFling(toFling)
            // Settling goes to the anchor on a tween, so all of it is taken.
            available
        } else {
            Velocity.Zero
        }
    }

    override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
        onFling(available.y)
        return available
    }
}
