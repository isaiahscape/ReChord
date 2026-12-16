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

package com.music.bitchord.ui.player

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateValue
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.progressSemantics
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.max

/**
 * The player's spinner: material3 1.3.1's indeterminate circle, kept here
 * because later versions turn it differently. For Now Playing and what opens
 * from it; every other screen uses Material's own.
 */
@Composable
fun PlayerSpinner(
    modifier: Modifier = Modifier,
    color: Color,
    strokeWidth: Dp,
) {
    val stroke = with(LocalDensity.current) { Stroke(width = strokeWidth.toPx(), cap = StrokeCap.Square) }

    val transition = rememberInfiniteTransition(label = "playerSpinner")
    // Which of the five turns that make up a whole cycle this is.
    val currentRotation = transition.animateValue(
        0,
        ROTATIONS_PER_CYCLE,
        Int.VectorConverter,
        infiniteRepeatable(
            animation = tween(
                durationMillis = ROTATION_DURATION * ROTATIONS_PER_CYCLE,
                easing = LinearEasing,
            ),
        ),
        label = "turn",
    )
    // How far forward (degrees) the base point should be from the start point
    val baseRotation = transition.animateFloat(
        0f,
        BASE_ROTATION_ANGLE,
        infiniteRepeatable(animation = tween(durationMillis = ROTATION_DURATION, easing = LinearEasing)),
        label = "base",
    )
    // How far forward (degrees) both the head and tail should be from the base point
    val endAngle = transition.animateFloat(
        0f,
        JUMP_ROTATION_ANGLE,
        infiniteRepeatable(
            animation = keyframes {
                durationMillis = HEAD_AND_TAIL_DURATION + HEAD_AND_TAIL_DURATION
                0f at 0 using CircularEasing
                JUMP_ROTATION_ANGLE at HEAD_AND_TAIL_DURATION
            },
        ),
        label = "head",
    )
    val startAngle = transition.animateFloat(
        0f,
        JUMP_ROTATION_ANGLE,
        infiniteRepeatable(
            animation = keyframes {
                durationMillis = HEAD_AND_TAIL_DURATION + HEAD_AND_TAIL_DURATION
                0f at HEAD_AND_TAIL_DURATION using CircularEasing
                JUMP_ROTATION_ANGLE at durationMillis
            },
        ),
        label = "tail",
    )
    Canvas(modifier.progressSemantics().size(INDICATOR_DIAMETER)) {
        val currentRotationAngleOffset = (currentRotation.value * ROTATION_ANGLE_OFFSET) % 360f
        // How long a line to draw using the start angle as a reference point
        val sweep = abs(endAngle.value - startAngle.value)
        // Offset by the constant offset and the per rotation offset
        val offset = START_ANGLE_OFFSET + currentRotationAngleOffset + baseRotation.value
        // A cap reaches half the stroke behind the start, so the arc is moved up by that.
        val capOffset = (180.0 / PI).toFloat() * (strokeWidth / (INDICATOR_DIAMETER / 2)) / 2f
        val inset = stroke.width / 2
        val arcDimen = size.width - 2 * inset
        drawArc(
            color = color,
            startAngle = startAngle.value + offset + capOffset,
            // Never nothing, so the caps are there when head and tail meet.
            sweepAngle = max(sweep, 0.1f),
            useCenter = false,
            topLeft = Offset(inset, inset),
            size = Size(arcDimen, arcDimen),
            style = stroke,
        )
    }
}

private val INDICATOR_DIAMETER = 40.dp
private const val ROTATIONS_PER_CYCLE = 5
private const val ROTATION_DURATION = 1332
private const val START_ANGLE_OFFSET = -90f
private const val BASE_ROTATION_ANGLE = 286f
private const val JUMP_ROTATION_ANGLE = 290f
private const val ROTATION_ANGLE_OFFSET = (BASE_ROTATION_ANGLE + JUMP_ROTATION_ANGLE) % 360f
private const val HEAD_AND_TAIL_DURATION = (ROTATION_DURATION * 0.5).toInt()
private val CircularEasing = CubicBezierEasing(0.4f, 0f, 0.2f, 1f)
