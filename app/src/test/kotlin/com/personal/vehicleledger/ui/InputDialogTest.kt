package com.personal.vehicleledger.ui

import android.view.View
import android.view.WindowManager
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.personal.vehicleledger.ui.components.InputDialog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w400dp-h800dp-mdpi")
class InputDialogTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun `buttons of a tall dialog stay above the keyboard and the rest scrolls`() {
        showDialog(contentHeight = 900)
        openKeyboard()
        assertButtonsAreAboveKeyboard()
        compose.onNodeWithText("Last").performScrollTo().assertIsDisplayed()
        assertButtonsAreAboveKeyboard()
    }

    @Test
    fun `buttons of a dialog that reaches just behind the keyboard move above it`() {
        showDialog(contentHeight = 300)
        openKeyboard()
        assertButtonsAreAboveKeyboard()
    }

    /** A window that fits its content moves when the content makes room, so the keyboard could keep covering it. */
    @Test
    fun `the window keeps its size when the keyboard opens`() {
        showDialog(contentHeight = 300)
        fun windowHeight() = ShadowDialog.getLatestDialog().window!!.attributes.height
        assertEquals(WindowManager.LayoutParams.MATCH_PARENT, windowHeight())
        openKeyboard()
        assertEquals(WindowManager.LayoutParams.MATCH_PARENT, windowHeight())
    }

    @Test
    @Config(qualifiers = "w800dp-h400dp-land-mdpi")
    fun `a sideways phone has room for a whole field and every button can be scrolled to`() {
        showDialog(contentHeight = 300)
        openKeyboard(windowHeight = 400, keyboardHeight = 240)
        for (label in listOf("First", "Last", "Save", "Cancel")) {
            val bounds = compose.onNodeWithText(label).performScrollTo().assertIsDisplayed().getUnclippedBoundsInRoot()
            assertTrue("$label is at $bounds", bounds.top >= 0.dp && bounds.bottom <= 160.dp)
        }
        val visible = compose.onNodeWithTag("content").performScrollTo().fetchSemanticsNode().boundsInRoot.height
        assertTrue("$visible of the form shows", visible >= 100)
    }

    /** Android 15 gives a dialog less height than the screen: the system bars are left out. */
    @Test
    fun `buttons stay above the keyboard when the window is shorter than the screen`() {
        showDialog(contentHeight = 900)
        val windowHeight = SCREEN_HEIGHT - 48
        openKeyboard(windowHeight)
        assertButtonsAreAboveKeyboard(windowHeight)
    }

    @Test
    fun `only a tap outside the dialog dismisses it`() {
        var dismissals = 0
        showDialog(contentHeight = 300) { dismissals++ }
        compose.onNodeWithText("First").performTouchInput { click() }
        assertEquals(0, dismissals)
        compose.onNode(isDialog()).performTouchInput { click(Offset(width / 2f, 5f)) }
        assertEquals(1, dismissals)
    }

    /** Shown with plain content: Compose never goes idle in Robolectric while a dialog has a text field. */
    private fun showDialog(contentHeight: Int, onDismiss: () -> Unit = {}) = compose.setContent {
        InputDialog(title = "Tank", onDismissRequest = onDismiss, confirmButton = { Text("Save") }, dismissButton = { Text("Cancel") }) {
            Text("First")
            Box(Modifier.testTag("content").fillMaxWidth().height(contentHeight.dp))
            Text("Last")
        }
    }

    private fun openKeyboard(windowHeight: Int = SCREEN_HEIGHT, keyboardHeight: Int = KEYBOARD_HEIGHT) {
        compose.runOnUiThread {
            val insets = WindowInsetsCompat.Builder()
                .setInsets(WindowInsetsCompat.Type.ime(), Insets.of(0, 0, 0, keyboardHeight))
                .setVisible(WindowInsetsCompat.Type.ime(), true)
                .build()
            val decor = ShadowDialog.getLatestDialog().window!!.decorView
            ViewCompat.dispatchApplyWindowInsets(decor, insets)
            decor.measure(exactly(decor.width), exactly(windowHeight))
            decor.layout(0, 0, decor.width, windowHeight)
        }
        compose.waitForIdle()
    }

    private fun exactly(size: Int) = View.MeasureSpec.makeMeasureSpec(size, View.MeasureSpec.EXACTLY)

    private fun assertButtonsAreAboveKeyboard(windowHeight: Int = SCREEN_HEIGHT) {
        for (label in listOf("Save", "Cancel")) {
            val bottom = compose.onNodeWithText(label).assertIsDisplayed().getUnclippedBoundsInRoot().bottom
            assertTrue("$label ends at $bottom", bottom <= (windowHeight - KEYBOARD_HEIGHT).dp)
        }
    }

    private companion object {
        const val SCREEN_HEIGHT = 800
        const val KEYBOARD_HEIGHT = 300
    }
}
