package com.golfrecorder.ui.history

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.golfrecorder.R
import com.golfrecorder.data.local.dto.RoundSummary
import com.golfrecorder.domain.model.DriverDistanceStats
import com.golfrecorder.domain.model.HoleResult
import com.golfrecorder.domain.model.RoundAggregates
import com.golfrecorder.domain.model.RoundSortMode
import com.golfrecorder.domain.model.TREND_ROUND_COUNT
import com.golfrecorder.domain.model.formatHandicap
import com.golfrecorder.domain.model.formatToPar
import com.golfrecorder.domain.model.hasYearFilter
import com.golfrecorder.domain.model.strokeScoreTier
import com.golfrecorder.ui.common.SortToggle
import com.golfrecorder.ui.theme.GolfFonts
import com.golfrecorder.ui.theme.GolfIcons
import com.golfrecorder.ui.theme.GolfTokens
import com.golfrecorder.ui.theme.scoreTierColor
import com.golfrecorder.ui.theme.scoreTierTextColor
import java.text.NumberFormat
import java.util.Locale
import kotlin.math.roundToInt

private val priceFormat = NumberFormat.getNumberInstance(Locale.KOREA)

@Composable
private fun RowScope.HeaderStat(label: String, value: String) {
    Column(
        modifier = Modifier.weight(1f)
            .background(GolfTokens.CardBackground.copy(alpha = 0.12f), RoundedCornerShape(14.dp))
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(label, fontSize = 12.sp, color = GolfTokens.CardBackground.copy(alpha = 0.85f))
        Text(
            value,
            fontFamily = GolfFonts.NumberFontFamily,
            fontWeight = FontWeight.Bold,
            fontSize = 30.sp,
            lineHeight = 30.sp,
            color = GolfTokens.CardBackground,
        )
    }
}

/** 연도 칩 줄 `전체 · 2026 · 2025 …` — 선택된 칩은 흰 바탕 + 진녹색 굵은 글자, 나머지는 투명 바탕 + 반투명
 * 흰 테두리(시안 Main.dc.html). 연도가 많으면 가로로 스크롤한다. [selectedYear]가 null이면 "전체". */
@Composable
private fun YearChipRow(years: List<Int>, selectedYear: Int?, onSelect: (Int?) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        YearChip(stringResource(R.string.filter_all), selected = selectedYear == null) { onSelect(null) }
        years.forEach { year -> YearChip("$year", selected = selectedYear == year) { onSelect(year) } }
    }
}

/** 바깥 44dp가 터치 영역이고 안쪽 34dp가 눈에 보이는 칩이다. */
@Composable
private fun YearChip(label: String, selected: Boolean, onClick: () -> Unit) {
    val pill = RoundedCornerShape(GolfTokens.ChipCorner)
    Box(
        modifier = Modifier.height(44.dp).selectable(selected = selected, role = Role.Tab, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier.height(34.dp)
                .clip(pill)
                .then(
                    if (selected) {
                        Modifier.background(GolfTokens.CardBackground)
                    } else {
                        Modifier.border(1.dp, GolfTokens.CardBackground.copy(alpha = 0.35f), pill)
                    },
                )
                .padding(horizontal = 14.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                label,
                fontSize = 14.sp,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                color = if (selected) GolfTokens.FieldGreen else GolfTokens.CardBackground,
            )
        }
    }
}

/** 전체 보기(최신순)에서 연도마다 앞에 들어가는 구분선 — `2026 ────── 12회 · 평균 94.8`.
 * [avgTotalStrokes]가 null(그 해에 끝난 18홀 라운드가 없음)이면 평균은 생략한다. */
@Composable
internal fun YearDividerRow(year: Int, roundCount: Int, avgTotalStrokes: Double?, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, top = 8.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            "$year",
            fontFamily = GolfFonts.NumberFontFamily,
            fontWeight = FontWeight.Bold,
            fontSize = 22.sp,
            color = GolfTokens.FieldGreen,
        )
        HorizontalDivider(modifier = Modifier.weight(1f), thickness = 1.dp, color = GolfTokens.Border)
        Text(
            buildString {
                append(pluralStringResource(R.plurals.round_count, roundCount, roundCount))
                if (avgTotalStrokes != null) append(stringResource(R.string.year_avg_suffix, "%.1f".format(avgTotalStrokes)))
            },
            fontSize = 12.sp,
            color = GolfTokens.TextSecondary,
        )
    }
}

/** 시안 홈 헤더 — 로고(깃발 아이콘) + "K-Golf", 테두리 pill "코스 관리"(핀 아이콘), [years]가 2개년 이상이면 연도 칩 줄,
 * 그 아래 반투명 타일 3칸(평균 스코어/베스트스코어/핸디캡 추정)과 "최근 5경기 추이" 버튼. 타일은 전체 기록에 끝난 18홀 라운드가 있을 때만
 * ([showSummary]) 보이고, 선택한 연도에 그런 라운드가 없으면 평균/베스트스코어는 "-"([aggregates]가 null).
 * 핸디캡은 연도와 무관하게 최근 기록 기준이라 [handicap]을 그대로 쓴다. */
@Composable
internal fun HomeHeader(
    aggregates: RoundAggregates?,
    handicap: Double?,
    showSummary: Boolean,
    years: List<Int>,
    selectedYear: Int?,
    onSelectYear: (Int?) -> Unit,
    onManageCourses: () -> Unit,
    onOpenTrend: () -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxWidth()
            .clip(RoundedCornerShape(bottomStart = 26.dp, bottomEnd = 26.dp))
            .background(GolfTokens.FieldGreen)
            .windowInsetsPadding(WindowInsets.statusBars)
            .padding(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(
                    modifier = Modifier.size(32.dp)
                        .background(GolfTokens.CardBackground, RoundedCornerShape(10.dp)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(GolfIcons.Flag, contentDescription = null, modifier = Modifier.size(18.dp), tint = GolfTokens.FieldGreen)
                }
                Text("K-Golf", color = GolfTokens.CardBackground, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            }
            val pill = RoundedCornerShape(22.dp)
            Row(
                modifier = Modifier.height(44.dp)
                    .clip(pill)
                    .border(1.dp, GolfTokens.CardBackground.copy(alpha = 0.35f), pill)
                    .clickable(onClick = onManageCourses)
                    .padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    Icons.Filled.LocationOn,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                    tint = GolfTokens.CardBackground,
                )
                Text(stringResource(R.string.courses_title), color = GolfTokens.CardBackground, fontSize = 14.sp, fontWeight = FontWeight.Medium)
            }
        }
        if (hasYearFilter(years)) {
            YearChipRow(years = years, selectedYear = selectedYear, onSelect = onSelectYear)
        }
        if (showSummary) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    HeaderStat(stringResource(R.string.avg_score), aggregates?.let { "%.1f".format(it.avgTotalStrokes) } ?: "-")
                    HeaderStat(stringResource(R.string.best_score), aggregates?.let { "${it.bestTotalStrokes}" } ?: "-")
                    // 추정 핸디캡(computeEstimatedHandicap) — 18홀 끝난 라운드가 3개 미만이면 "-".
                    HeaderStat(stringResource(R.string.handicap_estimated), handicap?.let { formatHandicap(it) } ?: "-")
                }
                TrendButton(onClick = onOpenTrend)
            }
        }
    }
}

/** 헤더 타일 아래 한 줄 버튼 "최근 5경기 추이 ›" — "코스 관리" pill과 같은 반투명 흰 테두리.
 * 연도 칩과 무관하게 전체 기록의 최근 경기로 그린다(핸디캡과 같음). */
@Composable
private fun TrendButton(onClick: () -> Unit) {
    val pill = RoundedCornerShape(GolfTokens.ChipCorner)
    Box(
        modifier = Modifier.fillMaxWidth()
            .height(GolfTokens.MinTouchTarget)
            .clip(pill)
            .border(1.dp, GolfTokens.CardBackground.copy(alpha = 0.35f), pill)
            .clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            stringResource(R.string.trend_button, TREND_ROUND_COUNT),
            color = GolfTokens.CardBackground,
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium,
        )
    }
}

/** 카드 오른쪽 64dp 정사각 점수 배지 — 총타수 + 파 대비. 색은 총타수의 점수 레벨 색
 * ([strokeScoreTier], 사용자가 정한 구간 색 그대로)이고, 기록이 없을 때만 회색이다. */
@Composable
internal fun RoundScoreBadge(round: RoundSummary) {
    val tier = strokeScoreTier(round.totalStrokes)
    val background = tier?.let { scoreTierColor(it) } ?: GolfTokens.BadgePlain
    val content = tier?.let { scoreTierTextColor(it) } ?: GolfTokens.TextPrimary
    Column(
        modifier = Modifier.size(64.dp).background(background, RoundedCornerShape(16.dp)),
        verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            "${round.totalStrokes}",
            fontFamily = GolfFonts.NumberFontFamily,
            fontWeight = FontWeight.Bold,
            fontSize = 30.sp,
            lineHeight = 30.sp,
            color = content,
        )
        if (round.totalPar > 0) {
            Text(
                formatToPar(round.totalStrokes - round.totalPar),
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                color = content,
            )
        }
    }
}

/** 목록 정렬 토글 `최신순 | 점수순 | 코스순`. */
@Composable
internal fun RoundSortToggle(
    selected: RoundSortMode,
    onSelect: (RoundSortMode) -> Unit,
    modifier: Modifier = Modifier,
) {
    SortToggle(
        options = listOf(
            RoundSortMode.RECENT to stringResource(R.string.sort_latest),
            RoundSortMode.SCORE to stringResource(R.string.sort_score),
            RoundSortMode.COURSE to stringResource(R.string.sort_course),
        ),
        selected = selected,
        onSelect = onSelect,
        modifier = modifier,
    )
}

@Composable
private fun RowScope.StatTile(value: String, label: String) {
    Column(
        modifier = Modifier.weight(1f)
            .background(GolfTokens.Background, RoundedCornerShape(10.dp))
            .padding(horizontal = 4.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            value,
            fontFamily = GolfFonts.NumberFontFamily,
            fontWeight = FontWeight.Bold,
            fontSize = 20.sp,
            lineHeight = 22.sp,
            color = GolfTokens.TextPrimary,
        )
        Text(label, fontSize = 11.sp, color = GolfTokens.TextSecondary)
    }
}

/** 카드를 펼쳤을 때의 내용(사용자 요청으로 시안과 순서가 다르다): 구분선 → 그린피·동반자 →
 * 4칸 통계 타일(GIR/퍼팅/드라이버/벌타) → 리뷰 인용 박스(없으면 "리뷰 남기기" 링크) → "상세 결과 보기 ›".
 * GIR 표시명은 코드명과 반대라 strict가 "GIR". */
@Composable
internal fun RoundCardDetails(
    round: RoundSummary,
    holeResults: List<HoleResult>,
    driverStats: DriverDistanceStats,
    penaltyCount: Int,
    onOpenDetail: () -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        HorizontalDivider(color = GolfTokens.Divider)
        val infoLine = listOfNotNull(
            round.price?.let { stringResource(R.string.price_format, priceFormat.format(it)) },
            round.companions?.takeIf { it.isNotBlank() },
        ).joinToString(" | ")
        if (infoLine.isNotBlank()) {
            Text(infoLine, fontSize = 12.sp, color = GolfTokens.TextSecondary)
        }
        if (holeResults.isNotEmpty()) {
            val total = holeResults.size
            val girPercent = (holeResults.count { it.isStrictGreenInRegulation } * 100.0 / total).roundToInt()
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                StatTile("$girPercent%", "GIR")
                // 결과 화면의 "홀당 퍼팅"과 같은 값(총 퍼팅 / 기록된 홀 수).
                StatTile("%.1f".format(holeResults.sumOf { it.strokesPutt }.toDouble() / total), stringResource(R.string.putts_per_hole_short))
                StatTile(driverStats.avgMeters?.let { "${it.roundToInt()}m" } ?: "-", stringResource(R.string.home_driver))
                StatTile("$penaltyCount", stringResource(R.string.penalties))
            }
        }
        val review = round.review?.trim()?.takeIf { it.isNotEmpty() }
        if (review != null) {
            Text(
                review,
                fontSize = 13.sp,
                lineHeight = 20.sp,
                color = GolfTokens.TextPrimary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth()
                    .background(GolfTokens.QuoteBackground, RoundedCornerShape(12.dp))
                    .padding(horizontal = 12.dp, vertical = 10.dp),
            )
        } else {
            Row(
                modifier = Modifier.clickable(onClick = onOpenDetail).padding(vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Icon(Icons.Filled.Edit, contentDescription = null, modifier = Modifier.size(14.dp), tint = GolfTokens.FieldGreen)
                Text(stringResource(R.string.add_review), fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = GolfTokens.FieldGreen)
            }
        }
        Text(
            stringResource(R.string.see_full_results),
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            color = GolfTokens.FieldGreen,
            textAlign = TextAlign.End,
            modifier = Modifier.fillMaxWidth().clickable(onClick = onOpenDetail),
        )
    }
}
