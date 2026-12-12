package app.rigremote.community

import app.rigremote.cloud.Cloud
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.ValueEventListener
import com.google.firebase.firestore.AggregateSource
import com.google.firebase.firestore.Query
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.tasks.await

/**
 * The real community, on the Firebase project in this build.
 * - Leaderboard: Firestore collection `leaderboard/{uid}` = { name, dabs, updatedAt }.
 * - Globe: Realtime Database `presence/{uid}` = { s: in a session, lat/lon rounded, t }, removed by
 *   the server the moment the phone disconnects.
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
        val ref = (cloud.database ?: error("not configured")).getReference(PRESENCE)
        val listener = object : ValueEventListener {
            override fun onDataChange(snap: DataSnapshot) {
                var online = 0
                var inSession = 0
                val pins = ArrayList<Pin>()
                for (c in snap.children) {
                    online++
                    if (c.child("s").getValue(Boolean::class.java) != true) continue
                    inSession++
                    val lat = (c.child("lat").value as? Number)?.toFloat()
                    val lon = (c.child("lon").value as? Number)?.toFloat()
                    if (lat != null && lon != null) pins += Pin(c.key ?: continue, lat, lon)
                }
                trySend(Presence(online, inSession, pins))
            }

            override fun onCancelled(error: DatabaseError) {
                close(error.toException())
            }
        }
        ref.addValueEventListener(listener)
        awaitClose { ref.removeEventListener(listener) }
    }

    companion object {
        const val LEADERBOARD = "leaderboard"
        const val PRESENCE = "presence"
        private const val REFRESH_MS = 60_000L
        private const val RETRY_MS = 15_000L
    }
}
