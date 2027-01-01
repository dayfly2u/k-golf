package com.golfrecorder.domain.model

import com.golfrecorder.StringFiles
import org.junit.Assert.assertEquals
import org.junit.Test

class RoundSetupLabelsTest {

    @Test
    fun `location source label names the device used for shot GPS`() {
        assertEquals("와치 GPS", StringFiles.korean(locationSourceLabel(LocationSource.WATCH.name)))
        assertEquals("핸드폰 GPS", StringFiles.korean(locationSourceLabel(LocationSource.PHONE.name)))
    }

    @Test
    fun `map provider label names the map used for the round`() {
        assertEquals("카카오맵", StringFiles.korean(mapProviderLabel(MapProvider.KAKAO.name)))
        assertEquals("구글맵", StringFiles.korean(mapProviderLabel(MapProvider.GOOGLE.name)))
    }

    @Test
    fun `unknown stored values fall back to the round defaults`() {
        assertEquals("핸드폰 GPS", StringFiles.korean(locationSourceLabel("")))
        assertEquals("카카오맵", StringFiles.korean(mapProviderLabel("something-else")))
    }
}
