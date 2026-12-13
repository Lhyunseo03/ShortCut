// 스크롤 기록 테이블
// 스크롤 한 번이 한 줄 (앱, 시각).
package com.example.short_cut.db

import androidx.room.Entity
import androidx.room.PrimaryKey

// 스크롤 기록 테이블. Firestore 의 userLogs 와 같은 역할인데 폰 안에 저장한다
@Entity(tableName = "scroll_history")
data class ScrollHistory(

    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,

    // 스크롤이 발생한 앱 패키지명 (예: com.google.android.youtube)
    val appPkg: String,

    // 스크롤 발생 시각 (Unix ms) - 슬라이딩 윈도우 계산에 사용
    val timestamp: Long
)
