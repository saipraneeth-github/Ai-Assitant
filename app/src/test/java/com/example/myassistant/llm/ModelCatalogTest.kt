package com.example.myassistant.llm

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Pure metadata checks (T-051). File names mirror the Gallery 1.0.23 allowlist. */
class ModelCatalogTest {

    @Test
    fun default_is_provisional_e2b() {
        assertEquals(ModelCatalog.E2B, ModelCatalog.DEFAULT)
        assertEquals("gemma-4-e2b-it", ModelCatalog.DEFAULT.id)
    }

    @Test
    fun file_names_match_gallery_allowlist() {
        assertEquals("gemma-4-E2B-it.litertlm", ModelCatalog.E2B.fileName)
        assertEquals("gemma3-1b-it-int4.litertlm", ModelCatalog.GEMMA3_1B.fileName)
    }

    @Test
    fun by_id_finds_both_models() {
        assertEquals(ModelCatalog.E2B, ModelCatalog.byId("gemma-4-e2b-it"))
        assertEquals(ModelCatalog.GEMMA3_1B, ModelCatalog.byId("gemma3-1b-it"))
        assertNull(ModelCatalog.byId("no-such-model"))
    }

    @Test
    fun e2b_checksum_matches_the_gate_l_reference_release() {
        assertEquals(
            "181938105e0eefd105961417e8da75903eacda102c4fce9ce90f50b97139a63c",
            ModelCatalog.E2B.sha256,
        )
        assertNull(ModelCatalog.GEMMA3_1B.sha256)
    }
}
