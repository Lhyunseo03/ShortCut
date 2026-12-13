// 통계 탭
// 일간, 주간, 월간 전환, 통계 캐시, 요약 카드와 앱별 비율 도넛.
package com.example.short_cut.ui.stats

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.short_cut.api.fetchDailyStats
import com.example.short_cut.ui.theme.CardBg
import com.example.short_cut.ui.theme.InfoBlue
import com.example.short_cut.ui.theme.Ink
import com.example.short_cut.ui.theme.OverRed
import com.example.short_cut.ui.theme.SubInk
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

internal enum class StatsSubTab(val label: String) {
    DAILY("일간"), WEEKLY("주간"), MONTHLY("월간")
}

// 통계 화면 메모리 캐시. 탭을 오갈 때 이전 값을 바로 보여 주려고 둔다 (앱이 떠 있는 동안만).
// 일반 통계는 60초만 유지하고, AI 분석 결과는 "다시 시도" 를 누를 때만 새로 받는다.
internal object StatsCache {
    private const val TTL_MS = 60_000L

    // userId 별 AI 분석: 다른 사용자로 바꾸면 무효
    var aiAnalysis: Pair<String, String>? = null
    // userId 별 AI 추천 한도 (daily, hourly) - 분석과 함께 캐시
    var aiRecommendation: Pair<String, Pair<Int, Int>>? = null

    private data class Entry(val value: Any?, val at: Long)
    private val map = mutableMapOf<String, Entry>()

    @Suppress("UNCHECKED_CAST")
    fun <T> get(key: String): T? {
        val e = map[key] ?: return null
        if (System.currentTimeMillis() - e.at > TTL_MS) {
            map.remove(key); return null
        }
        return e.value as T?
    }

    fun put(key: String, value: Any?) {
        map[key] = Entry(value, System.currentTimeMillis())
    }
}

@Composable
internal fun StatsTabContent(onApplyAiLimit: (Int, Int) -> Unit = { _, _ -> }) {
    var subTab by remember { mutableStateOf(StatsSubTab.DAILY) }
    // 일간 탭의 월 오프셋 (0=이번 달, -1=저번 달 ...). 달력 좌우 화살표로 조정.
    var dailyMonthOffset by remember { mutableStateOf(0) }
    // AI 분석 화면 진입 여부: 서브탭 옆 작은 "AI분석 →" 버튼으로 토글
    var showAiAnalysis by remember { mutableStateOf(false) }
    // 주간 리포트 화면 진입 여부 - 알림을 놓쳤거나 지웠어도 여기서 다시 볼 수 있게 (B1)
    var showWeeklyReport by remember { mutableStateOf(false) }

    BackHandler(enabled = showAiAnalysis) { showAiAnalysis = false }
    BackHandler(enabled = showWeeklyReport) { showWeeklyReport = false }
    if (showWeeklyReport) {
        WeeklyReportScreen(onBack = { showWeeklyReport = false })
        return
    }
    if (showAiAnalysis) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp, vertical = 16.dp)
        ) {
            AiAnalysisContent(
                onBack = { showAiAnalysis = false },
                onApplyLimit = onApplyAiLimit
            )
        }
        return
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp, vertical = 16.dp)
    ) {
        // 서브탭 토글 row: 일간/주간/월간 + 오른쪽 끝에 작은 "AI분석 →" 텍스트 버튼
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            StatsSubTab.values().forEach { tab ->
                val selected = subTab == tab
                Surface(
                    modifier = Modifier
                        .weight(1f)
                        .clickable { subTab = tab },
                    shape = RoundedCornerShape(10.dp),
                    color = if (selected) Ink else Color(0xFFF1F1F1)
                ) {
                    Text(
                        text = tab.label,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 10.dp),
                        textAlign = TextAlign.Center,
                        color = if (selected) Color.White else Ink,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 14.sp
                    )
                }
            }
            // 작은 텍스트 버튼: AI 분석 화면 진입
            Text(
                text = "AI분석 →",
                modifier = Modifier
                    .clickable { showAiAnalysis = true }
                    .padding(horizontal = 8.dp, vertical = 10.dp),
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                color = Ink
            )
        }

        // 주간 리포트 입구: 일요일 20시 알림과 같은 화면(지난주 vs 이번주 그래프)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 12.dp),
            horizontalArrangement = Arrangement.End
        ) {
            Text(
                text = "주간 리포트 →",
                modifier = Modifier
                    .clickable { showWeeklyReport = true }
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                color = InfoBlue
            )
        }

        when (subTab) {
            StatsSubTab.DAILY -> StatsDaily(
                monthOffset = dailyMonthOffset,
                onMonthOffsetChange = { dailyMonthOffset = it }
            )
            StatsSubTab.WEEKLY -> StatsWeekly()
            StatsSubTab.MONTHLY -> StatsMonthly()
        }
    }
}

// 월간/주간 서버 요약 카드: 총 스크롤/일평균/피크일을 한 줄로 표시
@Composable
internal fun StatsSummaryCard(
    title: String,
    totalScroll: Int?,
    avgPerDay: Int?,
    peakDate: String?,
    peakCount: Int?,
    loading: Boolean,
    errorMsg: String?
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 12.dp),
        shape = RoundedCornerShape(10.dp),
        color = CardBg
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Text(title, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = Color(0xFF555555))
            Spacer(Modifier.height(6.dp))
            when {
                loading -> Text("불러오는 중...", fontSize = 12.sp, color = SubInk)
                errorMsg != null -> Text(errorMsg, fontSize = 12.sp, color = OverRed)
                else -> {
                    val peakStr = if (peakDate != null) "$peakDate (${peakCount ?: 0}회)" else "—"
                    Text(
                        "총 ${totalScroll ?: 0}회 · 일평균 ${avgPerDay ?: 0}회",
                        fontSize = 14.sp,
                        color = Ink,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        "피크일 $peakStr",
                        fontSize = 12.sp,
                        color = Color(0xFF555555),
                        modifier = Modifier.padding(top = 2.dp)
                    )
                }
            }
        }
    }
}

// 스크롤량 비율(0~1) -> 히트맵 색. 0이면 옅은 회색, 많을수록 진한 빨강.
internal fun heatColor(intensity: Float): Color =
    if (intensity <= 0f) Color(0xFFF5F5F5)
    else lerp(Color(0xFFFFE5E5), OverRed, 0.15f + 0.85f * intensity.coerceIn(0f, 1f))

// 목표 달성 색. 한도 이내면 초록 한 가지, 넘으면 빨강(많이 넘을수록 진하게).
// dailyLimit 이 0(미설정)이면 기존 히트맵 색을 쓴다. 두 번째 값은 흰 글씨가 어울리는 어두운 배경인지.
internal fun goalColor(count: Int, dailyLimit: Int, maxCount: Int, maxOverage: Int): Pair<Color, Boolean> {
    if (dailyLimit <= 0) {
        if (count == 0) return Color(0xFFF5F5F5) to false
        val intensity = (count.toFloat() / maxCount.coerceAtLeast(1)).coerceIn(0f, 1f)
        return lerp(Color(0xFFFFE5E5), OverRed, 0.15f + 0.85f * intensity) to (intensity > 0.55f)
    }
    if (count == 0) return Color(0xFFEFF6F0) to false  // 활동 없음 = 자연 달성(아주 옅은 초록)
    if (count <= dailyLimit) return Color(0xFF66BB6A) to false  // 달성: 카운트 크기와 무관하게 단색
    val frac = ((count - dailyLimit).toFloat() / maxOverage.coerceAtLeast(1)).coerceIn(0f, 1f)
    return lerp(Color(0xFFEF9A9A), Color(0xFFB71C1C), 0.15f + 0.85f * frac) to (frac > 0.4f)
}

// ---- 앱별 스크롤 비율 도넛 그래프 ----
// counts: Map<key, count> - key 는 패키지명 또는 플랫폼 키("youtube"/"instagram"/"tiktok").
// 데이터 없으면 안내문만 표시. 색: 유튜브=빨강, 인스타=파랑, 틱톡=초록, 기타=회색.
@Composable
internal fun AppShareDonut(counts: Map<String, Int>) {
    // 플랫폼 키(서버 byPlatform) 와 로컬 패키지명 둘 다 받을 수 있게 매핑
    val ytKeys = setOf("youtube", "com.google.android.youtube")
    val igKeys = setOf("instagram", "com.instagram.android")
    val ttKeys = setOf("tiktok", "com.zhiliaoapp.musically", "com.ss.android.ugc.trill")

    val yt = counts.entries.filter { it.key in ytKeys }.sumOf { it.value }
    val ig = counts.entries.filter { it.key in igKeys }.sumOf { it.value }
    val tt = counts.entries.filter { it.key in ttKeys }.sumOf { it.value }
    val other = counts.entries
        .filter { it.key !in ytKeys && it.key !in igKeys && it.key !in ttKeys }
        .sumOf { it.value }
    val total = yt + ig + tt + other

    if (total == 0) {
        Surface(
            modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
            shape = RoundedCornerShape(10.dp),
            color = CardBg
        ) {
            Text(
                "앱별 데이터가 아직 없어요",
                modifier = Modifier.padding(16.dp),
                fontSize = 12.sp, color = SubInk
            )
        }
        return
    }

    // 표시 순서: 유튜브 -> 인스타 -> 틱톡 -> 기타. 0인 항목은 건너뜀.
    // 색: YT=빨강 / IG=파랑 / TT=초록
    data class Slice(val label: String, val count: Int, val color: Color)
    val slices = listOfNotNull(
        Slice("유튜브", yt, Color(0xFFE53935)).takeIf { yt > 0 },
        Slice("인스타", ig, Color(0xFF1E88E5)).takeIf { ig > 0 },
        Slice("틱톡", tt, Color(0xFF43A047)).takeIf { tt > 0 },
        Slice("기타", other, Color(0xFF9E9E9E)).takeIf { other > 0 }
    )

    Row(
        modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Canvas(modifier = Modifier.size(120.dp)) {
            val stroke = 28.dp.toPx()
            val pad = stroke / 2f
            val rect = androidx.compose.ui.geometry.Rect(pad, pad, size.width - pad, size.height - pad)
            var startAngle = -90f
            slices.forEach { s ->
                val sweep = 360f * s.count / total
                drawArc(
                    color = s.color,
                    startAngle = startAngle,
                    sweepAngle = sweep,
                    useCenter = false,
                    topLeft = rect.topLeft,
                    size = rect.size,
                    style = Stroke(width = stroke, cap = StrokeCap.Butt)
                )
                startAngle += sweep
            }
        }
        Spacer(Modifier.width(16.dp))
        Column(modifier = Modifier.weight(1f)) {
            slices.forEach { s ->
                val pct = s.count * 100 / total
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 3.dp)) {
                    Box(modifier = Modifier.size(10.dp).background(s.color, RoundedCornerShape(2.dp)))
                    Spacer(Modifier.width(8.dp))
                    Text(
                        "${s.label}  ${s.count}회 (${pct}%)",
                        fontSize = 13.sp, color = Ink
                    )
                }
            }
        }
    }
}

// 여러 날짜("yyyy-MM-dd")의 일별 총 스크롤을 /daily 로 받아 맵으로 돌려준다. 동시 호출은 8개까지.
// 주간 통계의 그리드 합계와 상세 막대가 같은 데이터에서 나오게 해서 숫자가 안 어긋난다.
internal suspend fun fetchDailyTotalsForDays(userId: String, days: List<String>): Map<String, Int> = coroutineScope {
    val sem = Semaphore(8)
    days.map { d ->
        async { d to sem.withPermit { fetchDailyStats(userId, d)?.totalScroll ?: 0 } }
    }.awaitAll().toMap()
}
