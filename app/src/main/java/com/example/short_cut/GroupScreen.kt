package com.example.short_cut

import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.short_cut.db.AppDatabase
import com.example.short_cut.db.GroupLimit
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

// ─────────────────────────────────────────────────────────────────────────
// 그룹 탭 — 그룹 목록 / 그룹 만들기 / 그룹 상세
// (한도 변경 투표 · 넛지 · 구성원 상세는 아직 없음)
// ─────────────────────────────────────────────────────────────────────────

private val Ink = Color(0xFF1A1A1A)
private val SubInk = Color(0xFF888888)
private val OverRed = Color(0xFFC62828)
private val OverRedBg = Color(0xFFFFEBEE)
private val OkGreen = Color(0xFF2E7D32)
private val OkGreenBg = Color(0xFFE8F5E9)
private val CardBg = Color(0xFFF7F7F7)

// 초대 딥링크(shortcut://join?code=...)로 받은 코드. MainActivity 가 넣고, 그룹 목록 화면이 꺼내 "코드로 참여" 창을 연다.
// 로그인 · 권한 설정을 거치는 동안에도 남아 있도록 화면 상태가 아니라 프로세스 단위로 둔다.
internal object PendingInvite {
    val code = mutableStateOf<String?>(null)

    // 영문/숫자 6자리만 받는다 (하이픈 · 소문자가 섞여 와도 정리)
    fun offer(raw: String?) {
        val c = raw.orEmpty().uppercase().filter { it.isLetterOrDigit() }.take(6)
        if (c.length == 6) code.value = c
    }
}

private sealed interface GroupNav {
    data object List : GroupNav
    data object Create : GroupNav
    data class Detail(val groupId: String) : GroupNav
    data class Member(val group: GroupSummary, val row: GroupMember, val isMe: Boolean) : GroupNav
    data class MemberStats(val group: GroupSummary, val row: GroupMember, val isMe: Boolean) : GroupNav
    data class Propose(val group: GroupSummary) : GroupNav
    data class Vote(val group: GroupSummary) : GroupNav
}

@Composable
internal fun GroupTabContent() {
    var nav by remember { mutableStateOf<GroupNav>(GroupNav.List) }
    // 초대 링크로 들어왔으면 목록 화면으로 (거기서 참여 창이 열린다)
    val pendingInvite = PendingInvite.code.value
    LaunchedEffect(pendingInvite) { if (pendingInvite != null) nav = GroupNav.List }
    // 그룹 알림을 눌러 들어왔으면 그 그룹 상세로
    val pendingGroup = PendingGroupOpen.groupId.value
    LaunchedEffect(pendingGroup) {
        if (pendingGroup != null) { nav = GroupNav.Detail(pendingGroup); PendingGroupOpen.groupId.value = null }
    }

    // 시스템 뒤로가기: 상세의 하위 화면이면 상세로, 아니면 목록으로
    fun back() {
        nav = when (val n = nav) {
            is GroupNav.Member -> GroupNav.Detail(n.group.groupId)
            is GroupNav.MemberStats -> GroupNav.Member(n.group, n.row, n.isMe)
            is GroupNav.Propose -> GroupNav.Detail(n.group.groupId)
            is GroupNav.Vote -> GroupNav.Detail(n.group.groupId)
            else -> GroupNav.List
        }
    }
    BackHandler(enabled = nav != GroupNav.List) { back() }

    when (val n = nav) {
        GroupNav.List -> GroupListScreen(
            onCreate = { nav = GroupNav.Create },
            onOpen = { nav = GroupNav.Detail(it) }
        )
        GroupNav.Create -> GroupCreateScreen(
            onBack = { nav = GroupNav.List },
            onCreated = { nav = GroupNav.Detail(it) }
        )
        is GroupNav.Detail -> GroupDetailScreen(
            groupId = n.groupId,
            onBack = { nav = GroupNav.List },
            onOpenMember = { g, row, isMe -> nav = GroupNav.Member(g, row, isMe) },
            onOpenPropose = { g -> nav = GroupNav.Propose(g) },
            onOpenVote = { g -> nav = GroupNav.Vote(g) }
        )
        is GroupNav.Member -> MemberDetailScreen(
            group = n.group, row = n.row, isMe = n.isMe,
            onBack = { back() },
            onOpenStats = { nav = GroupNav.MemberStats(n.group, n.row, n.isMe) }
        )
        is GroupNav.MemberStats -> MemberStatsScreen(group = n.group, row = n.row, isMe = n.isMe, onBack = { back() })
        is GroupNav.Propose -> ProposeScreen(group = n.group, onBack = { back() }, onProposed = { nav = GroupNav.Vote(n.group) })
        is GroupNav.Vote -> VoteScreen(group = n.group, onBack = { back() })
    }
}

// 상단 뒤로가기 + 타이틀 — 설정 하위 화면과 같은 모양
@Composable
private fun GroupTopBar(title: String, onBack: (() -> Unit)?) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.padding(
            start = if (onBack != null) 8.dp else 24.dp, end = 24.dp, top = 16.dp, bottom = 16.dp
        )
    ) {
        if (onBack != null) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "뒤로")
            }
        }
        Text(
            text = title,
            fontSize = if (title.length > 12) 18.sp else 22.sp,
            fontWeight = FontWeight.ExtraBold,
            color = Ink,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
    }
}

// 비어 있을 때 — 안내 한 줄 + 보조 설명 한 줄
@Composable
private fun EmptyState(title: String, hint: String) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(vertical = 48.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(text = title, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = Ink)
        Spacer(Modifier.height(6.dp))
        Text(text = hint, fontSize = 13.sp, color = SubInk, textAlign = TextAlign.Center)
    }
}

// 로딩 — 스피너 밑에 무엇을 불러오는지
@Composable
private fun LoadingState(text: String) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(top = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        StatsLoadingSpinner()
        Text(text = text, fontSize = 13.sp, color = SubInk)
    }
}

@Composable
private fun ErrorWithRetry(message: String, onRetry: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(text = message, fontSize = 15.sp, color = SubInk)
        Spacer(Modifier.height(12.dp))
        OutlinedButton(onClick = onRetry) { Text("다시 시도") }
    }
}

// ── 1. 그룹 목록 ─────────────────────────────────────────────────────────
@Composable
private fun GroupListScreen(onCreate: () -> Unit, onOpen: (String) -> Unit) {
    val context = LocalContext.current
    val db = remember { AppDatabase.getDatabase(context) }

    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var groups by remember { mutableStateOf<List<GroupSummary>>(emptyList()) }
    var maxGroups by remember { mutableIntStateOf(MAX_GROUPS_DEFAULT) }
    var localToday by remember { mutableIntStateOf(0) }
    var reloadKey by remember { mutableIntStateOf(0) }
    var showJoin by remember { mutableStateOf(false) }
    // 초대 링크로 받은 코드 — 있으면 참여 창을 그 코드로 바로 연다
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
            // 그룹 한도 캐시 갱신 — 접근성 서비스가 쇼츠 시청 중 "그룹 한도 초과" 판단에 사용
            db.groupLimitDao().replaceAll(list.groups.map {
                GroupLimit(groupId = it.groupId, name = it.name, dailyLimit = it.dailyLimit, hourlyLimit = it.hourlyLimit)
            })
            // 대기 중인 그룹(주중 가입) — 접근성 서비스가 그룹 팝업 문구("점수 안 깎여요")에 쓴다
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
                // 이번 주 포인트 — 서버가 myPoints 를 주면. null 이면서 키가 있으면 대기 중
                // 그 아래 적립 포인트(받은 벌금통 누적, POINTS_API.md §2-4) — 0 보다 클 때만
                Column(horizontalAlignment = Alignment.End) {
                    when {
                        group.myWaiting -> Text("다음 주부터 참가", fontSize = 12.sp, color = Color(0xFF1565C0))
                        group.myPoints != null -> Text("${group.myPoints}점", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = Ink)
                    }
                    group.mySavedPoints?.takeIf { it > 0 }?.let { saved ->
                        Text("적립 ${saved}점", fontSize = 11.sp, color = Color(0xFF1565C0))
                    }
                }
            }
        }
    }
}

// 코드 입력 → GET /invites/{code} 로 그룹 정보 확인 → 참여(POST /groups/join)
@Composable
private fun JoinByCodeDialog(initialCode: String = "", onDismiss: () -> Unit, onJoined: (String) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var code by remember { mutableStateOf(initialCode) }
    var invite by remember { mutableStateOf<InviteInfo?>(null) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    // 가입할 때 선물 필수 (§11-7) — 미리보기 다음에 선물을 적는 둘째 화면을 거친다
    var giftStep by remember { mutableStateOf(false) }
    var giftName by remember { mutableStateOf("") }
    var giftPrice by remember { mutableStateOf("") }

    // 초대 링크로 들어온 경우 — 코드가 이미 있으니 그룹 미리보기까지 바로 불러온다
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
                    // 다른 구성원이 걸어 둔 선물 — 보고 내 선물과 가격을 정할 수 있게 (최대 5개)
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
                    // 미리보기 응답에 한도·찬성률이 없으면(0) 그 줄은 숨긴다
                    if (info.group.dailyLimit > 0) {
                        InfoRow("한도", "일 ${info.group.dailyLimit} / 시 ${info.group.hourlyLimit}")
                    }
                    if (info.group.voteThreshold > 0) InfoRow("찬성률", "${info.group.voteThreshold}%")
                    InfoRow("인원", "${info.group.memberCount}/${info.group.maxMembers}")
                    if (info.isFull) Text("정원이 찼어요", fontSize = 13.sp, color = OverRed)
                    if (info.giftRequired) Text("참여하려면 선물을 하나 걸어야 해요", fontSize = 13.sp, color = Color(0xFF1565C0))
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
                            giftStep = true   // 미리보기 → 선물 적는 화면 (서버 호출 없음)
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

// ── 2. 그룹 만들기 ───────────────────────────────────────────────────────
@Composable
private fun GroupCreateScreen(onBack: () -> Unit, onCreated: (String) -> Unit) {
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
    // 만든 사람도 선물을 하나 걸어야 한다 (§11-7)
    var giftName by remember { mutableStateOf("") }
    var giftPrice by remember { mutableStateOf("") }

    // 서버 규칙(스펙 §2): hourlyLimit 은 dailyLimit 보다 클 수 없음 — 서버 400 대신 앱에서 먼저 막는다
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

// ── 4. 그룹 상세 ─────────────────────────────────────────────────────────
@Composable
private fun GroupDetailScreen(
    groupId: String,
    onBack: () -> Unit,
    onOpenMember: (GroupSummary, GroupMember, Boolean) -> Unit = { _, _, _ -> },
    onOpenPropose: (GroupSummary) -> Unit = {},
    onOpenVote: (GroupSummary) -> Unit = {}
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // 알림 보내기 — 종 아이콘을 누르면 메시지 입력창부터 (POINTS_API.md §13)
    var nudgeTarget by remember { mutableStateOf<GroupMember?>(null) }
    var nudgeBusy by remember { mutableStateOf(false) }
    nudgeTarget?.let { target ->
        NudgeDialog(nickname = target.nickname, busy = nudgeBusy, onDismiss = { nudgeTarget = null }) { msg ->
            nudgeBusy = true
            scope.launch {
                val res = sendNudge(groupId, target.userId, msg)
                nudgeBusy = false
                nudgeTarget = null
                Toast.makeText(context, res.error ?: "${target.nickname} 님에게 알림을 보냈어요", Toast.LENGTH_SHORT).show()
            }
        }
    }
    // 한도 변경 제안 상태 (G9) — 서버 미구현이면 "제안 가능" 으로 표시
    var proposalStatus by remember { mutableStateOf<ProposalStatus?>(null) }
    LaunchedEffect(groupId) { proposalStatus = fetchProposalStatus(groupId).value }

    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var detail by remember { mutableStateOf<GroupDetail?>(null) }
    // 선물 목록 (POINTS_API.md §11). null = 서버 미구현 또는 아직 못 받음 → 선물 카드를 안 그린다
    var gifts by remember { mutableStateOf<List<GroupGift>?>(null) }
    // 내 로컬 카운트 — 서버가 구성원별 카운트를 아직 안 채워 줄 때(랭킹은 서버 3단계) 내 행만이라도 홈 탭과 같게
    var myLocalToday by remember { mutableIntStateOf(0) }
    var myLocalHour by remember { mutableIntStateOf(0) }
    var myLocalLastScroll by remember { mutableStateOf<Long?>(null) }
    LaunchedEffect(groupId) {
        val repo = com.example.short_cut.db.ScrollCountRepository.get(context)
        val now = TrustedClock.now()
        val dayStart = startOfDayMs()
        myLocalToday = accountTodayCount(context)
        myLocalHour = repo.hourlyCount(now)
        myLocalLastScroll = AppDatabase.getDatabase(context).scrollHistoryDao().timestampsInRange(dayStart, now).lastOrNull()
    }
    var reloadKey by remember { mutableIntStateOf(0) }
    var inviting by remember { mutableStateOf(false) }
    var showLeave by remember { mutableStateOf(false) }
    var leaving by remember { mutableStateOf(false) }

    // 다른 앱(알림·공유 시트)에 갔다가 돌아오면 구성원 목록을 다시 받는다 — 그 사이 누가 탈퇴·가입했을 수 있다.
    // 첫 진입의 ON_RESUME 은 건너뛴다 (아래 LaunchedEffect 가 이미 받는다).
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, groupId) {
        var first = true
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                if (first) first = false else reloadKey++
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(groupId, reloadKey) {
        // 다시 받을 때 이미 보여 주던 내용이 있으면 스피너로 바꾸지 않고 조용히 갱신한다
        loading = detail == null
        error = null
        val res = fetchGroupDetail(groupId)
        if (res.value != null) detail = res.value
        error = res.error
        loading = false
        if (res.value == null) return@LaunchedEffect
        // 선물 목록 — 화면에 들어올 때와 등록·구매·받았어요 직후(reloadKey)에만 받는다 (10초 루프에는 안 넣음)
        gifts = fetchGifts(groupId)

        // 10초마다 카운트 새로고침 (12/4: 30초 → 10초, 서버 캐시도 15초 → 5초). 구성원 구성(가입·탈퇴)이 바뀌었으면 전체를 다시 받는다.
        // 화면을 떠나면 LaunchedEffect 가 취소되며 같이 멈춘다.
        while (true) {
            delay(10_000)
            val current = detail ?: continue
            val status = fetchGroupStatus(groupId)
            val fresh = status?.members
            if (fresh == null) {
                // /status 가 없거나(서버 6주차 전) 실패 — 전체를 다시 받아 구성원·카운트를 갱신
                fetchGroupDetail(groupId).value?.let { detail = it }
                continue
            }
            val freshIds = fresh.map { it.userId }.toSet()
            val currentIds = current.members.map { it.userId }.toSet()
            if (freshIds.isNotEmpty() && freshIds != currentIds) {
                fetchGroupDetail(groupId).value?.let { detail = it }
                continue
            }
            val byId = fresh.associateBy { it.userId }
            detail = current.copy(
                // status 가 벌금통을 주면 홈 카드도 10초마다 갱신
                summary = status.pot?.let { current.summary.copy(pot = it) } ?: current.summary,
                members = current.members.map { m ->
                    // status 응답엔 닉네임·대기·수상 여부가 없을 수 있으므로 기존 값 유지
                    byId[m.userId]?.let { f ->
                        f.copy(nickname = m.nickname, points = f.points ?: m.points, waiting = f.waiting || m.waiting, eligible = f.eligible ?: m.eligible,
                            savedPoints = f.savedPoints ?: m.savedPoints, giftRegistered = f.giftRegistered ?: m.giftRegistered,
                            ineligibleReasons = f.ineligibleReasons.ifEmpty { m.ineligibleReasons })
                    } ?: m
                }
            )
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        GroupTopBar(title = detail?.summary?.name ?: "그룹", onBack = onBack)

        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            val d = detail
            when {
                loading -> LoadingState("그룹 정보를 불러오는 중…")
                d == null -> ErrorWithRetry(error ?: "그룹 정보를 불러오지 못했어요") { reloadKey++ }
                else -> {
                    val g = d.summary
                    if (g.description.isNotBlank()) {
                        Text(g.description, fontSize = 15.sp, color = SubInk)
                    }
                    InfoRow("현재 한도", "일 ${g.dailyLimit} / 시 ${g.hourlyLimit}")
                    // 투표로 통과한 한도 — 월요일 0시에 서버가 적용 (G9)
                    if (g.pendingDaily != null || g.pendingHourly != null) {
                        val from = g.pendingEffectiveAt?.let { " (${LAST_SCROLL_FMT.format(Date(it)).substringBefore(' ')}부터)" } ?: ""
                        InfoRow("다음 주 한도", "일 ${g.pendingDaily ?: g.dailyLimit} / 시 ${g.pendingHourly ?: g.hourlyLimit}$from")
                    }
                    InfoRow("찬성률", "${g.voteThreshold}%")
                    InfoRow("인원", "${g.memberCount}/${g.maxMembers}")

                    // 내 행은 서버가 이름을 안 줘도 설정의 닉네임으로 보이게
                    val myId = context.getSharedPreferences("short_cut_prefs", Context.MODE_PRIVATE).getString("userId", null)
                    // 이번 주 포인트 · 벌금통 · 지난주 결과 — 서버가 주기 전엔 안 그린다
                    PointsCard(g, d.members, myId)
                    // 선물 — 적립 포인트로 사는 그룹원 선물. 서버가 /gifts 를 주기 전엔 안 그린다
                    gifts?.let { list -> GiftCard(g.groupId, d.members, myId, list, onChanged = { reloadKey++ }) }

                    HorizontalDivider(color = Color(0xFFEEEEEE))
                    SectionTitle("오늘 순위")
                    // 오늘 스크롤 많은 순
                    val myName = localNickname(context)
                    d.members.sortedByDescending { it.todayCount }.forEachIndexed { i, m ->
                        val shown = if (m.userId == myId) m.copy(
                            nickname = if (myName.isNotBlank()) myName else m.nickname,
                            todayCount = maxOf(m.todayCount, myLocalToday),
                            lastHourCount = maxOf(m.lastHourCount, myLocalHour),
                            lastSeenAt = TrustedClock.now(),   // 지금 이 화면을 보고 있다
                            lastScrollAt = m.lastScrollAt ?: myLocalLastScroll
                        ) else m.copy(
                            // 접속이 스크롤보다 오래됐을 수 없다 — 서버가 가입 시각을 주는 동안은 스크롤 시각으로 보정
                            lastSeenAt = listOfNotNull(m.lastSeenAt, m.lastScrollAt).maxOrNull()
                        )
                        val isMe = m.userId == myId
                        MemberRow(
                            rank = i + 1, member = shown, group = g, isMe = isMe,
                            onClick = { onOpenMember(g, shown, isMe) },
                            onNudge = if (isMe) null else { { nudgeTarget = shown } }
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    HorizontalDivider(color = Color(0xFFEEEEEE))
                    // 한도 변경 제안 / 진행 중 투표 (G9)
                    ProposalButton(status = proposalStatus, onPropose = { onOpenPropose(g) }, onOpenVote = { onOpenVote(g) })
                    Spacer(Modifier.height(4.dp))
                }
            }
        }

        if (detail != null) {
            Row(
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Button(
                    onClick = {
                        inviting = true
                        scope.launch {
                            val res = createInvite(groupId)
                            inviting = false
                            val code = res.value
                            if (code != null) shareInvite(context, detail?.summary?.name.orEmpty(), code)
                            else Toast.makeText(context, res.error, Toast.LENGTH_SHORT).show()
                        }
                    },
                    enabled = !inviting && !leaving,
                    modifier = Modifier.weight(1f).height(52.dp),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Ink)
                ) { Text(if (inviting) "코드 만드는 중…" else "초대", fontWeight = FontWeight.Bold) }
                OutlinedButton(
                    onClick = { showLeave = true },
                    enabled = !inviting && !leaving,
                    modifier = Modifier.weight(1f).height(52.dp),
                    shape = RoundedCornerShape(12.dp)
                ) { Text("탈퇴", fontWeight = FontWeight.Bold, color = OverRed) }
            }
        }
    }

    if (showLeave) {
        AlertDialog(
            onDismissRequest = { if (!leaving) showLeave = false },
            title = { Text("그룹에서 탈퇴할까요?", fontWeight = FontWeight.Bold) },
            text = { Text("탈퇴하면 다시 초대를 받아야 들어올 수 있어요. 마지막 구성원이 탈퇴하면 그룹이 사라져요.") },
            // 버튼 순서: 예(왼쪽) / 아니요(오른쪽) — AlertDialog 는 dismissButton 을 왼쪽에 그리므로 긍정 버튼을 그 자리에 둔다. 질문형 확인창은 전부 예/아니요
            dismissButton = {
                TextButton(
                    enabled = !leaving,
                    onClick = {
                        leaving = true
                        scope.launch {
                            val res = leaveGroup(groupId)
                            leaving = false
                            showLeave = false
                            if (res.error == null) onBack()   // 목록이 다시 로드되며 group_limit 캐시도 갱신됨
                            else Toast.makeText(context, res.error, Toast.LENGTH_SHORT).show()
                        }
                    }
                ) { Text(if (leaving) "탈퇴 중…" else "예", color = OverRed) }
            },
            confirmButton = { TextButton(enabled = !leaving, onClick = { showLeave = false }) { Text("아니요") } }
        )
    }
}

// 순위표 한 줄 — 배경: 오늘 카운트 ≥ 그룹 일간 한도면 빨강, 아니면 초록.
// 벨: 최근 1시간 카운트 ≥ 그룹 시간당 한도일 때만 (지금 몰아 보는 중인 사람).
@Composable
private fun MemberRow(
    rank: Int,
    member: GroupMember,
    group: GroupSummary,
    isMe: Boolean = false,
    onClick: () -> Unit = {},
    onNudge: (() -> Unit)? = null    // null = 내 행 (넛지 불가)
) {
    val overDaily = group.dailyLimit > 0 && member.todayCount >= group.dailyLimit
    val overHourly = group.hourlyLimit > 0 && member.lastHourCount >= group.hourlyLimit
    Surface(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
        shape = RoundedCornerShape(12.dp),
        color = if (overDaily) OverRedBg else OkGreenBg
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(text = "$rank", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = SubInk, modifier = Modifier.width(24.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    // 닉네임은 최대 20자 — 한 줄에 안 들어가면 글자를 줄이고 두 줄까지 (GroupTopBar 와 같은 규칙)
                    Text(
                        text = member.nickname,
                        fontSize = if (member.nickname.length > 10) 14.sp else 16.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Ink,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    // 상태 배지 — 문제가 있을 때만 (G10 로그아웃 / G11 권한 꺼짐). Devices 화면과 같은 색
                    if (member.loggedOut) {
                        Spacer(Modifier.width(6.dp))
                        SmallBadge("로그아웃", fg = Color(0xFF616161), bg = Color(0xFFE0E0E0))
                    } else if (member.permissionsOk == false) {
                        Spacer(Modifier.width(6.dp))
                        SmallBadge("권한 꺼짐", fg = OverRed, bg = Color(0xFFFFEBEE))
                    } else if (member.eligible == false) {
                        // 오늘 벌금통 수상 제외 (로그아웃·권한 꺼짐·heartbeat 공백 기록) — 위 둘이 아닌데 제외면 heartbeat 공백
                        Spacer(Modifier.width(6.dp))
                        val why = member.ineligibleReasons.mapNotNull {
                            when (it) { "logout" -> "로그아웃"; "permissions" -> "권한 꺼짐"; "gap" -> "신호 끊김"; else -> null }
                        }.distinct().joinToString("·")
                        SmallBadge(if (why.isBlank()) "오늘 제외" else "오늘 제외 · $why", fg = Color(0xFF616161), bg = Color(0xFFE0E0E0))
                    }
                }
                Text(
                    text = "접속 ${agoText(member.lastSeenAt)} · 마지막 스크롤 ${lastScrollText(member.lastScrollAt)}",
                    fontSize = 12.sp,
                    color = SubInk
                )
            }
            if (isMe) {
                // 내 행 — 벨 자리에 "(나)". 나한테는 넛지를 못 보낸다.
                Text(text = "(나)", fontSize = 13.sp, color = SubInk)
                Spacer(Modifier.width(8.dp))
            } else if (overHourly) {
                // 벨 = 지금 몰아 보는 중. 누르면 넛지 (G7).
                IconButton(onClick = { onNudge?.invoke() }, enabled = onNudge != null, modifier = Modifier.size(32.dp)) {
                    Icon(
                        Icons.Filled.Notifications,
                        contentDescription = "알림 보내기",
                        tint = OverRed,
                        modifier = Modifier.size(22.dp)
                    )
                }
                Spacer(Modifier.width(4.dp))
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    text = "${member.todayCount}회",
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (overDaily) OverRed else OkGreen
                )
                // 이번 주 점수 — 대기 중이면 "다음 주부터", 서버가 안 주면 빈 줄 없이
                when {
                    member.waiting -> Text(if (member.giftRegistered == false) "선물 걸면 참가" else "다음 주부터", fontSize = 11.sp, color = Color(0xFF1565C0))
                    member.points != null -> Text("${member.points}점", fontSize = 12.sp, color = SubInk)
                }
            }
        }
    }
}

// ── 이번 주 포인트 카드 (POINTS_API.md §2-1) ─────────────────────────────────
// 벌금통(오늘 · 이월) · 내 점수와 순위 · 내 적립 포인트 · 지난주 1등(연속 주) · 지난주 내 순위. 서버가 아무것도 안 주면 그리지 않는다.
@Composable
private fun PointsCard(g: GroupSummary, members: List<GroupMember>, myId: String?) {
    val pot = g.pot
    val last = g.lastWeek
    val ranked = members.filter { it.points != null }.sortedByDescending { it.points }
    val me = members.firstOrNull { it.userId == myId }
    if (pot == null && last == null && ranked.isEmpty() && me?.savedPoints == null) return
    Surface(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp), color = CardBg) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("이번 주 포인트", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = Ink)
                Text("월요일 1,000점 시작", fontSize = 12.sp, color = SubInk)
            }
            if (pot != null) {
                Row(verticalAlignment = Alignment.Bottom) {
                    Text("벌금통 ${pot.today}점", fontSize = 20.sp, fontWeight = FontWeight.ExtraBold, color = Ink)
                    if (pot.carried > 0) Text(" (이월 ${pot.carried})", fontSize = 12.sp, color = SubInk, modifier = Modifier.padding(bottom = 3.dp))
                }
            }
            when {
                me?.waiting == true -> Text(
                    if (me.giftRegistered == false) "선물을 걸면 다음 주 월요일부터 참가" else "다음 주 월요일부터 참가",
                    fontSize = 12.sp, color = Color(0xFF1565C0)
                )
                me?.points != null -> {
                    val rank = ranked.indexOfFirst { it.userId == me.userId } + 1
                    Text("내 점수 ${me.points}점" + (if (rank > 0) " · ${rank}위 / ${ranked.size}명" else ""), fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = Ink)
                }
            }
            // 적립 포인트 — 지금까지 받은 벌금통 누적. 주간 점수와 달리 월요일에 지워지지 않는다 (POINTS_API.md §2-4)
            me?.savedPoints?.let { saved ->
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("적립 포인트 ${saved}점", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = Color(0xFF1565C0))
                    Text("받은 벌금통이 쌓여요", fontSize = 11.sp, color = SubInk)
                }
            }
            if (last != null) {
                HorizontalDivider(color = Color(0xFFE0E0E0))
                val first = last.ranking.firstOrNull()
                if (first != null) {
                    Text(
                        "지난주 1등 ${first.nickname} ${first.points}점" + (first.streak?.takeIf { it >= 2 }?.let { " · ${it}주째" } ?: ""),
                        fontSize = 13.sp, color = Ink
                    )
                }
                val myIdx = last.ranking.indexOfFirst { it.userId == myId }
                if (myIdx >= 0) Text("지난주 나 ${myIdx + 1}위 ${last.ranking[myIdx].points}점", fontSize = 12.sp, color = SubInk)
            }
        }
    }
}

@Composable
private fun SmallBadge(text: String, fg: Color, bg: Color) {
    Surface(shape = RoundedCornerShape(6.dp), color = bg) {
        Text(text = text, fontSize = 10.sp, fontWeight = FontWeight.SemiBold, color = fg,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp))
    }
}

// 마지막 스크롤 시각 — 제안서 형식 "9/11 23:41". 오늘이면 날짜를 빼고 "23:41".
private val LAST_SCROLL_FMT = SimpleDateFormat("M/d HH:mm", Locale.KOREA)
private val TIME_ONLY_FMT = SimpleDateFormat("HH:mm", Locale.KOREA)
private fun lastScrollText(ms: Long?): String {
    if (ms == null) return "없음"
    val cal = Calendar.getInstance()
    cal.timeInMillis = TrustedClock.now()
    val todayDay = cal.get(Calendar.DAY_OF_YEAR); val todayYear = cal.get(Calendar.YEAR)
    cal.timeInMillis = ms
    val sameDay = cal.get(Calendar.DAY_OF_YEAR) == todayDay && cal.get(Calendar.YEAR) == todayYear
    return (if (sameDay) TIME_ONLY_FMT else LAST_SCROLL_FMT).format(Date(ms))
}

private fun agoText(ms: Long?): String {
    if (ms == null) return "기록 없음"
    val diffMin = ((TrustedClock.now() - ms) / 60_000L).coerceAtLeast(0)
    return when {
        diffMin < 1 -> "방금"
        diffMin < 60 -> "${diffMin}분 전"
        diffMin < 24 * 60 -> "${diffMin / 60}시간 전"
        else -> "${diffMin / (24 * 60)}일 전"
    }
}

// 안드로이드 공유 시트로 초대 문구 보내기. 랜딩 주소가 아직 없으면 코드만 넣는다.
private fun shareInvite(context: Context, groupName: String, code: String) {
    val link = if (INVITE_LANDING_URL.isNotBlank()) "\n$INVITE_LANDING_URL/$code" else ""
    val text = "Short-Cut 그룹 '$groupName'에 초대해요.\n초대 코드: $code (24시간 동안 유효)$link"
    val send = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_TEXT, text)
    }
    context.startActivity(Intent.createChooser(send, "초대 보내기"))
}
