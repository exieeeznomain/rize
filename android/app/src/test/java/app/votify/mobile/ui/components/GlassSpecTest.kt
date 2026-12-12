package app.votify.mobile.ui.components

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GlassSpecTest {

    @Test
    fun `glass types produce distinct tint, blur, noise, and border characteristics`() {
        val types = listOf("balance", "frosted", "vivid", "clear")
        val specs = types.map { GlassSpec(enabled = true, alphaFraction = 0.6f, blurDp = 20, glassType = it) }

        val tintAlphas = specs.map { it.tintAlpha }.distinct()
        val blurs = specs.map { it.effectiveBlurDp }
        val noises = specs.map { it.noiseFactor }.distinct()
        val borders = specs.map { it.borderAlpha }.distinct()

        assertEquals(4, tintAlphas.size)
        assertEquals(4, noises.size)
        assertEquals(4, borders.size)
        // Frosted should have strongest blur & grain; Clear lightest tint & subtle blur
        assertTrue(blurs[1] > blurs[0]) // frosted > balance
        assertTrue(blurs[0] > blurs[3]) // balance > clear
        assertTrue(specs[1].tintAlpha > specs[0].tintAlpha) // frosted denser than balance
        assertTrue(specs[3].tintAlpha < specs[0].tintAlpha) // clear cleaner than balance
        assertTrue(specs[2].tintAlpha < specs[1].tintAlpha) // vivid more translucent than frosted

        val base = Color(0xFF121212)
        val frostedTint = specs[1].resolveTintColor(base, isDark = true)
        val vividTint = specs[2].resolveTintColor(base, isDark = true)
        val clearTint = specs[3].resolveTintColor(base, isDark = true)
        assertNotEquals(base, frostedTint)
        assertNotEquals(frostedTint, vividTint)
        assertNotEquals(vividTint, clearTint)
    }

    @Test
    fun `blur slider scales smoothly across 0 to 60 dp without 18-24 lock`() {
        val zero = GlassSpec(enabled = true, alphaFraction = 0.6f, blurDp = 0, glassType = "frosted")
        assertEquals(0, zero.effectiveBlurDp)

        val low = GlassSpec(enabled = true, alphaFraction = 0.6f, blurDp = 6, glassType = "balance")
        val mid = GlassSpec(enabled = true, alphaFraction = 0.6f, blurDp = 20, glassType = "balance")
        val high = GlassSpec(enabled = true, alphaFraction = 0.6f, blurDp = 50, glassType = "balance")
        assertEquals(6, low.effectiveBlurDp)
        assertEquals(20, mid.effectiveBlurDp)
        assertEquals(50, high.effectiveBlurDp)

        val highFrosted = GlassSpec(enabled = true, alphaFraction = 0.6f, blurDp = 50, glassType = "frosted")
        assertTrue(highFrosted.effectiveBlurDp > 24)
    }

    @Test
    fun `disabled glass turns opaque and disables blur`() {
        val disabled = GlassSpec(enabled = false, alphaFraction = 0f, blurDp = 30, glassType = "frosted")
        assertEquals(0, disabled.effectiveBlurDp)
        assertEquals(1f, disabled.tintAlpha, 0.001f)
        assertEquals(0f, disabled.noiseFactor, 0.001f)
    }
}
