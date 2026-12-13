// 날짜 계산
// 오늘 0시, 그 주 월요일, 다음 월요일, 연도별 주 목록.
package com.example.short_cut.util

import java.util.Calendar

// 특정 해 1월 1일 0시(local)의 Unix ms
internal fun startOfYearMs(year: Int): Long =
    Calendar.getInstance().apply { clear(); set(year, Calendar.JANUARY, 1, 0, 0, 0) }.timeInMillis

// 그 해에 속하는 주(월요일 0시) 목록 - 오름차순. 주는 목요일이 속한 해 기준(ISO 유사).
// 현재 해면 이번 주까지만 포함(미래 주 제외).
internal fun weeksOfYear(year: Int, thisWeekMonday: Long, isCurrentYear: Boolean): List<Long> {
    var ws = mondayOf(startOfYearMs(year))
    val result = mutableListOf<Long>()
    val cal = Calendar.getInstance()
    while (true) {
        cal.timeInMillis = ws
        cal.add(Calendar.DAY_OF_YEAR, 3) // 그 주의 목요일
        val thuYear = cal.get(Calendar.YEAR)
        if (thuYear > year) break
        if (thuYear == year) {
            if (isCurrentYear && ws > thisWeekMonday) break
            result.add(ws)
        }
        ws += 7L * 24L * 60L * 60L * 1000L
    }
    return result
}

// 해당 시각이 속한 주의 월요일 0시(local) millisecond 반환
internal fun mondayOf(timeMs: Long): Long {
    val cal = Calendar.getInstance().apply {
        timeInMillis = timeMs
        set(Calendar.HOUR_OF_DAY, 0)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }
    // Calendar.DAY_OF_WEEK: SUNDAY=1, MONDAY=2, ..., SATURDAY=7
    val daysFromMonday = (cal.get(Calendar.DAY_OF_WEEK) + 5) % 7  // MON=0 ... SUN=6
    cal.add(Calendar.DAY_OF_YEAR, -daysFromMonday)
    return cal.timeInMillis
}

// 오늘 자정 0시 (local) Unix ms. offset=0 이면 오늘, -1=어제, 1=내일.
internal fun startOfDayMs(offset: Int = 0): Long {
    val cal = Calendar.getInstance().apply {
        timeInMillis = TrustedClock.now()   // 폰 시계 대신 신뢰 시각
        set(Calendar.HOUR_OF_DAY, 0)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
        add(Calendar.DAY_OF_YEAR, offset)
    }
    return cal.timeInMillis
}

// '다음 주' 월요일 0시 (local) Unix ms - limit 변경이 effective 가 되는 시각.
// 주간 단위 적용: 오늘이 무슨 요일이든 이번 주 월요일 + 7일 = 다음 주 월요일.
// 한 번 승격되면 다음 변경(역시 다음 주 월요일 예약) 전까지 그 값이 한 주 내내 고정된다.
internal fun startOfNextMondayMs(): Long {
    val cal = Calendar.getInstance().apply {
        timeInMillis = TrustedClock.now()   // 폰 시계 대신 신뢰 시각
        set(Calendar.HOUR_OF_DAY, 0)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }
    // Calendar.DAY_OF_WEEK: SUNDAY=1, MONDAY=2, ..., SATURDAY=7 -> 월=0 ... 일=6
    val daysFromMonday = (cal.get(Calendar.DAY_OF_WEEK) + 5) % 7
    cal.add(Calendar.DAY_OF_YEAR, -daysFromMonday) // 이번 주 월요일 00:00
    cal.add(Calendar.DAY_OF_YEAR, 7)               // 다음 주 월요일 00:00
    return cal.timeInMillis
}
