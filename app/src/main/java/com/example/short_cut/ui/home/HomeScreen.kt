// 홈
// 하단 탭(홈, 통계, 그룹홈, 설정)과 홈 탭 본문(오늘, 최근 1시간 횟수, 한도, 주간 리포트).
package com.example.short_cut.ui.home

import android.content.Context
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.MailOutline
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.example.short_cut.api.applyServerAppMode
import com.example.short_cut.api.applyServerNickname
import com.example.short_cut.api.authedRequest
import com.example.short_cut.db.AppDatabase
import com.example.short_cut.db.ScrollCountRepository
import com.example.short_cut.services.PendingGroupOpen
import com.example.short_cut.services.ShortCutAccessibilityService
import com.example.short_cut.services.WeeklyReportWorker
import com.example.short_cut.sync.applyServerLimits
import com.example.short_cut.sync.promoteAndSyncLimit
import com.example.short_cut.ui.common.CountRow
import com.example.short_cut.ui.common.InfoRow
import com.example.short_cut.ui.common.SectionTitle
import com.example.short_cut.ui.group.GroupTabContent
import com.example.short_cut.ui.group.PendingInvite
import com.example.short_cut.ui.settings.SettingsTabContent
import com.example.short_cut.ui.stats.StatsTabContent
import com.example.short_cut.ui.stats.WeeklyReportScreen
import com.example.short_cut.ui.theme.Ink
import com.example.short_cut.ui.theme.ShortCutTheme
import com.example.short_cut.ui.theme.SubInk
import com.example.short_cut.util.DeviceId
import com.example.short_cut.util.TrustedClock
import com.example.short_cut.util.startOfDayMs
import kotlinx.coroutines.delay

// 홈 화면. 하단 탭으로 홈/통계/그룹홈/설정 전환
enum class HomeTab(val label: String) {
    HOME("홈"),
    STATS("통계"),
    GROUP("그룹홈"),
    SETTINGS("설정")
}

@Composable
fun HomeScreen(onAuthChanged: () -> Unit = {}) {
    var selectedTab by remember { mutableStateOf(HomeTab.HOME) }
    // 초대 링크로 앱이 열렸으면 그룹 탭으로 이동 (참여 창은 그룹 목록 화면이 연다)
    val pendingInvite = PendingInvite.code.value
    LaunchedEffect(pendingInvite) { if (pendingInvite != null) selectedTab = HomeTab.GROUP }
    val pendingGroupOpen = PendingGroupOpen.groupId.value
    LaunchedEffect(pendingGroupOpen) { if (pendingGroupOpen != null) selectedTab = HomeTab.GROUP }
    // AI 분석 -> "적용하기" 로 넘어온 추천 한도 (daily, hourly). 설정 탭이 받아 한도 화면에 자동 입력.
    var limitPrefill by remember { mutableStateOf<Pair<Int, Int>?>(null) }

    Scaffold(
        containerColor = Color.White,
        bottomBar = {
            NavigationBar(containerColor = Color.White) {
                NavigationBarItem(
                    selected = selectedTab == HomeTab.HOME,
                    onClick = { selectedTab = HomeTab.HOME },
                    icon = { Icon(Icons.Filled.Home, contentDescription = "홈") },
                    label = { Text("홈") }
                )
                NavigationBarItem(
                    selected = selectedTab == HomeTab.STATS,
                    onClick = { selectedTab = HomeTab.STATS },
                    icon = { Icon(Icons.Filled.BarChart, contentDescription = "통계") },
                    label = { Text("통계") }
                )
                NavigationBarItem(
                    selected = selectedTab == HomeTab.GROUP,
                    onClick = { selectedTab = HomeTab.GROUP },
                    icon = { Icon(Icons.Filled.Groups, contentDescription = "그룹홈") },
                    label = { Text("그룹홈") }
                )
                NavigationBarItem(
                    selected = selectedTab == HomeTab.SETTINGS,
                    onClick = { selectedTab = HomeTab.SETTINGS },
                    icon = { Icon(Icons.Filled.Settings, contentDescription = "설정") },
                    label = { Text("설정") }
                )
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .background(Color.White)
        ) {
            when (selectedTab) {
                HomeTab.HOME -> HomeTabContent()
                HomeTab.STATS -> StatsTabContent(
                    onApplyAiLimit = { daily, hourly ->
                        // AI 추천 한도를 들고 설정 탭의 한도 화면으로 자동 이동
                        limitPrefill = daily to hourly
                        selectedTab = HomeTab.SETTINGS
                    }
                )
                HomeTab.GROUP -> GroupTabContent()
                HomeTab.SETTINGS -> SettingsTabContent(
                    onAuthChanged = onAuthChanged,
                    prefillLimit = limitPrefill,
                    onConsumePrefill = { limitPrefill = null }
                )
            }
        }
    }
}

// 홈 탭이 마지막으로 보여 준 값 - 탭을 오갈 때 기본값(100/50, 0회)이 잠깐 보이지 않게 프로세스 안에 기억
internal object HomeTabCache {
    @Volatile var userId: String? = null     // 이 값들이 어느 계정의 것인지 - 계정이 바뀌면 버린다
    @Volatile var dailyLimit: Int? = null
    @Volatile var hourlyLimit: Int? = null
    @Volatile var todayCount = 0
    @Volatile var lastHourCount = 0

    fun reset() {
        userId = null; dailyLimit = null; hourlyLimit = null; todayCount = 0; lastHourCount = 0
    }
}

@Composable
internal fun HomeTabContent() {
    val context = LocalContext.current
    val db = remember { AppDatabase.getDatabase(context) }
    val userId = remember {
        context.getSharedPreferences("short_cut_prefs", Context.MODE_PRIVATE)
            .getString("userId", null)
    }

    // 다른 계정의 값이 남아 있으면 버린다 (로그아웃 후 다른 계정으로 로그인했을 때 이전 계정 숫자가 보이던 문제)
    if (HomeTabCache.userId != userId) {
        HomeTabCache.reset()
        HomeTabCache.userId = userId
    }
    var todayCount by remember { mutableStateOf(HomeTabCache.todayCount) }
    var lastHourCount by remember { mutableStateOf(HomeTabCache.lastHourCount) }

    // 주간 리포트 (B1): 오른쪽 위 편지 아이콘. 새 리포트가 와 있으면 빨간 점. 열면 점이 사라진다.
    val prefs = remember { context.getSharedPreferences("short_cut_prefs", Context.MODE_PRIVATE) }
    var showWeeklyReport by remember { mutableStateOf(false) }
    var reportUnread by remember { mutableStateOf(prefs.getBoolean(WeeklyReportWorker.PK_UNREAD, false)) }
    BackHandler(enabled = showWeeklyReport) { showWeeklyReport = false }
    if (showWeeklyReport) {
        WeeklyReportScreen(onBack = { showWeeklyReport = false })
        return
    }
    // null = 아직 안 읽음 -> 숫자 대신 "—" 표시 (기본값 100/50 을 진짜 값처럼 보여 주지 않기 위해)
    var dailyLimit by remember { mutableStateOf(HomeTabCache.dailyLimit) }
    var hourlyLimit by remember { mutableStateOf(HomeTabCache.hourlyLimit) }

    // 한도는 로컬 DB 에 있으니 네트워크보다 먼저, 탭이 열리자마자 읽는다.
    // (전에는 30초 루프 안에서 /sync 응답을 기다린 뒤에 읽어서, 그동안 기본값 100/50 이 보였음)
    LaunchedEffect(userId) {
        if (userId == null) return@LaunchedEffect
        promoteAndSyncLimit(context, db.userLimitDao(), userId)
        db.userLimitDao().getLimit(userId)?.let {
            dailyLimit = it.dailyLimit
            hourlyLimit = it.hourlyLimit
            HomeTabCache.dailyLimit = it.dailyLimit
            HomeTabCache.hourlyLimit = it.hourlyLimit
        }
    }

    // 30초마다 새로고침. 최근 1시간 카운트는 시간이 지나면 줄어들어서 화면도 따라가야 한다.
    // repeatOnLifecycle(STARTED) 로 앱이 백그라운드에 가면 멈춘다. LaunchedEffect 만 쓰면 앱을 뒤로 보내도 계속 돌아서
    // 절전 모드에서 15분마다 /sync 가 나가고, 그때마다 다른 기기에 FLUSH 푸시가 갔다 (밤새 수십 번).
    val lifecycleOwner = LocalLifecycleOwner.current
    LaunchedEffect(lifecycleOwner) {
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
        while (true) {
            val now = TrustedClock.now()
            val scrollCounts = ScrollCountRepository.get(context)
            // 오늘 카운트: 로컬 Room(이 기기) 과 서비스가 공개한 계정 전체 기준 값 중 큰 쪽.
            // (서비스 값은 서버 합계 = 다른 기기 포함. 로컬이 더 크면 아직 서버에 안 올라간 스크롤이 있는 것)
            val dayStart = startOfDayMs()
            val prefsToday = context.getSharedPreferences("short_cut_prefs", Context.MODE_PRIVATE)
            val synced = if (prefsToday.getLong(ShortCutAccessibilityService.PK_SYNCED_DAILY_DAY, -1L) == dayStart)
                prefsToday.getInt(ShortCutAccessibilityService.PK_SYNCED_DAILY_COUNT, 0) else 0
            val localToday = scrollCounts.dailyCount(dayStart)
            val localHour = scrollCounts.hourlyCount(now)
            // 먼저 로컬 값으로 즉시 표시 -> 서버 응답이 오면 계정 전체 기준으로 갱신
            todayCount = maxOf(localToday, synced)
            lastHourCount = localHour
            HomeTabCache.todayCount = todayCount
            HomeTabCache.lastHourCount = lastHourCount
            // 홈 탭이 떠 있는 동안 30초마다 GET /sync - 다른 기기 최근 1시간은 서버만 알고 있어서 직접 물어본다.
            // (접근성 서비스는 쇼츠를 보는 동안만 /sync 하므로 홈 탭에서는 여기서 갱신)
            if (userId != null) {
                val res = authedRequest("GET", "/sync?deviceId=${DeviceId.get(context)}")
                res.json?.let { j ->
                    TrustedClock.sync(context, j.optLong("serverTime", 0L))
                    applyServerAppMode(context, j)   // 다른 기기에서 바꾼 모드 반영
                    applyServerNickname(context, j)  // 다른 기기에서 바꾼 닉네임 반영
                    applyServerLimits(context, db.userLimitDao(), userId, j.optJSONObject("limits"))   // 한도/예약
                    val dailyTotal = j.optInt("dailyTotal", -1)
                    if (dailyTotal >= 0) todayCount = maxOf(todayCount, dailyTotal)
                    lastHourCount = localHour + j.optInt("otherDevicesLastHour", 0).coerceAtLeast(0)
                    HomeTabCache.todayCount = todayCount
                    HomeTabCache.lastHourCount = lastHourCount
                }
            }
            if (userId != null) {
                // 예약 시각이 지난 한도가 있으면 먼저 적용한다 (적용되면 서버에도 알림)
                promoteAndSyncLimit(context, db.userLimitDao(), userId)
                db.userLimitDao().getLimit(userId)?.let {
                    dailyLimit = it.dailyLimit
                    hourlyLimit = it.hourlyLimit
                    HomeTabCache.dailyLimit = it.dailyLimit
                    HomeTabCache.hourlyLimit = it.hourlyLimit
                }
            }
            delay(30_000L)
        }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 24.dp, vertical = 24.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp)
    ) {
        Box(modifier = Modifier.fillMaxWidth()) {
            Text(
                text = "Short-Cut",
                fontSize = 32.sp,
                fontWeight = FontWeight.ExtraBold,
                color = Ink,
                modifier = Modifier.align(Alignment.Center)
            )
            // 편지 아이콘: 주간 리포트 입구 (B1). 일요일 저녁에 새 리포트가 오면 빨간 점.
            IconButton(
                onClick = {
                    reportUnread = false
                    showWeeklyReport = true
                },
                modifier = Modifier.align(Alignment.CenterEnd)
            ) {
                Box {
                    Icon(Icons.Filled.MailOutline, contentDescription = "주간 리포트", tint = Ink)
                    if (reportUnread) {
                        Box(
                            modifier = Modifier
                                .size(9.dp)
                                .align(Alignment.TopEnd)
                                .background(Color(0xFFE53935), CircleShape)
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(8.dp))

        SectionTitle("내 한도")
        InfoRow(label = "일간 한도", value = dailyLimit?.let { "${it}회" } ?: "—")
        InfoRow(label = "시간당 한도", value = hourlyLimit?.let { "${it}회" } ?: "—")

        Spacer(Modifier.height(4.dp))

        SectionTitle("오늘의 스크롤")
        CountRow(
            label = "오늘 스크롤",
            value = todayCount,
            isExceeded = dailyLimit != null && todayCount > dailyLimit!!
        )
        CountRow(
            label = "최근 1시간 스크롤",
            value = lastHourCount,
            isExceeded = hourlyLimit != null && lastHourCount > hourlyLimit!!
        )

        Spacer(Modifier.height(8.dp))
        Text(
            text = "스크롤 한도 변경은 설정 탭에서 가능합니다.",
            fontSize = 13.sp,
            color = SubInk
        )
    }
}

@Preview(showBackground = true, showSystemUi = true)
@Composable
fun HomePreview() {
    ShortCutTheme {
        HomeScreen()
    }
}
