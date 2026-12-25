package com.clipverse.app.feature.photofx

import com.clipverse.app.feature.style.StylePhoto
import com.clipverse.app.feature.style.StyleTune
import com.clipverse.app.feature.wish.WishTime

/*
 * Photo effects (5.4.0): one to eight photos become a moving video with music. White frames that fly, turn and open, hearts and roses,
 * a wall of pictures, flowers. Drawn and written on the phone with the same tools as the Wish and Style videos.
 */

/**
 * One way to get from one photo to the next. Every move begins and ends with a photo that fills the picture, so they fit together in any order.
 * [beats] = how long it takes, in beats of the music.
 */
enum class Move(val beats: Float) { PILE(5f), NEST(3f), SPLIT(4f), DOOR(3f), FLIP(3f), WHIP(3f), RING(5f), STRIPS(3f), GRID(5f), FAN(5f), CROSS(5f), STILL(3f) }

enum class PhotoFxKind(val label: String, val sub: String, val tune: StyleTune, internal val moves: List<Move>) {
    FRAMES("Frame Dance", "White frames fly, turn and open", StyleTune.HYPE, listOf(Move.PILE, Move.DOOR, Move.SPLIT, Move.FLIP, Move.NEST, Move.WHIP)),
    ROSES("Roses & Hearts", "Glowing hearts and red roses", StyleTune.ROMANCE, listOf(Move.NEST, Move.RING, Move.FLIP, Move.DOOR, Move.STILL, Move.PILE)),
    HEARTS("Heart Cascade", "Your photos fan out under hearts", StyleTune.ROMANCE, listOf(Move.FAN, Move.DOOR, Move.CROSS, Move.NEST, Move.FLIP)),
    WALL("Photo Wall", "Many small pictures, one big one", StyleTune.HYPE, listOf(Move.GRID, Move.STRIPS, Move.RING, Move.WHIP, Move.SPLIT)),
    GARDEN("Flower Garden", "Flowers bloom around your photo", StyleTune.COZY, listOf(Move.STRIPS, Move.STILL, Move.FAN, Move.STILL, Move.NEST, Move.DOOR))
}

data class PhotoFxInput(val kind: PhotoFxKind, val photos: List<StylePhoto>, val mark: Boolean = true)

/** What happens when; every move begins on a beat. */
class PhotoFxPlan(inp: PhotoFxInput) {
    /** from photo [from] to photo [to]; [n] = number of the move */
    class Step(val move: Move, val n: Int, val from: Int, val to: Int, val at: Float, val len: Float)
    val steps: List<Step>
    /** the end card (only with the ClipVerse mark), or the end of the video */
    val end: Float
    val total: Float
    init {
        val list = ArrayList<Step>(); var b = 0f; val n = inp.photos.size.coerceAtLeast(1); val k = inp.kind.moves
        fun add(m: Move, from: Int, to: Int) { list += Step(m, list.size, from, to, WishTime.beat(b), WishTime.beat(m.beats)); b += m.beats }
        // every photo is seen, few photos are seen from more sides
        val count = maxOf(n, if (n == 1) 4 else 5).coerceAtMost(9)
        for (i in 0 until count) add(k[i % k.size], (i + n - 1) % n, i % n)
        // the last photo stays for a moment
        add(Move.STILL, (count - 1) % n, (count - 1) % n)
        steps = list; end = WishTime.beat(b); total = if (inp.mark) end + WishTime.beat(3f) else end
    }
    fun at(t: Float): Int = steps.indexOfLast { t >= it.at }.coerceAtLeast(0)
}
