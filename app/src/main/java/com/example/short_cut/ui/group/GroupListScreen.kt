// 그룹 목록 화면
// 내 그룹 카드, 초대 코드로 참여(그룹 미리보기 -> 선물 걸기).
package com.example.short_cut.ui.group

import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.short_cut.api.GroupSummary
import com.example.short_cut.api.InviteInfo
import com.example.short_cut.api.MAX_GROUPS_DEFAULT
import com.example.short_cut.api.accountTodayCount
import com.example.short_cut.api.explicitNickname
import com.example.short_cut.api.fetchGroups
import com.example.short_cut.api.fetchInvite
import com.example.short_cut.api.joinGroup
import com.example.short_cut.api.saveWaitingGroups
import com.example.short_cut.db.AppDatabase
import com.example.short_cut.db.GroupLimit
import com.example.short_cut.ui.common.InfoRow
import com.example.short_cut.ui.theme.CardBg
import com.example.short_cut.ui.theme.InfoBlue
import com.example.short_cut.ui.theme.Ink
import com.example.short_cut.ui.theme.OkGreen
import com.example.short_cut.ui.theme.OverRed
import com.example.short_cut.ui.theme.SubInk
import kotlinx.coroutines.launch

// ---- 그룹 목록 ----
@Composable
internal fun GroupListScreen(onCreate: () -> Unit, onOpen: (String) -> Unit) {
    val context = LocalContext.current
    val db = remember { AppDatabase.getDatabase(context) }

    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var groups by remember { mutableStateOf<List<GroupSummary>>(emptyList()) }
    var maxGroups by remember { mutableIntStateOf(MAX_GROUPS_DEFAULT) }
    var localToday by remember { mutableIntStateOf(0) }
    var reloadKey by remember { mutableIntStateOf(0) }
    var showJoin by remember { mutableStateOf(false) }
    // 초대 링크로 받은 코드: 있으면 참여 창을 그 코드로 바로 연다
    var joinInitialCode by remember { mutableStateOf("") }
    val pendingInviteCode = PendingInvite.code.value
    LaunchedEffect(pendingInviteCode) {
        if (pendingInviteCode != null) {
            joinInitialCode = pendingInviteCode
            showJoin = true
            PendingInvite.code.value = null   // 한 번만 소비
        }
    }

    LaunchedEffect(reloadKey) {
        loading = true
        error = null
        // 서버가 myTodayCount 를 안 주면 계정 전체 기준 오늘 카운트(홈 탭과 같은 값)로 대체
        localToday = accountTodayCount(context)

        val res = fetchGroups()
        val list = res.value
        if (list != null) {
            groups = list.groups
            maxGroups = list.maxGroups
            // 그룹 한도 캐시 갱신: 접근성 서비스가 쇼츠 시청 중 "그룹 한도 초과" 판단에 사용
            db.groupLimitDao().replaceAll(list.groups.map {
                GroupLimit(groupId = it.groupId, name = it.name, dailyLimit = it.dailyLimit, hourlyLimit = it.hourlyLimit)
            })
            // 대기 중인 그룹(주중 가입) - 접근성 서비스가 그룹 팝업 문구("점수 안 깎여요")에 쓴다
            saveWaitingGroups(context, list.groups.filter { it.myWaiting }.map { it.groupId }.toSet())
        } else {
            error = res.error
        }
        loading = false
    }

    val atMax = groups.size >= maxGroups

    Column(modifier = Modifier.fillMaxSize()) {
        GroupTopBar(title = "그룹", onBack = null)

        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            when {
                loading -> LoadingState("그룹 목록을 불러오는 중…")
                error != null -> ErrorWithRetry(error!!) { reloadKey++ }
                groups.isEmpty() -> EmptyState(
                    title = "아직 참여한 그룹이 없어요",
                    hint = "아래에서 그룹을 만들거나, 친구에게 받은 초대 코드로 참여해 보세요"
                )
                else -> groups.forEach { g ->
                    GroupCard(group = g, myToday = g.myTodayCount ?: localToday, onClick = { onOpen(g.groupId) })
                }
            }
            Spacer(Modifier.height(4.dp))
        }

        // 하단 고정 버튼
        Column(modifier = Modifier.padding(horizontal = 24.dp, vertical = 16.dp)) {
            if (atMax && !loading && error == null) {
                Text(
                    text = "그룹은 최대 ${maxGroups}개까지 참여할 수 있어요",
                    fontSize = 13.sp,
                    color = SubInk,
                    modifier = Modifier.padding(bottom = 8.dp)
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Button(
                    onClick = onCreate,
                    enabled = !loading && !atMax,
                    modifier = Modifier.weight(1f).height(52.dp),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Ink)
                ) { Text("+ 그룹 만들기", fontWeight = FontWeight.Bold) }
                OutlinedButton(
                    onClick = { showJoin = true },
                    enabled = !loading && !atMax,
                    modifier = Modifier.weight(1f).height(52.dp),
                    shape = RoundedCornerShape(12.dp)
                ) { Text("코드로 참여", fontWeight = FontWeight.Bold, color = Ink) }
            }
        }
    }

    if (showJoin) {
        JoinByCodeDialog(
            initialCode = joinInitialCode,
            onDismiss = { showJoin = false; joinInitialCode = "" },
            onJoined = { gid ->
                showJoin = false
                onOpen(gid)
            }
        )
    }
}

@Composable
private fun GroupCard(group: GroupSummary, myToday: Int, onClick: () -> Unit) {
    val over = group.dailyLimit > 0 && myToday >= group.dailyLimit
    val progress = if (group.dailyLimit > 0) (myToday.toFloat() / group.dailyLimit).coerceIn(0f, 1f) else 0f
    Surface(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
        shape = RoundedCornerShape(16.dp),
        color = CardBg
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = group.name,
                    fontSize = if (group.name.length > 12) 15.sp else 17.sp,
                    fontWeight = FontWeight.Bold,
                    color = Ink,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Text(text = "${group.memberCount}/${group.maxMembers}", fontSize = 14.sp, color = SubInk)
            }
            Spacer(Modifier.height(12.dp))
            LinearProgressIndicator(
                progress = { progress },
                modifier = Modifier.fillMaxWidth().height(8.dp),
                color = if (over) OverRed else OkGreen,
                trackColor = Color(0xFFE0E0E0)
            )
            Spacer(Modifier.height(6.dp))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(
                    text = "오늘 ${myToday}회 / 그룹 일간 한도 ${group.dailyLimit}회",
                    fontSize = 13.sp,
                    color = if (over) OverRed else SubInk
                )
                // 이번 주 포인트: 서버가 myPoints 를 주면. null 이면서 키가 있으면 대기 중
                // 그 아래 적립 포인트(받은 벌금통 누적, POINTS_API.md 2-4번) - 0 보다 클 때만
                Column(horizontalAlignment = Alignment.End) {
                    when {
                        group.myWaiting -> Text("다음 주부터 참가", fontSize = 12.sp, color = InfoBlue)
                        group.myPoints != null -> Text("${group.myPoints}점", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = Ink)
                    }
                    group.mySavedPoints?.takeIf { it > 0 }?.let { saved ->
                        Text("적립 ${saved}점", fontSize = 11.sp, color = InfoBlue)
                    }
                }
            }
        }
    }
}

// 코드 입력 -> GET /invites/{code} 로 그룹 정보 확인 -> 참여(POST /groups/join)
@Composable
private fun JoinByCodeDialog(initialCode: String = "", onDismiss: () -> Unit, onJoined: (String) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var code by remember { mutableStateOf(initialCode) }
    var invite by remember { mutableStateOf<InviteInfo?>(null) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    // 가입할 때 선물 필수 (스펙 11-7번) - 미리보기 다음에 선물을 적는 둘째 화면을 거친다
    var giftStep by remember { mutableStateOf(false) }
    var giftName by remember { mutableStateOf("") }
    var giftPrice by remember { mutableStateOf("") }

    // 초대 링크로 들어온 경우: 코드가 이미 있으니 그룹 미리보기까지 바로 불러온다
    LaunchedEffect(initialCode) {
        if (initialCode.length == 6) {
            busy = true
            val res = fetchInvite(initialCode)
            invite = res.value
            error = res.error
            busy = false
        }
    }

    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text(if (invite == null) "코드로 참여" else if (giftStep) "선물 걸기" else "이 그룹에 참여할까요?", fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val info = invite
                if (info == null) {
                    OutlinedTextField(
                        value = code,
                        // 6자리 영문/숫자 대문자만
                        onValueChange = { v ->
                            code = v.uppercase().filter { it.isLetterOrDigit() }.take(6)
                            error = null
                        },
                        label = { Text("초대 코드 6자리") },
                        singleLine = true,
                        enabled = !busy,
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters)
                    )
                } else if (giftStep) {
                    Text("참여하려면 선물을 하나 걸어야 해요. 구성원이 적립 포인트로 살 수 있고, 팔리면 직접 전달해요.", fontSize = 13.sp, color = SubInk)
                    // 다른 구성원이 걸어 둔 선물 - 보고 내 선물과 가격을 정할 수 있게 (최대 5개)
                    if (info.gifts.isNotEmpty()) {
                        Text("이 그룹의 선물", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = Ink)
                        info.gifts.sortedBy { it.price }.take(5).forEach { g ->
                            Row(modifier = Modifier.fillMaxWidth()) {
                                Text("${g.name} · ${g.ownerNickname}", fontSize = 12.sp, color = SubInk, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                Text("%,d점".format(g.price), fontSize = 12.sp, color = Ink)
                            }
                        }
                        if (info.gifts.size > 5) Text("외 ${info.gifts.size - 5}개", fontSize = 11.sp, color = SubInk)
                    }
                    GiftFields(giftName, giftPrice, enabled = !busy, onName = { giftName = it; error = null }, onPrice = { giftPrice = it; error = null })
                } else {
                    Text(info.group.name, fontSize = 17.sp, fontWeight = FontWeight.Bold, color = Ink)
                    if (info.group.description.isNotBlank()) {
                        Text(info.group.description, fontSize = 14.sp, color = SubInk)
                    }
                    // 미리보기 응답에 한도/찬성률이 없으면(0) 그 줄은 숨긴다
                    if (info.group.dailyLimit > 0) {
                        InfoRow("한도", "일 ${info.group.dailyLimit} / 시 ${info.group.hourlyLimit}")
                    }
                    if (info.group.voteThreshold > 0) InfoRow("찬성률", "${info.group.voteThreshold}%")
                    InfoRow("인원", "${info.group.memberCount}/${info.group.maxMembers}")
                    if (info.isFull) Text("정원이 찼어요", fontSize = 13.sp, color = OverRed)
                    if (info.giftRequired) Text("참여하려면 선물을 하나 걸어야 해요", fontSize = 13.sp, color = InfoBlue)
                }
                error?.let { Text(it, fontSize = 13.sp, color = OverRed) }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !busy && code.length == 6 && invite?.isFull != true && (!giftStep || giftInputValid(giftName, giftPrice)),
                onClick = {
                    busy = true
                    error = null
                    scope.launch {
                        val info = invite
                        if (info == null) {
                            val res = fetchInvite(code)
                            invite = res.value
                            error = res.error
                        } else if (info.giftRequired && !giftStep) {
                            giftStep = true   // 미리보기 -> 선물 적는 화면 (서버 호출 없음)
                        } else {
                            val res = joinGroup(
                                code, explicitNickname(context),   // 직접 정한 닉네임만 (없으면 서버가 기존 값/구글 이름 사용)
                                giftName = giftName.trim().takeIf { giftStep }, giftPrice = giftPrice.toIntOrNull().takeIf { giftStep }
                            )
                            val joined = res.value
                            if (joined != null) {
                                // 이미 멤버면 그 그룹 화면으로 보내되, 새로 가입한 게 아니라는 걸 알려 준다
                                Toast.makeText(
                                    context,
                                    when {
                                        joined.alreadyMember -> "이미 참여 중인 그룹이에요"
                                        !joined.giftSaved -> "참여했어요. 선물은 그룹 화면에서 다시 걸어 주세요"
                                        else -> "그룹에 참여했어요"
                                    },
                                    Toast.LENGTH_SHORT
                                ).show()
                                onJoined(joined.groupId)
                            } else error = res.error
                        }
                        busy = false
                    }
                }
            ) { Text(if (busy) "확인 중…" else if (invite == null) "확인" else if (invite?.giftRequired == true && !giftStep) "다음" else "참여") }
        },
        dismissButton = { TextButton(enabled = !busy, onClick = onDismiss) { Text("취소") } }
    )
}
