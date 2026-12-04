package com.example.short_cut

import android.content.Context
import android.os.Build
import android.util.Log
import com.example.short_cut.services.ShortCutMessagingService
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.messaging.FirebaseMessaging
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.concurrent.TimeUnit

// ── 서버 호출 공통 (다중 기기 · 그룹 API) ─────────────────────────────────
// authedGetJson 은 실패 시 null 만 돌려줘서 409/429 같은 "이유 있는 거절"을 화면에 못 보여 준다.
// 여기서는 HTTP 코드와 서버의 { "error": "..." } 문구를 함께 돌려준다.
internal data class ApiResult(val code: Int, val json: JSONObject?) {
    val ok: Boolean get() = code in 200..299
    // 서버가 준 거절 사유. 없으면 null — 호출부가 기본 문구를 쓴다.
    val error: String? get() = json?.optString("error")?.takeIf { it.isNotBlank() }
}

// Railway 콜드 스타트(최대 30초) 대비. 요청마다 새로 만들지 않고 하나를 공유한다.
private val apiClient: OkHttpClient by lazy {
    OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()
}

// method: GET / POST / DELETE. path 는 "/groups" 처럼 슬래시로 시작.
// code = 0 → 요청 자체가 실패(네트워크 오류 · 미로그인).
internal suspend fun authedRequest(method: String, path: String, body: JSONObject? = null): ApiResult =
    withContext(Dispatchers.IO) {
        try {
            val token = try {
                FirebaseAuth.getInstance().currentUser?.getIdToken(false)?.await()?.token
            } catch (e: Exception) {
                AccountWatch.onInvalidUser(e)   // 다른 기기에서 탈퇴한 계정이면 이 기기도 로그아웃
                throw e
            } ?: return@withContext ApiResult(0, null)
            val reqBody = (body ?: JSONObject()).toString().toRequestBody("application/json".toMediaType())
            val builder = Request.Builder()
                .url("$SERVER_BASE_URL$path")
                .addHeader("Authorization", "Bearer $token")
            when (method) {
                "GET" -> builder.get()
                "POST" -> builder.post(reqBody)
                "DELETE" -> if (body == null) builder.delete() else builder.delete(reqBody)
                else -> error("지원하지 않는 method: $method")
            }
            apiClient.newCall(builder.build()).execute().use { resp ->
                val text = resp.body?.string()
                val json = try { if (text.isNullOrBlank()) null else JSONObject(text) } catch (_: Exception) { null }
                if (!resp.isSuccessful) Log.w("Api", "$method $path → ${resp.code} ${json?.optString("error") ?: ""}")
                ApiResult(resp.code, json)
            }
        } catch (e: Exception) {
            Log.e("Api", "$method $path 실패 — ${e.message}")
            ApiResult(0, null)
        }
    }

// 설정 > 닉네임 에 저장된 값. 없으면 구글 계정 이름 → 이메일 앞부분. (그룹 순위표 · AI 분석에 쓰는 이름)
internal fun localNickname(context: Context): String {
    val prefs = context.getSharedPreferences("short_cut_prefs", Context.MODE_PRIVATE)
    val user = FirebaseAuth.getInstance().currentUser
    return prefs.getString("nickname", null)?.takeIf { it.isNotBlank() && it != "null" }   // "null" = 예전 버그로 저장된 값
        ?: user?.displayName?.takeIf { it.isNotBlank() }
        ?: user?.email?.substringBefore('@')
        ?: ""
}

// 오늘 카운트 — 이 기기 로컬(Room) 과 접근성 서비스가 /sync 로 받아 둔 계정 전체 값 중 큰 쪽.
// 홈 탭 · 그룹 목록 · 그룹 상세가 같은 숫자를 보여 주도록 한 곳에서 계산한다.
internal suspend fun accountTodayCount(context: Context): Int {
    val app = context.applicationContext
    val dayStart = startOfDayMs()
    val prefs = app.getSharedPreferences("short_cut_prefs", Context.MODE_PRIVATE)
    val synced = if (prefs.getLong(com.example.short_cut.services.ShortCutAccessibilityService.PK_SYNCED_DAILY_DAY, -1L) == dayStart)
        prefs.getInt(com.example.short_cut.services.ShortCutAccessibilityService.PK_SYNCED_DAILY_COUNT, 0) else 0
    return maxOf(com.example.short_cut.db.ScrollCountRepository.get(app).dailyCount(dayStart), synced)
}

// ── 계정별 로컬 상태 정리 (로그아웃 · 계정 탈퇴) ──────────────────────────
// 다음에 로그인하는 계정에 이전 계정의 카운트 · 기록 · 닉네임이 섞이지 않게 전부 비운다.
// deviceId 는 기기에 붙은 값이라 남긴다.
internal suspend fun clearAccountLocalState(context: Context) {
    val app = context.applicationContext
    app.getSharedPreferences("short_cut_prefs", Context.MODE_PRIVATE).edit()
        .remove("userId")
        .remove("nickname")
        .remove(PK_NICKNAME_DIRTY)
        .remove(PK_DEVICE_COUNT)
        // 접근성 서비스가 공개해 둔 "오늘 카운트" — 홈 탭 · 그룹 화면이 읽는 값이라 꼭 지워야 한다
        .remove(com.example.short_cut.services.ShortCutAccessibilityService.PK_SYNCED_DAILY_COUNT)
        .remove(com.example.short_cut.services.ShortCutAccessibilityService.PK_SYNCED_DAILY_DAY)
        .apply()
    // 스크롤 기록 · 그룹 한도 캐시는 지우지 않는다 — DB 파일이 계정별이라 다음 계정과 섞이지 않고,
    // 이 계정으로 돌아오면 그대로 이어 쓴다
    HomeTabCache.reset()
    // 접근성 서비스가 메모리에 들고 있는 카운트 · 팝업 단계 · 차단도 바로 초기화
    com.example.short_cut.services.ShortCutAccessibilityService.instance?.notifyUserChanged()
}

// ── 모드(일반/하드) 동기화 ───────────────────────────────────────────────
// 계정 단위 설정 — 한 기기에서 바꾸면 다른 기기도 따라간다.
//
// 변경 제한 (12/4, POINTS_API.md §12): 아무 때나 일반으로 돌릴 수 있으면 하드 모드가 의미가 없다.
//   일반 → 하드 : 바로 적용
//   하드 → 일반 : 예약만 된다. 다음 주 월요일 0시부터 일반 (한도 변경과 같은 시점). 그 전에 하드를 다시 고르면 예약 취소.
//
//   보내기: POST /mode { deviceId, mode: "hard" }            → 바로 하드 + 예약 취소
//           POST /mode/reserve { deviceId, mode: "normal" }  → { appMode: "hard", pendingMode: "normal", pendingModeAt }
//   받기  : GET /sync 응답의 appMode (+ pendingMode, pendingModeAt)
// 서버에 /mode/reserve 가 아직 없으면(404) 예약은 이 기기에만 저장되고, 월요일이 되면 이 기기가 POST /mode normal 로 알린다.
internal const val PK_APP_MODE = "appMode"
private const val PK_APP_MODE_CHANGED_AT = "appModeChangedAt"
internal const val PK_PENDING_MODE_AT = "pendingAppModeAt"        // 일반 모드 예약 적용 시각 (ms). 0 = 예약 없음
private const val PK_MODE_NORMAL_UNSENT = "appModeNormalUnsent"   // 예약이 적용돼 일반이 됐는데 서버에 아직 못 알림

// 다음 월요일 0시 (기기 시간대). 오늘이 월요일이어도 "다음 주" 월요일.
internal fun nextMondayStartMs(now: Long): Long {
    val cal = java.util.Calendar.getInstance()
    cal.timeInMillis = now
    cal.set(java.util.Calendar.HOUR_OF_DAY, 0); cal.set(java.util.Calendar.MINUTE, 0)
    cal.set(java.util.Calendar.SECOND, 0); cal.set(java.util.Calendar.MILLISECOND, 0)
    val daysFromMonday = (cal.get(java.util.Calendar.DAY_OF_WEEK) + 5) % 7   // 월=0 … 일=6
    cal.add(java.util.Calendar.DAY_OF_MONTH, 7 - daysFromMonday)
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
    // 하드 → 일반: 예약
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
// 방금 이 기기에서 바꾼 직후(15초)에는 무시 — 업로드가 서버에 닿기 전의 옛 값으로 되돌아가지 않게.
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
    // 예약 — 서버가 pendingMode 칸을 주면 그대로 따른다. 칸이 없으면(서버 반영 전) 이 기기의 예약을 그대로 둔다.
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

// ── 닉네임 동기화 ────────────────────────────────────────────────────────
// 닉네임은 계정 단위 값이라 서버(users/{uid}.nickname)가 기준이다.
//  - 서버로 보내는 건 "이 기기에서 사용자가 방금 바꿨을 때"뿐 (dirty 표시).
//    전에는 앱을 켤 때마다 이 기기의 값(없으면 구글 이름)을 보내서, 다른 기기에서 바꾼 닉네임을 도로 덮어썼다.
//  - 서버가 register / sync 응답에 nickname 을 주면 그 값을 로컬에 반영한다 (서버가 아직 안 주면 아무 일도 없음).
private const val PK_NICKNAME = "nickname"
private const val PK_NICKNAME_DIRTY = "nicknameDirty"

// 설정에서 닉네임을 저장할 때 호출 — 로컬 저장 + "서버에 올려야 함" 표시
internal fun saveNicknameLocally(context: Context, nickname: String) {
    context.applicationContext.getSharedPreferences("short_cut_prefs", Context.MODE_PRIVATE).edit()
        .putString(PK_NICKNAME, nickname).putBoolean(PK_NICKNAME_DIRTY, true).apply()
}

// 서버에 보낼 닉네임 — 사용자가 직접 정한 값만. 없으면 빈 문자열(서버는 빈 값을 무시하고 기존 값을 유지한다)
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

// ── 기기 등록 (API 스펙 §1) ──────────────────────────────────────────────
internal const val PK_DEVICE_COUNT = "deviceCount"   // 이 계정의 로그인 상태 기기 수 — 2 이상이면 1분 배치(D2)
internal const val PK_DEVICE_NAME = "deviceName"     // 사용자가 설정 > Devices 에서 붙인 이 기기 이름. 없으면 기기 모델명

// 이 기기의 표시 이름 — 사용자가 정한 이름이 있으면 그것, 없으면 모델명(Build.MODEL).
// 기기에 붙는 이름이라 계정(uid) 과 무관하게 저장한다. 서버엔 /devices/register 의 deviceName 으로 올라간다.
internal fun localDeviceName(context: Context): String =
    context.getSharedPreferences("short_cut_prefs", Context.MODE_PRIVATE)
        .getString(PK_DEVICE_NAME, null)?.takeIf { it.isNotBlank() } ?: (Build.MODEL ?: "Android")

// 설정 > Devices 의 연필 → 저장. 빈 이름이면 사용자 이름을 지우고 모델명으로 돌아간다.
internal fun saveDeviceName(context: Context, name: String) {
    context.getSharedPreferences("short_cut_prefs", Context.MODE_PRIVATE).edit()
        .apply { if (name.isBlank()) remove(PK_DEVICE_NAME) else putString(PK_DEVICE_NAME, name.trim()) }
        .apply()
}

// POST /devices/register — 로그인 성공 시 · 앱 시작 시 · FCM 토큰 갱신 시 호출. 같은 deviceId 면 서버가 갱신한다.
// 응답의 deviceCount 를 prefs 에 저장 → 접근성 서비스가 배치 주기를 정할 때 읽는다.
// 미로그인이거나 실패하면 아무것도 바꾸지 않는다(다음 앱 시작 때 다시 시도됨).
internal suspend fun registerDevice(context: Context): Boolean {
    val app = context.applicationContext
    if (FirebaseAuth.getInstance().currentUser == null) return false

    // 저장된 토큰이 없으면(첫 실행 직후 등) FCM 에 직접 요청. 실패해도 등록은 진행 — fcmToken 은 선택 필드.
    val fcmToken = ShortCutMessagingService.savedToken(app) ?: try {
        FirebaseMessaging.getInstance().token.await()
    } catch (e: Exception) {
        Log.w("DeviceApi", "FCM 토큰 조회 실패 — ${e.message}")
        null
    }
    val permissionsOk = isAccessibilityServiceEnabled(app) && hasUsageStatsPermission(app) && hasOverlayPermission(app)

    val body = JSONObject()
        .put("deviceId", DeviceId.get(app))
        .put("deviceName", localDeviceName(app))
        .put("permissionsOk", permissionsOk)
    if (fcmToken != null) body.put("fcmToken", fcmToken)
    // 닉네임은 이 기기에서 방금 바꿨을 때만 보낸다 (매번 보내면 다른 기기에서 바꾼 값을 덮어씀)
    val regPrefs = app.getSharedPreferences("short_cut_prefs", Context.MODE_PRIVATE)
    val nicknameDirty = regPrefs.getBoolean(PK_NICKNAME_DIRTY, false)
    if (nicknameDirty) explicitNickname(app).takeIf { it.isNotBlank() }?.let { body.put("nickname", it) }

    val res = authedRequest("POST", "/devices/register", body)
    if (!res.ok) return false
    res.json?.let { TrustedClock.sync(app, it.optLong("serverTime", 0L)) }   // 앱을 켤 때마다 시계 기준점 갱신
    if (nicknameDirty) regPrefs.edit().putBoolean(PK_NICKNAME_DIRTY, false).apply()   // 올라갔음
    res.json?.let { applyServerNickname(app, it) }   // 서버가 닉네임을 돌려주면 반영
    val count = res.json?.optInt("deviceCount", 1) ?: 1
    app.getSharedPreferences("short_cut_prefs", Context.MODE_PRIVATE)
        .edit().putInt(PK_DEVICE_COUNT, count).apply()
    Log.d("DeviceApi", "기기 등록 완료 — deviceCount=$count, fcmToken=${fcmToken != null}, " +
        "닉네임 전송=${if (body.has("nickname")) body.optString("nickname") else "안 보냄"}")
    return true
}
