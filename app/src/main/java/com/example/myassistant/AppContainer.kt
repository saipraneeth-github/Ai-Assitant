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
import com.example.myassistant.nlu.WhatsAppParser
import com.example.myassistant.skills.AlarmSkill
import com.example.myassistant.skills.BriefingSkill
import com.example.myassistant.skills.RoutineSkill
import com.example.myassistant.skills.UnitConvertSkill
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
import com.example.myassistant.skills.LookupProvider
import com.example.myassistant.skills.NotificationSkill
import com.example.myassistant.skills.WhatsAppSkill
import com.example.myassistant.skills.WhatsAppReplySkill
import com.example.myassistant.skills.PersonalMemorySkill
import com.example.myassistant.skills.PolicyEnforcedSkill
import com.example.myassistant.skills.ReminderSkill
import com.example.myassistant.skills.ToolPolicyStore
import com.example.myassistant.skills.UndoSkill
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
import com.example.myassistant.web.PublicPageReader
import com.example.myassistant.web.WikipediaSearch
import com.example.myassistant.web.OpenMeteoClient
import com.example.myassistant.web.PrivateSearchProvider
import com.example.myassistant.web.ProgrammableSearch
import com.example.myassistant.web.SearchCache
import com.example.myassistant.web.SearchResult
import com.example.myassistant.core.InternetLookups
import com.example.myassistant.core.Source
import com.example.myassistant.data.Secrets
import java.io.File
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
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

    val database: AppDatabase = AppDatabase.get(appContext)
    internal val toolPolicyStore: ToolPolicyStore = ToolPolicyStore(database.toolPolicyDao())
    private fun guarded(skill: Skill): Skill = PolicyEnforcedSkill(skill, toolPolicyStore)
    val settings: SettingsStore = SettingsStore(appContext)
    val stt: SttEngine = AndroidSttEngine(appContext) { settings.speechPreferences.first().locale() }
    internal val voicePlayback = AndroidTtsEngine(appContext) { settings.speechPreferences.first() }
    val tts: TtsEngine = voicePlayback

    /** Side-loaded model lifecycle and local text generation. */
    val modelManager: ModelManager = ModelManager(
        engineFactory = {
            LiteRtLlmEngine(
                model = it,
                cacheDir = appContext.cacheDir,
                debugLoadErrors = BuildConfig.DEBUG,
                cleanupScope = scope,
            )
        },
        scope = scope,
        modelsDir = ModelManager.modelsDirFor(appContext),
        idleTimeout = settings.idleTimeoutMs,
        internalModelsDir = File(appContext.filesDir, "models"),
    )

    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .followRedirects(false)
        .build()
    private val weatherClient = OpenMeteoClient(httpClient)
    private val contactResolver = ContactResolver(appContext)
    private val timerSkill = TimerSkill()
    private val reminderSkill = ReminderSkill(database)
    private val audioSession = AudioSessionManager(appContext)
    private val searchProvider = GeminiGroundedSearch(httpClient)
    private val connectivity = ConnectivityChecker(appContext)
    private val searchCache = SearchCache()
    private val notesSkill = NotesSkill(database)
    private val smsSkill = SmsSkill(contactResolver)
    private val deviceSkill = DeviceSkill()
    private val weatherSkill = WeatherSkill(weatherClient, ::lookupsEnabled) { settings.homeCity.first() }
    private val guardedTimer = guarded(timerSkill)
    private val guardedReminder = guarded(reminderSkill)
    private val guardedNotes = guarded(notesSkill)
    private val guardedSms = guarded(smsSkill)
    private val guardedDevice = guarded(deviceSkill)

    private val searchLookups = buildList {
        if (Secrets.hasProgrammableSearch) add(searchLookup("Google Programmable Search", ProgrammableSearch(httpClient)))
        if (Secrets.hasBraveKey) add(searchLookup("Brave Search", BraveSearch(httpClient)))
    }
    private val webSkill = WebSkill(
        lookupsEnabled = ::lookupsEnabled,
        isOnline = connectivity::isOnline,
        providers = {
            if (searchLookups.isNotEmpty()) searchLookups
            else if (geminiLookupEnabled()) {
                listOf(LookupProvider("Google Gemini with Search grounding", ::geminiLookupEnabled, searchProvider::search))
            } else emptyList()
        },
        cache = searchCache,
        wikipedia = LookupProvider("Wikipedia", search = WikipediaSearch(httpClient)::search),
        readPage = PublicPageReader(httpClient)::read,
    )

    private suspend fun lookupsEnabled() = settings.internetLookups.first().enabled

    private suspend fun geminiLookupEnabled() = Secrets.hasGeminiKey &&
        settings.internetLookups.first() == InternetLookups.ASK_FIRST && settings.geminiEnabled.first()

    private fun searchLookup(name: String, provider: PrivateSearchProvider) = LookupProvider(name) { query ->
        val hits = provider.search(query).take(3)
        if (hits.isEmpty()) null else SearchResult(
            "I found ${hits.size} sources for that search.",
            hits.map { "${it.title}\n${it.snippet}".trimEnd() },
            hits.map { Source(it.title, it.url) },
        )
    }

    // Order matters: specific skills before the web catch-all (ARCHITECTURE §7).
    // EchoSkill is debug-only for testing the voice loop.
    val skills: List<Skill> = listOf(
        guardedTimer,
        guarded(AlarmSkill()),
        guardedReminder,
        guardedNotes,
        guarded(UndoSkill(database)),
        guarded(PersonalMemorySkill(PersonalMemoryStore(appContext.filesDir))),
        guarded(ListsSkill(database.listItemDao())),
        guarded(weatherSkill),
        guarded(NavigationSkill()),
        guarded(WhatsAppSkill(contactResolver::resolve)),
        guarded(WhatsAppReplySkill()),
        guarded(NotificationSkill()),
        guardedDevice,
        guarded(BriefingSkill(database.reminderDao(), database.noteDao(), database.listItemDao(), weatherSkill) { settings.homeCity.first() }),
        guarded(RoutineSkill(guardedTimer, guardedDevice, database.reminderDao())),
        guarded(UnitConvertSkill()),
        guarded(CallSkill(contactResolver)),
        guardedSms,
        guarded(MediaSkill()),
        guarded(CalculatorSkill(modelManager.llm, toolPolicyStore)),
        webSkill,
    ) + if (BuildConfig.DEBUG) listOf(guarded(EchoSkill())) else emptyList()

    private val localIntentFallback = LocalIntentFallback(
        modelManager.llm, guardedTimer, guardedReminder,
        additionalTools = additionalAssistantTools(guardedNotes, guardedSms),
        policies = toolPolicyStore,
    )
    private val offlineAnswer = OfflineAnswer(modelManager.llm, ::lookupsEnabled, webSkill::offerLookup)
    val router = SkillRouter(
        skills,
        localFallback = localIntentFallback::handle,
        offlineAnswer = offlineAnswer::answer,
        isCombinedSearch = WhatsAppParser::isCombinedSearch,
    )
    val orchestrator = Orchestrator(stt, tts, router, skillContext, scope, audioSession)
}
