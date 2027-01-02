package com.agroplan

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlotNotebookTest {
    @Test
    fun newNotebookHasNoPlotsOrInjectedDemoRecords() {
        val notebook = PlotNotebook.restore(emptyList(), null, emptySet())

        assertTrue(notebook.plots.isEmpty())
        assertNull(notebook.activePlotId)
    }

    @Test
    fun legacyMigrationCreatesAPlotOnlyWhenSavedFarmDataExists() {
        val emptyInstall = PlotNotebook.restore(emptyList(), null, emptySet())
        val emptyLegacyData = mapOf(
            "custom_crops_v1" to "[]",
            "region_id" to "sharqia",
            FarmLocation.PREFERENCE_KEY to FarmLocation.defaultEgypt().toJson(),
            "plan_review_due_at" to 123L
        )
        val savedLegacyData = mapOf("custom_crops_v1" to """[{"id":"old_crop"}]""")
        val emptyLegacyInstall = PlotNotebook.restore(
            emptyList(),
            null,
            emptyLegacyData.takeIf { PlotNotebookMigration.hasSavedFarmRecords(it) }?.keys.orEmpty()
        )
        val migrated = PlotNotebook.restore(
            emptyList(),
            null,
            savedLegacyData.takeIf { PlotNotebookMigration.hasSavedFarmRecords(it) }?.keys.orEmpty()
        )

        assertTrue(emptyInstall.plots.isEmpty())
        assertTrue(emptyLegacyInstall.plots.isEmpty())
        assertTrue(PlotNotebookMigration.hasSavedFarmRecords(savedLegacyData))
        assertEquals("legacy_farm", migrated.activePlotId)
        assertEquals("مزرعتي", migrated.plots.single().nameAr)
    }

    @Test
    fun createsRenamesAndKeepsPlotRecordsIsolated() {
        val notebook = PlotNotebook()
        val mango = notebook.create("مانجا عمي", "Uncle's mango", id = "mango")
        notebook.putRecord(mango.id, "crop:orange", "orange-plan")
        val banana = notebook.create("أرض الموز", "Banana field", id = "banana")
        notebook.putRecord(banana.id, "crop:banana", "banana-plan")

        notebook.rename(mango.id, "مانجا العيلة", "Family mango")
        assertEquals("مانجا العيلة", notebook.plots.first { it.id == mango.id }.nameAr)
        assertEquals("orange-plan", notebook.record(mango.id, "crop:orange"))
        assertNull(notebook.record(banana.id, "crop:orange"))
        assertEquals(mapOf("crop:banana" to "banana-plan"), notebook.records(banana.id))
    }

    @Test
    fun deletingPlotRemovesOnlyItsRecords() {
        val notebook = PlotNotebook()
        val first = notebook.create("أرض أولى", "First plot", id = "first")
        val second = notebook.create("أرض ثانية", "Second plot", id = "second")
        notebook.putRecord(first.id, "notes", "first")
        notebook.putRecord(second.id, "notes", "second")

        assertTrue(notebook.delete(first.id))
        assertFalse(notebook.delete(first.id))
        assertEquals("second", notebook.record(second.id, "notes"))
        assertEquals(second.id, notebook.activePlotId)
    }

    @Test
    fun plotPreferencesCoverSprayChoicesAndPhiRecords() {
        val plotKeys = listOf(
            "skip_2026_orange",
            "tier_orange_1_task",
            "diy_orange_1_task",
            "price_orange_1_task_best",
            "rate_orange_1_task_best",
            "pack_orange_1_task_best",
            "basis_orange_1_task_best",
            "alt_name_2026_orange",
            "alt_price_2026_orange",
            "extra_disease_2026_orange",
            "extra_treat_2026_orange",
            "phi_days_orange_1_task",
            "plan_review_last_ts",
            "official_updates_v1",
            "official_update_backups_v1",
            "farm_learning_v1",
            "follow_meta_v1",
            "weather_notices_v1",
            "plant_wizard_mango"
        )

        assertTrue(plotKeys.all(::isPlotScopedPreference))
        assertFalse(isPlotScopedPreference("ai_selected"))
        assertFalse(isPlotScopedPreference("notifications_enabled"))
    }
}
