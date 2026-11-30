package com.example.myassistant

import android.content.Context
import com.example.myassistant.core.Orchestrator
import com.example.myassistant.core.Skill
import com.example.myassistant.core.SkillContext
import com.example.myassistant.core.SkillRouter
import com.example.myassistant.core.SttEngine
import com.example.myassistant.core.TtsEngine
import com.example.myassistant.data.AppDatabase
import com.example.myassistant.data.PersonalMemoryStore
import com.example.myassistant.data.SettingsStore
import com.example.myassistant.llm.ModelManager
import com.example.myassistant.llm.LiteRtLlmEngine
import com.example.myassistant.skills.AlarmSkill
import com.example.myassistant.skills.CallSkill
import com.example.myassistant.skills.CalculatorSkill
import com.example.myassistant.skills.ContactResolver
import com.example.myassistant.skills.DeviceSkill
import com.example.myassistant.skills.EchoSkill
import com.example.myassistant.skills.ListsSkill
import com.example.myassistant.skills.LocalIntentFallback
import com.example.myassistant.skills.MediaSkill
import com.example.myassistant.skills.NavigationSkill
import com.example.myassistant.skills.NotesSkill
import com.example.myassistant.skills.OfflineAnswer
import com.example.myassistant.skills.PersonalMemorySkill
import com.example.myassistant.skills.ReminderSkill
import com.example.myassistant.skills.SmsSkill
import com.example.myassistant.skills.TimerSkill
import com.example.myassistant.skills.WeatherSkill
import com.example.myassistant.skills.WebSkill
import com.example.myassistant.skills.additionalAssistantTools
import com.example.myassistant.voice.AndroidSttEngine
import com.example.myassistant.voice.AndroidTtsEngine
import com.example.myassistant.voice.AudioSessionManager
import com.example.myassistant.web.BraveSearch
import com.example.myassistant.web.ConnectivityChecker
import com.example.myassistant.web.GeminiGroundedSearch
import com.example.myassistant.web.OpenMeteoClient
import com.example.myassistant.web.PrivateSearchChain
import com.example.myassistant.web.PrivateSearchProvider
import com.example.myassistant.web.ProgrammableSearch
import com.example.myassistant.web.SearchCache
import java.io.File
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import okhttp3.OkHttpClient

/**
 * Manual dependency injection (no Hilt). Constructs the whole object graph once.
 * The Activity/ViewModel reads this from [MyAssistantApp].
 */
class AppContainer(application: Context) {

    private val appContext: Context = application.applicationContext

    private val skillContext = object : SkillContext {
        override val appContext: Context = this@AppContainer.appContext
    }

    /** Orchestrator scope, owned here (never GlobalScope). See ARCHITECTURE §5. */
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    val stt: SttEngine = AndroidSttEngine(appContext)
    val tts: TtsEngine = AndroidTtsEngine(appContext)

    val database: AppDatabase = AppDatabase.get(appContext)
    val settings: SettingsStore = SettingsStore(appContext)

    /** Side-loaded model lifecycle and local text generation. */
    val modelManager: ModelManager = ModelManager(
        engineFactory = { LiteRtLlmEngine(it, appContext.cacheDir, debugLoadErrors = BuildConfig.DEBUG) },
        scope = scope,
        modelsDir = ModelManager.modelsDirFor(appContext),
        idleTimeout = settings.idleTimeoutMs,
        internalModelsDir = File(appContext.filesDir, "models"),
    )

    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()
    private val weatherClient = OpenMeteoClient(httpClient)
    private val contactResolver = ContactResolver(appContext)
    private val timerSkill = TimerSkill()
    private val reminderSkill = ReminderSkill(database.reminderDao())
    private val audioSession = AudioSessionManager(appContext)
    private val searchProvider = GeminiGroundedSearch(httpClient)
    private val connectivity = ConnectivityChecker(appContext)
    private val searchCache = SearchCache()
    private val notesSkill = NotesSkill(database.noteDao())
    private val smsSkill = SmsSkill(contactResolver)

    /**
     * PRIVATE-mode search (T-057): Programmable Search first, Brave as fallback; unconfigured
     * providers return empty, so the chain degrades to "no results" without crashing.
     * T-055's PrivatePipeline will consume this (fetch → extract → TextRank → local LLM).
     * Gemini is NEVER in this chain — PRIVATE mode cannot reach it (WebSkill routes by mode).
     */
    val privateSearch: PrivateSearchProvider = PrivateSearchChain(
        listOf(ProgrammableSearch(httpClient), BraveSearch(httpClient)),
    )
    private val webSkill = WebSkill(searchProvider, settings, connectivity, searchCache, privateSearch)

    // Order matters: specific skills before the web catch-all (ARCHITECTURE §7).
    // EchoSkill is temporary (T-012) for testing the voice loop.
    val skills: List<Skill> = listOf(
        CalculatorSkill(),
        timerSkill,
        AlarmSkill(),
        reminderSkill,
        notesSkill,
        PersonalMemorySkill(PersonalMemoryStore(appContext.filesDir)),
        ListsSkill(database.listItemDao()),
        WeatherSkill(weatherClient, settings),
        NavigationSkill(),
        DeviceSkill(),
        CallSkill(contactResolver),
        smsSkill,
        MediaSkill(),
        webSkill,
        EchoSkill(),
    )

    private val localIntentFallback = LocalIntentFallback(
        modelManager.llm, timerSkill, reminderSkill,
        additionalTools = additionalAssistantTools(notesSkill, smsSkill, webSkill),
    )
    private val offlineAnswer = OfflineAnswer(modelManager.llm, webSkill::offerLookup)
    val router = SkillRouter(skills, localFallback = localIntentFallback::handle, offlineAnswer = offlineAnswer::answer)
    val orchestrator = Orchestrator(stt, tts, router, skillContext, scope, audioSession)
}
