// 공통 UI 조각
// 섹션 제목, 한도 입력 줄(-/+ 버튼), 글자 수 제한 안내, 로딩 표시.
package com.example.short_cut.ui.common

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.short_cut.ui.theme.Ink
import com.example.short_cut.ui.theme.OverRed
import com.example.short_cut.ui.theme.SubInk

@Composable
internal fun SectionTitle(text: String) {
    Text(
        text = text,
        fontSize = 14.sp,
        fontWeight = FontWeight.SemiBold,
        color = SubInk
    )
}

// ---- 글자수 제한 입력칸 공통 ----
// 제한까지만 받아들이고, 넘겨서 치려고 하면 over 를 켜서 빨간 안내를 띄운다. 지워서 제한 안으로 오면 꺼진다.
//   var over by remember { mutableStateOf(false) }
//   onValueChange = { v -> acceptWithin(20, v, { name = it }, { over = it }) }
//   isError = over, supportingText = overLimitHint(over, "기기 이름은 20자까지만 입력할 수 있어요")
internal fun acceptWithin(max: Int, input: String, onAccept: (String) -> Unit, setOver: (Boolean) -> Unit) {
    if (input.length > max) setOver(true) else { setOver(false); onAccept(input) }
}

internal fun overLimitHint(over: Boolean, message: String): (@Composable () -> Unit)? =
    if (over) { { Text(message, fontSize = 12.sp, color = OverRed) } } else null

// 값을 step 배수로 내림 (최소 minValue). 예전에 직접 입력해서 배수가 아닌 값도 여기서 맞춰진다.
internal fun snapToStep(v: Int, step: Int, minValue: Int): Int =
    ((v / step) * step).coerceAtLeast(minValue)

// 한도 입력. -/+ 버튼으로 step 단위(daily 100 / hourly 10)로만 바꿀 수 있다. minValue 밑으로는 못 내려감
@Composable
internal fun LimitRow(
    label: String,
    value: Int,
    step: Int,
    minValue: Int,
    onChange: (Int) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = label,
            fontSize = 16.sp,
            fontWeight = FontWeight.SemiBold,
            color = Ink
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            // - : 한 칸 아래 배수로 (예: 150 -> 100)
            StepButton(symbol = "−", enabled = value > minValue) {
                onChange((((value - 1) / step) * step).coerceAtLeast(minValue))
            }
            Text(
                text = "${value}회",
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
                color = Ink,
                textAlign = TextAlign.Center,
                modifier = Modifier.widthIn(min = 72.dp).padding(horizontal = 4.dp)
            )
            // + : 한 칸 위 배수로 (예: 150 -> 200)
            StepButton(symbol = "＋", enabled = true) {
                onChange(((value / step) + 1) * step)
            }
        }
    }
}

// 한도 -/+ 버튼. 못 누를 때는 흐리게
@Composable
internal fun StepButton(symbol: String, enabled: Boolean, onClick: () -> Unit) {
    Surface(
        modifier = Modifier
            .size(40.dp)
            .clickable(enabled = enabled, onClick = onClick),
        shape = RoundedCornerShape(8.dp),
        color = if (enabled) Ink else Color(0xFFE0E0E0)
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(
                text = symbol,
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold,
                color = if (enabled) Color.White else Color(0xFFAAAAAA)
            )
        }
    }
}

// isExceeded=true 이면 값이 빨간색으로 표시됨 (오늘 목표 초과 강조용)
@Composable
internal fun CountRow(label: String, value: Int, isExceeded: Boolean = false) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(text = label, fontSize = 16.sp, color = Ink)
        Text(
            text = "$value 회",
            fontSize = 16.sp,
            fontWeight = FontWeight.Bold,
            color = if (isExceeded) OverRed else Ink
        )
    }
}

// 통계 로딩 스피너
@Composable
internal fun StatsLoadingSpinner(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        CircularProgressIndicator(
            modifier = Modifier.size(36.dp),
            strokeWidth = 3.dp,
            color = Color(0xFF4FC3F7)
        )
    }
}

@Composable
internal fun InfoRow(label: String, value: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(text = label, fontSize = 15.sp, color = Ink)
        Text(text = value, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = Ink)
    }
}
