package io.github.chenlongapps.modelatlas.ui.settings

import android.app.LocaleConfig
import android.app.LocaleManager
import android.content.Context
import android.content.res.Configuration
import android.os.LocaleList
import android.os.SystemClock
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import io.github.chenlongapps.modelatlas.MainActivity
import io.github.chenlongapps.modelatlas.R
import io.github.chenlongapps.modelatlas.ai.LlmChunk
import io.github.chenlongapps.modelatlas.ai.LlmClient
import io.github.chenlongapps.modelatlas.ai.LlmConfig
import io.github.chenlongapps.modelatlas.ai.LlmRequest
import io.github.chenlongapps.modelatlas.ai.LlmResponse
import io.github.chenlongapps.modelatlas.ai.config.LlmConfigPrefill
import io.github.chenlongapps.modelatlas.ai.config.LlmConfigRepository
import io.github.chenlongapps.modelatlas.ui.chat.ChatViewModel
import io.github.chenlongapps.modelatlas.ui.chat.MemoryChatHistoryRepository
import io.github.chenlongapps.modelatlas.ui.chat.chatOrchestrator
import io.github.chenlongapps.modelatlas.ui.modelcompare.ModelCompareViewModel
import java.time.Clock
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.flow
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Before
import org.junit.Test

class LanguageNavigationTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private lateinit var scenario: ActivityScenario<MainActivity>
    private val manager = checkNotNull(context.getSystemService(LocaleManager::class.java))
    private lateinit var previous: LocaleList

    @Before fun savePreference() {
        previous = manager.applicationLocales
        scenario = ActivityScenario.launch(MainActivity::class.java)
    }

    @After fun restorePreference() {
        if (::scenario.isInitialized) scenario.close()
        manager.applicationLocales = previous
    }

    @Test fun inAppSelectionUpdatesResourcesAndSurvivesRelaunch() {
        setPlatformLanguage("zh-Hans", R.string.language_title, "语言")
        val initial = activity()
        val preference = withActivity { AppLanguagePreference(manager) }
        assertEquals(AppLanguage.SimplifiedChinese, preference.selected)

        fun switchTo(language: AppLanguage, title: String) {
            withActivity { preference.select(language) }
            waitForLocale(R.string.language_title, title)
            assertEquals(language, preference.selected)
            assertSame(initial, activity())
            assertEquals(language.tag, manager.applicationLocales.toLanguageTags())
        }
        switchTo(AppLanguage.English, "Language")
        switchTo(AppLanguage.SimplifiedChinese, "语言")
        switchTo(AppLanguage.English, "Language")

        scenario.close()
        scenario = ActivityScenario.launch(MainActivity::class.java)
        assertEquals("Language", activity().getString(R.string.language_title))
        assertEquals(AppLanguage.English, withActivity { AppLanguagePreference(manager).selected })
    }

    @Test fun platformSelectionRefreshesPreferenceAndKeepsActivityViewModels() {
        setPlatformLanguage("zh-Hans", R.string.chat_title, "AI 助手")
        val oldActivity = activity()
        val (chat, compare) = withActivity {
            val models = ViewModelProvider.create(it)
            models[ChatViewModel::class] to models[ModelCompareViewModel::class]
        }
        val preference = withActivity { AppLanguagePreference(manager) }

        setPlatformLanguage("en-GB", R.string.chat_title, "AI assistant")
        assertSame(oldActivity, activity())
        withActivity {
            val models = ViewModelProvider.create(it)
            assertSame(chat, models[ChatViewModel::class])
            assertSame(compare, models[ModelCompareViewModel::class])
            preference.refresh()
            assertEquals(AppLanguage.English, preference.selected)
            preference.select(AppLanguage.System)
            assertEquals(AppLanguage.System, preference.selected)
        }
        assertEquals(LocaleList.getEmptyLocaleList(), manager.applicationLocales)
    }

    @Test fun localeChangeAndRecreationKeepAnActivityScopedStreamingRequest() {
        setPlatformLanguage("zh-Hans", R.string.chat_title, "AI 助手")
        val calls = AtomicInteger()
        val finish = CompletableDeferred<Unit>()
        val client = object : LlmClient {
            override suspend fun complete(config: LlmConfig, request: LlmRequest): LlmResponse =
                error("Expected streaming")

            override fun stream(config: LlmConfig, request: LlmRequest) = flow {
                calls.incrementAndGet()
                emit(LlmChunk("Partial reply"))
                finish.await()
                emit(LlmChunk(" completed."))
            }
        }
        val configs = object : LlmConfigRepository {
            override suspend fun load() = LlmConfig("https://example.test/v1/", "test-key", "test-model")
            override suspend fun save(config: LlmConfig) = Unit
            override suspend fun clear() = Unit
        }
        val factory = viewModelFactory {
            initializer {
                ChatViewModel(chatOrchestrator(client), configs, LlmConfigPrefill { null },
                    MemoryChatHistoryRepository(), Clock.systemUTC())
            }
        }
        val before = activity()
        val vm = withActivity {
            ViewModelProvider.create(it, factory)["locale-test-stream", ChatViewModel::class]
        }
        waitFor("test chat configuration") { vm.uiState.value.configurationReady }
        withActivity {
            vm.setInput("test question")
            vm.send()
        }
        waitFor("partial reply") {
            vm.uiState.value.turns.singleOrNull()?.reply?.value?.text == "Partial reply"
        }

        setPlatformLanguage("en", R.string.chat_title, "AI assistant")
        assertSame(before, activity())
        scenario.recreate()
        val after = activity()
        assertNotSame(before, after)
        withActivity {
            assertSame(vm, ViewModelProvider.create(it, factory)["locale-test-stream", ChatViewModel::class])
            assertEquals(true, vm.uiState.value.isGenerating)
        }
        finish.complete(Unit)
        waitFor("completed reply") { !vm.uiState.value.isGenerating }
        assertEquals(1, calls.get())
        assertEquals("Partial reply completed.", vm.uiState.value.turns.single().reply.value.text)
    }

    @Test fun localeConfigAndResourcePriorityMatchTheLanguagePicker() {
        val config = LocaleConfig(context)
        assertEquals(LocaleConfig.STATUS_SUCCESS, config.status)
        assertEquals(setOf("en", "zh-Hans"), config.supportedLocales!!.toLanguageTags().split(',').toSet())
        val chinese = resourcesFor("zh-CN,en-US")
        val english = resourcesFor("en-GB,zh-CN")
        val fallback = resourcesFor("ja-JP")
        assertEquals("语言", chinese.getString(R.string.language_title))
        assertEquals("zh-Hans", chinese.getString(R.string.atlas_content_language))
        assertEquals("Language", english.getString(R.string.language_title))
        assertEquals("en", english.getString(R.string.atlas_content_language))
        assertEquals("语言", fallback.getString(R.string.language_title))
        assertEquals("zh-Hans", fallback.getString(R.string.atlas_content_language))
        assertEquals("1 filter applied", english.resources.getQuantityString(R.plurals.model_filter_applied_count, 1, 1))
        assertEquals("2 filters applied", english.resources.getQuantityString(R.plurals.model_filter_applied_count, 2, 2))
        assertEquals("已应用 1 个筛选条件", chinese.resources.getQuantityString(R.plurals.model_filter_applied_count, 1, 1))
    }

    private fun resourcesFor(tags: String): Context = context.createConfigurationContext(
        Configuration(context.resources.configuration).apply { setLocales(LocaleList.forLanguageTags(tags)) },
    )

    private fun setPlatformLanguage(tag: String, resource: Int, renderedText: String) {
        manager.applicationLocales = LocaleList.forLanguageTags(tag)
        waitForLocale(resource, renderedText)
    }

    private fun waitForLocale(resource: Int, renderedText: String) {
        waitFor("Activity resources to render $renderedText") {
            runCatching { withActivity { it.getString(resource) } }.getOrNull() == renderedText
        }
    }

    private fun activity(): MainActivity = withActivity { it }

    private fun <T : Any> withActivity(block: (MainActivity) -> T): T {
        var result: T? = null
        scenario.onActivity { result = block(it) }
        return checkNotNull(result)
    }

    private fun waitFor(description: String, condition: () -> Boolean) {
        val deadline = SystemClock.uptimeMillis() + 10_000
        while (SystemClock.uptimeMillis() < deadline) {
            if (condition()) return
            SystemClock.sleep(50)
        }
        throw AssertionError("Timed out waiting for $description")
    }
}
