package com.personal.vehicleledger.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import com.personal.vehicleledger.ui.components.NumberField
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class NumberFieldTest {
    @get:Rule
    val compose = createComposeRule()

    private var price by mutableStateOf("3")
    private var other by mutableStateOf("7")

    /** A tester typed 3.2 into a price that was filled in as 3 and saved 33.2. */
    @Test
    fun `typing replaces a number the app filled in, then edits as usual`() {
        show(suggested = "3")
        compose.onNodeWithText("Price").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Price").performTextInput("3.2")
        assertEquals("3.2", price)

        // Back in the field, the number is the person's own and stays.
        compose.onNodeWithText("Other").performClick()
        compose.onNodeWithText("Price").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Price").performTextInput("5")
        assertEquals(4, price.length)
        assertEquals("7", other)
    }

    @Test
    fun `typing adds to a number the person typed`() {
        show(suggested = null)
        compose.onNodeWithText("Price").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Price").performTextInput("5")
        assertEquals(2, price.length)
    }

    @Test
    fun `a number changed from outside is shown and used`() {
        show(suggested = "4.5")
        compose.runOnIdle { price = "4.5" }
        compose.onNodeWithText("4.5").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Price").performTextInput("6")
        assertEquals("6", price)
    }

    private fun show(suggested: String?) = compose.setContent {
        Column {
            NumberField(price, { price = it }, label = "Price", isSuggestion = price == suggested)
            NumberField(other, { other = it }, label = "Other")
        }
    }
}
