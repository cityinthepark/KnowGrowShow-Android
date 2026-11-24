package com.stoneofhope.stoneofhope.ui.effects

import android.os.SystemClock
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.EaseInOut
import androidx.compose.animation.core.EaseOut
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.IntSize
import com.stoneofhope.stoneofhope.data.tag.PresetTag
import com.stoneofhope.stoneofhope.ui.theme.AppTheme
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/*
 * The "Trash" and "Milestone" tag effects (iOS `TrashTagAnimation.swift`). Purely visual, like Transform:
 *  - Trash: the note's card lifts off, crumples into a paper ball, is tossed into the tag chip, and the chip shakes.
 *  - Milestone: the chip swells, a firework bursts from it, and it settles back.
 * The chip animates itself ([presetChip]); the card, ball, sparks and rings are drawn by [PresetEffectOverlay]
 * above the whole app, where touches pass through. Geometry is in px, constants in dp (iOS points).
 */

enum class PresetHaptic { Light, Medium, Heavy }

/** The arithmetic of the two effects (seconds, dp), apart from drawing so it can be tested. */
object PresetEffectMath {
    const val LIFT = 0.4f
    const val CRUMPLE = 0.65f
    const val TOSS = 0.85f
    const val CRUMPLE_END = LIFT + CRUMPLE
    const val LAND = CRUMPLE_END + TOSS
    const val TRASH_RING = 0.5f
    const val TRASH_LIFETIME = LAND + TRASH_RING

    /** Milestone: the chip swells for 0.7 s, then the burst goes off. */
    const val MILESTONE_BURST_AT = 0.7f
    const val MILESTONE_RING = 1.0f
    const val SPARK_LIFETIME_MAX = 2.8f
    const val MILESTONE_LIFETIME = MILESTONE_BURST_AT + SPARK_LIFETIME_MAX + 0.2f

    const val BALL_START = 84f
    const val BALL_END = 28f
    const val ARC_HEIGHT = 200f

    class CardPose(val scaleX: Float, val scaleY: Float, val rotation: Float, val translateY: Float, val alpha: Float, val shadow: Float)

    private fun lerp(a: Float, b: Float, p: Float) = a + (b - a) * p

    /** The note card's pose [t] seconds in, or null once it has become the ball. */
    fun card(t: Float): CardPose? {
        if (t < 0f || t >= CRUMPLE_END) return null
        if (t < LIFT) {
            val x = t / LIFT
            val p = 1f - (1f - x) * (1f - x) * (1f - x)
            return CardPose(1f + 0.12f * p, 1f + 0.12f * p, -0.05f * p, -24f * p, 1f, 0.35f * p)
        }
        val u = (t - LIFT) / CRUMPLE
        // iOS keyframes: (time, scaleX, scaleY, rotation, alpha, lift)
        val k = arrayOf(
            floatArrayOf(0f, 1.12f, 1.12f, -0.05f, 1f, -24f),
            floatArrayOf(0.3f, 0.75f, 0.95f, 0.35f, 1f, 0f),
            floatArrayOf(0.55f, 0.5f, 0.4f, -0.5f, 0.6f, 0f),
            floatArrayOf(1f, 0.15f, 0.15f, 1.2f, 0f, 0f),
        )
        val i = (1 until k.size).first { u <= k[it][0] || it == k.size - 1 }
        val a = k[i - 1]
        val b = k[i]
        val p = ((u - a[0]) / (b[0] - a[0])).coerceIn(0f, 1f)
        return CardPose(
            lerp(a[1], b[1], p), lerp(a[2], b[2], p), lerp(a[3], b[3], p), lerp(a[5], b[5], p), lerp(a[4], b[4], p),
            shadow = 0.35f * (1f - (u / 0.3f).coerceIn(0f, 1f)),
        )
    }

    /** The paper ball while the card crumples: it appears over the second half. Returns (alpha, scale). */
    fun ballWhileCrumpling(t: Float): Pair<Float, Float>? {
        if (t < LIFT || t >= CRUMPLE_END) return null
        val u = (t - LIFT) / CRUMPLE
        if (u < 0.5f) return null
        val q = (u - 0.5f) / 0.5f
        return q to (0.3f + 0.7f * q)
    }

    /** iOS `easeIn` of the toss: it starts slowly and speeds up. */
    fun easeIn(p: Float) = p * p

    /** The ball's spot [p] (0…1, before easing) of the way along its arc from [start] to [target], in dp. */
    fun tossAt(start: Pt, target: Pt, p: Float): Pt {
        val e = easeIn(p.coerceIn(0f, 1f))
        val cx = (start.x + target.x) / 2
        val cy = min(start.y, target.y) - ARC_HEIGHT
        val m = 1f - e
        return Pt(m * m * start.x + 2 * m * e * cx + e * e * target.x, m * m * start.y + 2 * m * e * cy + e * e * target.y)
    }

    fun ballSize(p: Float) = lerp(BALL_START, BALL_END, easeIn(p.coerceIn(0f, 1f)))

    class Spark(val dx: Float, val dy: Float, val life: Float, val size: Float, val color: Long)

    private val SPARK_COLORS = longArrayOf(0xFFFF9500, 0xFFFFCC00, 0xFFFF3B30, 0xFFFF2D55, 0xFFFFFFFF)

    /** iOS `Fireworks.burst`: five colours, six sparks each, thrown out all round. */
    fun sparks(random: Random): List<Spark> = SPARK_COLORS.flatMap { color ->
        List(6) {
            val angle = random.nextFloat() * 2f * PI.toFloat()
            val speed = 170f + (random.nextFloat() * 2f - 1f) * 90f
            Spark(
                dx = cos(angle) * speed, dy = sin(angle) * speed,
                life = 2.2f + (random.nextFloat() * 2f - 1f) * 0.6f,
                size = 24f * (0.28f + (random.nextFloat() * 2f - 1f) * 0.12f),
                color = color,
            )
        }
    }

    /** A spark's centre [age] seconds after launch (gravity 70 dp/s²), its diameter and its opacity. */
    fun sparkAt(s: Spark, age: Float): Triple<Pt, Float, Float> {
        val size = (s.size - 24f * 0.08f * age).coerceAtLeast(0f)
        val alpha = (1f - 0.45f * age).coerceIn(0f, 1f) * (if (age > s.life) 0f else 1f)
        return Triple(Pt(s.dx * age, s.dy * age + 35f * age * age), size, alpha)
    }
}

/** What one effect run needs to draw, planned when it starts (px, relative to the overlay). */
internal class PresetFlight(
    val kind: PresetTag,
    val startedAt: Long,
    val duration: Float,
    val row: Rect?,
    val layer: GraphicsLayer?,
    val chipCenter: Offset,
    val sparks: List<PresetEffectMath.Spark>,
)

@Stable
class PresetEffectController(
    private val scope: CoroutineScope,
    private val reduceMotion: () -> Boolean,
    private val haptic: (PresetHaptic) -> Unit = {},
) {
    /** The note whose card is in flight: its row draws nothing while the snapshot stands in for it. */
    var hiddenRow by mutableStateOf<String?>(null)
        private set

    /** The chip that is swelling or shaking, as "noteId-kind". */
    var activeChip by mutableStateOf<String?>(null)
        private set

    val chipScale = Animatable(1f)
    val chipAngle = Animatable(0f)

    internal var flight by mutableStateOf<PresetFlight?>(null)
        private set

    internal var overlayOrigin = Offset.Zero
    internal var overlaySize = IntSize.Zero
    internal var density = 1f

    private class RowEntry(val layer: GraphicsLayer, var bounds: Rect)

    private val rows = HashMap<String, RowEntry>()
    private val chips = HashMap<String, Rect>()
    private var running = false

    internal fun registerRow(id: String, layer: GraphicsLayer, bounds: Rect) {
        rows[id] = RowEntry(layer, bounds)
    }

    internal fun unregisterRow(id: String, layer: GraphicsLayer) {
        if (rows[id]?.layer === layer) rows.remove(id)
    }

    internal fun registerChip(key: String, bounds: Rect) {
        chips[key] = bounds
    }

    internal fun unregisterChip(key: String) {
        chips.remove(key)
    }

    internal fun chipKey(id: String, kind: PresetTag) = "$id-${kind.name}"

    /** Plays [kind]'s effect for note [id] (a tap on its chip, or just after adding the tag). */
    fun play(id: String, kind: PresetTag) {
        if (kind == PresetTag.Transform || running || reduceMotion()) return
        if (overlaySize == IntSize.Zero) return
        val chip = chips[chipKey(id, kind)] ?: return
        val window = Rect(overlayOrigin, Size(overlaySize.width.toFloat(), overlaySize.height.toFloat()))
        if (!chip.overlaps(window)) return
        running = true
        scope.launch { run(id, kind, chip) }
    }

    /** Like Transform, iOS waits 0.35 s after the tag sheet is gone so the note is in view. */
    fun playAfterSheet(id: String, kind: PresetTag) {
        scope.launch {
            delay(TransformTiming.AFTER_SHEET_MILLIS)
            play(id, kind)
        }
    }

    private fun Rect.local() = translate(-overlayOrigin)

    private suspend fun run(id: String, kind: PresetTag, chip: Rect) {
        val key = chipKey(id, kind)
        try {
            val center = chip.center.minus(overlayOrigin)
            when (kind) {
                PresetTag.Trash -> trash(id, key, chip, center)
                PresetTag.Milestone -> milestone(key, center)
                PresetTag.Transform -> Unit
            }
        } finally {
            withContext(NonCancellable) {
                chipScale.snapTo(1f); chipAngle.snapTo(0f)
            }
            hiddenRow = null
            activeChip = null
            flight = null
            running = false
        }
    }

    private suspend fun trash(id: String, key: String, chip: Rect, chipCenter: Offset) {
        val window = Rect(overlayOrigin, Size(overlaySize.width.toFloat(), overlaySize.height.toFloat()))
        val entry = rows[id]?.takeIf { it.bounds.height > 20f * density }
        val source: Rect = (entry?.bounds?.inflate(10f * density, 8f * density)
            ?: Rect(window.left + 16f * density, chip.top - 12f * density, window.right - 16f * density, chip.top - 12f * density + 140f * density))
            .intersectOrNull(window) ?: return
        val capped = if (source.height > 520f * density) Rect(source.left, source.top, source.right, source.top + 520f * density) else source
        if (capped.width < 40f * density || capped.height < 20f * density) return

        flight = PresetFlight(PresetTag.Trash, SystemClock.uptimeMillis(), PresetEffectMath.TRASH_LIFETIME, capped.local(), entry?.layer, chipCenter, emptyList())
        if (entry != null) hiddenRow = id
        haptic(PresetHaptic.Light)
        delay((PresetEffectMath.CRUMPLE_END * 1000).toLong())
        hiddenRow = null
        delay((PresetEffectMath.TOSS * 1000).toLong())
        // The ball lands: the chip jumps and shakes.
        activeChip = key
        haptic(PresetHaptic.Heavy)
        coroutineScope {
            launch { chipScale.animateTo(1.6f, spring(dampingRatio = 0.35f, stiffness = 1200f)) }
            launch {
                for (angle in floatArrayOf(-22f, 20f, -16f, 12f, -8f, 4f, 0f)) {
                    chipAngle.animateTo(angle, tween(70, easing = EaseInOut))
                }
                chipScale.animateTo(1f, spring(dampingRatio = 0.5f, stiffness = 330f))
            }
        }
        delay((PresetEffectMath.TRASH_RING * 1000).toLong())
    }

    private suspend fun milestone(key: String, chipCenter: Offset) {
        activeChip = key
        haptic(PresetHaptic.Medium)
        chipScale.animateTo(1.7f, tween(600, easing = EaseOut))
        delay(100)
        flight = PresetFlight(
            PresetTag.Milestone, SystemClock.uptimeMillis(), PresetEffectMath.MILESTONE_LIFETIME - PresetEffectMath.MILESTONE_BURST_AT, null, null,
            chipCenter, PresetEffectMath.sparks(Random(SystemClock.uptimeMillis())),
        )
        haptic(PresetHaptic.Heavy)
        delay(900)
        chipScale.animateTo(1f, tween(800, easing = EaseInOut))
        // Let the last sparks fall away.
        delay(1_400)
    }

    internal fun finish(done: PresetFlight) {
        if (flight === done) flight = null
    }
}

val LocalPresetEffects = compositionLocalOf<PresetEffectController?> { null }

/** Marks this view as the note's card: the Trash effect snapshots it, and hides it while the snapshot is in flight. */
@Composable
fun Modifier.presetRow(noteId: String?): Modifier {
    val fx = LocalPresetEffects.current ?: return this
    if (noteId == null) return this
    val layer = rememberGraphicsLayer()
    DisposableEffect(noteId, layer) { onDispose { fx.unregisterRow(noteId, layer) } }
    return this
        .onGloballyPositioned { fx.registerRow(noteId, layer, it.boundsInWindow()) }
        .drawWithContent {
            layer.record { this@drawWithContent.drawContent() }
            if (fx.hiddenRow != noteId) drawLayer(layer)
        }
}

/** A Trash or Milestone chip: it swells or shakes with its effect, and a tap plays the effect again (iOS: preset chips are buttons). */
@Composable
fun Modifier.presetChip(ownerId: String?, kind: PresetTag): Modifier {
    val fx = LocalPresetEffects.current ?: return this
    if (ownerId == null) return this
    val key = fx.chipKey(ownerId, kind)
    DisposableEffect(key) { onDispose { fx.unregisterChip(key) } }
    return this
        .onGloballyPositioned { fx.registerChip(key, it.boundsInWindow()) }
        .graphicsLayer {
            if (fx.activeChip == key) {
                scaleX = fx.chipScale.value
                scaleY = fx.chipScale.value
                rotationZ = fx.chipAngle.value
                transformOrigin = TransformOrigin(0.5f, 1f)
            }
        }
        .clickable(role = Role.Button) { fx.play(ownerId, kind) }
}

/** Draws the card, ball, sparks and rings above everything; place it in the app's root box with the Transform overlay. */
@Composable
fun PresetEffectOverlay(fx: PresetEffectController) {
    val flight = fx.flight
    fx.density = LocalDensity.current.density
    val surface = AppTheme.colors.surface0
    val hairline = AppTheme.colors.neutral20
    Box(
        Modifier.fillMaxSize().onGloballyPositioned {
            fx.overlayOrigin = it.positionInWindow()
            fx.overlaySize = it.size
        },
    ) {
        if (flight != null) {
            var elapsed by remember(flight) { mutableStateOf(0f) }
            LaunchedEffect(flight) {
                while (true) {
                    androidx.compose.runtime.withFrameNanos { elapsed = (SystemClock.uptimeMillis() - flight.startedAt) / 1000f }
                    if (elapsed > flight.duration + 0.1f) break
                }
                fx.finish(flight)
            }
            val dp = fx.density
            Canvas(Modifier.fillMaxSize()) {
                when (flight.kind) {
                    PresetTag.Trash -> drawTrash(flight, elapsed, dp, surface, hairline)
                    PresetTag.Milestone -> drawMilestone(flight, elapsed, dp)
                    PresetTag.Transform -> Unit
                }
            }
        }
    }
}

private val Orange = Color(0xFFFF9500)

private fun DrawScope.drawTrash(f: PresetFlight, t: Float, dp: Float, surface: Color, hairline: Color) {
    val row = f.row ?: return
    val start = Pt(row.center.x / dp, row.center.y / dp)
    val target = Pt(f.chipCenter.x / dp, f.chipCenter.y / dp)

    PresetEffectMath.card(t)?.let { pose ->
        withTransform({
            translate(row.center.x, row.center.y + pose.translateY * dp)
            rotate(Math.toDegrees(pose.rotation.toDouble()).toFloat(), Offset.Zero)
            scale(pose.scaleX, pose.scaleY, Offset.Zero)
            translate(-row.width / 2f, -row.height / 2f)
        }) {
            val corner = CornerRadius(14f * dp)
            if (pose.shadow > 0f) {
                drawRoundRect(Color.Black.copy(alpha = 0.18f * pose.shadow), Offset(0f, 6f * dp), Size(row.width, row.height), corner)
            }
            drawRoundRect(surface.copy(alpha = pose.alpha), Offset.Zero, Size(row.width, row.height), corner)
            f.layer?.let { layer ->
                val clip = Path().apply { addRoundRect(androidx.compose.ui.geometry.RoundRect(0f, 0f, row.width, row.height, corner)) }
                clipPath(clip) {
                    // The snapshot is the row as it was drawn, so it may be a different size from the padded card.
                    val w = layer.size.width.toFloat().coerceAtLeast(1f)
                    val h = layer.size.height.toFloat().coerceAtLeast(1f)
                    withTransform({ translate((row.width - w) / 2f, (row.height - h) / 2f) }) {
                        drawContext.canvas.saveLayer(Rect(0f, 0f, w, h), androidx.compose.ui.graphics.Paint().apply { alpha = pose.alpha })
                        drawLayer(layer)
                        drawContext.canvas.restore()
                    }
                }
            } ?: drawRoundRect(hairline.copy(alpha = pose.alpha), Offset.Zero, Size(row.width, row.height), corner, style = Stroke(1f * dp))
        }
    }

    PresetEffectMath.ballWhileCrumpling(t)?.let { (alpha, scale) ->
        drawBall(Offset(row.center.x, row.center.y), PresetEffectMath.BALL_START * dp * scale, 0f, alpha, dp)
    }

    if (t >= PresetEffectMath.CRUMPLE_END && t < PresetEffectMath.LAND) {
        val p = (t - PresetEffectMath.CRUMPLE_END) / PresetEffectMath.TOSS
        val at = PresetEffectMath.tossAt(start, target, p)
        drawBall(Offset(at.x * dp, at.y * dp), PresetEffectMath.ballSize(p) * dp, p * 5f * PI.toFloat(), 1f, dp)
    }

    if (t >= PresetEffectMath.LAND) {
        val p = ((t - PresetEffectMath.LAND) / PresetEffectMath.TRASH_RING).coerceIn(0f, 1f)
        drawRing(f.chipCenter, p, 3.2f, dp)
    }
}

private fun DrawScope.drawMilestone(f: PresetFlight, t: Float, dp: Float) {
    val ringP = (t / PresetEffectMath.MILESTONE_RING).coerceIn(0f, 1f)
    if (t <= PresetEffectMath.MILESTONE_RING) drawRing(f.chipCenter, ringP, 4f, dp)
    f.sparks.forEach { s ->
        val (offset, size, alpha) = PresetEffectMath.sparkAt(s, t)
        if (alpha <= 0f || size <= 0f) return@forEach
        val c = Offset(f.chipCenter.x + offset.x * dp, f.chipCenter.y + offset.y * dp)
        // iOS draws them additively, which washes out to nothing on a light page; plain colour shows on both themes.
        drawCircle(Color(s.color).copy(alpha = alpha), radius = size / 2f * dp, center = c)
    }
}

/** An orange ring that grows to [maxScale] times its 30 dp size and fades as it does. */
private fun DrawScope.drawRing(center: Offset, p: Float, maxScale: Float, dp: Float) {
    val eased = 1f - (1f - p) * (1f - p)
    val scale = 1f + (maxScale - 1f) * eased
    drawCircle(Orange.copy(alpha = 1f - eased), radius = 15f * dp * scale, center = center, style = Stroke(3f * dp * scale))
}

/** A shaded gray-white sphere covered in fold lines, like a crumpled sheet of paper (iOS `crumpledBallImage`). */
private fun DrawScope.drawBall(center: Offset, diameter: Float, turn: Float, alpha: Float, dp: Float) {
    if (alpha <= 0f || diameter <= 0f) return
    val r = diameter / 2f
    withTransform({
        translate(center.x, center.y)
        rotate(Math.toDegrees(turn.toDouble()).toFloat(), Offset.Zero)
    }) {
        val circle = Path().apply { addOval(Rect(Offset(-r, -r), Size(diameter, diameter))) }
        clipPath(circle) {
            drawCircle(
                Brush.radialGradient(
                    0f to Color.White.copy(alpha = alpha),
                    1f to Color(0xFFC7C7C7).copy(alpha = alpha),
                    center = Offset(-r * 0.3f, -r * 0.4f), radius = diameter * 0.6f,
                ),
                radius = r, center = Offset.Zero,
            )
            // Deterministic pseudo-random fold lines, as iOS draws them.
            var seed = 42uL
            fun rnd(): Float {
                seed = seed * 6364136223846793005uL + 1442695040888963407uL
                return ((seed shr 33) % 1000uL).toFloat() / 1000f
            }
            repeat(16) { i ->
                val dark = i % 2 == 0
                var x = (rnd() - 0.5f) * diameter
                var y = (rnd() - 0.5f) * diameter
                val path = Path().apply { moveTo(x, y) }
                repeat(3) {
                    x = (x + (rnd() - 0.5f) * diameter * 0.6f).coerceIn(-r, r)
                    y = (y + (rnd() - 0.5f) * diameter * 0.6f).coerceIn(-r, r)
                    path.lineTo(x, y)
                }
                val color = if (dark) Color(0xFF737373).copy(alpha = 0.45f * alpha) else Color.White.copy(alpha = 0.8f * alpha)
                drawPath(path, color, style = Stroke((if (dark) 1.2f else 1.6f) * dp * (diameter / (84f * dp)).coerceIn(0.5f, 1.2f)))
            }
        }
        drawCircle(Color(0xFF666666).copy(alpha = 0.6f * alpha), radius = r, center = Offset.Zero, style = Stroke(1.5f * dp))
    }
}

private fun Rect.inflate(dx: Float, dy: Float) = Rect(left - dx, top - dy, right + dx, bottom + dy)

private fun Rect.intersectOrNull(other: Rect): Rect? = intersect(other).takeIf { it.width > 0f && it.height > 0f }
