package com.example.myassistant.data

import org.json.JSONObject

/** Pure label normalization + JSON codec, testable without Android. */
object PlacesCodec {
    fun normalizeLabel(raw: String): String? {
        val label = raw.lowercase().trim().replace(Regex("\\s+"), " ")
        return label.takeIf {
            it.isNotEmpty() && it.length <= 40 && it.all { c -> c.isLetterOrDigit() || c == ' ' || c == '-' }
        }
    }

    fun encode(places: Map<String, String>): String {
        val obj = JSONObject()
        places.forEach { (label, address) -> obj.put(label, address) }
        return obj.toString()
    }

    fun decode(json: String?): Map<String, String> {
        if (json.isNullOrBlank()) return emptyMap()
        return try {
            val obj = JSONObject(json)
            val result = mutableMapOf<String, String>()
            val keys = obj.keys()
            while (keys.hasNext()) {
                val key = keys.next() as? String ?: continue
                val value = obj.optString(key)
                if (value.isNotEmpty()) result[key] = value
            }
            result
        } catch (e: Exception) {
            emptyMap()
        }
    }
}
