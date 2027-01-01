package com.golfrecorder.wear

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Test

class StringResourcesTest {
    private val hangul = Regex("[가-힣]")

    @Test
    fun `한국어와 영어 문구의 이름이 같다`() {
        assertEquals(StringFiles.korean.keys.map(::baseName).toSortedSet(), StringFiles.english.keys.map(::baseName).toSortedSet())
    }

    @Test
    fun `같은 문구는 두 언어에서 같은 인자를 쓴다`() {
        val koreanArguments = StringFiles.korean.entries.associate { baseName(it.key) to arguments(it.value) }
        val different = StringFiles.english.filter { (name, text) -> arguments(text) != koreanArguments[baseName(name)] }
        assertEquals(emptyMap<String, String>(), different)
    }

    @Test
    fun `영어 문구에 한글이 섞여 있지 않다`() {
        assertEquals(emptyMap<String, String>(), StringFiles.english.filterValues { hangul.containsMatchIn(it) })
    }

    /** 코드에 한국어를 바로 쓰면 영어 화면에도 한국어가 나온다 — 화면 문구는 strings.xml 두 파일에 넣는다. */
    @Test
    fun `코드에 한국어 문구를 직접 쓰지 않는다`() {
        val commentOrString = Regex("""//[^\n]*|/\*[\s\S]*?\*/|"(?:\\.|[^"\\])*+"|'(?:\\.|[^'\\])'""")
        val found = File("src/main/kotlin").walk().filter { it.extension == "kt" }.flatMap { file ->
            commentOrString.replace(file.readText()) { if (it.value.startsWith("/")) "" else it.value }
                .lines().filter { hangul.containsMatchIn(it) }.map { "${file.name}: ${it.trim()}" }
        }.toList()
        assertEquals(emptyList<String>(), found)
    }

    private fun baseName(name: String) = name.substringBefore('#')

    private fun arguments(text: String) = Regex("""%\d\$[sd]""").findAll(text).map { it.value }.toSortedSet()
}
