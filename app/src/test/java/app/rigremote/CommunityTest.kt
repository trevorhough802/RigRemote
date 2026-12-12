package app.rigremote

import app.rigremote.community.Player
import app.rigremote.community.PreviewCommunity
import app.rigremote.community.Ranking
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CommunityTest {
    private val others = (1..40).map { Player("p$it", "P$it", it * 10) } // 10 … 400

    @Test
    fun youAreCentredWithFiveEitherSide() {
        val b = Ranking.build(others, Player("you", "Me", 205, isYou = true))
        assertEquals(41, b.totalPlayers)
        val you = b.you!!
        assertEquals(21, you.rank) // 20 people have 210+
        assertEquals(11, b.aroundYou.size)
        assertEquals(you, b.aroundYou[5])
        assertEquals((16..26).toList(), b.aroundYou.map { it.rank })
        assertEquals(10, b.top.size)
        assertEquals(400, b.top.first().player.dabs)
    }

    @Test
    fun windowIsCutAtTheEnds() {
        val top = Ranking.build(others, Player("you", "Me", 9_999, isYou = true))
        assertEquals(1, top.you!!.rank)
        assertEquals(6, top.aroundYou.size)
        assertTrue(top.aroundYou.first().player.isYou)
        assertTrue(top.top.first().player.isYou)

        val bottom = Ranking.build(others, Player("you", "Me", 0, isYou = true))
        assertEquals(41, bottom.you!!.rank)
        assertEquals(6, bottom.aroundYou.size)
        assertTrue(bottom.aroundYou.last().player.isYou)
    }

    @Test
    fun tiesShareARankAndYouStayInTheMiddle() {
        val b = Ranking.build(others, Player("you", "Me", 200, isYou = true)) // ties with P20
        assertEquals(21, b.you!!.rank)
        val p20 = b.aroundYou.first { it.player.id == "p20" }
        assertEquals(21, p20.rank)
        assertEquals(b.you, b.aroundYou[5])
        // the next one down skips a rank (1, 2, 2, 4 style)
        assertEquals(23, b.aroundYou[7].rank)
    }

    @Test
    fun notTakingPartMeansNoRankAndNoWindow() {
        val b = Ranking.build(others, null)
        assertNull(b.you)
        assertTrue(b.aroundYou.isEmpty())
        assertEquals(40, b.totalPlayers)
        assertTrue(b.top.none { it.player.isYou })
    }

    @Test
    fun previewIsStableAndAlive() = runBlocking {
        val a = PreviewCommunity().players()
        assertEquals(a, PreviewCommunity().players())
        assertEquals(a.size, a.map { it.name }.toSet().size)
        val frames = PreviewCommunity().presence().take(1).toList()
        val p = frames.first()
        assertTrue("online ${p.online}", p.online in 50..400)
        assertTrue("sessions ${p.inSession}", p.inSession in 1 until p.online)
        assertEquals(p.inSession, p.pins.size)
        assertTrue(p.pins.all { it.lat in -90f..90f && it.lon in -190f..190f })
    }

    /** What the Firebase queries return, rebuilt from a full table, must rank the same as ranking the full table. */
    @Test
    fun serverWindowMatchesFullRanking() {
        val r = kotlin.random.Random(3)
        repeat(200) {
            val people = List(r.nextInt(0, 30)) { Player("p$it", "P$it", r.nextInt(0, 12) * 10) }
            val me = Player("me", "Me", r.nextInt(0, 12) * 10, isYou = true)
            val full = Ranking.build(people, me)

            val all = people + me
            val greater = all.count { it.dabs > me.dabs }
            val top = all.sortedByDescending { it.dabs }.take(Ranking.TOP).map { if (it.id == "me") me else it }
            val above = people.filter { it.dabs > me.dabs }.sortedBy { it.dabs }.take(Ranking.AROUND)
            val below = people.filter { it.dabs <= me.dabs }.sortedByDescending { it.dabs }.take(Ranking.AROUND)
            val gF = if (above.size < Ranking.AROUND) null else all.count { it.dabs > above.maxOf { a -> a.dabs } }
            val server = Ranking.fromWindow(top, me, above, below, greater, all.size, gF)

            assertEquals(full.you!!.rank, server.you!!.rank)
            assertEquals(full.totalPlayers, server.totalPlayers)
            // Same ranks around you (who exactly is listed among equal counts may differ).
            assertEquals(full.aroundYou.map { it.rank to it.player.dabs }, server.aroundYou.map { it.rank to it.player.dabs })
            assertEquals(full.top.map { it.rank to it.player.dabs }, server.top.map { it.rank to it.player.dabs })
        }
    }

    @Test
    fun serverWindowWithoutYou() {
        val b = Ranking.fromWindow(others.takeLast(10).reversed(), null, emptyList(), emptyList(), 0, 40)
        assertNull(b.you)
        assertEquals(40, b.totalPlayers)
        assertEquals((1..10).toList(), b.top.map { it.rank })
    }
}
