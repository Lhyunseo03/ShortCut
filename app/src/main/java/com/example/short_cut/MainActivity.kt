// 앱 진입점
// 로그인 -> 닉네임 -> 첫 한도 -> 권한 안내 -> 홈 순서로 화면을 정하고, 초대 링크, 알림으로 들어온 경우를 처리한다. 권한 확인 함수도 여기 있다.
package com.example.short_cut

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.TextUtils
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.example.short_cut.api.registerDevice
import com.example.short_cut.services.GuardForegroundService
import com.example.short_cut.services.PendingGroupOpen
import com.example.short_cut.services.ShortCutAccessibilityService
import com.example.short_cut.services.WeeklyReportScheduler
import com.example.short_cut.sync.AccountWatch
import com.example.short_cut.ui.auth.AccessibilityGuideScreen
import com.example.short_cut.ui.auth.LimitOnboardingScreen
import com.example.short_cut.ui.auth.LoginScreen
import com.example.short_cut.ui.auth.NicknameOnboardingScreen
import com.example.short_cut.ui.group.PendingInvite
import com.example.short_cut.ui.home.HomeScreen
import com.example.short_cut.ui.stats.WeeklyReportScreen
import com.example.short_cut.ui.theme.ShortCutTheme
import com.example.short_cut.util.TrustedClock
import com.google.firebase.auth.FirebaseAuth
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

// 앱이 살아 있는 동안 유지되는 코루틴 스코프.
// rememberCoroutineScope 는 화면이 바뀌면 바로 취소돼서, 로그인 직후 한도를 받아 Room 에 저장하는 작업이 중간에 끊겼다.
// (끊기면 한도가 저장 안 돼서 서비스가 기본값 50/100 으로 차단함)
internal val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

// 앱 화면 상태
// LOGIN: 로그인 필요
// ACCESSIBILITY_GUIDE: 로그인됨 + 접근성 권한 꺼짐 -> 권한 설정 안내
// HOME: 로그인됨 + 접근성 권한 켜짐 -> 실질 홈 화면
// LIMIT_SETUP: 로그인됨 + 아직 한도 미설정 -> 한도 설정(온보딩) 화면. 설정 전엔 못 넘어감.
enum class Screen {
    LOGIN, NICKNAME_SETUP, LIMIT_SETUP, ACCESSIBILITY_GUIDE, HOME
}

class MainActivity : ComponentActivity() {
    // Android 13+ 알림 권한 런처 - 거부해도 다른 기능엔 영향 없고 주간 리포트 알림만 안 뜸
    private val requestNotifPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { /* 결과 무시 */ }

    // 주간 리포트 알림을 눌러 진입했는지 - true 면 홈 위에 주간 리포트 화면을 띄움
    private val openWeeklyReport = mutableStateOf(false)

    companion object {
        const val EXTRA_OPEN_WEEKLY_REPORT = "open_weekly_report"
        const val EXTRA_OPEN_GROUP_ID = "open_group_id"   // 그룹 알림을 눌러 진입: 그 그룹 상세로
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        TrustedClock.init(this)
        AccountWatch.init(this)
        openWeeklyReport.value = intent?.getBooleanExtra(EXTRA_OPEN_WEEKLY_REPORT, false) == true
        handleInviteLink(intent)
        handleGroupOpen(intent)
        // 주간 리포트 알림용 권한 (Android 13+). 이미 있거나 하위 버전이면 그냥 패스.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            androidx.core.content.ContextCompat.checkSelfPermission(
                this, android.Manifest.permission.POST_NOTIFICATIONS
            ) != android.content.pm.PackageManager.PERMISSION_GRANTED
        ) {
            requestNotifPermission.launch(android.Manifest.permission.POST_NOTIFICATIONS)
        }
        setContent {
            ShortCutTheme {
                AppRoot(openWeeklyReport = openWeeklyReport)
            }
        }
    }

    // 앱이 이미 떠 있을 때 알림을 누르면 onNewIntent 로 들어옴 -> 주간 리포트 플래그 갱신
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.getBooleanExtra(EXTRA_OPEN_WEEKLY_REPORT, false)) {
            openWeeklyReport.value = true
        }
        handleInviteLink(intent)
        handleGroupOpen(intent)
    }

    // 그룹 알림 탭 -> 그 그룹 상세로 (홈 화면이 그룹 탭으로 가고, 그룹 탭이 상세를 연다)
    private fun handleGroupOpen(intent: Intent?) {
        val gid = intent?.getStringExtra(EXTRA_OPEN_GROUP_ID)?.takeIf { it.isNotBlank() } ?: return
        PendingGroupOpen.groupId.value = gid
    }

    // 초대 딥링크 shortcut://join?code=ABC123 -> 코드를 보관해 두면 홈 화면이 그룹 탭의 참여 창을 연다
    private fun handleInviteLink(intent: Intent?) {
        val data = intent?.data ?: return
        if (intent.action == Intent.ACTION_VIEW && data.scheme == "shortcut" && data.host == "join") {
            PendingInvite.offer(data.getQueryParameter("code"))
        }
    }
}

// 앱 진입점: 로그인/권한 상태에 따라 화면 분기
// ON_RESUME 마다 재평가해서 사용자가 접근성 설정에서 권한 토글하고 돌아오면 자동 전환
// onAuthChanged 콜백을 통해 설정 탭의 로그아웃/탈퇴에서도 LOGIN 으로 돌아갈 수 있게 함
@Composable
fun AppRoot(openWeeklyReport: MutableState<Boolean> = remember { mutableStateOf(false) }) {
    val context = LocalContext.current
    val auth = remember { FirebaseAuth.getInstance() }
    val prefs = remember { context.getSharedPreferences("short_cut_prefs", Context.MODE_PRIVATE) }

    fun resolveScreen(): Screen {
        val uid = prefs.getString("userId", null)
        return when {
            auth.currentUser == null || uid == null -> Screen.LOGIN
            // 가입 직후(한도 미설정)면 한도 설정 화면으로 - 설정해야만 다음 단계로. 사용자별 플래그로 판단.
            // 가입 직후 닉네임부터: 그룹 순위표/알림에 보이는 이름. 기존 사용자는 화면 안에서 서버 닉네임을 확인하고 건너뛴다.
            !prefs.getBoolean("nicknameSet_$uid", false) -> Screen.NICKNAME_SETUP
            !prefs.getBoolean("limitSet_$uid", false) -> Screen.LIMIT_SETUP
            // 접근성/사용통계/오버레이 셋 중 하나라도 OFF 면 권한 안내로 - 셋 다 켜야 우회 차단 안전망 완성.
            // 오버레이('다른 앱 위에 표시')가 없으면 접근성 OFF 시 가드가 홈으로 못 보냄(백그라운드 액티비티 시작 제한).
            !isAccessibilityServiceEnabled(context) || !hasUsageStatsPermission(context) || !hasOverlayPermission(context) -> Screen.ACCESSIBILITY_GUIDE
            else -> Screen.HOME
        }
    }

    var currentScreen by remember { mutableStateOf(resolveScreen()) }
    // 강제 로그아웃(다른 기기에서 탈퇴) 이 일어나면 화면을 다시 고른다 -> LOGIN
    LaunchedEffect(AccountWatch.version.intValue) { currentScreen = resolveScreen() }

    // 앱 시작 시 기기 등록 갱신 (lastSeen, FCM 토큰, 권한 상태, deviceCount). 미로그인이면 아무것도 안 함.
    LaunchedEffect(Unit) {
        appScope.launch { registerDevice(context) }
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                currentScreen = resolveScreen()
                // 다른 기기에서 탈퇴한 계정이면 여기서 걸러 로그인 화면으로 (AccountWatch)
                if (auth.currentUser != null) appScope.launch { AccountWatch.checkAlive(context) }
                // 사용 통계 권한이 있으면 GuardForegroundService 시작 (접근성을 꺼서 우회하는 것 차단용). 이미 실행 중이면 무시됨
                startGuardServiceIfReady(context)
                // 로그인 상태면 주간 리포트(일요일 저녁) 예약 - REPLACE 라 매 resume 마다 다음 일요일로 맞춰짐
                if (auth.currentUser != null) {
                    WeeklyReportScheduler.schedule(context)
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    when (currentScreen) {
        Screen.LOGIN -> LoginScreen(
            onLoginSuccess = { currentScreen = resolveScreen() }
        )
        Screen.NICKNAME_SETUP -> NicknameOnboardingScreen(
            onDone = { currentScreen = resolveScreen() }
        )
        Screen.LIMIT_SETUP -> LimitOnboardingScreen(
            onDone = { currentScreen = resolveScreen() }
        )
        Screen.ACCESSIBILITY_GUIDE -> AccessibilityGuideScreen()
        Screen.HOME -> {
            // 주간 리포트 알림으로 진입했으면 홈 대신 리포트 화면을 띄움(뒤로가기로 홈 복귀)
            if (openWeeklyReport.value) {
                BackHandler { openWeeklyReport.value = false }
                WeeklyReportScreen(onBack = { openWeeklyReport.value = false })
            } else {
                HomeScreen(
                    onAuthChanged = { currentScreen = resolveScreen() }
                )
            }
        }
    }
}

// ShortCutAccessibilityService 가 시스템 설정에서 활성화돼 있는지 확인
// Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES 는 활성화된 서비스들의 ComponentName 을 ':' 으로 구분해 저장
internal fun isAccessibilityServiceEnabled(context: Context): Boolean {
    val expected = ComponentName(context, ShortCutAccessibilityService::class.java)
    val enabledSetting = Settings.Secure.getString(
        context.contentResolver,
        Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
    ) ?: return false
    val splitter = TextUtils.SimpleStringSplitter(':')
    splitter.setString(enabledSetting)
    while (splitter.hasNext()) {
        val parsed = ComponentName.unflattenFromString(splitter.next()) ?: continue
        if (parsed == expected) return true
    }
    return false
}

// 사용 통계 접근 권한(PACKAGE_USAGE_STATS) 부여 여부. 특수 권한이라 AppOpsManager 로 체크.
// GuardForegroundService 가 동작하려면 이 권한이 필요(접근성 OFF 시 우회 차단용).
internal fun hasUsageStatsPermission(context: Context): Boolean {
    val appOps = context.getSystemService(Context.APP_OPS_SERVICE) as android.app.AppOpsManager
    val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        appOps.unsafeCheckOpNoThrow(
            android.app.AppOpsManager.OPSTR_GET_USAGE_STATS,
            android.os.Process.myUid(),
            context.packageName
        )
    } else {
        @Suppress("DEPRECATION")
        appOps.checkOpNoThrow(
            android.app.AppOpsManager.OPSTR_GET_USAGE_STATS,
            android.os.Process.myUid(),
            context.packageName
        )
    }
    return mode == android.app.AppOpsManager.MODE_ALLOWED
}

// '다른 앱 위에 표시'(SYSTEM_ALERT_WINDOW) 권한이 있는지.
// Android 10 부터 백그라운드에서 액티비티를 못 띄워서, 이 권한이 없으면 GuardForegroundService 가 홈으로 못 보낸다
// (앱 감지는 되는데 홈으로 안 가는 증상).
internal fun hasOverlayPermission(context: Context): Boolean =
    Settings.canDrawOverlays(context)

// GuardForegroundService 시작 - 사용 통계 권한 있을 때만. 이미 실행 중이면 시스템이 무시.
internal fun startGuardServiceIfReady(context: Context) {
    if (!hasUsageStatsPermission(context)) return
    val intent = Intent(context, GuardForegroundService::class.java)
    androidx.core.content.ContextCompat.startForegroundService(context, intent)
}
