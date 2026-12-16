package com.letmesleep.app.data.db

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Verifies Room schema exports (v1 -> v2 -> v3) and non-destructive migration invariants.
 */
class DatabaseMigrationContractTest {

    private fun schemaFile(version: Int): File {
        val candidates = listOf(
            File("schemas/com.letmesleep.app.data.db.LetMeSleepDatabase/$version.json"),
            File("app/schemas/com.letmesleep.app.data.db.LetMeSleepDatabase/$version.json")
        )
        return candidates.firstOrNull { it.exists() }
            ?: error("Schema file for version $version not found")
    }

    private fun parseTables(version: Int): Map<String, Set<String>> {
        val root = Json.parseToJsonElement(schemaFile(version).readText()).jsonObject
        val dbObj = root["database"]!!.jsonObject
        assertEquals(version, dbObj["version"]!!.jsonPrimitive.int)
        return dbObj["entities"]!!.jsonArray.associate { elem ->
            val obj = elem.jsonObject
            val tableName = obj["tableName"]!!.jsonPrimitive.content
            val fields = obj["fields"]!!.jsonArray.map { f ->
                f.jsonObject["columnName"]!!.jsonPrimitive.content
            }.toSet()
            tableName to fields
        }
    }

    @Test
    fun `v1 to v2 to v3 to v4 schemas preserve all existing tables and columns non-destructively`() {
        val v1 = parseTables(1)
        val v2 = parseTables(2)
        val v3 = parseTables(3)
        val v4 = parseTables(4)

        // Every v1 table & column must still exist in v2, v3, and v4
        for ((table, cols) in v1) {
            assertTrue("v2 missing table $table", v2.containsKey(table))
            assertTrue("v3 missing table $table", v3.containsKey(table))
            assertTrue("v4 missing table $table", v4.containsKey(table))
            assertTrue("v2 dropped columns in $table", v2[table]!!.containsAll(cols))
            assertTrue("v3 dropped columns in $table", v3[table]!!.containsAll(cols))
            assertTrue("v4 dropped columns in $table", v4[table]!!.containsAll(cols))
        }

        // Every v2 table & column must still exist in v3 and v4
        for ((table, cols) in v2) {
            assertTrue("v3 missing table $table", v3.containsKey(table))
            assertTrue("v4 missing table $table", v4.containsKey(table))
            assertTrue("v3 dropped columns in $table", v3[table]!!.containsAll(cols))
            assertTrue("v4 dropped columns in $table", v4[table]!!.containsAll(cols))
        }

        // Every v3 table & column must still exist in v4
        for ((table, cols) in v3) {
            assertTrue("v4 missing table $table", v4.containsKey(table))
            assertTrue("v4 dropped columns in $table", v4[table]!!.containsAll(cols))
        }

        // v3 new columns & persistent_followups table
        assertTrue(v3["analysis_tasks"]!!.containsAll(setOf("nextRetryAtMillis", "mergedIntoMessageId")))
        assertTrue(v3["alarm_execution_records"]!!.containsAll(setOf("scheduledAtMillis", "audioRequestedAtMillis", "observableAudioStarted")))
        assertTrue(v3["decision_logs"]!!.containsAll(setOf("latencyMillis", "retryCount", "isTimeout", "isRateLimited429", "isStructuredFailure")))
        assertTrue(v3.containsKey("persistent_followups"))

        // v4 Pillow Post briefing tables
        assertTrue(v4.containsKey("briefing_issues"))
        assertTrue(v4.containsKey("briefing_bookmarks"))
        assertTrue(v4.containsKey("briefing_generation_tasks"))
        assertTrue(v4["briefing_issues"]!!.containsAll(setOf("sessionId", "issueNumber", "contentEncrypted", "autoPresentedAtMillis", "generationRevision")))
    }

    @Test
    fun `MIGRATION_1_2, MIGRATION_2_3 and MIGRATION_3_4 contain no destructive DROP TABLE statements`() {
        val dbSourceCandidates = listOf(
            File("src/main/java/com/letmesleep/app/data/db/LetMeSleepDatabase.kt"),
            File("app/src/main/java/com/letmesleep/app/data/db/LetMeSleepDatabase.kt")
        )
        val source = dbSourceCandidates.first { it.exists() }.readText()
        assertFalse("Must never use destructive migration", source.contains("fallbackToDestructiveMigration"))
        assertFalse("Must never drop tables in migration", source.contains("DROP TABLE", ignoreCase = true))
        assertTrue(source.contains("MIGRATION_1_2"))
        assertTrue(source.contains("MIGRATION_2_3"))
        assertTrue(source.contains("MIGRATION_3_4"))
        assertTrue(source.contains("CREATE UNIQUE INDEX IF NOT EXISTS index_alarm_execution_records_planId_revision"))
        assertTrue(source.contains("CREATE TABLE IF NOT EXISTS persistent_followups"))
        assertTrue(source.contains("CREATE TABLE IF NOT EXISTS briefing_issues"))
        assertTrue(source.contains("CREATE TABLE IF NOT EXISTS briefing_bookmarks"))
        assertTrue(source.contains("CREATE TABLE IF NOT EXISTS briefing_generation_tasks"))
    }
}
