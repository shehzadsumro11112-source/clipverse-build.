package com.clipverse.app.core.util

import android.util.Base64
import coil.map.Mapper
import coil.request.Options
import java.nio.ByteBuffer

/**
 * The website stores profile pictures and covers as data URLs ("data:image/jpeg;base64,...").
 * This lets Coil show them (every AsyncImage in the app).
 */
class DataUrlMapper : Mapper<String, ByteBuffer> {
    override fun map(data: String, options: Options): ByteBuffer? {
        if (!data.startsWith("data:image")) return null
        val comma = data.indexOf(',')
        if (comma < 0) return null
        return try {
            ByteBuffer.wrap(Base64.decode(data.substring(comma + 1), Base64.DEFAULT))
        } catch (e: Exception) {
            null
        }
    }
}
