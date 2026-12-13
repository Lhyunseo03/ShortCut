// 그룹 탭
// 화면 전환(목록, 만들기, 상세, 구성원, 투표)과 그룹 화면들이 같이 쓰는 조각.
package com.example.short_cut.ui.group

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.short_cut.api.GroupMember
import com.example.short_cut.api.GroupSummary
import com.example.short_cut.services.PendingGroupOpen
import com.example.short_cut.ui.common.StatsLoadingSpinner
import com.example.short_cut.ui.theme.Ink
import com.example.short_cut.ui.theme.SubInk
import com.example.short_cut.util.TrustedClock
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

// 초대 딥링크(shortcut://join?code=...)로 받은 코드. MainActivity 가 넣고, 그룹 목록 화면이 꺼내 "코드로 참여" 창을 연다.
// 로그인, 권한 설정을 거치는 동안에도 남아 있도록 화면 상태가 아니라 프로세스 단위로 둔다.
internal object PendingInvite {
    val code = mutableStateOf<String?>(null)

    // 영문/숫자 6자리만 받는다 (하이픈, 소문자가 섞여 와도 정리)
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

// 상단 뒤로가기 + 타이틀: 설정 하위 화면과 같은 모양
@Composable
internal fun GroupTopBar(title: String, onBack: (() -> Unit)?) {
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

// 비어 있을 때: 안내 한 줄 + 보조 설명 한 줄
@Composable
internal fun EmptyState(title: String, hint: String) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(vertical = 48.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(text = title, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = Ink)
        Spacer(Modifier.height(6.dp))
        Text(text = hint, fontSize = 13.sp, color = SubInk, textAlign = TextAlign.Center)
    }
}

// 로딩: 스피너 밑에 무엇을 불러오는지
@Composable
internal fun LoadingState(text: String) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(top = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        StatsLoadingSpinner()
        Text(text = text, fontSize = 13.sp, color = SubInk)
    }
}

@Composable
internal fun ErrorWithRetry(message: String, onRetry: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(text = message, fontSize = 15.sp, color = SubInk)
        Spacer(Modifier.height(12.dp))
        OutlinedButton(onClick = onRetry) { Text("다시 시도") }
    }
}

@Composable
internal fun SmallBadge(text: String, fg: Color, bg: Color) {
    Surface(shape = RoundedCornerShape(6.dp), color = bg) {
        Text(text = text, fontSize = 10.sp, fontWeight = FontWeight.SemiBold, color = fg,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp))
    }
}

// 마지막 스크롤 시각: 제안서 형식 "9/11 23:41". 오늘이면 날짜를 빼고 "23:41".
internal val LAST_SCROLL_FMT = SimpleDateFormat("M/d HH:mm", Locale.KOREA)
private val TIME_ONLY_FMT = SimpleDateFormat("HH:mm", Locale.KOREA)
internal fun lastScrollText(ms: Long?): String {
    if (ms == null) return "없음"
    val cal = Calendar.getInstance()
    cal.timeInMillis = TrustedClock.now()
    val todayDay = cal.get(Calendar.DAY_OF_YEAR); val todayYear = cal.get(Calendar.YEAR)
    cal.timeInMillis = ms
    val sameDay = cal.get(Calendar.DAY_OF_YEAR) == todayDay && cal.get(Calendar.YEAR) == todayYear
    return (if (sameDay) TIME_ONLY_FMT else LAST_SCROLL_FMT).format(Date(ms))
}

internal fun agoText(ms: Long?): String {
    if (ms == null) return "기록 없음"
    val diffMin = ((TrustedClock.now() - ms) / 60_000L).coerceAtLeast(0)
    return when {
        diffMin < 1 -> "방금"
        diffMin < 60 -> "${diffMin}분 전"
        diffMin < 24 * 60 -> "${diffMin / 60}시간 전"
        else -> "${diffMin / (24 * 60)}일 전"
    }
}
