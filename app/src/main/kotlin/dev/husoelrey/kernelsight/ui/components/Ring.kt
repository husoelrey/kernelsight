package dev.husoelrey.kernelsight.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.progressSemantics
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.sin
import kotlinx.coroutines.delay

private const val WAVE_COUNT = 17
private const val WAVE_FRAME_MS = 45L
private const val WAVE_DEGREES_PER_SECOND = 6.7f
private const val WAVE_STEP_DEGREES = 2f
private val WaveStroke = 12.dp
private val WaveHeight = 5.5.dp
private val TrackStroke = 10.dp

/** Distance between the centres of the round ends of the wave and the track. */
private val RingGap = 21.dp

/** Clockwise from the top. The peaks touch [radius], so the wave stays inside the track's circle. */
private fun Path.setWave(center: Offset, radius: Float, height: Float, sweep: Float, phase: Float) {
    fun point(degrees: Float): Offset {
        val wave = cos(Math.toRadians((WAVE_COUNT * (degrees - phase)).toDouble())).toFloat()
        val r = radius - height + height * wave
        val a = Math.toRadians(degrees - 90.0)
        return Offset(center.x + r * cos(a).toFloat(), center.y + r * sin(a).toFloat())
    }

    rewind()
    val steps = ceil(sweep / WAVE_STEP_DEGREES).toInt().coerceAtLeast(1)
    var previous = point(0f)
    moveTo(previous.x, previous.y)
    for (i in 1..steps) {
        val next = point(sweep * i / steps)
        quadraticTo(previous.x, previous.y, (previous.x + next.x) / 2, (previous.y + next.y) / 2)
        previous = next
    }
    lineTo(previous.x, previous.y)
}

@Composable
fun WavyRing(
    progress: Float,
    active: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    val clamped = progress.coerceIn(0f, 1f)
    val animatedProgress by animateFloatAsState(
        targetValue = clamped,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = Spring.StiffnessLow
        ),
        label = "wavyRingProgress"
    )

    val waving = active && clamped > 0.005f
    val amplitude by animateFloatAsState(
        targetValue = if (waving) 1f else 0f,
        animationSpec = spring(stiffness = Spring.StiffnessLow),
        label = "wavyRingAmplitude"
    )
    val phase = remember { mutableFloatStateOf(0f) }
    LaunchedEffect(waving) {
        if (!waving || coroutineContext[MotionDurationScale]?.scaleFactor == 0f) return@LaunchedEffect
        // The wave crawls, so a full 120 Hz redraw is invisible to the eye but costs a whole CPU core.
        // Waiting for a frame also pauses it while the app is not on screen.
        val start = withFrameNanos { it }
        while (true) {
            delay(WAVE_FRAME_MS)
            withFrameNanos { now -> phase.floatValue = (now - start) / 1e9f * WAVE_DEGREES_PER_SECOND % 360f }
        }
    }

    val density = LocalDensity.current
    val cappedDensity = remember(density.density, density.fontScale) {
        Density(density = density.density, fontScale = density.fontScale.coerceAtMost(1.15f))
    }
    val waveColor = if (active) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)
    }
    val trackColor = MaterialTheme.colorScheme.surfaceContainerHighest
    val path = remember { Path() }

    Box(
        modifier = modifier.size(250.dp),
        contentAlignment = Alignment.Center
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .progressSemantics(clamped)
                .graphicsLayer()
        ) {
            val radius = (size.minDimension - WaveStroke.toPx()) / 2f
            val sweep = animatedProgress.coerceIn(0f, 1f) * 360f
            val fullGap = Math.toDegrees((RingGap.toPx() / radius).toDouble()).toFloat()
            val gap = fullGap.coerceAtMost(sweep)
            val trackSweep = 360f - sweep - 2 * gap
            if (trackSweep > 0f) {
                drawArc(
                    color = trackColor,
                    startAngle = -90f + sweep + gap,
                    sweepAngle = trackSweep,
                    useCenter = false,
                    topLeft = Offset(center.x - radius, center.y - radius),
                    size = Size(radius * 2, radius * 2),
                    style = Stroke(width = TrackStroke.toPx(), cap = StrokeCap.Round)
                )
            }
            if (sweep > 0f) {
                path.setWave(center, radius, WaveHeight.toPx() * amplitude, sweep, phase.floatValue)
                drawPath(path, waveColor, style = Stroke(WaveStroke.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
        }

        CompositionLocalProvider(LocalDensity provides cappedDensity) {
            Box(
                modifier = Modifier.padding(24.dp),
                contentAlignment = Alignment.Center,
                content = content
            )
        }
    }
}

@Composable
fun AnimatedNumber(
    text: String,
    style: TextStyle,
    modifier: Modifier = Modifier,
    color: Color = LocalContentColor.current
) {
    val fadeSpec = MaterialTheme.motionScheme.fastEffectsSpec<Float>()
    val slideSpec = MaterialTheme.motionScheme.fastSpatialSpec<IntOffset>()

    Row(
        modifier = modifier.semantics(mergeDescendants = true) {
            contentDescription = text
        },
        verticalAlignment = Alignment.CenterVertically
    ) {
        text.forEachIndexed { index, ch ->
            key(index) {
                AnimatedContent(
                    targetState = ch,
                    transitionSpec = {
                        val enter = slideInVertically(
                            animationSpec = slideSpec
                        ) { it / 2 } + fadeIn(
                            animationSpec = fadeSpec
                        )
                        val exit = slideOutVertically(
                            animationSpec = slideSpec
                        ) { -it / 2 } + fadeOut(
                            animationSpec = fadeSpec
                        )
                        enter togetherWith exit using SizeTransform(clip = false)
                    },
                    label = "animatedNumber_$index"
                ) { targetChar ->
                    Text(
                        text = targetChar.toString(),
                        style = style,
                        color = color,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }
        }
    }
}

@Composable
fun ShareBar(
    fraction: Float,
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.primary
) {
    val clamped = fraction.coerceIn(0f, 1f)
    val animated by animateFloatAsState(
        targetValue = clamped,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = Spring.StiffnessMediumLow
        ),
        label = "shareBar"
    )

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(8.dp)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.surfaceContainerHighest)
    ) {
        if (animated > 0f) {
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .fillMaxWidth(animated.coerceAtLeast(0.02f))
                    .clip(CircleShape)
                    .background(color)
            )
        }
    }
}
