package app.rigremote.community

import app.rigremote.cloud.Cloud
import com.google.firebase.Timestamp
import com.google.firebase.firestore.AggregateSource
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.Query
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.tasks.await

/**
 * The real community, on the Firebase project in this build.
 * - Leaderboard: Firestore collection `leaderboard/{uid}` = { name, dabs, updatedAt }.
 * - Globe: Firestore collection `presence/{uid}` = { s: in a session, lat/lon rounded, t }. Phones
 *   refresh `t` every minute while connected and delete their entry when they disconnect; an entry
 *   whose `t` is older than [STALE_MS] (a phone that died or lost signal) is ignored.
 * Reading needs a signed-in account (see the rules in the firebase folder). Writing your own entry is CommunitySync's job.
 */
class FirebaseCommunity(private val cloud: Cloud) : CommunityService {
    override val isPreview = false

    @OptIn(ExperimentalCoroutinesApi::class)
    override fun leaderboard(you: Flow<Player?>): Flow<Leaderboard> = you.flatMapLatest { me ->
        flow {
            while (true) {
                val board = runCatching { fetch(me) }.getOrNull()
                if (board != null) emit(board)
                delay(if (board != null) REFRESH_MS else RETRY_MS)
            }
        }
    }

    private suspend fun fetch(me: Player?): Leaderboard {
        val col = (cloud.firestore ?: error("not configured")).collection(LEADERBOARD)
        fun Query.players() = get().continueWith { t ->
            t.result.documents.mapNotNull { d ->
                val dabs = d.getLong("dabs")?.toInt() ?: return@mapNotNull null
                Player(d.id, d.getString("name") ?: "Someone", dabs, isYou = d.id == me?.id)
            }
        }
        val top = col.orderBy("dabs", Query.Direction.DESCENDING).limit(Ranking.TOP.toLong()).players().await()
        val total = col.count().get(AggregateSource.SERVER).await().count.toInt()
        if (me == null) return Ranking.fromWindow(top, null, emptyList(), emptyList(), 0, total)
        val greater = col.whereGreaterThan("dabs", me.dabs).count().get(AggregateSource.SERVER).await().count.toInt()
        val above = col.whereGreaterThan("dabs", me.dabs).orderBy("dabs", Query.Direction.ASCENDING)
            .limit(Ranking.AROUND.toLong()).players().await()
        // A full window may cut through a tie at its far end; one count settles that group's rank.
        val gF = if (above.size < Ranking.AROUND) null else
            col.whereGreaterThan("dabs", above.maxOf { it.dabs }).count().get(AggregateSource.SERVER).await().count.toInt()
        val below = col.whereLessThanOrEqualTo("dabs", me.dabs).orderBy("dabs", Query.Direction.DESCENDING)
            .limit(Ranking.AROUND + 1L).players().await().filter { it.id != me.id }
        // Your own entry may not have reached the server yet; never show fewer people than we can see.
        return Ranking.fromWindow(top, me, above, below, greater, maxOf(total, greater + 1 + below.size), gF)
    }

    override fun presence(): Flow<Presence> = callbackFlow {
        val col = (cloud.firestore ?: error("not configured")).collection(PRESENCE)
        var entries: List<Entry> = emptyList()
        fun publish() {
            val cutoff = System.currentTimeMillis() - STALE_MS
            val live = entries.filter { it.t >= cutoff }
            val pins = live.filter { it.session }.mapNotNull { e -> if (e.lat != null && e.lon != null) Pin(e.id, e.lat, e.lon) else null }
            trySend(Presence(live.size, live.count { it.session }, pins))
        }
        var reg: ListenerRegistration? = null
        // The query only fetches recent entries; it is re-made now and then so its cutoff moves along,
        // and in between a timer drops entries that went quiet.
        val loop = launch {
            while (true) {
                reg?.remove()
                val since = Timestamp(java.util.Date(System.currentTimeMillis() - STALE_MS))
                reg = col.whereGreaterThan("t", since).addSnapshotListener { snap, err ->
                    if (err != null) { close(err); return@addSnapshotListener }
                    entries = snap?.documents.orEmpty().mapNotNull { d ->
                        val t = d.getTimestamp("t")?.toDate()?.time ?: return@mapNotNull null
                        Entry(d.id, d.getBoolean("s") == true, t, d.getDouble("lat")?.toFloat(), d.getDouble("lon")?.toFloat())
                    }
                    publish()
                }
                repeat((REQUERY_MS / TICK_MS).toInt()) { delay(TICK_MS); publish() }
            }
        }
        awaitClose { loop.cancel(); reg?.remove() }
    }

    private class Entry(val id: String, val session: Boolean, val t: Long, val lat: Float?, val lon: Float?)

    companion object {
        const val LEADERBOARD = "leaderboard"
        const val PRESENCE = "presence"

        /** How often a connected phone refreshes its globe entry, and how old an entry may get before it's ignored. */
        const val HEARTBEAT_MS = 60_000L
        const val STALE_MS = 3 * HEARTBEAT_MS
        private const val TICK_MS = 20_000L
        private const val REQUERY_MS = 10 * 60_000L
        private const val REFRESH_MS = 60_000L
        private const val RETRY_MS = 15_000L
    }
}
