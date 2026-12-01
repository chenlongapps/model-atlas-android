package io.github.chenlongapps.modelatlas.ai.config

import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import io.github.chenlongapps.modelatlas.ai.LlmConfig
import io.github.chenlongapps.modelatlas.ai.LlmProtocol
import io.github.chenlongapps.modelatlas.ai.LlmReasoningEffort
import io.github.chenlongapps.modelatlas.ai.LlmThinkingMode
import io.github.chenlongapps.modelatlas.di.IoDispatcher
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.util.Base64
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

@Singleton
internal class DataStoreLlmConfigRepository @Inject constructor(
    private val store: LlmPreferencesStore,
    private val cipher: ApiKeyCipher,
    @IoDispatcher private val io: CoroutineDispatcher,
) : LlmConfigRepository {
    private val mutex = Mutex()

    override suspend fun load(): LlmConfig? = operation {
        val preferences = storage { store.dataStore.data.first() }
        if (preferences.asMap().isEmpty()) return@operation null
        val stored = storage {
            val version = requireNotNull(preferences[Version])
            val protocol = if (version == 1) LlmProtocol.CHAT_COMPLETIONS
                else LlmProtocol.valueOf(requireNotNull(preferences[Protocol]))
            require(version == CURRENT_VERSION || version == protocol.legacyStorageVersion)
            StoredConfig(
                requireNotNull(preferences[BaseUrl]), requireNotNull(preferences[ModelId]),
                EncryptedApiKey(Base64.getDecoder().decode(requireNotNull(preferences[Iv])),
                    Base64.getDecoder().decode(requireNotNull(preferences[Ciphertext]))),
                protocol,
                if (version != 1) preferences[Effort]?.let(LlmReasoningEffort::valueOf) else null,
                if (version >= 3) preferences[LegacyBudget] else null,
                if (version == CURRENT_VERSION) preferences[Mode] else null,
                version,
            )
        }
        val apiKey = cryptography {
            cipher.decrypt(stored.encrypted, associatedData(
                stored.baseUrl, stored.modelId, stored.protocol, stored.effort, stored.legacyBudget, stored.mode, stored.version,
            ))
        }
        storage {
            val legacyAnthropic = stored.version < CURRENT_VERSION && stored.protocol == LlmProtocol.ANTHROPIC_MESSAGES
            val legacyDisabled = legacyAnthropic && stored.effort == LlmReasoningEffort.NONE
            val mode = when {
                legacyDisabled -> LlmThinkingMode.DISABLED
                stored.mode == "MANUAL" && stored.protocol == LlmProtocol.ANTHROPIC_MESSAGES -> null
                else -> stored.mode?.let(LlmThinkingMode::valueOf)
            }
            LlmConfig(
                stored.baseUrl, apiKey, stored.modelId, protocol = stored.protocol,
                reasoningEffort = stored.effort.takeUnless { legacyDisabled },
                thinkingMode = mode,
            ).also { it.validate() }
        }
    }

    override suspend fun save(config: LlmConfig) = operation {
        config.validate()
        // 加密成功后才进入一次原子提交；绝不将原始 API Key 写入 Preferences。
        val encrypted = cryptography {
            cipher.encrypt(config.apiKey, associatedData(
                config.baseUrl, config.modelId, config.protocol,
                config.reasoningEffort, mode = config.thinkingMode?.name,
            ))
        }
        storage {
            store.dataStore.edit {
                it.clear()
                it[Version] = CURRENT_VERSION
                it[BaseUrl] = config.baseUrl
                it[ModelId] = config.modelId
                it[Iv] = Base64.getEncoder().encodeToString(encrypted.iv)
                it[Ciphertext] = Base64.getEncoder().encodeToString(encrypted.ciphertext)
                it[Protocol] = config.protocol.name
                config.reasoningEffort?.let { effort -> it[Effort] = effort.name }
                config.thinkingMode?.let { mode -> it[Mode] = mode.name }
            }
            Unit
        }
    }

    override suspend fun clear() = operation {
        storage { store.reset() }
        cryptography { cipher.deleteKey() }
    }

    private suspend fun <T> operation(block: suspend () -> T): T = withContext(io) { mutex.withLock { block() } }

    private suspend fun <T> storage(block: suspend () -> T): T = safe(ConfigFailure.STORAGE, block)
    private suspend fun <T> cryptography(block: suspend () -> T): T = safe(ConfigFailure.KEY_UNAVAILABLE, block)
    private suspend fun <T> safe(failure: ConfigFailure, block: suspend () -> T): T = try {
        block()
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        // 不保留原始 cause / message，避免磁盘或 Provider 异常带出敏感内容。
        throw ConfigStorageException(failure)
    }

    private companion object {
        val Version = intPreferencesKey("version")
        val BaseUrl = stringPreferencesKey("base_url")
        val ModelId = stringPreferencesKey("model_id")
        val Iv = stringPreferencesKey("api_key_iv")
        val Ciphertext = stringPreferencesKey("api_key_ciphertext")
        val Protocol = stringPreferencesKey("protocol")
        val LegacyBudget = intPreferencesKey("thinking_budget")
        val Effort = stringPreferencesKey("reasoning_effort")
        val Mode = stringPreferencesKey("thinking_mode")
    }

    private class StoredConfig(
        val baseUrl: String,
        val modelId: String,
        val encrypted: EncryptedApiKey,
        val protocol: LlmProtocol,
        val effort: LlmReasoningEffort?,
        val legacyBudget: Int?,
        val mode: String?,
        val version: Int,
    )
}

private const val CURRENT_VERSION = 5

private val LlmProtocol.legacyStorageVersion: Int
    get() = when (this) {
        LlmProtocol.CHAT_COMPLETIONS -> 1
        LlmProtocol.OPENAI_RESPONSES -> 2
        LlmProtocol.ANTHROPIC_MESSAGES -> 3
        LlmProtocol.GEMINI_GENERATE_CONTENT -> 4
    }

/** 长度前缀避免字段边界歧义；格式版本也纳入认证，URL 被改动不能继续解密密钥。 */
internal fun associatedData(
    baseUrl: String,
    modelId: String,
    protocol: LlmProtocol = LlmProtocol.CHAT_COMPLETIONS,
    effort: LlmReasoningEffort? = null,
    legacyBudget: Int? = null,
    mode: String? = null,
    version: Int = CURRENT_VERSION,
): ByteArray = ByteArrayOutputStream().apply {
    DataOutputStream(this).use { output ->
        output.writeInt(version)
        val fields = buildList {
            add(baseUrl)
            add(modelId)
            if (version >= 2) {
                add(protocol.name)
                add(effort?.name.orEmpty())
            }
            // 旧预算参与原密文认证。新记录仍以空字段保留 AAD 格式。
            if (version >= 3) add(legacyBudget?.toString().orEmpty())
            if (version >= CURRENT_VERSION) add(mode.orEmpty())
        }
        for (value in fields) {
            val bytes = value.toByteArray(Charsets.UTF_8)
            output.writeInt(bytes.size)
            output.write(bytes)
        }
    }
}.toByteArray()
