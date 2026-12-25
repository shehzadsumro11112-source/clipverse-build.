package com.clipverse.app.feature.play

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Only the person who is meant stays in the mask. */
class MaskTest {
    private val w = 256; private val h = 256
    private fun mask(vararg boxes: IntArray): ByteArray { val d = ByteArray(w * h); for (b in boxes) for (y in b[1] until b[3]) for (x in b[0] until b[2]) d[y * w + x] = 230.toByte(); return d }
    private fun ByteArray.at(x: Int, y: Int) = this[y * w + x].toInt() and 255

    @Test fun farPiecesGo() {
        val d = mask(intArrayOf(80, 100, 180, 256), intArrayOf(10, 10, 40, 40)); for (y in 8 until 42) { d[y * w + 8] = 60; d[y * w + 41] = 60 }
        MaskTidy().clean(d, w, h); assertEquals("a picture on the wall", 0, d.at(25, 25)); assertEquals("its soft edge", 0, d.at(8, 25)); assertEquals(230, d.at(120, 200)); assertEquals(230, d.at(81, 101))
    }
    @Test fun handsAndFamilyStay() {
        val hand = mask(intArrayOf(80, 100, 180, 256), intArrayOf(190, 60, 206, 80)); MaskTidy().clean(hand, w, h); assertEquals("not so near", 0, hand.at(198, 70))
        val near = mask(intArrayOf(80, 100, 180, 256), intArrayOf(190, 110, 206, 130)); MaskTidy().clean(near, w, h); assertEquals("a waving hand", 230, near.at(198, 120))
        val two = mask(intArrayOf(20, 100, 100, 256), intArrayOf(160, 140, 230, 256)); MaskTidy().clean(two, w, h); assertEquals("the second person", 230, two.at(200, 200)); assertEquals(230, two.at(50, 200))
    }
    @Test fun itIsQuickAndCanBeUsedAgain() {
        val t = MaskTidy(); val one = mask(intArrayOf(60, 80, 200, 256)); repeat(30) { t.clean(one.copyOf(), w, h) }; val n = System.nanoTime(); repeat(100) { t.clean(mask(intArrayOf(60, 80, 200, 256), intArrayOf(2, 2, 20, 20)).also { d -> d[3 * w + 3] = 0 }, w, h) }
        val ms = (System.nanoTime() - n) / 1e8; println("SHOT mask: $ms ms"); assertTrue("$ms ms", ms < 12); val d = mask(intArrayOf(60, 80, 200, 256), intArrayOf(2, 2, 20, 20)); t.clean(d, w, h); assertEquals(0, d.at(10, 10)); assertEquals(230, d.at(100, 100))
        t.clean(ByteArray(w * h), w, h); t.clean(ByteArray(160 * 160) { 255.toByte() }, 160, 160)
    }
}
