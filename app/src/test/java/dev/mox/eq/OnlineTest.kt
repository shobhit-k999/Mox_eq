package dev.mox.eq

import dev.mox.eq.core.Online
import org.junit.Assert.*
import org.junit.Test

class OnlineTest {
    @Test fun versionsCompareByNumber() {
        assertTrue(Online.isNewer("v1.0.1", "1.0.0"))
        assertTrue(Online.isNewer("1.10.0", "1.9.0"))
        assertFalse(Online.isNewer("v1.0", "1.0.0"))
        assertFalse(Online.isNewer("0.9.9", "1.0.0"))
    }
}
