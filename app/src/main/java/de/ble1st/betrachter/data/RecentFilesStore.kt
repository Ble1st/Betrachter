package de.ble1st.betrachter.data

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore by preferencesDataStore(name = "betrachter_recent_files")
private const val MAX_ENTRIES = 20

class RecentFilesStore(private val context: Context) {
    private val recentFilesKey = stringPreferencesKey("recent_files_json")

    val recentFiles: Flow<List<RecentFile>> = context.dataStore.data.map { prefs ->
        RecentFilesCodec.decode(prefs[recentFilesKey].orEmpty())
    }

    suspend fun record(uri: String, displayName: String) {
        context.dataStore.edit { prefs ->
            val current = RecentFilesCodec.decode(prefs[recentFilesKey].orEmpty())
            val updated = listOf(RecentFile(uri, displayName, System.currentTimeMillis())) +
                current.filterNot { it.uri == uri }
            prefs[recentFilesKey] = RecentFilesCodec.encode(updated.take(MAX_ENTRIES))
        }
    }

    suspend fun remove(uri: String) {
        context.dataStore.edit { prefs ->
            val current = RecentFilesCodec.decode(prefs[recentFilesKey].orEmpty())
            prefs[recentFilesKey] = RecentFilesCodec.encode(current.filterNot { it.uri == uri })
        }
    }
}
