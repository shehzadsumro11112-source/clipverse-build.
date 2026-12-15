package com.clipverse.app.studio

import org.json.JSONArray
import org.json.JSONObject

/** A project as JSON text. No Android classes besides org.json, so it is tested on a PC. */
object ProjectJson {
    fun encode(project: Project): String {
        val root = JSONObject()
        val assets = JSONArray()
        for (a in project.assets) {
            val o = JSONObject()
            o.put("id", a.id)
            o.put("name", a.name)
            o.put("type", a.type)
            o.put("duration", a.duration.toDouble())
            o.put("scene", a.scene)
            o.put("uri", a.uri ?: "")
            o.put("audio", a.hasAudio)
            o.put("proxy", a.proxy ?: "")
            if (a.sequence != 0) o.put("sequence", a.sequence)
            assets.put(o)
        }
        root.put("assets", assets)
        val clips = JSONArray()
        for (c in project.clips) clips.put(clipJson(c))
        root.put("clips", clips)
        root.put("tracks", TRACKS)
        root.put("volume", floats(project.trackVolume.toList()))
        root.put("pan", floats(project.trackPan.toList()))
        root.put("muted", flags(project.trackMuted))
        root.put("hidden", flags(project.hidden))
        root.put("locked", flags(project.locked))
        root.put("present", flags(project.present))
        root.put("markers", floats(project.markers))
        root.put("master", project.master.toDouble())
        root.put("in", project.inPoint.toDouble())
        root.put("out", project.outPoint.toDouble())
        root.put("aspect", project.aspect.toDouble())
        root.put("useProxy", project.useProxy)
        root.put("fps", project.fps)
        val notes = JSONArray()
        for ((time, text) in project.markerNotes) {
            val o = JSONObject()
            o.put("t", time.toDouble())
            o.put("text", text)
            notes.put(o)
        }
        root.put("notes", notes)
        // the other timelines of the project; the open one is the main content above
        root.put("current", project.current)
        val list = JSONArray()
        for (q in project.sequences) {
            val o = JSONObject()
            o.put("id", q.id)
            o.put("name", q.name)
            if (q.id != project.current) {
                val qc = JSONArray()
                for (c in q.clips) qc.put(clipJson(c))
                o.put("clips", qc)
                o.put("volume", floats(q.trackVolume.toList()))
                o.put("pan", floats(q.trackPan.toList()))
                o.put("muted", flags(q.trackMuted))
                o.put("hidden", flags(q.hidden))
                o.put("locked", flags(q.locked))
                o.put("present", flags(q.present))
                o.put("markers", floats(q.markers))
                o.put("master", q.master.toDouble())
                o.put("in", q.inPoint.toDouble())
                o.put("out", q.outPoint.toDouble())
                o.put("playhead", q.playhead.toDouble())
                val qn = JSONArray()
                for ((time, text) in q.markerNotes) {
                    val n = JSONObject()
                    n.put("t", time.toDouble())
                    n.put("text", text)
                    qn.put(n)
                }
                o.put("notes", qn)
            }
            list.put(o)
        }
        root.put("sequences", list)
        return root.toString()
    }

    private fun sequenceFrom(o: JSONObject): Sequence {
        val q = Sequence(o.getInt("id"), o.getString("name"))
        val qc = o.optJSONArray("clips") ?: return q
        for (i in 0 until qc.length()) {
            val clip = clipFrom(qc.getJSONObject(i))
            if (clip.track in 0 until TRACKS) q.clips.add(clip)
        }
        fun fl(name: String, into: FloatArray) {
            val a = o.optJSONArray(name) ?: return
            for (i in 0 until Math.min(into.size, a.length())) into[i] = a.getDouble(i).toFloat()
        }
        fun bo(name: String, into: BooleanArray) {
            val a = o.optJSONArray(name) ?: return
            for (i in 0 until Math.min(into.size, a.length())) into[i] = a.getBoolean(i)
        }
        fl("volume", q.trackVolume)
        fl("pan", q.trackPan)
        bo("muted", q.trackMuted)
        bo("hidden", q.hidden)
        bo("locked", q.locked)
        bo("present", q.present)
        for (i in 0 until TRACKS) if (!q.present[i]) q.locked[i] = true
        val m = o.optJSONArray("markers")
        if (m != null) for (i in 0 until m.length()) q.markers.add(m.getDouble(i).toFloat())
        q.master = o.optDouble("master", 1.0).toFloat()
        q.inPoint = o.optDouble("in", -1.0).toFloat()
        q.outPoint = o.optDouble("out", -1.0).toFloat()
        q.playhead = o.optDouble("playhead", 0.0).toFloat()
        val n = o.optJSONArray("notes")
        if (n != null) for (i in 0 until n.length()) {
            val e = n.getJSONObject(i)
            val time = e.getDouble("t").toFloat()
            val marker = q.markers.firstOrNull { Math.abs(it - time) < 0.01f }
            if (marker != null) q.markerNotes[marker] = e.getString("text")
        }
        return q
    }

    fun decode(text: String, target: Project) {
        val root = JSONObject(text)
        val project = Project()
        val assets = root.getJSONArray("assets")
        for (i in 0 until assets.length()) {
            val o = assets.getJSONObject(i)
            val a = Asset(o.getInt("id"), o.getString("name"), o.getInt("type"),
                o.getDouble("duration").toFloat(), o.getInt("scene"))
            val uri = o.getString("uri")
            a.uri = if (uri.isEmpty()) null else uri
            a.hasAudio = o.getBoolean("audio")
            a.proxy = o.optString("proxy", "").let { if (it.isEmpty()) null else it }
            a.sequence = o.optInt("sequence", 0)
            project.restoreAsset(a)
        }
        val clips = root.getJSONArray("clips")
        // older projects had fewer tracks: each track keeps its name (V1 stays V1, A2 stays A2)
        val names = oldTrackNames(if (root.has("tracks")) root.getInt("tracks") else 5)
        fun place(old: Int) = if (old in names.indices) TRACK_NAMES.indexOf(names[old]) else -1
        for (i in 0 until clips.length()) {
            val clip = clipFrom(clips.getJSONObject(i))
            val track = place(clip.track)
            if (track < 0) continue
            clip.track = track
            project.restoreClip(clip)
        }
        for (i in 0 until Math.min(AUDIO_TRACKS, root.getJSONArray("volume").length())) {
            project.trackVolume[i] = root.getJSONArray("volume").getDouble(i).toFloat()
            project.trackPan[i] = root.getJSONArray("pan").getDouble(i).toFloat()
            project.trackMuted[i] = root.getJSONArray("muted").getBoolean(i)
        }
        val present = root.optJSONArray("present")
        if (present != null) for (i in 0 until Math.min(TRACKS, present.length())) project.setPresent(i, present.getBoolean(i))
        for (i in 0 until Math.min(names.size, root.getJSONArray("hidden").length())) {
            val track = place(i)
            if (track < 0) continue
            project.hidden[track] = root.getJSONArray("hidden").getBoolean(i)
            project.locked[track] = root.getJSONArray("locked").getBoolean(i) || !project.present[track]
        }
        val markers = root.getJSONArray("markers")
        for (i in 0 until markers.length()) project.markers.add(markers.getDouble(i).toFloat())
        project.master = root.getDouble("master").toFloat()
        project.inPoint = root.getDouble("in").toFloat()
        project.outPoint = root.getDouble("out").toFloat()
        // the entries below are missing in projects saved by version 3.0
        project.aspect = root.optDouble("aspect", 16.0 / 9.0).toFloat()
        project.useProxy = root.optBoolean("useProxy", false)
        project.fps = root.optInt("fps", 30)
        val notes = root.optJSONArray("notes")
        if (notes != null) for (i in 0 until notes.length()) {
            val o = notes.getJSONObject(i)
            val time = o.getDouble("t").toFloat()
            val marker = project.markers.firstOrNull { Math.abs(it - time) < 0.01f }
            if (marker != null) project.markerNotes[marker] = o.getString("text")
        }
        // projects from before version 4.9 have one sequence
        val list = root.optJSONArray("sequences")
        if (list != null && list.length() > 0) {
            val sequences = ArrayList<Sequence>()
            for (i in 0 until list.length()) sequences.add(sequenceFrom(list.getJSONObject(i)))
            project.restoreSequences(sequences, root.optInt("current", sequences[0].id))
        }
        // only now replace the open project, so a damaged file changes nothing
        target.takeFrom(project)
    }

    private fun floats(values: List<Float>): JSONArray {
        val a = JSONArray()
        for (v in values) a.put(v.toDouble())
        return a
    }

    private fun flags(values: BooleanArray): JSONArray {
        val a = JSONArray()
        for (v in values) a.put(v)
        return a
    }

    // Every field of Clip must appear in both functions below.
    private fun clipJson(c: Clip): JSONObject {
        val o = JSONObject()
        o.put("id", c.id)
        o.put("assetId", c.assetId)
        o.put("track", c.track)
        o.put("start", c.start.toDouble())
        o.put("duration", c.duration.toDouble())
        o.put("offset", c.offset.toDouble())
        o.put("speed", c.speed.toDouble())
        o.put("filter", c.filter)
        o.put("brightness", c.brightness.toDouble())
        o.put("contrast", c.contrast.toDouble())
        o.put("saturation", c.saturation.toDouble())
        o.put("transition", c.transition)
        o.put("volume", c.volume.toDouble())
        o.put("fadeIn", c.fadeIn.toDouble())
        o.put("fadeOut", c.fadeOut.toDouble())
        o.put("muted", c.muted)
        o.put("title", c.title)
        o.put("titleStyle", c.titleStyle)
        o.put("font", c.font)
        o.put("color", c.color)
        o.put("size", c.size.toDouble())
        o.put("posX", c.posX.toDouble())
        o.put("posY", c.posY.toDouble())
        o.put("scale", c.scale.toDouble())
        o.put("x", c.x.toDouble())
        o.put("y", c.y.toDouble())
        o.put("rotation", c.rotation.toDouble())
        o.put("opacity", c.opacity.toDouble())
        o.put("cropL", c.cropL.toDouble())
        o.put("cropR", c.cropR.toDouble())
        o.put("cropT", c.cropT.toDouble())
        o.put("cropB", c.cropB.toDouble())
        o.put("border", c.border.toDouble())
        o.put("shadow", c.shadow)
        o.put("blend", c.blend)
        o.put("key", c.key)
        o.put("keyColor", c.keyColor)
        o.put("keyTolerance", c.keyTolerance.toDouble())
        o.put("keySoft", c.keySoft.toDouble())
        o.put("keySpill", c.keySpill.toDouble())
        o.put("keyInvert", c.keyInvert)
        o.put("fx", c.fx)
        o.put("fxAmount", c.fxAmount.toDouble())
        o.put("hue", c.hue.toDouble())
        o.put("red", c.red.toDouble())
        o.put("green", c.green.toDouble())
        o.put("blue", c.blue.toDouble())
        o.put("pan", c.pan.toDouble())
        o.put("bass", c.bass.toDouble())
        o.put("treble", c.treble.toDouble())
        o.put("compressor", c.compressor.toDouble())
        o.put("gate", c.gate.toDouble())
        o.put("lowCut", c.lowCut)
        o.put("highCut", c.highCut)
        o.put("motion", c.motion)
        o.put("outline", c.outline)
        o.put("boxed", c.boxed)
        o.put("look", c.look)
        o.put("pop", c.pop)
        o.put("grade", c.grade)
        o.put("gradeAmount", c.gradeAmount.toDouble())
        o.put("smooth", c.smooth.toDouble())
        o.put("bright", c.bright.toDouble())
        o.put("rosy", c.rosy.toDouble())
        o.put("pitch", c.pitch.toDouble())
        o.put("denoise", c.denoise)
        o.put("fxLib", c.fxLib)
        o.put("fxLibAmount", c.fxLibAmount.toDouble())
        o.put("animIn", c.animIn)
        o.put("animOut", c.animOut)
        o.put("wordTimes", org.json.JSONArray().also { a -> c.wordTimes.forEach { a.put(it.toDouble()) } })
        o.put("frozen", c.frozen)
        o.put("keys", keysJson(c.keys))
        o.put("volumeKeys", pointsJson(c.volumeKeys))
        o.put("mixKeys", pointsJson(c.mixKeys))
        o.put("link", c.link)
        if (c.group != 0) o.put("group", c.group)
        if (c.label != 0) o.put("label", c.label)
        if (c.name.isNotEmpty()) o.put("name", c.name)
        if (c.safeColor) o.put("safeColor", true)
        o.put("maskShape", c.maskShape)
        o.put("maskX", c.maskX.toDouble())
        o.put("maskY", c.maskY.toDouble())
        o.put("maskW", c.maskW.toDouble())
        o.put("maskH", c.maskH.toDouble())
        o.put("maskFeather", c.maskFeather.toDouble())
        o.put("maskOutside", c.maskOutside)
        o.put("maskEffect", c.maskEffect)
        o.put("maskColor", c.maskColor)
        o.put("maskKeys", pointsJson(c.maskKeys))
        o.put("shake", pointsJson(c.shake))
        o.put("tiltX", c.tiltX.toDouble())
        o.put("tiltY", c.tiltY.toDouble())
        o.put("shadowHue", c.shadowHue.toDouble())
        o.put("shadowAmount", c.shadowAmount.toDouble())
        o.put("midHue", c.midHue.toDouble())
        o.put("midAmount", c.midAmount.toDouble())
        o.put("highHue", c.highHue.toDouble())
        o.put("highAmount", c.highAmount.toDouble())
        o.put("curve0", c.curve0.toDouble())
        o.put("curve1", c.curve1.toDouble())
        o.put("curve2", c.curve2.toDouble())
        o.put("curve3", c.curve3.toDouble())
        o.put("curve4", c.curve4.toDouble())
        o.put("crossfade", c.crossfade.toDouble())
        return o
    }

    /** Fields that an older project file does not have keep their normal value. */
    private fun clipFrom(o: JSONObject): Clip {
        fun f(name: String, normal: Float) = o.optDouble(name, normal.toDouble()).toFloat()
        val c = Clip(o.getInt("id"), o.getInt("assetId"), o.getInt("track"),
            o.getDouble("start").toFloat(), o.getDouble("duration").toFloat())
        c.offset = f("offset", c.offset)
        c.speed = f("speed", c.speed)
        c.filter = o.optString("filter", c.filter)
        c.brightness = f("brightness", c.brightness)
        c.contrast = f("contrast", c.contrast)
        c.saturation = f("saturation", c.saturation)
        c.transition = o.optString("transition", c.transition)
        c.volume = f("volume", c.volume)
        c.fadeIn = f("fadeIn", c.fadeIn)
        c.fadeOut = f("fadeOut", c.fadeOut)
        c.muted = o.optBoolean("muted", c.muted)
        c.title = o.optString("title", c.title)
        c.titleStyle = o.optString("titleStyle", c.titleStyle)
        c.font = o.optString("font", c.font)
        c.color = o.optInt("color", c.color)
        c.size = f("size", c.size)
        c.posX = f("posX", c.posX)
        c.posY = f("posY", c.posY)
        c.scale = f("scale", c.scale)
        c.x = f("x", c.x)
        c.y = f("y", c.y)
        c.rotation = f("rotation", c.rotation)
        c.opacity = f("opacity", c.opacity)
        c.cropL = f("cropL", c.cropL)
        c.cropR = f("cropR", c.cropR)
        c.cropT = f("cropT", c.cropT)
        c.cropB = f("cropB", c.cropB)
        c.border = f("border", c.border)
        c.shadow = o.optBoolean("shadow", c.shadow)
        c.blend = o.optString("blend", c.blend)
        c.key = o.optString("key", c.key)
        c.keyColor = o.optInt("keyColor", c.keyColor)
        c.keyTolerance = f("keyTolerance", c.keyTolerance)
        c.keySoft = f("keySoft", c.keySoft)
        c.keySpill = f("keySpill", c.keySpill)
        c.keyInvert = o.optBoolean("keyInvert", c.keyInvert)
        c.fx = o.optString("fx", c.fx)
        c.fxAmount = f("fxAmount", c.fxAmount)
        c.hue = f("hue", c.hue)
        c.red = f("red", c.red)
        c.green = f("green", c.green)
        c.blue = f("blue", c.blue)
        c.pan = f("pan", c.pan)
        c.bass = f("bass", c.bass)
        c.treble = f("treble", c.treble)
        c.compressor = f("compressor", c.compressor)
        c.gate = f("gate", c.gate)
        c.lowCut = o.optBoolean("lowCut", c.lowCut)
        c.highCut = o.optBoolean("highCut", c.highCut)
        c.motion = o.optString("motion", c.motion)
        c.outline = o.optBoolean("outline", c.outline)
        c.boxed = o.optBoolean("boxed", c.boxed)
        c.look = o.optString("look", c.look)
        c.pop = o.optBoolean("pop", false)
        c.grade = o.optString("grade", c.grade)
        c.gradeAmount = o.optDouble("gradeAmount", 1.0).toFloat()
        c.smooth = o.optDouble("smooth", 0.0).toFloat()
        c.bright = o.optDouble("bright", 0.0).toFloat()
        c.rosy = o.optDouble("rosy", 0.0).toFloat()
        c.pitch = o.optDouble("pitch", 1.0).toFloat()
        c.denoise = o.optBoolean("denoise", false)
        c.fxLib = o.optString("fxLib", "")
        c.fxLibAmount = o.optDouble("fxLibAmount", 1.0).toFloat()
        c.animIn = o.optString("animIn", "")
        c.animOut = o.optString("animOut", "")
        o.optJSONArray("wordTimes")?.let { a -> c.wordTimes = (0 until a.length()).map { a.optDouble(it, 0.0).toFloat() } }
        c.frozen = o.optBoolean("frozen", c.frozen)
        c.keys = keysFrom(o.optJSONArray("keys"))
        c.volumeKeys = pointsFrom(o.optJSONArray("volumeKeys"))
        c.mixKeys = pointsFrom(o.optJSONArray("mixKeys"))
        c.link = o.optInt("link", 0)
        c.group = o.optInt("group", 0)
        c.label = o.optInt("label", 0)
        c.safeColor = o.optBoolean("safeColor", false)
        c.name = o.optString("name", "")
        c.maskShape = o.optString("maskShape", c.maskShape)
        c.maskX = f("maskX", c.maskX)
        c.maskY = f("maskY", c.maskY)
        c.maskW = f("maskW", c.maskW)
        c.maskH = f("maskH", c.maskH)
        c.maskFeather = f("maskFeather", c.maskFeather)
        c.maskOutside = o.optBoolean("maskOutside", c.maskOutside)
        c.maskEffect = o.optString("maskEffect", c.maskEffect)
        c.maskColor = o.optInt("maskColor", c.maskColor)
        c.maskKeys = pointsFrom(o.optJSONArray("maskKeys"))
        c.shake = pointsFrom(o.optJSONArray("shake"))
        c.tiltX = f("tiltX", c.tiltX)
        c.tiltY = f("tiltY", c.tiltY)
        c.shadowHue = f("shadowHue", c.shadowHue)
        c.shadowAmount = f("shadowAmount", c.shadowAmount)
        c.midHue = f("midHue", c.midHue)
        c.midAmount = f("midAmount", c.midAmount)
        c.highHue = f("highHue", c.highHue)
        c.highAmount = f("highAmount", c.highAmount)
        c.curve0 = f("curve0", c.curve0)
        c.curve1 = f("curve1", c.curve1)
        c.curve2 = f("curve2", c.curve2)
        c.curve3 = f("curve3", c.curve3)
        c.curve4 = f("curve4", c.curve4)
        c.crossfade = f("crossfade", c.crossfade)
        return c
    }

    private fun keysJson(keys: List<Key>): JSONArray {
        val a = JSONArray()
        for (k in keys) a.put(floats(listOf(k.t, k.x, k.y, k.scale, k.rotation, k.opacity)))
        return a
    }

    private fun pointsJson(points: List<Point>): JSONArray {
        val a = JSONArray()
        for (p in points) a.put(floats(listOf(p.t, p.x, p.y)))
        return a
    }

    private fun keysFrom(a: JSONArray?): List<Key> {
        if (a == null) return emptyList()
        return (0 until a.length()).map {
            val v = a.getJSONArray(it)
            fun f(i: Int) = v.getDouble(i).toFloat()
            Key(f(0), f(1), f(2), f(3), f(4), f(5))
        }
    }

    private fun pointsFrom(a: JSONArray?): List<Point> {
        if (a == null) return emptyList()
        return (0 until a.length()).map {
            val v = a.getJSONArray(it)
            Point(v.getDouble(0).toFloat(), v.getDouble(1).toFloat(), v.getDouble(2).toFloat())
        }
    }
}

