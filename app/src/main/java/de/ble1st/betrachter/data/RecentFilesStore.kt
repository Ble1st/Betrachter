package de.ble1st.betrachter.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore by preferencesDataStore(name = "betrachter_recent_files")
private const val MAX_ENTRIES = 20

class RecentFilesStore(private val context: Context) {
    private val recentFilesKey = stringPreferencesKey("recent_files_json")
    private val historyEnabledKey = booleanPreferencesKey("history_enabled")

    val recentFiles: Flow<List<RecentFile>> = context.dataStore.data.map { prefs ->
        RecentFilesCodec.decode(prefs[recentFilesKey].orEmpty())
    }

    val historyEnabled: Flow<Boolean> = context.dataStore.data.map { prefs -> prefs[historyEnabledKey] ?: true }

    suspend fun setHistoryEnabled(enabled: Boolean) {
        context.dataStore.edit { prefs -> prefs[historyEnabledKey] = enabled }
    }

    /** Tut nichts, solange der Verlauf ausgeschaltet ist. */
    suspend fun record(uri: String, displayName: String) {
        context.dataStore.edit { prefs ->
            if (prefs[historyEnabledKey] == false) return@edit
            val current = RecentFilesCodec.decode(prefs[recentFilesKey].orEmpty())
            val existing = current.find { it.uri == uri }
            val updated = listOf(RecentFile(uri, displayName, System.currentTimeMillis(), existing?.lastViewedPage ?: 0)) +
                current.filterNot { it.uri == uri }
            prefs[recentFilesKey] = RecentFilesCodec.encode(updated.take(MAX_ENTRIES))
        }
    }

    suspend fun updateLastViewedPage(uri: String, page: Int) {
        context.dataStore.edit { prefs ->
            if (prefs[historyEnabledKey] == false) return@edit
            val current = RecentFilesCodec.decode(prefs[recentFilesKey].orEmpty())
            val updated = current.map { if (it.uri == uri) it.copy(lastViewedPage = page) else it }
            prefs[recentFilesKey] = RecentFilesCodec.encode(updated)
        }
    }


    suspend fun remove(uri: String) {
        context.dataStore.edit { prefs ->
            val current = RecentFilesCodec.decode(prefs[recentFilesKey].orEmpty())
            prefs[recentFilesKey] = RecentFilesCodec.encode(current.filterNot { it.uri == uri })
        }
    }

    suspend fun clear() {
        context.dataStore.edit { prefs -> prefs.remove(recentFilesKey) }
    }
}
