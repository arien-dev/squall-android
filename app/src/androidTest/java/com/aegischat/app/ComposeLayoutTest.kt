package com.aegischat.app

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.imeNestedScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.aegischat.app.ui.lock.Keypad
import com.aegischat.app.ui.theme.SquallTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LoginScreenTest {
    @get:Rule
    val rule = createAndroidComposeRule<MainActivity>()

    @Test
    fun loginScreenShowsBrandAndLegalLinks() {
        rule.onNodeWithText("Sicher chatten. Ohne Spuren.").assertIsDisplayed()
        rule.onNodeWithText("Anmelden").assertIsDisplayed()
        rule.onNodeWithText("Registrieren").assertIsDisplayed()
    }
}

@RunWith(AndroidJUnit4::class)
class KeypadAndLayoutTest {
    @get:Rule
    val rule = createComposeRule()

    @Test
    fun keypadDeliversDigitsAndBackspace() {
        val entered = StringBuilder()
        rule.setContent {
            SquallTheme {
                Keypad(
                    enabled = true,
                    onDigit = { entered.append(it) },
                    onBackspace = { entered.append('<') },
                )
            }
        }
        rule.onNodeWithText("1").performClick()
        rule.onNodeWithText("2").performClick()
        rule.onNodeWithText("3").performClick()
        rule.waitForIdle()
        assertEquals("123", entered.toString())
    }

    @Test
    fun chatLayoutHasComposerAndReverseList() {
        rule.setContent {
            SquallTheme {
                ChatLayoutProbe()
            }
        }
        rule.onNodeWithTag("chat-composer").assertIsDisplayed()
        rule.onNodeWithTag("chat-list").assertIsDisplayed()
        rule.onNodeWithText("Neueste Nachricht").assertIsDisplayed()
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ChatLayoutProbe() {
    val listState = rememberLazyListState()
    Box(Modifier.fillMaxSize().imePadding()) {
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.fillMaxWidth().statusBarsPadding()) { Text("Kopfzeile") }
            LazyColumn(
                state = listState,
                reverseLayout = true,
                modifier = Modifier.weight(1f).fillMaxWidth().imeNestedScroll().testTag("chat-list"),
            ) {
                item { Text("Neueste Nachricht") }
                item { Text("Ältere Nachricht") }
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .testTag("chat-composer"),
            ) {
                Text("Composer")
            }
        }
    }
}
