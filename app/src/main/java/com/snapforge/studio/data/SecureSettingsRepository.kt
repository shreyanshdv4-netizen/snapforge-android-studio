package com.snapforge.studio.data

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.snapforge.studio.model.AiProvider
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class ApiSettingsState(
    val selectedProvider: AiProvider = AiProvider.POLLINATIONS,
    val geminiApiKey: String = "",
    val geminiModel: String = DEFAULT_GEMINI_MODEL,
    val huggingFaceApiKey: String = "",
    val huggingFaceModel: String = DEFAULT_HF_MODEL,
    val darkThemePreference: ThemeMode = ThemeMode.SYSTEM
) {
    companion object {
        const val DEFAULT_GEMINI_MODEL = "gemini-nano-banana-2.1"
        const val DEFAULT_HF_MODEL = "black-forest-labs/FLUX.1-schnell"
    }
}

enum class ThemeMode(val displayName: String) {
    SYSTEM("System Default"),
    DARK("Dark Theme"),
    LIGHT("Light Theme")
}

class SecureSettingsRepository(context: Context) {

    private val appContext = context.applicationContext

    private val prefs: SharedPreferences by lazy {
        try {
            val masterKey = MasterKey.Builder(appContext)
                .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                .build()
            EncryptedSharedPreferences.create(
                appContext,
                PREFS_NAME,
                masterKey,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
            )
        } catch (_: Exception) {
            // Fallback only if hardware keystore is corrupted on a custom ROM
            appContext.getSharedPreferences("${PREFS_NAME}_fallback", Context.MODE_PRIVATE)
        }
    }

    private val _settingsFlow = MutableStateFlow(readSettings())
    val settingsFlow: StateFlow<ApiSettingsState> = _settingsFlow.asStateFlow()

    private fun readSettings(): ApiSettingsState {
        val providerName = prefs.getString(KEY_PROVIDER, AiProvider.POLLINATIONS.name)
            ?: AiProvider.POLLINATIONS.name
        val provider = runCatching { AiProvider.valueOf(providerName) }
            .getOrDefault(AiProvider.POLLINATIONS)

        val themeName = prefs.getString(KEY_THEME, ThemeMode.SYSTEM.name) ?: ThemeMode.SYSTEM.name
        val themeMode = runCatching { ThemeMode.valueOf(themeName) }
            .getOrDefault(ThemeMode.SYSTEM)

        return ApiSettingsState(
            selectedProvider = provider,
            geminiApiKey = prefs.getString(KEY_GEMINI_API_KEY, "")?.trim().orEmpty(),
            geminiModel = prefs.getString(KEY_GEMINI_MODEL, ApiSettingsState.DEFAULT_GEMINI_MODEL)
                ?.trim()
                ?.ifEmpty { ApiSettingsState.DEFAULT_GEMINI_MODEL }
                ?: ApiSettingsState.DEFAULT_GEMINI_MODEL,
            huggingFaceApiKey = prefs.getString(KEY_HF_API_KEY, "")?.trim().orEmpty(),
            huggingFaceModel = prefs.getString(KEY_HF_MODEL, ApiSettingsState.DEFAULT_HF_MODEL)
                ?.trim()
                ?.ifEmpty { ApiSettingsState.DEFAULT_HF_MODEL }
                ?: ApiSettingsState.DEFAULT_HF_MODEL,
            darkThemePreference = themeMode
        )
    }

    fun updateProvider(provider: AiProvider) {
        prefs.edit().putString(KEY_PROVIDER, provider.name).apply()
        _settingsFlow.value = readSettings()
    }

    fun saveApiKeys(
        provider: AiProvider,
        geminiKey: String,
        geminiModel: String,
        huggingFaceKey: String,
        huggingFaceModel: String
    ) {
        prefs.edit()
            .putString(KEY_PROVIDER, provider.name)
            .putString(KEY_GEMINI_API_KEY, geminiKey.trim())
            .putString(
                KEY_GEMINI_MODEL,
                geminiModel.trim().ifEmpty { ApiSettingsState.DEFAULT_GEMINI_MODEL }
            )
            .putString(KEY_HF_API_KEY, huggingFaceKey.trim())
            .putString(
                KEY_HF_MODEL,
                huggingFaceModel.trim().ifEmpty { ApiSettingsState.DEFAULT_HF_MODEL }
            )
            .apply()
        _settingsFlow.value = readSettings()
    }

    fun clearAllApiKeys() {
        prefs.edit()
            .remove(KEY_GEMINI_API_KEY)
            .remove(KEY_HF_API_KEY)
            .putString(KEY_PROVIDER, AiProvider.POLLINATIONS.name)
            .apply()
        _settingsFlow.value = readSettings()
    }

    fun updateThemeMode(mode: ThemeMode) {
        prefs.edit().putString(KEY_THEME, mode.name).apply()
        _settingsFlow.value = readSettings()
    }

    companion object {
        private const val PREFS_NAME = "snapforge_secure_prefs"
        private const val KEY_PROVIDER = "selected_ai_provider"
        private const val KEY_GEMINI_API_KEY = "gemini_api_key"
        private const val KEY_GEMINI_MODEL = "gemini_model_name"
        private const val KEY_HF_API_KEY = "hf_api_key"
        private const val KEY_HF_MODEL = "hf_model_name"
        private const val KEY_THEME = "theme_mode"
    }
}
