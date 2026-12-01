package com.example.myassistant

import android.content.Context
import com.example.myassistant.core.Orchestrator
import com.example.myassistant.core.Skill
import com.example.myassistant.core.SkillContext
import com.example.myassistant.core.SkillRouter
import com.example.myassistant.core.TtsEngine
import com.example.myassistant.data.AppDatabase
import com.example.myassistant.data.PersonalMemoryStore
import com.example.myassistant.data.PlacesStore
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
import com.example.myassistant.skills.CaptureSkill
import com.example.myassistant.skills.ClipboardSummarizeSkill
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
import com.example.myassistant.skills.PersonalSearchSkill
import com.example.myassistant.skills.PolicyEnforcedSkill
import com.example.myassistant.skills.ReminderSkill
import com.example.myassistant.skills.ToolPolicyStore
import com.example.myassistant.skills.UndoSkill
import com.example.myassistant.skills.SmsSkill
import com.example.myassistant.skills.TimerSkill
import com.example.myassistant.skills.WeatherSkill
import com.example.myassistant.skills.WebSkill
import com.example.myassistant.skills.WriteAssistSkill
import com.example.myassistant.skills.additionalAssistantTools
import com.example.myassistant.skills.looksLikeCapture
import com.example.myassistant.voice.AndroidSttEngine
import com.example.myassistant.voice.AndroidTtsEngine
import com.example.myassistant.voice.AudioSessionManager
import com.example.myassistant.web.BraveSearch
import com.example.myassistant.web.ConnectivityChecker
import com.example.myassistant.web.GeminiGroundedSearch
import com.example.myassistant.web.PublicPageReader
import com.example.myassistant.web.WikipediaSearch
import com.example.myassistant.web.OpenMeteoClient
import com.example.myassistant.web.PrivatePageFetcher
import com.example.myassistant.web.PrivatePipeline
import com.example.myassistant.web.PrivateSearchChain
import com.example.myassistant.web.PrivateSearchProvider
import com.example.myassistant.web.ProgrammableSearch
import com.example.myassistant.web.WebHit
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
    val stt: AndroidSttEngine = AndroidSttEngine(appContext) { settings.speechPreferences.first().locale() }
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

    private val privateSearchProviders = buildList<PrivateSearchProvider> {
        if (Secrets.hasProgrammableSearch) add(ProgrammableSearch(httpClient))
        if (Secrets.hasBraveKey) add(BraveSearch(httpClient))
    }
    private val searchLookups = privateSearchProviders.map { provider ->
        val name = if (provider is ProgrammableSearch) "Google Programmable Search" else "Brave Search"
        searchLookup(name, provider)
    }
    private val privateSearch = PrivateSearchChain(privateSearchProviders)
    private val privatePageFetcher = PrivatePageFetcher(httpClient)
    internal val privatePipeline = PrivatePipeline(
        llm = modelManager.llm,
        preload = modelManager::preload,
        tts = tts,
        isModelInstalled = { modelManager.isInstalled(modelManager.active) },
        fetchArticle = privatePageFetcher::fetch,
        search = privateSearch::search,
        parseUrl = { raw -> PublicPageReader.parseUrl(raw)?.toString() },
    )

    @Volatile
    private var clipboardFocused = false

    /** MainActivity updates this so clipboard reads only happen while the UI has window focus. */
    fun setClipboardFocused(focused: Boolean) {
        clipboardFocused = focused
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
        privateSynthesis = { query, result ->
            if (searchLookups.isNotEmpty() && modelManager.isInstalled(modelManager.active)) {
                val hits = result.sources.mapIndexed { index, source ->
                    WebHit(source.title, source.url, result.keyPoints.getOrNull(index)?.substringAfter('\n', "").orEmpty())
                }
                privatePipeline.answer(query, hits)
            } else {
                null
            }
        },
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

    private val personalMemoryStore = PersonalMemoryStore(appContext.filesDir)
    private val modelInstalled = { modelManager.isInstalled(modelManager.active) }
    private val captureSkill = CaptureSkill(modelManager.llm, guardedNotes, guardedReminder, modelInstalled)
    private val personalSearchSkill = PersonalSearchSkill(
        database.noteDao(), database.reminderDao(), personalMemoryStore, modelManager.llm, modelInstalled,
    )
    private val writeAssistSkill = WriteAssistSkill(modelManager.llm, database.noteDao(), guardedNotes, modelInstalled)

    val placesStore = PlacesStore(appContext)
    private val navigationSkill = NavigationSkill { label -> placesStore.lookup(label) }
    private val mediaSkill = MediaSkill { settings.preferredMusicApp.first() }
    private val routineSkill = RoutineSkill(
        timerSkill = guardedTimer,
        deviceSkill = guardedDevice,
        reminderDao = database.reminderDao(),
        navigationSkill = navigationSkill,
        mediaSkill = mediaSkill,
        smsSkill = guardedSms,
        lookupPlace = { label -> placesStore.lookup(label) },
        savePlace = { label, address -> placesStore.save(label, address) },
        preferredMusicApp = { settings.preferredMusicApp.first() },
    )

    // Order matters: specific skills before the web catch-all (ARCHITECTURE §7).
    // CaptureSkill precedes note/reminder so a statement + reminder sentence routes to it.
    // EchoSkill is debug-only for testing the voice loop.
    val skills: List<Skill> = listOf(
        guarded(captureSkill),
        guardedTimer,
        guarded(AlarmSkill()),
        guardedReminder,
        guardedNotes,
        guarded(UndoSkill(database)),
        guarded(PersonalMemorySkill(personalMemoryStore)),
        guarded(personalSearchSkill),
        guarded(ListsSkill(database.listItemDao())),
        guarded(weatherSkill),
        guarded(navigationSkill),
        guarded(WhatsAppSkill(contactResolver::resolve)),
        guarded(WhatsAppReplySkill()),
        guarded(NotificationSkill()),
        guardedDevice,
        guarded(BriefingSkill(database.reminderDao(), database.noteDao(), database.listItemDao(), weatherSkill) { settings.homeCity.first() }),
        guarded(routineSkill),
        guarded(UnitConvertSkill()),
        guarded(CallSkill(contactResolver)),
        guardedSms,
        guarded(mediaSkill),
        guarded(CalculatorSkill(modelManager.llm, toolPolicyStore)),
        guarded(ClipboardSummarizeSkill(privatePipeline, isFocused = { clipboardFocused })),
        guarded(writeAssistSkill),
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
        isCapture = ::looksLikeCapture,
    )
    val orchestrator = Orchestrator(stt, tts, router, skillContext, scope, audioSession)
}
