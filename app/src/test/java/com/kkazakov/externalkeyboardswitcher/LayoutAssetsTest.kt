package com.kkazakov.externalkeyboardswitcher

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class LayoutAssetsTest {

    private val assetsDir = File("src/main/assets/layouts")

    private fun load(id: String): JSONObject =
        JSONObject(File(assetsDir, "$id.json").readText())

    private fun cells(layout: JSONObject, scanCode: Int): List<Any?> {
        val keys = layout.getJSONObject("keys")
        assertTrue("missing scan code $scanCode", keys.has(scanCode.toString()))
        val array = keys.getJSONArray(scanCode.toString())
        assertEquals(8, array.length())
        return (0 until array.length()).map { i ->
            when (val v = array.get(i)) {
                is String -> v
                is JSONObject -> "dead:${v.getInt("dead")}"
                else -> null
            }
        }
    }

    @Test
    fun `all eight layouts exist and are internally consistent`() {
        val expected = setOf(
            "en_us", "en_gb", "de_de", "fr_fr", "ru_ru", "uk_ua", "bg_bds", "bg_phonetic",
        )
        val files = assetsDir.listFiles { f -> f.name.endsWith(".json") }
            ?.map { it.name.removeSuffix(".json") }
            ?.toSet()
            ?: emptySet()
        assertEquals(expected, files)

        for (id in expected) {
            val json = load(id)
            assertEquals(id, json.getString("id"))
            val deadCount = json.getJSONArray("deadKeys").length()
            val keys = json.getJSONObject("keys")
            assertTrue("$id has keys", keys.length() >= 40)
            val names = keys.keys()
            while (names.hasNext()) {
                val scan = names.next()
                val row = keys.getJSONArray(scan)
                assertEquals("$id row $scan cell count", 8, row.length())
                for (i in 0 until row.length()) {
                    when (val v = row.get(i)) {
                        JSONObject.NULL -> Unit
                        is String -> assertTrue("$id row $scan cell $i nonempty", v.isNotEmpty())
                        is JSONObject -> {
                            val idx = v.getInt("dead")
                            assertTrue("$id bad dead index $idx", idx in 0 until deadCount)
                        }

                        else -> throw AssertionError("unexpected cell type in $id: $v")
                    }
                }
            }
            val compose = json.getJSONArray("compose")
            val deadKeys = json.getJSONArray("deadKeys")
            for (i in 0 until compose.length()) {
                val item = compose.getJSONArray(i)
                val idx = item.getInt(0)
                assertTrue("$id compose index", idx in 0 until deadKeys.length())
                assertEquals(1, item.getString(1).length)
                assertTrue(item.getString(2).isNotEmpty())
            }
        }
        assertTrue(File(assetsDir, "NOTICE.txt").isFile)
    }

    @Test
    fun `us layout has qwerty positions and caps-shift matrices`() {
        val us = load("en_us")
        assertEquals(
            listOf("a", "A", "a", "A", "A", "a", "A", "a"),
            cells(us, 30),
        )
        assertEquals(
            listOf("q", "Q", "q", "Q", "Q", "q", "Q", "q"),
            cells(us, 16),
        )
        assertEquals(listOf("1", "!", "1", "!", "1", "!", "1", "!"), cells(us, 2))
        assertFalse(us.getJSONObject("keys").has("57")) // Space passes through natively
    }

    @Test
    fun `german qwertz swaps y and z and maps altgr at`() {
        val de = load("de_de")
        assertEquals("z", cells(de, 21)[0])
        assertEquals("y", cells(de, 44)[0])
        assertEquals("@", cells(de, 16)[2])
        assertEquals("@", cells(de, 16)[6]) // AltGr + Caps stays @ in the generated matrix
        assertEquals("ä", cells(de, 40)[0])
        assertEquals("ö", cells(de, 39)[0])
    }

    @Test
    fun `french azerty top row and dead circumflex exist`() {
        val fr = load("fr_fr")
        assertEquals("a", cells(fr, 16)[0])
        assertEquals("q", cells(fr, 30)[0])
        assertEquals("m", cells(fr, 39)[0])
        assertEquals("&", cells(fr, 2)[0])
        assertEquals("1", cells(fr, 2)[1])
        val deadKeys = fr.getJSONArray("deadKeys")
        val marks = (0 until deadKeys.length()).map { deadKeys.getJSONObject(it).getString("mark") }
        assertTrue("circumflex dead key", "\u0302" in marks)
        val idx = marks.indexOf("\u0302")
        val compose = fr.getJSONArray("compose")
        val pairs = (0 until compose.length()).map {
            val item = compose.getJSONArray(it)
            Triple(item.getInt(0), item.getString(1), item.getString(2))
        }
        assertTrue("e + circumflex composes to ê", Triple(idx, "e", "ê") in pairs)
    }

    @Test
    fun `cyrillic and bulgarian layouts use expected positions`() {
        val ru = load("ru_ru")
        assertEquals("й", cells(ru, 16)[0])
        assertEquals("ф", cells(ru, 30)[0])
        assertEquals("я", cells(ru, 44)[0])

        val uk = load("uk_ua")
        assertEquals("й", cells(uk, 16)[0])
        assertEquals("ф", cells(uk, 30)[0])
        assertEquals("\\", cells(uk, 43)[0])
        assertEquals("ґ", cells(uk, 43)[2])

        val bgPhonetic = load("bg_phonetic")
        assertEquals("я", cells(bgPhonetic, 16)[0])
        assertEquals("а", cells(bgPhonetic, 30)[0])
        assertEquals("з", cells(bgPhonetic, 44)[0])

        val bgBds = load("bg_bds")
        assertEquals(",", cells(bgBds, 16)[0])
        assertEquals("ь", cells(bgBds, 30)[0])
        assertEquals("ю", cells(bgBds, 44)[0])
    }

    @Test
    fun `bulgarian phonetic uses traditional qwerty and capslock mapping`() {
        val bg = load("bg_phonetic")
        val qwerty = listOf(16, 17, 18, 19, 20, 21)
            .joinToString("") { cells(bg, it)[0].asChar() }
        assertEquals("явертъ", qwerty)

        val x = cells(bg, 45)
        assertEquals(listOf("ь", "ѝ", "Ь", "Ѝ"), listOf(x[0], x[1], x[4], x[5]))
        assertEquals("x", x[2])

        assertEquals("ч", cells(bg, 41)[0])
        assertEquals("ш", cells(bg, 26)[0])
        assertEquals("ю", cells(bg, 43)[0])
        assertEquals("ю", cells(bg, 86)[0])
        assertEquals("ж", cells(bg, 47)[0])
        assertEquals("_", cells(bg, 12)[1])
        assertEquals("<", cells(bg, 51)[1])
        assertEquals(">", cells(bg, 52)[1])
    }

    private fun Any?.asChar(): String = this as String

    @Test
    fun `english uk and french layouts include dead keys with spacing fallbacks`() {
        for (id in listOf("en_gb", "de_de", "fr_fr", "uk_ua")) {
            val json = load(id)
            val deadKeys = json.getJSONArray("deadKeys")
            assertTrue("$id dead keys", deadKeys.length() > 0)
            for (i in 0 until deadKeys.length()) {
                val dk = deadKeys.getJSONObject(i)
                assertEquals(1, dk.getString("mark").length)
                assertEquals(1, dk.getString("spacing").length)
                assertTrue(dk.getString("mark").isNotEmpty())
            }
        }
    }
}
