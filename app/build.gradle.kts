import groovy.json.JsonSlurper

/**
 * Firebase settings for one app ID, read from app/google-services.json when it exists.
 * No google-services plugin: without the file the app simply builds in offline/preview mode.
 */
fun firebaseFor(pkg: String): Map<String, String> {
    val f = file("google-services.json")
    if (!f.exists()) return emptyMap()
    val root = JsonSlurper().parse(f) as Map<*, *>
    val info = root["project_info"] as Map<*, *>
    val client = (root["client"] as List<*>).map { it as Map<*, *> }.firstOrNull {
        val ci = it["client_info"] as Map<*, *>
        (ci["android_client_info"] as Map<*, *>)["package_name"] == pkg
    } ?: return emptyMap()
    fun webClients(list: Any?) = (list as? List<*>).orEmpty().map { it as Map<*, *> }.filter { it["client_type"].toString() == "3" }
    val services = client["services"] as? Map<*, *>
    val invite = services?.get("appinvite_service") as? Map<*, *>
    val web = (webClients(client["oauth_client"]) + webClients(invite?.get("other_platform_oauth_client"))).firstOrNull()
    val projectId = info["project_id"].toString()
    return mapOf(
        "FB_PROJECT_ID" to projectId,
        "FB_SENDER_ID" to info["project_number"].toString(),
        "FB_APP_ID" to (client["client_info"] as Map<*, *>)["mobilesdk_app_id"].toString(),
        "FB_API_KEY" to ((client["api_key"] as List<*>).first() as Map<*, *>)["current_key"].toString(),
        "FB_DB_URL" to (info["firebase_url"]?.toString() ?: "https://$projectId-default-rtdb.firebaseio.com"),
        "FB_WEB_CLIENT_ID" to (web?.get("client_id")?.toString() ?: ""),
    )
}

val firebaseKeys = listOf("FB_SENDER_ID", "FB_PROJECT_ID", "FB_APP_ID", "FB_API_KEY", "FB_DB_URL", "FB_WEB_CLIENT_ID")

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
}

android {
    namespace = "app.rigremote"
    compileSdk {
        version = release(37) {
            minorApiLevel = 2
        }
    }

    // CI sets GITHUB_RUN_NUMBER, so every automatic build is a newer version that installs over the last one.
    val ciBuild = System.getenv("GITHUB_RUN_NUMBER")?.toIntOrNull()

    defaultConfig {
        applicationId = "app.rigremote"
        minSdk = 26
        targetSdk = 37
        versionCode = ciBuild ?: 1
        versionName = "0.1.${ciBuild ?: 0}"
        // Where the app looks for its own updates (the "latest" release that CI publishes).
        val repo = System.getenv("GITHUB_REPOSITORY") ?: "trevorhough802/rigremote"
        buildConfigField("String", "UPDATE_REPO", "\"$repo\"")
        val fb = firebaseFor("app.rigremote")
        firebaseKeys.forEach { buildConfigField("String", it, "\"${fb[it].orEmpty()}\"") }
    }

    signingConfigs {
        // A fixed debug key shared by every machine, so CI builds update each other in place
        // (Android refuses an update signed with a different key). Debug-only; not a release key.
        getByName("debug") {
            storeFile = file("debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
    }

    buildTypes {
        debug {
            signingConfig = signingConfigs.getByName("debug")
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
            val fb = firebaseFor("app.rigremote.debug")
            firebaseKeys.forEach { buildConfigField("String", it, "\"${fb[it].orEmpty()}\"") }
        }
        // The build people install: R8 shrinks and optimizes the code and drops unused resources,
        // and it isn't debuggable, so Compose runs at full speed. Signed with the same project
        // key, so CI builds keep updating each other in place.
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    testOptions {
        unitTests.isIncludeAndroidResources = true
        unitTests.all { it.maxHeapSize = "3g" }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }
}

kotlin {
    jvmToolchain(21)
}

ksp {
    arg("room.generateKotlin", "true")
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.process)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.tooling.preview)
    implementation(libs.compose.material3)
    implementation(libs.compose.icons.core)
    debugImplementation(libs.compose.ui.tooling)
    implementation(libs.room.runtime)
    implementation(libs.room.ktx)
    ksp(libs.room.compiler)
    implementation(libs.datastore.preferences)
    implementation(libs.coroutines.android)
    implementation(libs.coroutines.play.services)

    implementation(platform(libs.firebase.bom))
    implementation(libs.firebase.auth)
    implementation(libs.firebase.firestore)
    implementation(libs.firebase.database)
    implementation(libs.firebase.messaging)
    implementation(libs.credentials)
    implementation(libs.credentials.play)
    implementation(libs.googleid)
    implementation(libs.work.runtime)

    testImplementation(libs.junit)
    testImplementation(libs.coroutines.test)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core)
    testImplementation(libs.androidx.test.junit)
    testImplementation(platform(libs.compose.bom))
    testImplementation(libs.compose.ui.test.junit4)
    debugImplementation(libs.compose.ui.test.manifest)
}
