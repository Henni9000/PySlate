package de.henni9000

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import de.henni9000.model.IdeSettings
import de.henni9000.ui.screens.SettingsScreen
import de.henni9000.ui.theme.PySlateTheme
import de.henni9000.update.AppVersion
import de.henni9000.update.UpdateCheckResult
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SettingsUpdateWarningTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun `custom update repository shows warning banner and reset restores default`() {
        var currentSettings by mutableStateOf(IdeSettings(updateRepoSlug = "someone/forked-pyslate"))

        composeRule.setContent {
            PySlateTheme {
                SettingsScreen(
                    settings = currentSettings,
                    gitToken = "",
                    currentVersion = AppVersion(0, 8, 0, epoch = "a"),
                    updateState = UpdateCheckResult.Idle,
                    onUpdateSettings = { transform -> currentSettings = transform(currentSettings) },
                    onUpdateGitToken = {},
                    onResetToolbarKeys = {},
                    onCheckUpdates = {},
                    onOpenUpdateUrl = {},
                    onClose = {}
                )
            }
        }

        // Switch to Updates tab
        composeRule.onNodeWithText("Updates").performClick()
        composeRule.waitForIdle()

        // Scroll to the Release Source & Behavior section inside the vertical Updates LazyColumn
        composeRule.onNode(
            androidx.compose.ui.test.SemanticsMatcher.keyIsDefined(
                androidx.compose.ui.semantics.SemanticsProperties.VerticalScrollAxisRange
            )
        ).performScrollToNode(androidx.compose.ui.test.hasTestTag("custom_update_repo_warning"))

        // Custom repo warning & reset button should appear
        composeRule.onNodeWithTag("custom_update_repo_warning").assertIsDisplayed()
        composeRule.onNodeWithTag("reset_update_repo_button").performScrollTo().assertIsDisplayed().performClick()
        composeRule.waitForIdle()

        assertEquals("Henni9000/PySlate", currentSettings.updateRepoSlug)
        composeRule.onNodeWithTag("custom_update_repo_warning").assertDoesNotExist()
    }
}
