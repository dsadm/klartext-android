package de.dsadm.klartext.stt.file

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.random.Random

class SegmentPlannerTest {
    // Small numbers keep the expectations readable: max 100, padding 5, merge gaps up to 20.
    private val planner = SegmentPlanner(maxSamples = 100, paddingSamples = 5, mergeGapSamples = 20)

    @Test
    fun `no speech gives no chunks`() {
        assertEquals(emptyList<SampleRange>(), planner.plan(emptyList(), totalSamples = 1_000))
    }

    @Test
    fun `a short interval is padded on both sides`() {
        assertEquals(listOf(SampleRange(45, 85)), planner.plan(listOf(SampleRange(50, 80)), 1_000))
    }

    @Test
    fun `padding stops at the start and end of the audio`() {
        assertEquals(listOf(SampleRange(0, 40)), planner.plan(listOf(SampleRange(2, 38)), totalSamples = 40))
    }

    @Test
    fun `intervals separated by a short pause become one chunk`() {
        val plan = planner.plan(listOf(SampleRange(100, 130), SampleRange(140, 170)), 1_000)
        assertEquals(listOf(SampleRange(95, 175)), plan)
    }

    @Test
    fun `intervals separated by a long pause stay apart`() {
        val plan = planner.plan(listOf(SampleRange(100, 130), SampleRange(300, 330)), 1_000)
        assertEquals(listOf(SampleRange(95, 135), SampleRange(295, 335)), plan)
    }

    @Test
    fun `merging stops before a chunk would get too long`() {
        val plan = planner.plan(listOf(SampleRange(100, 150), SampleRange(160, 210)), 1_000)
        assertEquals(2, plan.size)
        assertTrue(plan.all { it.length <= 100 })
    }

    @Test
    fun `padding never makes neighbouring chunks overlap`() {
        // Too long to merge, only 4 samples apart: each side gets half of the gap.
        val plan = planner.plan(listOf(SampleRange(100, 180), SampleRange(184, 260)), 1_000)
        assertEquals(listOf(SampleRange(95, 182), SampleRange(182, 265)), plan)
    }

    @Test
    fun `a long interval is split into even chunks that cover it without gaps`() {
        val plan = planner.plan(listOf(SampleRange(0, 450)), 1_000)
        assertTrue(plan.all { it.length <= 100 }, plan.toString())
        assertEquals(0, plan.first().start)
        for (i in 1 until plan.size) assertEquals(plan[i - 1].end, plan[i].start)
        assertTrue(plan.last().end >= 450)
        assertTrue(plan.maxOf { it.length } - plan.minOf { it.length } <= 10, plan.toString())
    }

    @Test
    fun `overlapping and unsorted intervals are combined`() {
        val plan = planner.plan(listOf(SampleRange(140, 170), SampleRange(100, 150)), 1_000)
        assertEquals(listOf(SampleRange(95, 175)), plan)
    }

    @Test
    fun `random speech always gives sorted, disjoint chunks within the limit that cover all speech`() {
        val random = Random(7)
        repeat(200) {
            val total = random.nextInt(1, 3_000)
            val speech = List(random.nextInt(0, 15)) {
                val start = random.nextInt(0, total)
                SampleRange(start, minOf(total, start + random.nextInt(1, 400)))
            }
            val plan = planner.plan(speech, total)
            assertTrue(plan.all { it.length in 1..100 && it.start >= 0 && it.end <= total }, plan.toString())
            for (i in 1 until plan.size) assertTrue(plan[i - 1].end <= plan[i].start, plan.toString())
            for (s in speech) for (x in s.start until s.end) {
                assertTrue(plan.any { x >= it.start && x < it.end }, "sample $x of $s not covered by $plan")
            }
        }
    }
}
