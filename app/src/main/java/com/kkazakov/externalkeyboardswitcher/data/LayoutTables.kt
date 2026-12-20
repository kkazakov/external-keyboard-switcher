package com.kkazakov.externalkeyboardswitcher.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

sealed interface KeyCell {
    data class Text(val text: String) : KeyCell
    data class Dead(val index: Int) : KeyCell
}

data class DeadKeyInfo(
    val mark: String,
    val spacing: String,
)

class LayoutTable(
    val id: String,
    val label: String,
    private val rows: Map<Int, Array<KeyCell?>>,
    val deadKeys: List<DeadKeyInfo>,
    private val compositions: Map<String, String>,
) {
    fun cell(scanCode: Int, shift: Boolean, altGr: Boolean, caps: Boolean): KeyCell? {
        val row = rows[scanCode] ?: return null
        val index = (if (caps) 4 else 0) or (if (altGr) 2 else 0) or (if (shift) 1 else 0)
        return row[index]
    }

    fun hasKey(scanCode: Int): Boolean = rows.containsKey(scanCode)

    fun compose(deadIndex: Int, base: String): String? =
        compositions[composeKey(deadIndex, base)]

    fun spacingFor(deadIndex: Int): String =
        deadKeys.getOrNull(deadIndex)?.spacing ?: ""

    fun markFor(deadIndex: Int): String =
        deadKeys.getOrNull(deadIndex)?.mark ?: ""

    companion object {
        fun composeKey(deadIndex: Int, base: String): String = "$deadIndex\u0001$base"
    }
}

object LayoutRepository {
    private val cache = HashMap<String, LayoutTable>()

    @Synchronized
    fun load(context: Context, layoutId: String): LayoutTable? {
        cache[layoutId]?.let { return it }
        val spec = LayoutCatalog.spec(layoutId) ?: return null
        val table = try {
            context.applicationContext.assets.open("layouts/${spec.id}.json").bufferedReader().use { reader ->
                parse(spec.id, reader.readText())
            }
        } catch (_: Exception) {
            null
        } ?: return null
        cache[layoutId] = table
        return table
    }

    private fun parse(id: String, json: String): LayoutTable {
        val root = JSONObject(json)
        val deadKeysJson = root.optJSONArray("deadKeys") ?: JSONArray()
        val deadKeys = ArrayList<DeadKeyInfo>(deadKeysJson.length())
        for (i in 0 until deadKeysJson.length()) {
            val item = deadKeysJson.getJSONObject(i)
            deadKeys += DeadKeyInfo(item.getString("mark"), item.getString("spacing"))
        }

        val rowsJson = root.getJSONObject("keys")
        val rows = HashMap<Int, Array<KeyCell?>>(rowsJson.length())
        val keys = rowsJson.keys()
        while (keys.hasNext()) {
            val scanCode = keys.next().toInt()
            val cellsJson = rowsJson.getJSONArray(scanCode.toString())
            val cells = arrayOfNulls<KeyCell>(8)
            for (i in 0 until 8) {
                if (cellsJson.isNull(i)) continue
                val value = cellsJson.get(i)
                cells[i] = when (value) {
                    is String -> KeyCell.Text(value)
                    is JSONObject -> KeyCell.Dead(value.getInt("dead"))
                    else -> null
                }
            }
            rows[scanCode] = cells
        }

        val composeJson = root.optJSONArray("compose") ?: JSONArray()
        val compositions = HashMap<String, String>(composeJson.length())
        for (i in 0 until composeJson.length()) {
            val item = composeJson.getJSONArray(i)
            compositions[LayoutTable.composeKey(item.getInt(0), item.getString(1))] = item.getString(2)
        }
        return LayoutTable(
            id = id,
            label = LayoutCatalog.label(id),
            rows = rows,
            deadKeys = deadKeys,
            compositions = compositions,
        )
    }
}
