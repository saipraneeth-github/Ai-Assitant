package com.example.myassistant.ir

import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class IrMacroStoreTest {

    @Test
    fun saves_loads_matches_and_deletes_multi_step_macros() = runTest {
        val dir: File = Files.createTempDirectory("ir-macros-test").toFile()
        try {
            val store = IrMacroStore(dir)
            val saved = store.save(
                IrMacro(
                    id = "",
                    name = "Cool Down Bedroom",
                    steps = listOf(
                        IrMacroStep("ac", "Power", 350L),
                        IrMacroStep("ac", "Temp_Down", 300L),
                    ),
                ),
            )
            assertEquals("cool_down_bedroom", saved.id)
            assertEquals(1, store.list().size)

            val matched = store.findMatching("cool down bedroom")
            assertNotNull(matched)
            assertEquals(2, matched?.steps?.size)

            assertTrue(store.delete(saved.id))
            assertNull(store.findMatching("cool down bedroom"))
        } finally {
            dir.deleteRecursively()
        }
    }
}
