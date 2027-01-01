package com.golfrecorder.domain.model

import androidx.annotation.StringRes
import com.golfrecorder.R

/**
 * 상세 결과 화면의 "설정 노트"에 쓰는 표시 이름 — 코스 선택 화면의 스위치 문구
 * ("와치 GPS 켜기"/"꺼져있으면 핸드폰 GPS", "해외 코스 (구글맵 사용)"/"꺼져있으면 카카오맵")와
 * 같은 표현이다. 라운드에는 [LocationSource]/[MapProvider]의 name이 문자열로 저장되며,
 * 알 수 없는 값은 라운드 기본값(PHONE/KAKAO, RoundEntity 참고)으로 본다.
 */
@StringRes
fun locationSourceLabel(locationSource: String): Int =
    if (locationSource == LocationSource.WATCH.name) R.string.watch_gps else R.string.phone_gps

@StringRes
fun mapProviderLabel(mapProvider: String): Int =
    if (mapProvider == MapProvider.GOOGLE.name) R.string.google_map else R.string.kakao_map
