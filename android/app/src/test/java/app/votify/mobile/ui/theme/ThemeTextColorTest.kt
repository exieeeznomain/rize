package app.votify.mobile.ui.theme

import androidx.compose.ui.graphics.Color
import app.votify.mobile.data.CustomPrefs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ThemeTextColorTest {

    @Test
    fun `parseCustomTextColor parses 6 and 8 digit hex strings and rejects invalid`() {
        assertNull(parseCustomTextColor(""))
        assertNull(parseCustomTextColor("   "))
        assertNull(parseCustomTextColor("#12345"))
        assertNull(parseCustomTextColor("#GGGGGG"))

        assertEquals(Color(0xFFFF8800), parseCustomTextColor("#FF8800"))
        assertEquals(Color(0xFF00FF88), parseCustomTextColor("00ff88"))
        assertEquals(Color(0x80FFFFFF.toInt()), parseCustomTextColor("#80FFFFFF"))
    }

    @Test
    fun `custom prefs defaults to empty textColorHex`() {
        assertEquals("", CustomPrefs().textColorHex)
    }
}
