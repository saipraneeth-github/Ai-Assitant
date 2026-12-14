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
    fun distinct_names_survive_id_collisions_and_updates() = runTest {
        val dir = Files.createTempDirectory("names").toFile()
        try {
            val store = IrMacroStore(dir)
            suspend fun save(name: String) = store.save(IrMacro("", name, listOf(IrMacroStep("tv", "power"))))
            val first = save("\u0c09\u0c26\u0c2f\u0c02")
            val second = save("\u0c30\u0c3e\u0c24\u0c4d\u0c30\u0c3f")
            assertTrue(first.id != second.id)
            assertEquals(first.id, save(first.name).id)
            assertEquals(2, store.list().size)
            assertTrue(store.delete(second.id))
            assertEquals(first, store.list().single())
            save("work day")
            save("work-day")
            assertEquals(3, store.list().size)
            assertNull(store.findMatching("work"))
        } finally {
            dir.deleteRecursively()
        }
    }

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
