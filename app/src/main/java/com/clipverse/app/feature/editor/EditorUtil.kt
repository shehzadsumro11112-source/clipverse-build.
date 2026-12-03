package com.clipverse.app.feature.editor

/** Source position (ms) of a position in the FINAL video. */
internal fun sourceAt(p: EditProject, outMs: Long): Long {
    var rest = (outMs * p.speed).toLong()
    for (s in p.segments) {
        if (rest <= s.length) return s.startMs + rest
        rest -= s.length
    }
    return p.segments.last().endMs
}
