// 개인 한도 테이블
// 현재 한도와 다음 주 예약 한도.
package com.example.short_cut.db

import androidx.room.Entity
import androidx.room.PrimaryKey

// 사용자의 hourly/daily 한도를 폰에 저장하는 테이블
@Entity(tableName = "user_limit")
data class UserLimit(

    // userId 가 기본 키. 유저 한 명당 설정 하나
    @PrimaryKey
    val userId: String,

    // 1시간 스크롤 한도: 기본값 50 (오늘 실제로 적용되는 값)
    val hourlyLimit: Int = 50,

    // 하루 스크롤 한도: 기본값 100 (오늘 실제로 적용되는 값)
    val dailyLimit: Int = 100,

    // 예약된 hourly limit (다음 주 월요일부터 적용). null 이면 예약 없음
    val pendingHourlyLimit: Int? = null,

    // 예약된 daily limit. null 이면 예약 없음
    val pendingDailyLimit: Int? = null,

    // pending 값이 적용되는 시각 (Unix ms). 이 시각이 지나면 pending 이 현재 값이 되고 pending 필드는 null 이 된다
    val pendingEffectiveAt: Long? = null,

    // 마지막으로 설정을 업데이트한 시각 (Unix ms)
    val updatedAt: Long = System.currentTimeMillis()
)
