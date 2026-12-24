package com.imessagepx.app.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "imessagepx_settings")

class SettingsStore(private val context: Context) {
    private val keyUrl = stringPreferencesKey("server_url")
    private val keyToken = stringPreferencesKey("auth_token")

    val configFlow: Flow<BridgeConfig> = context.dataStore.data.map { prefs ->
        BridgeConfig(
            serverUrl = prefs[keyUrl] ?: "",
            token = prefs[keyToken] ?: "",
        )
    }

    suspend fun save(serverUrl: String, token: String) {
        context.dataStore.edit { prefs ->
            prefs[keyUrl] = serverUrl.trim().trimEnd('/')
            prefs[keyToken] = token.trim()
        }
    }

    suspend fun clear() {
        context.dataStore.edit { prefs ->
            prefs.remove(keyUrl)
            prefs.remove(keyToken)
        }
    }
}
