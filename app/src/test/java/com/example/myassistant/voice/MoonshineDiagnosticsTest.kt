package com.example.myassistant.voice

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class MoonshineDiagnosticsTest {
    @get:Rule val temp = TemporaryFolder()

    @Test fun labels_only_the_selected_local_priority_slot_and_never_the_path() {
        val optional = temp.newFolder("optional-assets")
        val wake = temp.newFolder("wake-assets")
        val backend = MoonshineOnnxBackend(listOf(optional, wake))
        assertEquals("missing", backend.diagnosticPackSlot())

        seed(wake)
        assertEquals("wake_command", backend.diagnosticPackSlot())

        optional.resolve("tokenizer.json").writeText("{}")
        assertEquals("wake_command", backend.diagnosticPackSlot())
        seed(optional)
        assertEquals("optional_english", backend.diagnosticPackSlot())
    }

    @Test fun encoder_trial_requires_the_fp32_encoder_and_matching_int8_decoder() {
        val directory = temp.newFolder("encoder-trial")
        val standard = MoonshineOnnxBackend(listOf(directory))
        val trial = MoonshineOnnxBackend(listOf(directory), MoonshinePrecision.FP32_ENCODER)
        seed(directory)
        assertEquals(true, standard.supports("en-IN"))
        assertEquals(false, trial.supports("en-IN"))

        directory.resolve("encoder_model_int8.onnx").delete()
        directory.resolve("encoder_model.onnx").writeText("fp32 fixture")
        assertEquals(false, standard.supports("en-IN"))
        assertEquals(true, trial.supports("en-IN"))
        assertEquals(false, trial.supports("te-IN"))

        directory.resolve("decoder_model_int8.onnx").writeBytes(ByteArray(0))
        assertEquals(false, trial.supports("en-IN"))
    }

    private fun seed(directory: File) {
        listOf("encoder_model_int8.onnx", "decoder_model_int8.onnx", "tokenizer.json")
            .forEach { directory.resolve(it).writeText("fixture") }
    }
}
