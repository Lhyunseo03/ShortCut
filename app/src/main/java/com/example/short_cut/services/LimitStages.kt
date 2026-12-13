// 한도 단계 계산
// 팝업은 한도에 닿을 때 한 번, 그 뒤로 시간당 +10 / 일간 +100 마다 뜬다.
// 개인 한도, 그룹 한도, 다른 기기 동기화가 전부 이 규칙을 쓴다.
package com.example.short_cut.services

// 서버가 준 milestone 값을 받아도 되는지.
// 서버가 기록 시각(at)을 주면 시간당은 최근 1시간 안, 일간은 오늘 것만 받는다.
// 시각이 없으면 현재 카운트로 갈 수 있는 단계까지만 받는다 (그보다 높으면 낡은 값).
// 이러면 기기를 옮기는 사이 카운트가 40 -> 35 로 내려갔을 때 방금 띄운 40 도 버려져서 같은 팝업이 한 번 더 뜰 수 있다.
// 반대로 2단계 위까지 허용했더니 한 시간 전의 60 을 받아 50 팝업이 아예 안 떴다 (실기기). 안 뜨는 것보다 한 번 더 뜨는 게 낫다.
internal fun acceptRemoteMilestone(value: Int, at: Long, stageNow: Int, limit: Int, step: Int, freshMs: Long, now: Long): Int {
    if (value < 0) return -1
    if (at > 0) return if (now - at <= freshMs) value else -1
    return if (value <= stageNow) value else -1
}

// 카운트가 지금 도달해 있는 단계 (limit, limit+step, ...). 한도 미만이면 -1.
internal fun stageOf(count: Int, limit: Int, step: Int): Int =
    if (limit <= 0 || count < limit) -1 else limit + ((count - limit) / step) * step

// 이번에 팝업을 띄워야 하는 milestone 값. 아직 아니면 null. (hourly/daily 공통, 비교는 전부 >=)
// milestone 이 -1 이면(첫 팝업이거나 서비스 재시작, 슬라이딩 윈도우 리셋 직후) 카운트가 이미 limit+N*STEP 이상일 때
// 가장 가까운 STEP 배수로 맞춘다. 안 그러면 limit, limit+STEP ... 순서로 스크롤마다 팝업이 연달아 뜬다.
// milestone 이 0 이상이면 직전 팝업에서 STEP 만큼 더 올라야 다음 팝업.
// 서버 동기화로 카운트가 여러 STEP 을 한 번에 건너뛰면 현재 단계로 바로 맞춰서 팝업이 한 번만 뜨게 한다.
internal fun reachedMilestone(count: Int, limit: Int, milestone: Int, step: Int): Int? {
    if (count < limit) return null
    if (milestone < 0) return limit + ((count - limit) / step) * step
    val next = milestone + step
    if (count < next) return null
    return next + ((count - next) / step) * step
}
