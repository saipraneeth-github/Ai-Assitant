package com.example.myassistant.data

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import java.io.IOException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import org.json.JSONObject

private val Context.placesDataStore by preferencesDataStore(name = "places")

/**
 * Saved destinations (T-074): "home", "work", and custom labels → address text, persisted with
 * DataStore. Addresses stay on the device; navigation hands them to the maps app only when the
 * user asks. The pure [PlacesCodec] is unit-tested on the JVM; this wrapper is Android-bound.
 */
class PlacesStore(private val context: Context) {

    val places: Flow<Map<String, String>> = context.placesDataStore.data
        .map { PlacesCodec.decode(it[PLACES_JSON]) }
        .catch { error -> if (error is IOException) emit(emptyMap()) else throw error }

    /** Saves (or replaces) a label. Returns false for an invalid label or blank address. */
    suspend fun save(label: String, address: String): Boolean {
        val normalized = PlacesCodec.normalizeLabel(label) ?: return false
        val clean = address.trim().take(200)
        if (clean.isEmpty()) return false
        context.placesDataStore.edit { prefs ->
            val map = PlacesCodec.decode(prefs[PLACES_JSON]).toMutableMap()
            map[normalized] = clean
            prefs[PLACES_JSON] = PlacesCodec.encode(map)
        }
        return true
    }

    suspend fun lookup(label: String): String? {
        val normalized = PlacesCodec.normalizeLabel(label) ?: return null
        return PlacesCodec.decode(context.placesDataStore.data.first()[PLACES_JSON])[normalized]
    }

    suspend fun remove(label: String): Boolean {
        val normalized = PlacesCodec.normalizeLabel(label) ?: return false
        var removed = false
        context.placesDataStore.edit { prefs ->
            val map = PlacesCodec.decode(prefs[PLACES_JSON]).toMutableMap()
            removed = map.remove(normalized) != null
            prefs[PLACES_JSON] = PlacesCodec.encode(map)
        }
        return removed
    }

    private companion object {
        val PLACES_JSON = stringPreferencesKey("places_json")
    }
}
