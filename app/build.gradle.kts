plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
    id("com.google.devtools.ksp")
}

/**
 * minutes since 2026-01-01. A value source, so that the configuration cache notices the change;
 * a plain System.currentTimeMillis() was frozen in the cache and gave builds an old version code.
 */
abstract class BuildMinute : ValueSource<Int, ValueSourceParameters.None> {
    override fun obtain(): Int = ((System.currentTimeMillis() / 1000 - 1767225600) / 60).toInt()
}
val buildMinute: Int = providers.of(BuildMinute::class) {}.get()

// The app's own key, for published releases. It and its password stay on the computer that builds releases, outside the project: there
// ~/.gradle/gradle.properties says where it is (ainasa.storeFile, an absolute path) and its password (ainasa.storePassword; with
// ainasa.keyPassword too when the key's own differs). Elsewhere release builds come out unsigned, to be signed by whoever builds them,
// and debug builds take that machine's debug key.
val signing = (findProperty("ainasa.storeFile") as String?)?.let { file(it) }?.takeIf { it.exists() }

android {
    namespace = "com.ainasa"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        // since 1.0 (2026-12-06): installs beside the builds of the old key, which were com.ainasa
        applicationId = "io.github.floydheld.ainasa"
        minSdk = 31
        // newest SDK: the phone's Play Protect blocks installing apps that target old versions.
        // Consequence (SPEC §12.6): BluetoothAdapter.enable()/disable() and a2dp.connect are not allowed,
        // so Bt falls back to asking the user by notification.
        targetSdk = 37
        versionCode = buildMinute // minutes since 2026-01-01: every build is newer
        versionName = "1.1-beta2" // the release version, set by release.sh
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    // signed with the app's own key (see signing)
    signingConfigs {
        if (signing != null) create("app") {
            storeFile = signing
            storePassword = findProperty("ainasa.storePassword") as String?
            keyAlias = "release"
            keyPassword = (findProperty("ainasa.keyPassword") ?: findProperty("ainasa.storePassword")) as String?
        }
    }

    buildTypes {
        release {
            if (signing != null) signingConfig = signingConfigs.getByName("app")
        }
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    lint {
        checkReleaseBuilds = false
        abortOnError = false
    }
    packaging {
        resources.excludes += setOf("META-INF/DEPENDENCIES", "META-INF/LICENSE*", "META-INF/NOTICE*", "META-INF/versions/9/OSGI-INF/MANIFEST.MF")
    }
    testOptions {
        unitTests.isReturnDefaultValues = true
    }
}

ksp {
    arg("room.generateKotlin", "true")
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2026.09.00")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.10.0")
    implementation("androidx.lifecycle:lifecycle-service:2.10.0")
    implementation("androidx.core:core-ktx:1.17.0")

    val media3 = "1.11.1"
    implementation("androidx.media3:media3-exoplayer:$media3")
    implementation("androidx.media3:media3-session:$media3")

    val room = "2.8.5"
    implementation("androidx.room:room-runtime:$room")
    implementation("androidx.room:room-ktx:$room")
    ksp("androidx.room:room-compiler:$room")

    implementation("androidx.datastore:datastore-preferences:1.3.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.13.0")
    implementation("net.jthink:jaudiotagger:3.0.1")

    testImplementation("junit:junit:4.13.2")
    testImplementation("net.jthink:jaudiotagger:3.0.1")
    androidTestImplementation("androidx.test.ext:junit:1.3.0")
    androidTestImplementation("androidx.test:runner:1.7.0")
    androidTestImplementation("androidx.test:core:1.7.0")
}
