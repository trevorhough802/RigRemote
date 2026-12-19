package app.rigremote

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.rigremote.data.SettingsStore
import app.rigremote.update.AppUpdater
import app.rigremote.update.ReleaseJson
import app.rigremote.update.UpdateState
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.net.InetSocketAddress
import java.security.MessageDigest

/**
 * Runs the updater against a local stand-in for GitHub's API: newer build found, downloaded,
 * checksum-verified; same build means up to date; a bad checksum is rejected; a private repo
 * without a token reports NoAccess; and the token is never sent to the storage host.
 */
@RunWith(AndroidJUnit4::class)
class AppUpdaterTest {
    private val apk = ByteArray(300_000) { (it * 31 % 251).toByte() }
    private val apkSha = MessageDigest.getInstance("SHA-256").digest(apk).joinToString("") { "%02x".format(it) }

    private lateinit var server: HttpServer
    private var publishedVersion = 9
    private var publishedSha = apkSha
    private var requireToken: String? = null
    private var authOnStorage: String? = null
    @Volatile private var notModified = 0
    @Volatile private var storageHits = 0
    @Volatile private var apkDownloads = 0
    @Volatile private var apkDelayMs = 0L
    private val base get() = "http://127.0.0.1:${server.address.port}"

    @Before fun start() {
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        fun authorized(ex: com.sun.net.httpserver.HttpExchange) =
            requireToken == null || ex.requestHeaders.getFirst("Authorization") == "Bearer $requireToken"
        server.createContext("/repos/me/rig/releases/tags/latest") { ex ->
            val body = if (authorized(ex)) """
                {"tag_name":"latest","assets":[
                  {"name":"RigRemote-latest.apk","url":"$base/assets/1","size":${apk.size}},
                  {"name":"version.json","url":"$base/assets/2","size":200}]}
            """.trimIndent().toByteArray() else null
            if (body == null) { ex.sendResponseHeaders(404, -1); ex.close(); return@createContext }
            // Like GitHub: an ETag per version of the release, and 304 when the client already has it.
            val tag = "\"v$publishedVersion\""
            if (ex.requestHeaders.getFirst("If-None-Match") == tag) { notModified++; ex.sendResponseHeaders(304, -1); ex.close(); return@createContext }
            ex.responseHeaders.add("ETag", tag)
            ex.sendResponseHeaders(200, body.size.toLong()); ex.responseBody.use { it.write(body) }
        }
        // Asset URLs redirect to a "storage host" like GitHub does.
        server.createContext("/assets/") { ex ->
            if (!authorized(ex)) { ex.sendResponseHeaders(404, -1); ex.close(); return@createContext }
            val id = ex.requestURI.path.substringAfterLast('/')
            ex.responseHeaders.add("Location", "$base/storage/$id")
            ex.sendResponseHeaders(302, -1); ex.close()
        }
        server.createContext("/storage/") { ex ->
            authOnStorage = ex.requestHeaders.getFirst("Authorization")
            storageHits++
            val body = when (ex.requestURI.path.substringAfterLast('/')) {
                "1" -> { apkDownloads++; apk }
                else -> """{"versionCode":$publishedVersion,"versionName":"0.1.$publishedVersion-debug","sha256":"$publishedSha","notes":"Redesign"}""".toByteArray()
            }
            ex.sendResponseHeaders(200, body.size.toLong())
            ex.responseBody.use { out ->
                if (body === apk && apkDelayMs > 0) {
                    // A slow phone connection: the APK arrives in pieces over [apkDelayMs].
                    val pieces = 10
                    val size = (body.size + pieces - 1) / pieces
                    for (i in 0 until pieces) {
                        val from = i * size
                        out.write(body, from, minOf(size, body.size - from)); out.flush()
                        Thread.sleep(apkDelayMs / pieces)
                    }
                } else out.write(body)
            }
        }
        server.executor = java.util.concurrent.Executors.newCachedThreadPool()
        server.start()
    }

    @After fun stop() = server.stop(0)

    private fun updater(installed: Int) = AppUpdater(
        ApplicationProvider.getApplicationContext(),
        SettingsStore(ApplicationProvider.getApplicationContext()),
        CoroutineScope(SupervisorJob() + Dispatchers.IO),
        repo = "me/rig", installedVersion = installed, apiBase = base, isOnline = { true }, enabled = true,
    )

    private fun AppUpdater.await(): UpdateState {
        val end = System.currentTimeMillis() + 10_000
        while (System.currentTimeMillis() < end) {
            val s = state.value
            // The state can already read "up to date" while the check is still tidying up; wait for both.
            if (!busy && s !is UpdateState.Idle && s !is UpdateState.Checking && s !is UpdateState.Downloading) return s
            Thread.sleep(20)
        }
        error("timed out in ${state.value}")
    }

    @Test fun newerBuildIsDownloadedAndVerified() {
        val u = updater(installed = 5)
        u.check()
        val s = u.await()
        assertTrue("$s", s is UpdateState.Ready)
        s as UpdateState.Ready
        assertEquals(9, s.release.versionCode)
        assertEquals("Redesign", s.release.notes)
    }

    @Test fun sameBuildIsUpToDate() {
        val u = updater(installed = 9)
        u.check()
        assertTrue(u.await() is UpdateState.UpToDate)
    }

    @Test fun badChecksumIsRejected() {
        publishedSha = "0".repeat(64)
        val u = updater(installed = 5)
        u.check()
        val s = u.await()
        assertTrue("$s", s is UpdateState.Failed)
    }

    @Test fun privateRepoNeedsToken_andTokenStaysOnGitHub() {
        requireToken = "secret"
        val u = updater(installed = 5)
        u.check()
        assertEquals(UpdateState.NoAccess, u.await())

        runBlocking { SettingsStore(ApplicationProvider.getApplicationContext()).setGithubToken("secret") }
        u.check()
        assertTrue(u.await() is UpdateState.Ready)
        assertNull("token must not follow the redirect", authOnStorage)
        runBlocking { SettingsStore(ApplicationProvider.getApplicationContext()).setGithubToken(null) }
    }

    /** Checking every minute must stay cheap: an unchanged release is one 304 and nothing else. */
    @Test fun repeatChecksUseNotModifiedUntilANewBuildAppears() {
        val u = updater(installed = 9)
        u.check()
        assertTrue(u.await() is UpdateState.UpToDate)
        val hits = storageHits
        repeat(3) {
            u.check()
            assertTrue(u.await() is UpdateState.UpToDate)
        }
        assertEquals(3, notModified)
        assertEquals("nothing downloaded for an unchanged release", hits, storageHits)

        publishedVersion = 10 // a push to main publishes a new build
        u.check()
        val s = u.await()
        assertTrue("$s", s is UpdateState.Ready)
        assertEquals(10, (s as UpdateState.Ready).release.versionCode)
    }

    /**
     * A "new build" push can arrive while the once-a-minute check is already downloading. The two
     * used to download into the same file at once, which could leave a corrupted update marked
     * ready. Now they take turns: one download, and the file on disk is the published APK.
     */
    @Test fun overlappingChecksDownloadOnceAndKeepTheFileIntact() {
        apkDelayMs = 1_500
        val u = updater(installed = 5)
        val push = Thread { runBlocking { u.checkAndInstall(sessionActive = true) } }.apply { start() }
        val end = System.currentTimeMillis() + 10_000
        while (u.state.value !is UpdateState.Downloading && System.currentTimeMillis() < end) Thread.sleep(5)
        assertTrue("push check should be downloading", u.state.value is UpdateState.Downloading)
        u.check(userAsked = false) // the live check comes round mid-download
        push.join(15_000)
        val s = u.await()
        assertTrue("$s", s is UpdateState.Ready)
        assertEquals("the APK should be downloaded once", 1, apkDownloads)
        val files = java.io.File(ApplicationProvider.getApplicationContext<android.content.Context>().cacheDir, "updates").listFiles()!!
        val apkFile = files.single { it.name == "RigRemote-9.apk" }
        assertTrue("the ready file must be the published APK", apk.contentEquals(apkFile.readBytes()))
        assertTrue("no leftover partial download", files.none { it.name.endsWith(".part") })
    }

    @Test fun parsesReleaseAssets() {
        val assets = ReleaseJson.assets("""{"assets":[{"name":"a.apk","url":"u1","size":5}]}""")
        assertEquals(ReleaseJson.Asset("u1", 5), assets["a.apk"])
        assertTrue(ReleaseJson.assets("{}").isEmpty())
    }
}
