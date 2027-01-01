package com.golfrecorder.ui.common

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.res.stringResource
import com.golfrecorder.R
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** "09.27 (토) 07:10~11:52 (4시간 42분)" — 아직 안 끝난 라운드는 "09.27 (토) 07:10~".
 * 영어는 "Sat, Sep 27 07:10–11:52 (4h 42m)". 홈 카드와 결과 화면 헤더가 같은 형식을 쓴다. */
@Composable
fun formatRoundPeriod(playedAt: Long, finishedAt: Long?): String {
    // 기기 언어가 아니라 지금 쓰이는 문구의 언어를 따른다 — 한국어·영어가 아닌 폰에서 요일만 다른 언어로 섞이지 않게.
    val locale = Locale.forLanguageTag(stringResource(R.string.resource_locale))
    val datePattern = stringResource(R.string.round_period_date_pattern)
    val start = remember(playedAt, datePattern, locale) { SimpleDateFormat(datePattern, locale).format(Date(playedAt)) }
    if (finishedAt == null) return stringResource(R.string.round_period_ongoing, start)
    val end = remember(finishedAt, locale) { SimpleDateFormat("HH:mm", locale).format(Date(finishedAt)) }
    val totalMinutes = (finishedAt - playedAt) / 60_000
    return stringResource(R.string.round_period, start, end, totalMinutes / 60, totalMinutes % 60)
}
