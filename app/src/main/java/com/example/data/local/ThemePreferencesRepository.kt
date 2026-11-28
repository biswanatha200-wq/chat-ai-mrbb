package com.example.data.local

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.data.model.AcceleratorType
import com.example.ui.theme.ThemeMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.personaChatPrefs by preferencesDataStore(name = "personachat_prefs")

class ThemePreferencesRepository(private val context: Context) {

    private object Keys {
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val LOCAL_ENDPOINT = stringPreferencesKey("local_gguf_endpoint")
        val DEFAULT_ACCELERATOR = stringPreferencesKey("default_accelerator")
        val E2EE_PASSPHRASE = stringPreferencesKey("e2ee_passphrase")
        val ONBOARDED_LOCAL = booleanPreferencesKey("onboarded_local")
        val AUTO_CLOUD_FALLBACK = booleanPreferencesKey("auto_cloud_fallback")
    }

    val themeModeFlow: Flow<ThemeMode> = context.personaChatPrefs.data.map { prefs ->
        val raw = prefs[Keys.THEME_MODE]
        ThemeMode.entries.firstOrNull { it.name == raw } ?: ThemeMode.SYSTEM
    }

    val localEndpointFlow: Flow<String> = context.personaChatPrefs.data.map { prefs ->
        prefs[Keys.LOCAL_ENDPOINT] ?: "http://127.0.0.1:8080/v1/chat/completions"
    }

    val defaultAcceleratorFlow: Flow<AcceleratorType> = context.personaChatPrefs.data.map { prefs ->
        AcceleratorType.fromRaw(prefs[Keys.DEFAULT_ACCELERATOR])
    }

    val e2eePassphraseFlow: Flow<String> = context.personaChatPrefs.data.map { prefs ->
        prefs[Keys.E2EE_PASSPHRASE] ?: ""
    }

    val localOnboardedFlow: Flow<Boolean> = context.personaChatPrefs.data.map { prefs ->
        prefs[Keys.ONBOARDED_LOCAL] ?: false
    }

    val autoCloudFallbackFlow: Flow<Boolean> = context.personaChatPrefs.data.map { prefs ->
        prefs[Keys.AUTO_CLOUD_FALLBACK] ?: true
    }

    suspend fun setThemeMode(mode: ThemeMode) {
        context.personaChatPrefs.edit { it[Keys.THEME_MODE] = mode.name }
    }

    suspend fun setLocalEndpoint(url: String) {
        context.personaChatPrefs.edit { it[Keys.LOCAL_ENDPOINT] = url.trim() }
    }

    suspend fun setDefaultAccelerator(accelerator: AcceleratorType) {
        context.personaChatPrefs.edit { it[Keys.DEFAULT_ACCELERATOR] = accelerator.name }
    }

    suspend fun setE2eePassphrase(passphrase: String) {
        context.personaChatPrefs.edit { it[Keys.E2EE_PASSPHRASE] = passphrase }
    }

    suspend fun setLocalOnboarded(completed: Boolean) {
        context.personaChatPrefs.edit { it[Keys.ONBOARDED_LOCAL] = completed }
    }

    suspend fun setAutoCloudFallback(enabled: Boolean) {
        context.personaChatPrefs.edit { it[Keys.AUTO_CLOUD_FALLBACK] = enabled }
    }
}
