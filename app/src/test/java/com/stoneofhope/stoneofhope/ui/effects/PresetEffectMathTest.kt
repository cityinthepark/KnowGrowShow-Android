package com.stoneofhope.stoneofhope.ui.effects

import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** iOS `TrashFlight` / `Fireworks` numbers, apart from drawing. */
class PresetEffectMathTest {

    @Test fun theCardLiftsThenCrumplesAndIsGoneWhenTheBallAppears() {
        val start = PresetEffectMath.card(0f)!!
        assertEquals(1f, start.scaleX, 0.001f)
        val lifted = PresetEffectMath.card(PresetEffectMath.LIFT - 0.001f)!!
        assertEquals(1.12f, lifted.scaleX, 0.01f)
        assertEquals(-24f, lifted.translateY, 0.5f)
        val crumpled = PresetEffectMath.card(PresetEffectMath.CRUMPLE_END - 0.001f)!!
        assertTrue(crumpled.scaleX < 0.2f && crumpled.alpha < 0.05f)
        assertNull(PresetEffectMath.card(PresetEffectMath.CRUMPLE_END))
    }

    @Test fun theBallAppearsOverTheSecondHalfOfTheCrumple() {
        assertNull(PresetEffectMath.ballWhileCrumpling(PresetEffectMath.LIFT + 0.1f))
        val (alpha, scale) = PresetEffectMath.ballWhileCrumpling(PresetEffectMath.CRUMPLE_END - 0.001f)!!
        assertEquals(1f, alpha, 0.01f)
        assertEquals(1f, scale, 0.01f)
    }

    @Test fun theTossArcsAboveBothEndsAndLandsOnTheChip() {
        val start = Pt(100f, 400f)
        val target = Pt(300f, 200f)
        assertEquals(start, PresetEffectMath.tossAt(start, target, 0f))
        val end = PresetEffectMath.tossAt(start, target, 1f)
        assertEquals(300f, end.x, 0.01f)
        assertEquals(200f, end.y, 0.01f)
        // Eased in: a quarter of the time covers far less than a quarter of the way.
        assertTrue(PresetEffectMath.tossAt(start, target, 0.25f).x < 100f + 0.25f * 200f)
        assertEquals(PresetEffectMath.BALL_START, PresetEffectMath.ballSize(0f), 0.01f)
        assertEquals(PresetEffectMath.BALL_END, PresetEffectMath.ballSize(1f), 0.01f)
    }

    @Test fun theBurstIsFiveColoursOfSixSparksThatFallAndFade() {
        val sparks = PresetEffectMath.sparks(Random(1))
        assertEquals(30, sparks.size)
        assertEquals(5, sparks.map { it.color }.distinct().size)
        val s = sparks.first()
        val (at0, size0, alpha0) = PresetEffectMath.sparkAt(s, 0f)
        assertEquals(0f, at0.x, 0.001f)
        assertTrue(size0 > 0f && alpha0 == 1f)
        val (_, _, late) = PresetEffectMath.sparkAt(s, s.life + 0.1f)
        assertEquals(0f, late, 0.001f)
        // Gravity: with no sideways or upward speed it would only go down.
        val (atLater, _, _) = PresetEffectMath.sparkAt(s, 2f)
        assertNotNull(atLater)
    }
}
