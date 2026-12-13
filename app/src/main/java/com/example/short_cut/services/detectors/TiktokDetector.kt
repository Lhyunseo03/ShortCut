// TikTok 추천 피드 검출
// ViewPager 가 페이지 경계에 멈추는 순간(스냅)을 1회로 센다. 글로벌, 트릴 두 패키지를 같은 방식으로 처리한다.
package com.example.short_cut.services.detectors

import android.accessibilityservice.AccessibilityService
import android.graphics.Rect
import android.util.Log
import android.view.accessibility.AccessibilityEvent

// viewpager 의 TYPE_VIEW_SCROLLED 이벤트가 scrollY/dy 를 제대로 준다 (한 페이지 약 1989px, viewpager 높이와 같음).
// 그래서 scrollY 가 페이지 높이(H)의 배수 근처에 멈추면 1회로 센다.
// H 는 src.getBoundsInScreen() 으로 매번 읽는다 (기기마다 다르고 회전하면 바뀜).
// 패키지가 두 종류(com.zhiliaoapp.musically / com.ss.android.ugc.trill)라 인스턴스를 두 개 만들어 서비스에 등록한다.
class TiktokDetector(packageName: String) : AppDetector(packageName) {
    companion object {
        const val PACKAGE_GLOBAL = "com.zhiliaoapp.musically"
        const val PACKAGE_TRILL = "com.ss.android.ugc.trill"
        const val DEBOUNCE_MS = 300L
        const val NOISE_MS = 1500L
        // scrollY 가 페이지 경계에 얼마나 가까워야 "snap 완료" 로 볼지 - H 의 1/10
        const val SNAP_TOLERANCE_DIV = 10
        private const val TAG = "ShortCut"
        private const val VIEWPAGER_CLASS = "androidx.viewpager.widget.ViewPager"
    }

    private var modeEnteredTime = 0L
    private var lastCountTime = 0L
    private var lastPageIdx = 0
    private var pageHeight = 0

    override fun onEvent(service: AccessibilityService, event: AccessibilityEvent): Outcome {
        val now = System.currentTimeMillis()

        if (event.eventType != AccessibilityEvent.TYPE_VIEW_SCROLLED) return Outcome.NONE

        val src = event.source ?: return Outcome.NONE
        try {
            val srcClass = src.className?.toString() ?: ""
            // For You 피드의 ViewPager 스크롤만 본다.
            // 예전엔 resource-id 가 ":id/viewpager" 로 끝나는지 봤는데 트릴은 id 가 난독화돼 있어서(예: com.ss.android.ugc.trill:id/hhd)
            // 스크롤이 아예 감지가 안 됐다. 이벤트는 서비스에서 이미 틱톡 패키지로 걸러서 오니까 여기선 ViewPager 클래스만 확인한다.
            if (srcClass != VIEWPAGER_CLASS) return Outcome.NONE

            // page height: viewpager 실제 화면 높이
            val bounds = Rect()
            src.getBoundsInScreen(bounds)
            val h = bounds.height()
            if (h > 0) pageHeight = h
            val H = pageHeight
            if (H <= 0) return Outcome.NONE

            val scrollY = event.scrollY
            if (scrollY < 0) return Outcome.NONE

            // 첫 viewpager scroll = For You 진입 신호.
            // 틱톡은 SCROLLED 가 스와이프가 끝났을 때 한 번만 오는 경우가 많아서, 첫 SCROLLED 가 곧 첫 스와이프다.
            // 진입 신호로만 쓰면 첫 스크롤이 안 세지므로, scrollY 가 페이지 경계에 딱 멈춰 있으면 카운트도 같이 한다.
            // (그냥 화면에 들어오기만 했으면 보통 scrollY=0 이라 baseline 만 잡힘)
            if (!inShortsMode) {
                inShortsMode = true
                modeEnteredTime = now
                val firstPageIdx = (scrollY + H / 2) / H
                val tol = H / SNAP_TOLERANCE_DIV
                val snapped = firstPageIdx > 0 && Math.abs(scrollY - firstPageIdx * H) <= tol
                // baseline 설정
                //  - snapped: 이미 스와이프가 끝난 상태로 진입 -> 이전 페이지를 baseline 으로 잡고 이번에 카운트
                //  - 그 외(fling 중간에 첫 SCROLLED 가 온 경우 포함): 도착 페이지(반올림)가 아니라 출발 페이지(내림)를 baseline 으로.
                //    도착 페이지로 잡았더니 뒤에 오는 완료 이벤트가 같은 페이지로 처리돼 첫 스크롤이 안 세졌다.
                lastPageIdx = if (snapped) (firstPageIdx - 1).coerceAtLeast(0) else (scrollY / H)
                if (snapped) lastCountTime = now
                Log.d(TAG, "[TT] For You 진입 H=$H scrollY=$scrollY idx=$firstPageIdx snapped=$snapped → baseline=$lastPageIdx")
                return Outcome(entered = true, scrolled = snapped)
            }

            // 현재 페이지 인덱스(반올림). lastPageIdx 와 같으면 fling 중 - 스킵.
            val pageIdx = (scrollY + H / 2) / H
            if (pageIdx == lastPageIdx) return Outcome.NONE

            // snap 근접 검증: fling 중간값(예: scrollY=3348, H=1989, idx=2지만 실제론 미정착) 제외.
            // 정착했다면 scrollY 가 pageIdx*H 에 가까움.
            val expected = pageIdx * H
            val tolerance = H / SNAP_TOLERANCE_DIV
            if (Math.abs(scrollY - expected) > tolerance) return Outcome.NONE

            if (now - lastCountTime < DEBOUNCE_MS) {
                lastPageIdx = pageIdx
                return Outcome.NONE
            }

            lastPageIdx = pageIdx
            lastCountTime = now
            Log.d(TAG, "[TT] 스크롤 scrollY=$scrollY H=$H idx=$pageIdx")
            return Outcome(scrolled = true)
        } finally {
            src.recycle()
        }
    }

    override fun onPackageLeft() {
        super.onPackageLeft()
        lastPageIdx = 0
    }
}
