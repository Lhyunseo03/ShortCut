// 서버 호출 공통
// 서버 주소, Firebase ID 토큰을 붙인 요청 함수, 응답 코드와 거절 사유.
package com.example.short_cut.api

import android.util.Log
import com.example.short_cut.sync.AccountWatch
import com.google.firebase.auth.FirebaseAuth
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject

// 서버 주소: 모든 요청이 이 주소로 간다
internal const val SERVER_BASE_URL = "https://short-cut-server-production.up.railway.app"

// ---- 서버 호출 공통 (다중 기기, 그룹 API) ----
// authedGetJson 은 실패 시 null 만 돌려줘서 409/429 같은 "이유 있는 거절"을 화면에 못 보여 준다.
// 여기서는 HTTP 코드와 서버의 { "error": "..." } 문구를 함께 돌려준다.
internal data class ApiResult(val code: Int, val json: JSONObject?) {
    val ok: Boolean get() = code in 200..299
    // 서버가 준 거절 사유. 없으면 null - 호출부가 기본 문구를 쓴다.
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
// code = 0 -> 요청 자체가 실패(네트워크 오류, 미로그인).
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

// Firebase ID 토큰을 Bearer 헤더로 붙여 GET 요청 -> JSON 파싱. 실패 시 null.
internal suspend fun authedGetJson(url: String): JSONObject? = withContext(Dispatchers.IO) {
    try {
        val token = FirebaseAuth.getInstance().currentUser?.getIdToken(false)?.await()?.token
            ?: return@withContext null
        val req = Request.Builder()
            .url(url)
            .addHeader("Authorization", "Bearer $token")
            .get()
            .build()
        // Railway 콜드 스타트가 최대 30초 -> 타임아웃 30초로 늘림(기본 10초면 통계 GET 다 실패해 0회로 표시됨)
        val client = OkHttpClient.Builder()
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .build()
        val resp = client.newCall(req).execute()
        val body = resp.body?.string()
        val ok = resp.isSuccessful
        resp.close()
        if (ok && body != null) JSONObject(body) else {
            Log.w("StatsApi", "GET $url → ${resp.code}")
            null
        }
    } catch (e: Exception) {
        Log.e("StatsApi", "GET $url 실패 — ${e.message}")
        null
    }
}
