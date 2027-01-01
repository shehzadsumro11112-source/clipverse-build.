package com.clipverse.app.core.util

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Collections

class WatchClockTest {
    @Test fun aViewIsSentOnceWithTheTimeThatWasWatched() = runBlocking {
        val sent = Collections.synchronizedList(mutableListOf<Pair<String, Long>>())
        val c = WatchClock(CoroutineScope(Dispatchers.Default), watch = 300) { id, ms -> sent += id to ms }
        c.begin("a"); delay(100); c.begin("a"); c.begin("b"); delay(900)                 // "a" was swiped away, "b" was watched
        assertEquals(listOf("a", "b"), sent.map { it.first })
        assertTrue("$sent", sent[0].second < 300 && sent[1].second >= 300)
        c.begin("b"); delay(700); assertEquals(3, sent.size)
    }
}
