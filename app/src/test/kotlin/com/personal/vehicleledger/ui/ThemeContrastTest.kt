package com.personal.vehicleledger.ui

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import com.personal.vehicleledger.ui.theme.DarkColors
import com.personal.vehicleledger.ui.theme.DarkLedgerColors
import com.personal.vehicleledger.ui.theme.LedgerColors
import com.personal.vehicleledger.ui.theme.LightColors
import com.personal.vehicleledger.ui.theme.LightLedgerColors
import org.junit.Assert.assertTrue
import org.junit.Test

/** WCAG 2.1 AA: 4.5:1 for text, 3:1 for the outline that identifies a control. */
class ThemeContrastTest {
    @Test
    fun `light theme is readable`() = assertReadable(LightColors, LightLedgerColors)

    @Test
    fun `dark theme is readable`() = assertReadable(DarkColors, DarkLedgerColors)

    private fun assertReadable(scheme: ColorScheme, ledger: LedgerColors) {
        with(ledger) {
            mapOf(
                "odometer" to odometer, "economy" to economy, "fuel" to fuel,
                "expense" to expense, "neutral" to neutral, "danger" to danger,
            ).forEach { (name, tone) -> assertContrast("$name tone", tone.content, tone.container, TEXT) }
        }
        assertContrast("button label", scheme.onSecondary, scheme.secondary, TEXT)
        assertContrast("destructive button label", scheme.onError, scheme.error, TEXT)
        listOf("card" to scheme.surface, "background" to scheme.background).forEach { (name, surface) ->
            assertContrast("text on $name", scheme.onSurface, surface, TEXT)
            assertContrast("muted text on $name", scheme.onSurfaceVariant, surface, TEXT)
            assertContrast("accent text on $name", scheme.secondary, surface, TEXT)
            assertContrast("error text on $name", scheme.error, surface, TEXT)
            assertContrast("outline on $name", scheme.outline, surface, CONTROL)
        }
    }

    private fun assertContrast(what: String, foreground: Color, background: Color, minimum: Float) {
        val (lighter, darker) = listOf(foreground.luminance(), background.luminance()).sortedDescending()
        val ratio = (lighter + 0.05f) / (darker + 0.05f)
        assertTrue("$what has contrast $ratio, needs $minimum", ratio >= minimum)
    }

    private companion object {
        const val TEXT = 4.5f
        const val CONTROL = 3f
    }
}
