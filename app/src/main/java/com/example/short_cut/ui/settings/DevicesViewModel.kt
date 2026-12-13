// 설정 > 기기 화면의 데이터
// 서버에서 기기 목록을 받아 화면 상태로 보관한다. 삭제, 이름 변경 요청.
package com.example.short_cut.ui.settings

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.short_cut.api.authedRequest
import com.example.short_cut.api.localDeviceName
import com.example.short_cut.api.registerDevice
import com.example.short_cut.api.saveDeviceName
import com.example.short_cut.hasOverlayPermission
import com.example.short_cut.hasUsageStatsPermission
import com.example.short_cut.isAccessibilityServiceEnabled
import com.example.short_cut.util.DeviceId
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

// 설정 > Devices 화면의 데이터 (API 스펙 1번 GET /devices 의 devices[] 한 항목과 같은 모양)
internal data class DeviceItem(
    val deviceId: String,
    val deviceName: String,
    val permissionsOk: Boolean,     // 접근성, 사용통계, 오버레이 3개 모두 ON
    val lastSeenAt: Long?,          // 마지막 접속 시각 (Unix ms)
    val loggedOutAt: Long?,         // 로그아웃 시각. null = 로그인 상태
    val isThisDevice: Boolean       // 지금 보고 있는 이 기기인지
)

internal data class DevicesUiState(
    val loading: Boolean = true,
    val devices: List<DeviceItem> = emptyList(),
    val error: String? = null
)

// 기기 목록을 어디서 가져올지 - 화면과 ViewModel 은 이 인터페이스만 안다.
internal interface DevicesSource {
    // 실패하면 null
    suspend fun load(myDeviceId: String): List<DeviceItem>?
}

// GET /devices -> { userId, count, devices: [ { deviceId, deviceName, permissionsOk,
//                  registeredAt, lastSeenAt, loggedOutAt, hasToken } ] }
internal class ServerDevicesSource : DevicesSource {
    override suspend fun load(myDeviceId: String): List<DeviceItem>? {
        val res = authedRequest("GET", "/devices")
        val arr = res.json?.optJSONArray("devices")
        if (!res.ok || arr == null) return null
        return (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val id = o.optString("deviceId")
            DeviceItem(
                deviceId = id,
                deviceName = o.optString("deviceName").ifBlank { "이름 없는 기기" },
                permissionsOk = o.optBoolean("permissionsOk", true),
                lastSeenAt = if (o.isNull("lastSeenAt")) null else o.optLong("lastSeenAt").takeIf { it > 0 },
                loggedOutAt = if (o.isNull("loggedOutAt")) null else o.optLong("loggedOutAt").takeIf { it > 0 },
                isThisDevice = id == myDeviceId
            )
        }
    }
}

internal class DevicesViewModel(app: Application) : AndroidViewModel(app) {

    private val source: DevicesSource = ServerDevicesSource()

    private val _state = MutableStateFlow(DevicesUiState())
    val state: StateFlow<DevicesUiState> = _state.asStateFlow()

    init { refresh() }

    // 설정 > Devices 의 삭제 버튼 - 서버 문서 삭제 -> FCM 대상, 기기 수에서 빠진다. 그 기기가 올린 기록은 남는다.
    // 이 기기는 지울 수 없다 (로그아웃으로 처리).
    fun remove(deviceId: String, onDone: (String?) -> Unit) {
        viewModelScope.launch {
            val res = authedRequest("DELETE", "/devices/$deviceId")
            if (res.ok) {
                refresh()
                onDone(null)
            } else {
                onDone(res.error ?: if (res.code == 0) "네트워크 연결을 확인해 주세요" else "기기를 삭제하지 못했어요 (HTTP ${res.code})")
            }
        }
    }

    // 설정 > Devices 의 연필 - 이 기기 이름 바꾸기. 로컬에 저장하고 /devices/register 로 서버에 올린다
    // (register 는 같은 deviceId 면 갱신이라 새 API 가 필요 없다). 서버가 실패해도 로컬은 남아 다음 앱 시작 때 올라간다.
    // onDone(null) = 서버까지 반영, onDone(메시지) = 로컬만 저장.
    fun rename(name: String, onDone: (String?) -> Unit) {
        val app = getApplication<Application>()
        saveDeviceName(app, name)
        val shown = localDeviceName(app)
        // 서버 응답을 기다리지 않고 카드에 바로 보여 준다
        _state.value = _state.value.copy(devices = _state.value.devices.map { if (it.isThisDevice) it.copy(deviceName = shown) else it })
        viewModelScope.launch {
            if (registerDevice(app)) {
                refresh()
                onDone(null)
            } else {
                onDone("이 기기에 저장했어요. 연결되면 다른 기기에도 보여요")
            }
        }
    }

    fun refresh() {
        _state.value = _state.value.copy(loading = true, error = null)
        viewModelScope.launch {
            val app = getApplication<Application>()
            val myPermissionsOk = isAccessibilityServiceEnabled(app) && hasUsageStatsPermission(app) && hasOverlayPermission(app)
            // 이 기기의 권한 상태는 서버 값(최대 10분 늦음) 대신 지금 실제 상태로 표시
            val list = source.load(DeviceId.get(app))?.map { if (it.isThisDevice) it.copy(permissionsOk = myPermissionsOk) else it }
            _state.value = if (list != null) {
                // 이 기기를 맨 위에, 나머지는 최근 접속 순
                DevicesUiState(
                    loading = false,
                    devices = list.sortedWith(
                        compareByDescending<DeviceItem> { it.isThisDevice }.thenByDescending { it.lastSeenAt ?: 0L }
                    )
                )
            } else {
                DevicesUiState(loading = false, error = "기기 목록을 불러오지 못했어요")
            }
        }
    }
}
