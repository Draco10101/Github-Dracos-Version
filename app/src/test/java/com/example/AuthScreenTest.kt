package com.example

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.example.ui.auth.LoginScreenContent
import com.example.ui.theme.CyberLabTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AuthScreenTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun `login screen displays Google Sign-In button and invokes callback on click`() {
        var googleClicks = 0
        var passkeyClicks = 0

        composeRule.setContent {
            CyberLabTheme(themePreference = "CYBER_DARK") {
                LoginScreenContent(
                    isLoading = false,
                    isCheckingAutoSignIn = false,
                    errorMessage = null,
                    onDismissError = {},
                    onGoogleSignInClick = { googleClicks++ },
                    onPasskeySignInClick = { passkeyClicks++ }
                )
            }
        }

        composeRule.onNodeWithTag("login_screen").assertIsDisplayed()
        composeRule.onNodeWithTag("google_sign_in_button")
            .performScrollTo()
            .assertIsDisplayed()
            .assertIsEnabled()
            .assertTextContains("Sign in with Google")
            .performClick()

        composeRule.onNodeWithTag("passkey_sign_in_button")
            .performScrollTo()
            .assertIsDisplayed()
            .assertIsEnabled()
            .performClick()

        assertEquals(1, googleClicks)
        assertEquals(1, passkeyClicks)
    }

    @Test
    fun `login screen shows loading state and disables actions while signing in`() {
        composeRule.setContent {
            CyberLabTheme(themePreference = "CYBER_DARK") {
                LoginScreenContent(
                    isLoading = true,
                    isCheckingAutoSignIn = false,
                    errorMessage = null,
                    onDismissError = {},
                    onGoogleSignInClick = {},
                    onPasskeySignInClick = {}
                )
            }
        }

        composeRule.onNodeWithTag("google_sign_in_button")
            .performScrollTo()
            .assertIsNotEnabled()
            .assertTextContains("Signing in with Google…")
        composeRule.onNodeWithTag("passkey_sign_in_button")
            .performScrollTo()
            .assertIsNotEnabled()
    }

    @Test
    fun `login screen shows dismissible error banner when authentication fails`() {
        var dismissed = false

        composeRule.setContent {
            CyberLabTheme(themePreference = "CYBER_DARK") {
                LoginScreenContent(
                    isLoading = false,
                    isCheckingAutoSignIn = false,
                    errorMessage = "Authentication failed: check network",
                    onDismissError = { dismissed = true },
                    onGoogleSignInClick = {},
                    onPasskeySignInClick = {}
                )
            }
        }

        composeRule.onNodeWithTag("auth_error_banner")
            .performScrollTo()
            .assertIsDisplayed()
        composeRule.onNodeWithText("Authentication failed: check network").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Dismiss").performClick()

        assertEquals(true, dismissed)
    }
}
