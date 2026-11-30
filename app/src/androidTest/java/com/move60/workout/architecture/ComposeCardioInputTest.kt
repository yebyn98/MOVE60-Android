package com.move60.workout.architecture

import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.dp
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.move60.workout.SessionStore
import com.move60.workout.WorkoutData
import com.move60.workout.domain.StageKind
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Real emulator flow (docs/v71 step 3): on the cardio stage the user saves machine values; cancelling or an invalid value stores nothing. */
@RunWith(AndroidJUnit4::class)
class ComposeCardioInputTest {
    @get:Rule val rule = createAndroidComposeRule<ComposeActivity>()
    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()
    private val context get() = instrumentation.targetContext
    private val elliptical = WorkoutData.CARDIO_SECOND
    private val cycle = WorkoutData.CARDIO_FIRST

    /** Capture the rendered Compose bottom sheet rather than a Figma image. */
    private fun captureScreen(name: String) {
        rule.waitForIdle(); Thread.sleep(500)
        val image = requireNotNull(instrumentation.uiAutomation.takeScreenshot())
        File(context.getExternalFilesDir(null), name).outputStream().use { image.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
    }
    private fun has(tag: String) = rule.onAllNodes(hasTestTag(tag)).fetchSemanticsNodes().isNotEmpty()
    private fun waitTag(tag: String, ms: Long = 10_000) = rule.waitUntil(ms) { has(tag) }

    private fun waitForDashboard() {
        val end = System.currentTimeMillis() + 20_000
        while (System.currentTimeMillis() < end && !has("dashboard_saved_routines")) {
            if (has("result_screen")) instrumentation.uiAutomation.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK)
            Thread.sleep(500); rule.waitForIdle()
        }
        waitTag("dashboard_saved_routines", 2_000)
    }

    private fun prepareRoutine(): String {
        if (android.os.Build.VERSION.SDK_INT >= 33)
            instrumentation.uiAutomation.grantRuntimePermission(context.packageName, "android.permission.POST_NOTIFICATIONS")
        val legacy = SessionStore(context, WorkoutData(context))
        legacy.reloadIfChanged()
        if (legacy.running || legacy.elapsed() > 0 || legacy.stage != 0) legacy.resetAll()
        RoutiveSessionStore(context).let { s -> if (s.active()?.over == false) s.endEarly() }
        val id = "routive-cardio-${System.currentTimeMillis()}"
        val db = Room.databaseBuilder(context, WorkoutDatabase::class.java, "move60_workouts_room_v1.db").build()
        try {
            val saved = runBlocking {
                RoutinePlanService(db).save(id, "유산소 수치 확인", 3_600L, mapOf(
                    StageKind.WARM_UP to listOf(RoutineExerciseInput("walk", "걷기", 300L)),
                    StageKind.STRENGTH to listOf(RoutineExerciseInput("legPress", "레그 프레스", null)),
                    StageKind.CARDIO to listOf(RoutineExerciseInput(cycle, cycle, 900L), RoutineExerciseInput(elliptical, elliptical, 900L))))
            }
            assertTrue("fixture routine must save: $saved", saved is RoutinePlanResult.Saved)
        } finally { db.close() }
        return id
    }

    private fun startAndGoToCardio(id: String) {
        waitForDashboard()
        rule.onNodeWithTag("dashboard_saved_routines").performClick()
        waitTag("routine_list")
        val anyItem = androidx.compose.ui.test.SemanticsMatcher("routine item") {
            it.config.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.TestTag)?.startsWith("routine_item_") == true
        }
        rule.waitUntil(10_000) { rule.onAllNodes(anyItem).fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithTag("routine_list").performScrollToNode(hasTestTag("routine_start_$id"))
        rule.onNodeWithTag("routine_start_$id").performClick()
        waitTag("routine_start_dialog")
        rule.onNodeWithTag("routine_start_confirm").performClick()
        waitTag("routive_session"); waitTag("routive_stage_card")
        repeat(2) { rule.onNodeWithTag("routive_next").performClick(); rule.waitForIdle(); Thread.sleep(400) }
        waitTag("routive_cardio_input_$elliptical")
    }

    private fun saved() = RoutiveSessionStore(context).active()!!.cardioInputs

    /** First-time instructions are shown only once per machine and session. */
    private fun openEntry(equipment: String) {
        rule.onNodeWithTag("routive_cardio_input_$equipment").performScrollTo().performClick()
        waitTag("routive_cardio_sheet_$equipment")
        if (has("routive_cardio_begin_$equipment")) {
            rule.onNodeWithTag("routive_cardio_begin_$equipment").performClick()
        }
        waitTag("routive_cardio_field_${equipment}_level")
    }



    @Test fun invalidCardioTextIsNotSilentlyConvertedBeforeValidation() {
        val id = prepareRoutine()
        startAndGoToCardio(id)
        openEntry(elliptical)
        val field = rule.onNodeWithTag("routive_cardio_field_${elliptical}_level")
        val save = rule.onNodeWithTag("routive_cardio_save_$elliptical")

        // The user's raw text must stay visible. Invalid values disable Save; nothing gets stored.
        for (invalid in listOf("12a", "-1", "5kg")) {
            field.performTextClearance()
            field.performTextInput(invalid)
            field.assertTextContains(invalid, substring = true)
            save.assertIsNotEnabled()
            waitTag("routive_cardio_error_$elliptical")
            if (invalid == "12a") captureScreen("compose-cardio-6-sheet-invalid-12a.png")
            assertTrue("invalid user input must not be saved: $invalid", saved().isEmpty())
        }

        // The domain parser allows a decimal comma. It must not become 15.
        field.performTextClearance()
        field.performTextInput("1,5")
        field.assertTextContains("1,5", substring = true)
        save.assertIsEnabled().performClick()
        rule.waitUntil(5_000) { !has("routive_cardio_sheet_$elliptical") }
        assertEquals("1,5", saved().single().valueText)

        // Subsequent entries open the direct form and distinguish explicitly entered 0 from not recorded.
        openEntry(elliptical)
        val reopened = rule.onNodeWithTag("routive_cardio_field_${elliptical}_level")
        reopened.performTextInput("0")
        reopened.assertTextContains("0", substring = true)
        rule.onNodeWithTag("routive_cardio_save_$elliptical").assertIsEnabled().performClick()
        rule.waitUntil(5_000) { !has("routive_cardio_sheet_$elliptical") }
        assertEquals(listOf("1,5", "0"), saved().filter { it.metricKey == "level" }.map { it.valueText })
        RoutiveSessionStore(context).let { s -> if (s.active()?.over == false) s.endEarly() }
    }

    @Test fun theUserSavesMachineValuesAndCancelOrInvalidInputStoresNothing() {
        val id = prepareRoutine()
        startAndGoToCardio(id)
        rule.onNodeWithTag("routive_session").performScrollToNode(hasTestTag("routive_cardio_input_$cycle"))
        rule.onNodeWithTag("routive_cardio_hint_$elliptical").performScrollTo().assertIsDisplayed()
        captureScreen("compose-cardio-1-stage.png")

        // The first unrecorded machine starts with the introductory state; model ID is optional.
        rule.onNodeWithTag("routive_cardio_input_$cycle").performScrollTo().performClick()
        waitTag("routive_cardio_sheet_$cycle")
        waitTag("routive_cardio_begin_$cycle")
        rule.onNodeWithTag("routive_cardio_begin_$cycle").assertHeightIsAtLeast(48.dp)
        rule.onNodeWithTag("routive_cardio_unknown_$cycle").assertHeightIsAtLeast(48.dp)
        rule.onNodeWithTag("routive_cardio_skip_$cycle").assertHeightIsAtLeast(48.dp)
        captureScreen("compose-cardio-7-sheet-first-unrecorded.png")
        assertTrue("blank input is not zero", !has("routive_cardio_field_${cycle}_level"))
        rule.onNodeWithTag("routive_cardio_unknown_$cycle").performClick()
        waitTag("routive_cardio_unknown_continue_$cycle")
        rule.onNodeWithTag("routive_cardio_unknown_continue_$cycle").assertHeightIsAtLeast(48.dp)
        captureScreen("compose-cardio-8-sheet-model-unknown.png")
        rule.onNodeWithTag("routive_cardio_skip_$cycle").performClick()
        rule.waitUntil(5_000) { !has("routive_cardio_sheet_$cycle") }
        assertTrue(saved().isEmpty())

        // The introduction does not repeat in the same session. Cycle has one supported value only.
        openEntry(cycle)
        assertTrue(has("routive_cardio_field_${cycle}_level"))
        assertTrue("a cycle has no incline", !has("routive_cardio_field_${cycle}_incline"))
        rule.onNodeWithTag("routive_cardio_cancel_$cycle").performClick()
        rule.waitUntil(5_000) { !has("routive_cardio_sheet_$cycle") }

        // Elliptical has optional level/incline; a blank form cannot create a fake zero.
        openEntry(elliptical)
        assertTrue(has("routive_cardio_field_${elliptical}_level"))
        assertTrue(has("routive_cardio_field_${elliptical}_incline"))
        captureScreen("compose-cardio-2-sheet-empty.png")
        rule.onNodeWithTag("routive_cardio_field_${elliptical}_level").assertHeightIsAtLeast(48.dp)
        rule.onNodeWithTag("routive_cardio_field_${elliptical}_incline").assertHeightIsAtLeast(48.dp)
        rule.onNodeWithTag("routive_cardio_cancel_$elliptical").assertHeightIsAtLeast(48.dp)
        rule.onNodeWithTag("routive_cardio_save_$elliptical").assertHeightIsAtLeast(48.dp)
        rule.onNodeWithTag("routive_cardio_save_$elliptical").assertIsNotEnabled()
        assertTrue(saved().isEmpty())
        captureScreen("compose-cardio-3-sheet-empty-disabled.png")

        // Typing and cancelling must not persist the draft.
        rule.onNodeWithTag("routive_cardio_field_${elliptical}_level").performTextInput("9")
        rule.onNodeWithTag("routive_cardio_cancel_$elliptical").performClick()
        rule.waitUntil(5_000) { !has("routive_cardio_sheet_$elliptical") }
        assertTrue("cancel must not store anything", saved().isEmpty())

        // Explicit save, level 5 and incline 2.
        openEntry(elliptical)
        rule.onNodeWithTag("routive_cardio_field_${elliptical}_level").performTextInput("5")
        rule.onNodeWithTag("routive_cardio_field_${elliptical}_incline").performTextInput("2")
        captureScreen("compose-cardio-4-sheet-filled.png")
        rule.onNodeWithTag("routive_cardio_save_$elliptical").assertIsDisplayed().assertIsEnabled().performClick()
        rule.waitUntil(5_000) { !has("routive_cardio_sheet_$elliptical") }
        waitTag("routive_cardio_entry_${elliptical}_0")
        rule.onNodeWithTag("routive_cardio_entry_${elliptical}_0").performScrollTo().assertIsDisplayed()
        captureScreen("compose-cardio-5-saved.png")

        val rows = saved()
        assertEquals(mapOf("level" to "5", "incline" to "2"), rows.associate { it.metricKey to it.valueText })
        assertTrue(rows.all { it.equipmentKey == "ELLIPTICAL" && it.stageIndex == 2 })
        RoutiveSessionStore(context).let { s -> if (s.active()?.over == false) s.endEarly() }
    }
}
