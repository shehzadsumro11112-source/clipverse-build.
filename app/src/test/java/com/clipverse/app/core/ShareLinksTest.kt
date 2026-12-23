package com.clipverse.app.core

import com.clipverse.app.core.push.PendingOpen
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ShareLinksTest {
    @Test fun videoAndProfileLinksOpenInTheApp() {
        PendingOpen.videoId.value = null; PendingOpen.userId.value = null
        PendingOpen.fromLink("v.clipverse.click", listOf("s", "AbC123xyz"))
        assertEquals("AbC123xyz", PendingOpen.videoId.value)
        PendingOpen.fromLink("v.clipverse.click", listOf("u", "uid_12345", "ali-khan"))
        assertEquals("uid_12345", PendingOpen.userId.value)
    }

    @Test fun otherSitesAndBadIdsAreIgnored() {
        PendingOpen.videoId.value = null
        PendingOpen.fromLink("evil.com", listOf("s", "AbC123xyz"))
        PendingOpen.fromLink("v.clipverse.click", listOf("s", "../x"))
        PendingOpen.fromLink("v.clipverse.click", listOf("s"))
        assertNull(PendingOpen.videoId.value)
    }

    @Test fun shareLinksUseTheSharePage() {
        assertEquals("https://v.clipverse.click/u/abc1/ali", com.clipverse.app.core.util.ShareLinks.user("abc1", "ali"))
    }
}
