package com.example.myassistant

import androidx.room.withTransaction
import android.content.Context
import android.media.AudioManager
import com.example.myassistant.core.InternetLookups
import com.example.myassistant.core.Orchestrator
import com.example.myassistant.core.Skill
import com.example.myassistant.core.SkillContext
import com.example.myassistant.core.SkillRouter
import com.example.myassistant.ui.ChatTimeline
import com.example.myassistant.voice.LocalVoiceChatPolicy
import com.example.myassistant.core.TtsEngine
import com.example.myassistant.core.VoiceState
import com.example.myassistant.core.VoiceStateMachine
import com.example.myassistant.data.AppDatabase
import com.example.myassistant.data.ChatHistoryStore
import com.example.myassistant.data.CustomRoutineStore
import com.example.myassistant.data.PersonalDocumentStore
import com.example.myassistant.data.PersonalKnowledgeIndex
import com.example.myassistant.data.PersonalMemoryStore
import com.example.myassistant.data.PlacesStore
import com.example.myassistant.data.Secrets
import com.example.myassistant.data.SettingsStore
import com.example.myassistant.llm.LiteRtLlmEngine
import com.example.myassistant.llm.ModelManager
import com.example.myassistant.llm.PrivateLensEngine
import com.example.myassistant.nlu.WhatsAppParser
import com.example.myassistant.service.VoiceForegroundService
import com.example.myassistant.skills.AlarmSkill
import com.example.myassistant.skills.BriefingSkill
import com.example.myassistant.skills.CalculatorSkill
import com.example.myassistant.skills.CallSkill
import com.example.myassistant.skills.CapabilitySkill
import com.example.myassistant.skills.CaptureSkill
import com.example.myassistant.skills.ClipboardSummarizeSkill
import com.example.myassistant.skills.ContactResolver
import com.example.myassistant.skills.DeviceSkill
import com.example.myassistant.skills.EchoSkill
import com.example.myassistant.skills.ListsSkill
import com.example.myassistant.skills.LocalIntentFallback
import com.example.myassistant.skills.LookupProvider
import com.example.myassistant.skills.MediaSkill
import com.example.myassistant.skills.MemoryLearner
import com.example.myassistant.skills.NavigationSkill
import com.example.myassistant.skills.NotesSkill
import com.example.myassistant.skills.NotificationSkill
import com.example.myassistant.skills.OfflineAnswer
import com.example.myassistant.skills.PersonalMemorySkill
import com.example.myassistant.skills.PersonalSearchSkill
import com.example.myassistant.skills.PolicyEnforcedSkill
import com.example.myassistant.skills.ReminderSkill
import com.example.myassistant.skills.RoutineSkill
import com.example.myassistant.skills.SmsSkill
import com.example.myassistant.skills.TimerSkill
import com.example.myassistant.skills.ToolPolicyStore
import com.example.myassistant.skills.UndoSkill
import com.example.myassistant.skills.UnitConvertSkill
import com.example.myassistant.skills.WeatherSkill
import com.example.myassistant.skills.ToolPolicyCatalog
import com.example.myassistant.skills.ToolPermission
import com.example.myassistant.skills.ResearchIndex
import com.example.myassistant.skills.ResearchSkill
import com.example.myassistant.skills.WebSkill
import com.example.myassistant.skills.WhatsAppReplySkill
import com.example.myassistant.skills.WhatsAppSkill
import com.example.myassistant.skills.WriteAssistSkill
import com.example.myassistant.skills.additionalAssistantTools
import com.example.myassistant.skills.looksLikeCapture
import com.example.myassistant.voice.AndroidTtsEngine
import com.example.myassistant.voice.AudioCaptureManager
import com.example.myassistant.voice.AudioSessionManager
import com.example.myassistant.voice.EmergencyAndroidSttFallback
import com.example.myassistant.voice.EnglishCommandSpeechRecognizer
import com.example.myassistant.voice.IndicSpeechRecognizer
import com.example.myassistant.voice.IndicVoiceEngine
import com.example.myassistant.voice.LiveVoiceBargeInMonitor
import com.example.myassistant.voice.OfflineAsrEngine
import com.example.myassistant.voice.OnnxSileroVadScorer
import com.example.myassistant.voice.PreviewVoiceSttEngine
import com.example.myassistant.voice.UnifiedSpeechEngine
import com.example.myassistant.voice.VoicePcmFrame
import com.example.myassistant.voice.VoicePcmSource
import com.example.myassistant.voice.VoiceTurnController
import com.example.myassistant.voice.VoiceCaptureMode
import com.example.myassistant.web.BraveSearch
import com.example.myassistant.web.ConnectivityChecker
import com.example.myassistant.web.DuckDuckGoSearch
import com.example.myassistant.web.GeminiGroundedSearch
import com.example.myassistant.web.OpenMeteoClient
import com.example.myassistant.web.PrivatePageFetcher
import com.example.myassistant.web.PrivatePipeline
import com.example.myassistant.web.PrivateSearchChain
import com.example.myassistant.web.PrivateSearchProvider
import com.example.myassistant.web.ProgrammableSearch
import com.example.myassistant.web.PublicPageReader
import com.example.myassistant.web.SearchCache
import com.example.myassistant.web.SearchReadout
import com.example.myassistant.web.LookupEvidence
import com.example.myassistant.web.WebHit
import com.example.myassistant.web.WikipediaSearch
import java.io.File
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import com.example.myassistant.voice.EnglishPack
import com.example.myassistant.voice.EnglishPackState
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient

/**
 * Manual dependency injection (no Hilt). Heavy subsystems are lazily initialized so
 * [MyAssistantApp.onCreate] stays fast on cold start.
 */
class AppContainer(application: Context) {

    private val appContext: Context = application.applicationContext

    private val skillContext = object : SkillContext {
        override val appContext: Context = this@AppContainer.appContext
    }

    /** Orchestrator scope, owned here (never GlobalScope). See ARCHITECTURE §5. */
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    val database: AppDatabase by lazy { AppDatabase.get(appContext) }
    @Volatile
    internal var openDueReminder: ((com.example.myassistant.data.ReminderEntity) -> Boolean)? = null

    private val _openIrRemoteEvents = MutableSharedFlow<String>(replay = 1, extraBufferCapacity = 4)
    val openIrRemoteEvents: SharedFlow<String> = _openIrRemoteEvents.asSharedFlow()

    internal fun requestOpenIrRemote(sweepCategory: String?) {
        _openIrRemoteEvents.tryEmit(sweepCategory ?: "__OPEN__")
    }

    private val _openCommuteModeEvents = MutableSharedFlow<Unit>(replay = 1, extraBufferCapacity = 2)
    val openCommuteModeEvents: SharedFlow<Unit> = _openCommuteModeEvents.asSharedFlow()

    internal fun requestOpenCommuteMode() {
        _openCommuteModeEvents.tryEmit(Unit)
    }

    private val _openInterpreterEvents = MutableSharedFlow<Unit>(replay = 1, extraBufferCapacity = 2)
    val openInterpreterEvents: SharedFlow<Unit> = _openInterpreterEvents.asSharedFlow()

    internal fun requestOpenInterpreter() {
        _openInterpreterEvents.tryEmit(Unit)
    }

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    internal fun clearOpenIrRemoteEvent() = _openIrRemoteEvents.resetReplayCache()

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    internal fun clearOpenCommuteModeEvent() = _openCommuteModeEvents.resetReplayCache()

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    internal fun clearOpenInterpreterEvent() = _openInterpreterEvents.resetReplayCache()

    val irHardware: com.example.myassistant.ir.IrHardware by lazy {
        com.example.myassistant.ir.AndroidIrTransmitter(appContext)
    }
    val irRemoteStore: com.example.myassistant.ir.IrRemoteStore by lazy {
        com.example.myassistant.ir.IrRemoteStore(appContext.filesDir.resolve("ir_remotes"))
    }
    val irMacroStore: com.example.myassistant.ir.IrMacroStore by lazy {
        com.example.myassistant.ir.IrMacroStore(appContext.filesDir.resolve("ir_remotes"))
    }
    internal val toolPolicyStore: ToolPolicyStore by lazy { ToolPolicyStore(database.toolPolicyDao()) }
    private fun guarded(skill: Skill): Skill = PolicyEnforcedSkill(skill, toolPolicyStore)
    val settings: SettingsStore by lazy { SettingsStore(appContext) }
    internal val englishPackState = MutableStateFlow(EnglishPackState.CHECKING)
    private val prepareEnglish = scope.launch(Dispatchers.IO) {
        try {
            val bundled = BuildConfig.DEBUG && !appContext.assets.list("whisper-base").isNullOrEmpty()
            val state = EnglishPack.prepare(appContext.filesDir, bundled) { appContext.assets.open("whisper-base/$it") }
            if (bundled && state == EnglishPackState.READY) settings.preferBundledEnglishIfUnset()
            englishPackState.value = state
        } catch (_: java.io.IOException) {
            englishPackState.value = EnglishPackState.FAILED
        } catch (_: SecurityException) {
            englishPackState.value = EnglishPackState.FAILED
        }
    }

    private val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .followRedirects(false)
            .build()
    }
    private val connectivity by lazy { ConnectivityChecker(appContext) }
    internal val indicSpeechRecognition by lazy { IndicSpeechRecognizer(appContext) }
    private val offlineSpeech by lazy { OfflineAsrEngine(appContext.filesDir) }
    internal val englishCommandSpeechRecognition by lazy {
        EnglishCommandSpeechRecognizer(
            appContext,
            recoverTranscript = offlineSpeech::recoverEnglishCommand,
        )
    }

    val stt: UnifiedSpeechEngine by lazy {
        UnifiedSpeechEngine(
            context = appContext,
            stateMachine = VoiceStateMachine(),
            audioCapture = AudioCaptureManager(appContext),
            vadFactory = { OnnxSileroVadScorer.openOrFallback(appContext.filesDir, appContext.assets) },
            tier1Client = null, // The app's microphone input stays on-device.
            tier2Offline = offlineSpeech,
            tier3Fallback = EmergencyAndroidSttFallback(appContext),
            isOnline = connectivity::isOnline,
            speechLocale = { settings.speechPreferences.first().locale() },
            onStartForegroundMic = { VoiceForegroundService.ensureStarted(appContext) },
            onStopForegroundMic = { VoiceForegroundService.stopIfRunning(appContext) },
        )
    }

    private val legacyAssistantSpeech by lazy {
        com.example.myassistant.voice.AndroidSttEngine(
            context = appContext,
            localSpeech = { locale, onRms ->
                val language = locale.language
                if (indicSpeechRecognition.isInstalled(language)) indicSpeechRecognition.listen(language, onRms) else null
            },
            englishCommandSpeech = englishCommandSpeechRecognition::listen,
            stitchDictation = { settings.speechPreferences.first().stitchDictation },
            speechLocale = { settings.speechPreferences.first().locale() },
            preferLocalModel = { !connectivity.isOnline() || settings.internetLookups.first() == InternetLookups.OFF },
            offlineSpeech = { locale, confirmation, onPartial, onRms ->
                stt.listenOfflineAlreadyLocked(locale, confirmation, onPartial, onRms)
            },
            finishOfflineSpeech = stt::finishListening,
            // Synchronize VoiceStateMachine and TTS echo-cooldown gating without altering AndroidSttEngine's recognition pipeline.
            onListenStart = {
                stt.prepareForListen()
                stt.stateMachine.transitionTo(VoiceState.ACTIVE_LISTENING, "assistant_stt_start")
            },
            onListenEnd = {
                if (stt.stateMachine.current == VoiceState.ACTIVE_LISTENING) {
                    stt.stateMachine.transitionTo(VoiceState.IDLE, "assistant_stt_end")
                }
            },
        )
    }

    private val previewAssistantSpeech by lazy {
        val quietTaps = BuildConfig.DEBUG && appContext.packageName == "com.example.myassistant.englishqa"
        val controller = VoiceTurnController(
            source = VoicePcmSource { mode, onFrame ->
                VoiceForegroundService.withMicrophone {
                    try {
                        VoiceForegroundService.ensureStarted(appContext)
                        stt.prepareForListen()
                        val useBluetoothProfile = appContext.getSystemService(AudioManager::class.java)
                            ?.mode == AudioManager.MODE_IN_COMMUNICATION
                        stt.audioCapture.captureFrames(
                            mode = "local_voice_preview",
                            frameSamples = VoiceTurnController.FRAME_SAMPLES,
                            useCommunicationSource = useBluetoothProfile,
                            applyFrameBoost = !quietTaps || mode != VoiceCaptureMode.TAP,
                        ) { frame -> onFrame(VoicePcmFrame(frame.samples, frame.rms, frame.gated)) }
                    } finally {
                        VoiceForegroundService.stopIfRunning(appContext)
                    }
                }
            },
            vadFactory = { OnnxSileroVadScorer.openOrFallback(appContext.filesDir, appContext.assets) },
            decoder = { turn, pcm, _ -> offlineSpeech.transcribeLocalVoiceChat(pcm, turn.speech) },
            conditionQuietTaps = quietTaps,
        )
        PreviewVoiceSttEngine(legacyAssistantSpeech, controller) {
            prepareEnglish.join()
            val preferences = settings.speechPreferences.first()
            LocalVoiceChatPolicy.requestFor(preferences, preferences.locale(), offlineSpeech::hasLocalVoiceChatModel)
        }
    }

    internal val voicePlayback: AndroidTtsEngine by lazy {
        AndroidTtsEngine(
            appContext,
            speechPreferences = { settings.speechPreferences.first() },
            onPlaybackStart = stt::onTtsStart,
            onPlaybackEnd = { stt.onTtsComplete() },
        )
    }
    internal val indicVoicePlayback: IndicVoiceEngine by lazy {
        IndicVoiceEngine(appContext.filesDir.resolve("voices"))
    }
    val tts: TtsEngine get() = voicePlayback

    /** Local, app-private persistent multi-session chat history. */
    val chatHistoryStore: ChatHistoryStore by lazy { ChatHistoryStore(appContext.filesDir) }

    internal val previewBackend by lazy {
        if (BuildConfig.DEBUG && appContext.packageName == "com.example.myassistant.englishqa") {
            settings.previewBackend
        } else null
    }

    internal val previewForeground = PreviewForeground()

    /** Side-loaded model lifecycle and local text generation. */
    val modelManager: ModelManager by lazy {
        ModelManager(
            engineFactory = {
                LiteRtLlmEngine(
                    model = it,
                    cacheDir = appContext.cacheDir,
                    debugLoadErrors = BuildConfig.DEBUG,
                    cleanupScope = scope,
                    backendPreferences = previewBackend,
                    thermalStatus = {
                        appContext.getSystemService(android.os.PowerManager::class.java)?.currentThermalStatus
                            ?: android.os.PowerManager.THERMAL_STATUS_MODERATE
                    },
                    lowRamDevice = { appContext.getSystemService(android.app.ActivityManager::class.java)?.isLowRamDevice == true },
                    gpuForeground = { previewForeground.resumed },
                    memoryInfo = {
                        appContext.getSystemService(android.app.ActivityManager::class.java)?.let { manager ->
                            android.app.ActivityManager.MemoryInfo().also { manager.getMemoryInfo(it) }
                        }
                    },
                )
            },
            scope = scope,
            modelsDir = ModelManager.modelsDirFor(appContext),
            idleTimeout = settings.idleTimeoutMs,
            internalModelsDir = File(appContext.filesDir, "models"),
            unlockRamRestriction = settings.unlockModelRam,
        )
    }

    private val weatherClient by lazy { OpenMeteoClient(httpClient) }
    private val contactResolver by lazy { ContactResolver(appContext) }
    private val timerSkill by lazy { TimerSkill() }
    private val reminderSkill by lazy { ReminderSkill(database) }
    private val audioSession by lazy { AudioSessionManager(appContext) }
    private val searchProvider by lazy { GeminiGroundedSearch(httpClient) }
    private val searchCache by lazy { SearchCache() }
    private val notesSkill by lazy { NotesSkill(database) }
    private val smsSkill by lazy { SmsSkill(contactResolver) }
    private val deviceSkill by lazy { DeviceSkill(modelManager.llm) }
    private val weatherSkill by lazy {
        WeatherSkill(
            weatherClient,
            ::lookupsEnabled,
            homeCity = { settings.homeCity.first() },
            toolEnabled = {
                toolPolicyStore.effective("weather", ToolPolicyCatalog.defaultFor("weather")) != ToolPermission.DISABLED
            },
        )
    }
    private val guardedTimer by lazy { guarded(timerSkill) }
    private val guardedReminder by lazy { guarded(reminderSkill) }
    private val guardedNotes by lazy { guarded(notesSkill) }
    private val guardedSms by lazy { guarded(smsSkill) }
    private val guardedDevice by lazy { guarded(deviceSkill) }

    private val privateSearchProviders: List<PrivateSearchProvider> by lazy {
        buildList {
            if (Secrets.hasProgrammableSearch) add(ProgrammableSearch(httpClient))
            if (Secrets.hasBraveKey) add(BraveSearch(httpClient))
            add(DuckDuckGoSearch(httpClient))
        }
    }
    private val searchLookups: List<LookupProvider> by lazy {
        privateSearchProviders.map { provider ->
            val name = when (provider) {
                is ProgrammableSearch -> "Google Programmable Search"
                is BraveSearch -> "Brave Search"
                else -> "Web Search"
            }
            searchLookup(name, provider)
        }
    }
    private val privateSearch by lazy { PrivateSearchChain(privateSearchProviders) }
    private val privatePageFetcher by lazy { PrivatePageFetcher(httpClient, appContext) }
    internal val privatePipeline: PrivatePipeline by lazy {
        PrivatePipeline(
            llm = modelManager.llm,
            preload = modelManager::preload,
            tts = tts,
            isModelInstalled = { modelManager.isInstalled(modelManager.active) },
            fetchArticle = privatePageFetcher::fetch,
            search = privateSearch::search,
            parseUrl = { raw -> PublicPageReader.parseUrl(raw)?.toString() },
        )
    }

    // Only the resumed activity registers a probe. Read actual window focus on the UI thread.
    internal var clipboardFocusProbe: (() -> Boolean)? = null

    private suspend fun clipboardFocused() = kotlinx.coroutines.withContext(Dispatchers.Main.immediate) {
        clipboardFocusProbe?.invoke() == true
    }

    private val webSkill: WebSkill by lazy {
        WebSkill(
            lookupsEnabled = ::lookupsEnabled,
            isOnline = connectivity::isOnline,
            providers = {
                buildList {
                    if (Secrets.hasProgrammableSearch || Secrets.hasBraveKey) {
                        addAll(searchLookups)
                    } else if (geminiLookupEnabled()) {
                        add(LookupProvider("Google Gemini with Search grounding", ::geminiLookupEnabled, searchProvider::search))
                        addAll(searchLookups)
                    } else {
                        addAll(searchLookups)
                    }
                }
            },
            cache = searchCache,
            matchAward = { query, result -> privatePipeline.matchAward(query, result) },
            wikipedia = LookupProvider("Wikipedia", search = WikipediaSearch(httpClient)::search),
            readPage = PublicPageReader(httpClient)::read,
            privateSynthesis = { query, result ->
                if (result.snippetCards && modelManager.isInstalled(modelManager.active)) {
                    val hits = result.sources.mapIndexed { index, source ->
                        WebHit(source.title, source.url, result.keyPoints.getOrNull(index)?.substringAfter('\n', "").orEmpty())
                    }
                    privatePipeline.answer(query, hits, onStreamTts = false)
                } else {
                    null
                }
            },
            requireConfirmation = { settings.internetLookups.first() == InternetLookups.ASK_FIRST },
            onSearchSubmitted = { query -> offlineAnswer.recordSubmittedWebQuery(query) },
            toolPermission = { toolPolicyStore.effective("web", ToolPolicyCatalog.defaultFor("web")) },
        )
    }

    private val researchSkill by lazy {
        val indexes = privateSearchProviders.mapNotNull { provider ->
            when (provider) {
                is ProgrammableSearch -> ResearchIndex("Google Programmable Search", provider)
                is BraveSearch -> ResearchIndex("Brave Search", provider)
                // Link-only Research uses configured search APIs, not the keyless HTML adapter.
                else -> null
            }
        }.sortedBy { it.provider !is BraveSearch }
        ResearchSkill(
            lookupsEnabled = ::lookupsEnabled,
            isOnline = connectivity::isOnline,
            indexes = { indexes },
            webPermission = { toolPolicyStore.effective("web", ToolPermission.ASK_FIRST) },
        )
    }

    private suspend fun lookupsEnabled() = settings.internetLookups.first().enabled

    private suspend fun geminiLookupEnabled(): Boolean {
        val mode = settings.internetLookups.first()
        return Secrets.hasGeminiKey &&
            (mode == InternetLookups.AUTO || mode == InternetLookups.ASK_FIRST) &&
            settings.geminiEnabled.first()
    }

    private fun searchLookup(name: String, provider: PrivateSearchProvider) = LookupProvider(name) { query ->
        val hits = LookupEvidence.select(query, provider.search(query))
        if (hits.isEmpty()) null else SearchReadout.cards(hits, query)
    }

    val personalMemoryStore: PersonalMemoryStore by lazy { PersonalMemoryStore(appContext.filesDir) }
    val personalDocumentStore: PersonalDocumentStore by lazy { PersonalDocumentStore(appContext.filesDir) }
    val privateLens: PrivateLensEngine by lazy { PrivateLensEngine(modelManager, appContext.cacheDir) }
    private val memoryLearner by lazy {
        MemoryLearner(personalMemoryStore, toolPolicyStore::allowsPassiveMemory, modelManager.llm)
    }
    private val modelInstalled = { modelManager.isInstalled(modelManager.active) }
    private val captureSkill by lazy { CaptureSkill(modelManager.llm, guardedNotes, guardedReminder, modelInstalled) }
    val personalKnowledgeIndex: PersonalKnowledgeIndex by lazy {
        PersonalKnowledgeIndex(
            loadNotes = { database.noteDao().latest(200) },
            loadReminders = { database.reminderDao().pending() },
            loadMemories = { personalMemoryStore.all() },
            loadChats = { chatHistoryStore.loadSessions() },
            loadLists = { database.listItemDao().all() },
            loadPlaces = { placesStore.places.first() },
            loadDocuments = { personalDocumentStore.all() },
            embeddingEngine = onnxSemanticScorer,
        )
    }
    private val personalSearchSkill by lazy {
        PersonalSearchSkill(
            database.noteDao(),
            database.reminderDao(),
            personalMemoryStore,
            modelManager.llm,
            modelInstalled,
            loadChats = { chatHistoryStore.loadSessions() },
            sharedIndex = personalKnowledgeIndex,
            permittedSources = {
                if (NotificationSkill.isLocked(appContext)) emptySet()
                else toolPolicyStore.searchableSources(implicit = false)
            },
        )
    }
    private val writeAssistSkill by lazy {
        WriteAssistSkill(modelManager.llm, database.noteDao(), guardedNotes, modelInstalled)
    }

    val placesStore: PlacesStore by lazy { PlacesStore(appContext) }
    val customRoutineStore: CustomRoutineStore by lazy { CustomRoutineStore(appContext.filesDir) }
    private val navigationSkill by lazy { NavigationSkill { label -> placesStore.lookup(label) } }
    private val mediaSkill by lazy { MediaSkill { settings.preferredMusicApp.first() } }
    private val guardedNavigation by lazy { guarded(navigationSkill) }
    private val guardedMedia by lazy { guarded(mediaSkill) }
    private val irSkill by lazy {
        guarded(com.example.myassistant.skills.IrSkill(irHardware, irRemoteStore, irMacroStore) { sweepCat -> requestOpenIrRemote(sweepCat) })
    }
    private val routineSkill by lazy {
        RoutineSkill(
            timerSkill = guardedTimer,
            deviceSkill = guardedDevice,
            reminderDao = database.reminderDao(),
            navigationSkill = guardedNavigation,
            mediaSkill = guardedMedia,
            smsSkill = guardedSms,
            lookupPlace = { label -> placesStore.lookup(label) },
            savePlace = { label, address -> placesStore.save(label, address) },
            preferredMusicApp = { settings.preferredMusicApp.first() },
            irSkill = irSkill,
            onOpenCommuteMode = ::requestOpenCommuteMode,
            customRoutineStore = customRoutineStore,
            executeRoutedStep = { ctx, step ->
                // Keep the normal ambiguity/playback guards. No recursive routine, AI or web fallback.
                val unsupported = com.example.myassistant.core.AssistantResponse("Unsupported routine step.")
                var outcomeUnknown = false
                val result = SkillRouter(
                    skills.filterNot { it.id in setOf("routine", "research") },
                    noMatch = { _, _ -> unsupported },
                    onFailure = { outcomeUnknown = true },
                ).handle(ctx, com.example.myassistant.core.Utterance(step))
                // The chat router turns exceptions into friendly text; the journal must still
                // leave an interrupted action unresolved instead of advancing or clearing it.
                check(!outcomeUnknown) { "Routine step outcome could not be verified" }
                result.takeUnless { it === unsupported }
            },
        )
    }

    // Order matters: specific skills before the web catch-all (ARCHITECTURE §7).
    private val reminderStatus by lazy {
        com.example.myassistant.skills.ReminderStatusSkill(database.reminderDao(), moveReminder = { row, target ->
            try {
                database.withTransaction {
                    val changed = database.reminderDao().movePending(row.id, row.triggerAt, row.text, target)
                    if (changed == 0) null
                    else com.example.myassistant.service.ReminderScheduler.schedule(appContext, row.id, row.text, target)
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: RuntimeException) {
                null
            }
        }) { id ->
            com.example.myassistant.service.ReminderScheduler.cancel(appContext, id)
            com.example.myassistant.service.ReminderReceiver.clearAlert(appContext, id)
        }
    }

    val skills: List<Skill> by lazy {
        listOf(
            guarded(com.example.myassistant.skills.GreetingSkill(
                { settings.userDisplayName.first() }, { settings.assistantName.first() },
                enabled = { toolPolicyStore.effective(it, ToolPolicyCatalog.defaultFor(it)) != ToolPermission.DISABLED },
            )),
            irSkill,
            guarded(com.example.myassistant.skills.TimeDateSkill()),
            guarded(com.example.myassistant.skills.QuickUtilitySkill(isFocused = ::clipboardFocused)),
            guarded(reminderStatus),
            guarded(CapabilitySkill(contactResolver)),
            guarded(com.example.myassistant.skills.ActivityPatternsSkill({ database.actionLogDao().latest(256) })),
            guarded(captureSkill),
            guardedTimer,
            guarded(AlarmSkill()),
            guardedReminder,
            guarded(com.example.myassistant.skills.CalendarSkill()),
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
            guarded(mediaSkill),
            guardedDevice,
            guarded(BriefingSkill(
                database.reminderDao(), database.noteDao(), database.listItemDao(), weatherSkill,
                locked = { NotificationSkill.isLocked(it.appContext) },
                policy = { toolPolicyStore.effective(it, ToolPermission.AUTO_RUN) },
            ) { settings.homeCity.first() }),
            guarded(routineSkill),
            guarded(UnitConvertSkill()),
            guarded(CallSkill(contactResolver, modelManager.llm)),
            guardedSms,
            guarded(CalculatorSkill(modelManager.llm, toolPolicyStore)),
            guarded(ClipboardSummarizeSkill(privatePipeline, isFocused = ::clipboardFocused, offerUrlSummary = ::offerSharedPage)),
            guarded(writeAssistSkill),
            researchSkill,
        ) + if (BuildConfig.DEBUG) listOf(guarded(EchoSkill())) else emptyList()
    }

    internal suspend fun offerSharedPage(url: String): com.example.myassistant.core.AssistantResponse =
        webSkill.offerSharedPage(url) { approvedUrl -> privatePipeline.summarizeUrl(approvedUrl.toString()) }

    private var streamSink: (String) -> Unit = {}

    private val offlineAnswer: OfflineAnswer by lazy {
        OfflineAnswer(
            llm = modelManager.llm,
            lookupsEnabled = ::lookupsEnabled,
            lookup = { ctx, q -> webSkill.offerLookup(ctx, q) },
            confirmLookup = { ctx, q -> webSkill.offerLookup(ctx, q, forceConfirmation = true) },
            personalMemories = {
                if (!NotificationSkill.isLocked(appContext) && toolPolicyStore.allowsPassiveMemory()) {
                    personalMemoryStore.all()
                } else emptyList()
            },
            upcomingReminders = {
                if (!NotificationSkill.isLocked(appContext) &&
                    toolPolicyStore.effective("reminder", ToolPermission.AUTO_RUN) == ToolPermission.AUTO_RUN
                ) database.reminderDao().pending().take(6).map { it.text } else emptyList()
            },
            homeCity = { settings.homeCity.first() },
            assistantName = { settings.assistantName.first() },
            onStreamUpdate = { streamSink(it) },
            retrievePersonalContext = { query ->
                if (NotificationSkill.isLocked(appContext)) emptyList()
                else personalKnowledgeIndex.formatForGemma(query, allowedSources = toolPolicyStore.searchableSources(implicit = true))
            },
        )
    }
    private val localIntentFallback by lazy {
        LocalIntentFallback(
            modelManager.llm, guardedTimer, guardedReminder,
            additionalTools = additionalAssistantTools(guardedNotes, guardedSms) +
                com.example.myassistant.skills.phoneSkillDelegation(skills),
            policies = toolPolicyStore,
            onContextCleared = { offlineAnswer.clearContext(); reminderStatus.clearContext() },
        )
    }
    private val onnxSemanticScorer by lazy {
        com.example.myassistant.nlu.OnnxSemanticScorer(appContext.filesDir.resolve("nlu"))
    }
    private val semanticIntentBridge by lazy {
        com.example.myassistant.nlu.SemanticIntentBridge(embeddingEngine = onnxSemanticScorer)
    }
    val router: SkillRouter by lazy {
        SkillRouter(
            chatSkills(skills, webSkill),
            localFallback = { ctx, utterance ->
                offlineAnswer.priceAnswerIfApplicable(ctx, utterance) ?: localIntentFallback.handle(ctx, utterance)
            },
            offlineAnswer = offlineAnswer::answer,
            isCombinedSearch = { request ->
                WhatsAppParser.isCombinedSearch(request) ||
                    com.example.myassistant.nlu.MediaParser.isAppHandoff(request) ||
                    com.example.myassistant.nlu.NavigationParser.isAppHandoff(request)
            },
            isCapture = ::looksLikeCapture,
            corrections = com.example.myassistant.core.CommandCorrections(settings::commandCorrections, settings::updateCorrection),
            semanticBridge = semanticIntentBridge,
            onFailure = { reason ->
                database.actionLogDao().insert(
                    com.example.myassistant.data.ActionLogEntity(
                        opType = reason, timestampMs = System.currentTimeMillis(),
                        outcome = com.example.myassistant.data.ActionLogEntity.OUTCOME_FAILED,
                    ),
                )
            },
            hasConversationContext = offlineAnswer::hasContext,
            onDirectTurnStarted = { question, pending ->
                offlineAnswer.beginTurn(question, pending)
                reminderStatus.beginTurn(question, pending)
            },
            onTurnCompleted = { userText, response ->
                if (!response.sessionOnly && response.origin != com.example.myassistant.core.AnswerOrigin.GEMMA &&
                    response.display != com.example.myassistant.core.TopicReset.reply
                ) {
                    val summary = buildString {
                        append(response.display)
                        if (response.keyPoints.isNotEmpty()) {
                            append("\nKey points: ")
                            append(response.keyPoints.take(3).joinToString(" | "))
                        }
                    }
                    offlineAnswer.recordTurn(userText, summary)
                }
            },
        )
    }
    private val liveVoiceBargeInMonitor by lazy {
        LiveVoiceBargeInMonitor(stt.audioCapture) {
            OnnxSileroVadScorer.openOrFallback(appContext.filesDir, appContext.assets)
        }
    }

    internal val chatTimeline by lazy {
        ChatTimeline(
            store = chatHistoryStore,
            scope = scope,
            interruptTurn = { orchestrator.cancel() },
            clearContext = ::resetConversationContext,
            hydrateContext = ::hydrateConversationContext,
            invalidateIndex = { personalKnowledgeIndex.invalidate() },
        )
    }

    val orchestrator: Orchestrator by lazy {
        Orchestrator(
            previewAssistantSpeech,
            tts,
            router,
            skillContext,
            scope,
            audioSession,
            continuousVoice = { settings.continuousVoiceChat.first() },
            userDisplayName = { settings.userDisplayName.first() },
            bargeInMonitor = liveVoiceBargeInMonitor::captureInterruption,
            decodeInterruption = stt::transcribeInterruption,
            allowOverlappingLiveCapture = { !settings.speechPreferences.first().localVoicePreview },
        ).also { orch ->
            chatTimeline.bind(orch.events)
            orch.useIndianEnglish = { settings.speechPreferences.first().locale().toLanguageTag() == "en-IN" }
            orch.onVoicePhase = VoiceForegroundService::transitionTo
            streamSink = orch::updateStreamingResponse
        }
    }

    /** Clears in-memory conversational context when starting a fresh chat thread. */
    fun resetConversationContext() {
        orchestrator.indianEnglish.clear()
        localIntentFallback.clearContext()
        semanticIntentBridge.clearWorkingMemory()
    }

    /** Restores recent user/assistant turns into Gemma's context when resuming a saved chat. */
    fun hydrateConversationContext(turns: List<Pair<String, String>>) {
        orchestrator.indianEnglish.clear()
        localIntentFallback.clearContext()
        offlineAnswer.hydrateContext(turns)
    }

    /** The learner checks explicit Auto before extraction and again before persistence. */
    fun learnFromUserMessage(text: String) {
        scope.launch(Dispatchers.IO) {
            try {
                if (memoryLearner.learnFromUserMessage(text)) personalKnowledgeIndex.invalidate()
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // Background learning is optional. Do not log the message or retry a failed write.
            }
        }
    }
}

// Keep this registration out of the shared skills used by routines and model tool delegation.
internal fun chatSkills(shared: List<Skill>, web: WebSkill): List<Skill> = shared + web.explicitCommands()
