package dev.stammkneipe.makarra.ui.tracking

import org.junit.Test
import java.util.Locale
import kotlin.test.assertEquals

/** Display decimals follow the app/user locale; machine JSON stays on Locale.ROOT elsewhere. */
class TrackingFormatTest {
    @Test
    fun oneDecimalFollowsTheLocaleDecimalSeparator() {
        val previous = Locale.getDefault()
        try {
            Locale.setDefault(Locale.GERMANY)
            assertEquals("72,6", oneDecimal(72.6))
            assertEquals("+0,4", signedOneDecimal(0.4))
            assertEquals("-1,3", signedOneDecimal(-1.3))
        } finally {
            Locale.setDefault(previous)
        }
    }
}
