// 개인 한도 DAO
// 조회, 저장, 예약 한도 적용.
package com.example.short_cut.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query

// user_limit 테이블 저장/조회
@Dao
interface UserLimitDao {

    // limit 저장. 같은 userId 가 이미 있으면 덮어씀
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(userLimit: UserLimit)

    // userId 로 limit 조회. 저장된 게 없으면 null
    @Query("SELECT * FROM user_limit WHERE userId = :userId LIMIT 1")
    suspend fun getLimit(userId: String): UserLimit?

    // 예약 시각이 지났으면(pendingEffectiveAt <= now) pending 값을 현재 limit 으로 올린다. limit 을 읽기 직전에 호출
    @Query("""
        UPDATE user_limit
        SET hourlyLimit = COALESCE(pendingHourlyLimit, hourlyLimit),
            dailyLimit  = COALESCE(pendingDailyLimit,  dailyLimit),
            pendingHourlyLimit = NULL,
            pendingDailyLimit  = NULL,
            pendingEffectiveAt = NULL,
            updatedAt = :now
        WHERE pendingEffectiveAt IS NOT NULL AND pendingEffectiveAt <= :now
    """)
    suspend fun promoteExpiredPending(now: Long)
}
