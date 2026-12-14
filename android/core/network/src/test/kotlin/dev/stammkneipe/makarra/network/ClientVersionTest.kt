package dev.stammkneipe.makarra.network

import kotlin.test.Test
import kotlin.test.assertEquals

class ClientVersionTest {
    @Test
    fun phoneHeaderNamesThePlatformVersionAndBuild() {
        assertEquals("android/1.2.3 (45)", ClientVersion.phone("1.2.3", "45").header)
    }

    @Test
    fun anyPlatformKeepsTheOneWireFormat() {
        assertEquals("wearos/0.1.0 (1)", ClientVersion("wearos", "0.1.0", "1").header)
    }
}
