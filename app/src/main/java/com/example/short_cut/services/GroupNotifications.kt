// 그룹 알림
// FCM 데이터로 알림을 만들어 띄우고, 누르면 해당 그룹 화면으로 보낸다. 알림 문구도 여기서 만든다.
package com.example.short_cut.services

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.compose.runtime.mutableStateOf
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.short_cut.MainActivity

// 알림을 눌러 앱이 열렸을 때 어느 그룹 상세로 갈지 - MainActivity 가 넣고 그룹 탭이 꺼낸다 (PendingInvite 와 같은 방식)
internal object PendingGroupOpen {
    val groupId = mutableStateOf<String?>(null)
}

// 그룹 알림 (G8 한도 초과, G7 넛지, G9 제안/결과, G10/G11 가입/탈퇴/로그아웃)
// FCM data message { type, groupId, groupName, title, body } 를 받아 종류별 채널로 띄운다. 누르면 그 그룹 상세로 이동.
internal object GroupNotifications {
    private const val CH_ALERT = "shortcut_group_alert"      // 그룹 한도 초과
    private const val CH_NUDGE = "shortcut_group_nudge"      // 넛지
    private const val CH_VOTE = "shortcut_group_vote"        // 제안, 투표 결과, 한도 적용
    private const val CH_MEMBER = "shortcut_group_member"    // 가입, 탈퇴, 로그아웃
    private const val CH_POINTS = "shortcut_group_points"    // 포인트: 일일 정산 수상, 주간 결과

    // 이 앱이 아는 FCM type. 서버와 이름을 맞춰야 한다 (GroupApi.kt 상단 계약)
    val KNOWN_TYPES = setOf(
        "GROUP_ALERT", "NUDGE", "PROPOSAL", "VOTE_RESULT", "LIMIT_APPLIED",
        "MEMBER_JOINED", "MEMBER_LEFT", "MEMBER_LOGOUT",
        "POINTS_AWARDED", "WEEK_RESULT",
        "GIFT_BOUGHT", "GIFT_RECEIVED", "GIFT_REFUNDED", "GIFT_RETURNED"
    )

    fun show(ctx: Context, type: String, data: Map<String, String>) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        createChannels(ctx)

        val groupId = data["groupId"].orEmpty()
        val groupName = data["groupName"].orEmpty().ifBlank { "그룹" }
        val (channel, defaultTitle) = when (type) {
            "GROUP_ALERT" -> CH_ALERT to "$groupName · 한도 초과"
            "NUDGE" -> CH_NUDGE to "$groupName · 구성원 알림"
            "PROPOSAL", "VOTE_RESULT", "LIMIT_APPLIED" -> CH_VOTE to "$groupName · 한도 투표"
            "POINTS_AWARDED", "WEEK_RESULT" -> CH_POINTS to "$groupName · 포인트"
            "GIFT_BOUGHT", "GIFT_RECEIVED", "GIFT_REFUNDED", "GIFT_RETURNED" -> CH_POINTS to "$groupName · 선물"
            else -> CH_MEMBER to groupName
        }
        val title = data["title"].orEmpty().ifBlank { defaultTitle }
        // 구성원 알림은 보낸 사람/메시지가 오면 앱이 문구를 만든다 (스펙 13번). 상단 알림은 한 줄로
        val body = (if (type == "NUDGE") nudgeBody(data).replace("\n", " ") else data["body"].orEmpty()).ifBlank {
            when (type) {
                "GROUP_ALERT" -> "구성원이 그룹 한도를 넘었어요"
                "NUDGE" -> "구성원이 그만 보라고 알림을 보냈어요"
                "PROPOSAL" -> "한도 변경 제안이 올라왔어요. 투표해 주세요"
                "VOTE_RESULT" -> "투표 결과가 나왔어요"
                "LIMIT_APPLIED" -> "새 한도가 적용됐어요"
                "MEMBER_JOINED" -> "새 구성원이 들어왔어요"
                "MEMBER_LEFT" -> "구성원이 나갔어요"
                "MEMBER_LOGOUT" -> "구성원이 로그아웃했어요"
                // 서버가 delta / myRank / myPoints 를 data 로 주면 숫자까지 (POINTS_API.md 5번)
                "POINTS_AWARDED" -> "어제 가장 적게 봤어요" + (data["delta"]?.toIntOrNull()?.let { " · +${it}점" } ?: ". 벌금통을 받았어요") +
                    (data["savedPoints"]?.toIntOrNull()?.let { " · 적립 ${it}점" } ?: "")
                "WEEK_RESULT" -> "지난주 결과가 나왔어요" +
                    (data["myRank"]?.toIntOrNull()?.let { r -> " · 나 ${r}위" + (data["myPoints"]?.toIntOrNull()?.let { " ${it}점" } ?: "") } ?: "") +
                    ". 새 주는 1,000점에서 시작해요"
                // 선물 (POINTS_API.md 11-5번) - data 의 buyerNickname / giftName 이 있으면 문구에 씀
                "GIFT_BOUGHT" -> (data["buyerNickname"]?.takeIf { it.isNotBlank() }?.let { "$it 님이 " } ?: "구성원이 ") +
                    (data["giftName"]?.takeIf { it.isNotBlank() }?.let { "'$it' 선물을 " } ?: "내 선물을 ") + "가져갔어요. 전달해 주세요"
                "GIFT_RECEIVED" -> (data["buyerNickname"]?.takeIf { it.isNotBlank() }?.let { "$it 님이 " } ?: "구성원이 ") + "선물을 받았다고 확인했어요"
                // 주고받기 전에 한쪽이 그룹을 나갔을 때 (POINTS_API.md 11-8번)
                //  GIFT_REFUNDED: 판 사람이 나감 -> 산 사람이 포인트를 돌려받음
                "GIFT_REFUNDED" -> (data["ownerNickname"]?.takeIf { it.isNotBlank() }?.let { "$it 님이 " } ?: "판 사람이 ") + "그룹을 나가서 " +
                    (data["giftName"]?.takeIf { it.isNotBlank() }?.let { "'$it' " } ?: "선물 ") + "구매가 취소됐어요" +
                    (data["price"]?.toIntOrNull()?.let { " · ${it}점을 돌려받았어요" } ?: ". 포인트를 돌려받았어요")
                //  GIFT_RETURNED: 산 사람이 나감 -> 그 거래는 끝난 것으로 치고 목록에서 뺀다 (다시 열지 않는다:
                //                  이미 전달했는데 "받았어요" 를 안 누르고 나간 경우 판 사람이 또 주게 되므로)
                "GIFT_RETURNED" -> (data["buyerNickname"]?.takeIf { it.isNotBlank() }?.let { "$it 님이 " } ?: "산 사람이 ") + "그룹을 나가서 " +
                    (data["giftName"]?.takeIf { it.isNotBlank() }?.let { "'$it' " } ?: "선물 ") + "거래가 끝났어요. 원하면 새 선물을 걸 수 있어요"
                else -> ""
            }
        }

        val openIntent = Intent(ctx, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(MainActivity.EXTRA_OPEN_GROUP_ID, groupId)
        }
        // 알림마다 다른 requestCode - 같은 PendingIntent 가 재사용돼 groupId 가 섞이지 않게
        val pi = PendingIntent.getActivity(
            ctx, (groupId + type).hashCode(), openIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val notif = NotificationCompat.Builder(ctx, channel)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setContentIntent(pi)
            .setAutoCancel(true)
            .setPriority(if (type == "NUDGE" || type == "GROUP_ALERT") NotificationCompat.PRIORITY_HIGH else NotificationCompat.PRIORITY_DEFAULT)
            .build()
        // 같은 그룹/같은 종류는 하나로 갱신, 종류가 다르면 따로
        NotificationManagerCompat.from(ctx).notify((groupId + type).hashCode(), notif)
    }

    private fun createChannels(ctx: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = ctx.getSystemService(NotificationManager::class.java)
        fun ensure(id: String, name: String, desc: String, importance: Int) {
            if (nm.getNotificationChannel(id) == null) {
                nm.createNotificationChannel(NotificationChannel(id, name, importance).apply { description = desc })
            }
        }
        ensure(CH_ALERT, "그룹 한도 초과", "구성원이 그룹 한도를 넘었을 때", NotificationManager.IMPORTANCE_HIGH)
        ensure(CH_NUDGE, "구성원 알림", "구성원이 보낸 그만 보라는 알림", NotificationManager.IMPORTANCE_HIGH)
        ensure(CH_VOTE, "한도 투표", "제안 등록 · 투표 결과 · 새 한도 적용", NotificationManager.IMPORTANCE_DEFAULT)
        ensure(CH_MEMBER, "구성원 변동", "가입 · 탈퇴 · 로그아웃", NotificationManager.IMPORTANCE_LOW)
        ensure(CH_POINTS, "포인트", "일일 정산 수상 · 주간 결과", NotificationManager.IMPORTANCE_DEFAULT)
    }
}

// 구성원 알림(NUDGE) 본문 - 팝업과 상단 알림이 같이 쓴다 (POINTS_API.md 13번)
//   메시지가 있으면   : 정은 님이 메시지를 보냈어요 / "현서야 공부해!!"
//   보낸 사람만 있으면 : 정은 님이 알림을 보냈어요. 잠깐 쉬어 볼까요?
//   둘 다 없으면       : 서버 body, 그것도 없으면 기본 문구
internal fun nudgeBody(data: Map<String, String>): String {
    val sender = data["senderNickname"].orEmpty().trim()
    val message = data["message"].orEmpty().trim()
    return when {
        message.isNotEmpty() -> (if (sender.isNotEmpty()) "$sender 님이" else "구성원이") + " 메시지를 보냈어요\n\"$message\""
        sender.isNotEmpty() -> "$sender 님이 알림을 보냈어요. 잠깐 쉬어 볼까요?"
        else -> data["body"].orEmpty().ifBlank { "구성원이 그만 보라고 알림을 보냈어요" }
    }
}
