package com.golfrecorder.wear

import androidx.annotation.StringRes

/** 이 홀 결과 이름 — 시안(WatchPlay.dc.html)의 names 표와 같다. 표에 없는 값은 null(화면에는 부호 숫자로 보인다). */
@StringRes
fun holeGradeLabel(scoreToPar: Int): Int? = when (scoreToPar) {
    -3 -> R.string.grade_albatross
    -2 -> R.string.grade_eagle
    -1 -> R.string.grade_birdie
    0 -> R.string.grade_par
    1 -> R.string.grade_bogey
    2 -> R.string.grade_double
    3 -> R.string.grade_triple
    else -> null
}

/** 합계 표기: 양수 `+5`, 0은 `0`, 음수 `-2` (폰의 "E"와 다름 — 시안 로직). */
fun formatTotal(scoreToPar: Int): String = if (scoreToPar > 0) "+$scoreToPar" else "$scoreToPar"

/** "이 홀 {strokes}타 · {등급}" 줄. 타수가 0이면 [scoreToPar]는 null(등급 자리에 "-"). 등급 글자는 [holeGradeText]. */
data class HoleSummary(val strokes: Int, val scoreToPar: Int?)

fun holeSummary(strokes: Int, par: Int): HoleSummary =
    HoleSummary(strokes, if (strokes > 0) strokes - par else null)

/** 이 홀 총타수 = 그린까지 + 숏게임 + 퍼팅. */
fun holeStrokes(state: RoundUiState): Int = state.strokesToGreen + state.strokesShortGame + state.strokesPutt

/**
 * 폰이 보낸 숏게임·퍼팅 값을 해석한 결과. [shortGameSupported]가 false면 구버전 폰이라 숏게임 키가 없었고,
 * 그때 [putt]는 폰이 숏게임과 합쳐서 보낸 값이다(숏게임 줄은 0으로 두고 +/-는 비활성으로 둔다).
 */
data class StrokeSplit(val shortGame: Int, val putt: Int, val shortGameSupported: Boolean)

/** [shortGame]은 상태에 숏게임 키가 없으면 null. */
fun strokeSplit(shortGame: Int?, putt: Int): StrokeSplit =
    StrokeSplit(shortGame = shortGame ?: 0, putt = putt, shortGameSupported = shortGame != null)

/** 합계 = 현재 홀 이전까지의 파 대비 합 + (이 홀을 치기 시작했으면 이 홀의 파 대비). */
fun runningTotal(scoreBefore: Int, holeStrokes: Int, par: Int): Int =
    scoreBefore + if (holeStrokes > 0) holeStrokes - par else 0

enum class RingSegment { DONE, CURRENT, REMAINING }

/** 진행 링의 칸 상태 — 홀 번호 1..[holeCount] 순서. */
fun ringSegments(holeCount: Int, currentHole: Int): List<RingSegment> =
    List(holeCount.coerceAtLeast(0)) { index ->
        val hole = index + 1
        when {
            hole < currentHole -> RingSegment.DONE
            hole == currentHole -> RingSegment.CURRENT
            else -> RingSegment.REMAINING
        }
    }

enum class StatusBadge { CONNECTED, DISCONNECTED, GPS_FAILURE }

/** 맨 위 상태 줄에 무엇을 보일지 — 잠깐 뜨는 GPS 실패가 가장 우선, 그다음 연결 끊김. */
fun statusBadge(isPhoneConnected: Boolean, showGpsFailure: Boolean): StatusBadge = when {
    showGpsFailure -> StatusBadge.GPS_FAILURE
    !isPhoneConnected -> StatusBadge.DISCONNECTED
    else -> StatusBadge.CONNECTED
}

enum class HoleMoveDirection { NEXT, PREVIOUS }

@StringRes
fun holeMoveCaption(direction: HoleMoveDirection): Int = when (direction) {
    HoleMoveDirection.NEXT -> R.string.moving_to_next
    HoleMoveDirection.PREVIOUS -> R.string.moving_to_previous
}
