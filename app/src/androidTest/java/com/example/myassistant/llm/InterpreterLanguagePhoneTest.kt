package com.example.myassistant.llm

import android.content.Intent
import android.os.Build
import android.speech.ModelDownloadListener
import android.speech.RecognitionSupport
import android.speech.RecognitionSupportCallback
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.util.Log
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.myassistant.MyAssistantApp
import com.example.myassistant.ui.InterpreterSession
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeout
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import kotlin.coroutines.resume
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class InterpreterLanguagePhoneTest {
    private val app = ApplicationProvider.getApplicationContext<MyAssistantApp>()

    @Test fun interruptedTranslationResumesWithoutSpeaking() = runBlocking<Unit> {
        assumeTrue(InstrumentationRegistry.getArguments().getString("testInterpreterResume") == "true")
        val models = app.container.modelManager
        val scope = this
        var playback = false
        val session = InterpreterSession(
            listen = { _, _, _ -> error("Unexpected microphone") },
            speak = { _, _ -> playback = true; true },
            translator = LocalTranslator(models.llm, { models.isInstalled(models.active) }),
            scope = scope,
            initialPair = LanguagePair(InterpreterLanguage.TELUGU, InterpreterLanguage.ODIA),
        )
        val text = "మేము రేపు పూరీకి వెళ్తున్నాము. రైల్వే స్టేషన్ ఎక్కడ ఉంది? టికెట్ ధర 250 రూపాయలు."
        try {
            models.llm.load()
            assertTrue(session.typeInstead(InterpreterLanguage.TELUGU, text))
            withTimeout(45_000) { session.translationProgress.first { it == "2/3" } }
            session.background()
            delay(2500)
            assertTrue(session.turns.value.isEmpty() && session.draft.value?.text == text)
            session.foreground()
            withTimeout(120_000) { session.phase.first { it == InterpreterSession.Phase.IDLE } }
            assertTrue("Expected one completed turn", session.turns.value.size == 1)
            assertTrue("Unexpected playback", !playback)
        } finally {
            session.dispose()
            models.llm.unload()
        }
    }

    @Test fun gemma_translates_multiple_telugu_sentences_to_odia() = runBlocking {
        val models = app.container.modelManager
        assumeTrue(models.isInstalled(models.active))
        val translator = LocalTranslator(models.llm, { models.isInstalled(models.active) })
        try {
            val progress = mutableListOf<Int>()
            val result = translator.translate(
                "మేము రేపు పూరీకి వెళ్తున్నాము. రైల్వే స్టేషన్ ఎక్కడ ఉంది? టికెట్ ధర 250 రూపాయలు.",
                InterpreterLanguage.TELUGU, InterpreterLanguage.ODIA,
            ) { i, _ -> progress += i }
            assertTrue("Translation status ${result.javaClass.simpleName}, part ${progress.size}", result is Translation.Ok)
            val text = (result as Translation.Ok).text
            assertTrue(progress == listOf(1, 2, 3))
            assertTrue(text.any { it in '\u0b00'..'\u0b7f' && it.isLetter() })
            assertTrue(text.none { it in '\u0c00'..'\u0c7f' })
            assertTrue("Missing destination", "ପୁରୀ" in text || "ପୁରି" in text || "Puri" in text)
            assertTrue("Missing tomorrow", "କାଲି" in text || "କାଲୀ" in text || "ଆସନ୍ତା ଦିନ" in text)
            assertTrue("Missing station", Regex("[ଷସ]୍ଟେ[ସଶ]").containsMatchIn(text) || "station" in text.lowercase())
            assertTrue("Missing ticket", "ଟିକ" in text || "ticket" in text.lowercase())
            assertTrue("250" in text || "୨୫୦" in text)
        } finally {
            models.llm.unload()
        }
    }

    @Test
    fun gemma_translates_travel_text() = runBlocking {
        val models = app.container.modelManager
        assumeTrue("Stage Gemma before running the Interpreter phone test", models.isInstalled(models.active))
        val translator = LocalTranslator(models.llm, { models.isInstalled(models.active) })
        val english = InterpreterLanguage.ENGLISH
        val odia = InterpreterLanguage.ODIA
        try {
            val reply = translator.translate("The ticket to Puri costs 250 rupees.", english, odia)
            val text = (reply as? Translation.Ok)?.text.orEmpty()
            assertTrue("Expected Odia script", text.any { it in '\u0b00'..'\u0b7f' && it.isLetter() })
            assertTrue(
                "Expected Puri and 250",
                ("ପୁରୀ" in text || "ପୁରି" in text || "Puri" in text) && ("250" in text || "୨୫୦" in text),
            )

            val reverse = translator.translate("ପୁରୀ ଯିବାକୁ ଟିକେଟ୍ ଦାମ ୨୫୦ ଟଙ୍କା।", odia, english)
            val englishText = (reverse as? Translation.Ok)?.text.orEmpty().lowercase()
            assertTrue(
                "Expected an English reply preserving ticket, Puri, and 250 from the synthetic fixture; got: $reverse",
                "puri" in englishText && "250" in englishText && "ticket" in englishText,
            )

            val bengali = translator.translate(
                "Where is the train station?", english, InterpreterLanguage.BENGALI,
            )
            val translated = (bengali as? Translation.Ok)?.text.orEmpty()
            assertTrue("Expected Bengali script", translated.any { it in '\u0980'..'\u09ff' && it.isLetter() })
        } finally {
            models.llm.unload()
        }
    }

    @Test
    fun telugu_recognition_when_requested() = runBlocking {
        assumeTrue(InstrumentationRegistry.getArguments().getString("testTeluguRecognition") == "true")
        val text = transcribeFixture("te")
        assertTrue("Expected the words for 'secret village'", text.contains("రహస్య గ్రామాన్ని"))
        assertTrue("Expected the words for 'half an hour'", text.contains("అరగంట సమయం"))
    }

    @Test
    fun odia_recognition_when_requested() = runBlocking {
        assumeTrue(InstrumentationRegistry.getArguments().getString("testOdiaRecognition") == "true")
        val text = transcribeFixture("or")
        assertTrue("Expected the Odia words for 'also' and 'started'", "ବି" in text.split(' ') && "ଆରମ୍ଭ କଲା" in text)
    }

    private suspend fun transcribeFixture(language: String): String {
        val recognizer = app.container.indicSpeechRecognition
        assertTrue("Stage the standalone recognition pack for $language", recognizer.isInstalled(language))
        val fixture = app.cacheDir.resolve("$language-test.pcm")
        assertTrue("Stage the 16 kHz mono PCM test recording for $language", fixture.isFile)
        val pcm = ByteBuffer.wrap(fixture.readBytes()).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
        val samples = FloatArray(pcm.remaining()) { pcm.get() / 32768f }
        return recognizer.transcribe(language, samples)
    }

    @Test
    fun report_handset_speech_capabilities() = runBlocking {
        for (language in listOf(
            InterpreterLanguage.TELUGU, InterpreterLanguage.ENGLISH, InterpreterLanguage.HINDI,
            InterpreterLanguage.ODIA, InterpreterLanguage.BENGALI,
        )) {
            val locale = Locale.forLanguageTag(language.tag)
            val playback = app.container.voicePlayback.offlineVoices(locale).isNotEmpty()
            Log.i("InterpreterPhone", "${language.tag}: offline mic=${microphoneStatus(locale)}, offline voice=$playback")
        }
    }

    @Test
    fun odia_playback_when_requested() = runBlocking {
        assumeTrue(InstrumentationRegistry.getArguments().getString("testOdiaAudio") == "true")
        val playback = app.container.indicVoicePlayback
        assertTrue("Stage the standalone Odia voice pack", playback.isInstalled("or"))
        assertTrue(
            "Odia synthesis did not finish",
            playback.speak("ପୁରୀ ଯିବାକୁ ଟିକେଟ୍ ଦାମ ୨୫୦ ଟଙ୍କା।", "or"),
        )
    }

    @Test
    fun other_standalone_voices_when_requested() = runBlocking {
        assumeTrue(InstrumentationRegistry.getArguments().getString("testIndicAudio") == "true")
        val playback = app.container.indicVoicePlayback
        val phrases = mapOf(
            "bn" to "ট্রেন স্টেশন কোথায়?",
            "hi" to "रेलवे स्टेशन कहाँ है?",
            "te" to "రైల్వే స్టేషన్ ఎక్కడ ఉంది?",
            "ta" to "ரயில் நிலையம் எங்கே இருக்கிறது?",
            "kn" to "ರೈಲು ನಿಲ್ದಾಣ ಎಲ್ಲಿದೆ?",
            "en" to "Where is the railway station?",
        )
        for ((code, phrase) in phrases) {
            assertTrue("Stage the $code standalone voice", playback.isInstalled(code))
            assertTrue("Playback did not finish for $code", playback.speak(phrase, code))
        }
    }

    @Test
    fun install_hindi_pack_when_requested() = runBlocking {
        assumeTrue(InstrumentationRegistry.getArguments().getString("installHindi") == "true")
        if (Build.VERSION.SDK_INT < 34) return@runBlocking
        assumeTrue(SpeechRecognizer.isOnDeviceRecognitionAvailable(app))
        val locale = Locale.forLanguageTag(InterpreterLanguage.HINDI.tag)
        val initial = microphoneStatus(locale)
        if (initial == "installed") return@runBlocking
        assertTrue("Expected a downloadable Hindi pack, Android reported $initial", initial == "available to download")

        val downloadStatus = downloadSpeechModel(locale)
        assertTrue("Hindi offline pack status: $downloadStatus", downloadStatus == "installed")
        assertTrue("Android did not report the downloaded Hindi pack as installed", microphoneStatus(locale) == "installed")
    }

    @androidx.annotation.RequiresApi(34)
    private suspend fun downloadSpeechModel(locale: Locale): String = withContext(Dispatchers.Main) {
        val recognizer = SpeechRecognizer.createOnDeviceSpeechRecognizer(app)
        try {
            withTimeoutOrNull(75_000) {
                suspendCancellableCoroutine { continuation ->
                    recognizer.triggerModelDownload(recognitionIntent(locale), app.mainExecutor, object : ModelDownloadListener {
                        override fun onProgress(completedPercent: Int) = Unit
                        override fun onSuccess() = continuation.resume("installed")
                        override fun onScheduled() = continuation.resume("scheduled")
                        override fun onError(error: Int) = continuation.resume("Android error $error")
                    })
                }
            } ?: "timed out"
        } finally {
            recognizer.destroy()
        }
    }

    private suspend fun microphoneStatus(locale: Locale): String = withContext(Dispatchers.Main) {
        if (Build.VERSION.SDK_INT < 33 || !SpeechRecognizer.isOnDeviceRecognitionAvailable(app)) {
            return@withContext "unverified"
        }
        val recognizer = SpeechRecognizer.createOnDeviceSpeechRecognizer(app)
        try {
            val request = recognitionIntent(locale)
            withTimeoutOrNull(3_000) {
                suspendCancellableCoroutine { continuation ->
                    recognizer.checkRecognitionSupport(request, app.mainExecutor, object : RecognitionSupportCallback {
                        override fun onSupportResult(support: RecognitionSupport) {
                            if (locale.language == "en") {
                                Log.i("InterpreterPhone", "Installed recognition tags: ${support.installedOnDeviceLanguages}")
                            }
                            fun matches(tags: List<String>) = tags.any {
                                Locale.forLanguageTag(it).language == locale.language
                            }
                            val status = when {
                                matches(support.installedOnDeviceLanguages) -> "installed"
                                matches(support.pendingOnDeviceLanguages) -> "pending"
                                matches(support.supportedOnDeviceLanguages) -> "available to download"
                                else -> "not offered"
                            }
                            continuation.resume(status)
                        }

                        override fun onError(error: Int) {
                            continuation.resume("unverified (Android error $error)")
                        }
                    })
                }
            } ?: "unverified (timed out)"
        } finally {
            recognizer.destroy()
        }
    }

    private fun recognitionIntent(locale: Locale) = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
        .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
        .putExtra(RecognizerIntent.EXTRA_LANGUAGE, locale.toLanguageTag())
        .putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
}
