package com.fluxengine.app.settings

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.dataStore by preferencesDataStore(name = "flux_settings")

/**
 * DataStore-backed app settings (spec §04 architecture: DataStore settings;
 * §09 worker modes AUTO/1/2/4/8/16).
 */
class SettingsRepository(private val context: Context) {

    companion object {
        private val AUTO_RESUME = booleanPreferencesKey("auto_resume_on_start")
        private val WORKERS_MODE = stringPreferencesKey("workers_mode")
    private val TRANSPORT_MODE = stringPreferencesKey("transport_mode")

    private const val TRANSPORT_OKHTTP = "okhttp"
        const val MODE_AUTO = "AUTO"
        const val MODE_1 = "1"
        const val MODE_2 = "2"
        const val MODE_4 = "4"
        const val MODE_8 = "8"
        const val MODE_16 = "16"
    }

    val autoResumeOnStart: Flow<Boolean> =
        context.dataStore.data.map { it[AUTO_RESUME] ?: true }

    val workersMode: Flow<String> =
        context.dataStore.data.map { it[WORKERS_MODE] ?: MODE_AUTO }

    suspend fun setAutoResumeOnStart(enabled: Boolean) {
        context.dataStore.edit { it[AUTO_RESUME] = enabled }
    }

    suspend fun setWorkersMode(mode: String) {
        context.dataStore.edit { it[WORKERS_MODE] = mode }
    }

    /** §16 transport selection: OKHTTP (default) / CRONET / AUTO. */
    val transportMode: Flow<String> =
        context.dataStore.data.map { it[TRANSPORT_MODE] ?: TRANSPORT_OKHTTP }

    suspend fun setTransportMode(mode: String) {
        context.dataStore.edit { it[TRANSPORT_MODE] = mode }
    }

    /** One-shot read for startup decisions. */
    suspend fun autoResumeNow(): Boolean = autoResumeOnStart.first()
}
