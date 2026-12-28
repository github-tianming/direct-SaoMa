package com.saoma.quickwheel.data.settings

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.preferencesDataStore
import java.io.IOException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map

private val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(name = "saoma_settings")

/** 应用设置（DataStore 持久化）。音效 / 震动两个开关互相独立。 */
data class AppSettings(
    val soundEnabled: Boolean = true,
    val hapticsEnabled: Boolean = true,
    /** 是否已看过「默认桌面高级模式」说明（3.5 引导只弹一次）。 */
    val launcherPromptSeen: Boolean = false,
)

class UserSettings(context: Context) {

    private val store = context.applicationContext.settingsDataStore

    val settings: Flow<AppSettings> = store.data
        .catch { e -> if (e is IOException) emit(emptyPreferences()) else throw e }
        .map { p ->
            AppSettings(
                soundEnabled = p[KEY_SOUND] ?: true,
                hapticsEnabled = p[KEY_HAPTICS] ?: true,
                launcherPromptSeen = p[KEY_LAUNCHER_PROMPT] ?: false,
            )
        }

    suspend fun setSoundEnabled(enabled: Boolean) {
        store.edit { it[KEY_SOUND] = enabled }
    }

    suspend fun setHapticsEnabled(enabled: Boolean) {
        store.edit { it[KEY_HAPTICS] = enabled }
    }

    suspend fun setLauncherPromptSeen(seen: Boolean) {
        store.edit { it[KEY_LAUNCHER_PROMPT] = seen }
    }

    private companion object {
        val KEY_SOUND = booleanPreferencesKey("sound_enabled")
        val KEY_HAPTICS = booleanPreferencesKey("haptics_enabled")
        val KEY_LAUNCHER_PROMPT = booleanPreferencesKey("launcher_prompt_seen")
    }
}
