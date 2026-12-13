// 그룹 상세 화면
// 순위표(10초마다 새로고침), 포인트 카드, 선물 카드, 초대, 알림 보내기, 나가기.
package com.example.short_cut.ui.group

import android.content.Context
import android.content.Intent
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.example.short_cut.api.GroupDetail
import com.example.short_cut.api.GroupGift
import com.example.short_cut.api.GroupMember
import com.example.short_cut.api.GroupSummary
import com.example.short_cut.api.INVITE_LANDING_URL
import com.example.short_cut.api.ProposalStatus
import com.example.short_cut.api.accountTodayCount
import com.example.short_cut.api.createInvite
import com.example.short_cut.api.fetchGifts
import com.example.short_cut.api.fetchGroupDetail
import com.example.short_cut.api.fetchGroupStatus
import com.example.short_cut.api.fetchProposalStatus
import com.example.short_cut.api.leaveGroup
import com.example.short_cut.api.localNickname
import com.example.short_cut.api.sendNudge
import com.example.short_cut.db.AppDatabase
import com.example.short_cut.db.ScrollCountRepository
import com.example.short_cut.ui.common.InfoRow
import com.example.short_cut.ui.common.SectionTitle
import com.example.short_cut.ui.theme.CardBg
import com.example.short_cut.ui.theme.InfoBlue
import com.example.short_cut.ui.theme.Ink
import com.example.short_cut.ui.theme.OkGreen
import com.example.short_cut.ui.theme.OkGreenBg
import com.example.short_cut.ui.theme.OverRed
import com.example.short_cut.ui.theme.OverRedBg
import com.example.short_cut.ui.theme.SubInk
import com.example.short_cut.util.TrustedClock
import com.example.short_cut.util.startOfDayMs
import java.util.Date
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

// ---- 그룹 상세 ----
@Composable
internal fun GroupDetailScreen(
    groupId: String,
    onBack: () -> Unit,
    onOpenMember: (GroupSummary, GroupMember, Boolean) -> Unit = { _, _, _ -> },
    onOpenPropose: (GroupSummary) -> Unit = {},
    onOpenVote: (GroupSummary) -> Unit = {}
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // 알림 보내기: 종 아이콘을 누르면 메시지 입력창부터 (POINTS_API.md 13번)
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
    // 한도 변경 제안 상태 (G9). 못 받으면 "제안 가능" 으로 표시
    var proposalStatus by remember { mutableStateOf<ProposalStatus?>(null) }
    LaunchedEffect(groupId) { proposalStatus = fetchProposalStatus(groupId).value }

    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var detail by remember { mutableStateOf<GroupDetail?>(null) }
    // 선물 목록 (POINTS_API.md 11번). null 이면 아직 못 받은 것 -> 선물 카드를 안 그린다
    var gifts by remember { mutableStateOf<List<GroupGift>?>(null) }
    // 내 로컬 카운트. 서버가 구성원별 카운트를 안 줄 때 내 행만이라도 홈 탭과 같게
    var myLocalToday by remember { mutableIntStateOf(0) }
    var myLocalHour by remember { mutableIntStateOf(0) }
    var myLocalLastScroll by remember { mutableStateOf<Long?>(null) }
    LaunchedEffect(groupId) {
        val repo = ScrollCountRepository.get(context)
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

    // 다른 앱(알림/공유 시트)에 갔다가 돌아오면 구성원 목록을 다시 받는다 - 그 사이 누가 탈퇴/가입했을 수 있다.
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
        // 선물 목록: 화면에 들어올 때와 등록/구매/받았어요 직후(reloadKey)에만 받는다 (10초 루프에는 안 넣음)
        gifts = fetchGifts(groupId)

        // 10초마다 카운트 새로고침 (12/4: 30초 -> 10초, 서버 캐시도 15초 -> 5초). 구성원 구성(가입/탈퇴)이 바뀌었으면 전체를 다시 받는다.
        // 화면을 떠나면 LaunchedEffect 가 취소되며 같이 멈춘다.
        while (true) {
            delay(10_000)
            val current = detail ?: continue
            val status = fetchGroupStatus(groupId)
            val fresh = status?.members
            if (fresh == null) {
                // /status 가 실패하면 전체를 다시 받아 구성원/카운트를 갱신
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
                    // status 응답엔 닉네임/대기/수상 여부가 없을 수 있으므로 기존 값 유지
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
                    // 투표로 통과한 한도: 월요일 0시에 서버가 적용 (G9)
                    if (g.pendingDaily != null || g.pendingHourly != null) {
                        val from = g.pendingEffectiveAt?.let { " (${LAST_SCROLL_FMT.format(Date(it)).substringBefore(' ')}부터)" } ?: ""
                        InfoRow("다음 주 한도", "일 ${g.pendingDaily ?: g.dailyLimit} / 시 ${g.pendingHourly ?: g.hourlyLimit}$from")
                    }
                    InfoRow("찬성률", "${g.voteThreshold}%")
                    InfoRow("인원", "${g.memberCount}/${g.maxMembers}")

                    // 내 행은 서버가 이름을 안 줘도 설정의 닉네임으로 보이게
                    val myId = context.getSharedPreferences("short_cut_prefs", Context.MODE_PRIVATE).getString("userId", null)
                    // 이번 주 포인트, 벌금통, 지난주 결과 - 서버가 주기 전엔 안 그린다
                    PointsCard(g, d.members, myId)
                    // 선물: 적립 포인트로 사는 그룹원 선물. 서버가 /gifts 를 주기 전엔 안 그린다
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
                            // 접속이 스크롤보다 오래됐을 수 없다 - 서버가 가입 시각을 주는 동안은 스크롤 시각으로 보정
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
            // 버튼 순서: 예(왼쪽) / 아니요(오른쪽). AlertDialog 는 dismissButton 을 왼쪽에 그려서 예를 거기에 둔다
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

// 순위표 한 줄: 배경: 오늘 카운트 >= 그룹 일간 한도면 빨강, 아니면 초록.
// 벨: 최근 1시간 카운트 >= 그룹 시간당 한도일 때만 (지금 몰아 보는 중인 사람).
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
                    // 닉네임은 최대 20자: 한 줄에 안 들어가면 글자를 줄이고 두 줄까지 (GroupTopBar 와 같은 규칙)
                    Text(
                        text = member.nickname,
                        fontSize = if (member.nickname.length > 10) 14.sp else 16.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Ink,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    // 상태 배지: 문제가 있을 때만 (G10 로그아웃 / G11 권한 꺼짐). Devices 화면과 같은 색
                    if (member.loggedOut) {
                        Spacer(Modifier.width(6.dp))
                        SmallBadge("로그아웃", fg = Color(0xFF616161), bg = Color(0xFFE0E0E0))
                    } else if (member.permissionsOk == false) {
                        Spacer(Modifier.width(6.dp))
                        SmallBadge("권한 꺼짐", fg = OverRed, bg = OverRedBg)
                    } else if (member.eligible == false) {
                        // 오늘 벌금통 수상 제외 (로그아웃/권한 꺼짐/heartbeat 공백 기록) - 위 둘이 아닌데 제외면 heartbeat 공백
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
                // 내 행: 벨 자리에 "(나)". 나한테는 넛지를 못 보낸다.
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
                // 이번 주 점수: 대기 중이면 "다음 주부터", 서버가 안 주면 빈 줄 없이
                when {
                    member.waiting -> Text(if (member.giftRegistered == false) "선물 걸면 참가" else "다음 주부터", fontSize = 11.sp, color = InfoBlue)
                    member.points != null -> Text("${member.points}점", fontSize = 12.sp, color = SubInk)
                }
            }
        }
    }
}

// ---- 이번 주 포인트 카드 (POINTS_API.md 2-1번) ----
// 벌금통(오늘, 이월), 내 점수와 순위, 내 적립 포인트, 지난주 1등(연속 주), 지난주 내 순위. 서버가 아무것도 안 주면 그리지 않는다.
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
                    fontSize = 12.sp, color = InfoBlue
                )
                me?.points != null -> {
                    val rank = ranked.indexOfFirst { it.userId == me.userId } + 1
                    Text("내 점수 ${me.points}점" + (if (rank > 0) " · ${rank}위 / ${ranked.size}명" else ""), fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = Ink)
                }
            }
            // 적립 포인트: 지금까지 받은 벌금통 누적. 주간 점수와 달리 월요일에 지워지지 않는다 (POINTS_API.md 2-4번)
            me?.savedPoints?.let { saved ->
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("적립 포인트 ${saved}점", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = InfoBlue)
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
