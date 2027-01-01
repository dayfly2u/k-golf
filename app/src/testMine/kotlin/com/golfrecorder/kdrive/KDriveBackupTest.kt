package com.golfrecorder.kdrive

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.time.ZonedDateTime

class KDriveBackupTest {
    private fun next(now: String) = KDriveBackup.nextRunAt(ZonedDateTime.parse("$now+09:00[Asia/Seoul]")).toLocalDateTime().toString()

    @Test
    fun 다음_1일_0시_10분을_고른다() {
        assertEquals("2027-02-01T00:10", next("2027-01-15T12:00:00"))
        assertEquals("2027-02-01T00:10", next("2027-01-31T23:59:00"))
        assertEquals("2027-02-01T00:10", next("2027-02-01T00:05:00"))
        assertEquals("2027-03-01T00:10", next("2027-02-01T00:10:00"))
        assertEquals("2028-01-01T00:10", next("2027-12-02T00:00:00"))
    }

    @Test
    fun 폴더는_예약_날짜의_지난달이다() {
        assertEquals("2026-12", KDriveBackup.monthFolder(LocalDate.of(2027, 1, 1)))
        assertEquals("2027-02", KDriveBackup.monthFolder(LocalDate.of(2027, 3, 1)))
    }
}
