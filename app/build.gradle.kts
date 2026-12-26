import java.security.KeyStore

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.devtools.ksp")
}

android {
    namespace = "com.deepak.videolibrary"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.deepak.videolibrary"
        minSdk = 29
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        targetSdk = 35
        // Every CI run and its update-test build gets a higher installable version.
        versionCode = providers.gradleProperty("previewVersionCode").orNull?.toInt()
            ?: (1000 + (System.getenv("GITHUB_RUN_NUMBER")?.toIntOrNull() ?: 0) * 2)
        versionName = "0.20.0"
        resValue("string", "app_name", "SkyWing")
    }

    // 64-bit only. Native code (the VLC player engine and WireGuard) is the bulk of the app, so each build also
    // makes a 64-bit ARM APK holding just that one copy: that is the one to install on phones and tablets.
    // The universal APK adds 64-bit Intel code only so the CI emulators can run the tests.
    splits {
        abi {
            isEnable = true
            reset()
            include("arm64-v8a", "x86_64")
            isUniversalApk = true
        }
    }

    signingConfigs {
        // Real release identity. Supplied outside the repository, e.g. in ~/.gradle/gradle.properties
        // (releaseStoreFile, releaseStorePassword, releaseKeyAlias, releaseKeyPassword) or the
        // same names as upper-case environment variables. Never commit these values.
        val releaseStore = providers.gradleProperty("releaseStoreFile").orNull ?: System.getenv("RELEASE_STORE_FILE")
        if (releaseStore != null) {
            create("release") {
                storeFile = file(releaseStore)
                storePassword = providers.gradleProperty("releaseStorePassword").orNull ?: System.getenv("RELEASE_STORE_PASSWORD")
                keyAlias = providers.gradleProperty("releaseKeyAlias").orNull ?: System.getenv("RELEASE_KEY_ALIAS")
                keyPassword = providers.gradleProperty("releaseKeyPassword").orNull ?: System.getenv("RELEASE_KEY_PASSWORD")
            }
        }
        create("preview") {
            // Dedicated non-production test identity. Keep this key stable across CI runs.
            storeFile = rootProject.file(".ci/preview-signing.p12")
            storeType = "PKCS12"
            storePassword = "android"
            keyAlias = KeyStore.getInstance("PKCS12").run {
                rootProject.file(".ci/preview-signing.p12").inputStream().use { load(it, "android".toCharArray()) }
                aliases().toList().single { isKeyEntry(it) }
            }
            keyPassword = "android"
        }
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".preview"
            versionNameSuffix = "-preview"
            resValue("string", "app_name", "SkyWing Preview")
            signingConfig = signingConfigs.getByName("preview")
        }
        release {
            // Shrunk with the same conservative SMB/crypto/JNI keep rules as the optimized preview.
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "preview-rules.pro")
            // Unsigned unless a release key is configured above; never signed with the preview key.
            signingConfigs.findByName("release")?.let { signingConfig = it }
        }
        // Capture profiles with original method names; startup timing uses optimized instead.
        create("profile") {
            initWith(getByName("release"))
            applicationIdSuffix = ".preview"
            versionNameSuffix = "-preview-profile"
            resValue("string", "app_name", "SkyWing Preview")
            signingConfig = signingConfigs.getByName("preview")
            isDebuggable = false
            isMinifyEnabled = false
            isShrinkResources = false
            matchingFallbacks += listOf("release")
        }
        create("optimized") {
            initWith(getByName("release"))
            // -PtrialCopy=true makes "SkyWing Trial": its own app id, so it installs next to SkyWing Preview with
            // nothing set up, for trying a first-run setup without touching the real app (owner, 2026-12-19).
            val trialCopy = providers.gradleProperty("trialCopy").orNull == "true"
            applicationIdSuffix=if (trialCopy) ".trial" else ".preview"
            versionNameSuffix=if (trialCopy) "-trial" else "-preview-optimized"
            resValue("string","app_name",if (trialCopy) "SkyWing Trial" else "SkyWing Preview")
            signingConfig=signingConfigs.getByName("preview")
            isDebuggable=false
            // Minification, resource shrinking and keep rules are inherited from release.
            matchingFallbacks+=listOf("release")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        compose = true
    }

    sourceSets {
        // Exported Room schemas feed the migration tests.
        getByName("androidTest").assets.srcDir("$projectDir/schemas")
    }

    packaging {
        resources {
            excludes += setOf(
                "META-INF/*.SF",
                "META-INF/*.DSA",
                "META-INF/*.RSA",
                "META-INF/DEPENDENCIES",
                "META-INF/LICENSE*",
                "META-INF/NOTICE*",
                "META-INF/INDEX.LIST",
                "META-INF/versions/**",
                "META-INF/{AL2.0,LGPL2.1}",
            )
        }
    }
}

ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}

// EngineTextsTest reads the engine's wrapper, its source and its built file: when one of them changes, the tests run anew.
tasks.withType<Test>().configureEach {
    inputs.files("src/main/cpp/native_svp_stream.cpp", fileTree("src/main/jniLibs")).withPropertyName("engineWrapper").withPathSensitivity(PathSensitivity.RELATIVE)
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2025.04.01")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("dev.chrisbanes.haze:haze:1.6.1")
    implementation("org.videolan.android:libvlc-all:3.6.5")

    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.core:core-splashscreen:1.0.1")
    implementation("androidx.activity:activity-compose:1.9.3")
    // LibVLC also exposes fragment helpers; align its older transitive Fragment with Activity Result.
    implementation("androidx.fragment:fragment:1.8.5")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")

    // Local database (library index, scan state, errors)
    implementation("androidx.room:room-runtime:2.7.2")
    implementation("androidx.room:room-ktx:2.7.2")
    implementation("androidx.room:room-paging:2.7.2")
    implementation("androidx.paging:paging-runtime-ktx:3.3.6")
    implementation("androidx.paging:paging-compose:3.3.6")
    ksp("androidx.room:room-compiler:2.7.2")

    // Background scanning
    implementation("androidx.work:work-runtime-ktx:2.10.0")

    implementation("androidx.media3:media3-exoplayer:1.6.1")
    implementation("androidx.media3:media3-ui:1.6.1")
    implementation("androidx.media3:media3-effect:1.6.1")
    implementation("androidx.media3:media3-datasource:1.6.1")
    // Lets Bluetooth and wired headset buttons (play, pause, next) control the player.
    implementation("androidx.media3:media3-session:1.6.1")

    implementation("androidx.profileinstaller:profileinstaller:1.4.1")

    // SMB client
    implementation("com.hierynomus:smbj:0.14.0")
    implementation("org.slf4j:slf4j-android:1.7.36")

    // Official WireGuard userspace tunnel (GoBackend). Apache-2.0. The AAR ships its own
    // VpnService declaration and native libraries; no protocol code lives in this app.
    implementation("com.wireguard.android:tunnel:1.0.20260102")

    // SkyWing Server client kit (pairing, the change feeds, hides, the connection states, the stream client).
    // It brings OkHttp, kotlinx.serialization and kotlinx.coroutines.
    implementation("com.skywing:skywing-client-skywing:0.10.0")
    implementation("com.skywing:skywing-client-android:0.10.0")
    // Media3 plays a server film through the kit's OkHttp client (device key and token inside).
    implementation("androidx.media3:media3-datasource-okhttp:1.6.1")
    // The server's smaller copies come as HLS (Phase 5B).
    implementation("androidx.media3:media3-exoplayer-hls:1.6.1")

    testImplementation("junit:junit:4.13.2")
    // Android's org.json is only a stub in local unit tests; provider response parsing is tested against the real one.
    testImplementation("org.json:json:20240303")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.room:room-testing:2.7.2")
    androidTestImplementation("androidx.work:work-testing:2.10.0")
    androidTestImplementation(composeBom)
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    // The screen tests' own Espresso (3.5.0) looks up InputManager.getInstance, which Android 17 no longer has, so
    // every screen test failed there before it reached the app. 3.7.0 asks the system for the service instead.
    androidTestImplementation("androidx.test.espresso:espresso-core:3.7.0")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}
