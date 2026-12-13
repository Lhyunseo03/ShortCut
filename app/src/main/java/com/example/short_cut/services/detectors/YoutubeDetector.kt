// YouTube Shorts 검출
// 화면 노드 개수 전환(2->1)과 영상 설명 지문 비교로 '다음 영상으로 넘어감'을 판단한다. 느린 스크롤은 250ms 뒤 다시 확인한다.
package com.example.short_cut.services.detectors

import android.accessibilityservice.AccessibilityService
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import com.example.short_cut.services.ShortCutAccessibilityService

// 1) WINDOW_STATE_CHANGED 때 reel_player_page_container 노드 개수로 진입/이탈 판단
// 2) CONTENT_CHANGED 때 노드 개수가 2 -> 1 로 바뀌고 contentDescription fingerprint 가 달라졌으면 스크롤
//    (유튜브는 TYPE_VIEW_SCROLLED 의 scrollY/dy 가 항상 0 이라 틱톡 방식을 못 씀)
// 천천히 넘기면 2 -> 1 시점에 새 영상 설명이 아직 안 들어와서 fingerprint 가 옛 값으로 읽히고,
// 같은 영상으로 보고 취소돼서 30% 정도 누락됐다. 그래서 같은 지문이면 바로 취소하지 않고 조금 뒤에 다시 확인한다.
class YoutubeDetector : AppDetector(PACKAGE) {
    companion object {
        const val PACKAGE = "com.google.android.youtube"
        const val SHORTS_NODE_ID = "com.google.android.youtube:id/reel_player_page_container"
        const val DEBOUNCE_MS = 500L
        const val NOISE_MS = 1500L
        // 2 -> 1 은 잡혔는데 fingerprint 가 아직 안 바뀌었을 때 이만큼 뒤에 다시 확인.
        // 느린 스크롤에서 새 영상 설명이 들어올 때까지는 기다리고, 다음 스와이프보다는 짧은 값
        const val FINGERPRINT_RECHECK_MS = 250L
        // 진입 fallback 노드 탐색 throttle - CONTENT_CHANGED 는 매우 자주 와서
        // 매 이벤트마다 노드 트리를 뒤지면 비싸므로, 쇼츠 모드 밖에선 이 간격으로만 진입 여부를 확인.
        const val ENTRY_PROBE_MS = 600L
        private const val TAG = "ShortCut"
    }

    private var shortsEnteredTime = 0L
    private var lastCountTime = 0L
    private var lastNodeCount = 0
    private var lastContentDesc = ""
    // 마지막으로 fallback 진입 탐색을 수행한 시각 - ENTRY_PROBE_MS throttle 용
    private var lastEntryProbe = 0L

    private val handler = Handler(Looper.getMainLooper())
    private var pendingRecheck: Runnable? = null

    override fun onEvent(service: AccessibilityService, event: AccessibilityEvent): Outcome {
        val now = System.currentTimeMillis()

        when (event.eventType) {
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED -> {
                val nodeCount = service.countNodesById(SHORTS_NODE_ID)
                if (nodeCount >= 1 && !inShortsMode) {
                    inShortsMode = true
                    shortsEnteredTime = now
                    lastCountTime = now
                    lastNodeCount = nodeCount
                    lastContentDesc = service.getContentFingerprint()
                    Log.d(TAG, "[YT] 쇼츠 진입 노드=$nodeCount")
                    return Outcome(entered = true)
                } else if (nodeCount == 0 && inShortsMode) {
                    // 활성 window 에 노드가 없어도 다른 window (댓글 시트 등) 뒤에 살아있으면 모드 유지
                    if (service.isNodeVisibleInAnyWindow(SHORTS_NODE_ID)) {
                        Log.d(TAG, "[YT] 오버레이 감지 — 쇼츠모드 유지")
                    } else {
                        inShortsMode = false
                        lastNodeCount = 0
                        cancelPendingRecheck()
                        Log.d(TAG, "[YT] 쇼츠모드 OFF")
                        return Outcome(exited = true)
                    }
                }
            }
            AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED -> {
                if (!inShortsMode) {
                    // fallback 진입. WINDOW_STATE_CHANGED 진입 이벤트가 가끔 안 오는 경우 보정.
                    // CONTENT_CHANGED 는 너무 자주 와서 ENTRY_PROBE_MS 간격으로만 노드를 확인한다.
                    if (now - lastEntryProbe >= ENTRY_PROBE_MS) {
                        lastEntryProbe = now
                        val nodeCount = service.countNodesById(SHORTS_NODE_ID)
                        if (nodeCount >= 1) {
                            inShortsMode = true
                            shortsEnteredTime = now
                            lastCountTime = now
                            lastNodeCount = nodeCount
                            lastContentDesc = service.getContentFingerprint()
                            Log.d(TAG, "[YT] (fallback) 쇼츠 진입 노드=$nodeCount")
                            return Outcome(entered = true)
                        }
                    }
                    return Outcome.NONE
                }
                val nodeCount = service.countNodesById(SHORTS_NODE_ID)
                if (lastNodeCount == 2 && nodeCount == 1) {
                    val currentDesc = service.getContentFingerprint()
                    if (currentDesc != lastContentDesc && currentDesc.isNotEmpty()) {
                        lastContentDesc = currentDesc
                        lastNodeCount = nodeCount
                        // 동기 경로에서 이미 확정: 예약된 재확인이 있으면 중복 카운트 방지로 취소
                        cancelPendingRecheck()
                        if (now - shortsEnteredTime < NOISE_MS) {
                            Log.d(TAG, "[YT] 진입 노이즈 무시")
                            return Outcome.NONE
                        }
                        if (now - lastCountTime < DEBOUNCE_MS) return Outcome.NONE
                        lastCountTime = now
                        Log.d(TAG, "[YT] 영상 변경 확인")
                        return Outcome(scrolled = true)
                    } else {
                        // 천천히 넘기면 이 시점에 새 영상 설명이 아직 안 들어와 fingerprint 가 옛 값이다.
                        // 바로 취소하지 않고 FINGERPRINT_RECHECK_MS 뒤에 다시 읽어서 바뀌었으면 그때 카운트.
                        Log.d(TAG, "[YT] 지문 동일 — ${FINGERPRINT_RECHECK_MS}ms 후 재확인 예약")
                        scheduleRecheck(service)
                    }
                }
                lastNodeCount = nodeCount
            }
        }
        return Outcome.NONE
    }

    override fun onPackageLeft() {
        super.onPackageLeft()
        lastNodeCount = 0
        cancelPendingRecheck()
    }

    // 2 -> 1 인데 fingerprint 가 아직 옛 값일 때 호출. FINGERPRINT_RECHECK_MS 뒤 다시 읽어서 영상이 바뀌었으면 서비스에 스크롤을 알린다.
    // 이때는 lastNodeCount 가 이미 1 이라 뒤에 오는 CONTENT_CHANGED 로는 2 -> 1 을 다시 못 잡는다. 이 타이머로만 잡을 수 있음.
    private fun scheduleRecheck(service: AccessibilityService) {
        cancelPendingRecheck()
        val task = Runnable {
            pendingRecheck = null
            if (!inShortsMode) return@Runnable
            val currentDesc = service.getContentFingerprint()
            if (currentDesc.isEmpty() || currentDesc == lastContentDesc) {
                Log.d(TAG, "[YT] 재확인 — 정말 같은 영상 (취소 확정)")
                return@Runnable
            }
            val now = System.currentTimeMillis()
            if (now - shortsEnteredTime < NOISE_MS) {
                Log.d(TAG, "[YT] 재확인 — 진입 노이즈 무시")
                return@Runnable
            }
            if (now - lastCountTime < DEBOUNCE_MS) {
                Log.d(TAG, "[YT] 재확인 — debounce")
                return@Runnable
            }
            lastContentDesc = currentDesc
            lastCountTime = now
            Log.d(TAG, "[YT] 재확인 — 영상 변경 확인 (느린 스크롤 복구)")
            (service as? ShortCutAccessibilityService)?.onDeferredScroll(packageName)
        }
        pendingRecheck = task
        handler.postDelayed(task, FINGERPRINT_RECHECK_MS)
    }

    private fun cancelPendingRecheck() {
        pendingRecheck?.let { handler.removeCallbacks(it) }
        pendingRecheck = null
    }
}
