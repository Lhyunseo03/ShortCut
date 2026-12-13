// 계정 단위 상태
// 닉네임, 모드(일반/하드, 일반 전환은 다음 월요일로 예약), 오늘 횟수. 서버 값 반영과 로그아웃 때의 로컬 정리.
package com.example.short_cut.api

import android.content.Context
import android.util.Log
import com.example.short_cut.appScope
import com.example.short_cut.db.ScrollCountRepository
import com.example.short_cut.services.ShortCutAccessibilityService
import com.example.short_cut.ui.home.HomeTabCache
import com.example.short_cut.util.DeviceId
import com.example.short_cut.util.TrustedClock
import com.example.short_cut.util.startOfDayMs
import com.google.firebase.auth.FirebaseAuth
import java.util.Calendar
import kotlinx.coroutines.launch
import org.json.JSONObject

// 설정 > 닉네임 에 저장된 값. 없으면 구글 계정 이름 -> 이메일 앞부분. (그룹 순위표, AI 분석에 쓰는 이름)
internal fun localNickname(context: Context): String {
    val prefs = context.getSharedPreferences("short_cut_prefs", Context.MODE_PRIVATE)
    val user = FirebaseAuth.getInstance().currentUser
    return prefs.getString("nickname", null)?.takeIf { it.isNotBlank() && it != "null" }   // "null" = 예전 버그로 저장된 값
        ?: user?.displayName?.takeIf { it.isNotBlank() }
        ?: user?.email?.substringBefore('@')
        ?: ""
}

// 오늘 카운트: 이 기기 로컬(Room) 과 접근성 서비스가 /sync 로 받아 둔 계정 전체 값 중 큰 쪽.
// 홈 탭, 그룹 목록, 그룹 상세가 같은 숫자를 보여 주도록 한 곳에서 계산한다.
internal suspend fun accountTodayCount(context: Context): Int {
    val app = context.applicationContext
    val dayStart = startOfDayMs()
    val prefs = app.getSharedPreferences("short_cut_prefs", Context.MODE_PRIVATE)
    val synced = if (prefs.getLong(ShortCutAccessibilityService.PK_SYNCED_DAILY_DAY, -1L) == dayStart)
        prefs.getInt(ShortCutAccessibilityService.PK_SYNCED_DAILY_COUNT, 0) else 0
    return maxOf(ScrollCountRepository.get(app).dailyCount(dayStart), synced)
}

// ---- 계정별 로컬 상태 정리 (로그아웃, 계정 탈퇴) ----
// 다음에 로그인하는 계정에 이전 계정의 카운트, 기록, 닉네임이 섞이지 않게 전부 비운다.
// deviceId 는 기기에 붙은 값이라 남긴다.
internal suspend fun clearAccountLocalState(context: Context) {
    val app = context.applicationContext
    app.getSharedPreferences("short_cut_prefs", Context.MODE_PRIVATE).edit()
        .remove("userId")
        .remove("nickname")
        .remove(PK_NICKNAME_DIRTY)
        .remove(PK_DEVICE_COUNT)
        // 접근성 서비스가 공개해 둔 "오늘 카운트" - 홈 탭, 그룹 화면이 읽는 값이라 꼭 지워야 한다
        .remove(ShortCutAccessibilityService.PK_SYNCED_DAILY_COUNT)
        .remove(ShortCutAccessibilityService.PK_SYNCED_DAILY_DAY)
        .apply()
    // 스크롤 기록, 그룹 한도 캐시는 지우지 않는다 - DB 파일이 계정별이라 다음 계정과 섞이지 않고,
    // 이 계정으로 돌아오면 그대로 이어 쓴다
    HomeTabCache.reset()
    // 접근성 서비스가 메모리에 들고 있는 카운트, 팝업 단계, 차단도 바로 초기화
    ShortCutAccessibilityService.instance?.notifyUserChanged()
}

// ---- 모드(일반/하드) 동기화 ----
// 계정 단위 설정이라 한 기기에서 바꾸면 다른 기기도 따라간다.
// 변경 제한 (12/4, POINTS_API.md 12번): 아무 때나 일반으로 돌릴 수 있으면 하드 모드가 의미가 없어서
//   일반 -> 하드 : 바로 적용
//   하드 -> 일반 : 예약만 됨. 다음 주 월요일 0시부터 일반 (한도 변경과 같은 시점). 그 전에 하드를 다시 고르면 예약 취소
// 보낼 때: POST /mode { deviceId, mode: "hard" }, POST /mode/reserve { deviceId, mode: "normal" }
// 받을 때: GET /sync 응답의 appMode, pendingMode, pendingModeAt
// /mode/reserve 가 404 면 예약은 이 기기에만 저장하고, 월요일에 이 기기가 POST /mode normal 로 알린다.
internal const val PK_APP_MODE = "appMode"
private const val PK_APP_MODE_CHANGED_AT = "appModeChangedAt"
internal const val PK_PENDING_MODE_AT = "pendingAppModeAt"        // 일반 모드 예약 적용 시각 (ms). 0 = 예약 없음
private const val PK_MODE_NORMAL_UNSENT = "appModeNormalUnsent"   // 예약이 적용돼 일반이 됐는데 서버에 아직 못 알림

// 다음 월요일 0시 (기기 시간대). 오늘이 월요일이어도 "다음 주" 월요일.
internal fun nextMondayStartMs(now: Long): Long {
    val cal = Calendar.getInstance()
    cal.timeInMillis = now
    cal.set(Calendar.HOUR_OF_DAY, 0); cal.set(Calendar.MINUTE, 0)
    cal.set(Calendar.SECOND, 0); cal.set(Calendar.MILLISECOND, 0)
    val daysFromMonday = (cal.get(Calendar.DAY_OF_WEEK) + 5) % 7   // 월=0 ... 일=6
    cal.add(Calendar.DAY_OF_MONTH, 7 - daysFromMonday)
    return cal.timeInMillis
}

// 일반 모드 예약 시각. 예약이 없으면 null.
internal fun pendingNormalAt(context: Context): Long? =
    context.applicationContext.getSharedPreferences("short_cut_prefs", Context.MODE_PRIVATE)
        .getLong(PK_PENDING_MODE_AT, 0L).takeIf { it > 0L }

// 지금 적용 중인 모드. 예약 시각이 지났으면 여기서 일반으로 바꾸고 돌려준다 (팝업을 띄우기 직전에도 불린다).
internal fun effectiveAppMode(context: Context): String {
    val app = context.applicationContext
    val prefs = app.getSharedPreferences("short_cut_prefs", Context.MODE_PRIVATE)
    val mode = prefs.getString(PK_APP_MODE, "normal") ?: "normal"
    val at = prefs.getLong(PK_PENDING_MODE_AT, 0L)
    if (mode == "hard" && at > 0L && TrustedClock.now() >= at) {
        prefs.edit()
            .putString(PK_APP_MODE, "normal")
            .putLong(PK_APP_MODE_CHANGED_AT, System.currentTimeMillis())
            .remove(PK_PENDING_MODE_AT)
            .putBoolean(PK_MODE_NORMAL_UNSENT, true)
            .apply()
        Log.d("DeviceApi", "일반 모드 예약 적용 (월요일)")
        appScope.launch { pushNormalMode(app) }
        return "normal"
    }
    return mode
}

// 예약이 적용된 뒤 서버에 일반 모드를 알린다. 실패하면 표시를 남겨 두고 다음 /sync 때 다시 보낸다.
private suspend fun pushNormalMode(app: Context) {
    val res = authedRequest("POST", "/mode", JSONObject().put("deviceId", DeviceId.get(app)).put("mode", "normal"))
    Log.d("DeviceApi", "POST /mode normal (예약 적용) → ${res.code}")
    if (res.ok || res.code == 404) {
        app.getSharedPreferences("short_cut_prefs", Context.MODE_PRIVATE).edit().remove(PK_MODE_NORMAL_UNSENT).apply()
    }
}

// 이 기기에서 모드를 골랐을 때. 돌려주는 값: 일반 모드 예약 시각 (예약이 생겼거나 남아 있으면), 아니면 null.
//   "hard"   : 바로 하드. 걸려 있던 일반 예약은 취소.
//   "normal" : 지금 하드면 예약만 한다 (다음 주 월요일). 이미 일반이면 아무 일도 없다.
internal suspend fun setAppMode(context: Context, mode: String): Long? {
    val app = context.applicationContext
    val prefs = app.getSharedPreferences("short_cut_prefs", Context.MODE_PRIVATE)
    val current = effectiveAppMode(app)
    val deviceBody = JSONObject().put("deviceId", DeviceId.get(app))
    if (mode == "hard") {
        prefs.edit()
            .putString(PK_APP_MODE, "hard")
            .putLong(PK_APP_MODE_CHANGED_AT, System.currentTimeMillis())
            .remove(PK_PENDING_MODE_AT).remove(PK_MODE_NORMAL_UNSENT)
            .apply()
        val res = authedRequest("POST", "/mode", deviceBody.put("mode", "hard"))
        Log.d("DeviceApi", "POST /mode hard → ${res.code}")
        return null
    }
    if (current != "hard") return null
    // 하드 -> 일반: 예약
    val localAt = nextMondayStartMs(TrustedClock.now())
    prefs.edit().putLong(PK_PENDING_MODE_AT, localAt).putLong(PK_APP_MODE_CHANGED_AT, System.currentTimeMillis()).apply()
    val res = authedRequest("POST", "/mode/reserve", deviceBody.put("mode", "normal"))
    Log.d("DeviceApi", "POST /mode/reserve normal → ${res.code}")
    // 서버가 적용 시각을 주면 그 값으로 맞춘다 (기기 시계가 틀려도 같게)
    val serverAt = res.json?.optLong("pendingModeAt", 0L)?.takeIf { it > 0L }
    if (serverAt != null) prefs.edit().putLong(PK_PENDING_MODE_AT, serverAt).apply()
    return serverAt ?: localAt
}

// /sync 응답의 appMode (+ 예약) 를 로컬에 반영. 모드가 바뀌었으면 true.
// 방금 이 기기에서 바꾼 직후(15초)에는 무시 - 업로드가 서버에 닿기 전의 옛 값으로 되돌아가지 않게.
internal fun applyServerAppMode(context: Context, syncJson: JSONObject): Boolean {
    val mode = syncJson.optString("appMode")
    if (mode != "normal" && mode != "hard") return false
    val app = context.applicationContext
    val prefs = app.getSharedPreferences("short_cut_prefs", Context.MODE_PRIVATE)
    if (System.currentTimeMillis() - prefs.getLong(PK_APP_MODE_CHANGED_AT, 0L) < 15_000L) return false
    // 예약이 적용돼 일반이 됐는데 서버가 아직 모르면, 서버 값(하드)으로 되돌아가지 말고 다시 알린다
    if (prefs.getBoolean(PK_MODE_NORMAL_UNSENT, false)) {
        if (mode == "normal") prefs.edit().remove(PK_MODE_NORMAL_UNSENT).apply()
        else { appScope.launch { pushNormalMode(app) }; return false }
    }
    val e = prefs.edit()
    // 예약: 서버가 pendingMode 칸을 주면 그대로 따른다. 칸이 없으면(서버 반영 전) 이 기기의 예약을 그대로 둔다.
    if (syncJson.has("pendingMode")) {
        val at = if (syncJson.isNull("pendingMode")) 0L else syncJson.optLong("pendingModeAt", 0L)
        if (syncJson.optString("pendingMode") == "normal" && at > 0L) e.putLong(PK_PENDING_MODE_AT, at) else e.remove(PK_PENDING_MODE_AT)
    }
    val changed = prefs.getString(PK_APP_MODE, "normal") != mode
    if (changed) {
        e.putString(PK_APP_MODE, mode)
        if (mode == "normal") e.remove(PK_PENDING_MODE_AT)   // 일반이 됐으면 남은 예약은 끝난 것
        Log.d("DeviceApi", "다른 기기에서 모드 변경 → $mode 적용")
    }
    e.apply()
    return changed
}

// ---- 닉네임 동기화 ----
// 닉네임은 서버(users/{uid}.nickname)가 기준이다.
// 서버로 보내는 건 이 기기에서 방금 바꿨을 때만 (dirty 표시). 앱 켤 때마다 보냈더니 다른 기기에서 바꾼 닉네임을 덮어썼음.
// 서버가 register / sync 응답에 nickname 을 주면 그 값을 로컬에 반영한다.
private const val PK_NICKNAME = "nickname"
internal const val PK_NICKNAME_DIRTY = "nicknameDirty"

// 설정에서 닉네임을 저장할 때 호출 - 로컬 저장 + "서버에 올려야 함" 표시
internal fun saveNicknameLocally(context: Context, nickname: String) {
    context.applicationContext.getSharedPreferences("short_cut_prefs", Context.MODE_PRIVATE).edit()
        .putString(PK_NICKNAME, nickname).putBoolean(PK_NICKNAME_DIRTY, true).apply()
}

// 서버에 보낼 닉네임 - 사용자가 직접 정한 값만. 없으면 빈 문자열(서버는 빈 값을 무시하고 기존 값을 유지한다)
internal fun explicitNickname(context: Context): String =
    context.applicationContext.getSharedPreferences("short_cut_prefs", Context.MODE_PRIVATE)
        .getString(PK_NICKNAME, null)?.takeIf { it.isNotBlank() && it != "null" } ?: ""

// 서버 응답의 nickname 을 로컬에 반영. 바뀌었으면 true. 이 기기에서 바꾼 값이 아직 안 올라갔으면(dirty) 건드리지 않는다.
internal fun applyServerNickname(context: Context, json: JSONObject): Boolean {
    // 서버는 닉네임이 없으면 null 을 준다. optString 은 그걸 "null" 글자로 바꿔 주므로 먼저 거른다.
    if (!json.has("nickname") || json.isNull("nickname")) return false
    val name = json.optString("nickname").takeIf { it.isNotBlank() && it != "null" } ?: return false
    val prefs = context.applicationContext.getSharedPreferences("short_cut_prefs", Context.MODE_PRIVATE)
    if (prefs.getBoolean(PK_NICKNAME_DIRTY, false)) return false
    if (prefs.getString(PK_NICKNAME, null) == name) return false
    prefs.edit().putString(PK_NICKNAME, name).apply()
    Log.d("DeviceApi", "서버 닉네임 반영 → $name")
    return true
}
