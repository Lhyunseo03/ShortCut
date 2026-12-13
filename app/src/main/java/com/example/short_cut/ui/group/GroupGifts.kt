// 선물
// 선물 카드(등록, 구매, 받았어요)와 선물 입력 칸.
package com.example.short_cut.ui.group

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.short_cut.api.GIFT_NAME_MAX
import com.example.short_cut.api.GIFT_PRICE_DIGITS
import com.example.short_cut.api.GIFT_PRICE_MAX
import com.example.short_cut.api.GroupGift
import com.example.short_cut.api.GroupMember
import com.example.short_cut.api.GroupResult
import com.example.short_cut.api.buyGift
import com.example.short_cut.api.confirmGiftReceived
import com.example.short_cut.api.saveMyGift
import com.example.short_cut.ui.common.acceptWithin
import com.example.short_cut.ui.common.overLimitHint
import com.example.short_cut.ui.theme.CardBg
import com.example.short_cut.ui.theme.InfoBlue
import com.example.short_cut.ui.theme.Ink
import com.example.short_cut.ui.theme.OverRed
import com.example.short_cut.ui.theme.SubInk
import kotlinx.coroutines.launch

private fun pts(n: Int): String = "%,d점".format(n)

// ---- 선물 카드 (POINTS_API.md 11번) ----
// 적립 포인트(받은 벌금통 누적)로 그룹원이 건 선물을 산다. 선물은 글(이름/가격)뿐이고 실제 전달은 사람끼리 직접.
//  - 내 선물: 없으면 "선물 걸기", 있으면 이름/가격과 "수정". 팔린 뒤엔 "새 선물 걸기" (선택)
//  - 다른 구성원 선물: 가격순. "사기" 는 참가 중 + 선물을 건 적 있음 + 적립이 충분할 때만
//  - 주고받는 중: 산 사람에게 "받았어요", 판 사람에게 "전달해 주세요"
// 서버가 /gifts 를 주기 전에는 호출부가 이 카드를 그리지 않는다.
@Composable
internal fun GiftCard(
    groupId: String,
    members: List<GroupMember>,
    myId: String?,
    gifts: List<GroupGift>,
    onChanged: () -> Unit      // 등록/구매/받았어요 뒤: 호출부가 그룹 정보(적립 포인트)와 선물 목록을 다시 받는다
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val me = members.firstOrNull { it.userId == myId }
    val saved = me?.savedPoints ?: 0
    // 서버가 giftRegistered 를 안 주면 목록에 내 선물이 있는지로 판단
    val registered = me?.giftRegistered ?: gifts.any { it.ownerId == myId }
    val waiting = me?.waiting == true
    val myOpen = gifts.firstOrNull { it.ownerId == myId && it.status == "open" }
    val everSold = gifts.any { it.ownerId == myId && it.status != "open" }
    val others = gifts.filter { it.status == "open" && it.ownerId != myId }.sortedBy { it.price }
    // 주고받는 중: 그룹을 나간 사람이 낀 선물은 정리해서 보여 준다.
    // 12/4 부터는 서버가 탈퇴할 때 직접 정리한다 (환불, 되돌림, POINTS_API.md 11-8번). 아래는 그 전에 남은 기록용.
    //  - 산 사람이 나갔으면: 줄 사람이 없으니 아무에게도 안 보인다
    //  - 판 사람이 나갔으면: 산 사람에게만 보인다 ("○○ 님이 그룹을 나갔어요")
    val memberIds = members.map { it.userId }.toSet()
    val moving = gifts.filter { it.status == "sold" }
        .filter { g ->
            if (memberIds.isEmpty()) return@filter true                       // 구성원 목록을 못 받았으면 거르지 않는다
            val buyerHere = g.buyerId == null || g.buyerId in memberIds
            val ownerHere = !g.ownerLeft && g.ownerId in memberIds
            buyerHere && (ownerHere || g.buyerId == myId)
        }
        .sortedByDescending { it.soldAt ?: 0L }
    val done = gifts.filter { it.status == "received" }.sortedByDescending { it.receivedAt ?: 0L }.take(3)

    var editing by remember { mutableStateOf(false) }
    var buying by remember { mutableStateOf<GroupGift?>(null) }
    var receiving by remember { mutableStateOf<GroupGift?>(null) }
    var busy by remember { mutableStateOf(false) }

    fun run(okMessage: String, close: () -> Unit, call: suspend () -> GroupResult<Unit>) {
        busy = true
        scope.launch {
            val res = call()
            busy = false
            Toast.makeText(context, res.error ?: okMessage, Toast.LENGTH_SHORT).show()
            close()
            if (res.error == null) onChanged()
        }
    }

    Surface(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp), color = CardBg) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("선물", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = Ink)
                Text("내 적립 ${pts(saved)}", fontSize = 12.sp, color = SubInk)
            }
            when {
                waiting && !registered -> Text("선물을 걸면 다음 월요일부터 참가해요", fontSize = 12.sp, color = InfoBlue)
                waiting -> Text("선물을 걸었어요. 다음 월요일부터 참가해요", fontSize = 12.sp, color = InfoBlue)
                !registered -> Text("선물을 걸어야 다른 선물을 살 수 있어요", fontSize = 12.sp, color = InfoBlue)
            }

            // 내 선물
            if (myOpen != null) {
                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("내 선물", fontSize = 11.sp, color = SubInk)
                        Text(myOpen.name, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = Ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Text(pts(myOpen.price), fontSize = 13.sp, color = Ink)
                    TextButton(enabled = !busy, onClick = { editing = true }) { Text("수정") }
                }
            } else {
                OutlinedButton(
                    onClick = { editing = true },
                    enabled = !busy,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(10.dp)
                ) { Text(if (everSold) "새 선물 걸기" else "선물 걸기", fontWeight = FontWeight.SemiBold, color = Ink) }
            }

            HorizontalDivider(color = Color(0xFFE0E0E0))
            if (others.isEmpty()) {
                Text("다른 구성원이 건 선물이 아직 없어요", fontSize = 12.sp, color = SubInk)
            }
            others.forEach { g ->
                val short = g.price - saved
                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(g.name, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = Ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            g.ownerNickname + if (registered && !waiting && short > 0) " · ${pts(short)} 더 필요" else "",
                            fontSize = 11.sp, color = SubInk, maxLines = 1, overflow = TextOverflow.Ellipsis
                        )
                    }
                    Text(pts(g.price), fontSize = 13.sp, color = Ink)
                    Spacer(Modifier.width(8.dp))
                    Button(
                        onClick = { buying = g },
                        enabled = !busy && registered && !waiting && short <= 0,
                        modifier = Modifier.height(34.dp),
                        contentPadding = PaddingValues(horizontal = 14.dp),
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Ink)
                    ) { Text("사기", fontSize = 13.sp, fontWeight = FontWeight.Bold) }
                }
            }

            if (moving.isNotEmpty()) {
                HorizontalDivider(color = Color(0xFFE0E0E0))
                Text("주고받는 중", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = Ink)
                moving.forEach { g ->
                    val buyer = g.buyerNickname ?: "구성원"
                    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(g.name, fontSize = 14.sp, color = Ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            when {
                                g.ownerId == myId -> Text("$buyer 님이 가져갔어요. 전달해 주세요", fontSize = 11.sp, color = OverRed)
                                g.buyerId == myId && (g.ownerLeft || (memberIds.isNotEmpty() && g.ownerId !in memberIds)) ->
                                    Text("${g.ownerNickname} 님이 그룹을 나갔어요", fontSize = 11.sp, color = OverRed)
                                g.buyerId == myId -> Text("${g.ownerNickname} 님이 전달할 거예요", fontSize = 11.sp, color = SubInk)
                                else -> Text("${g.ownerNickname} → $buyer · 전달 중", fontSize = 11.sp, color = SubInk)
                            }
                        }
                        if (g.buyerId == myId) {
                            Button(
                                onClick = { receiving = g },
                                enabled = !busy,
                                modifier = Modifier.height(34.dp),
                                contentPadding = PaddingValues(horizontal = 12.dp),
                                shape = RoundedCornerShape(10.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = InfoBlue)
                            ) { Text("받았어요", fontSize = 13.sp, fontWeight = FontWeight.Bold) }
                        }
                    }
                }
            }

            if (done.isNotEmpty()) {
                HorizontalDivider(color = Color(0xFFE0E0E0))
                done.forEach { g ->
                    Text(
                        "${g.ownerNickname} → ${g.buyerNickname ?: "구성원"} · ${g.name} · 전달 완료",
                        fontSize = 11.sp, color = SubInk, maxLines = 1, overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }

    if (editing) {
        GiftEditDialog(
            current = myOpen, busy = busy,
            onDismiss = { editing = false },
            onSave = { name, price ->
                run(if (myOpen == null) "선물을 걸었어요" else "선물을 고쳤어요", { editing = false }) { saveMyGift(groupId, name, price) }
            }
        )
    }

    buying?.let { g ->
        AlertDialog(
            onDismissRequest = { if (!busy) buying = null },
            title = { Text("이 선물을 살까요?", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(g.name, fontSize = 16.sp, fontWeight = FontWeight.Bold, color = Ink)
                    Text("적립 포인트 ${pts(g.price)}을 써요. 남는 포인트는 ${pts(saved - g.price)}이에요.", fontSize = 14.sp, color = Ink)
                    Text("선물은 ${g.ownerNickname} 님이 직접 전달해요. 산 뒤에는 취소할 수 없어요.", fontSize = 13.sp, color = SubInk)
                }
            },
            // 버튼 순서: 예(왼쪽) / 아니요(오른쪽) - AlertDialog 는 dismissButton 을 왼쪽에 그린다
            dismissButton = {
                TextButton(enabled = !busy, onClick = {
                    run("선물을 샀어요. ${g.ownerNickname} 님에게 알림을 보냈어요", { buying = null }) { buyGift(groupId, g.giftId) }
                }) { Text(if (busy) "사는 중…" else "예") }
            },
            confirmButton = { TextButton(enabled = !busy, onClick = { buying = null }) { Text("아니요") } }
        )
    }

    receiving?.let { g ->
        AlertDialog(
            onDismissRequest = { if (!busy) receiving = null },
            title = { Text("선물을 받았나요?", fontWeight = FontWeight.Bold) },
            text = { Text("${g.ownerNickname} 님에게 '${g.name}'을 받았으면 예를 눌러 주세요. 전달 완료로 표시돼요.", fontSize = 14.sp, color = Ink) },
            dismissButton = {
                TextButton(enabled = !busy, onClick = {
                    run("전달 완료로 표시했어요", { receiving = null }) { confirmGiftReceived(groupId, g.giftId) }
                }) { Text(if (busy) "저장 중…" else "예") }
            },
            confirmButton = { TextButton(enabled = !busy, onClick = { receiving = null }) { Text("아니요") } }
        )
    }
}

// 선물 이름/가격 입력칸: 선물 걸기/수정 창, 가입 창, 그룹 만들기 화면이 같이 쓴다.
// 이름 1~30자, 가격 1~9,999,999 (7자리). 상한은 자릿수뿐 (공평함이 아니라 숫자 범위/화면 때문)
internal fun giftInputValid(name: String, price: String): Boolean {
    val p = price.toIntOrNull()
    return name.isNotBlank() && p != null && p in 1..GIFT_PRICE_MAX
}

@Composable
internal fun GiftFields(
    name: String, price: String, enabled: Boolean,
    onName: (String) -> Unit, onPrice: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    var nameOver by remember { mutableStateOf(false) }
    var priceOver by remember { mutableStateOf(false) }
    OutlinedTextField(
        value = name,
        onValueChange = { v -> acceptWithin(GIFT_NAME_MAX, v.replace("\n", " "), onName, { nameOver = it }) },
        label = { Text("선물 이름") },
        placeholder = { Text("예: 메가커피 아메리카노") },
        singleLine = true,
        enabled = enabled,
        isError = nameOver,
        supportingText = overLimitHint(nameOver, "선물 이름은 ${GIFT_NAME_MAX}자까지만 입력할 수 있어요"),
        modifier = modifier
    )
    OutlinedTextField(
        value = price,
        // 숫자만, 앞자리 0 제거, 7자리까지
        onValueChange = { v -> acceptWithin(GIFT_PRICE_DIGITS, v.filter { it.isDigit() }.trimStart('0'), onPrice, { priceOver = it }) },
        label = { Text("가격 (적립 포인트)") },
        singleLine = true,
        enabled = enabled,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        isError = priceOver,
        supportingText = overLimitHint(priceOver, "가격은 ${GIFT_PRICE_DIGITS}자리까지만 입력할 수 있어요"),
        modifier = modifier
    )
}

// 선물 걸기, 수정 창
@Composable
private fun GiftEditDialog(current: GroupGift?, busy: Boolean, onDismiss: () -> Unit, onSave: (String, Int) -> Unit) {
    var name by remember { mutableStateOf(current?.name.orEmpty()) }
    var price by remember { mutableStateOf(current?.price?.toString().orEmpty()) }
    val valid = giftInputValid(name, price)

    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text(if (current == null) "선물 걸기" else "선물 수정", fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("구성원이 적립 포인트로 살 수 있는 선물이에요. 팔리면 직접 전달해 주세요.", fontSize = 13.sp, color = SubInk)
                GiftFields(name, price, enabled = !busy, onName = { name = it }, onPrice = { price = it })
            }
        },
        // 긍정 버튼(저장)을 왼쪽에: AlertDialog 는 dismissButton 을 왼쪽에 그린다
        dismissButton = {
            TextButton(enabled = valid && !busy, onClick = { onSave(name.trim(), price.toIntOrNull() ?: return@TextButton) }) {
                Text(if (busy) "저장 중…" else "저장")
            }
        },
        confirmButton = { TextButton(enabled = !busy, onClick = onDismiss) { Text("취소") } }
    )
}
