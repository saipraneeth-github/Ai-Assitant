package com.example.myassistant.llm

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Catalog sanity tests for T-051 (dev default present, metadata well-formed). */
class ModelCatalogTest {

    @Test fun default_model_exists() {
        assertNotNull(ModelCatalog.byId(ModelCatalog.DEFAULT_MODEL_ID))
    }

    @Test fun default_is_the_fast_1b() {
        assertEquals("gemma3-1b-it", ModelCatalog.DEFAULT_MODEL_ID)
        assertEquals("gemma3-1b-it-int4.litertlm", ModelCatalog.byId(ModelCatalog.DEFAULT_MODEL_ID)?.fileName)
    }

    @Test fun byId_unknown_is_null() = assertNull(ModelCatalog.byId("does-not-exist"))

    @Test fun all_sizes_positive() =
        assertTrue(ModelCatalog.models.all { it.sizeBytes > 0 })

    @Test fun all_files_are_litertlm() =
        assertTrue(ModelCatalog.models.all { it.fileName.endsWith(".litertlm") })

    @Test fun all_urls_are_hf_https() =
        assertTrue(ModelCatalog.models.all { it.downloadUrl.startsWith("https://huggingface.co/") })

    @Test fun keep_alive_defaults_to_two_minutes() =
        assertTrue(ModelCatalog.models.all { it.keepAliveMinutes == 2 })

    @Test fun quality_model_needs_more_ram_than_default() {
        val default = ModelCatalog.byId(ModelCatalog.DEFAULT_MODEL_ID)!!
        val quality = ModelCatalog.byId("gemma-4-e4b-it")!!
        assertTrue(quality.minDeviceRamGb > default.minDeviceRamGb)
        assertTrue(quality.sizeBytes > default.sizeBytes)
    }
}
