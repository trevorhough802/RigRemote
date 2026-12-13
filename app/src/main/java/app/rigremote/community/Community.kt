package app.rigremote.community

import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.roundToInt
import kotlin.math.sqrt
import kotlin.random.Random

/** Someone on the leaderboard. */
data class Player(val id: String, val name: String, val dabs: Int, val isYou: Boolean = false)

data class Ranked(val rank: Int, val player: Player)

/**
 * The leaderboard as the screen shows it: the top of the table, and a "zoomed" window of up to
 * [Ranking.AROUND] people above and below you, with you in the middle.
 */
data class Leaderboard(
    val top: List<Ranked>,
    val aroundYou: List<Ranked>,
    val you: Ranked?,
    val totalPlayers: Int,
)

/** Someone with a session running right now, at a rounded location. */
data class Pin(val id: String, val lat: Float, val lon: Float)

data class Presence(val online: Int, val inSession: Int, val pins: List<Pin>)

/**
 * Where community data comes from: [PreviewCommunity] (sample people, nothing sent) when the
 * build has no Firebase settings, otherwise FirebaseCommunity.
 */
interface CommunityService {
    val isPreview: Boolean

    /** The table as seen by [you] (null when you're not taking part). Cold; runs while collected. */
    fun leaderboard(you: Flow<Player?>): Flow<Leaderboard>

    /** Live presence; cold, so it only runs while a screen collects it. */
    fun presence(): Flow<Presence>
}

object Ranking {
    const val TOP = 10
    const val AROUND = 5

    /**
     * Ranks [others] plus [you] (when taking part). Ties share a rank (1, 2, 2, 4).
     * Within a tie you're listed first, so the window stays centred on you.
     */
    fun build(others: List<Player>, you: Player?, top: Int = TOP, around: Int = AROUND): Leaderboard {
        val all = (others + listOfNotNull(you))
            .sortedWith(compareByDescending<Player> { it.dabs }.thenByDescending { it.isYou }.thenBy { it.name.lowercase() })
        val ranked = ArrayList<Ranked>(all.size)
        all.forEachIndexed { i, p ->
            val rank = if (i > 0 && all[i - 1].dabs == p.dabs) ranked[i - 1].rank else i + 1
            ranked += Ranked(rank, p)
        }
        val me = ranked.indexOfFirst { it.player.isYou }
        val window = if (me < 0) emptyList() else ranked.subList((me - around).coerceAtLeast(0), (me + around + 1).coerceAtMost(ranked.size)).toList()
        return Leaderboard(ranked.take(top), window, ranked.getOrNull(me), ranked.size)
    }

    /**
     * Builds the table from what a server query returns, without fetching everyone:
     * [top] (highest first), [above] (people with more dabs than you, the closest ones, any order),
     * [below] (people with the same or fewer, the closest ones, any order), and how many people
     * have more dabs than you ([greater]). Ranks inside the window follow from those counts, except
     * for the farthest group above you, which may be tied with people outside the window:
     * [greaterThanFarthest] (how many have more than the farthest person above) settles that one.
     */
    fun fromWindow(
        top: List<Player>, you: Player?, above: List<Player>, below: List<Player>,
        greater: Int, total: Int, greaterThanFarthest: Int? = null, around: Int = AROUND,
    ): Leaderboard {
        val topRanked = ArrayList<Ranked>(top.size)
        top.sortedByDescending { it.dabs }.forEachIndexed { i, p ->
            val rank = if (i > 0 && topRanked[i - 1].player.dabs == p.dabs) topRanked[i - 1].rank else i + 1
            topRanked += Ranked(rank, p)
        }
        if (you == null) return Leaderboard(topRanked, emptyList(), null, total)
        val a = above.sortedByDescending { it.dabs }.takeLast(around)
        val b = below.sortedByDescending { it.dabs }.take(around)
        val me = Ranked(greater + 1, you)
        val farthest = a.firstOrNull()?.dabs
        val aboveRanked = a.map { p ->
            val rank = if (p.dabs == farthest && greaterThanFarthest != null) 1 + greaterThanFarthest else 1 + greater - a.count { it.dabs <= p.dabs }
            Ranked(rank, p)
        }
        val belowRanked = b.map { p ->
            val more = if (p.dabs < you.dabs) 1 + b.count { it.dabs > p.dabs } else 0
            Ranked(1 + greater + more, p)
        }
        // You count as part of the top list once you're in it.
        val topWithYou = if (me.rank <= top.size || topRanked.isEmpty()) {
            (topRanked.filter { !it.player.isYou && it.player.id != you.id } + me)
                .sortedWith(compareBy<Ranked> { it.rank }.thenByDescending { it.player.isYou }).take(top.size.coerceAtLeast(1))
        } else topRanked
        return Leaderboard(topWithYou, aboveRanked + me + belowRanked, me, total)
    }
}

/**
 * Stand-in community so the screens can be built and tried before a server exists.
 * The same seed always gives the same people; presence changes over time like a real crowd.
 */
class PreviewCommunity(private val seed: Long = 7) : CommunityService {
    override val isPreview = true

    private val people: List<Player> by lazy {
        val r = Random(seed)
        val used = HashSet<String>()
        List(PLAYERS) { i ->
            var name: String
            do {
                name = FIRST.random(r) + SECOND.random(r) + if (r.nextInt(3) == 0) r.nextInt(10, 99).toString() else ""
            } while (!used.add(name))
            // Log-normal: most people have a few hundred, a handful have thousands.
            val dabs = exp(5.4 + 1.05 * r.gaussian()).roundToInt().coerceIn(3, 24_000)
            Player("p$i", name, dabs)
        }
    }

    fun players() = people

    override fun leaderboard(you: Flow<Player?>): Flow<Leaderboard> = you.map { Ranking.build(people, it) }

    override fun presence(): Flow<Presence> = flow {
        val r = Random(seed * 31)
        val users = List(PRESENCE_USERS) {
            val (lat, lon) = CITIES.weightedPick(r)
            // Rounded/jittered the way real positions would be (about 25 km).
            Sim("u$it", (lat + r.between(1.2f)), (lon + r.between(1.6f) / cos(Math.toRadians(lat.toDouble())).toFloat().coerceAtLeast(0.3f)))
        }
        users.forEach { it.online = r.nextFloat() < 0.38f }
        repeat(150) { step(users, r) }
        while (true) {
            emit(Presence(users.count { it.online }, users.count { it.sessionLeft > 0 }, users.filter { it.sessionLeft > 0 }.map { Pin(it.id, it.lat, it.lon) }))
            delay(1_000)
            step(users, r)
        }
    }

    private class Sim(val id: String, val lat: Float, val lon: Float) {
        var online = false
        var sessionLeft = 0
    }

    private fun step(users: List<Sim>, r: Random) {
        for (u in users) {
            if (u.sessionLeft > 0) { u.sessionLeft--; continue }
            if (u.online) {
                if (r.nextFloat() < 0.004f) u.online = false
                else if (r.nextFloat() < 0.0035f) u.sessionLeft = r.nextInt(25, 95)
            } else if (r.nextFloat() < 0.0025f) u.online = true
        }
    }

    private fun Random.between(spread: Float) = (nextFloat() * 2 - 1) * spread

    private fun Random.gaussian(): Double {
        // Box–Muller.
        val u = nextDouble().coerceAtLeast(1e-9)
        return sqrt(-2 * ln(u)) * cos(2 * Math.PI * nextDouble())
    }

    private fun List<Triple<Float, Float, Int>>.weightedPick(r: Random): Pair<Float, Float> {
        var n = r.nextInt(sumOf { it.third })
        for ((lat, lon, w) in this) { if (n < w) return lat to lon; n -= w }
        return first().let { it.first to it.second }
    }

    private companion object {
        const val PLAYERS = 240
        const val PRESENCE_USERS = 420

        val FIRST = listOf(
            "Cloud", "Ember", "Glass", "Terp", "Vapor", "Quartz", "Amber", "Frost", "Neon", "Lunar",
            "Copper", "Velvet", "Cosmic", "Solar", "Misty", "Golden", "Chill", "Hazy", "Crystal", "Midnight",
        )
        val SECOND = listOf(
            "Chaser", "Wizard", "Pilot", "Monk", "Fox", "Owl", "Ranger", "Drifter", "Nomad", "Sage",
            "Rider", "Dragon", "Panda", "Otter", "Falcon", "Koala", "Ghost", "Captain", "Bandit", "Yeti",
        )

        /** Rough city centres (lat, lon) and how many preview users live near each. */
        val CITIES = listOf(
            Triple(34.05f, -118.24f, 14), Triple(37.77f, -122.42f, 9), Triple(47.61f, -122.33f, 7),
            Triple(45.52f, -122.68f, 6), Triple(39.74f, -104.99f, 9), Triple(33.45f, -112.07f, 5),
            Triple(36.17f, -115.14f, 5), Triple(32.72f, -117.16f, 5), Triple(30.27f, -97.74f, 5),
            Triple(29.76f, -95.37f, 4), Triple(41.88f, -87.63f, 8), Triple(42.33f, -83.05f, 4),
            Triple(44.98f, -93.27f, 3), Triple(40.71f, -74.01f, 13), Triple(42.36f, -71.06f, 6),
            Triple(38.91f, -77.04f, 5), Triple(39.95f, -75.17f, 4), Triple(33.75f, -84.39f, 5),
            Triple(25.76f, -80.19f, 6), Triple(35.23f, -80.84f, 3), Triple(36.16f, -86.78f, 3),
            Triple(43.65f, -79.38f, 8), Triple(49.28f, -123.12f, 6), Triple(45.50f, -73.57f, 5),
            Triple(51.05f, -114.07f, 3), Triple(19.43f, -99.13f, 4), Triple(-23.55f, -46.63f, 3),
            Triple(-34.60f, -58.38f, 2), Triple(4.71f, -74.07f, 1), Triple(-33.45f, -70.67f, 1),
            Triple(51.51f, -0.13f, 7), Triple(53.48f, -2.24f, 3), Triple(55.95f, -3.19f, 2),
            Triple(53.35f, -6.26f, 2), Triple(52.37f, 4.90f, 6), Triple(52.52f, 13.40f, 5),
            Triple(48.86f, 2.35f, 3), Triple(41.39f, 2.17f, 3), Triple(40.42f, -3.70f, 2),
            Triple(38.72f, -9.14f, 2), Triple(47.38f, 8.54f, 2), Triple(48.21f, 16.37f, 2),
            Triple(50.08f, 14.44f, 2), Triple(55.68f, 12.57f, 2), Triple(59.33f, 18.07f, 2),
            Triple(59.91f, 10.75f, 1), Triple(60.17f, 24.94f, 1), Triple(45.46f, 9.19f, 2),
            Triple(41.90f, 12.50f, 1), Triple(52.23f, 21.01f, 1), Triple(32.08f, 34.78f, 2),
            Triple(-33.87f, 151.21f, 5), Triple(-37.81f, 144.96f, 4), Triple(-27.47f, 153.03f, 2),
            Triple(-31.95f, 115.86f, 1), Triple(-36.85f, 174.76f, 2), Triple(35.68f, 139.69f, 2),
            Triple(37.57f, 126.98f, 1), Triple(13.76f, 100.50f, 2), Triple(1.35f, 103.82f, 1),
            Triple(-33.92f, 18.42f, 2), Triple(-26.20f, 28.05f, 1), Triple(21.31f, -157.86f, 2),
            Triple(61.22f, -149.90f, 1),
        )
    }
}
