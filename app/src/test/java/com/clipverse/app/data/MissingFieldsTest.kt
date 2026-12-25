package com.clipverse.app.data

import com.clipverse.app.data.repository.missingFields
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** After a login only what is missing is added to a person's document. */
class MissingFieldsTest {
    private val google = "https://lh3.googleusercontent.com/a/abc=s96-c"

    @Test fun aNewPersonGetsNameAndPhoto() {
        val d = missingFields("u1", false, emptyMap(), "Sara Khan", google)
        assertEquals("Sara Khan", d["name"]); assertEquals("Sara Khan", d["displayName"]); assertEquals("https://lh3.googleusercontent.com/a/abc=s256-c", d["photo"]); assertEquals(d["photo"], d["photoURL"]); assertEquals(emptyList<String>(), d["following"]); assertEquals("u1", d["uid"])
    }
    @Test fun aPhotoThatWasTakenAwayStaysAway() = assertTrue(missingFields("u1", true, mapOf("name" to "Sara", "photo" to "", "photoURL" to ""), "Sara Khan", google).isEmpty())
    @Test fun ownPhotoAndNameStay() = assertTrue(missingFields("u1", true, mapOf("name" to "Sara", "photo" to "data:image/jpeg;base64,xx"), "Other", google).isEmpty())
    @Test fun aDocumentWithOnlyTheFollowedPeople() {
        val d = missingFields("u1", true, mapOf("following" to listOf("a")), "Sara Khan", google)
        assertEquals(setOf("name", "displayName", "photo", "photoURL"), d.keys)
    }
    @Test fun withoutANameNothingIsMadeUp() = assertEquals(setOf("uid", "bio", "following"), missingFields("u1", false, emptyMap(), "", "").keys)
}
