package com.example.intelligentfileorganizer.data.local

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class DatabaseConfigurationRulesTest {

    @Test
    fun organizerDatabaseUsesAdditiveVersionTwoMigrationWithoutDestructiveMigration() {
        val source = readProjectFile(
            "src/main/java/com/example/intelligentfileorganizer/data/local/OrganizerDatabase.kt"
        )
        assertTrue(source.contains("version = 3"))
        assertTrue(source.contains("Migration(1, 2)"))
        assertTrue(source.contains("Migration(2, 3)"))
        assertTrue(source.contains("ALTER TABLE `files` ADD COLUMN `sourceKey` TEXT"))
        assertTrue(source.contains("CREATE TABLE IF NOT EXISTS `organization_activity`"))
        assertTrue(source.contains("addMigrations(MIGRATION_1_2, MIGRATION_2_3)"))
        assertTrue(source.contains("\"organizer.db\""))
        assertTrue(source.contains("exportSchema = false"))
        assertFalse(source.contains("fallbackToDestructiveMigration"))
        assertFalse(source.contains("DocumentTextEntity"))
        assertFalse(source.contains("AnalysisDatabase"))
    }

    @Test
    fun analysisDatabaseIsASeparateVersionTwoFileWithoutDestructiveMigration() {
        val source = readProjectFile(
            "src/main/java/com/example/intelligentfileorganizer/data/local/AnalysisDatabase.kt"
        )
        assertTrue(source.contains("version = 2"))
        assertTrue(source.contains("DATABASE_NAME = \"analysis.db\""))
        assertTrue(source.contains("exportSchema = true"))
        assertTrue(source.contains("@Volatile"))
        assertTrue(source.contains("synchronized(this)"))
        assertTrue(source.contains("context.applicationContext"))
        assertTrue(source.contains("addMigrations(MIGRATION_1_2)"))
        assertFalse(source.contains("fallbackToDestructiveMigration"))
        assertFalse(source.contains("FileEntity"))
        assertFalse(source.contains("FolderEntity"))
        assertFalse(source.contains("StorageConfigEntity"))
        assertFalse(source.contains("organizer.db"))

        val gradleConfig = readProjectFile("build.gradle.kts")
        assertTrue(gradleConfig.contains("room.schemaLocation"))
        assertTrue(gradleConfig.contains("projectDir/schemas"))
    }

    @Test
    fun dataLayerDoesNotUseDestructiveMigrations() {
        val root = projectRoot()
        val dataDir = File(root, "src/main/java/com/example/intelligentfileorganizer/data")
        val offenders = dataDir.walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .filter { it.readText().contains("fallbackToDestructiveMigration") }
            .map { it.relativeTo(root).path }
            .toList()
        assertTrue(offenders.toString(), offenders.isEmpty())
    }

    @Test
    fun exportedAnalysisSchemaContainsAllRegisteredEntities() {
        val schema = readProjectFile(
            "schemas/com.example.intelligentfileorganizer.data.local.AnalysisDatabase/1.json"
        )

        assertTrue(schema.contains("\"version\": 1"))
        listOf(
            "document_text",
            "document_classification",
            "document_keywords",
            "document_topics",
            "document_topic_members",
            "document_embeddings",
            "recommendation_feedback"
        ).forEach { tableName ->
            assertTrue("Missing $tableName from exported schema", schema.contains("\"tableName\": \"$tableName\""))
        }

    }

    @Test
    fun versionTwoSchemaAddsMultiSubjectClassificationLabels() {
        val schema = readProjectFile(
            "schemas/com.example.intelligentfileorganizer.data.local.AnalysisDatabase/2.json"
        )
        assertTrue(schema.contains("\"version\": 2"))
        assertTrue(schema.contains("\"tableName\": \"document_classification_labels\""))
    }

    @Test
    fun analysisDatabaseIsExcludedFromCloudAndDeviceBackups() {
        val legacyRules = readProjectFile("src/main/res/xml/backup_rules.xml")
        val extractionRules = readProjectFile("src/main/res/xml/data_extraction_rules.xml")

        assertTrue(legacyRules.contains("""domain="database" path="analysis.db""""))
        assertTrue(extractionRules.contains("""<cloud-backup>"""))
        assertTrue(extractionRules.contains("""<exclude domain="database" path="analysis.db" />"""))
        assertTrue(extractionRules.contains("""<device-transfer>"""))
        assertTrue(extractionRules.contains("""<include domain="database" path="organizer.db" />"""))
    }

    private fun readProjectFile(relativePath: String): String {
        return File(projectRoot(), relativePath).readText()
    }

    private fun projectRoot(): File {
        val start = File(checkNotNull(System.getProperty("user.dir")))
        val candidates = listOfNotNull(start, File(start, "app"), start.parentFile)
        return candidates.first { candidate ->
            File(candidate, "src/main/java/com/example/intelligentfileorganizer/data/local/OrganizerDatabase.kt").isFile
        }
    }
}
