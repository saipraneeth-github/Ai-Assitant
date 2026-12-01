package com.example.myassistant.data

import java.io.File
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ActionLogSchemaTest {
    @Test fun room_v2_action_log_is_pii_free_and_tool_policies_are_present() {
        val schema = JSONObject(schemaFile().readText())
        val database = schema.getJSONObject("database")
        assertEquals(2, database.getInt("version"))
        val entities = database.getJSONArray("entities")
        val byName = (0 until entities.length()).associate {
            val entity = entities.getJSONObject(it)
            entity.getString("tableName") to entity
        }
        val actionLog = byName.getValue("action_log")
        val columns = actionLog.getJSONArray("fields").let { fields ->
            (0 until fields.length()).map { fields.getJSONObject(it).getString("columnName") }.toSet()
        }
        assertEquals(
            setOf("id", "opType", "timestampMs", "outcome", "targetTable", "targetRowId", "undone"),
            columns,
        )
        for (forbidden in listOf("text", "body", "query", "contact", "name", "message", "note", "reminder")) {
            assertFalse("action_log must not contain $forbidden", columns.any { it.contains(forbidden, ignoreCase = true) })
        }
        val policies = byName.getValue("tool_policies")
        val policyColumns = policies.getJSONArray("fields").let { fields ->
            (0 until fields.length()).map { fields.getJSONObject(it).getString("columnName") }.toSet()
        }
        assertEquals(setOf("toolName", "policy"), policyColumns)
        assertEquals(listOf("toolName"), policies.getJSONObject("primaryKey").getJSONArray("columnNames").let {
            (0 until it.length()).map { i -> it.getString(i) }
        })
        assertTrue(database.getJSONArray("setupQueries").toString().contains(database.getString("identityHash")))
    }

    private fun schemaFile(): File {
        val relative = "com.example.myassistant.data.AppDatabase/2.json"
        return listOf(
            File("app/schemas/$relative"),
            File("schemas/$relative"),
            File("../app/schemas/$relative"),
        ).firstOrNull { it.isFile } ?: error("Room v2 schema not found")
    }
}
