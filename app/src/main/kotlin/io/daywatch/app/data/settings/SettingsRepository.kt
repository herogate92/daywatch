package io.daywatch.app.data.settings

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import io.daywatch.app.domain.Onboarding
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.security.SecureRandom

private val Context.dataStore by preferencesDataStore(name = "daywatch_settings")

enum class ProcessingMode {
    ON_DEVICE,
    LOCAL_LITERT,
    SERVER_API
}

data class DaywatchSettings(
    val processingMode: ProcessingMode = ProcessingMode.ON_DEVICE,
    val localModelPath: String = "",
    val localModelUseGpu: Boolean = true,
    val localModelSupportsAudio: Boolean = false,
    val sttBaseUrl: String = "https://api.openai.com/v1",
    val sttModel: String = "whisper-1",
    val sttApiKey: String = "",
    val llmBaseUrl: String = "https://api.openai.com/v1",
    val llmModel: String = "gpt-4o-mini",
    val llmApiKey: String = "",
    /** 0 = delete audio right after transcription, 7/30 = days, -1 = keep forever */
    val audioRetentionDays: Int = 30,
    val healthContextEnabled: Boolean = true,
    val mcpPasscode: String = ""
)

class SettingsRepository(private val context: Context) {

    private object Keys {
        val PROCESSING_MODE = stringPreferencesKey("processing_mode")
        val LOCAL_MODEL_PATH = stringPreferencesKey("local_model_path")
        val LOCAL_MODEL_USE_GPU = booleanPreferencesKey("local_model_use_gpu")
        val LOCAL_MODEL_AUDIO = booleanPreferencesKey("local_model_audio")
        val STT_BASE_URL = stringPreferencesKey("stt_base_url")
        val STT_MODEL = stringPreferencesKey("stt_model")
        val STT_API_KEY = stringPreferencesKey("stt_api_key")
        val LLM_BASE_URL = stringPreferencesKey("llm_base_url")
        val LLM_MODEL = stringPreferencesKey("llm_model")
        val LLM_API_KEY = stringPreferencesKey("llm_api_key")
        val AUDIO_RETENTION_DAYS = intPreferencesKey("audio_retention_days")
        val HEALTH_CONTEXT_ENABLED = booleanPreferencesKey("health_context_enabled")
        val MCP_PASSCODE = stringPreferencesKey("mcp_passcode")
        val ONBOARDING_DONE = booleanPreferencesKey("onboarding_done")
    }

    val settings: Flow<DaywatchSettings> = context.dataStore.data.map { prefs ->
        val mode = prefs[Keys.PROCESSING_MODE]?.let {
            runCatching { ProcessingMode.valueOf(it) }.getOrNull()
        } ?: ProcessingMode.ON_DEVICE

        DaywatchSettings(
            processingMode = mode,
            localModelPath = prefs[Keys.LOCAL_MODEL_PATH] ?: "",
            localModelUseGpu = prefs[Keys.LOCAL_MODEL_USE_GPU] ?: true,
            localModelSupportsAudio = prefs[Keys.LOCAL_MODEL_AUDIO] ?: false,
            sttBaseUrl = prefs[Keys.STT_BASE_URL] ?: "https://api.openai.com/v1",
            sttModel = prefs[Keys.STT_MODEL] ?: "whisper-1",
            sttApiKey = prefs[Keys.STT_API_KEY] ?: "",
            llmBaseUrl = prefs[Keys.LLM_BASE_URL] ?: "https://api.openai.com/v1",
            llmModel = prefs[Keys.LLM_MODEL] ?: "gpt-4o-mini",
            llmApiKey = prefs[Keys.LLM_API_KEY] ?: "",
            audioRetentionDays = prefs[Keys.AUDIO_RETENTION_DAYS] ?: 30,
            healthContextEnabled = prefs[Keys.HEALTH_CONTEXT_ENABLED] ?: true,
            mcpPasscode = prefs[Keys.MCP_PASSCODE] ?: ""
        )
    }

    /** Null until [prepareOnboarding] has decided. */
    val onboardingDone: Flow<Boolean?> = context.dataStore.data.map { it[Keys.ONBOARDING_DONE] }

    suspend fun current(): DaywatchSettings = settings.first()

    /** Decides once whether this is a first run, and returns whether the guide is already done. */
    suspend fun prepareOnboarding(hasRecords: Boolean): Boolean {
        val prefs = context.dataStore.edit {
            it[Keys.ONBOARDING_DONE] = Onboarding.isDone(
                savedFlag = it[Keys.ONBOARDING_DONE],
                hasSettings = it.asMap().isNotEmpty(),
                hasRecords = hasRecords
            )
        }
        return prefs[Keys.ONBOARDING_DONE] == true
    }

    suspend fun completeOnboarding() {
        context.dataStore.edit { it[Keys.ONBOARDING_DONE] = true }
    }

    suspend fun setProcessingMode(mode: ProcessingMode) {
        context.dataStore.edit { it[Keys.PROCESSING_MODE] = mode.name }
    }

    suspend fun setLocalModel(path: String, supportsAudio: Boolean) {
        context.dataStore.edit {
            it[Keys.LOCAL_MODEL_PATH] = path
            it[Keys.LOCAL_MODEL_AUDIO] = supportsAudio
            if (path.isNotBlank()) {
                it[Keys.PROCESSING_MODE] = ProcessingMode.LOCAL_LITERT.name
            }
        }
    }

    suspend fun setLocalModelUseGpu(useGpu: Boolean) {
        context.dataStore.edit { it[Keys.LOCAL_MODEL_USE_GPU] = useGpu }
    }

    suspend fun setLocalModelSupportsAudio(supportsAudio: Boolean) {
        context.dataStore.edit { it[Keys.LOCAL_MODEL_AUDIO] = supportsAudio }
    }

    suspend fun updateApiConfig(
        sttBaseUrl: String,
        sttModel: String,
        sttApiKey: String,
        llmBaseUrl: String,
        llmModel: String,
        llmApiKey: String
    ) {
        context.dataStore.edit {
            it[Keys.STT_BASE_URL] = sttBaseUrl.trim()
            it[Keys.STT_MODEL] = sttModel.trim()
            it[Keys.STT_API_KEY] = sttApiKey.trim()
            it[Keys.LLM_BASE_URL] = llmBaseUrl.trim()
            it[Keys.LLM_MODEL] = llmModel.trim()
            it[Keys.LLM_API_KEY] = llmApiKey.trim()
        }
    }

    suspend fun setAudioRetentionDays(days: Int) {
        context.dataStore.edit { it[Keys.AUDIO_RETENTION_DAYS] = days }
    }

    suspend fun setHealthContextEnabled(enabled: Boolean) {
        context.dataStore.edit { it[Keys.HEALTH_CONTEXT_ENABLED] = enabled }
    }

    suspend fun ensureMcpPasscode(): String {
        val existing = current().mcpPasscode
        if (existing.isNotBlank()) return existing
        return rotateMcpPasscode()
    }

    suspend fun rotateMcpPasscode(): String {
        val code = buildString {
            val alphabet = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
            val random = SecureRandom()
            repeat(8) { append(alphabet[random.nextInt(alphabet.length)]) }
        }
        context.dataStore.edit { it[Keys.MCP_PASSCODE] = code }
        return code
    }
}
