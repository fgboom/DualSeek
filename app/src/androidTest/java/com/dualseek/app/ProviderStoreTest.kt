package com.dualseek.app

import android.content.Context
import android.content.ContextWrapper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.dualseek.app.network.DeepSeekThinking
import com.dualseek.app.network.DefaultDeepSeekModel
import com.dualseek.app.network.ModelKind
import com.dualseek.app.network.ModelSelection
import com.dualseek.app.network.ProviderFormat
import com.dualseek.app.network.ProviderProxy
import com.dualseek.app.network.ProviderVoice
import com.dualseek.app.network.ServiceProvider
import com.dualseek.app.network.builtInDeepSeek
import com.dualseek.app.ui.settings.ProviderStore
import com.dualseek.app.ui.settings.VoiceCatalog
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class ProviderStoreTest {
    @Test
    fun migrationPromotesTheSelectedDeepSeekModelsEffortToTheProvider() = withStore { context, store ->
        val initial = store.load()
        val pro = "deepseek-v4-pro"
        store.write(initial.copy(selections = mapOf(ModelKind.Chat to ModelSelection(builtInDeepSeek.id, pro))))
        val prefs = context.getSharedPreferences("model_providers", Context.MODE_PRIVATE)
        val old = JSONObject(prefs.getString("state", "{}")!!)
            .put("deepSeekThinking", JSONObject().put(DefaultDeepSeekModel, "low").put(pro, "max"))
        prefs.edit().putString("state", old.toString()).apply()

        val migrated = store.load()
        assertEquals(DeepSeekThinking.Max, migrated.deepSeekThinking)
        assertEquals("max", JSONObject(prefs.getString("state", "{}")!!).getString("deepSeekThinking"))
        assertEquals(migrated, store.load())
    }

    @Test
    fun migrationKeepsManualAndActiveModelsAndDropsUnselectedRemoteModels() = withStore { context, store ->
        val providerId = UUID.randomUUID().toString()
        val preferences = context.getSharedPreferences("model_providers", Context.MODE_PRIVATE)
        preferences.edit().putString(
            "state",
            """
            {
                "providers":[{"id":"$providerId","name":"Relay","baseUrl":"https://relay.example/v1","format":"Responses"}],
                "catalogs":{"$providerId":{"manual":["manual"],"fetched":["unused","in-use"]}},
                "selectedProvider":"$providerId","selectedModel":"in-use"
            }
            """.trimIndent(),
        ).apply()

        val migrated = store.load()
        assertEquals(null, migrated.customProviders.single().proxy)
        assertEquals(emptyMap<String, ProviderProxy>(), migrated.builtInProxies)
        assertEquals(listOf("manual", "in-use"), migrated.models[ModelKind.Chat]?.get(providerId))
        assertEquals(ModelSelection(providerId, "in-use"), migrated.selections[ModelKind.Chat])
        val written = JSONObject(preferences.getString("state", "{}")!!)
        assertFalse(written.has("catalogs"))
        assertEquals(migrated, store.load())
    }

    @Test
    fun builtInAndCustomProxiesArePersistedIndependentlyAndCanBeCleared() = withStore { _, store ->
        val original = store.load()
        val proxy = requireNotNull(ProviderProxy.parse("socks5://localhost:1080"))
        val relay = ServiceProvider(
            UUID.randomUUID().toString(), "Relay", "https://relay.example/v1", ProviderFormat.ChatCompletions,
            ProviderProxy.parse("127.0.0.1:7890"),
        )
        val saved = original.copy(customProviders = listOf(relay), builtInProxies = mapOf("elevenlabs" to proxy))
        store.write(saved)
        assertEquals(saved, store.load())
        val cleared = saved.copy(customProviders = listOf(relay.copy(proxy = null)), builtInProxies = emptyMap())
        store.write(cleared)
        assertEquals(cleared, store.load())
    }

    @Test
    fun voiceCatalogsStayWithTheirProviderEvenWithoutModels() = withStore { context, store ->
        context.getSharedPreferences("app_settings", Context.MODE_PRIVATE)
            .edit().putString("voice_synthesis", "old-model-name").apply()
        val original = store.load()
        val tts = ModelSelection("doubao-tts", "seed-tts-2.0")
        val fish = ModelSelection("fish-audio", "s2.1-pro")
        val stt = ModelSelection("doubao-stt", "bigmodel")
        val updated = original.copy(
            models = original.models + mapOf(
                ModelKind.Tts to mapOf(tts.providerId to listOf(tts.modelId)),
                ModelKind.Stt to mapOf(stt.providerId to listOf(stt.modelId)),
            ),
            selections = original.selections + mapOf(ModelKind.Tts to tts, ModelKind.Stt to stt),
            voices = mapOf(
                tts.providerId to VoiceCatalog(listOf(ProviderVoice("voice-a"), ProviderVoice("voice-b")), "voice-b"),
                fish.providerId to VoiceCatalog(listOf(ProviderVoice("other", "Imported name"))),
            ),
        )

        store.write(updated)

        val restored = store.load()
        assertEquals(updated, restored)
        assertEquals("old-model-name", store.legacyVoiceModel(ModelKind.Tts))
    }

    @Test
    fun discoveredNamesFillSavedVoicesWithoutChangingTheirSelectionOrAddingNewVoices() = withStore { _, store ->
        val original = store.load()
        val saved = VoiceCatalog(listOf(ProviderVoice("active"), ProviderVoice("named", "Saved name")), "active")
        val discovered = listOf(
            ProviderVoice("active", "Fish title"),
            ProviderVoice("named", "Another name"),
            ProviderVoice("new", "Unselected voice"),
        )
        store.write(original.copy(voices = mapOf("fish-audio" to saved.withDiscoveredNames(discovered))))

        assertEquals(
            VoiceCatalog(listOf(ProviderVoice("active", "Fish title"), ProviderVoice("named", "Saved name")), "active"),
            store.load().voices["fish-audio"],
        )
    }

    @Test
    fun migrationMergesModelVoicesAndKeepsTheActiveModelsChoice() = withStore { context, store ->
        val preferences = context.getSharedPreferences("model_providers", Context.MODE_PRIVATE)
        preferences.edit().putString(
            "state",
            """
            {
                "models":{"Tts":{"fish-audio":["first","active"],"elevenlabs":["another"]}},
                "selections":{"Tts":{"provider":"fish-audio","model":"active"}},
                "voices":[
                    {"provider":"fish-audio","model":"first","ids":["one","shared"],"selected":"one"},
                    {"provider":"fish-audio","model":"active","ids":["shared","two"],"selected":"two"},
                    {"provider":"elevenlabs","model":"another","ids":["shared"],"selected":"shared"}
                ]
            }
            """.trimIndent(),
        ).apply()

        val migrated = store.load()
        assertEquals(VoiceCatalog(listOf("one", "shared", "two").map { ProviderVoice(it) }, "two"), migrated.voices["fish-audio"])
        assertEquals(VoiceCatalog(listOf(ProviderVoice("shared")), "shared"), migrated.voices["elevenlabs"])
        assertFalse(JSONObject(preferences.getString("state", "{}")!!).has("voices"))
        assertEquals(migrated, store.load())
    }

    @Test
    fun removingTheOpenAiPresetKeepsItsSavedModelsButMovesTheActiveChatSelection() = withStore { _, store ->
        val original = store.load()
        val oldChat = ModelSelection("openai", "previous-chat")
        val oldTts = ModelSelection("openai", "previous-tts")
        store.write(
            original.copy(
                models = mapOf(
                    ModelKind.Chat to mapOf(oldChat.providerId to listOf(oldChat.modelId)),
                    ModelKind.Tts to mapOf(oldTts.providerId to listOf(oldTts.modelId)),
                ),
                selections = mapOf(ModelKind.Chat to oldChat, ModelKind.Tts to oldTts),
                voices = mapOf(oldTts.providerId to VoiceCatalog(listOf(ProviderVoice("voice-a")), "voice-a")),
            ),
        )

        val restored = store.load()

        assertEquals(builtInDeepSeek.id, restored.selections[ModelKind.Chat]?.providerId)
        assertFalse(restored.selections.containsKey(ModelKind.Tts))
        assertEquals(listOf(oldChat.modelId), restored.models[ModelKind.Chat]?.get(oldChat.providerId))
        assertEquals(listOf(oldTts.modelId), restored.models[ModelKind.Tts]?.get(oldTts.providerId))
        assertEquals("voice-a", restored.voices[oldTts.providerId]?.selected)
    }

    private fun withStore(action: (Context, ProviderStore) -> Unit) {
        val base = InstrumentationRegistry.getInstrumentation().targetContext
        val prefix = "provider-test-${UUID.randomUUID()}-"
        val context = object : ContextWrapper(base) {
            override fun getSharedPreferences(name: String, mode: Int) = base.getSharedPreferences(prefix + name, mode)
        }
        try {
            action(context, ProviderStore(context))
        } finally {
            base.deleteSharedPreferences(prefix + "model_providers")
            base.deleteSharedPreferences(prefix + "app_settings")
        }
    }
}
