// 설정 > 기기
// 이 계정으로 로그인한 기기 목록, 이름 바꾸기, 삭제.
package com.example.short_cut.ui.settings

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.short_cut.ui.common.SectionTitle
import com.example.short_cut.ui.common.StatsLoadingSpinner
import com.example.short_cut.ui.common.acceptWithin
import com.example.short_cut.ui.common.overLimitHint
import com.example.short_cut.ui.theme.CardBg
import com.example.short_cut.ui.theme.InfoBlue
import com.example.short_cut.ui.theme.Ink
import com.example.short_cut.ui.theme.OverRed
import com.example.short_cut.ui.theme.OverRedBg
import com.example.short_cut.ui.theme.SubInk
import com.example.short_cut.util.TrustedClock
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// 설정 > Devices: 이 계정으로 로그인한 기기 목록
@Composable
internal fun SettingsDevicesScreen(onBack: () -> Unit, vm: DevicesViewModel = viewModel()) {
    val state by vm.state.collectAsState()

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 16.dp)
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "뒤로")
            }
            Text(text = "기기 관리", fontSize = 22.sp, fontWeight = FontWeight.ExtraBold, color = Ink)
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            when {
                state.loading -> StatsLoadingSpinner()
                state.error != null -> Column(
                    modifier = Modifier.fillMaxWidth().padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(text = state.error!!, fontSize = 15.sp, color = SubInk)
                    Spacer(Modifier.height(12.dp))
                    OutlinedButton(onClick = { vm.refresh() }) { Text("다시 시도") }
                }
                state.devices.isEmpty() -> Text(
                    text = "등록된 기기 없음",
                    fontSize = 16.sp,
                    color = SubInk,
                    modifier = Modifier.padding(vertical = 48.dp).align(Alignment.CenterHorizontally)
                )
                else -> {
                    SectionTitle("이 계정으로 로그인한 기기 ${state.devices.size}대")
                    val context = LocalContext.current
                    var pendingRemove by remember { mutableStateOf<DeviceItem?>(null) }
                    var renaming by remember { mutableStateOf(false) }
                    state.devices.forEach {
                        DeviceCard(
                            it,
                            onRemove = if (it.isThisDevice) null else { { pendingRemove = it } },
                            onRename = if (it.isThisDevice) { { renaming = true } } else null
                        )
                    }
                    if (renaming) {
                        val current = state.devices.firstOrNull { it.isThisDevice }?.deviceName ?: ""
                        RenameDeviceDialog(
                            current = current,
                            onDismiss = { renaming = false },
                            onSave = { name ->
                                renaming = false
                                vm.rename(name) { msg ->
                                    Toast.makeText(context, msg ?: "기기 이름을 바꿨어요", Toast.LENGTH_SHORT).show()
                                }
                            }
                        )
                    }
                    pendingRemove?.let { target ->
                        AlertDialog(
                            onDismissRequest = { pendingRemove = null },
                            title = { Text("이 기기를 삭제할까요?", fontWeight = FontWeight.Bold) },
                            text = { Text("${target.deviceName} 을(를) 계정의 기기 목록에서 지워요. 그 기기에서 다시 로그인하면 다시 등록돼요. 기록은 남아요.") },
                            // 버튼 순서: 예(왼쪽) / 아니요(오른쪽) - 질문형 확인창은 전부 예/아니요
                            dismissButton = {
                                TextButton(onClick = {
                                    vm.remove(target.deviceId) { err ->
                                        Toast.makeText(context, err ?: "기기를 삭제했어요", Toast.LENGTH_SHORT).show()
                                    }
                                    pendingRemove = null
                                }) { Text("예", color = OverRed) }
                            },
                            confirmButton = { TextButton(onClick = { pendingRemove = null }) { Text("아니요") } }
                        )
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}

// 이 기기 이름 바꾸기: 1~20자. 서버 스펙에 deviceName 길이 제한은 없지만 카드 한 줄에 들어가게 20자로 막는다.
@Composable
private fun RenameDeviceDialog(current: String, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var name by remember { mutableStateOf(current) }
    var over by remember { mutableStateOf(false) }
    val trimmed = name.trim()
    val valid = trimmed.isNotEmpty() && trimmed.length <= 20
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("이 기기 이름", fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { v -> acceptWithin(20, v, { name = it }, { over = it }) },
                    singleLine = true,
                    placeholder = { Text("예: 내 폰, 거실 태블릿") },
                    isError = over,
                    supportingText = overLimitHint(over, "기기 이름은 20자까지만 입력할 수 있어요"),
                    modifier = Modifier.fillMaxWidth()
                )
                Text("다른 기기와 그룹원 화면에도 이 이름으로 보여요 (1~20자)", fontSize = 12.sp, color = SubInk)
            }
        },
        // 버튼 순서: 저장(왼쪽) / 취소(오른쪽)
        dismissButton = { TextButton(onClick = { onSave(trimmed) }, enabled = valid && trimmed != current) { Text("저장") } },
        confirmButton = { TextButton(onClick = onDismiss) { Text("취소") } }
    )
}

@Composable
private fun DeviceCard(device: DeviceItem, onRemove: (() -> Unit)? = null, onRename: (() -> Unit)? = null) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = CardBg
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = device.deviceName,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold,
                    color = Ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                if (device.isThisDevice) {
                    Spacer(Modifier.width(8.dp))
                    StatusBadge(text = "이 기기", fg = InfoBlue, bg = Color(0xFFE3F2FD))
                }
                // 이 기기만 이름 변경 가능 (다른 기기 이름은 그 기기에서)
                if (onRename != null) {
                    Spacer(Modifier.width(4.dp))
                    IconButton(onClick = onRename, modifier = Modifier.size(32.dp)) {
                        Icon(Icons.Filled.Edit, contentDescription = "이름 바꾸기", tint = SubInk, modifier = Modifier.size(18.dp))
                    }
                }
            }

            // 마지막 접속: 로그아웃한 기기는 로그아웃 시각을 대신 보여 준다
            val loggedOutAt = device.loggedOutAt
            Text(
                // 서버의 lastSeenAt 은 앱 시작, 10분 주기 heartbeat 때만 갱신돼 최대 10분 늦다.
                // 이 기기는 지금 보고 있으니 "지금 사용 중", 다른 기기는 11분 안이면 "접속 중" 으로 표시.
                text = when {
                    loggedOutAt != null -> "로그아웃 ${formatDateTime(loggedOutAt)}"
                    device.isThisDevice -> "지금 사용 중"
                    // 생존 신호는 앱 화면이 아니라 보호 서비스가 보낸다 - 앱을 닫아도 계속 오므로 "접속 중" 이 아니라
                    // "보호 중"(= 이 기기에서 Short-Cut 이 동작하고 있음) 으로 표시한다.
                    device.lastSeenAt != null && TrustedClock.now() - device.lastSeenAt < 11 * 60_000L ->
                        "보호 중 · ${formatAgo(device.lastSeenAt)} 확인"
                    else -> "마지막 접속 ${formatAgo(device.lastSeenAt)}"
                },
                fontSize = 14.sp,
                color = SubInk
            )

            // 상태 배지: 문제가 있을 때만 (로그아웃 / 권한 꺼짐)
            if (loggedOutAt != null || !device.permissionsOk) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (loggedOutAt != null) StatusBadge("로그아웃됨", fg = Color(0xFF616161), bg = Color(0xFFE0E0E0))
                    if (!device.permissionsOk) StatusBadge("권한 꺼짐", fg = OverRed, bg = OverRedBg)
                }
            }
            // 다른 기기만 삭제 가능 (이 기기는 로그아웃으로)
            if (onRemove != null) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = onRemove) { Text("삭제", color = OverRed, fontSize = 13.sp) }
                }
            }
        }
    }
}

@Composable
private fun StatusBadge(text: String, fg: Color, bg: Color) {
    Surface(shape = RoundedCornerShape(6.dp), color = bg) {
        Text(
            text = text,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            color = fg,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
        )
    }
}

private fun formatAgo(ms: Long?): String {
    if (ms == null) return "기록 없음"
    val diffMin = ((TrustedClock.now() - ms) / 60_000L).coerceAtLeast(0)
    return when {
        diffMin < 1 -> "방금"
        diffMin < 60 -> "${diffMin}분 전"
        diffMin < 24 * 60 -> "${diffMin / 60}시간 전"
        else -> "${diffMin / (24 * 60)}일 전"
    }
}

// "9/11 23:41" 형식
private fun formatDateTime(ms: Long): String =
    SimpleDateFormat("M/d HH:mm", Locale.KOREA).format(Date(ms))
