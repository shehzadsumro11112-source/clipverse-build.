package com.clipverse.app.core.navigation

/**
 * Every screen of the app has ONE route name here.
 * A later phase only adds its screen to AppNavigation.kt (and, if needed, a new entry here).
 */
object Routes {
    const val HOME = "home"
    const val SHORTS = "shorts"
    const val UPLOAD = "upload"
    const val SEARCH = "search"
    const val COMMUNITY = "community" // Verse Book
    const val PROFILE = "profile"

    // Reachable from other screens (not in the bottom bar).
    const val NOTIFICATIONS = "notifications"
    const val SETTINGS = "settings"
    const val ADMIN = "admin"
    const val AUTH = "auth"
    const val USER = "user/{uid}"
    const val WATCH = "watch/{id}"
    const val LIST = "list/{kind}"
    const val EARN = "earnings"
    const val PRO = "pro"
    const val LIVE = "live"
    const val WISH = "wish?design={design}"   // wish videos: a video with the friend's name
    const val STYLE = "style?kind={kind}"      // style videos: own photos as a mehndi, outfit, before & after or recipe video
    const val PHOTO = "photofilter"          // the camera's filters on a photo
    const val PHOTOFX = "photofx"            // photos become a moving video
    const val CATCH = "catch?code={code}"    // Catch It: throw a thing out of one video, catch it in the next
    const val ROOF = "roof?code={code}"      // One Roof: the whole family in one room, everybody recorded somewhere else
    const val SHADOW = "shadow"              // Living Shadow: the shadow moves by itself
    const val TAG = "tag/{tag}"               // everything with one hashtag
    const val PEOPLE = "people/{uid}?tab={tab}" // followers and following
    const val INBOX = "inbox"                // all messages
    const val CHAT = "chat/{uid}"            // the messages with one person
    const val EDITOR = "editor"      // the Pro editor on its own (Edit tab); "+" = quick upload

    fun user(uid: String) = "user/$uid"
    fun watch(id: String) = "watch/$id"
    fun list(kind: String) = "list/$kind"
    fun tag(tag: String) = "tag/" + android.net.Uri.encode(tag)
    fun people(uid: String, tab: String = "followers") = "people/$uid?tab=$tab"
    fun chat(uid: String) = "chat/$uid"
    fun wish(design: String = "") = "wish?design=$design"
    fun style(kind: String = "") = "style?kind=$kind"
    fun catchIt(code: String = "") = "catch?code=$code"
    fun roof(code: String = "") = "roof?code=$code"
}
