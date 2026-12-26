package com.clipverse.app.feature.admin

import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.clipverse.app.core.util.LiveFresh
import com.google.firebase.firestore.AggregateField
import com.google.firebase.firestore.AggregateSource
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Query
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.tasks.await
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

data class AdminMember(val uid: String, val name: String, val photo: String, val contact: String, val verified: Boolean, val isPrivate: Boolean, val joined: Long)
data class AdminVideoRow(val caption: String, val user: String, val type: String, val views: Long, val createdAt: Long)
data class AdminCreator(val name: String, val videos: Int, val views: Long)
data class CountryRow(val code: String, val visitors: Int)
data class VisitRow(val country: String, val guest: Boolean, val model: String, val app: String, val last: Long)

data class VisitStats(
    val today: Int, val week: Int, val month: Int,
    val guestsToday: Int, val guestsWeek: Int, val guestsMonth: Int,
    val countries: List<CountryRow>,
    val recent: List<VisitRow>,
    /** your own visits (your account, and phones you used it on) were left out */
    val mineLeftOut: Int = 0,
    /** computers that only opened the app to check a new version */
    val testsLeftOut: Int = 0
)

data class AdminStats(
    val totalMembers: Long?, val joinedToday: Long?, val joined7: Long?, val joined30: Long?,
    val totalVideos: Long?, val shorts: Long?, val totalViews: Long?, val live: Long?,
    val likes: Long, val comments: Long, val sample: Int,
    val signups: List<Int>?,            // last 14 days, today last
    val newMembers: List<AdminMember>?,
    val topVideos: List<AdminVideoRow>?,
    val latest: List<AdminVideoRow>?,
    val topCreators: List<AdminCreator>,
    val visits: VisitStats?
)

/** Reads the same data as the website's admin.html (plus the app visitors). The database rules decide who may read it. */
class AdminRepository(private val db: FirebaseFirestore = FirebaseFirestore.getInstance()) {

    suspend fun isAdmin(uid: String): Boolean = try {
        db.collection("users").document(uid).get().await().getBoolean("admin") == true
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        false
    }

    private suspend fun <T> safe(block: suspend () -> T): T? = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        null
    }

    private suspend fun count(q: Query): Long? = safe { q.count().get(AggregateSource.SERVER).await().count }
    private fun ts(ms: Long) = Timestamp(Date(ms))
    private fun ms(d: DocumentSnapshot, f: String): Long = try { d.getTimestamp(f)?.toDate()?.time ?: 0L } catch (e: Exception) { 0L }
    private fun num(d: DocumentSnapshot, f: String): Long = (d.get(f) as? Number)?.toLong() ?: 0L
    private fun size(d: DocumentSnapshot, f: String): Int = (d.get(f) as? List<*>)?.size ?: 0

    private fun video(d: DocumentSnapshot) = AdminVideoRow(
        caption = d.getString("caption").orEmpty().ifBlank { d.getString("title").orEmpty() },
        user = d.getString("user").orEmpty(),
        type = d.getString("type").orEmpty(),
        views = num(d, "views"),
        createdAt = ms(d, "createdAt")
    )

    suspend fun load(): AdminStats = coroutineScope {
        val users = db.collection("users")
        val vids = db.collection("videos")
        val day = 86_400_000L
        val cal = Calendar.getInstance().apply { set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0) }
        val today = cal.timeInMillis
        val now = System.currentTimeMillis()
        fun since(t: Long) = users.whereGreaterThanOrEqualTo("joined", ts(t))

        val tUsers = async { count(users) }
        val nToday = async { count(since(today)) }
        val n7 = async { count(since(now - 7 * day)) }
        val n30 = async { count(since(now - 30 * day)) }
        val tVids = async { count(vids) }
        val tShorts = async { count(vids.whereEqualTo("type", "short")) }
        val vSum = async {
            safe {
                val f = AggregateField.sum("views")
                (vids.aggregate(f).get(AggregateSource.SERVER).await().get(f) as? Number)?.toLong()
            }
        }
        // only lives that are really on now (an old live whose app closed without ending is not counted)
        val live = async { safe { db.collection("lives").whereEqualTo("live", true).get().await().documents.count { LiveFresh.isFresh(it, now) }.toLong() } }
        val latest200 = async { safe { vids.orderBy("createdAt", Query.Direction.DESCENDING).limit(200).get().await().documents } }
        val top10 = async { safe { vids.orderBy("views", Query.Direction.DESCENDING).limit(10).get().await().documents } }
        val daily = async { safe { users.whereGreaterThanOrEqualTo("joined", ts(today - 13 * day)).orderBy("joined", Query.Direction.DESCENDING).limit(1000).get().await().documents } }
        val newest = async { safe { users.orderBy("joined", Query.Direction.DESCENDING).limit(20).get().await().documents } }
        val priv = async { safe { db.collection("users_private").orderBy("createdAt", Query.Direction.DESCENDING).limit(40).get().await().documents } }
        val visits = async { safe { loadVisits(now) } }

        val v200 = latest200.await()
        var likes = 0L
        var comments = 0L
        val creators = LinkedHashMap<String, Triple<String, Int, Long>>()
        v200?.forEach { d ->
            likes += size(d, "likedBy")
            comments += size(d, "comments")
            val key = d.getString("uid").orEmpty().ifBlank { d.getString("user").orEmpty() }
            val old = creators[key]
            val name = d.getString("user").orEmpty().ifBlank { "User" }
            creators[key] = Triple(name, (old?.second ?: 0) + 1, (old?.third ?: 0L) + num(d, "views"))
        }

        val buckets = IntArray(14)
        daily.await()?.forEach { d ->
            val i = ((ms(d, "joined") - (today - 13 * day)) / day).toInt()
            if (i in 0..13) buckets[i]++
        }

        val contact = HashMap<String, String>()
        priv.await()?.forEach { d -> contact[d.id] = d.getString("email").orEmpty().ifBlank { d.getString("phone").orEmpty() } }

        AdminStats(
            totalMembers = tUsers.await(), joinedToday = nToday.await(), joined7 = n7.await(), joined30 = n30.await(),
            totalVideos = tVids.await(), shorts = tShorts.await(), totalViews = vSum.await(), live = live.await(),
            likes = likes, comments = comments, sample = v200?.size ?: 0,
            signups = if (daily.await() == null) null else buckets.toList(),
            newMembers = newest.await()?.map { d ->
                AdminMember(
                    uid = d.id,
                    name = d.getString("name").orEmpty().ifBlank { "User" },
                    photo = d.getString("photo").orEmpty(),
                    contact = contact[d.id].orEmpty().ifBlank { d.id },
                    verified = d.getBoolean("verified") == true,
                    isPrivate = d.getBoolean("private") == true,
                    joined = ms(d, "joined")
                )
            },
            topVideos = top10.await()?.map(::video),
            latest = v200?.take(10)?.map(::video),
            topCreators = creators.values.sortedByDescending { it.third }.take(8).map { AdminCreator(it.first, it.second, it.third) },
            visits = visits.await()
        )
    }

    /**
     * Visits of the last 30 days, counted as PEOPLE: a member once (all their phones and re-installs together),
     * a guest once per phone. Your own visits (your account, and every phone you used it on) are left out,
     * so the numbers show other people only.
     */
    private suspend fun loadVisits(now: Long): VisitStats {
        val day = 86_400_000L
        val docs = db.collection("visits")
            .whereGreaterThanOrEqualTo("last", ts(now - 30 * day))
            .orderBy("last", Query.Direction.DESCENDING)
            .limit(3000)
            .get().await().documents
        val me = FirebaseAuth.getInstance().currentUser?.uid.orEmpty()
        fun dev(d: DocumentSnapshot) = d.getString("device").orEmpty().ifBlank { d.id }
        val myPhones = if (me.isBlank()) emptySet() else docs.filter { it.getString("uid") == me }.map(::dev).toSet()
        // emulators that only checked a new version are no visitors (newer versions do not save them any more)
        val (tests, people) = docs.partition { com.clipverse.app.core.util.TestPhone.looksLikeOne(it.getString("model").orEmpty()) }
        val others = people.filter { d -> !(me.isNotBlank() && d.getString("uid") == me) && dev(d) !in myPhones }

        // a phone that was ever logged in belongs to that member
        val owner = HashMap<String, String>()
        for (d in others) d.getString("uid")?.takeIf { it.isNotBlank() }?.let { owner.putIfAbsent(dev(d), it) }
        fun person(d: DocumentSnapshot): Pair<String, Boolean> {
            val uid = d.getString("uid").orEmpty().ifBlank { owner[dev(d)].orEmpty() }
            return if (uid.isNotBlank()) ("u:$uid" to true) else ("d:" + dev(d) to false)
        }

        val utc = SimpleDateFormat("yyyyMMdd", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }
        val today = utc.format(Date(now))
        val dayWeek = utc.format(Date(now - 6 * day))
        class P { val people = HashSet<String>(); val guests = HashSet<String>() }
        val pToday = P(); val pWeek = P(); val pMonth = P()
        val country = HashMap<String, HashSet<String>>()
        for (d in others) {
            val (who, member) = person(d)
            val dayKey = d.getString("day").orEmpty()
            val periods = ArrayList<P>(3)
            periods.add(pMonth)
            if (dayKey >= dayWeek) periods.add(pWeek)
            if (dayKey == today) periods.add(pToday)
            for (p in periods) { p.people.add(who); if (!member) p.guests.add(who) }
            val cc = d.getString("country").orEmpty().ifBlank { "??" }
            country.getOrPut(cc) { HashSet() }.add(who)
        }
        return VisitStats(
            today = pToday.people.size, week = pWeek.people.size, month = pMonth.people.size,
            guestsToday = pToday.guests.size, guestsWeek = pWeek.guests.size, guestsMonth = pMonth.guests.size,
            countries = country.map { CountryRow(it.key, it.value.size) }.sortedByDescending { it.visitors }.take(12),
            recent = others.take(30).map { d ->
                VisitRow(
                    country = d.getString("country").orEmpty(),
                    guest = !person(d).second,
                    model = d.getString("model").orEmpty(),
                    app = d.getString("app").orEmpty(),
                    last = ms(d, "last")
                )
            },
            mineLeftOut = people.size - others.size, testsLeftOut = tests.map(::dev).distinct().size
        )
    }
}
