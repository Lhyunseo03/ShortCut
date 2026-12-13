// 시작 화면
// 구글 로그인, 닉네임 설정, 첫 한도 설정, 권한 안내.
package com.example.short_cut.ui.auth

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.util.Log
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.example.short_cut.api.applyServerNickname
import com.example.short_cut.api.authedRequest
import com.example.short_cut.api.explicitNickname
import com.example.short_cut.api.registerDevice
import com.example.short_cut.api.saveNicknameLocally
import com.example.short_cut.appScope
import com.example.short_cut.db.AppDatabase
import com.example.short_cut.db.UserLimit
import com.example.short_cut.hasOverlayPermission
import com.example.short_cut.hasUsageStatsPermission
import com.example.short_cut.isAccessibilityServiceEnabled
import com.example.short_cut.services.ShortCutAccessibilityService
import com.example.short_cut.sync.applyServerLimits
import com.example.short_cut.sync.fetchServerLimits
import com.example.short_cut.sync.markLimitDirty
import com.example.short_cut.sync.pushLocalLimits
import com.example.short_cut.ui.common.LimitRow
import com.example.short_cut.ui.common.SectionTitle
import com.example.short_cut.ui.common.StatsLoadingSpinner
import com.example.short_cut.ui.common.acceptWithin
import com.example.short_cut.ui.common.overLimitHint
import com.example.short_cut.ui.theme.CardBg
import com.example.short_cut.ui.theme.Ink
import com.example.short_cut.ui.theme.OkGreen
import com.example.short_cut.ui.theme.OkGreenBg
import com.example.short_cut.ui.theme.OverRed
import com.example.short_cut.ui.theme.ShortCutTheme
import com.example.short_cut.ui.theme.SubInk
import com.example.short_cut.util.DeviceId
import com.google.android.gms.auth.api.signin.GoogleSignIn
import com.google.android.gms.auth.api.signin.GoogleSignInOptions
import com.google.android.gms.common.api.ApiException
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.GoogleAuthProvider
import kotlinx.coroutines.launch

// 로그인 화면. 구글 계정으로 로그인하면 Firebase UID 를 userId 로 저장하고 다음 화면으로 넘어간다
@Composable
fun LoginScreen(onLoginSuccess: () -> Unit = {}) {
    val context = LocalContext.current

    val auth = FirebaseAuth.getInstance()

    // 구글 로그인 옵션. 서버에서 토큰을 검증하려면 ID 토큰이 필요하다 (web client ID 는 google-services.json 의 client_type 3)
    val gso = GoogleSignInOptions.Builder(GoogleSignInOptions.DEFAULT_SIGN_IN)
        .requestIdToken("425580874526-7hlejv7t4rbk3q0rn56egpd7ii6jvl41.apps.googleusercontent.com")
        .requestEmail()
        .build()

    val googleSignInClient = GoogleSignIn.getClient(context, gso)

    // 구글 계정 선택 화면에서 돌아오면 실행됨
    val launcher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val task = GoogleSignIn.getSignedInAccountFromIntent(result.data)
        try {
            // 구글 계정 선택 성공 -> ID 토큰 추출
            val account = task.getResult(ApiException::class.java)

            val credential = GoogleAuthProvider.getCredential(account.idToken, null)

            // 구글 ID 토큰으로 Firebase 로그인
            auth.signInWithCredential(credential)
                .addOnSuccessListener { authResult ->
                    val userId = authResult.user?.uid ?: return@addOnSuccessListener

                    // userId 를 prefs 에 저장. 접근성 서비스가 이 값을 읽어서 서버 요청에 쓴다
                    val prefs = context.getSharedPreferences("short_cut_prefs", android.content.Context.MODE_PRIVATE)
                    prefs.edit().putString("userId", userId).apply()
                    // 접근성 서비스가 이미 떠 있으면 이전 계정의 카운트/팝업 단계를 바로 비우게 알린다
                    ShortCutAccessibilityService.instance?.notifyUserChanged()

                    // 서버에 저장된 한도 가져오기 (다른 기기에서 바꿨을 수 있음).
                    // appScope 로 돌려야 onLoginSuccess() 로 화면이 바로 바뀌어도 취소되지 않는다
                    appScope.launch {
                        // 다중 기기: 이 기기를 서버에 등록(FCM 토큰 포함). 실패해도 다음 앱 시작 때 재시도됨.
                        registerDevice(context)
                        val limits = fetchServerLimits(userId)
                        if (limits != null) {
                            // 현재값 + 다음 주 예약까지 그대로 받는다 (다른 기기에서 건 예약 포함)
                            applyServerLimits(context, AppDatabase.getDatabase(context).userLimitDao(), userId, limits)
                            ShortCutAccessibilityService.instance?.reloadLimits()
                            // 서버에 이미 한도가 있으면 기존 사용자 -> 한도 설정(온보딩) 건너뜀
                            prefs.edit().putBoolean("limitSet_$userId", true).apply()
                            Log.d("Auth", "서버 limit 동기화 — $limits")
                        } else {
                            Log.w("Auth", "서버 limit 동기화 실패 — 신규 사용자면 온보딩에서 설정")
                        }
                    }

                    Log.d("Auth", "구글 로그인 성공 — userId: $userId")
                    onLoginSuccess()
                }
                .addOnFailureListener { e ->
                    Log.e("Auth", "Firebase 로그인 실패 — ${e.message}")
                    Toast.makeText(context, "Firebase 로그인 실패: ${e.message}", Toast.LENGTH_LONG).show()
                }
        } catch (e: ApiException) {
            // 구글 계정 선택 실패 또는 취소
            // statusCode=10 -> DEVELOPER_ERROR: SHA-1/웹클라이언트ID/패키지명 중 하나가 Firebase 설정과 불일치
            // statusCode=12501 -> SIGN_IN_CANCELLED: 사용자가 계정 선택 화면을 그냥 닫음(실패 아님) -> 조용히 무시
            if (e.statusCode == 12501) {
                Log.d("Auth", "구글 로그인 취소됨 (code=12501) — 토스트 생략")
            } else {
                Log.e("Auth", "구글 로그인 실패 — code=${e.statusCode}, msg=${e.message}")
                Toast.makeText(context, "구글 로그인 실패 (code=${e.statusCode})", Toast.LENGTH_LONG).show()
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.White)
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(20.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                text = "Short-Cut",
                fontSize = 42.sp,
                fontWeight = FontWeight.ExtraBold,
                color = Ink
            )

            Spacer(modifier = Modifier.height(16.dp))

            // 구글 로그인 버튼. signOut 을 먼저 해야 매번 계정 선택 화면이 뜬다
            // (안 하면 마지막 계정으로 자동 로그인돼서 계정을 못 고름)
            Button(
                onClick = {
                    googleSignInClient.signOut().addOnCompleteListener {
                        launcher.launch(googleSignInClient.signInIntent)
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp),
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = Color(0xFF4285F4) // 구글 블루
                )
            ) {
                Text(
                    text = "Google로 로그인",
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                    fontSize = 16.sp
                )
            }
        }
    }
}

// 닉네임 설정 화면. 가입 직후, 한도 설정보다 먼저 나온다.
// 그룹 순위표, 구성원 상세, 그룹 알림에서 다른 사람한테 보이는 이름이라 처음에 꼭 정하게 했다.
//  - 이 기기에 닉네임이 있으면 바로 건너뜀
//  - 없으면 서버에 물어봄 (/sync 의 nickname). 다른 기기에서 정한 게 있으면 받아서 건너뜀
//  - 둘 다 없으면 입력 화면. 구글 계정 이름을 미리 넣어 두고 1~20자만 받는다 (서버 규칙)
//  - 저장하면 로컬 저장 + /devices/register 로 서버에 올림
@Composable
fun NicknameOnboardingScreen(onDone: () -> Unit = {}) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val prefs = remember { context.getSharedPreferences("short_cut_prefs", Context.MODE_PRIVATE) }
    val userId = remember { prefs.getString("userId", null) }
    val user = remember { FirebaseAuth.getInstance().currentUser }

    var checking by remember { mutableStateOf(true) }
    var saving by remember { mutableStateOf(false) }
    var draft by remember {
        mutableStateOf(user?.displayName?.takeIf { it.isNotBlank() } ?: user?.email?.substringBefore('@').orEmpty())
    }

    fun markDone() {
        if (userId != null) prefs.edit().putBoolean("nicknameSet_$userId", true).apply()
        onDone()
    }

    // 뒤로가기로 빠져나가지 못하게 (한도 설정과 같은 규칙)
    BackHandler(enabled = true) { }

    LaunchedEffect(userId) {
        if (userId == null) { onDone(); return@LaunchedEffect }
        // 1) 이 기기에 이미 있음
        if (explicitNickname(context).isNotBlank()) { markDone(); return@LaunchedEffect }
        // 2) 서버에 있음 (다른 기기에서 정함) - 받아서 건너뜀
        val res = authedRequest("GET", "/sync?deviceId=${DeviceId.get(context)}")
        res.json?.let { applyServerNickname(context, it) }
        if (explicitNickname(context).isNotBlank()) { markDone(); return@LaunchedEffect }
        // 3) 신규 사용자 -> 직접 입력
        checking = false
    }

    if (checking) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(modifier = Modifier.size(36.dp), strokeWidth = 3.dp, color = Color(0xFF4FC3F7))
        }
        return
    }

    var over by remember { mutableStateOf(false) }
    val trimmed = draft.trim()
    val valid = trimmed.isNotEmpty() && trimmed.length <= 20

    Column(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Text(
                text = "닉네임 설정",
                fontSize = 26.sp,
                fontWeight = FontWeight.ExtraBold,
                color = Ink
            )
            Text(
                text = "그룹에서 다른 구성원에게 보이는 이름이에요.\n나중에 설정에서 바꿀 수 있어요.",
                fontSize = 14.sp,
                color = SubInk,
                lineHeight = 21.sp
            )

            Spacer(Modifier.height(8.dp))

            SectionTitle("닉네임")
            OutlinedTextField(
                value = draft,
                onValueChange = { v -> acceptWithin(20, v, { draft = it }, { over = it }) },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                placeholder = { Text("1~20자") },
                isError = over,
                supportingText = overLimitHint(over, "닉네임은 20자까지만 입력할 수 있어요")
                    ?: { Text("${trimmed.length}/20", color = SubInk) }
            )
        }

        Box(modifier = Modifier.padding(horizontal = 24.dp, vertical = 16.dp)) {
            Button(
                onClick = {
                    if (!valid) return@Button
                    saving = true
                    saveNicknameLocally(context, trimmed)   // 로컬 저장 + 서버 업로드 대기(dirty)
                    scope.launch {
                        registerDevice(context)             // dirty 닉네임을 /devices/register 로 올린다
                        saving = false
                        markDone()
                    }
                },
                enabled = valid && !saving,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp),
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Ink)
            ) {
                Text(if (saving) "저장 중..." else "다음", fontWeight = FontWeight.Bold)
            }
        }
    }
}

// 한도 설정 화면. 가입 직후에 나오고 한도를 정해야 다음으로 넘어간다 (건너뛰기 없음).
// 여기서 정한 한도는 다음 주 월요일이 아니라 바로 적용된다.
// 기존 사용자(다른 기기/재설치)는 로컬이나 서버에 한도가 이미 있어서 자동으로 건너뛴다.
@Composable
fun LimitOnboardingScreen(onDone: () -> Unit = {}) {
    val context = LocalContext.current
    val db = remember { AppDatabase.getDatabase(context) }
    val scope = rememberCoroutineScope()
    val prefs = remember { context.getSharedPreferences("short_cut_prefs", Context.MODE_PRIVATE) }
    val userId = remember { prefs.getString("userId", null) }

    var draftDaily by remember { mutableStateOf(100) }
    var draftHourly by remember { mutableStateOf(50) }
    var checking by remember { mutableStateOf(true) }  // 기존 한도 존재 여부 확인 중
    var saving by remember { mutableStateOf(false) }

    // 한도 설정 전엔 뒤로가기로 빠져나가지 못하게 막음(건너뛰기 불가)
    BackHandler(enabled = true) { /* 무시 */ }

    LaunchedEffect(userId) {
        if (userId == null) { onDone(); return@LaunchedEffect }
        // 1) 로컬에 이미 한도가 있으면 온보딩 불필요
        val local = db.userLimitDao().getLimit(userId)
        if (local != null) {
            prefs.edit().putBoolean("limitSet_$userId", true).apply()
            onDone(); return@LaunchedEffect
        }
        // 2) 서버에 한도가 있으면(기존 사용자) 받아와서 건너뜀
        val server = fetchServerLimits(userId)
        if (server != null) {
            applyServerLimits(context, db.userLimitDao(), userId, server)
            ShortCutAccessibilityService.instance?.reloadLimits()
            prefs.edit().putBoolean("limitSet_$userId", true).apply()
            onDone(); return@LaunchedEffect
        }
        // 3) 신규 사용자 -> 직접 설정하게 함
        checking = false
    }

    if (checking) {
        StatsLoadingSpinner(modifier = Modifier.fillMaxSize())
        return
    }

    // 그룹 화면과 같은 규칙: 시간당 한도가 일간 한도보다 크면 시간당 한도가 영영 안 걸리므로 저장 막음
    val hourlyTooHigh = draftHourly > draftDaily

    Column(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Text(
                text = "스크롤 한도 설정",
                fontSize = 26.sp,
                fontWeight = FontWeight.ExtraBold,
                color = Ink
            )
            Text(
                text = "하루·1시간 동안 볼 숏폼 스크롤 한도를 정해주세요.\n지금 정한 한도는 바로 적용됩니다.",
                fontSize = 14.sp,
                color = SubInk,
                lineHeight = 21.sp
            )

            Spacer(Modifier.height(8.dp))

            SectionTitle("한도 설정")
            LimitRow(
                label = "일간 한도",
                value = draftDaily,
                step = 100,
                minValue = 100,
                onChange = { draftDaily = it }
            )
            LimitRow(
                label = "시간당 한도",
                value = draftHourly,
                step = 10,
                minValue = 10,
                onChange = { draftHourly = it }
            )
            if (hourlyTooHigh) {
                Text("시간당 한도는 일간 한도보다 클 수 없어요", fontSize = 13.sp, color = OverRed)
            }
        }

        // 하단 고정 버튼: 설정해야만 진행
        Box(modifier = Modifier.padding(horizontal = 24.dp, vertical = 16.dp)) {
            Button(
                onClick = {
                    if (userId == null) { onDone(); return@Button }
                    saving = true
                    scope.launch {
                        // pending 없이 현재값으로 즉시 적용
                        db.userLimitDao().insert(
                            UserLimit(
                                userId = userId,
                                hourlyLimit = draftHourly,
                                dailyLimit = draftDaily
                            )
                        )
                        // 이번 주 통계가 새 한도 기준으로 계산되도록 서버에 즉시 반영
                        markLimitDirty(context)
                        pushLocalLimits(context, db.userLimitDao(), userId)
                        ShortCutAccessibilityService.instance?.reloadLimits()
                        prefs.edit().putBoolean("limitSet_$userId", true).apply()
                        onDone()
                    }
                },
                enabled = !saving && !hourlyTooHigh,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp),
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = Ink,
                    disabledContainerColor = Color(0xFFCCCCCC)
                )
            ) {
                if (saving) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(22.dp),
                        strokeWidth = 2.dp,
                        color = Color.White
                    )
                } else {
                    Text(
                        text = "이 한도로 시작하기",
                        color = Color.White,
                        fontWeight = FontWeight.Bold,
                        fontSize = 16.sp
                    )
                }
            }
        }
    }
}

// 권한 안내 화면. 접근성만 끄고 우회하는 것까지 막으려면 사용 통계 권한도 필요하다 (GuardForegroundService 가 사용 통계로 확인).
@Composable
fun AccessibilityGuideScreen() {
    val context = LocalContext.current
    // ON_RESUME 마다 권한 상태 재평가용 - recomposition 트리거
    var refreshKey by remember { mutableStateOf(0) }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) refreshKey++
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    val accessibilityOn = remember(refreshKey) { isAccessibilityServiceEnabled(context) }
    val usageStatsOn = remember(refreshKey) { hasUsageStatsPermission(context) }
    val overlayOn = remember(refreshKey) { hasOverlayPermission(context) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.White)
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                text = "권한 설정",
                fontSize = 28.sp,
                fontWeight = FontWeight.ExtraBold,
                color = Ink
            )
            Text(
                text = "세 권한 모두 켜야 쇼츠/릴스 차단이 동작해요.\n앱을 끄거나 권한을 꺼도 우회되지 않도록 합니다.",
                fontSize = 14.sp,
                color = SubInk,
                textAlign = TextAlign.Center,
                lineHeight = 21.sp
            )

            Spacer(modifier = Modifier.height(8.dp))

            // 접근성 권한 행
            PermissionRow(
                title = "접근성 권한",
                description = "쇼츠/릴스 화면에서 스크롤을 감지하고 한도 초과 시 팝업을 띄움",
                granted = accessibilityOn,
                onClick = { context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
            )

            // 사용 통계 권한 행
            PermissionRow(
                title = "사용 통계 접근",
                description = "접근성 권한이 꺼졌을 때 우회 차단(타겟 앱 진입 시 홈으로 이동)",
                granted = usageStatsOn,
                onClick = { context.startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)) }
            )

            // 다른 앱 위에 표시 권한 행. 접근성이 꺼졌을 때 가드가 홈으로 보내려면 필요함
            PermissionRow(
                title = "다른 앱 위에 표시",
                description = "접근성이 꺼진 상태에서도 타겟 앱을 감지하면 홈으로 보낼 수 있게 함 (없으면 차단이 동작하지 않음)",
                granted = overlayOn,
                onClick = {
                    context.startActivity(
                        Intent(
                            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                            Uri.fromParts("package", context.packageName, null)
                        )
                    )
                }
            )
        }
    }
}

@Composable
internal fun PermissionRow(
    title: String,
    description: String,
    granted: Boolean,
    onClick: () -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
        shape = RoundedCornerShape(12.dp),
        color = if (granted) OkGreenBg else CardBg,
        border = BorderStroke(1.dp, if (granted) OkGreen else Color(0xFFE0E0E0))
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = title,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        color = Ink
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = if (granted) "✓ 켜짐" else "⚠ 꺼짐",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = if (granted) OkGreen else OverRed
                    )
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    text = description,
                    fontSize = 12.sp,
                    color = Color(0xFF666666),
                    lineHeight = 17.sp
                )
            }
            if (!granted) {
                Icon(Icons.Filled.ChevronRight, contentDescription = null, tint = SubInk)
            }
        }
    }
}

@Preview(showBackground = true, showSystemUi = true)
@Composable
fun LoginPreview() {
    ShortCutTheme {
        LoginScreen()
    }
}

@Preview(showBackground = true, showSystemUi = true)
@Composable
fun AccessibilityGuidePreview() {
    ShortCutTheme {
        AccessibilityGuideScreen()
    }
}
