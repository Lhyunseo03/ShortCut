// 기기 등록
// 기기 이름을 정하고 FCM 토큰과 함께 서버에 등록한다.
package com.example.short_cut.api

import android.content.Context
import android.os.Build
import android.util.Log
import com.example.short_cut.hasOverlayPermission
import com.example.short_cut.hasUsageStatsPermission
import com.example.short_cut.isAccessibilityServiceEnabled
import com.example.short_cut.services.ShortCutMessagingService
import com.example.short_cut.util.DeviceId
import com.example.short_cut.util.TrustedClock
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.messaging.FirebaseMessaging
import kotlinx.coroutines.tasks.await
import org.json.JSONObject

// ---- 기기 등록 (API 스펙 1번) ----
internal const val PK_DEVICE_COUNT = "deviceCount"   // 이 계정의 로그인 상태 기기 수 - 2 이상이면 1분 배치(D2)
internal const val PK_DEVICE_NAME = "deviceName"     // 사용자가 설정 > Devices 에서 붙인 이 기기 이름. 없으면 기기 모델명

// 이 기기의 표시 이름: 사용자가 정한 이름이 있으면 그것, 없으면 모델명(Build.MODEL).
// 기기에 붙는 이름이라 계정(uid) 과 무관하게 저장한다. 서버엔 /devices/register 의 deviceName 으로 올라간다.
internal fun localDeviceName(context: Context): String =
    context.getSharedPreferences("short_cut_prefs", Context.MODE_PRIVATE)
        .getString(PK_DEVICE_NAME, null)?.takeIf { it.isNotBlank() } ?: (Build.MODEL ?: "Android")

// 설정 > Devices 의 연필 -> 저장. 빈 이름이면 사용자 이름을 지우고 모델명으로 돌아간다.
internal fun saveDeviceName(context: Context, name: String) {
    context.getSharedPreferences("short_cut_prefs", Context.MODE_PRIVATE).edit()
        .apply { if (name.isBlank()) remove(PK_DEVICE_NAME) else putString(PK_DEVICE_NAME, name.trim()) }
        .apply()
}

// POST /devices/register - 로그인 성공 시, 앱 시작 시, FCM 토큰 갱신 시 호출. 같은 deviceId 면 서버가 갱신한다.
// 응답의 deviceCount 를 prefs 에 저장 -> 접근성 서비스가 배치 주기를 정할 때 읽는다.
// 미로그인이거나 실패하면 아무것도 바꾸지 않는다(다음 앱 시작 때 다시 시도됨).
internal suspend fun registerDevice(context: Context): Boolean {
    val app = context.applicationContext
    if (FirebaseAuth.getInstance().currentUser == null) return false

    // 저장된 토큰이 없으면(첫 실행 직후 등) FCM 에 직접 요청. 실패해도 등록은 진행 - fcmToken 은 선택 필드.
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
