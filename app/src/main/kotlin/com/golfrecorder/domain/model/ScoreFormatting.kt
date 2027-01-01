package com.golfrecorder.domain.model

import androidx.annotation.StringRes
import com.golfrecorder.R

/** 파 대비 점수를 "+3"/"E"/"-2" 형식으로. 결과 화면 스코어카드와 홀 기록 화면의
 * "현재 스코어"가 같은 포맷을 쓴다. */
fun formatToPar(scoreToPar: Int): String = when {
    scoreToPar == 0 -> "E"
    scoreToPar > 0 -> "+$scoreToPar"
    else -> "$scoreToPar"
}

/** 홀 하나의 파 대비 점수를 점수 레벨 구간으로: 0=버디 이하(별도 금색), 1=파, 2=보기, 3=더블,
 * 4=트리플 이상. 1~4구간은 홈의 총타수 배지(strokeScoreTier)와 같은 4색이고, 결과 화면
 * 스코어카드/비율 막대가 공유하는 기준이다. */
fun holeScoreTier(scoreToPar: Int): Int = when {
    scoreToPar <= -1 -> 0
    scoreToPar == 0 -> 1
    scoreToPar == 1 -> 2
    scoreToPar == 2 -> 3
    else -> 4
}

/** [holeScoreTier] 구간(0~4)의 이름 — 결과 화면 홀 결과 비율 범례용. 인덱스 계산 대신 이 함수로
 * 찾는다(목록 인덱스를 잘못 계산해 범례가 크래시한 적이 있다). */
@StringRes
fun scoreTierLabel(tier: Int): Int = when (tier) {
    0 -> R.string.score_birdie_or_better
    1 -> R.string.par
    2 -> R.string.score_bogey
    3 -> R.string.score_double
    else -> R.string.score_triple_plus
}

/** 라운드 총타수를 점수 레벨 구간으로(홈 배지): 82 미만=0(언더를 뜻하는, 홀 점수의 버디 이하와 같은 금색),
 * 82~89=1, 90~94=2, 95~99=3, 100 이상=4. 기록이 없는 0 이하는 null(배지 색 없음). */
fun strokeScoreTier(strokes: Int): Int? = when {
    strokes <= 0 -> null
    strokes < 82 -> 0
    strokes in 82..89 -> 1
    strokes in 90..94 -> 2
    strokes in 95..99 -> 3
    strokes >= 100 -> 4
    else -> null
}

/** 홀 하나의 파 대비 결과 이름 — 구간은 결과 화면 홀 결과 비율([scoreTierLabel])과 같다. 버디 이하만 따로 두는 건
 * 영어 "Birdie or better"가 좁은 자리(다음 홀 버튼, 홀 리뷰 헤더)에 안 들어가서다(한국어는 두 문구가 같다). */
@StringRes
fun scoreGradeLabel(scoreToPar: Int): Int {
    val tier = holeScoreTier(scoreToPar)
    return if (tier == 0) R.string.score_under_par else scoreTierLabel(tier)
}
