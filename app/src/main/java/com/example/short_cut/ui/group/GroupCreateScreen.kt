// 그룹 만들기 화면
// 이름, 한도, 찬성 비율, 내 선물.
package com.example.short_cut.ui.group

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.short_cut.api.VOTE_THRESHOLDS
import com.example.short_cut.api.createGroup
import com.example.short_cut.api.explicitNickname
import com.example.short_cut.ui.common.LimitRow
import com.example.short_cut.ui.common.SectionTitle
import com.example.short_cut.ui.common.acceptWithin
import com.example.short_cut.ui.common.overLimitHint
import com.example.short_cut.ui.theme.Ink
import com.example.short_cut.ui.theme.OverRed
import com.example.short_cut.ui.theme.SubInk
import kotlinx.coroutines.launch

// ---- 그룹 만들기 ----
@Composable
internal fun GroupCreateScreen(onBack: () -> Unit, onCreated: (String) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var name by remember { mutableStateOf("") }
    var nameOver by remember { mutableStateOf(false) }
    var description by remember { mutableStateOf("") }
    var descOver by remember { mutableStateOf(false) }
    var daily by remember { mutableIntStateOf(200) }
    var hourly by remember { mutableIntStateOf(50) }
    var threshold by remember { mutableIntStateOf(70) }
    var thresholdOpen by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    // 만든 사람도 선물을 하나 걸어야 한다 (스펙 11-7번)
    var giftName by remember { mutableStateOf("") }
    var giftPrice by remember { mutableStateOf("") }

    // 서버 규칙(스펙 2번): hourlyLimit 은 dailyLimit 보다 클 수 없음 - 서버 400 대신 앱에서 먼저 막는다
    val hourlyTooHigh = hourly > daily
    val canSubmit = !busy && name.isNotBlank() && !hourlyTooHigh && giftInputValid(giftName, giftPrice)

    Column(modifier = Modifier.fillMaxSize()) {
        GroupTopBar(title = "그룹 만들기", onBack = onBack)

        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            SectionTitle("그룹 정보")
            OutlinedTextField(
                value = name,
                onValueChange = { v -> acceptWithin(20, v, { name = it; error = null }, { nameOver = it }) },
                label = { Text("이름") },
                singleLine = true,
                enabled = !busy,
                isError = nameOver,
                supportingText = overLimitHint(nameOver, "그룹 이름은 20자까지만 입력할 수 있어요"),
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = description,
                onValueChange = { v -> acceptWithin(50, v.replace("\n", " "), { description = it }, { descOver = it }) },
                label = { Text("소개 한 줄") },
                singleLine = true,
                enabled = !busy,
                isError = descOver,
                supportingText = overLimitHint(descOver, "소개는 50자까지만 입력할 수 있어요"),
                modifier = Modifier.fillMaxWidth()
            )

            HorizontalDivider(color = Color(0xFFEEEEEE))

            // 개인 한도 설정 화면과 같은 스테퍼 (daily 100 단위 / hourly 10 단위)
            SectionTitle("초기 한도")
            LimitRow(label = "일간 한도", value = daily, step = 100, minValue = 100, onChange = { daily = it })
            LimitRow(label = "시간당 한도", value = hourly, step = 10, minValue = 10, onChange = { hourly = it })
            if (hourlyTooHigh) {
                Text("시간당 한도는 일간 한도보다 클 수 없어요", fontSize = 13.sp, color = OverRed)
            }

            HorizontalDivider(color = Color(0xFFEEEEEE))

            SectionTitle("한도 변경 찬성률")
            Box {
                OutlinedButton(
                    onClick = { thresholdOpen = true },
                    enabled = !busy,
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("${threshold}% 이상 찬성 시 통과", color = Ink, modifier = Modifier.weight(1f))
                    Icon(Icons.Filled.ArrowDropDown, contentDescription = null, tint = Ink)
                }
                DropdownMenu(expanded = thresholdOpen, onDismissRequest = { thresholdOpen = false }) {
                    VOTE_THRESHOLDS.forEach { t ->
                        DropdownMenuItem(
                            text = { Text("${t}%") },
                            onClick = { threshold = t; thresholdOpen = false }
                        )
                    }
                }
            }
            Text(
                text = "그룹을 만든 뒤에는 한도를 투표로만 바꿀 수 있어요. 만든 사람도 다른 구성원과 권한이 같아요.",
                fontSize = 13.sp,
                color = SubInk
            )

            HorizontalDivider(color = Color(0xFFEEEEEE))

            SectionTitle("내 선물")
            Text(
                text = "구성원은 모두 선물을 하나씩 걸어요. 다른 구성원이 적립 포인트로 살 수 있고, 팔리면 직접 전달해요.",
                fontSize = 13.sp,
                color = SubInk
            )
            GiftFields(
                giftName, giftPrice, enabled = !busy,
                onName = { giftName = it; error = null }, onPrice = { giftPrice = it; error = null },
                modifier = Modifier.fillMaxWidth()
            )
            error?.let { Text(it, fontSize = 14.sp, color = OverRed) }
            Spacer(Modifier.height(8.dp))
        }

        Box(modifier = Modifier.padding(horizontal = 24.dp, vertical = 16.dp)) {
            Button(
                onClick = {
                    busy = true
                    error = null
                    scope.launch {
                        val res = createGroup(
                            name.trim(), description.trim(), daily, hourly, threshold, explicitNickname(context),
                            giftName = giftName.trim(), giftPrice = giftPrice.toIntOrNull()
                        )
                        val gid = res.value
                        busy = false
                        if (gid != null) {
                            Toast.makeText(context, "그룹을 만들었어요", Toast.LENGTH_SHORT).show()
                            onCreated(gid)
                        } else {
                            error = res.error
                        }
                    }
                },
                enabled = canSubmit,
                modifier = Modifier.fillMaxWidth().height(52.dp),
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Ink)
            ) { Text(if (busy) "만드는 중…" else "만들기", fontWeight = FontWeight.Bold) }
        }
    }
}
