package de.ble1st.betrachter.data

import org.json.JSONArray
import org.json.JSONObject

/** Kleine, abhängigkeitsfreie JSON-Serialisierung für die Zuletzt-geöffnet-Liste; `org.json` ist
 * Teil des Android-SDKs, eine eigene JSON-Bibliothek wäre für diese Handvoll Felder überdimensioniert. */
object RecentFilesCodec {
    fun encode(files: List<RecentFile>): String {
        val array = JSONArray()
        files.forEach { file ->
            array.put(
                JSONObject().apply {
                    put("uri", file.uri)
                    put("displayName", file.displayName)
                    put("lastOpenedMillis", file.lastOpenedMillis)
                    put("lastViewedPage", file.lastViewedPage)
                },
            )
        }
        return array.toString()
    }

    fun decode(json: String): List<RecentFile> {
        if (json.isBlank()) return emptyList()
        return runCatching {
            val array = JSONArray(json)
            (0 until array.length()).map { index ->
                val obj = array.getJSONObject(index)
                RecentFile(
                    uri = obj.getString("uri"),
                    displayName = obj.getString("displayName"),
                    lastOpenedMillis = obj.getLong("lastOpenedMillis"),
                    lastViewedPage = obj.optInt("lastViewedPage", 0),
                )
            }
        }.getOrDefault(emptyList())
    }
}
