package com.clipverse.app.data.model

/*
 * Safe Mode (5.3.0): who can watch a video, who can comment.
 * A video for followers or only for me is NOT in the public `videos` list. It lies in a folder of its owner, and the database rules
 * open that folder only for the right people. So older app versions and the website can never show it by mistake.
 */
enum class Audience(val key: String, val label: String, val hint: String, val folder: String) {
    EVERYONE("everyone", "Everyone", "All people on ClipVerse and the website", "videos"),
    FOLLOWERS("followers", "Followers", "People who follow you. Block a person to keep them out.", "followers_videos"),
    ONLY_ME("me", "Only me", "Nobody else can see it", "only_me_videos");
    companion object { fun of(k: String?) = entries.firstOrNull { it.key == k } ?: EVERYONE }
}

enum class CommentRule(val key: String, val label: String) {
    EVERYONE("all", "Everyone"), FOLLOWERS("followers", "Followers"), OFF("off", "No one");
    companion object { fun of(k: String?) = entries.firstOrNull { it.key == k } ?: EVERYONE }
}

/** The app's id of a video says where it lies: a public one has its plain id, the others look like "followers~owner~id". */
object VideoPlace {
    fun id(a: Audience, owner: String, doc: String) = if (a == Audience.EVERYONE) doc else "${a.key}~$owner~$doc"
    fun audience(id: String): Audience = if ('~' in id) Audience.of(id.substringBefore('~')) else Audience.EVERYONE
    fun owner(id: String): String = if ('~' in id) id.split('~')[1] else ""
    fun doc(id: String): String = id.substringAfterLast('~')
    /** the address in the database */
    fun path(id: String): String = audience(id).let { a -> if (a == Audience.EVERYONE) "videos/$id" else "users/${owner(id)}/${a.folder}/${doc(id)}" }
    /** and back: "users/x/followers_videos/y" -> "followers~x~y" */
    fun fromPath(path: String): String {
        val p = path.split('/'); val a = Audience.entries.firstOrNull { it != Audience.EVERYONE && p.size == 4 && it.folder == p[2] }
        return if (a == null) p.last() else id(a, p[1], p[3])
    }
}

/** My own choices: used for every new video. [words] = words I never want to see under my videos. */
data class SafePrefs(
    val on: Boolean = false,
    val watch: Audience = Audience.EVERYONE,
    val comments: CommentRule = CommentRule.EVERYONE,
    val duet: Boolean = true,
    /** others may save my videos to their phones */
    val save: Boolean = true,
    /** who may start to write to me */
    val chat: ChatRule = ChatRule.EVERYONE,
    val hideContact: Boolean = false,
    val words: List<String> = emptyList()
)

/** What everybody's app must know to hide comments under this person's videos (the words themselves stay secret: only fingerprints). */
data class SafePublic(val hideContact: Boolean = false, val prints: Set<String> = emptySet())
