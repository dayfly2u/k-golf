package com.golfrecorder.data.repository

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class YoutubeUrlTest {
    @Test
    fun `유튜브 앱이 공유하는 주소를 그대로 꺼낸다`() {
        listOf(
            "https://youtu.be/abc_DEF-123?si=xyz",
            "https://youtube.com/shorts/abc_DEF-123?si=xyz",
            "https://www.youtube.com/watch?v=abc_DEF-123&t=10s",
            "https://youtube.com/live/abc_DEF-123?si=xyz",
            "https://m.youtube.com/watch?v=abc_DEF-123",
        ).forEach {
            assertEquals(it, extractYoutubeUrl(it))
            assertTrue(it, isValidYoutubeUrl(it))
        }
    }

    @Test
    fun `제목이 같이 붙어 와도 주소만 꺼낸다`() {
        assertEquals(
            "https://youtu.be/abc?si=xyz",
            extractYoutubeUrl("예시 골프장 라운딩\nhttps://youtu.be/abc?si=xyz 같이 봐요"),
        )
    }

    @Test
    fun `유튜브 영상이 아니면 null`() {
        assertNull(extractYoutubeUrl(null))
        assertNull(extractYoutubeUrl(""))
        assertNull(extractYoutubeUrl("그냥 글"))
        assertNull(extractYoutubeUrl("https://example.com/watch?v=abc"))
        assertNull(extractYoutubeUrl("https://www.youtube.com/@channel"))
    }

    @Test
    fun `직접 입력은 주소로 시작해야 한다`() {
        assertFalse(isValidYoutubeUrl("제목 https://youtu.be/abc"))
        assertTrue(isValidYoutubeUrl(" https://youtu.be/abc "))
    }
}
