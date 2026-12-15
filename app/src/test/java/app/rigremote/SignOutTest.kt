package app.rigremote

import app.rigremote.cloud.signOutSteps
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Signing out must take the globe pin down while still signed in (the database only lets the
 * owner delete it), and a removal that can't finish offline must not hold up signing out.
 */
class SignOutTest {
    @Test fun pinIsRemovedBeforeSigningOut() = runBlocking {
        val steps = mutableListOf<String>()
        signOutSteps(removePresence = { steps += "remove pin" }, signOutAuth = { steps += "sign out" })
        assertEquals(listOf("remove pin", "sign out"), steps)
    }

    @Test fun offlineRemovalNeverBlocksSignOut() = runBlocking {
        val steps = mutableListOf<String>()
        signOutSteps(removePresence = { awaitCancellation() }, signOutAuth = { steps += "sign out" }, timeoutMs = 50)
        assertEquals(listOf("sign out"), steps)
    }

    @Test fun failedRemovalStillSignsOut() = runBlocking {
        val steps = mutableListOf<String>()
        signOutSteps(removePresence = { error("refused") }, signOutAuth = { steps += "sign out" })
        assertEquals(listOf("sign out"), steps)
    }
}
