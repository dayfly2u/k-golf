package com.golfrecorder.wear

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.w3c.dom.Element

/** 문구 파일(res/values, res/values-ko)을 직접 읽는 테스트 도구. 복수형은 "이름#one"처럼 수량을 붙인 이름으로 담는다. */
object StringFiles {
    /** translatable="false"인 것은 한 파일에만 있어도 되므로 뺀다. */
    val english: Map<String, String> = load("values")
    val korean: Map<String, String> = load("values-ko")

    fun korean(id: Int): String = korean.getValue(nameOf(id))

    private fun nameOf(id: Int): String = R.string::class.java.fields.single { it.getInt(null) == id }.name

    private fun load(dir: String): Map<String, String> {
        val root = DocumentBuilderFactory.newInstance().newDocumentBuilder()
            .parse(File("src/main/res/$dir/strings.xml")).documentElement
        return buildMap {
            root.elements("string").filter { it.getAttribute("translatable") != "false" }
                .forEach { put(it.getAttribute("name"), unescape(it.textContent)) }
            root.elements("plurals").forEach { plural ->
                plural.elements("item").forEach { put("${plural.getAttribute("name")}#${it.getAttribute("quantity")}", unescape(it.textContent)) }
            }
        }
    }

    private fun Element.elements(tag: String): List<Element> =
        getElementsByTagName(tag).let { nodes -> List(nodes.length) { nodes.item(it) as Element } }

    private fun unescape(text: String): String =
        Regex("""\\(u([0-9a-fA-F]{4})|.)""").replace(text) { match ->
            val code = match.groupValues[2]
            when {
                code.isNotEmpty() -> code.toInt(16).toChar().toString()
                match.groupValues[1] == "n" -> "\n"
                else -> match.groupValues[1]
            }
        }
}
