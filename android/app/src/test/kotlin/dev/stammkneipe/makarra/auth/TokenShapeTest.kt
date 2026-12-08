package dev.stammkneipe.makarra.auth

import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** #153 acceptance: `ft_`, `stk_v1_`, and rejected shapes, against `src/auth.ts` and `talosKeySchema`. */
class TokenShapeTest {
    private val ft = "ft_" + "aZ09_-".repeat(7) + "x"
    private val stk = "stk_v1_" + "4Fq9".repeat(11) + "_" + "Zk2m".repeat(11)

    @Test
    fun acceptsAnFtTokenAndTrimsIt() {
        assertEquals(43, ft.length - 3)
        assertEquals(ft, TokenShape.accept("  $ft\n"))
    }

    @Test
    fun acceptsATalosKey() {
        assertEquals(stk, TokenShape.accept(stk))
        assertEquals(stk, TokenShape.talosKey(" $stk "))
    }

    @Test
    fun talosKeyLengthsFollowTheSchema() {
        val shortest = "stk_v1_" + "a".repeat(40) + "_" + "b".repeat(40)
        val longest = "stk_v1_" + "a".repeat(80) + "_" + "b".repeat(50)
        assertEquals(shortest, TokenShape.accept(shortest))
        assertEquals(longest, TokenShape.accept(longest))
        assertNull(TokenShape.accept("stk_v1_" + "a".repeat(39) + "_" + "b".repeat(40)))
        assertNull(TokenShape.accept("stk_v1_" + "a".repeat(40) + "_" + "b".repeat(51)))
    }

    @Test
    fun rejectsWrongLengthsPrefixesAndAlphabets() {
        assertNull(TokenShape.accept(ft.dropLast(1)))
        assertNull(TokenShape.accept(ft + "a"))
        assertNull(TokenShape.accept("ft_" + "a".repeat(42) + "+"))
        assertNull(TokenShape.accept("stk_v1_" + "a".repeat(60)))
        // 0, O, I, and l are not Base58.
        assertNull(TokenShape.accept("stk_v1_" + "0".repeat(44) + "_" + "b".repeat(44)))
        assertNull(TokenShape.accept("Bearer $ft"))
        assertNull(TokenShape.accept(""))
        assertNull(TokenShape.accept("hello"))
    }

    @Test
    fun theHandoffOnlyTakesATalosKey() {
        assertNull(TokenShape.talosKey(ft))
    }

    @Test
    fun deviceNameIsTheModelCutTo80AndNeverEmpty() {
        assertEquals("Pixel 9", deviceName(" Pixel 9 "))
        assertEquals(80, deviceName("x".repeat(200)).length)
        assertEquals("Android", deviceName(""))
        assertEquals("Android", deviceName(null))
    }
}
