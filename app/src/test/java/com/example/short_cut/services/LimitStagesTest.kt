// 한도 단계 계산, 하드 모드 수학 문제 테스트
// 팝업이 뜨는 단계(한도, 그 뒤 +10 / +100)와 다른 기기 단계 수용 규칙, 수학 문제의 정답, 오답 생성을 확인한다.
package com.example.short_cut.services

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LimitStagesTest {

    // ---- 팝업을 띄울 단계 ----

    @Test
    fun 한도_미만이면_팝업_없음() {
        assertNull(reachedMilestone(count = 49, limit = 50, milestone = -1, step = 10))
    }

    @Test
    fun 한도에_닿으면_첫_팝업() {
        assertEquals(50, reachedMilestone(50, 50, -1, 10))
        assertEquals(50, reachedMilestone(57, 50, -1, 10))
    }

    @Test
    fun 첫_팝업인데_이미_많이_넘었으면_현재_단계로_맞춘다() {
        assertEquals(90, reachedMilestone(95, 50, -1, 10))
    }

    @Test
    fun 다음_팝업은_간격만큼_더_올라야_뜬다() {
        assertNull(reachedMilestone(59, 50, 50, 10))
        assertEquals(60, reachedMilestone(60, 50, 50, 10))
    }

    @Test
    fun 횟수가_여러_단계를_건너뛰면_팝업은_한_번() {
        assertEquals(80, reachedMilestone(87, 50, 50, 10))
    }

    @Test
    fun 일간은_100_간격() {
        assertNull(reachedMilestone(199, 100, 100, 100))
        assertEquals(300, reachedMilestone(300, 100, 100, 100))
    }

    // ---- 현재 단계 ----

    @Test
    fun 현재_단계() {
        assertEquals(-1, stageOf(49, 50, 10))
        assertEquals(50, stageOf(50, 50, 10))
        assertEquals(60, stageOf(69, 50, 10))
        assertEquals(-1, stageOf(10, 0, 10))   // 한도가 없으면 단계도 없다
    }

    // ---- 다른 기기가 올린 단계를 받아도 되는지 ----

    @Test
    fun 기록_시각이_있으면_기간_안의_값만_받는다() {
        val hour = 60 * 60 * 1000L
        assertEquals(60, acceptRemoteMilestone(60, at = 1_000L, stageNow = 50, limit = 50, step = 10, freshMs = hour, now = 1_000L + hour))
        assertEquals(-1, acceptRemoteMilestone(60, at = 1_000L, stageNow = 50, limit = 50, step = 10, freshMs = hour, now = 1_001L + hour))
    }

    @Test
    fun 기록_시각이_없으면_지금_도달_가능한_단계까지만_받는다() {
        assertEquals(50, acceptRemoteMilestone(50, at = 0L, stageNow = 50, limit = 50, step = 10, freshMs = 0L, now = 0L))
        assertEquals(-1, acceptRemoteMilestone(60, at = 0L, stageNow = 50, limit = 50, step = 10, freshMs = 0L, now = 0L))
        assertEquals(-1, acceptRemoteMilestone(-1, at = 0L, stageNow = 50, limit = 50, step = 10, freshMs = 0L, now = 0L))
    }

    // ---- 하드 모드 수학 문제 ----

    @Test
    fun 수학_문제의_정답은_곱셈을_먼저_계산한_값() {
        repeat(300) {
            val (text, answer) = generateMathProblem()
            val p = text.removeSuffix(" = ?").split(" ")
            val (a, op1, b, op2, c) = p
            val expected = if (op1 == "×") {
                val ab = a.toLong() * b.toLong()
                if (op2 == "+") ab + c.toLong() else ab - c.toLong()
            } else {
                val bc = b.toLong() * c.toLong()
                if (op1 == "+") a.toLong() + bc else a.toLong() - bc
            }
            assertEquals(text, expected, answer)
        }
    }

    @Test
    fun 오답은_정답과_다르고_일의_자리는_같다() {
        for (correct in listOf(185L, 7L, -42L, 0L, 9_603L)) {
            val wrong = generateWrongAnswers(correct, 4)
            assertEquals(4, wrong.size)
            assertEquals(4, wrong.toSet().size)
            assertTrue(wrong.none { it == correct })
            assertTrue(wrong.all { kotlin.math.abs(it) % 10 == kotlin.math.abs(correct) % 10 })
        }
    }
}
