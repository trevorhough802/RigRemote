package app.rigremote.cloud

import android.app.Activity
import android.content.Context
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import app.rigremote.BuildConfig
import app.rigremote.community.FirebaseCommunity
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.firestore.Blob
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.messaging.FirebaseMessaging
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.tasks.await
import java.io.ByteArrayOutputStream
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

data class CloudUser(val uid: String, val name: String?, val email: String?)

/**
 * The app's only online account features: Google sign-in, a private cloud backup, and (in
 * [FirebaseCommunity]) the leaderboard and globe. All of it is off until the build has Firebase
 * settings (app/google-services.json, see FIREBASE.md); without them the app is fully offline.
 */
class Cloud(private val context: Context) {
    // Unit tests set rigremote.cloud=off so they never reach the real project (see app/build.gradle.kts).
    val configured: Boolean = BuildConfig.FB_APP_ID.isNotEmpty() && BuildConfig.FB_API_KEY.isNotEmpty() &&
        System.getProperty("rigremote.cloud") != "off"
    val canSignIn: Boolean get() = configured && BuildConfig.FB_WEB_CLIENT_ID.isNotEmpty()

    // The default app (push messaging only works with that one), set up from the build's settings.
    val app: FirebaseApp? = if (!configured) null else runCatching {
        FirebaseApp.getApps(context).firstOrNull { it.name == FirebaseApp.DEFAULT_APP_NAME } ?: FirebaseApp.initializeApp(
            context,
            FirebaseOptions.Builder()
                .setApiKey(BuildConfig.FB_API_KEY)
                .setApplicationId(BuildConfig.FB_APP_ID)
                .setProjectId(BuildConfig.FB_PROJECT_ID)
                .setGcmSenderId(BuildConfig.FB_SENDER_ID)
                .build(),
        )
    }.getOrNull()

    init {
        // "A new build is out" pushes from the GitHub workflow (see UpdatePushService).
        if (app != null) runCatching { FirebaseMessaging.getInstance().subscribeToTopic(UPDATE_TOPIC) }
    }

    private val auth: FirebaseAuth? = app?.let { FirebaseAuth.getInstance(it) }
    val firestore: FirebaseFirestore? by lazy { app?.let { FirebaseFirestore.getInstance(it) } }

    private val _user = MutableStateFlow(auth?.currentUser?.let { CloudUser(it.uid, it.displayName, it.email) })
    val user: StateFlow<CloudUser?> = _user.asStateFlow()

    init {
        auth?.addAuthStateListener { a -> _user.value = a.currentUser?.let { CloudUser(it.uid, it.displayName, it.email) } }
    }

    /** Shows Google's account picker, then signs in to Firebase with the chosen account. */
    suspend fun signIn(activity: Activity): Result<CloudUser> = runCatching {
        val auth = auth ?: error("Online features aren't set up in this build")
        check(canSignIn) { "Google sign-in isn't turned on for this Firebase project yet" }
        val request = GetCredentialRequest.Builder()
            .addCredentialOption(GetSignInWithGoogleOption.Builder(BuildConfig.FB_WEB_CLIENT_ID).build())
            .build()
        val cred = try {
            CredentialManager.create(activity).getCredential(activity, request).credential
        } catch (e: GetCredentialCancellationException) {
            throw IllegalStateException("Sign-in cancelled")
        }
        check(cred is CustomCredential && cred.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) { "Unexpected sign-in response" }
        val token = GoogleIdTokenCredential.createFrom(cred.data).idToken
        val u = auth.signInWithCredential(GoogleAuthProvider.getCredential(token, null)).await().user ?: error("Sign-in failed")
        CloudUser(u.uid, u.displayName, u.email)
    }

    suspend fun signOut() {
        val uid = auth?.currentUser?.uid
        signOutSteps(
            removePresence = {
                if (uid != null) firestore?.collection(FirebaseCommunity.PRESENCE)?.document(uid)?.delete()?.await()
            },
            signOutAuth = { auth?.signOut() },
        )
        runCatching { CredentialManager.create(context).clearCredentialState(androidx.credentials.ClearCredentialStateRequest()) }
    }

    // ---------------------------------------------------------------- backup

    /** Saves a backup (gzipped) to this account's private document. Returns its size in bytes. */
    suspend fun uploadBackup(json: String): Int {
        val (fs, uid) = ready()
        val gz = gzip(json.toByteArray())
        require(gz.size < MAX_BACKUP_BYTES) { "This backup is too large for cloud storage (${gz.size / 1024} KB)" }
        fs.collection("backups").document(uid).set(
            mapOf(
                "data" to Blob.fromBytes(gz),
                "size" to gz.size,
                "app" to BuildConfig.VERSION_NAME,
                "savedAt" to FieldValue.serverTimestamp(),
            ),
        ).await()
        return gz.size
    }

    /** The account's backup, or null when there isn't one. */
    suspend fun downloadBackup(): String? {
        val (fs, uid) = ready()
        val doc = fs.collection("backups").document(uid).get().await()
        val blob = doc.getBlob("data") ?: return null
        return String(GZIPInputStream(blob.toBytes().inputStream()).use { it.readBytes() })
    }

    private fun ready(): Pair<FirebaseFirestore, String> {
        val fs = firestore ?: error("Online features aren't set up in this build")
        val uid = user.value?.uid ?: error("Sign in with Google first")
        return fs to uid
    }

    private fun gzip(b: ByteArray) = ByteArrayOutputStream().also { o -> GZIPOutputStream(o).use { it.write(b) } }.toByteArray()

    companion object {
        /** Topic the GitHub workflow sends "new build" messages to. */
        const val UPDATE_TOPIC = "app-updates"
        /** Firestore documents are capped at 1 MiB; leave room for the other fields. */
        const val MAX_BACKUP_BYTES = 1_000_000
    }

}

/**
 * Takes the globe pin down *before* signing out: the database only lets a signed-in owner delete
 * their pin, so doing it afterwards was refused and the pin (with its rough location) stayed
 * visible to others for up to 3 minutes. Offline, the removal can't finish; it gets a short time
 * limit so it never holds up signing out.
 */
internal suspend fun signOutSteps(
    removePresence: suspend () -> Unit,
    signOutAuth: () -> Unit,
    timeoutMs: Long = 3_000,
) {
    runCatching { kotlinx.coroutines.withTimeoutOrNull(timeoutMs) { removePresence() } }
    signOutAuth()

}
