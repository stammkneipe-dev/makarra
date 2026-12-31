package dev.stammkneipe.makarra

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.Density
import androidx.test.platform.app.InstrumentationRegistry
import dev.stammkneipe.makarra.model.BikeSession
import dev.stammkneipe.makarra.model.CalendarDate
import dev.stammkneipe.makarra.model.MakarraApi
import dev.stammkneipe.makarra.model.Session
import dev.stammkneipe.makarra.model.StravaExportRecord
import dev.stammkneipe.makarra.model.StravaPreview
import dev.stammkneipe.makarra.model.StravaPreviewRequest
import dev.stammkneipe.makarra.model.StravaPreviewStatus
import dev.stammkneipe.makarra.ui.Dash
import dev.stammkneipe.makarra.ui.MakarraTheme
import dev.stammkneipe.makarra.ui.settings.DeleteAccountDialog
import dev.stammkneipe.makarra.ui.tracking.StravaExportDialog
import dev.stammkneipe.makarra.ui.tracking.StravaExportHandle
import org.junit.Rule
import org.junit.Test
import java.lang.reflect.Proxy
import kotlin.test.assertEquals

class SettingsDialogsDeviceTest {
    @get:Rule
    val compose = createComposeRule()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    private fun text(id: Int) = compose.onNodeWithText(context.getString(id))

    private fun largeText(content: @Composable () -> Unit) {
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, 1.6f)) {
                MakarraTheme(content = content)
            }
        }
    }

    @Test
    fun deletionRequiresNonblankInputAndPassesTheTypedValueOnlyOnConfirmation() {
        val submitted = mutableListOf<String>()
        largeText { DeleteAccountDialog(onConfirm = { submitted += it }, onCancel = {}) }

        val confirm = text(R.string.settings_delete_confirm)
        confirm.assertIsNotEnabled()
        val field = compose.onNode(hasSetTextAction())
        field.performScrollTo().performTextReplacement("   ")
        confirm.assertIsNotEnabled()
        field.performTextReplacement("demo@example.invalid")
        assertEquals(emptyList(), submitted)
        confirm.performClick()
        assertEquals(listOf("demo@example.invalid"), submitted)
    }

    @Test
    fun largeTextKeepsVisibilityAndPreviewIssuesReachableWithoutPublishing() {
        val requests = mutableListOf<StravaPreviewRequest>()
        val api =
            object : MakarraApi by rejectRequests() {
                override suspend fun stravaExportRecord(sessionId: String): StravaExportRecord? = null

                override suspend fun stravaPreview(request: StravaPreviewRequest): StravaPreview {
                    requests += request
                    return StravaPreview(StravaPreviewStatus.Incomplete, missing = listOf("Startzeit fehlt"))
                }
            }
        val stamp = "2026-12-08T10:00:00Z"
        val session =
            Session.Bike(
                BikeSession(
                    id = "demo-ride",
                    performedOn = CalendarDate("2026-12-08"),
                    durationMin = 45,
                    notes = null,
                    createdAt = stamp,
                    updatedAt = stamp,
                ),
            )
        largeText { StravaExportDialog(session, StravaExportHandle(api)) {} }

        val warning = text(R.string.strava_visibility_hint)
        warning.performScrollTo().assertIsDisplayed()
        text(R.string.strava_visibility_default).assertIsSelected()
        text(R.string.strava_visibility_only_me)
            .performScrollTo()
            .assertHeightIsAtLeast(Dash.touchTarget)
            .performClick()
        text(R.string.strava_visibility_only_me).assertIsSelected()
        warning.assertDoesNotExist()
        text(R.string.strava_send_now).assertDoesNotExist()
        text(R.string.strava_preview).performClick()
        compose.onNodeWithText("Startzeit fehlt").assertIsDisplayed()
        text(R.string.strava_send_now).assertDoesNotExist()
        assertEquals("demo-ride", requests.single().sessionId)
        assertEquals(45 * 60, requests.single().elapsedS)
    }

    private fun rejectRequests(): MakarraApi {
        val type = MakarraApi::class.java
        val proxy =
            Proxy.newProxyInstance(type.classLoader, arrayOf(type)) { _, method, _ ->
                throw AssertionError("Unexpected call: ${method.name}")
            }
        return requireNotNull(type.cast(proxy))
    }
}
