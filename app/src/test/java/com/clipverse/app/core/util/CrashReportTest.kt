package com.clipverse.app.core.util

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.TimeoutException

/** Only Android's late clean-up is let go; every real crash is still one. */
class CrashReportTest {
    @Test fun aLateCleanUpIsNoCrash() {
        val late = TimeoutException("android.media.MediaMetadataRetriever.finalize() timed out after 10 seconds")
        assertTrue(CrashReport.onlyLate("FinalizerWatchdogDaemon", late)); assertFalse("the app's own time limits", CrashReport.onlyLate("main", late)); assertFalse(CrashReport.onlyLate("FinalizerWatchdogDaemon", IllegalStateException("x"))); assertFalse(CrashReport.onlyLate("main", NullPointerException()))
    }
}
